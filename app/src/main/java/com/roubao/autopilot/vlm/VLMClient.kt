package com.roubao.autopilot.vlm

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import com.roubao.autopilot.data.ThinkingLevel
import com.roubao.autopilot.data.applyThinkingParams
import java.io.ByteArrayOutputStream
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * 给所有 API 请求带上伴语自己的身份标识。
 * 平台/中转站可以据此识别并加白伴语；不冒充任何其他客户端。
 */
fun OkHttpClient.Builder.banyuIdentity(): OkHttpClient.Builder = addInterceptor { chain ->
    chain.proceed(
        chain.request().newBuilder()
            .header("User-Agent", "Banyu/1.4 (Android; +https://github.com/Mini30933/Banyu)")
            .build()
    )
}

/**
 * 把平台返回的原始错误转成用户能看懂的话。
 * 认不出的错误保留原文（截断），方便排查。
 */
fun friendlyApiError(code: Int, body: String): String {
    return when {
        body.contains("client_not_allowed") || body.contains("仅支持编程客户端") || body.contains("聊天客户端暂不支持") ->
            "该中转站仅支持编程客户端（如 Codex、Claude Code），不支持聊天客户端。请换一个支持通用 API 的中转站，或改用官方 API。（$code）"
        code == 401 || body.contains("invalid_api_key") || body.contains("Incorrect API key") ->
            "API Key 无效或未授权，请到设置里检查 Key 是否填对。（$code）"
        code == 429 || body.contains("rate_limit") || body.contains("insufficient_quota") ->
            "请求太频繁或额度已用完，请稍后再试。（$code）"
        code == 404 && body.contains("model", ignoreCase = true) ->
            "模型不存在或该平台不支持这个模型名，请到设置里换一个模型。（$code）"
        else -> "API error: $code - ${body.take(500)}"
    }
}

/**
 * VLM (Vision Language Model) API 客户端
 * 支持 OpenAI 兼容接口 (GPT-4V, Qwen-VL, Claude, etc.)
 */
