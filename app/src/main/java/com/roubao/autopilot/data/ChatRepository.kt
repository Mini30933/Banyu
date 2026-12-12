package com.roubao.autopilot.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 聊天消息（角色扮演对话）
 * role: "user" / "assistant" / "system"（system 为不直接展示的上下文注记，如手机操作结果）
 */
data class ChatMessage(
    val role: String,
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
    /** 用户随消息发送的图片：应用私有目录 chat_images/ 下的文件名，无图片为 null */
    val image: String? = null,
    /** 助手消息的思考过程（模型返回时保存；是否展示由设置开关决定，默认不展示） */
    val reasoning: String? = null,
    /** 联网搜索来源列表，每条为 "标题|链接" */
    val sources: List<String> = emptyList(),
    /** 思考档位选了 Off 但平台仍返回思维链：照常展示，标题旁注明（平台硬返回） */
    val thinkingIgnored: Boolean = false,
    /** 本轮用量（输入/输出 token）；usageEstimated=true 表示本地估算而非 API 真实值 */
    val usageIn: Int? = null,
    val usageOut: Int? = null,
    val usageEstimated: Boolean = false,
    /** 用户反馈：0 无 / 1 喜欢 / -1 不喜欢（本地记录） */
    val feedback: Int = 0
)

/**
 * 一个对话会话：独立的消息列表与压缩摘要，可重命名/置顶/删除
 */
data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "新对话",
    var pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis(),
    var summary: String = "",
    /** 已被摘要覆盖的消息条数：前 coveredCount 条不再发给模型，但仍在界面上显示 */
    var coveredCount: Int = 0,
    var messages: List<ChatMessage> = emptyList()
)

/**
 * 聊天存储：多会话保存在独立的 SharedPreferences 中，兼容旧版单会话数据迁移
 */
class ChatRepository(context: Context) {

    private val prefs = context.getSharedPreferences("chat_data", Context.MODE_PRIVATE)

    fun loadSessions(): List<ChatSession> {
        val raw = prefs.getString("sessions_json", null)
        if (raw != null) {
            return try {
                parseSessions(raw)
            } catch (e: Exception) {
                emptyList()
            }
        }
        // 旧版单会话数据迁移
        val legacyMessages = loadLegacyMessages()
        val legacySummary = prefs.getString("summary", "") ?: ""
        if (legacyMessages.isNotEmpty() || legacySummary.isNotBlank()) {
            val title = legacyMessages.firstOrNull { it.role == "user" }
                ?.content?.take(18) ?: "之前的对话"
            val session = ChatSession(
                title = title,
                summary = legacySummary,
                messages = legacyMessages
            )
            val sessions = listOf(session)
            saveSessions(sessions)
            setCurrentSessionId(session.id)
            prefs.edit().remove("messages_json").remove("summary").apply()
            return sessions
        }
        return emptyList()
    }

    private fun loadLegacyMessages(): List<ChatMessage> {
        val raw = prefs.getString("messages_json", null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val list = mutableListOf<ChatMessage>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    ChatMessage(
                        role = obj.optString("role", "user"),
                        content = obj.optString("content", ""),
                        timestamp = obj.optLong("ts", 0L),
                        image = obj.optString("img").ifBlank { null }
                    )
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun parseSessions(raw: String): List<ChatSession> {
        val array = JSONArray(raw)
        val list = mutableListOf<ChatSession>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val msgsArray = obj.optJSONArray("messages") ?: JSONArray()
            val msgs = mutableListOf<ChatMessage>()
            for (j in 0 until msgsArray.length()) {
                val m = msgsArray.getJSONObject(j)
                msgs.add(
                    ChatMessage(
                        role = m.optString("role", "user"),
                        content = m.optString("content", ""),
                        timestamp = m.optLong("ts", 0L),
                        image = m.optString("img").ifBlank { null },
                        reasoning = m.optString("reasoning").ifBlank { null },
                        thinkingIgnored = m.optBoolean("thinkingIgnored", false),
                        usageIn = if (m.has("usageIn")) m.optInt("usageIn") else null,
                        usageOut = if (m.has("usageOut")) m.optInt("usageOut") else null,
                        usageEstimated = m.optBoolean("usageEstimated", false),
                        feedback = m.optInt("feedback", 0),
                        sources = m.optJSONArray("sources")?.let { arr ->
                            (0 until arr.length()).map { arr.optString(it) }
                        } ?: emptyList()
                    )
                )
            }
            list.add(
                ChatSession(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    title = obj.optString("title", "新对话"),
                    pinned = obj.optBoolean("pinned", false),
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                    summary = obj.optString("summary", ""),
                    coveredCount = obj.optInt("covered", 0),
                    messages = msgs
                )
            )
        }
        return list
    }

    fun saveSessions(sessions: List<ChatSession>) {
        val array = JSONArray()
        for (session in sessions) {
            val msgsArray = JSONArray()
            for (msg in session.messages) {
                msgsArray.put(JSONObject().apply {
                    put("role", msg.role)
                    put("content", msg.content)
                    put("ts", msg.timestamp)
                    msg.image?.let { put("img", it) }
                    msg.reasoning?.let { put("reasoning", it) }
                    if (msg.thinkingIgnored) put("thinkingIgnored", true)
                    msg.usageIn?.let { put("usageIn", it) }
                    msg.usageOut?.let { put("usageOut", it) }
                    if (msg.usageEstimated) put("usageEstimated", true)
                    if (msg.feedback != 0) put("feedback", msg.feedback)
                    if (msg.sources.isNotEmpty()) put("sources", JSONArray(msg.sources))
                })
            }
            array.put(JSONObject().apply {
                put("id", session.id)
                put("title", session.title)
                put("pinned", session.pinned)
                put("createdAt", session.createdAt)
                put("updatedAt", session.updatedAt)
                put("summary", session.summary)
                put("covered", session.coveredCount)
                put("messages", msgsArray)
            })
        }
        prefs.edit().putString("sessions_json", array.toString()).apply()
    }

    fun getCurrentSessionId(): String? {
        return prefs.getString("current_session_id", null)
    }

    fun setCurrentSessionId(id: String?) {
        prefs.edit().putString("current_session_id", id).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}
