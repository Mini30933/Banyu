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
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 精确闹钟到点：转交 Worker 执行（广播里不做长耗时工作）。 */
class ScheduledTaskReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(TaskScheduler.EXTRA_TASK_ID) ?: return
        val request = androidx.work.OneTimeWorkRequestBuilder<ScheduledTaskWorker>()
            .setInputData(androidx.work.workDataOf(TaskScheduler.EXTRA_TASK_ID to taskId))
            .build()
        androidx.work.WorkManager.getInstance(context).enqueue(request)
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
            // 上次应触发时间已过且没跑过（错过 10 分钟以上、6 小时以内）→ 补跑
            val cal = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, task.hour)
                set(java.util.Calendar.MINUTE, task.minute)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            var due = cal.timeInMillis
            if (due > now) due -= 24 * 60 * 60 * 1000L
            val missed = due in (now - 6 * 60 * 60 * 1000L)..(now - 10 * 60 * 1000L)
            val notRun = task.lastRunAt < due
            val dayOk = task.repeat != TaskRepeat.WEEKDAY ||
                cal.get(java.util.Calendar.DAY_OF_WEEK) in
                java.util.Calendar.MONDAY..java.util.Calendar.FRIDAY
            if (missed && notRun && dayOk) {
                TaskScheduler.runNow(ctx, task.id)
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

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val taskId = inputData.getString(TaskScheduler.EXTRA_TASK_ID) ?: return Result.failure()
        val manual = inputData.getBoolean("manual", false)
        val repo = ScheduledTaskRepository(ctx)
        val task = repo.find(taskId) ?: return Result.failure()
        if (!task.enabled && !manual) return Result.success()

        // 去重：闹钟与 WorkManager 兜底同一分钟都触发时只跑一次
        val now = System.currentTimeMillis()
        if (!manual && now - task.lastRunAt < 10 * 60 * 1000L && task.lastRunAt > 0L) {
            TaskScheduler.schedule(ctx, task)
            return Result.success()
        }
        val running = task.copy(lastRunAt = now)
        repo.upsert(running)
        // 先排下一次，再执行，避免执行耗时/失败影响后续排期
        TaskScheduler.schedule(ctx, running)

        val settings = SettingsManager(ctx).settings.value
        if (settings.apiKey.isBlank() || settings.baseUrl.isBlank() || settings.model.isBlank()) {
            TaskNotifier.notify(
                ctx, task,
                title = "定时任务没跑起来",
                body = "还没配置模型（设置里填好 API Key 和模型后，下次会自动执行）",
                sessionId = null
            )
            return Result.success()
        }

        return try {
            val outcome = try {
                WebSearch.init(ctx)
                WebSearch.search(task.instruction, SearchRegion.INTL, maxResults = 8)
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

            TaskNotifier.notify(
                ctx, task,
                title = "定时任务完成 · ${task.timeLabel}",
                body = answer.replace("\n", " ").take(120),
                sessionId = session.id
            )
            Result.success()
        } catch (e: Exception) {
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
    private const val CHANNEL_ID = "banyu_scheduled_tasks"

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
