package com.roubao.autopilot.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.widget.Toast
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.ImeAction
import com.roubao.autopilot.data.AppSettings
import com.roubao.autopilot.data.WebSearch
import com.roubao.autopilot.data.ChatExporter
import com.roubao.autopilot.data.ExportFormat
import com.roubao.autopilot.data.SearchRegion
import com.roubao.autopilot.data.SearchResult
import com.roubao.autopilot.data.ThinkingLevel
import com.roubao.autopilot.data.ChatMessage
import com.roubao.autopilot.data.ChatRepository
import com.roubao.autopilot.data.ChatSession
import com.roubao.autopilot.data.contextTokensFor
import com.roubao.autopilot.ui.BanyuMotion
import com.roubao.autopilot.ui.ThinkingSlider
import com.roubao.autopilot.ui.thinkingLevelColor
import com.roubao.autopilot.ui.iosClickable
import com.roubao.autopilot.ui.LaunchTargets
import com.roubao.autopilot.ui.enterOnce
import com.roubao.autopilot.ui.iosPressScale
import com.roubao.autopilot.ui.launchRect
import com.roubao.autopilot.ui.rememberSeenKeys
import com.roubao.autopilot.ui.ChatRuntime
import com.roubao.autopilot.ui.GenerationManager
import com.roubao.autopilot.ui.theme.BaoziTheme
import com.roubao.autopilot.vlm.VLMClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CONTROL_MARKER = "@@CONTROL@@"

private const val CONTROL_ADDENDUM = "你还可以替用户操控这部手机（打开应用、点击、输入、发消息、搜索等）。" +
"当用户明确请你动手操作手机时，先用角色的口吻正常回复，然后在回复的最后一行单独输出一行：" +
"@@CONTROL@@ 后面紧跟一条具体明确的操作指令，例如「@@CONTROL@@ 打开微信，给妈妈发一条消息说今晚回家吃饭」。" +
"不需要操控时绝不要输出这个标记，也不要向用户解释或提及这个标记。"

private const val SEARCH_ADDENDUM = "你可以使用 web_search 工具联网搜索（多引擎自动兜底）。" +
"当用户的问题涉及最新信息、实时数据、近期事件，或你不确定事实是否过时时，先调用 web_search 搜索再回答；" +
"日常闲聊、角色扮演、情感交流不需要搜索，直接回复。搜索后请基于结果回答，不要编造来源；引用某条结果时在句末标注其编号，如 [1]、[3]。" +
"查国内内容（国内新闻、中文站点、本地信息）时指定 region=cn，查国际内容指定 region=intl。"

private const val DEFAULT_PERSONA = "你是一个亲切自然的聊天伙伴，正在和用户进行角色扮演对话。" +
"保持角色一致，回复自然口语化，不要说自己是 AI，也不要提及系统提示。"

private fun startOfDay(offsetDays: Int): Long {
val cal = Calendar.getInstance()
cal.add(Calendar.DAY_OF_YEAR, offsetDays)
cal.set(Calendar.HOUR_OF_DAY, 0)
cal.set(Calendar.MINUTE, 0)
cal.set(Calendar.SECOND, 0)
cal.set(Calendar.MILLISECOND, 0)
return cal.timeInMillis
}

private fun timeGroupLabel(timestamp: Long): String {
return when {
timestamp >= startOfDay(0) -> "今天"
timestamp >= startOfDay(-1) -> "昨天"
timestamp >= startOfDay(-7) -> "7天内"
else -> "更早"
}
}

/**
* 对话页：以角色扮演聊天为主，操控手机为辅助。
* 左侧抽屉是会话侧边栏：多会话切换、搜索、重命名、置顶、多选、删除（仿主流聊天 App）。
* 聊天记录本地保存；对话达到模型上下文的设定比例时，会提示用户手动压缩（旧消息总结成摘要，原文仍保留在界面上）。
*/
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
settings: AppSettings,
onControlRequest: (instruction: String, onResult: (Boolean, String) -> Unit) -> Unit,
onOpenSettings: () -> Unit,
openSessionId: String? = null,
onUpdateWebSearchEnabled: (Boolean) -> Unit = {},
onUpdateThinkingLevel: (Int) -> Unit = {},
onUpdateShowThinking: (Boolean) -> Unit = {}
) {
val colors = BaoziTheme.colors
val context = LocalContext.current
val repository = remember { ChatRepository(context)}

// 会话/消息状态在 App 级单例 ChatRuntime 里：切设置页、退出 App（不划后台）
// 都不丢，生成在后台继续，回来直接续上同一份状态。进程存活期间只从落盘初始化一次。
var sessions by ChatRuntime::sessions
var currentId by ChatRuntime::currentId
var messages by ChatRuntime::messages
var summary by ChatRuntime::summary
var coveredCount by ChatRuntime::coveredCount
if (!ChatRuntime.initialized) {
ChatRuntime.initialized = true
sessions = repository.loadSessions()
currentId = repository.getCurrentSessionId()?.takeIf { id -> sessions.any { it.id == id}}
?: sessions.maxByOrNull { it.updatedAt}?.id
// 首次进入且没有任何会话时，建一个空会话
if (sessions.isEmpty()) {
val created = ChatSession()
sessions = listOf(created)
currentId = created.id
repository.saveSessions(sessions)
repository.setCurrentSessionId(created.id)
}
val initSession = sessions.firstOrNull { it.id == currentId}?: sessions.first()
messages = initSession.messages
summary = initSession.summary
coveredCount = initSession.coveredCount
}

val currentSession = sessions.firstOrNull { it.id == currentId}?: sessions.first()
var compressing by remember { mutableStateOf(false)}
var compressNote by remember { mutableStateOf<String?>(null)}
var compressBypass by remember { mutableStateOf(false)}
var inputText by remember { mutableStateOf("")}
// 生成状态在 App 级 GenerationManager：协程跑在 App 作用域，不绑页面生命周期，
// 切设置页/退后台/息屏都不中断；停止按钮仍通过这里取消协程 + 中断网络请求
var isSending by GenerationManager::isSending
var sendJob by GenerationManager::job
var activeClient by GenerationManager::activeClient
var stopRequested by GenerationManager::stopRequested
var followBottom by remember { mutableStateOf(true)}
var showThinkingPanel by remember { mutableStateOf(false)}
var menuTargetIndex by remember { mutableStateOf<Int?>(null)}
var selectTextIndex by remember { mutableStateOf<Int?>(null)}
var usageTargetIndex by remember { mutableStateOf<Int?>(null)}
var editingIndex by remember { mutableStateOf<Int?>(null)}
var finishedDot by remember { mutableStateOf(false)}
// 流式输出的中间状态（边生成边显示，完成后落成正式消息；同样在 GenerationManager，
// 页面重建后实时进度无缝续上）
var streamingContent by GenerationManager::streamingContent
var streamingReasoning by GenerationManager::streamingReasoning
var searchingNote by GenerationManager::searchingNote
var streamingSources by GenerationManager::streamingSources
var pendingImage by remember { mutableStateOf<String?>(null)}
val listState = ChatRuntime.listState
val scope = rememberCoroutineScope()
// 已播过入场动画的消息 key（切会话即重置；滚出再滚回不再重播）
val seenMessageKeys = ChatRuntime.seenMessageKeys
val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
if (uri != null) {
scope.launch {
saveChatImage(context, uri)?.let { pendingImage = it }
}
}
}
val keyboardController = LocalSoftwareKeyboardController.current
val focusManager = LocalFocusManager.current
val drawerState = rememberDrawerState(DrawerValue.Closed)

// 把当前会话的内存状态写回会话列表并落盘
fun syncCurrent() {
val now = System.currentTimeMillis()
sessions = sessions.map { session ->
if (session.id == currentId) {
var title = session.title
if (title == "新对话") {
val firstUser = messages.firstOrNull { it.role == "user"}
if (firstUser!= null) {
val t = firstUser.content.replace("\n", " ").take(18)
title = if (t.isBlank() && firstUser.image != null) "图片对话" else t
}
}
session.copy(
title = title,
messages = messages,
summary = summary,
coveredCount = coveredCount,
updatedAt = now
)
} else {
session
}
}
repository.saveSessions(sessions)
repository.setCurrentSessionId(currentId)
}

fun persist() {
syncCurrent()
}

fun switchSession(id: String) {
if (id == currentId || isSending) {
return
}
syncCurrent()
val target = sessions.firstOrNull { it.id == id}?: return
currentId = target.id
messages = target.messages
summary = target.summary
coveredCount = target.coveredCount
compressNote = null
compressBypass = false
repository.setCurrentSessionId(target.id)
}

// 对话页可见性：生成在用户不在本页时完成，回来亮回到底部红点
DisposableEffect(Unit) {
GenerationManager.chatVisible = true
if (GenerationManager.finishedUnseen) {
finishedDot = true
GenerationManager.finishedUnseen = false
}
onDispose { GenerationManager.chatVisible = false }
}

// 定时任务通知点击：重新加载会话并切到结果会话（生成中不重载，避免冲掉内存状态）
LaunchedEffect(openSessionId) {
if (openSessionId != null && openSessionId != currentId && !isSending) {
sessions = repository.loadSessions()
switchSession(openSessionId)
}
}

fun newSession() {
if (isSending) {
return
}
syncCurrent()
val current = sessions.firstOrNull { it.id == currentId}
// 当前会话还是空的就直接复用，避免堆积空会话
if (current!= null && current.messages.isEmpty() && current.summary.isBlank()) {
scope.launch { drawerState.close()}
return
}
val created = ChatSession()
sessions = listOf(created) + sessions
currentId = created.id
messages = emptyList()
summary = ""
coveredCount = 0
compressNote = null
compressBypass = false
repository.saveSessions(sessions)
repository.setCurrentSessionId(created.id)
scope.launch { drawerState.close()}
}

fun deleteSessions(ids: Set<String>) {
val remaining = sessions.filter { it.id!in ids}
sessions = if (remaining.isEmpty()) listOf(ChatSession()) else remaining
if (currentId in ids) {
val next = sessions.maxByOrNull { it.updatedAt}?: sessions.first()
currentId = next.id
messages = next.messages
summary = next.summary
coveredCount = next.coveredCount
}
repository.saveSessions(sessions)
repository.setCurrentSessionId(currentId)
}

fun renameSession(id: String, newTitle: String) {
val title = newTitle.trim()
if (title.isEmpty()) {
return
}
sessions = sessions.map { if (it.id == id) it.copy(title = title) else it}
repository.saveSessions(sessions)
}

fun togglePin(id: String) {
sessions = sessions.map { if (it.id == id) it.copy(pinned =!it.pinned) else it}
repository.saveSessions(sessions)
}

fun buildClient(): VLMClient = VLMClient(
apiKey = settings.apiKey,
baseUrl = settings.baseUrl.ifBlank { "https://dashscope.aliyuncs.com/compatible-mode/v1"},
model = settings.model.ifBlank { "qwen3-vl-plus"}
)

fun buildMessagesJson(withSearchHint: Boolean = false): JSONArray {
val array = JSONArray()
val system = buildString {
append(settings.customSystemPrompt.ifBlank { DEFAULT_PERSONA})
append("\n\n")
append(CONTROL_ADDENDUM)
if (withSearchHint) {
append("\n\n")
append(SEARCH_ADDENDUM)
}
if (summary.isNotBlank()) {
append("\n\n\n")
append(summary)
}
if (settings.longTermMemory.isNotBlank()) {
append("\n\n\n")
append(settings.longTermMemory)
}
}
array.put(JSONObject().apply {
put("role", "system")
put("content", system)
})
for (msg in messages.drop(coveredCount.coerceIn(0, messages.size))) {
array.put(JSONObject().apply {
put("role", msg.role)
val imgName = msg.image
val dataUrl = if (imgName != null && msg.role == "user") chatImageDataUrl(context, imgName) else null
if (dataUrl != null) {
put("content", JSONArray().apply {
put(JSONObject().apply {
put("type", "text")
put("text", msg.content.ifBlank { "看看这张图" })
})
put(JSONObject().apply {
put("type", "image_url")
put("image_url", JSONObject().apply { put("url", dataUrl) })
})
})
} else {
put("content", msg.content)
}
})
}
return array
}

