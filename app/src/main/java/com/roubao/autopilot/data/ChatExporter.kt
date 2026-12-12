package com.roubao.autopilot.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 聊天记录导出格式 */
enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    MARKDOWN("Markdown", "md", "text/markdown"),
    JSON("JSON", "json", "application/json"),
    DEEPSEEK("DeepSeek 格式", "zip", "application/zip")
}

/**
 * 聊天记录导出：Markdown（直接看）/ JSON（通用数据）/ DeepSeek 格式
 * （与 DeepSeek 官方导出包结构一致，能被伴语的导入功能再导回来）。
 * 导出走系统分享面板（FileProvider + ACTION_SEND）。
 */
object ChatExporter {

    private fun formatTime(ts: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(ts))

    private fun roleLabel(role: String): String = when (role) {
        "user" -> "我"
        "assistant" -> "角色"
        else -> "注记"
    }

    /** 单个会话 → Markdown */
    fun toMarkdown(session: ChatSession): String = buildString {
        append("# ").append(session.title).append("\n\n")
        append("> 导出自伴语 · ").append(formatTime(System.currentTimeMillis()))
        append(" · 共 ").append(session.messages.size).append(" 条消息\n\n")
        if (session.summary.isNotBlank()) {
            append("## 对话摘要\n\n").append(session.summary).append("\n\n")
        }
        for (msg in session.messages) {
            append("## ").append(roleLabel(msg.role))
            if (msg.timestamp > 0) append(" · ").append(formatTime(msg.timestamp))
            append("\n\n")
            if (!msg.reasoning.isNullOrBlank()) {
                append("<details><summary>思考过程</summary>\n\n")
                append(msg.reasoning).append("\n\n</details>\n\n")
            }
            if (msg.image != null) append("[图片]\n\n")
            if (msg.content.isNotBlank()) append(msg.content).append("\n\n")
            if (msg.sources.isNotEmpty()) {
                append("来源：\n")
                for (s in msg.sources) {
                    val parts = s.split("|", limit = 2)
                    if (parts.size == 2) append("- [").append(parts[0]).append("](").append(parts[1]).append(")\n")
                    else append("- ").append(s).append("\n")
                }
                append("\n")
            }
        }
    }

    /** 多个会话 → Markdown（导出全部时用） */
    fun toMarkdownAll(sessions: List<ChatSession>): String =
        sessions.joinToString("\n---\n\n") { toMarkdown(it) }

    /** 会话列表 → JSON */
    fun toJson(sessions: List<ChatSession>): String {
        val root = JSONObject().apply {
            put("app", "Banyu")
            put("format_version", 1)
            put("exported_at", Instant.now().toString())
            put("sessions", JSONArray().apply {
                for (session in sessions) {
                    put(JSONObject().apply {
                        put("id", session.id)
                        put("title", session.title)
                        put("pinned", session.pinned)
                        put("created_at", session.createdAt)
                        put("updated_at", session.updatedAt)
                        put("summary", session.summary)
                        put("messages", JSONArray().apply {
                            for (msg in session.messages) {
                                put(JSONObject().apply {
                                    put("role", msg.role)
                                    put("content", msg.content)
                                    put("timestamp", msg.timestamp)
                                    msg.image?.let { put("image", it) }
                                    msg.reasoning?.let { put("reasoning", it) }
                                    if (msg.sources.isNotEmpty()) {
                                        put("sources", JSONArray(msg.sources))
                                    }
                                })
                            }
                        })
                    })
                }
            })
        }
        return root.toString(2)
    }

    /**
     * 会话列表 → DeepSeek 官方导出包（zip 字节）。
     * 结构与 DeepSeekImporter 解析的一致：manifest.json + chat_sessions/<id>.json，
     * 消息 parent_id 链式串联，fragments 里 REQUEST/RESPONSE 为正文、THINK 为思考过程。
     * system 注记不导出（官方格式没有对应角色）。
     */
    fun toDeepSeekZip(sessions: List<ChatSession>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(
                JSONObject().apply {
                    put("export_format_version", 3)
                    put("exported_at", Instant.now().toString())
                    put("source", "Banyu")
                }.toString(2).toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
            for (session in sessions) {
                val exportId = session.id.takeIf { isUuid(it) }
                    ?: UUID.nameUUIDFromBytes(session.id.toByteArray(Charsets.UTF_8)).toString()
                zos.putNextEntry(ZipEntry("chat_sessions/$exportId.json"))
                zos.write(deepSeekSessionJson(session, exportId).toString(2).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun deepSeekSessionJson(session: ChatSession, exportId: String): JSONObject {
        val exportable = session.messages.filter { it.role == "user" || it.role == "assistant" }
        val messages = JSONArray()
        var parentId: Int? = null
        exportable.forEachIndexed { index, msg ->
            val id = index + 1
            val fragments = JSONArray()
            if (msg.role == "assistant" && !msg.reasoning.isNullOrBlank()) {
                fragments.put(JSONObject().apply {
                    put("type", "THINK")
                    put("content", msg.reasoning)
                })
            }
            val text = buildString {
                if (msg.image != null) append("[图片]\n")
                append(msg.content)
            }.trim()
            fragments.put(JSONObject().apply {
                put("type", if (msg.role == "user") "REQUEST" else "RESPONSE")
                put("content", text)
            })
            messages.put(JSONObject().apply {
                put("id", id)
                if (parentId == null) put("parent_id", JSONObject.NULL) else put("parent_id", parentId)
                put("role", if (msg.role == "user") "USER" else "ASSISTANT")
                put(
                    "inserted_at",
                    Instant.ofEpochMilli(msg.timestamp.takeIf { it > 0 } ?: session.createdAt).toString()
                )
                put("fragments", fragments)
            })
            parentId = id
        }
        return JSONObject().apply {
            put("id", exportId)
            put("title", session.title)
            put("pinned", session.pinned)
            put("current_message_id", exportable.size)
            put("inserted_at", Instant.ofEpochMilli(session.createdAt).toString())
            put("updated_at", Instant.ofEpochMilli(session.updatedAt).toString())
            put("messages", messages)
        }
    }

    private fun isUuid(s: String): Boolean = try {
        UUID.fromString(s); true
    } catch (e: Exception) {
        false
    }

    private fun sanitizeFileName(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|\s]+"""), "_").take(40).ifBlank { "聊天记录" }

    /**
     * 生成导出文件并拉起系统分享面板。
     * @param sessions 要导出的会话（单个或全部）
     * @param baseName 文件名主体（单个会话用标题，全部用「伴语聊天记录」）
     */
    fun share(context: Context, sessions: List<ChatSession>, format: ExportFormat, baseName: String) {
        val date = SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date())
        val fileName = "${sanitizeFileName(baseName)}-$date.${format.extension}"
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        when (format) {
            ExportFormat.MARKDOWN -> file.writeText(
                if (sessions.size == 1) toMarkdown(sessions[0]) else toMarkdownAll(sessions),
                Charsets.UTF_8
            )
            ExportFormat.JSON -> file.writeText(toJson(sessions), Charsets.UTF_8)
            ExportFormat.DEEPSEEK -> file.writeBytes(toDeepSeekZip(sessions))
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "导出聊天记录"))
    }
}
