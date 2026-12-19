package com.roubao.autopilot.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * 定时任务调度：AlarmManager 精确闹钟为主，WorkManager 兜底。
 *
 * 关键修复：兜底 Worker 的唯一名包含“计划触发时刻”。旧版所有次数共用一个
 * 唯一名，Worker 一开始执行就排下一次并用 REPLACE 入队，会把正在执行的
 * 自己取消掉；App 在错过触发后启动时重排，也会取消已经到点的兜底任务。
 * 现在每次触发彼此独立，闹钟与兜底靠 scheduled_for 精确去重。
 */
object TaskScheduler {

    const val EXTRA_TASK_ID = "task_id"
    const val EXTRA_SCHEDULED_FOR = "scheduled_for"
    const val EXTRA_MANUAL = "manual"
    private const val WATCHDOG_WORK = "banyu_task_watchdog"

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    /**
     * 恢复/重排全部任务。
     *
     * [replacePendingFallback] 只应在用户编辑、开关或删除任务时为 true：
     * 先清掉旧时间的兜底 Worker。App 启动、开机和看门狗恢复时必须为 false，
     * 否则错过触发后一打开 App，就会把已到点待执行的兜底任务删掉。
     */
    fun rescheduleAll(context: Context, replacePendingFallback: Boolean = false) {
        TaskNotifier.ensureChannel(context)
        val repo = ScheduledTaskRepository(context)
        repo.load().forEach { task ->
            when {
                !task.enabled -> cancel(context, task.id)
                replacePendingFallback -> {
                    cancelFallback(context, task.id)
                    schedule(context, task)
                }
                else -> schedule(context, task)
            }
        }
        ensureWatchdog(context)
    }

    fun schedule(context: Context, task: ScheduledTask) {
        val triggerAt = task.nextTriggerAt()
        if (!task.enabled || triggerAt == null) {
            // 只取消闹钟，不取消 WorkManager：当前 Worker 可能正是靠兜底
            // 入队的，取消同 tag 会把正在执行的自己一起取消。
            cancelAlarm(context, task.id)
            return
        }

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent(context, task.id, triggerAt)
        try {
            if (canScheduleExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (e: SecurityException) {
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } catch (_: Exception) {
            }
        }

        // WorkManager 兜底：唯一名带触发时刻。REPLACE 只会刷新同一次触发，
        // 不会取消上一次正在执行或已到点待执行的 Worker。
        val delay = (triggerAt - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<ScheduledTaskWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    EXTRA_TASK_ID to task.id,
                    EXTRA_SCHEDULED_FOR to triggerAt,
                    EXTRA_MANUAL to false
                )
            )
            .addTag(workTag(task.id))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            workName(task.id, triggerAt), ExistingWorkPolicy.REPLACE, request
        )
    }

    fun cancel(context: Context, taskId: String) {
        cancelAlarm(context, taskId)
        cancelFallback(context, taskId)
    }

    private fun cancelAlarm(context: Context, taskId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // PendingIntent 的身份不含 extras，scheduled_for 传 0 也能匹配旧闹钟。
        am.cancel(alarmPendingIntent(context, taskId, 0L))
    }

    private fun cancelFallback(context: Context, taskId: String) {
        WorkManager.getInstance(context).cancelAllWorkByTag(workTag(taskId))
    }

    /** 立即执行一次（编辑页「立即试运行」用），不占用原定触发。 */
    fun runNow(context: Context, taskId: String, scheduledFor: Long = 0L) {
        val manual = scheduledFor == 0L
        val request = OneTimeWorkRequestBuilder<ScheduledTaskWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                workDataOf(
                    EXTRA_TASK_ID to taskId,
                    EXTRA_SCHEDULED_FOR to scheduledFor,
                    EXTRA_MANUAL to manual
                )
            )
            .build()
        WorkManager.getInstance(context).enqueue(request)
    }

    private fun ensureWatchdog(context: Context) {
        val request = PeriodicWorkRequestBuilder<WatchdogWorker>(6, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WATCHDOG_WORK, ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    private fun workName(taskId: String, triggerAt: Long) = "banyu_task_${taskId}_$triggerAt"
    private fun workTag(taskId: String) = "banyu_task_tag_$taskId"

    private fun alarmPendingIntent(
        context: Context,
        taskId: String,
        scheduledFor: Long
    ): PendingIntent {
        val intent = Intent(context, ScheduledTaskReceiver::class.java).apply {
            putExtra(EXTRA_TASK_ID, taskId)
            putExtra(EXTRA_SCHEDULED_FOR, scheduledFor)
        }
        return PendingIntent.getBroadcast(
            context,
            taskId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