// 估算一段文本的 token 数（粗略：中文约 1 字 1 token，英文约 4 字符 1 token，偏保守）
fun estimateTokens(text: String): Int {
var t = 0.0
for (c in text) {
t += when {
c.code < 128 -> 0.25
c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' || c in '\uF900'..'\uFAFF' -> 1.0
else -> 0.5
}
}
return t.toInt() + 1
}

fun formatTokens(n: Int): String = when {
n >= 1000000 -> "${n / 1000000}M"
n >= 1000 -> "${n / 1000}K"
else -> n.toString()
}

// 当前会真正发给模型的上下文大小（tokens）：摘要 + 未被摘要覆盖的消息
fun contextTokens(): Int {
val start = coveredCount.coerceIn(0, messages.size)
return estimateTokens(summary) + messages.subList(start, messages.size).sumOf { estimateTokens(it.content)}
}

fun contextPercent(): Int {
val limit = settings.contextTokensFor(settings.model)
if (limit <= 0) {
return 0
}
return (contextTokens() * 100L / limit).toInt()
}

// 是否已达到压缩触发线（且确实有足够多的旧消息可压）
fun needCompress(): Boolean {
if (compressBypass) {
return false
}
val start = coveredCount.coerceIn(0, messages.size)
if (messages.size - start < 4) {
return false
}
val limit = settings.contextTokensFor(settings.model)
val threshold = limit * settings.compressionTriggerPercent / 100
return contextTokens() >= threshold
}

// 把一段对话记录用指定模型压成摘要（单次请求，调用方保证内容装得下）
suspend fun summarizeOnce(client: VLMClient, text: String, hint: String): String? {
val prompt = "你是一个对话记忆压缩助手。请把下面这段对话记录压缩成简洁摘要，要求：" +
"保留角色与用户的关系进展、共同经历的重要事件、用户的偏好与习惯、未完成的话题与约定；" +
"删掉琐碎的闲聊细节；用条目式短句输出，不超过原文的三分之一。只输出摘要正文，不要解释。$hint\n\n对话记录：\n$text"
return client.chatCompletion(
JSONArray().put(JSONObject().apply {
put("role", "user")
put("content", prompt)
}),
temperature = 0.3
).getOrNull()?.trim()?.takeIf { it.isNotBlank()}
}

// 用户点「压缩对话」后执行：分段压缩——旧消息切成小块逐块摘要再合并，多长都能压；原文保留在界面上
fun doCompress() {
if (compressing) {
return
}
scope.launch {
compressing = true
compressNote = null
try {
val compressModel = settings.compressionModel.ifBlank { settings.model}
val client = VLMClient(
apiKey = settings.apiKey,
baseUrl = settings.baseUrl.ifBlank { "https://dashscope.aliyuncs.com/compatible-mode/v1"},
model = compressModel.ifBlank { "qwen3-vl-plus"}
)
val limit = settings.contextTokensFor(compressModel)
val chunkBudget = (limit * 0.5).toInt().coerceAtLeast(4000)
val start = coveredCount.coerceIn(0, messages.size)
val active = messages.subList(start, messages.size)
val activeTokens = active.sumOf { estimateTokens(it.content)}
// 保留尾巴：最新 keepPercent% 的原文，但不超过上下文的一半
val keepTarget = minOf(activeTokens * settings.compressionKeepPercent / 100, limit / 2)
var acc = 0
var keepFrom = messages.size
for (i in messages.indices.reversed()) {
if (i < start) {
break
}
acc += estimateTokens(messages[i].content)
keepFrom = i
if (acc >= keepTarget) {
break
}
}
if (keepFrom <= start) {
compressBypass = true
compressNote = "最新几条消息本身就很长，没法再压缩了，可以继续发送"
return@launch
}
val oldCoveredTokens = estimateTokens(summary) +
messages.subList(start, keepFrom).sumOf { estimateTokens(it.content)}
// 旧消息逐条渲染成文本行，再按 chunkBudget 切块（按整条消息切；单条超限的按长度硬切）
fun lineOf(msg: ChatMessage): String {
val who = when (msg.role) {
"user" -> "用户"
"assistant" -> "角色"
else -> "注记"
}
return "$who：${msg.content}"
}
val chunks = mutableListOf<String>()
val sb = StringBuilder()
var sbTokens = 0
fun flush() {
if (sb.isNotEmpty()) {
chunks.add(sb.toString())
sb.clear()
sbTokens = 0
}
}
for (msg in messages.subList(start, keepFrom)) {
val line = lineOf(msg)
val lt = estimateTokens(line)
if (lt > chunkBudget) {
flush()
var rest = line
while (rest.isNotEmpty()) {
val piece = rest.take(chunkBudget * 2)
chunks.add(piece)
rest = rest.drop(piece.length)
}
continue
}
if (sbTokens + lt > chunkBudget) {
flush()
}
if (sb.isNotEmpty()) {
sb.append("\n")
}
sb.append(line)
sbTokens += lt
}
flush()
if (chunks.isEmpty()) {
compressNote = "没有可压缩的内容"
return@launch
}
// 逐块摘要（旧摘要作为第一段一起合并）
val digests = mutableListOf<String>()
if (summary.isNotBlank()) {
digests.add(summary)
}
for ((idx, chunk) in chunks.withIndex()) {
compressNote = "正在压缩第 ${idx + 1}/${chunks.size} 段…"
val d = summarizeOnce(client, chunk, "")
if (d == null) {
compressNote = "压缩失败：第 ${idx + 1} 段没有拿到摘要，请重试"
return@launch
}
digests.add(d)
}
// 合并摘要；合并后还是太长就再摘要一轮（摘要的摘要）
var merged = digests.joinToString("\n")
var rounds = 0
while (estimateTokens(merged) > chunkBudget && rounds < 4) {
rounds++
compressNote = "正在合并摘要（第 $rounds 轮）…"
val d = summarizeOnce(client, merged, "这是多段摘要的合并稿，请再浓缩成一份连贯的摘要。")
if (d == null) {
break
}
merged = d
}
if (merged.isBlank() || estimateTokens(merged) >= oldCoveredTokens) {
compressNote = "压缩失败：摘要没有变短，请重试"
return@launch
}
summary = merged
coveredCount = keepFrom
persist()
compressNote = "✓ 已压缩完成（分 ${chunks.size} 段处理）：较早的对话已总结成摘要，原文仍可在本页往上翻看"
} catch (e: Exception) {
compressNote = "压缩失败：${e.message}"
} finally {
compressing = false
}
}
}

// 联网搜索工具定义（OpenAI 兼容 function calling）
fun webSearchToolJson(): JSONArray = JSONArray().put(JSONObject().apply {
put("type", "function")
put("function", JSONObject().apply {
put("name", "web_search")
put("description", "联网搜索最新信息（多引擎：百度/必应/360/搜狗等自动兜底）。涉及实时数据、近期事件、最新资讯或不确定的事实时调用；闲聊不需要。查国内内容 region 填 cn，查国际内容填 intl。")
put("parameters", JSONObject().apply {
put("type", "object")
put("properties", JSONObject().apply {
put("query", JSONObject().apply {
put("type", "string")
put("description", "搜索关键词")
})
put("region", JSONObject().apply {
put("type", "string")
put("enum", JSONArray().put("cn").put("intl"))
put("description", "搜索区域偏好：cn=国内内容优先国内引擎，intl=国际内容（默认）")
})
})
put("required", JSONArray().put("query"))
})
})
})

fun searchResultsText(
query: String,
results: List<SearchResult>,
engineLabel: String = "多引擎"
): String = buildString {
append("联网搜索「").append(query).append("」的结果如下（来源引擎：").append(engineLabel)
append("），请基于这些结果回答用户，不要编造；引用某条结果时在句末标注其编号，如 [1]、[3]：\n")
results.forEachIndexed { i, r ->
append("\n[").append(i + 1).append("] ").append(r.title)
append("\n").append(r.snippet)
append("\n链接：").append(r.url).append("\n")
}
}

// 流式请求一轮：增量实时写入 streaming 状态（节流刷新，避免逐字重组）
suspend fun streamOnce(
client: VLMClient,
messagesJson: JSONArray,
tools: JSONArray?
): Result<VLMClient.StreamOutcome> {
if (stopRequested) {
throw CancellationException("用户停止生成")
}
var lastFlush = 0L
val contentBuf = StringBuilder(streamingContent)
val reasoningBuf = StringBuilder(streamingReasoning)
fun flush(force: Boolean) {
val now = System.currentTimeMillis()
if (force || now - lastFlush >= 60) {
lastFlush = now
streamingContent = contentBuf.toString()
streamingReasoning = reasoningBuf.toString()
}
}
val result = client.chatCompletionStream(
messagesJson,
thinkingLevel = ThinkingLevel.fromIndex(settings.thinkingLevel),
tools = tools
) { reasoningDelta, contentDelta ->
reasoningBuf.append(reasoningDelta)
contentBuf.append(contentDelta)
flush(false)
}
flush(true)
return result
}

/**
* 不支持工具调用时的兜底：先让模型判断要不要搜（输出 JSON），
* 要搜就多引擎联网搜索、把结果注入上下文，再流式生成正式回复。
*/
suspend fun replyWithJudgedSearch(
client: VLMClient
): Pair<Result<VLMClient.StreamOutcome>, List<String>> {
val lastUser = messages.lastOrNull { it.role == "user" }?.content ?: ""
val judgePrompt = "判断下面这条用户消息是否需要联网搜索最新信息才能准确回答。" +
"涉及实时数据、近期事件、最新资讯、价格天气等时效信息，或你不确定的事实 → 需要；" +
"闲聊、角色扮演、情感交流、常识 → 不需要。" +
"查国内内容（国内新闻、中文站点）时 region 填 cn，查国际内容填 intl。" +
"只输出一行 JSON，不要解释：{\"search\": true 或 false, \"query\": \"搜索关键词（不需要时留空）\", \"region\": \"cn 或 intl\"}\n\n用户消息：$lastUser"
val judge = client.chatCompletion(
JSONArray().put(JSONObject().apply {
put("role", "user")
put("content", judgePrompt)
}),
temperature = 0.0,
thinkingLevel = ThinkingLevel.OFF
).getOrNull()
var query: String? = null
var judgeRegion = SearchRegion.INTL
if (judge != null) {
try {
val jsonText = judge.substring(judge.indexOf('{'), judge.lastIndexOf('}') + 1)
val obj = JSONObject(jsonText)
if (obj.optBoolean("search", false)) {
query = obj.optString("query").ifBlank { lastUser }
judgeRegion = SearchRegion.fromName(obj.optString("region"))
}
} catch (e: Exception) {
// 判断解析失败就当不需要搜，直接正常回复
}
}
if (query.isNullOrBlank()) {
return streamOnce(client, buildMessagesJson(), null) to emptyList()
}
searchingNote = "正在联网搜索「$query」…"
val outcome = try {
WebSearch.search(query, judgeRegion)
} catch (e: Exception) {
searchingNote = null
messages = messages + ChatMessage("system", "（${e.message}，先按已有知识回答）")
persist()
val failCtx = buildMessagesJson()
failCtx.put(JSONObject().apply {
put("role", "system")
put("content", "刚才联网搜索失败，原因：${e.message}。请如实告诉用户没搜到及这个原因，不要编造「网络抽风」之类借口，然后基于已有知识回答。")
})
return streamOnce(client, failCtx, null) to emptyList()
}
searchingNote = null
val withResults = buildMessagesJson()
withResults.put(JSONObject().apply {
put("role", "system")
put("content", searchResultsText(query, outcome.results, outcome.engineLabel))
})
val sources = outcome.results.map { "${it.title}|${it.url}" }
streamingSources = sources
return streamOnce(client, withResults, null) to sources
}

