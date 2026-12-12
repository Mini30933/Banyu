package com.roubao.autopilot.schedule

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

/** 定时任务重复方式 */
enum class TaskRepeat(val label: String) {
    DAILY("每天"),
    WEEKDAY("工作日"),
    ONCE("仅一次");

    companion object {
        fun fromName(name: String?): TaskRepeat =
            entries.firstOrNull { it.name == name } ?: DAILY
    }
}

/**
 * 定时任务：到点在后台联网搜索 + 调模型整理，结果发通知并落成会话消息。
 */
data class ScheduledTask(
    val id: String = UUID.randomUUID().toString(),
    val instruction: String = "",
    val hour: Int = 6,
    val minute: Int = 0,
    val repeat: TaskRepeat = TaskRepeat.DAILY,
    val enabled: Boolean = true,
    val lastRunAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
) {
    val timeLabel: String get() = "%02d:%02d".format(hour, minute)

    /** 从 [from] 之后下一次触发时间（毫秒）；ONCE 且已执行过返回 null。 */
    fun nextTriggerAt(from: Long = System.currentTimeMillis()): Long? {
        if (repeat == TaskRepeat.ONCE && lastRunAt > 0L) return null
        val cal = Calendar.getInstance().apply {
            timeInMillis = from
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // 最多往后找 8 天，覆盖工作日跳周末
        repeat(9) {
            val t = cal.timeInMillis
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            val dayOk = when (repeat) {
                TaskRepeat.DAILY, TaskRepeat.ONCE -> true
                TaskRepeat.WEEKDAY -> dow in Calendar.MONDAY..Calendar.FRIDAY
            }
            if (dayOk && t > from) return t
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return null
    }
}

/** 定时任务存储（SharedPreferences + JSON，与 ChatRepository 同风格） */
class ScheduledTaskRepository(context: Context) {
    private val prefs = context.getSharedPreferences("scheduled_tasks", Context.MODE_PRIVATE)

    fun load(): List<ScheduledTask> {
        val raw = prefs.getString("tasks_json", null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                ScheduledTask(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    instruction = o.optString("instruction", ""),
                    hour = o.optInt("hour", 6),
                    minute = o.optInt("minute", 0),
                    repeat = TaskRepeat.fromName(o.optString("repeat", null)),
                    enabled = o.optBoolean("enabled", true),
                    lastRunAt = o.optLong("lastRunAt", 0L),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(tasks: List<ScheduledTask>) {
        val array = JSONArray()
        tasks.forEach { t ->
            array.put(JSONObject().apply {
                put("id", t.id)
                put("instruction", t.instruction)
                put("hour", t.hour)
                put("minute", t.minute)
                put("repeat", t.repeat.name)
                put("enabled", t.enabled)
                put("lastRunAt", t.lastRunAt)
                put("createdAt", t.createdAt)
            })
        }
        prefs.edit().putString("tasks_json", array.toString()).apply()
    }

    fun upsert(task: ScheduledTask): List<ScheduledTask> {
        val tasks = load().toMutableList()
        val idx = tasks.indexOfFirst { it.id == task.id }
        if (idx >= 0) tasks[idx] = task else tasks.add(task)
        save(tasks)
        return tasks
    }

    fun delete(id: String): List<ScheduledTask> {
        val tasks = load().filter { it.id != id }
        save(tasks)
        return tasks
    }

    fun find(id: String): ScheduledTask? = load().firstOrNull { it.id == id }
}
