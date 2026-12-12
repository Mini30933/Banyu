package com.roubao.autopilot.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * 定时任务调度：AlarmManager 精确闹钟为主，WorkManager 兜底。
 *
 * - 每个任务一个精确闹钟（setExactAndAllowWhileIdle；无精确闹钟权限时退化为
 *   setAndAllowWhileIdle，仍能在 Doze 下唤醒，只是时间可能漂移）。
 * - 同一任务再排一个 WorkManager 一次性任务到同一时刻：闹钟被国产系统吞掉时，
 *   Worker 到点仍会跑（WorkManager 任务由系统持久化，进程被杀/重启后仍在）。
 *   两边都触发时由 Worker 内的 lastRunAt 去重（同一分钟只执行一次）。
 * - 周期看门狗（6 小时）：重排全部闹钟、补跑错过的任务、保活服务被杀时拉起。
 * - 开机广播恢复全部闹钟（见 BootReceiver）。
 */
object TaskScheduler {

    const val EXTRA_TASK_ID = "task_id"
    private const val WATCHDOG_WORK = "banyu_task_watchdog"

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    /** 重排全部已启用任务的闹钟 + 兜底 Worker，并确保看门狗在跑。 */
    fun rescheduleAll(context: Context) {
        val repo = ScheduledTaskRepository(context)
        repo.load().forEach { task ->
            if (task.enabled) schedule(context, task) else cancel(context, task.id)
        }
        ensureWatchdog(context)
    }

    fun schedule(context: Context, task: ScheduledTask) {
        val triggerAt = task.nextTriggerAt()
        if (!task.enabled || triggerAt == null) {
            cancel(context, task.id)
            return
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent(context, task.id)
        try {
            if (canScheduleExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (e: SecurityException) {
            // 精确闹钟权限被收回：退化为非精确，仍能在 Doze 下唤醒
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } catch (_: Exception) {
            }
        }

        // WorkManager 兜底：同一时刻的一次性任务
        val delay = (triggerAt - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<ScheduledTaskWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(EXTRA_TASK_ID to task.id))
            .addTag(workTag(task.id))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            workName(task.id), ExistingWorkPolicy.REPLACE, request
        )
    }

    fun cancel(context: Context, taskId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(alarmPendingIntent(context, taskId))
        WorkManager.getInstance(context).cancelUniqueWork(workName(taskId))
    }

    /** 立即执行一次（编辑页「立即试运行」用），不影响原定闹钟。 */
    fun runNow(context: Context, taskId: String) {
        val request = OneTimeWorkRequestBuilder<ScheduledTaskWorker>()
            .setInputData(workDataOf(EXTRA_TASK_ID to taskId, "manual" to true))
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

    private fun workName(taskId: String) = "banyu_task_$taskId"
    private fun workTag(taskId: String) = "banyu_task_tag_$taskId"

    private fun alarmPendingIntent(context: Context, taskId: String): PendingIntent {
        val intent = Intent(context, ScheduledTaskReceiver::class.java).apply {
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            context,
            taskId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