/** 生成一轮回复：按联网搜索开关决定路径，返回 (结果, 来源列表) */
suspend fun generateReply(
client: VLMClient
): Pair<Result<VLMClient.StreamOutcome>, List<String>> {
if (!settings.webSearchEnabled) {
return streamOnce(client, buildMessagesJson(), null) to emptyList()
}
val first = streamOnce(client, buildMessagesJson(withSearchHint = true), webSearchToolJson())
val outcome = first.getOrNull()
if (outcome == null) {
val error = first.exceptionOrNull()
if (error is VLMClient.ToolUnsupportedException) {
// 模型不支持工具调用：清掉刚才的半截流式内容，改走判断兜底
streamingContent = ""
streamingReasoning = ""
return replyWithJudgedSearch(client)
}
return first to emptyList()
}
val call = outcome.toolCalls.firstOrNull { it.name == "web_search" }
?: return first to emptyList()
// 模型决定搜索：执行多引擎联网搜索，把结果以 tool 消息回喂，再流式生成正式回复
val callArgs = try { JSONObject(call.arguments) } catch (e: Exception) { JSONObject() }
val query = callArgs.optString("query")
.ifBlank { messages.lastOrNull { it.role == "user" }?.content ?: "" }
val region = SearchRegion.fromName(callArgs.optString("region"))
searchingNote = "正在联网搜索「$query」…"
var sources = emptyList<String>()
val toolContent = try {
val outcome = WebSearch.search(query, region)
sources = outcome.results.map { "${it.title}|${it.url}" }
streamingSources = sources
searchResultsText(query, outcome.results, outcome.engineLabel)
} catch (e: Exception) {
messages = messages + ChatMessage("system", "（${e.message}，先按已有知识回答）")
persist()
"联网搜索失败，原因：${e.message}。请如实告诉用户没搜到及这个原因，不要编造「网络抽风」之类借口，然后基于已有知识回答。"
}
searchingNote = null
streamingContent = ""
streamingReasoning = ""
val followUp = buildMessagesJson(withSearchHint = true)
followUp.put(JSONObject().apply {
put("role", "assistant")
put("content", outcome.content.ifBlank { JSONObject.NULL })
put("tool_calls", JSONArray().put(JSONObject().apply {
put("id", call.id)
put("type", "function")
put("function", JSONObject().apply {
put("name", call.name)
put("arguments", call.arguments)
})
}))
})
followUp.put(JSONObject().apply {
put("role", "tool")
put("tool_call_id", call.id)
put("content", toolContent)
})
return streamOnce(client, followUp, null) to sources
}

suspend fun requestReply(client: VLMClient, allowControl: Boolean) {
activeClient = client
streamingContent = ""
streamingReasoning = ""
searchingNote = null
streamingSources = emptyList()
val (result, sources) = try {
generateReply(client)
} catch (e: CancellationException) {
Result.failure<VLMClient.StreamOutcome>(e) to streamingSources
}
result.onSuccess { outcome ->
var text = outcome.content.trim()
var control: String? = null
val idx = text.indexOf(CONTROL_MARKER)
if (idx >= 0) {
control = text.substring(idx + CONTROL_MARKER.length)
.trim().lineSequence().firstOrNull()?.trim()
text = text.substring(0, idx).trim()
}
streamingContent = ""
streamingReasoning = ""
streamingSources = emptyList()
val reasoningText = outcome.reasoning.trim()
val thinkingOff = settings.thinkingLevel == ThinkingLevel.OFF.ordinal
if (text.isBlank() && reasoningText.isNotBlank()) {
// 部分模型把正文放在 reasoning_content 里：当正文展示，不算平台忽略关闭
text = reasoningText
}
if (text.isNotBlank()) {
// 本轮用量：优先 API 真实 usage，没有就本地估算并注明
val realUsage = outcome.usageIn != null && outcome.usageOut != null
val finalMsg = ChatMessage(
"assistant", text,
reasoning = if (text == reasoningText) null else reasoningText.ifBlank { null },
sources = sources,
thinkingIgnored = thinkingOff && reasoningText.isNotBlank() && text != reasoningText,
usageIn = outcome.usageIn ?: contextTokens(),
usageOut = outcome.usageOut ?: estimateTokens(text + reasoningText),
usageEstimated = !realUsage
)
// 流式气泡落成正式消息：预标记已播入场，避免整屏刷新式闪烁
seenMessageKeys.add("${finalMsg.timestamp}-${finalMsg.role}-${finalMsg.content.hashCode()}")
messages = messages + finalMsg
persist()
}
if (allowControl && !control.isNullOrBlank()) {
val instruction = control
messages = messages + ChatMessage("system", "（正在操控手机：$instruction）")
persist()
onControlRequest(instruction) { success, resultMessage ->
messages = messages + ChatMessage(
"system",
"（手机操作${if (success) "完成" else "未成功"}：$resultMessage）"
)
persist()
// 操控结束后让角色接着聊一句（这次不再触发操控）
stopRequested = false
GenerationManager.launch(context) {
isSending = true
try {
requestReply(buildClient(), allowControl = false)
} finally {
isSending = false
sendJob = null
activeClient = null
}
}
}
}
}.onFailure { e ->
if (stopRequested || e is CancellationException) {
// 用户点停止：已生成的部分保留成正式消息，不报失败
val partial = streamingContent.trim()
val partialReasoning = streamingReasoning.trim()
val partialSources = streamingSources
streamingContent = ""
streamingReasoning = ""
searchingNote = null
streamingSources = emptyList()
if (partial.isNotBlank() || partialReasoning.isNotBlank()) {
val partialMsg = ChatMessage(
"assistant", partial.ifBlank { "（已停止生成）" },
reasoning = partialReasoning.ifBlank { null },
sources = partialSources,
thinkingIgnored = settings.thinkingLevel == ThinkingLevel.OFF.ordinal && partialReasoning.isNotBlank()
)
seenMessageKeys.add("${partialMsg.timestamp}-${partialMsg.role}-${partialMsg.content.hashCode()}")
messages = messages + partialMsg
} else {
messages = messages + ChatMessage("system", "（已停止生成）")
}
persist()
} else {
streamingContent = ""
streamingReasoning = ""
searchingNote = null
streamingSources = emptyList()
messages = messages + ChatMessage("system", "（回复失败：${e.message}）")
persist()
}
}
}

// 自动跟随滚动：仅当用户就在底部附近时跟随；用户手动滑离底部后暂停跟随（回到底部按钮恢复），
// 流式结束不强制拉回。修复思考内容很长时被锁在思考顶部、往下滑立刻复位的问题。
fun isNearBottom(): Boolean {
val info = listState.layoutInfo
val last = info.visibleItemsInfo.lastOrNull() ?: return true
if (last.index < info.totalItemsCount - 1) {
return false
}
return last.offset + last.size <= info.viewportEndOffset + 160
}
// 平滑滚到底部：不能用 animateScrollToItem(index, Int.MAX_VALUE)——动画距离估算会整数溢出，
// 列表反而跳回最上面（用户真机报「一点发送跳到第一条」）。先定位到末项（已在附近则跳过），
// 再按实际像素差 animateScrollBy 对齐底部。
suspend fun scrollToBottomSmooth() {
val info = listState.layoutInfo
val total = info.totalItemsCount
if (total == 0) return
val lastVisible = info.visibleItemsInfo.lastOrNull()
if (lastVisible == null || lastVisible.index < total - 1) {
listState.animateScrollToItem(total - 1)
}
val info2 = listState.layoutInfo
val last = info2.visibleItemsInfo.lastOrNull() ?: return
if (last.index == total - 1) {
val delta = (last.offset + last.size - info2.viewportEndOffset + 24).toFloat()
if (delta > 1f) listState.animateScrollBy(delta)
}
}

LaunchedEffect(listState) {
snapshotFlow { listState.isScrollInProgress to isNearBottom() }
.collect { (scrolling, nearBottom) ->
if (nearBottom) {
followBottom = true
finishedDot = false
} else if (scrolling) {
followBottom = false
}
}
}

// 打开或切换到某个会话时，直接定位到最底部（一步到位，不走滚动动画）
LaunchedEffect(currentId) {
if (ChatRuntime.lastOpenedSessionId != currentId) {
ChatRuntime.lastOpenedSessionId = currentId
followBottom = true
if (messages.isNotEmpty()) {
listState.scrollToItem(messages.size - 1, Int.MAX_VALUE)
}
}
}

LaunchedEffect(streamingContent.length / 24, streamingReasoning.length / 24, searchingNote) {
if (isSending && followBottom && messages.isNotEmpty()) {
scrollToBottomSmooth()
}
}

LaunchedEffect(messages.size, isSending) {
// 生成开始/新用户消息：跟到底部；生成结束落正式消息：不强制拉底，保持当前位置不跳变
if (messages.isNotEmpty() && followBottom && (isSending || isNearBottom())) {
scrollToBottomSmooth()
}
}

// 启动一轮生成（发送/重新生成共用）
fun launchReply() {
stopRequested = false
GenerationManager.launch(context) {
isSending = true
try {
val client = buildClient()
requestReply(client, allowControl = true)
} finally {
isSending = false
sendJob = null
activeClient = null
// 输出完毕：用户不在底部才亮红点，在底部看着则视为已读
// （页面已销毁时 isNearBottom 不可信，由 finishedUnseen 在回来时补亮）
if (GenerationManager.chatVisible && !isNearBottom()) finishedDot = true
}
}
}

// 长按菜单动作
fun editMessage(index: Int) {
val msg = messages.getOrNull(index) ?: return
editingIndex = index
inputText = msg.content
pendingImage = msg.image
showThinkingPanel = false
}

fun regenerateMessage(index: Int) {
if (isSending) return
if (messages.getOrNull(index)?.role != "assistant") return
if (messages.subList(0, index).none { it.role == "user" }) return
messages = messages.subList(0, index)
if (coveredCount > index) {
coveredCount = 0
summary = ""
}
followBottom = true
finishedDot = false
persist()
if (settings.apiKey.isBlank() && settings.currentProviderId != "mai_ui") {
messages = messages + ChatMessage("system", "（还没配置 API：请先到「设置」里填好 API 地址和 Key）")
persist()
return
}
launchReply()
}

fun toggleFeedback(index: Int, value: Int) {
val msg = messages.getOrNull(index) ?: return
val next = if (msg.feedback == value) 0 else value
messages = messages.mapIndexed { i, m -> if (i == index) m.copy(feedback = next) else m }
persist()
}

// 右下角停止按钮：中断流式请求与搜索，已生成内容在 requestReply 里保留落盘
fun stopGeneration() {
if (!isSending) {
return
}
stopRequested = true
activeClient?.cancelStream()
WebSearch.cancelActive()
sendJob?.cancel()
}