class VLMClient(
    private val apiKey: String,
    baseUrl: String = "https://api.openai.com/v1",
    private val model: String = "gpt-4-vision-preview"
) {
    // 规范化 URL：自动添加 https:// 前缀，移除末尾斜杠
    private val baseUrl: String = normalizeUrl(baseUrl)

    private val client = OkHttpClient.Builder().banyuIdentity()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .connectionPool(ConnectionPool(5, 1, TimeUnit.MINUTES))
        .build()

    @Volatile
    private var activeCall: Call? = null

    /** 自动超时暂停 / 用户停止时，中断正在等待的模型请求，避免阻塞调用拖住取消。 */
    fun cancelActiveRequest() {
        activeCall?.cancel()
    }

    private fun executeTracked(request: Request): Pair<Int, String> {
        val call = client.newCall(request)
        activeCall = call
        return try {
            call.execute().use { response ->
                response.code to (response.body?.string() ?: "")
            }
        } finally {
            if (activeCall === call) activeCall = null
        }
    }

    companion object {
        private const val MAX_RETRIES = 3

        // 已确认不支持思考参数的模型（进程内缓存，避免每条消息先失败一次）
        val unsupportedThinkingModels = mutableSetOf<String>()
        private const val RETRY_DELAY_MS = 1000L

        /** 规范化 URL：自动添加 https:// 前缀，移除末尾斜杠 */
        private fun normalizeUrl(url: String): String {
            var normalized = url.trim().removeSuffix("/")
            if (!normalized.startsWith("http://") && !normalized.startsWith("https://")) {
                normalized = "https://$normalized"
            }
            return normalized
        }

        /**
         * 从 API 获取可用模型列表
         * @param baseUrl API 基础地址
         * @param apiKey API 密钥
         * @return 模型 ID 列表
         */
        suspend fun fetchModels(baseUrl: String, apiKey: String): Result<List<String>> = withContext(Dispatchers.IO) {
            // 验证 baseUrl 是否为空
            if (baseUrl.isBlank()) {
                return@withContext Result.failure(Exception("Base URL 不能为空"))
            }

            val client = OkHttpClient.Builder().banyuIdentity()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build()

            // 清理 URL，确保正确拼接
            val cleanBaseUrl = normalizeUrl(baseUrl.removeSuffix("/chat/completions"))

            val request = try {
                Request.Builder()
                    .url("$cleanBaseUrl/models")
                    .apply {
                        if (apiKey.isNotBlank()) {
                            addHeader("Authorization", "Bearer $apiKey")
                        }
                    }
                    .get()
                    .build()
            } catch (e: IllegalArgumentException) {
                return@withContext Result.failure(Exception("Base URL 格式无效: ${e.message}"))
            }

            try {
                client.newCall(request).execute().use { response ->
                    val responseBody = response.body?.string() ?: ""

                    if (response.isSuccessful) {
                        val json = JSONObject(responseBody)
                        val data = json.optJSONArray("data") ?: JSONArray()
                        val models = mutableListOf<String>()
                        for (i in 0 until data.length()) {
                            val item = data.optJSONObject(i)
                            if (item != null) {
                                val id = item.optString("id", "").trim()
                                if (id.isNotEmpty()) {
                                    models.add(id)
                                }
                            }
                        }
                        Result.success(models)
                    } else {
                        Result.failure(Exception("HTTP ${response.code}: $responseBody"))
                    }
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * 读取各模型的上下文长度：请求同一个 /models 接口，
     * 少数平台（如 OpenRouter）会在每个模型条目里带 context_length 等字段，读到多少算多少。
     */
    suspend fun fetchModelContexts(baseUrl: String, apiKey: String): Result<Map<String, Int>> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) {
            return@withContext Result.failure(Exception("Base URL 不能为空"))
        }
        val client = OkHttpClient.Builder().banyuIdentity()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        val cleanBaseUrl = normalizeUrl(baseUrl.removeSuffix("/chat/completions"))
        val request = try {
            Request.Builder()
                .url("$cleanBaseUrl/models")
                .apply {
                    if (apiKey.isNotBlank()) {
                        addHeader("Authorization", "Bearer $apiKey")
                    }
                }
                .get()
                .build()
        } catch (e: IllegalArgumentException) {
            return@withContext Result.failure(Exception("Base URL 格式无效: ${e.message}"))
        }
        try {
            client.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    val json = JSONObject(responseBody)
                    val data = json.optJSONArray("data") ?: JSONArray()
                    val contexts = mutableMapOf<String, Int>()
                    val fields = listOf("context_length", "context_window", "max_context_length", "max_model_len", "max_input_tokens")
                    for (i in 0 until data.length()) {
                        val item = data.optJSONObject(i) ?: continue
                        val id = item.optString("id", "").trim()
                        if (id.isEmpty()) continue
                        for (f in fields) {
                            val v = item.optInt(f, 0)
                            if (v > 0) {
                                contexts[id] = v
                                break
                            }
                        }
                    }
                    Result.success(contexts)
                } else {
                    Result.failure(Exception("HTTP ${response.code}: $responseBody"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    }

    /**
     * 调用 VLM 进行多模态推理 (带重试)
     */
    /** 接口返回了内容但不是正常回复时抛出，携带接口那边的真实错误信息 */
    private class ApiResponseException(message: String) : Exception(message)

    /**
     * 从接口返回体里提取模型回复文本。
     * 有些接口出错时 HTTP 仍返回 200，但内容里没有 choices、只有 error，
     * 以前只会报一句看不懂的 "No value for choices"，现在把真实原因带出来。
     */
    private fun extractContent(responseBody: String): String {
        val json = try {
            JSONObject(responseBody)
        } catch (e: Exception) {
            throw ApiResponseException("接口返回的不是有效 JSON: ${responseBody.take(200)}")
        }
        val error = json.optJSONObject("error")
        if (error != null) {
            val msg = error.optString("message").ifBlank { error.toString() }
            throw ApiResponseException("接口返回错误: $msg")
        }
        val choices = json.optJSONArray("choices")
        if (choices == null || choices.length() == 0) {
            throw ApiResponseException("接口没有返回正常回复，原始返回: ${responseBody.take(200)}")
        }
        val message = choices.getJSONObject(0).optJSONObject("message")
            ?: throw ApiResponseException("接口回复缺少 message 字段")
        val content = message.optString("content")
        if (content.isNotBlank()) return content
        // 部分推理模型把正文放在 reasoning_content 里
        val reasoning = message.optString("reasoning_content")
        if (reasoning.isNotBlank()) return reasoning
        throw ApiResponseException("接口回复内容为空")
    }

    suspend fun predict(
        prompt: String,
        images: List<Bitmap> = emptyList()
    ): Result<String> = withContext(Dispatchers.IO) {
        var lastException: Exception? = null

        // 预先编码图片 (避免重试时重复编码)
        val encodedImages = images.map { bitmapToBase64Url(it) }

        for (attempt in 1..MAX_RETRIES) {
            try {
                val content = JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "text")
                        put("text", prompt)
                    })
                    encodedImages.forEach { imageUrl ->
                        put(JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().apply {
                                put("url", imageUrl)
                            })
                        })
                    }
                }

                val messages = JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", content)
                    })
                }

                val requestBody = JSONObject().apply {
                    put("model", model)
                    put("messages", messages)
                    put("max_tokens", 8192)
                    put("temperature", 0.0)
                    put("top_p", 0.85)
                    put("frequency_penalty", 0.2)  // 减少重复输出
                }

                val request = Request.Builder()
                    .url("$baseUrl/chat/completions")
                    .apply {
                        if (apiKey.isNotBlank()) {
                            addHeader("Authorization", "Bearer $apiKey")
                        }
                    }
                    .addHeader("Content-Type", "application/json")
                    .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                val (responseCode, responseBody) = executeTracked(request)

                if (responseCode in 200..299) {
                    return@withContext Result.success(extractContent(responseBody))
                } else {
                    lastException = Exception(friendlyApiError(responseCode, responseBody))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnknownHostException) {
                // DNS 解析失败，重试
                println("[VLMClient] DNS 解析失败，重试 $attempt/$MAX_RETRIES...")
                lastException = e
                if (attempt < MAX_RETRIES) {
                    delay(RETRY_DELAY_MS * attempt)
                }
            } catch (e: java.net.SocketTimeoutException) {
                // 超时，重试
                println("[VLMClient] 请求超时，重试 $attempt/$MAX_RETRIES...")
                lastException = e
                if (attempt < MAX_RETRIES) {
                    delay(RETRY_DELAY_MS * attempt)
                }
            } catch (e: java.io.IOException) {
                // IO 错误，重试
                println("[VLMClient] IO 错误: ${e.message}，重试 $attempt/$MAX_RETRIES...")
                lastException = e
                if (attempt < MAX_RETRIES) {
                    delay(RETRY_DELAY_MS * attempt)
                }
            } catch (e: ApiResponseException) {
                // 接口返回了错误内容（限流/额度/临时故障等），重试几次再放弃
                println("[VLMClient] ${e.message}，重试 $attempt/$MAX_RETRIES...")
                lastException = e
                if (attempt < MAX_RETRIES) {
                    delay(RETRY_DELAY_MS * attempt)
                }
            } catch (e: Exception) {
                // 其他错误，不重试
                return@withContext Result.failure(e)
            }
        }

        Result.failure(lastException ?: Exception("Unknown error"))
    }

    /**
     * 调用 VLM 进行多模态推理 (使用完整对话历史)
     * @param messagesJson OpenAI 兼容的 messages JSON 数组
     */
    suspend fun predictWithContext(
        messagesJson: JSONArray
    ): Result<String> = withContext(Dispatchers.IO) {
        var lastException: Exception? = null

        for (attempt in 1..MAX_RETRIES) {
            try {
                val requestBody = JSONObject().apply {
                    put("model", model)
                    put("messages", messagesJson)
                    put("max_tokens", 8192)
                    put("temperature", 0.0)
                }

                val request = Request.Builder()
                    .url("$baseUrl/chat/completions")
                    .apply {
                        if (apiKey.isNotBlank()) {
                            addHeader("Authorization", "Bearer $apiKey")
                        }
                    }
                    .addHeader("Content-Type", "application/json")
                    .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                val (responseCode, responseBody) = executeTracked(request)

                if (responseCode in 200..299) {
                    return@withContext Result.success(extractContent(responseBody))
                } else {
                    lastException = Exception(friendlyApiError(responseCode, responseBody))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnknownHostException) {
                println("[VLMClient] DNS 解析失败，重试 $attempt/$MAX_RETRIES...")
                lastException = e
                if (attempt < MAX_RETRIES) {
                    delay(RETRY_DELAY_MS * attempt)
                }
            } catch (e: java.net.SocketTimeoutException) {
                println("[VLMClient] 请求超时，重试 $attempt/$MAX_RETRIES...")
                lastException = e
                if (attempt < MAX_RETRIES) {
                    delay(RETRY_DELAY_MS * attempt)
                }
            } catch (e: java.io.IOException) {
                println("[VLMClient] IO 错误: ${e.message}，重试 $attempt/$MAX_RETRIES...")
                lastException = e
                if (attempt < MAX_RETRIES) {
                    delay(RETRY_DELAY_MS * attempt)
                }
            } catch (e: ApiResponseException) {
                // 接口返回了错误内容（限流/额度/临时故障等），重试几次再放弃
                println("[VLMClient] ${e.message}，重试 $attempt/$MAX_RETRIES...")
                lastException = e
                if (attempt < MAX_RETRIES) {
                    delay(RETRY_DELAY_MS * attempt)
                }
            } catch (e: Exception) {
                return@withContext Result.failure(e)
            }
        }

        Result.failure(lastException ?: Exception("Unknown error"))
    }

    /**
     * Bitmap 转 Base64 URL (只压缩质量，不压缩分辨率)
     * 保持原始分辨率以确保坐标准确
     */
    /** 模型发起的一次工具调用（联网搜索用） */
    data class ToolCall(val id: String, val name: String, val arguments: String)

    /** 流式对话的完整结果：正文 + 思考过程 + 工具调用 */
    data class StreamOutcome(
        val content: String,
        val reasoning: String,
        val toolCalls: List<ToolCall>,
        /** API 返回的真实用量（stream_options include_usage）；平台不返回则为 null，调用方估算兜底 */
        val usageIn: Int? = null,
        val usageOut: Int? = null
    )

    /** 平台/模型不支持工具调用时抛出，调用方改走「一轮判断」兜底 */
    class ToolUnsupportedException(message: String) : Exception(message)


    /**
     * 流式多轮对话（角色扮演聊天用）：SSE 边生成边回调。
     * @param thinkingLevel 思考等级（null = 不传思考参数，保持平台默认）
     * @param tools 工具定义（联网搜索的 web_search）；模型不支持工具时抛 ToolUnsupportedException
     * @param onDelta 每收到一段增量回调 (思考增量, 正文增量)，在 IO 线程调用
     *
     * 兼容降级：思考参数被拒 → 去掉思考参数重试并记住该模型；温度被拒 → 去掉温度重试。
     */
    suspend fun chatCompletionStream(
        messagesJson: JSONArray,
        temperature: Double = 0.8,
        thinkingLevel: ThinkingLevel? = null,
        tools: JSONArray? = null,
        onDelta: (reasoningDelta: String, contentDelta: String) -> Unit = { _, _ -> }
    ): Result<StreamOutcome> = withContext(Dispatchers.IO) {
        var includeThinking = thinkingLevel != null && model !in unsupportedThinkingModels
        var thinkingVariant = 0
        var includeUsage = true
        var includeTemperature = true
        var lastException: Exception? = null

        // 最多尝试：原样 → 去思考 → 去温度（组合降级），网络错误不重试流（避免重复输出）
        for (attempt in 1..5) {
            val requestBody = JSONObject().apply {
                put("model", model)
                put("messages", messagesJson)
                put("max_tokens", 8192)
                if (includeTemperature) put("temperature", temperature)
                put("stream", true)
                if (includeUsage) {
                    put("stream_options", JSONObject().put("include_usage", true))
                }
                if (tools != null) {
                    put("tools", tools)
                    put("tool_choice", "auto")
                }
                if (includeThinking && thinkingLevel != null) {
                    applyThinkingParams(this, model, thinkingLevel, thinkingVariant)
                }
            }
            val request = Request.Builder()
                .url("$baseUrl/chat/completions")
                .apply {
                    if (apiKey.isNotBlank()) addHeader("Authorization", "Bearer $apiKey")
                }
                .addHeader("Content-Type", "application/json")
                .addHeader("Accept", "text/event-stream")
                .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
                .build()
            try {
                val outcome = executeStream(request, onDelta)
                return@withContext Result.success(outcome)
            } catch (e: StreamHttpException) {
                lastException = e
                val bodyLower = e.body.lowercase()
                val toolProblem = tools != null &&
                    (bodyLower.contains("tool") || bodyLower.contains("function"))
                val temperatureProblem = includeTemperature && bodyLower.contains("temperature")
                // 只有报错明确指向思考参数（或未知参数）时才降级思考；
                // 401/429/5xx 等无关错误绝不能把思考参数误降级掉并拉黑模型
                val thinkingProblem = includeThinking && (
                    bodyLower.contains("thinking") || bodyLower.contains("reasoning") ||
                        bodyLower.contains("effort") || bodyLower.contains("budget") ||
                        bodyLower.contains("enable_thinking") ||
                        ((bodyLower.contains("unknown") || bodyLower.contains("unrecognized") ||
                            bodyLower.contains("unsupported")) &&
                            (bodyLower.contains("parameter") || bodyLower.contains("param") ||
                                bodyLower.contains("field")))
                    )
                val usageProblem = includeUsage &&
                    (bodyLower.contains("stream_options") || bodyLower.contains("include_usage"))
                when {
                    usageProblem -> {
                        includeUsage = false
                        continue
                    }
                    thinkingProblem && !toolProblem -> {
                        // 分级降级：完整组合被拒先退到核心参数，再被拒才去掉并记住
                        if (thinkingVariant == 0) {
                            thinkingVariant = 1
                        } else {
                            includeThinking = false
                            unsupportedThinkingModels.add(model)
                        }
                        continue
                    }
                    temperatureProblem -> {
                        includeTemperature = false
                        continue
                    }
                    toolProblem -> return@withContext Result.failure(
                        ToolUnsupportedException(friendlyApiError(e.code, e.body))
                    )
                    else -> return@withContext Result.failure(
                        Exception(friendlyApiError(e.code, e.body))
                    )
                }
            } catch (e: Exception) {
                return@withContext Result.failure(e)
            }
        }
        Result.failure(lastException ?: Exception("Unknown error"))
    }

    @Volatile
    private var activeStreamCall: okhttp3.Call? = null

    /** 停止按钮：中断正在进行的流式请求（已生成内容由上层保留） */
    fun cancelStream() {
        activeStreamCall?.cancel()
    }

    private class StreamHttpException(val code: Int, val body: String) :
        Exception("HTTP $code")

    /** 执行一次流式请求并解析 SSE；HTTP 非 2xx 抛 StreamHttpException 供上层降级 */
    private fun executeStream(
        request: Request,
        onDelta: (String, String) -> Unit
    ): StreamOutcome {
        val streamClient = client.newBuilder()
            .readTimeout(300, TimeUnit.SECONDS)
            .build()
        val call = streamClient.newCall(request)
        activeStreamCall = call
        try {
        call.execute().use { response ->
            val body = response.body ?: throw Exception("接口返回为空")
            if (!response.isSuccessful) {
                throw StreamHttpException(response.code, body.string())
            }
            val contentType = response.header("Content-Type") ?: ""
            if (!contentType.contains("event-stream")) {
                // 平台忽略了 stream 直接返回完整 JSON
                val text = body.string()
                val json = try {
                    JSONObject(text)
                } catch (e: Exception) {
                    throw ApiResponseException("接口返回的不是有效 JSON: ${text.take(200)}")
                }
                val error = json.optJSONObject("error")
                if (error != null) {
                    throw ApiResponseException(
                        "接口返回错误: ${error.optString("message").ifBlank { error.toString() }}"
                    )
                }
                val message = json.optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?: throw ApiResponseException("接口没有返回正常回复")
                val content = message.optString("content")
                val reasoning = message.optString("reasoning_content")
                    .ifBlank { message.optString("reasoning") }
                val calls = parseToolCalls(message.optJSONArray("tool_calls"))
                if (reasoning.isNotEmpty()) onDelta(reasoning, "")
                if (content.isNotEmpty()) onDelta("", content)
                val usage = json.optJSONObject("usage")
                return StreamOutcome(
                    content, reasoning, calls,
                    usageIn = usage?.optInt("prompt_tokens")?.takeIf { it > 0 },
                    usageOut = usage?.optInt("completion_tokens")?.takeIf { it > 0 }
                )
            }

            val contentSb = StringBuilder()
            val reasoningSb = StringBuilder()
            // 工具调用分片按 index 累积：id / name / arguments
            val toolIds = mutableMapOf<Int, String>()
            val toolNames = mutableMapOf<Int, String>()
            val toolArgs = mutableMapOf<Int, StringBuilder>()
            var usageIn: Int? = null
            var usageOut: Int? = null

            val source = body.source()
            while (true) {
                val line = source.readUtf8Line() ?: break
                val trimmed = line.trim()
                if (!trimmed.startsWith("data:")) continue
                val data = trimmed.removePrefix("data:").trim()
                if (data == "[DONE]") break
                if (data.isEmpty()) continue
                val json = try {
                    JSONObject(data)
                } catch (e: Exception) {
                    continue
                }
                val error = json.optJSONObject("error")
                if (error != null) {
                    throw ApiResponseException(
                        "接口返回错误: ${error.optString("message").ifBlank { error.toString() }}"
                    )
                }
                // include_usage 的最后一块 choices 为空、只有 usage，先取用量再处理增量
                json.optJSONObject("usage")?.let { usage ->
                    usage.optInt("prompt_tokens").takeIf { it > 0 }?.let { usageIn = it }
                    usage.optInt("completion_tokens").takeIf { it > 0 }?.let { usageOut = it }
                }
                val choice = json.optJSONArray("choices")?.optJSONObject(0) ?: continue
                val delta = choice.optJSONObject("delta")
                    ?: choice.optJSONObject("message") ?: continue
                val reasoningDelta = delta.optString("reasoning_content")
                    .ifBlank { delta.optString("reasoning") }
                val contentDelta = delta.optString("content")
                if (reasoningDelta.isNotEmpty()) {
                    reasoningSb.append(reasoningDelta)
                    onDelta(reasoningDelta, "")
                }
                if (contentDelta.isNotEmpty()) {
                    contentSb.append(contentDelta)
                    onDelta("", contentDelta)
                }
                val toolDeltas = delta.optJSONArray("tool_calls")
                if (toolDeltas != null) {
                    for (i in 0 until toolDeltas.length()) {
                        val tc = toolDeltas.optJSONObject(i) ?: continue
                        val index = tc.optInt("index", i)
                        tc.optString("id").takeIf { it.isNotEmpty() }
                            ?.let { toolIds[index] = it }
                        val fn = tc.optJSONObject("function")
                        if (fn != null) {
                            fn.optString("name").takeIf { it.isNotEmpty() }
                                ?.let { toolNames[index] = it }
                            val argPiece = fn.optString("arguments")
                            if (argPiece.isNotEmpty()) {
                                toolArgs.getOrPut(index) { StringBuilder() }.append(argPiece)
                            }
                        }
                    }
                }
            }
            val calls = toolNames.keys.sorted().map { index ->
                ToolCall(
                    id = toolIds[index] ?: "call_$index",
                    name = toolNames[index] ?: "",
                    arguments = toolArgs[index]?.toString() ?: ""
                )
            }.filter { it.name.isNotEmpty() }
            var content = contentSb.toString()
            val reasoning = reasoningSb.toString()
            // 部分推理模型正文为空、内容全在 reasoning 里（且没调工具）：把 reasoning 当正文
            if (content.isBlank() && reasoning.isNotBlank() && calls.isEmpty()) {
                content = reasoning
            }
            if (content.isBlank() && calls.isEmpty()) {
                throw ApiResponseException("接口回复内容为空")
            }
            return StreamOutcome(content, reasoning, calls, usageIn, usageOut)
        }
        } finally {
            if (activeStreamCall === call) activeStreamCall = null
        }
    }

    private fun parseToolCalls(array: JSONArray?): List<ToolCall> {
        if (array == null) return emptyList()
        val calls = mutableListOf<ToolCall>()
        for (i in 0 until array.length()) {
            val tc = array.optJSONObject(i) ?: continue
            val fn = tc.optJSONObject("function") ?: continue
            val name = fn.optString("name")
            if (name.isEmpty()) continue
            calls.add(
                ToolCall(
                    id = tc.optString("id").ifBlank { "call_$i" },
                    name = name,
                    arguments = fn.optString("arguments")
                )
            )
        }
        return calls
    }

    /**
     * 多轮对话补全（角色扮演聊天用）：直接传入完整的 messages JSON，可指定温度
     */
    suspend fun chatCompletion(
        messagesJson: JSONArray,
        temperature: Double = 0.8,
        thinkingLevel: ThinkingLevel? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        var lastException: Exception? = null
        var includeThinking = thinkingLevel != null && model !in unsupportedThinkingModels
        var thinkingVariant = 0

        for (attempt in 1..MAX_RETRIES + 1) {
            try {
                val requestBody = JSONObject().apply {
                    put("model", model)
                    put("messages", messagesJson)
                    put("max_tokens", 8192)
                    put("temperature", temperature)
                    if (includeThinking && thinkingLevel != null) {
                        applyThinkingParams(this, model, thinkingLevel, thinkingVariant)
                    }
                }

                val request = Request.Builder()
                    .url("$baseUrl/chat/completions")
                    .apply {
                        if (apiKey.isNotBlank()) {
                            addHeader("Authorization", "Bearer $apiKey")
                        }
                    }
                    .addHeader("Content-Type", "application/json")
                    .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                val (responseCode, responseBody) = executeTracked(request)

                if (responseCode in 200..299) {
                    return@withContext Result.success(extractContent(responseBody))
                } else {
                    lastException = Exception(friendlyApiError(responseCode, responseBody))
                    // 只有报错明确指向思考参数时才去掉重试并记住；无关错误不误降级
                    val bodyLower = responseBody.lowercase()
                    val thinkingProblem = includeThinking && (
                        bodyLower.contains("thinking") || bodyLower.contains("reasoning") ||
                            bodyLower.contains("effort") || bodyLower.contains("budget") ||
                            bodyLower.contains("enable_thinking") ||
                            ((bodyLower.contains("unknown") || bodyLower.contains("unrecognized") ||
                                bodyLower.contains("unsupported")) &&
                                (bodyLower.contains("parameter") || bodyLower.contains("param") ||
                                    bodyLower.contains("field")))
                        )
                    if (thinkingProblem) {
                        if (thinkingVariant == 0) {
                            thinkingVariant = 1
                        } else {
                            includeThinking = false
                            unsupportedThinkingModels.add(model)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastException = e
            }
        }

        Result.failure(lastException ?: Exception("Unknown error"))
    }

    private fun bitmapToBase64Url(bitmap: Bitmap): String {
        val outputStream = ByteArrayOutputStream()
        // 先把截图缩小到 1280 以内再编码：原图（如 1080x2400）上传和推理都很慢，
        // 模型用的是相对坐标，缩小不影响点击精度
        val scaled = resizeBitmap(bitmap, 1280, 1280)
        scaled.compress(Bitmap.CompressFormat.JPEG, 70, outputStream)
        val bytes = outputStream.toByteArray()
        println("[VLMClient] 图片压缩: ${scaled.width}x${scaled.height}, ${bytes.size / 1024}KB")
        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return "data:image/jpeg;base64,$base64"
    }

    /**
     * 调整图片大小
     */
    private fun resizeBitmap(bitmap: Bitmap, maxWidth: Int, maxHeight: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height

        if (width <= maxWidth && height <= maxHeight) {
            return bitmap
        }

        val ratio = minOf(maxWidth.toFloat() / width, maxHeight.toFloat() / height)
        val newWidth = (width * ratio).toInt()
        val newHeight = (height * ratio).toInt()

        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
    }
}

/**
 * 常用 VLM 配置
 */
object VLMConfigs {
    // OpenAI GPT-4V
    fun gpt4v(apiKey: String) = VLMClient(
        apiKey = apiKey,
        baseUrl = "https://api.openai.com/v1",
        model = "gpt-4-vision-preview"
    )

    // Qwen-VL (阿里云)
    fun qwenVL(apiKey: String) = VLMClient(
        apiKey = apiKey,
        baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        model = "qwen-vl-max"
    )

    // Claude (Anthropic)
    fun claude(apiKey: String) = VLMClient(
        apiKey = apiKey,
        baseUrl = "https://api.anthropic.com/v1",
        model = "claude-3-5-sonnet-20241022"
    )

    // 自定义 (vLLM / Ollama / LocalAI)
    fun custom(apiKey: String, baseUrl: String, model: String) = VLMClient(
        apiKey = apiKey,
        baseUrl = baseUrl,
        model = model
    )
}
