package com.roubao.autopilot.schedule

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkerParameters
import com.roubao.autopilot.MainActivity
import com.roubao.autopilot.R
import com.roubao.autopilot.data.ChatMessage
import com.roubao.autopilot.data.ChatRepository
import com.roubao.autopilot.data.ChatSession
import com.roubao.autopilot.data.SearchRegion
import com.roubao.autopilot.data.SettingsManager
import com.roubao.autopilot.data.WebSearch
import com.roubao.autopilot.vlm.VLMClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** 精确闹钟到点：转交加急 Worker 执行（广播里不做长耗时工作）。 */
class ScheduledTaskReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(TaskScheduler.EXTRA_TASK_ID) ?: return
        var scheduledFor = intent.getLongExtra(TaskScheduler.EXTRA_SCHEDULED_FOR, 0L)
        if (scheduledFor == 0L) {
            // 兼容旧版已排下的闹钟：触发时刻就是当前分钟的整点。
            scheduledFor = System.currentTimeMillis() / 60_000L * 60_000L
        }
        val request = androidx.work.OneTimeWorkRequestBuilder<ScheduledTaskWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                androidx.work.workDataOf(
                    TaskScheduler.EXTRA_TASK_ID to taskId,
                    TaskScheduler.EXTRA_SCHEDULED_FOR to scheduledFor,
                    TaskScheduler.EXTRA_MANUAL to false
                )
            )
            .build()
        // 等 WorkManager 真正落盘再结束广播，避免进程刚被闹钟拉起就被系统回收。
        val pending = goAsync()
        val operation = androidx.work.WorkManager.getInstance(context).enqueue(request)
        operation.result.addListener(
            { pending.finish() },
            Executors.newSingleThreadExecutor()
        )
    }
}

/** 开机 / 应用更新后恢复全部闹钟与保活服务。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON" -> {
                TaskScheduler.rescheduleAll(context)
                KeepAliveService.startIfEnabled(context)
            }
        }
    }
}

/** 看门狗：重排闹钟、补跑错过（进程被杀期间到点）的任务、拉起保活服务。 */
class WatchdogWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val repo = ScheduledTaskRepository(ctx)
        val now = System.currentTimeMillis()
        repo.load().filter { it.enabled }.forEach { task ->
            val cal = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, task.hour)
                set(java.util.Calendar.MINUTE, task.minute)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            if (cal.timeInMillis > now) cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
            val due = cal.timeInMillis
            val missed = due in (now - 6 * 60 * 60 * 1000L)..(now - 10 * 60 * 1000L)
            val notRun = task.lastRunAt < due && task.lastRunScheduledFor < due
            val dayOk = task.repeat != TaskRepeat.WEEKDAY ||
                cal.get(java.util.Calendar.DAY_OF_WEEK) in
                java.util.Calendar.MONDAY..java.util.Calendar.FRIDAY
            if (missed && notRun && dayOk) {
                TaskScheduler.runNow(ctx, task.id, scheduledFor = due)
            }
        }
        TaskScheduler.rescheduleAll(ctx)
        KeepAliveService.startIfEnabled(ctx)
        return Result.success()
    }
}

/**
 * 定时任务执行：联网搜索（现有多引擎链）→ 调用户当前模型整理 →
 * 结果落成会话消息 + 系统通知。失败也发通知说明原因，不静默。
 */
class ScheduledTaskWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    @Volatile
    private var activeClient: VLMClient? = null

    companion object {
        private val claimLock = Any()
        private val runningTaskIds = mutableSetOf<String>()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val taskId = inputData.getString(TaskScheduler.EXTRA_TASK_ID) ?: "scheduled"
        TaskNotifier.ensureChannel(applicationContext)
        val notification = NotificationCompat.Builder(
            applicationContext, TaskNotifier.CHANNEL_ID
        )
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("定时任务执行中")
            .setContentText("正在联网搜索并整理结果…")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        return ForegroundInfo(taskId.hashCode() xor 0x5a5a, notification)
    }

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val taskId = inputData.getString(TaskScheduler.EXTRA_TASK_ID) ?: return Result.failure()
        val manual = inputData.getBoolean(TaskScheduler.EXTRA_MANUAL, false)
        var scheduledFor = inputData.getLong(TaskScheduler.EXTRA_SCHEDULED_FOR, 0L)
        if (!manual && scheduledFor == 0L) {
            scheduledFor = System.currentTimeMillis() / 60_000L * 60_000L
        }
        val repo = ScheduledTaskRepository(ctx)
        val now = System.currentTimeMillis()

        // 原子认领这一次触发：闹钟与兜底 Worker 谁先到谁执行，另一个直接退出。
        // 不再用“10 分钟内跑过就跳过”的粗去重——试运行后改到几分钟后，
        // 或把任务改到临近时间，旧逻辑都会误杀真正的定时触发。
        val task = synchronized(claimLock) {
            val latest = repo.find(taskId) ?: return Result.success()
            if (!latest.enabled && !manual) return Result.success()
            if (!manual && latest.lastRunScheduledFor == scheduledFor) {
                return Result.success()
            }
            if (!runningTaskIds.add(taskId)) return Result.success()
            val claimed = if (manual) {
                latest.copy(lastResult = "试运行中", lastFinishedAt = 0L)
            } else {
                latest.copy(
                    lastRunAt = now,
                    lastRunScheduledFor = scheduledFor,
                    lastResult = "执行中",
                    lastFinishedAt = 0L
                )
            }
            repo.upsert(claimed)
            claimed
        }

        try {
            // 先排下一次，再执行。兜底 Worker 唯一名带触发时刻，
            // 排下一次不会再把正在执行的自己取消掉。
            if (!manual) TaskScheduler.schedule(ctx, task)

            // 尽量前台化执行，避免国产系统在搜索/等模型时把进程清掉。
            try {
                setForeground(getForegroundInfo())
            } catch (_: Exception) {
                // 后台启动前台服务被系统拒绝时仍继续普通 Worker 执行。
            }

            val settings = SettingsManager(ctx).settings.value
            if (settings.apiKey.isBlank() || settings.baseUrl.isBlank() || settings.model.isBlank()) {
                recordResult(ctx, taskId, "失败：还没配置模型")
                TaskNotifier.notify(
                    ctx, task,
                    title = "定时任务没跑起来",
                    body = "还没配置模型（设置里填好 API Key 和模型后，下次会自动执行）",
                    sessionId = null
                )
                return Result.success()
            }

            val timeoutSeconds = settings.autoTimeoutPauseSeconds
            if (timeoutSeconds <= 0) {
                return executeTask(ctx, task, settings)
            }
            return coroutineScope {
            val job = async { executeTask(ctx, task, settings) }
            try {
                withTimeout(timeoutSeconds * 1000L) { job.await() }
            } catch (e: TimeoutCancellationException) {
                WebSearch.cancelActive()
                activeClient?.cancelActiveRequest()
                job.cancel()
                recordResult(ctx, taskId, "已自动超时暂停（${timeoutSeconds}秒）")
                TaskNotifier.notify(
                    ctx, task,
                    title = "定时任务已自动超时暂停",
                    body = "运行满 ${timeoutSeconds} 秒还没结束，本次已暂停；下一次仍会按计划执行。",
                    sessionId = null
                )
                Result.success()
            }
            }
        } finally {
            synchronized(claimLock) { runningTaskIds.remove(taskId) }
        }
    }

    private fun recordResult(context: Context, taskId: String, result: String) {
        synchronized(claimLock) {
            val repo = ScheduledTaskRepository(context)
            val latest = repo.find(taskId) ?: return
            repo.upsert(
                latest.copy(
                    lastFinishedAt = System.currentTimeMillis(),
                    lastResult = result
                )
            )
        }
    }

    private suspend fun executeTask(
        ctx: Context,
        task: ScheduledTask,
        settings: com.roubao.autopilot.data.AppSettings
    ): Result {
        return try {
            val outcome = try {
                WebSearch.init(ctx)
                WebSearch.search(task.instruction, SearchRegion.INTL, maxResults = 8)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null // 搜索失败不阻断：让模型按已有知识回答，并在结果里注明
            }
            val sourcesText = outcome?.results?.mapIndexed { i, r ->
                "[${i + 1}] ${r.title}\n${r.snippet}\n${r.url}"
            }?.joinToString("\n\n") ?: "（本次联网搜索没有拿到结果）"

            val today = SimpleDateFormat("yyyy年M月d日 EEEE", Locale.CHINA).format(Date())
            val messages = JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put(
                        "content",
                        "你是用户的 AI 伙伴，正在执行一个定时任务。今天是$today。" +
                            "根据下面的联网搜索结果完成用户指令，整理成简洁好读的中文，" +
                            "引用信息时标注 [序号]。搜索结果与指令无关时如实说明，不要编造。"
                    )
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", "指令：${task.instruction}\n\n联网搜索结果：\n$sourcesText")
                })
            }
            val client = VLMClient(settings.apiKey, settings.baseUrl, settings.model)
                .also { activeClient = it }
            val answer = client.chatCompletion(messages, temperature = 0.7)
                .getOrElse { throw it }

            val session = ChatSession(
                title = "定时任务 ${task.timeLabel}",
                messages = listOf(
                    ChatMessage(role = "user", content = task.instruction),
                    ChatMessage(
                        role = "assistant",
                        content = answer,
                        sources = outcome?.results?.map { "${it.title}|${it.url}" }
                            ?: emptyList()
                    )
                )
            )
            val chatRepo = ChatRepository(ctx)
            chatRepo.saveSessions(listOf(session) + chatRepo.loadSessions())
            chatRepo.setCurrentSessionId(session.id)

            recordResult(ctx, task.id, "已完成")
            TaskNotifier.notify(
                ctx, task,
                title = "定时任务完成 · ${task.timeLabel}",
                body = answer.replace("\n", " ").take(120),
                sessionId = session.id
            )
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordResult(ctx, task.id, "失败：${e.message?.take(60) ?: "未知错误"}")
            TaskNotifier.notify(
                ctx, task,
                title = "定时任务执行失败 · ${task.timeLabel}",
                body = e.message?.take(120) ?: "未知错误",
                sessionId = null
            )
            Result.success()
        }
    }
}

object TaskNotifier {
    const val CHANNEL_ID = "banyu_scheduled_tasks"

    fun notify(context: Context, task: ScheduledTask, title: String, body: String, sessionId: String?) {
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (sessionId != null) putExtra(MainActivity.EXTRA_OPEN_SESSION_ID, sessionId)
        }
        val pi = PendingIntent.getActivity(
            context, task.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(task.id.hashCode(), notification)
        } catch (_: SecurityException) {
            // 通知权限未授予：结果已落会话，不静默丢失
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "定时任务", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "定时任务执行结果通知" }
            )
        }
    }
}