fun send() {
val text = inputText.trim()
val img = pendingImage
if ((text.isEmpty() && img == null) || isSending) {
return
}
if (needCompress()) {
compressNote = "对话已达到上下文的 ${settings.compressionTriggerPercent}%，请先点上方「压缩对话」按钮再发送"
return
}
showThinkingPanel = false
inputText = ""
pendingImage = null
followBottom = true
finishedDot = false
keyboardController?.hide()
focusManager.clearFocus()
// 修改重发：从被修改的那条起截断，后面的消息移除，再按新内容生成
val editIdx = editingIndex
editingIndex = null
if (editIdx != null && editIdx in messages.indices) {
messages = messages.subList(0, editIdx)
if (coveredCount > editIdx) {
coveredCount = 0
summary = ""
}
}
messages = messages + ChatMessage("user", text, image = img)
persist()
if (settings.apiKey.isBlank() && settings.currentProviderId!= "mai_ui") {
messages = messages + ChatMessage("system", "（还没配置 API：请先到「设置」里填好 API 地址和 Key）")
persist()
return
}
launchReply()
}

ModalNavigationDrawer(
drawerState = drawerState,
drawerContent = {
ModalDrawerSheet(
modifier = Modifier.width(300.dp),
drawerContainerColor = colors.background
) {
SessionDrawerContent(
sessions = sessions,
currentId = currentId,
onSwitch = { id ->
switchSession(id)
scope.launch { drawerState.close()}
},
onNew = { newSession()},
onRename = { id, title -> renameSession(id, title)},
onTogglePin = { id -> togglePin(id)},
onDelete = { ids -> deleteSessions(ids)},
onOpenSettings = {
scope.launch { drawerState.close()}
onOpenSettings()
}
)
}
}
) {
Column(
modifier = Modifier
.fillMaxSize()
.background(colors.background)
.consumeWindowInsets(WindowInsets.navigationBars)
) {
// 顶栏：侧边栏按钮 + 当前会话标题 + 新建
Row(
modifier = Modifier
.fillMaxWidth()
.padding(horizontal = 8.dp, vertical = 6.dp)
.onGloballyPositioned { LaunchTargets.topBar = it.launchRect() },
verticalAlignment = Alignment.CenterVertically
) {
IconButton(onClick = { scope.launch { drawerState.open()}}) {
Icon(
imageVector = Icons.Default.Menu,
contentDescription = "会话列表",
tint = colors.textPrimary
)
}
Text(
text = currentSession.title,
fontSize = 17.sp,
fontWeight = FontWeight.Bold,
color = colors.textPrimary,
textAlign = TextAlign.Center,
maxLines = 1,
overflow = TextOverflow.Ellipsis,
modifier = Modifier.weight(1f)
)
IconButton(onClick = { newSession()}) {
Icon(
imageVector = Icons.Default.Edit,
contentDescription = "新建对话",
tint = colors.textPrimary
)
}
}

if (messages.isEmpty()) {
// 空状态（参考聊天类 App 的开场）
Box(
modifier = Modifier
.weight(1f)
.fillMaxWidth(),
contentAlignment = Alignment.Center
) {
Column(
horizontalAlignment = Alignment.CenterHorizontally,
modifier = Modifier.padding(horizontal = 32.dp)
) {
Text(
text = "嗨！今天想聊些什么？",
modifier = Modifier.onGloballyPositioned { LaunchTargets.greeting = it.launchRect() },
fontSize = 20.sp,
fontWeight = FontWeight.Medium,
color = colors.textPrimary
)
Spacer(modifier = Modifier.height(8.dp))
Text(
text = "在「设置」里填好角色设定，我就是你要的那个角色",
modifier = Modifier.onGloballyPositioned { LaunchTargets.sub1 = it.launchRect() },
fontSize = 13.sp,
color = colors.textHint,
textAlign = TextAlign.Center
)
Text(
text = "聊天中让我操作手机，我也会照做",
modifier = Modifier.onGloballyPositioned { LaunchTargets.sub2 = it.launchRect() },
fontSize = 13.sp,
color = colors.textHint
)
}
}
} else {
Box(
modifier = Modifier
.weight(1f)
.fillMaxWidth()
) {
LazyColumn(
state = listState,
modifier = Modifier
.fillMaxSize()
.padding(horizontal = 16.dp),
verticalArrangement = Arrangement.spacedBy(10.dp),
contentPadding = PaddingValues(vertical = 12.dp)
) {
itemsIndexed(
messages,
key = { _, msg -> "${msg.timestamp}-${msg.role}-${msg.content.hashCode()}" }
) { index, msg ->
// 全局动效（v1.16）：新消息淡入 + 轻微上移落定；旧消息上下移动时平滑跟位
Column(
modifier = Modifier
.animateItemPlacement(BanyuMotion.ItemPlacementSpring)
.enterOnce(seenMessageKeys, "${msg.timestamp}-${msg.role}-${msg.content.hashCode()}", 0)
.then(
if (msg.role == "user" || msg.role == "assistant") {
Modifier.combinedClickable(
onClick = {},
onLongClick = { if (!isSending) menuTargetIndex = index }
)
} else Modifier
)
) {
if (selectTextIndex == index) {
SelectionContainer {
ChatBubble(msg, settings.showThinking)
}
Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.End
) {
Text(
text = "选择文本中 · 完成",
fontSize = 12.sp,
color = colors.primary,
modifier = Modifier
.clip(RoundedCornerShape(8.dp))
.clickable { selectTextIndex = null }
.padding(horizontal = 8.dp, vertical = 4.dp)
)
}
} else {
ChatBubble(msg, settings.showThinking)
}
}
}
if (isSending) {
item {
StreamingBubble(
content = streamingContent,
reasoning = streamingReasoning,
searchingNote = searchingNote,
sources = streamingSources,
showThinking = settings.showThinking,
thinkingOff = settings.thinkingLevel == ThinkingLevel.OFF.ordinal
)
}
}
}
val totalItems = messages.size + if (isSending) 1 else 0
val showScrollDown by remember {
derivedStateOf {
val info = listState.layoutInfo
info.totalItemsCount > 0 &&
(info.visibleItemsInfo.lastOrNull()?.index ?: 0) < info.totalItemsCount - 1
}
}
if (showScrollDown || finishedDot) {
Box(
modifier = Modifier
.align(Alignment.BottomEnd)
.padding(end = 16.dp, bottom = 12.dp)
) {
Box(
modifier = Modifier
.size(42.dp)
.clip(CircleShape)
.background(colors.backgroundCard)
.clickable {
followBottom = true
finishedDot = false
scope.launch {
if (totalItems > 0) scrollToBottomSmooth()
}
},
contentAlignment = Alignment.Center
) {
Icon(
imageVector = Icons.Default.KeyboardArrowDown,
contentDescription = "回到底部",
tint = colors.textPrimary,
modifier = Modifier.size(26.dp)
)
}
// 输出完毕红点：右上角小圆点，点回到底部后消失
val dotScale by animateFloatAsState(
targetValue = if (finishedDot) 1f else 0f,
animationSpec = BanyuMotion.PressSpring,
label = "finishedDot"
)
if (dotScale > 0.01f) {
Box(
modifier = Modifier
.align(Alignment.TopEnd)
.offset(x = 2.dp, y = (-2).dp)
.size(11.dp)
.graphicsLayer {
scaleX = dotScale
scaleY = dotScale
}
.clip(CircleShape)
.background(Color(0xFFFF3B30))
)
}
}
}
}
}


// 长按消息菜单（仿 DeepSeek 深灰圆角卡；用户消息与模型消息菜单项不同）
val clipboard = LocalClipboardManager.current
menuTargetIndex?.let { idx ->
val msg = messages.getOrNull(idx)
if (msg == null) {
menuTargetIndex = null
} else {
MessageMenuDialog(
isUser = msg.role == "user",
feedback = msg.feedback,
onDismiss = { menuTargetIndex = null },
onCopy = {
clipboard.setText(AnnotatedString(msg.content))
Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
menuTargetIndex = null
},
onSelectText = {
selectTextIndex = idx
menuTargetIndex = null
},
onEdit = {
editMessage(idx)
menuTargetIndex = null
},
onRegenerate = {
menuTargetIndex = null
regenerateMessage(idx)
},
onFeedback = { value ->
toggleFeedback(idx, value)
menuTargetIndex = null
},
onUsage = {
usageTargetIndex = idx
menuTargetIndex = null
}
)
}
}
usageTargetIndex?.let { idx ->
val msg = messages.getOrNull(idx)
if (msg == null) {
usageTargetIndex = null
} else {
// 历史消息没存用量时现估：输入≈此前上下文，输出≈本条内容，注明约
val estimated = msg.usageIn == null || msg.usageOut == null || msg.usageEstimated
val usageIn = msg.usageIn ?: messages.subList(0, idx).sumOf { estimateTokens(it.content) }
val usageOut = msg.usageOut ?: estimateTokens(msg.content + (msg.reasoning ?: ""))
UsageDialog(
usageIn = usageIn,
usageOut = usageOut,
estimated = estimated,
onDismiss = { usageTargetIndex = null }
)
}
}

// 压缩提示条：达到触发线时出现，用户点了「压缩对话」才能继续发送
if (needCompress() || compressing || compressNote != null) {
Surface(
shape = RoundedCornerShape(16.dp),
color = colors.backgroundCard,
modifier = Modifier
.fillMaxWidth()
.padding(horizontal = 16.dp, vertical = 4.dp)
) {
Row(
modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
verticalAlignment = Alignment.CenterVertically
) {
Text(
text = compressNote ?: "对话已用约 ${contextPercent()}% 的上下文（上限约 ${formatTokens(settings.contextTokensFor(settings.model))} tokens），继续发送前需要压缩一次：较早的对话会总结成摘要，原文仍可在本页翻看。",
fontSize = 13.sp,
color = colors.textSecondary,
modifier = Modifier.weight(1f)
)
if (needCompress() || compressing) {
Spacer(modifier = Modifier.width(10.dp))
Button(
onClick = { doCompress()},
enabled = !compressing
) {
Text(text = if (compressing) "压缩中…" else "压缩对话", fontSize = 14.sp)
}
}
}
}
}

// 底部输入区（两行卡片：上面输入、下面功能行，仿 DeepSeek）
// 输入法避让：ime insets 扣除导航栏（Scaffold 已处理），输入框始终贴在键盘上方
Column(
modifier = Modifier
.fillMaxWidth()
.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))
) {
Column(
modifier = Modifier
.fillMaxWidth()
.padding(horizontal = 16.dp, vertical = 10.dp)
.clip(RoundedCornerShape(28.dp))
.background(colors.backgroundInput)
.onGloballyPositioned { LaunchTargets.input = it.launchRect() }
.padding(horizontal = 16.dp, vertical = 12.dp)
) {
if (pendingImage != null) {
val thumb = remember(pendingImage) { chatImageBitmap(context, pendingImage!!) }
Row(verticalAlignment = Alignment.CenterVertically) {
if (thumb != null) {
Image(
bitmap = thumb,
contentDescription = "待发送图片",
contentScale = ContentScale.Crop,
modifier = Modifier
.size(56.dp)
.clip(RoundedCornerShape(10.dp))
)
}
Spacer(modifier = Modifier.width(8.dp))
Text(
text = "已选一张图片，发送后对方就能看到",
fontSize = 12.sp,
color = colors.textHint,
modifier = Modifier.weight(1f)
)
Icon(
imageVector = Icons.Default.Close,
contentDescription = "移除图片",
tint = colors.textHint,
modifier = Modifier
.size(20.dp)
.clickable {
pendingImage?.let { deleteChatImage(context, it) }
pendingImage = null
}
)
}
Spacer(modifier = Modifier.height(10.dp))
}
if (editingIndex != null) {
Row(verticalAlignment = Alignment.CenterVertically) {
Text(
text = "正在修改这条消息，发送后从这里重新生成",
fontSize = 12.sp,
color = colors.primary,
modifier = Modifier.weight(1f)
)
Icon(
imageVector = Icons.Default.Close,
contentDescription = "取消修改",
tint = colors.textHint,
modifier = Modifier
.size(18.dp)
.clickable {
editingIndex = null
inputText = ""
pendingImage = null
}
)
}
Spacer(modifier = Modifier.height(8.dp))
}
BasicTextField(
value = inputText,
onValueChange = { inputText = it},
textStyle = TextStyle(
color = colors.textPrimary,
fontSize = 15.sp
),
cursorBrush = SolidColor(colors.primary),
keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
keyboardActions = KeyboardActions(onSend = { send() }),
modifier = Modifier.fillMaxWidth(),
decorationBox = { innerTextField ->
Box {
if (inputText.isEmpty()) {
Text(
text = "发消息",
color = colors.textHint,
fontSize = 15.sp
)
}
innerTextField()
}
}
)

Spacer(modifier = Modifier.height(12.dp))

// 底部功能行形变（用户 2026-12-12 定）：点思考按钮展开时，联网搜索 / + / 发送
// 动画灰飞烟灭（淡出+缩小），思考框从按钮位置动画挤过去占满输入卡全宽；
// 点标题行收起反向动画；点发送（键盘发送键）时思考框同样动画收回、消息照常发出。
// 单进度值驱动全部形变，内容按实际宽度测量，不重叠不挤压不跳动。
val thinkingProgress by animateFloatAsState(
targetValue = if (showThinkingPanel) 1f else 0f,
animationSpec = tween(380, easing = BanyuMotion.EaseOut),
label = "thinkingExpand"
)
val tp = thinkingProgress.coerceIn(0f, 1f)
val density = LocalDensity.current
var thinkingBtnX by remember { mutableStateOf(108f) }
var thinkingBtnW by remember { mutableStateOf(128f) }
var thinkingPanelH by remember { mutableStateOf(166f) }
val bottomAreaH by animateDpAsState(
targetValue = if (showThinkingPanel) thinkingPanelH.dp else 40.dp,
animationSpec = tween(380, easing = BanyuMotion.EaseOut),
label = "bottomAreaH"
)
BoxWithConstraints(
modifier = Modifier
.fillMaxWidth()
.height(bottomAreaH)
) {
val totalW = maxWidth
// 收起态层：联网搜索 + 思考按钮 + 右侧 +/发送
Row(
verticalAlignment = Alignment.CenterVertically,
modifier = Modifier
.fillMaxWidth()
.align(Alignment.BottomCenter)
) {
val searchOn = settings.webSearchEnabled
val searchAccent = Color(0xFF6E8BFF)
Surface(
shape = RoundedCornerShape(50),
color = when {
!searchOn -> colors.backgroundCard
colors.isDark -> colors.primary.copy(alpha = 0.22f)
else -> colors.primary
},
border = BorderStroke(
1.dp,
when {
searchOn && colors.isDark -> colors.primary.copy(alpha = 0.55f)
searchOn -> colors.primary
colors.isDark -> Color(0xFF3D3D3D)
else -> Color(0xFFE2E2E6)
}
),
modifier = Modifier
.graphicsLayer {
alpha = 1f - tp
scaleX = 1f - 0.35f * tp
scaleY = 1f - 0.35f * tp
}
.iosClickable(RoundedCornerShape(50)) {
if (!showThinkingPanel) onUpdateWebSearchEnabled(!searchOn)
}
) {
Row(
modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
verticalAlignment = Alignment.CenterVertically
) {
Icon(
imageVector = Icons.Default.Search,
contentDescription = null,
tint = when {
!searchOn -> colors.textSecondary
colors.isDark -> searchAccent
else -> Color.White
},
modifier = Modifier.size(14.dp)
)
Spacer(modifier = Modifier.width(4.dp))
Text(
text = "联网搜索",
fontSize = 13.sp,
fontWeight = if (searchOn) FontWeight.Bold else FontWeight.Normal,
color = when {
!searchOn -> colors.textSecondary
colors.isDark -> searchAccent
else -> Color.White
}
)
}
}
Spacer(modifier = Modifier.width(8.dp))
// 思考等级小按钮：展开时由下方思考框形变接管，本体先淡出
val levelLabel = ThinkingLevel.fromIndex(settings.thinkingLevel).label
Surface(
shape = RoundedCornerShape(16.dp),
color = colors.backgroundCard,
border = BorderStroke(
1.dp,
if (colors.isDark) Color(0xFF3D3D3D) else Color(0xFFE2E2E6)
),
modifier = Modifier
.onGloballyPositioned {
thinkingBtnX = it.positionInParent().x / density.density
thinkingBtnW = it.size.width / density.density
}
.graphicsLayer {
alpha = (1f - tp * 1.8f).coerceIn(0f, 1f)
scaleX = 1f - 0.15f * tp
scaleY = 1f - 0.15f * tp
}
.iosClickable(RoundedCornerShape(50)) {
if (!showThinkingPanel) showThinkingPanel = true
}
) {
Row(
modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
verticalAlignment = Alignment.CenterVertically
) {
Text(
text = buildAnnotatedString {
// 「思考 · 」保持原色，只有档位英文名用档位色
append("思考 · ")
withStyle(SpanStyle(color = thinkingLevelColor(ThinkingLevel.fromIndex(settings.thinkingLevel)))) {
append(levelLabel)
}
},
fontSize = 13.sp,
color = colors.textSecondary
)
Spacer(modifier = Modifier.width(2.dp))
Icon(
imageVector = Icons.Default.KeyboardArrowUp,
contentDescription = null,
tint = colors.textSecondary,
modifier = Modifier.size(14.dp)
)
}
}
Spacer(modifier = Modifier.weight(1f))
// 右侧：+ 圆形描边按钮、发送/停止按钮（展开思考时灰飞烟灭让位）
Row(
verticalAlignment = Alignment.CenterVertically,
modifier = Modifier.graphicsLayer {
alpha = 1f - tp
scaleX = 1f - 0.35f * tp
scaleY = 1f - 0.35f * tp
}
) {
Box(
modifier = Modifier
.requiredSize(40.dp)
.clip(CircleShape)
.border(
1.dp,
if (colors.isDark) Color(0xFF4A4A4A) else Color(0xFFD8D8DE),
CircleShape
)
.iosClickable(CircleShape) {
if (!showThinkingPanel) imagePicker.launch("image/*")
},
contentAlignment = Alignment.Center
) {
Icon(
imageVector = Icons.Default.Add,
contentDescription = "发送图片",
tint = colors.textPrimary,
modifier = Modifier.size(22.dp)
)
}
Spacer(modifier = Modifier.width(8.dp))
// 发送 ⇄ 停止：生成中变蓝色圆形+白色方块，点按立即停止
val canSend = (inputText.isNotBlank() || pendingImage != null) && !isSending
AnimatedContent(
targetState = isSending,
transitionSpec = {
(scaleIn(tween(180, easing = BanyuMotion.EaseOut), initialScale = 0.8f) +
fadeIn(tween(150))) togetherWith
(scaleOut(tween(150), targetScale = 0.8f) + fadeOut(tween(120)))
},
label = "sendStopSwitch"
) { sending ->
if (sending) {
Box(
modifier = Modifier
.requiredSize(40.dp)
.clip(CircleShape)
.background(colors.primary)
.iosClickable(CircleShape) {
if (!showThinkingPanel) stopGeneration()
},
contentAlignment = Alignment.Center
) {
Box(
modifier = Modifier
.size(15.dp)
.clip(RoundedCornerShape(4.dp))
.background(Color.White)
)
}
} else {
Box(
modifier = Modifier
.requiredSize(40.dp)
.clip(CircleShape)
.background(if (canSend) colors.primary else colors.backgroundCard)
.then(
if (canSend) Modifier.iosClickable(CircleShape) { send() } else Modifier
),
contentAlignment = Alignment.Center
) {
Icon(
imageVector = Icons.Default.KeyboardArrowUp,
contentDescription = "发送",
tint = if (canSend) Color.White else colors.textHint,
modifier = Modifier.size(20.dp)
)
}
}
}
}
}
// 展开态层：思考框从按钮位置长宽、挤过去占满全宽
if (showThinkingPanel || tp > 0.01f) {
val panelW = (thinkingBtnW + (totalW.value - thinkingBtnW) * tp).dp
val panelX = (thinkingBtnX * (1f - tp)).dp
Surface(
shape = RoundedCornerShape((16f + 4f * tp).dp),
color = colors.backgroundCard,
modifier = Modifier
.align(Alignment.BottomStart)
.offset(x = panelX)
.width(panelW)
.height(bottomAreaH)
.graphicsLayer {
alpha = (0.35f + 0.65f * tp).coerceIn(0f, 1f)
}
) {
Column(
modifier = Modifier
.fillMaxWidth()
.wrapContentHeight(unbounded = true)
.onSizeChanged {
if (tp > 0.5f) thinkingPanelH = it.height / density.density
}
.padding(horizontal = 14.dp, vertical = 10.dp)
.graphicsLayer {
alpha = ((tp - 0.3f) / 0.7f).coerceIn(0f, 1f)
}
) {
Row(
verticalAlignment = Alignment.CenterVertically,
modifier = Modifier
.clip(RoundedCornerShape(12.dp))
.iosClickable(RoundedCornerShape(12.dp)) { showThinkingPanel = false }
.padding(vertical = 2.dp)
) {
Column(
modifier = Modifier
.weight(1f)
.padding(end = 8.dp)
) {
Text(text = "展示思考内容", fontSize = 14.sp, color = colors.textPrimary)
Text(
text = "默认关闭，不打扰角色扮演氛围",
fontSize = 12.sp,
color = colors.textHint,
maxLines = 1,
overflow = TextOverflow.Ellipsis
)
}
Switch(
checked = settings.showThinking,
onCheckedChange = { if (showThinkingPanel) onUpdateShowThinking(it) },
colors = SwitchDefaults.colors(
checkedThumbColor = Color.White,
checkedTrackColor = colors.primary,
uncheckedThumbColor = colors.textHint,
uncheckedTrackColor = colors.surfaceVariant,
uncheckedBorderColor = Color.Transparent
)
)
Spacer(modifier = Modifier.width(2.dp))
Icon(
imageVector = Icons.Default.KeyboardArrowDown,
contentDescription = "收起思考等级",
tint = colors.textSecondary,
modifier = Modifier.size(20.dp)
)
}
Spacer(modifier = Modifier.height(4.dp))
ThinkingSlider(
level = ThinkingLevel.fromIndex(settings.thinkingLevel),
onLevelChange = { onUpdateThinkingLevel(it.ordinal) }
)
}
if (!showThinkingPanel) {
// 收起动画期间挡住思考框触摸，避免误触开关/滑块
Box(
modifier = Modifier
.matchParentSize()
.clickable(
indication = null,
interactionSource = remember { MutableInteractionSource() }
) {}
)
}
}
}
}
}
}
}
}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionDrawerContent(
sessions: List<ChatSession>,
currentId: String?,
onSwitch: (String) -> Unit,
onNew: () -> Unit,
onRename: (String, String) -> Unit,
onTogglePin: (String) -> Unit,
onDelete: (Set<String>) -> Unit,
onOpenSettings: () -> Unit
) {
val colors = BaoziTheme.colors
var query by remember { mutableStateOf("")}
var menuSession by remember { mutableStateOf<ChatSession?>(null)}
var exportTarget by remember { mutableStateOf<ChatSession?>(null)}
val drawerContext = LocalContext.current
var renameTarget by remember { mutableStateOf<ChatSession?>(null)}
var renameText by remember { mutableStateOf("")}
var deleteTarget by remember { mutableStateOf<ChatSession?>(null)}
var multiSelectMode by remember { mutableStateOf(false)}
var selectedIds by remember { mutableStateOf<Set<String>>(emptySet())}
var showDeleteSelectedDialog by remember { mutableStateOf(false)}

val filtered = sessions.filter { session ->
if (query.isBlank()) {
true
} else {
session.title.contains(query, ignoreCase = true) ||
session.messages.any { it.content.contains(query, ignoreCase = true)}
}
}
val pinned = filtered.filter { it.pinned}.sortedByDescending { it.updatedAt}
val normal = filtered.filter {!it.pinned}.sortedByDescending { it.updatedAt}
val groups = mutableListOf<Pair<String, List<ChatSession>>>()
if (pinned.isNotEmpty()) {
groups.add("置顶" to pinned)
}
for (label in listOf("今天", "昨天", "7天内", "更早")) {
val inGroup = normal.filter { timeGroupLabel(it.updatedAt) == label}
if (inGroup.isNotEmpty()) {
groups.add(label to inGroup)
}
}

Column(modifier = Modifier.fillMaxSize()) {
// 搜索框
Box(
modifier = Modifier
.fillMaxWidth()
.padding(horizontal = 16.dp, vertical = 12.dp)
.clip(RoundedCornerShape(20.dp))
.background(colors.backgroundCard)
.padding(horizontal = 14.dp, vertical = 10.dp)
) {
Row(verticalAlignment = Alignment.CenterVertically) {
Icon(
imageVector = Icons.Default.Search,
contentDescription = null,
tint = colors.textHint,
modifier = Modifier.size(18.dp)
)
Spacer(modifier = Modifier.width(8.dp))
BasicTextField(
value = query,
onValueChange = { query = it},
singleLine = true,
textStyle = TextStyle(color = colors.textPrimary, fontSize = 14.sp),
cursorBrush = SolidColor(colors.primary),
modifier = Modifier.weight(1f),
decorationBox = { innerTextField ->
Box {
if (query.isEmpty()) {
Text("搜索对话内容…", color = colors.textHint, fontSize = 14.sp)
}
innerTextField()
}
}
)
if (query.isNotEmpty()) {
IconButton(
onClick = { query = ""},
modifier = Modifier.size(20.dp)
) {
Icon(
imageVector = Icons.Default.Close,
contentDescription = "清空搜索",
tint = colors.textHint,
modifier = Modifier.size(16.dp)
)
}
}
}
}

if (multiSelectMode) {
// 多选模式顶栏
Row(
modifier = Modifier
.fillMaxWidth()
.padding(horizontal = 16.dp, vertical = 4.dp),
verticalAlignment = Alignment.CenterVertically
) {
Text(
text = "已选 ${selectedIds.size} 个",
fontSize = 14.sp,
color = colors.textPrimary,
modifier = Modifier.weight(1f)
)
TextButton(
onClick = { if (selectedIds.isNotEmpty()) showDeleteSelectedDialog = true},
enabled = selectedIds.isNotEmpty()
) {
Text("删除", color = colors.error)
}
TextButton(onClick = {
multiSelectMode = false
selectedIds = emptySet()
}) {
Text("取消", color = colors.textSecondary)
}
}
} else {
// 新建对话
Row(
modifier = Modifier
.fillMaxWidth()
.padding(horizontal = 16.dp, vertical = 4.dp),
verticalAlignment = Alignment.CenterVertically
) {
TextButton(onClick = onNew) {
Icon(
imageVector = Icons.Default.Add,
contentDescription = null,
tint = colors.primary,
modifier = Modifier.size(18.dp)
)
Spacer(modifier = Modifier.width(4.dp))
Text("新建对话", color = colors.primary, fontSize = 15.sp)
}
}
}

// 会话列表（按时间分组）
LazyColumn(
modifier = Modifier
.weight(1f)
.fillMaxWidth()
) {
for ((label, groupSessions) in groups) {
item(key = "header-$label") {
Text(
text = label,
fontSize = 12.sp,
color = colors.textHint,
modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
)
}
items(groupSessions, key = { it.id}) { session ->
val isCurrent = session.id == currentId
val rowSource = remember { MutableInteractionSource() }
val rowIndication = LocalIndication.current
Box(modifier = Modifier.animateItemPlacement(BanyuMotion.ItemPlacementSpring)) {
Row(
modifier = Modifier
.fillMaxWidth()
.padding(horizontal = 8.dp, vertical = 2.dp)
.iosPressScale(rowSource)
.clip(RoundedCornerShape(12.dp))
.background(if (isCurrent) colors.backgroundCard else Color.Transparent)
.combinedClickable(
interactionSource = rowSource,
indication = rowIndication,
onClick = {
if (multiSelectMode) {
selectedIds = if (session.id in selectedIds) {
selectedIds - session.id
} else {
selectedIds + session.id
}
} else {
onSwitch(session.id)
}
},
onLongClick = {
if (!multiSelectMode) {
menuSession = session
}
}
)
.padding(horizontal = 12.dp, vertical = 12.dp),
verticalAlignment = Alignment.CenterVertically
) {
if (multiSelectMode) {
Checkbox(
checked = session.id in selectedIds,
onCheckedChange = { checked ->
selectedIds = if (checked) {
selectedIds + session.id
} else {
selectedIds - session.id
}
},
modifier = Modifier.size(22.dp)
)
Spacer(modifier = Modifier.width(8.dp))
}
Text(
text = session.title,
fontSize = 15.sp,
color = colors.textPrimary,
maxLines = 1,
overflow = TextOverflow.Ellipsis,
modifier = Modifier.weight(1f)
)
if (session.pinned) {
Spacer(modifier = Modifier.width(6.dp))
Icon(
imageVector = Icons.Default.Star,
contentDescription = "已置顶",
tint = colors.primary,
modifier = Modifier.size(14.dp)
)
}
}

// 长按菜单：重命名 / 置顶 / 多选 / 删除
DropdownMenu(
expanded = menuSession?.id == session.id,
onDismissRequest = { menuSession = null},
modifier = Modifier.background(colors.surfaceVariant)
) {
DropdownMenuItem(
text = { Text("重命名", color = colors.textPrimary)},
leadingIcon = {
Icon(Icons.Default.Edit, contentDescription = null, tint = colors.textSecondary)
},
onClick = {
renameText = session.title
renameTarget = session
menuSession = null
}
)
DropdownMenuItem(
text = { Text(if (session.pinned) "取消置顶" else "置顶", color = colors.textPrimary)},
leadingIcon = {
Icon(Icons.Default.Star, contentDescription = null, tint = colors.textSecondary)
},
onClick = {
onTogglePin(session.id)
menuSession = null
}
)
DropdownMenuItem(
text = { Text("导出对话", color = colors.textPrimary)},
leadingIcon = {
Icon(Icons.Default.Share, contentDescription = null, tint = colors.textSecondary)
},
onClick = {
exportTarget = session
menuSession = null
}
)
DropdownMenuItem(
text = { Text("多选", color = colors.textPrimary)},
leadingIcon = {
Icon(Icons.Default.Check, contentDescription = null, tint = colors.textSecondary)
},
onClick = {
multiSelectMode = true
selectedIds = setOf(session.id)
menuSession = null
}
)
DropdownMenuItem(
text = { Text("删除", color = colors.error)},
leadingIcon = {
Icon(Icons.Default.Delete, contentDescription = null, tint = colors.error)
},
onClick = {
deleteTarget = session
menuSession = null
}
)
}
}
}
}
if (groups.isEmpty()) {
item {
Text(
text = "没有找到对话",
fontSize = 14.sp,
color = colors.textHint,
modifier = Modifier.padding(16.dp)
)
}
}
}

// 底部：账号位样式的设置入口（点开进设置页，仿 DeepSeek 左下角）
Row(
modifier = Modifier
.fillMaxWidth()
.clickable { onOpenSettings()}
.padding(horizontal = 16.dp, vertical = 12.dp),
verticalAlignment = Alignment.CenterVertically
) {
Box(
modifier = Modifier
.size(38.dp)
.clip(CircleShape)
.background(colors.backgroundCard),
contentAlignment = Alignment.Center
) {
Icon(
imageVector = Icons.Default.Settings,
contentDescription = "设置",
tint = colors.textPrimary,
modifier = Modifier.size(20.dp)
)
}
Spacer(modifier = Modifier.width(12.dp))
Text(
text = "设置",
fontSize = 15.sp,
fontWeight = FontWeight.Medium,
color = colors.textPrimary,
modifier = Modifier.weight(1f)
)
Text(
text = "···",
fontSize = 18.sp,
fontWeight = FontWeight.Bold,
color = colors.textSecondary
)
}
}

// 导出格式选择（Markdown / JSON / DeepSeek 格式，走系统分享）
if (exportTarget!= null) {
AlertDialog(
onDismissRequest = { exportTarget = null},
containerColor = colors.backgroundCard,
title = { Text("导出对话", color = colors.textPrimary)},
text = {
Column {
Text(
"选择导出格式，生成后通过系统分享保存或发送。",
color = colors.textSecondary,
fontSize = 13.sp
)
Spacer(modifier = Modifier.height(8.dp))
ExportFormat.values().forEach { format ->
Row(
modifier = Modifier
.fillMaxWidth()
.clip(RoundedCornerShape(12.dp))
.clickable {
exportTarget?.let { target ->
ChatExporter.share(drawerContext, listOf(target), format, target.title)
}
exportTarget = null
}
.padding(horizontal = 12.dp, vertical = 12.dp),
verticalAlignment = Alignment.CenterVertically
) {
Text(
text = format.label,
fontSize = 15.sp,
color = colors.textPrimary,
modifier = Modifier.weight(1f)
)
Text(
text = when (format) {
ExportFormat.MARKDOWN -> "直接阅读"
ExportFormat.JSON -> "通用数据"
ExportFormat.DEEPSEEK -> "可再导回伴语"
},
fontSize = 12.sp,
color = colors.textHint
)
}
}
}
},
confirmButton = {},
dismissButton = {
TextButton(onClick = { exportTarget = null}) {
Text("取消", color = colors.textSecondary)
}
}
)
}

// 重命名对话框
if (renameTarget!= null) {
AlertDialog(
onDismissRequest = { renameTarget = null},
containerColor = colors.backgroundCard,
title = { Text("重命名对话", color = colors.textPrimary)},
text = {
OutlinedTextField(
value = renameText,
onValueChange = { renameText = it},
singleLine = true,
textStyle = TextStyle(color = colors.textPrimary, fontSize = 15.sp)
)
},
confirmButton = {
TextButton(onClick = {
renameTarget?.let { onRename(it.id, renameText)}
renameTarget = null
}) {
Text("确定", color = colors.primary)
}
},
dismissButton = {
TextButton(onClick = { renameTarget = null}) {
Text("取消", color = colors.textSecondary)
}
}
)
}

// 删除单个对话确认
if (deleteTarget!= null) {
AlertDialog(
onDismissRequest = { deleteTarget = null},
containerColor = colors.backgroundCard,
title = { Text("删除对话", color = colors.textPrimary)},
text = {
Text(
"确定要删除「${deleteTarget?.title}」吗？删除后无法恢复。",
color = colors.textSecondary,
fontSize = 14.sp
)
},
confirmButton = {
TextButton(onClick = {
deleteTarget?.let { onDelete(setOf(it.id))}
deleteTarget = null
}) {
Text("删除", color = colors.error)
}
},
dismissButton = {
TextButton(onClick = { deleteTarget = null}) {
Text("取消", color = colors.textSecondary)
}
}
)
}

// 多选删除确认
if (showDeleteSelectedDialog) {
AlertDialog(
onDismissRequest = { showDeleteSelectedDialog = false},
containerColor = colors.backgroundCard,
title = { Text("删除对话", color = colors.textPrimary)},
text = {
Text(
"确定要删除选中的 ${selectedIds.size} 个对话吗？删除后无法恢复。",
color = colors.textSecondary,
fontSize = 14.sp
)
},
confirmButton = {
TextButton(onClick = {
onDelete(selectedIds)
selectedIds = emptySet()
multiSelectMode = false
showDeleteSelectedDialog = false
}) {
Text("删除", color = colors.error)
}
},
dismissButton = {
TextButton(onClick = { showDeleteSelectedDialog = false}) {
Text("取消", color = colors.textSecondary)
}
}
)
}
}

/** 把用户选的图片复制进应用私有目录（最长边压到 1280，存 JPEG），返回文件名；失败返回 null */
private suspend fun saveChatImage(context: android.content.Context, uri: Uri): String? =
withContext(Dispatchers.IO) {
try {
val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
?: return@withContext null
val scale = minOf(1f, 1280f / maxOf(bmp.width, bmp.height))
val out = if (scale < 1f) {
Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
} else {
bmp
}
val dir = File(context.filesDir, "chat_images").apply { mkdirs() }
val name = UUID.randomUUID().toString() + ".jpg"
File(dir, name).outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }
name
} catch (e: Exception) {
null
}
}

/** 读取聊天图片为位图（气泡/预览展示用） */
private fun chatImageBitmap(context: android.content.Context, name: String) =
try {
val f = File(context.filesDir, "chat_images/$name")
if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
} catch (e: Exception) {
null
}

/** 把聊天图片编码成 data URL，发给视觉模型用 */
private fun chatImageDataUrl(context: android.content.Context, name: String): String? =
try {
val f = File(context.filesDir, "chat_images/$name")
if (!f.exists()) {
null
} else {
"data:image/jpeg;base64," + Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
}
} catch (e: Exception) {
null
}

private fun deleteChatImage(context: android.content.Context, name: String) {
try {
File(context.filesDir, "chat_images/$name").delete()
} catch (e: Exception) {
}
}

/** 思考过程展示（可折叠）；showThinking 关闭时不渲染，默认不打扰氛围 */
@Composable
private fun ReasoningBlock(reasoning: String, initiallyExpanded: Boolean, hardReturned: Boolean = false) {
val colors = BaoziTheme.colors
var expanded by remember(reasoning.length / 200) { mutableStateOf(initiallyExpanded) }
Column(
modifier = Modifier
.fillMaxWidth()
.clip(RoundedCornerShape(12.dp))
.background(colors.backgroundCard.copy(alpha = 0.55f))
.padding(horizontal = 12.dp, vertical = 8.dp)
) {
Row(
modifier = Modifier
.fillMaxWidth()
.clickable { expanded = !expanded },
verticalAlignment = Alignment.CenterVertically
) {
Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
Text(
text = "思考过程",
fontSize = 12.sp,
color = colors.textHint
)
if (hardReturned) {
Text(
text = "（平台硬返回）",
fontSize = 11.sp,
color = colors.textHint
)
}
}
Icon(
imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
contentDescription = if (expanded) "收起思考过程" else "展开思考过程",
tint = colors.textHint,
modifier = Modifier.size(16.dp)
)
}
AnimatedVisibility(
visible = expanded,
enter = expandVertically(BanyuMotion.SizeSpring) + fadeIn(tween(180, easing = BanyuMotion.EaseOut)),
exit = shrinkVertically(BanyuMotion.SizeSpring) + fadeOut(tween(140))
) {
Text(
text = reasoning,
fontSize = 13.sp,
color = colors.textSecondary,
modifier = Modifier.padding(top = 6.dp)
)
}
}
}

/** 来源条目解析：存储格式 "标题|链接" */
private fun parseSource(source: String): Pair<String, String?> {
val parts = source.split("|", limit = 2)
return (parts.getOrNull(0) ?: source) to parts.getOrNull(1)
}

private fun domainOf(url: String?): String =
try {
Uri.parse(url).host ?: (url ?: "")
} catch (e: Exception) {
url ?: ""
}

/**
 * DeepSeek 式搜索呈现：回答上方一行「搜索到 N 个网页 >」，
 * 点开展开来源列表（序号/标题/域名，点击打开浏览器），再点收起。
 */
@Composable
private fun SearchSourcesHeader(sources: List<String>) {
val colors = BaoziTheme.colors
val context = LocalContext.current
var expanded by remember(sources) { mutableStateOf(false) }
val chevronRotation by animateFloatAsState(
targetValue = if (expanded) 90f else 0f,
animationSpec = tween(220, easing = BanyuMotion.EaseOut),
label = "searchChevron"
)
Column(modifier = Modifier.fillMaxWidth()) {
Row(
verticalAlignment = Alignment.CenterVertically,
modifier = Modifier
.clip(RoundedCornerShape(8.dp))
.clickable { expanded = !expanded }
.padding(vertical = 4.dp, horizontal = 2.dp)
) {
Text(
text = "搜索到 ${sources.size} 个网页",
fontSize = 14.sp,
color = colors.textSecondary
)
Spacer(modifier = Modifier.width(2.dp))
Icon(
imageVector = Icons.Default.KeyboardArrowRight,
contentDescription = if (expanded) "收起搜索来源" else "展开搜索来源",
tint = colors.textSecondary,
modifier = Modifier
.size(18.dp)
.graphicsLayer { rotationZ = chevronRotation }
)
}
AnimatedVisibility(
visible = expanded,
enter = expandVertically(BanyuMotion.SizeSpring) + fadeIn(tween(180, easing = BanyuMotion.EaseOut)),
exit = shrinkVertically(BanyuMotion.SizeSpring) + fadeOut(tween(140))
) {
Column(modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)) {
sources.forEachIndexed { index, source ->
val (title, url) = parseSource(source)
Row(
verticalAlignment = Alignment.Top,
modifier = Modifier
.fillMaxWidth()
.clip(RoundedCornerShape(8.dp))
.clickable(enabled = url != null) {
try {
context.startActivity(
android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))
)
} catch (e: Exception) {
}
}
.padding(vertical = 5.dp, horizontal = 2.dp)
) {
Text(
text = "${index + 1}",
fontSize = 12.sp,
color = colors.textHint,
modifier = Modifier.width(22.dp).padding(top = 1.dp)
)
Column(modifier = Modifier.weight(1f)) {
Text(
text = title,
fontSize = 13.sp,
color = colors.textPrimary,
maxLines = 1,
overflow = TextOverflow.Ellipsis
)
if (!url.isNullOrBlank()) {
Text(
text = domainOf(url),
fontSize = 11.sp,
color = colors.textHint,
maxLines = 1,
overflow = TextOverflow.Ellipsis
)
}
}
}
}
}
}
}
}

/** 回答末尾引用角标小方块（DeepSeek 式）：优先列模型实际标注的 [n]，没有标记则列全部来源 */
@Composable
private fun CitationChips(content: String, sources: List<String>) {
val colors = BaoziTheme.colors
val context = LocalContext.current
val cited = remember(content, sources) {
val found = Regex("\\[(\\d+)\\]").findAll(content)
.mapNotNull { it.groupValues[1].toIntOrNull() }
.filter { it in 1..sources.size }
.distinct()
.toList()
if (found.isNotEmpty()) found else sources.indices.map { it + 1 }
}
if (cited.isEmpty()) return
Column(
verticalArrangement = Arrangement.spacedBy(4.dp),
modifier = Modifier.padding(top = 6.dp)
) {
cited.chunked(10).forEach { rowIndices ->
Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
rowIndices.forEach { n ->
val url = parseSource(sources[n - 1]).second
Surface(
shape = RoundedCornerShape(6.dp),
color = colors.backgroundCard,
border = BorderStroke(0.5.dp, colors.surfaceVariant),
modifier = Modifier.clickable(enabled = url != null) {
try {
context.startActivity(
android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))
)
} catch (e: Exception) {
}
}
) {
Text(
text = "$n",
fontSize = 11.sp,
color = colors.textSecondary,
modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
)
}
}
}
}
}
}

/** 正文里的 [n] 引用标记渲染成角标样式（小字 + 底色）；无来源时原样返回 */
private fun citedAnnotatedText(
content: String,
sourceCount: Int,
chipBackground: Color,
chipForeground: Color
): androidx.compose.ui.text.AnnotatedString {
if (sourceCount == 0) return buildAnnotatedString { append(content) }
val regex = Regex("\\[(\\d+)\\]")
if (!regex.containsMatchIn(content)) return buildAnnotatedString { append(content) }
return buildAnnotatedString {
var last = 0
for (match in regex.findAll(content)) {
val n = match.groupValues[1].toIntOrNull()
if (n == null || n !in 1..sourceCount) continue
append(content.substring(last, match.range.first))
withStyle(
SpanStyle(
background = chipBackground,
color = chipForeground,
fontSize = 11.sp
)
) {
append(" $n ")
}
last = match.range.last + 1
}
append(content.substring(last))
}
}

/** 流式输出中的气泡：搜索提示 / 思考过程 / 正文边生成边显示 */
@Composable
private fun StreamingBubble(
content: String,
reasoning: String,
searchingNote: String?,
sources: List<String> = emptyList(),
showThinking: Boolean,
thinkingOff: Boolean = false
) {
val colors = BaoziTheme.colors
Column(
modifier = Modifier.fillMaxWidth()
) {
if (searchingNote != null) {
Text(
text = "正在搜索…",
fontSize = 14.sp,
color = colors.textSecondary,
modifier = Modifier.padding(vertical = 4.dp)
)
} else if (sources.isNotEmpty()) {
SearchSourcesHeader(sources)
Spacer(modifier = Modifier.height(4.dp))
}
if (showThinking && reasoning.isNotBlank()) {
// Off 档平台硬返回思维链：照常展示，标题旁注明（平台硬返回）
ReasoningBlock(reasoning = reasoning, initiallyExpanded = true, hardReturned = thinkingOff)
Spacer(modifier = Modifier.height(6.dp))
}
if (content.isNotBlank()) {
Text(
text = citedAnnotatedText(content, sources.size, colors.backgroundCard, colors.textSecondary),
fontSize = 15.sp,
color = colors.textPrimary,
modifier = Modifier
.widthIn(max = 340.dp)
.padding(vertical = 2.dp)
)
if (sources.isNotEmpty()) {
CitationChips(content, sources)
}
} else if (searchingNote == null && sources.isEmpty()) {
Text(
text = "正在输入…",
fontSize = 14.sp,
color = colors.textHint,
modifier = Modifier.padding(vertical = 4.dp)
)
}
}
}

@Composable
private fun ChatBubble(msg: ChatMessage, showThinking: Boolean = false) {
val colors = BaoziTheme.colors
val context = LocalContext.current
when (msg.role) {
"user" -> {
// 用户消息：浅灰蓝气泡（DeepSeek 式）
Box(
modifier = Modifier.fillMaxWidth(),
contentAlignment = Alignment.CenterEnd
) {
Surface(
shape = RoundedCornerShape(18.dp),
color = colors.backgroundInput,
modifier = Modifier.widthIn(max = 300.dp)
) {
Column {
val imgName = msg.image
if (imgName != null) {
val bmp = remember(imgName) { chatImageBitmap(context, imgName) }
if (bmp != null) {
Image(
bitmap = bmp,
contentDescription = "图片",
contentScale = ContentScale.Crop,
modifier = Modifier
.padding(start = 6.dp, top = 6.dp, end = 6.dp)
.widthIn(max = 288.dp)
.height(190.dp)
.clip(RoundedCornerShape(12.dp))
)
}
}
if (msg.content.isNotBlank()) {
Text(
text = msg.content,
fontSize = 15.sp,
color = colors.textPrimary,
modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
)
}
}
}
}
}
"assistant" -> {
// 助手消息：无气泡纯文本（DeepSeek 式）；搜索来源在回答上方一行、引用角标在末尾，思考过程按开关展示
Column(modifier = Modifier.fillMaxWidth()) {
if (msg.sources.isNotEmpty()) {
SearchSourcesHeader(msg.sources)
Spacer(modifier = Modifier.height(4.dp))
}
if (showThinking && !msg.reasoning.isNullOrBlank()) {
// 与流式态一致保持展开，避免输出完高度塌陷跳变；Off 硬返回带标记
ReasoningBlock(reasoning = msg.reasoning, initiallyExpanded = true, hardReturned = msg.thinkingIgnored)
Spacer(modifier = Modifier.height(6.dp))
}
Text(
text = citedAnnotatedText(msg.content, msg.sources.size, colors.backgroundCard, colors.textSecondary),
fontSize = 15.sp,
color = colors.textPrimary,
modifier = Modifier
.widthIn(max = 340.dp)
.padding(vertical = 2.dp)
)
if (msg.sources.isNotEmpty()) {
CitationChips(msg.content, msg.sources)
}
if (msg.feedback != 0) {
Text(
text = if (msg.feedback > 0) "已喜欢" else "已不喜欢",
fontSize = 11.sp,
color = if (msg.feedback > 0) colors.primary else colors.textHint,
modifier = Modifier.padding(top = 4.dp)
)
}
}
}
else -> {
Text(
text = msg.content,
fontSize = 12.sp,
color = colors.textHint,
textAlign = TextAlign.Center,
modifier = Modifier
.fillMaxWidth()
.padding(vertical = 2.dp)
)
}
}
}

/** 长按菜单小图标（线条风，Canvas 手绘，避免引入图标扩展包） */
@Composable
private fun MenuGlyph(kind: String, tint: Color) {
Canvas(modifier = Modifier.size(22.dp)) {
val s = size.minDimension
val stroke = Stroke(width = s * 0.075f, cap = StrokeCap.Round)
when (kind) {
"copy" -> {
drawRoundRect(
color = tint,
topLeft = Offset(s * 0.34f, s * 0.14f),
size = Size(s * 0.52f, s * 0.52f),
cornerRadius = CornerRadius(s * 0.10f),
style = stroke
)
drawRoundRect(
color = tint,
topLeft = Offset(s * 0.14f, s * 0.34f),
size = Size(s * 0.52f, s * 0.52f),
cornerRadius = CornerRadius(s * 0.10f),
style = stroke
)
}
"select" -> {
drawLine(tint, Offset(s * 0.28f, s * 0.16f), Offset(s * 0.72f, s * 0.16f), s * 0.075f, StrokeCap.Round)
drawLine(tint, Offset(s * 0.28f, s * 0.84f), Offset(s * 0.72f, s * 0.84f), s * 0.075f, StrokeCap.Round)
drawLine(tint, Offset(s * 0.50f, s * 0.16f), Offset(s * 0.50f, s * 0.84f), s * 0.075f, StrokeCap.Round)
}
"like", "dislike" -> {
val flip = if (kind == "like") 1f else -1f
val cy = s * 0.5f
val path = Path().apply {
moveTo(s * 0.30f, cy + flip * s * 0.30f)
lineTo(s * 0.30f, cy - flip * s * 0.02f)
lineTo(s * 0.48f, cy - flip * s * 0.34f)
quadraticBezierTo(s * 0.62f, cy - flip * s * 0.36f, s * 0.58f, cy - flip * s * 0.10f)
lineTo(s * 0.82f, cy - flip * s * 0.10f)
quadraticBezierTo(s * 0.90f, cy - flip * s * 0.08f, s * 0.86f, cy + flip * s * 0.08f)
lineTo(s * 0.80f, cy + flip * s * 0.30f)
close()
}
drawPath(path, tint, style = stroke)
drawLine(
tint,
Offset(s * 0.16f, cy + flip * s * 0.30f),
Offset(s * 0.16f, cy - flip * s * 0.02f),
s * 0.075f, StrokeCap.Round
)
}
"usage" -> {
drawOval(
color = tint,
topLeft = Offset(s * 0.16f, s * 0.12f),
size = Size(s * 0.68f, s * 0.26f),
style = stroke
)
drawLine(tint, Offset(s * 0.16f, s * 0.25f), Offset(s * 0.16f, s * 0.75f), s * 0.075f, StrokeCap.Round)
drawLine(tint, Offset(s * 0.84f, s * 0.25f), Offset(s * 0.84f, s * 0.75f), s * 0.075f, StrokeCap.Round)
drawArc(
color = tint,
startAngle = 0f,
sweepAngle = 180f,
useCenter = false,
topLeft = Offset(s * 0.16f, s * 0.37f),
size = Size(s * 0.68f, s * 0.26f),
style = stroke
)
drawArc(
color = tint,
startAngle = 0f,
sweepAngle = 180f,
useCenter = false,
topLeft = Offset(s * 0.16f, s * 0.62f),
size = Size(s * 0.68f, s * 0.26f),
style = stroke
)
}
}
}
}

/**
 * 长按消息菜单：仿 DeepSeek 深灰圆角卡，图标+文字行、行间分隔线。
 * 用户消息：复制 / 选择文本 / 修改；模型消息：复制 / 选择文本 / 重新生成 / 喜欢 / 不喜欢 / 本轮用量。
 */
@Composable
private fun MessageMenuDialog(
isUser: Boolean,
feedback: Int,
onDismiss: () -> Unit,
onCopy: () -> Unit,
onSelectText: () -> Unit,
onEdit: () -> Unit,
onRegenerate: () -> Unit,
onFeedback: (Int) -> Unit,
onUsage: () -> Unit
) {
val colors = BaoziTheme.colors
var shown by remember { mutableStateOf(false) }
LaunchedEffect(Unit) { shown = true }
val progress by animateFloatAsState(
targetValue = if (shown) 1f else 0f,
animationSpec = tween(240, easing = BanyuMotion.EaseOut),
label = "menuShow"
)
Dialog(
onDismissRequest = onDismiss,
properties = DialogProperties(usePlatformDefaultWidth = false)
) {
Box(
modifier = Modifier
.fillMaxSize()
.clickable(
indication = null,
interactionSource = remember { MutableInteractionSource() }
) { onDismiss() }
.padding(horizontal = 24.dp),
contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
) {
Surface(
shape = RoundedCornerShape(20.dp),
color = if (colors.isDark) Color(0xFF2E2E2E) else Color(0xFFF7F7F9),
shadowElevation = 12.dp,
modifier = Modifier
.width(248.dp)
.graphicsLayer {
alpha = progress
scaleX = 0.92f + 0.08f * progress
scaleY = 0.92f + 0.08f * progress
}
.clickable(
indication = null,
interactionSource = remember { MutableInteractionSource() }
) {}
) {
Column {
val rows: List<Triple<String, String, () -> Unit>> = if (isUser) {
listOf(
Triple("copy", "复制", onCopy),
Triple("select", "选择文本", onSelectText),
Triple("edit", "修改", onEdit)
)
} else {
listOf(
Triple("copy", "复制", onCopy),
Triple("select", "选择文本", onSelectText),
Triple("regen", "重新生成", onRegenerate),
Triple("like", "喜欢") { onFeedback(1) },
Triple("dislike", "不喜欢") { onFeedback(-1) },
Triple("usage", "本轮用量", onUsage)
)
}
rows.forEachIndexed { i, (kind, label, action) ->
if (i > 0) {
Box(
modifier = Modifier
.fillMaxWidth()
.height(1.dp)
.background(
if (colors.isDark) Color.White.copy(alpha = 0.08f)
else Color.Black.copy(alpha = 0.06f)
)
)
}
val selected = (kind == "like" && feedback == 1) ||
(kind == "dislike" && feedback == -1)
Row(
verticalAlignment = Alignment.CenterVertically,
modifier = Modifier
.fillMaxWidth()
.iosClickable(RoundedCornerShape(0.dp)) { action() }
.padding(horizontal = 20.dp, vertical = 15.dp)
) {
when (kind) {
"edit" -> Icon(
imageVector = Icons.Default.Edit,
contentDescription = null,
tint = colors.textPrimary,
modifier = Modifier.size(21.dp)
)
"regen" -> Icon(
imageVector = Icons.Default.Refresh,
contentDescription = null,
tint = colors.textPrimary,
modifier = Modifier.size(21.dp)
)
else -> MenuGlyph(
kind,
if (selected) colors.primary else colors.textPrimary
)
}
Spacer(modifier = Modifier.width(16.dp))
Text(
text = label,
fontSize = 16.sp,
color = if (selected) colors.primary else colors.textPrimary,
modifier = Modifier.weight(1f)
)
if (selected) {
Icon(
imageVector = Icons.Default.Check,
contentDescription = "已选",
tint = colors.primary,
modifier = Modifier.size(18.dp)
)
}
}
}
}
}
}
}
}

/** 本轮用量小卡：输入 / 输出 / 总 token，估算值注明「约」 */
@Composable
private fun UsageDialog(
usageIn: Int,
usageOut: Int,
estimated: Boolean,
onDismiss: () -> Unit
) {
val colors = BaoziTheme.colors
var shown by remember { mutableStateOf(false) }
LaunchedEffect(Unit) { shown = true }
val progress by animateFloatAsState(
targetValue = if (shown) 1f else 0f,
animationSpec = tween(240, easing = BanyuMotion.EaseOut),
label = "usageShow"
)
Dialog(
onDismissRequest = onDismiss,
properties = DialogProperties(usePlatformDefaultWidth = false)
) {
Box(
modifier = Modifier
.fillMaxSize()
.clickable(
indication = null,
interactionSource = remember { MutableInteractionSource() }
) { onDismiss() }
.padding(horizontal = 40.dp),
contentAlignment = Alignment.Center
) {
Surface(
shape = RoundedCornerShape(20.dp),
color = if (colors.isDark) Color(0xFF2E2E2E) else Color(0xFFF7F7F9),
shadowElevation = 12.dp,
modifier = Modifier
.width(280.dp)
.graphicsLayer {
alpha = progress
scaleX = 0.92f + 0.08f * progress
scaleY = 0.92f + 0.08f * progress
}
.clickable(
indication = null,
interactionSource = remember { MutableInteractionSource() }
) {}
) {
Column(modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp)) {
Text(
text = "本轮用量",
fontSize = 16.sp,
fontWeight = FontWeight.SemiBold,
color = colors.textPrimary
)
Spacer(modifier = Modifier.height(14.dp))
val prefix = if (estimated) "约 " else ""
listOf(
"输入" to "$prefix$usageIn tokens",
"输出" to "$prefix$usageOut tokens",
"总计" to "$prefix${usageIn + usageOut} tokens"
).forEach { (label, value) ->
Row(
modifier = Modifier
.fillMaxWidth()
.padding(vertical = 5.dp),
verticalAlignment = Alignment.CenterVertically
) {
Text(
text = label,
fontSize = 14.sp,
color = colors.textSecondary,
modifier = Modifier.weight(1f)
)
Text(
text = value,
fontSize = 14.sp,
fontWeight = FontWeight.Medium,
color = colors.textPrimary
)
}
}
Spacer(modifier = Modifier.height(10.dp))
Text(
text = if (estimated) "平台未返回真实用量，以上为本地估算"
else "平台返回的真实用量",
fontSize = 11.sp,
color = colors.textHint
)
}
}
}
}
}
