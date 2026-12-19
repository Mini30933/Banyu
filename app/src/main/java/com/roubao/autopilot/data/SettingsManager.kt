package com.roubao.autopilot.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.roubao.autopilot.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * API 提供商配置
 */
data class ApiProvider(
    val id: String,
    val name: String,
    val baseUrl: String,
    val defaultModel: String,
    val isGUIAgent: Boolean = false  // 是否为 GUI Agent 专用协议（非 OpenAI 兼容）
) {
    companion object {
        val GUI_OWL = ApiProvider(
            id = "gui_owl",
            name = "GUI-Owl (阿里云)",
            baseUrl = "https://dashscope.aliyuncs.com/api/v2/apps/gui-owl/gui_agent_server",
            defaultModel = "pre-gui_owl_7b",
            isGUIAgent = true
        )
        val MAI_UI = ApiProvider(
            id = "mai_ui",
            name = "MAI-UI (本地部署)",
            baseUrl = "http://localhost:8000/v1",  // vLLM 默认地址
            defaultModel = "MAI-UI-2B"  // 支持 MAI-UI-2B 或 MAI-UI-8B
        )
        val ALIYUN = ApiProvider(
            id = "aliyun",
            name = "阿里云 (Qwen-VL)",
            baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            defaultModel = "qwen3-vl-plus"
        )
        val OPENAI = ApiProvider(
            id = "openai",
            name = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-4o"
        )
        val OPENROUTER = ApiProvider(
            id = "openrouter",
            name = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "anthropic/claude-3.5-sonnet"
        )
        val CUSTOM = ApiProvider(
            id = "custom",
            name = "自定义",
            baseUrl = "",
            defaultModel = ""
        )

        val ALL = listOf(GUI_OWL, MAI_UI, ALIYUN, OPENAI, OPENROUTER, CUSTOM)
    }
}

/**
 * 服务商配置（每个服务商独立保存）
 */
data class ProviderConfig(
    val apiKey: String = "",
    val model: String = "",
    val cachedModels: List<String> = emptyList(),
    val customBaseUrl: String = ""  // 仅 custom 服务商使用
)

/**
 * 默认推荐模型
 */
const val DEFAULT_MODEL = "qwen3-vl-plus"

/**
 * 设备控制方式
 */
enum class ControlMode {
    SHIZUKU,        // 通过 Shizuku 执行 shell 命令（默认）
    ACCESSIBILITY,  // 通过无障碍服务执行手势与全局操作
    ADB             // 通过本机 ADB（无线调试自连）执行 shell 命令
}

/**
 * 应用设置
 */
data class AppSettings(
    val currentProviderId: String = ApiProvider.ALIYUN.id,  // 当前选中的服务商
    val providerConfigs: Map<String, ProviderConfig> = emptyMap(),  // 每个服务商的配置
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val hasSeenOnboarding: Boolean = false,
    val maxSteps: Int = 25,
    val autoTimeoutPauseSeconds: Int = 0,  // 自动超时暂停秒数，0 = 关闭；作用于操控任务与定时任务
    val cloudCrashReportEnabled: Boolean = false,
    val rootModeEnabled: Boolean = false,
    val suCommandEnabled: Boolean = false,
    val controlMode: ControlMode = ControlMode.SHIZUKU,  // 设备控制方式
    val customSystemPrompt: String = "",  // 自定义系统提示词（为空时使用内置默认提示词）
    val longTermMemory: String = "",  // 跨会话长期记忆（之前任务的指令与过程摘要）
    val compressionModel: String = "",  // 聊天压缩用的模型（为空时跟随对话模型）
    val compressionTriggerPercent: Int = 80,  // 对话达到模型上下文的百分之多少时提示压缩
    val compressionKeepPercent: Int = 10,  // 压缩时保留最新百分之多少的原文
    val modelContextLength: Int = 0,  // 手动指定的模型上下文长度（tokens），0 = 自动识别
    val modelContexts: Map<String, Int> = emptyMap(),  // 从平台 /models 接口读到的各模型上下文长度（tokens）
    val webSearchEnabled: Boolean = false,  // 联网搜索开关（输入框左半边）
    val thinkingLevel: Int = ThinkingLevel.MEDIUM.ordinal,  // 思考等级滑块档位（ThinkingLevel 序号）
    val showThinking: Boolean = false  // 是否展示思考内容（默认关，避免打扰角色扮演氛围）
) {
    // 便捷属性：获取当前服务商的配置
    val currentConfig: ProviderConfig
        get() = providerConfigs[currentProviderId] ?: ProviderConfig()

    val currentProvider: ApiProvider
        get() = ApiProvider.ALL.find { it.id == currentProviderId } ?: ApiProvider.ALIYUN

    val apiKey: String get() = currentConfig.apiKey
    val model: String get() = currentConfig.model.ifEmpty { currentProvider.defaultModel }
    val cachedModels: List<String> get() = currentConfig.cachedModels

    val baseUrl: String
        get() = when {
            currentProviderId == "custom" -> currentConfig.customBaseUrl
            // MAI-UI 支持自定义 URL（用于远程部署）
            currentProviderId == "mai_ui" && currentConfig.customBaseUrl.isNotEmpty() -> currentConfig.customBaseUrl
            else -> currentProvider.baseUrl
        }
}

/**
 * 设置管理器
 */
class SettingsManager(context: Context) {

    // 普通设置存储
    private val prefs: SharedPreferences =
        context.getSharedPreferences("baozi_settings", Context.MODE_PRIVATE)

    // 加密存储（用于敏感数据如 API Key）
    private val securePrefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            EncryptedSharedPreferences.create(
                context,
                "baozi_secure_settings",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            // 加密失败时回退到普通存储（不应该发生）
            android.util.Log.e("SettingsManager", "Failed to create encrypted prefs", e)
            prefs
        }
    }

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings

    init {
        // 迁移旧的明文 API Key 到加密存储
        migrateApiKeyToSecureStorage()
    }

    /**
     * 迁移旧的明文 API Key 到加密存储
     */
    private fun migrateApiKeyToSecureStorage() {
        val oldApiKey = prefs.getString("api_key", null)
        if (!oldApiKey.isNullOrEmpty()) {
            // 保存到加密存储
            securePrefs.edit().putString("api_key", oldApiKey).apply()
            // 删除旧的明文存储
            prefs.edit().remove("api_key").apply()
            android.util.Log.d("SettingsManager", "API Key migrated to secure storage")
        }
    }

    private fun loadSettings(): AppSettings {
        val themeModeStr = prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
        val themeMode = try {
            ThemeMode.valueOf(themeModeStr)
        } catch (e: Exception) {
            ThemeMode.SYSTEM
        }

        // 加载当前选中的服务商
        val currentProviderId = prefs.getString("current_provider_id", ApiProvider.ALIYUN.id) ?: ApiProvider.ALIYUN.id

        // 加载每个服务商的配置
        val providerConfigs = mutableMapOf<String, ProviderConfig>()
        for (provider in ApiProvider.ALL) {
            val config = loadProviderConfig(provider.id)
            providerConfigs[provider.id] = config
        }

        // 迁移旧数据（如果有）
        val oldApiKey = securePrefs.getString("api_key", null)
        val oldModel = prefs.getString("model", null)
        val oldBaseUrl = prefs.getString("base_url", null)
        val oldCachedModels = prefs.getStringSet("cached_models", null)

        if (oldApiKey != null || oldModel != null) {
            // 找到旧数据对应的服务商
            val oldProviderId = when (oldBaseUrl) {
                ApiProvider.ALIYUN.baseUrl -> ApiProvider.ALIYUN.id
                ApiProvider.OPENAI.baseUrl -> ApiProvider.OPENAI.id
                ApiProvider.OPENROUTER.baseUrl -> ApiProvider.OPENROUTER.id
                else -> "custom"
            }

            // 迁移到新格式
            val migratedConfig = ProviderConfig(
                apiKey = oldApiKey ?: "",
                model = oldModel ?: "",
                cachedModels = oldCachedModels?.toList() ?: emptyList(),
                customBaseUrl = if (oldProviderId == "custom") oldBaseUrl ?: "" else ""
            )
            providerConfigs[oldProviderId] = migratedConfig
            saveProviderConfig(oldProviderId, migratedConfig)

            // 清除旧数据
            securePrefs.edit().remove("api_key").apply()
            prefs.edit()
                .remove("model")
                .remove("base_url")
                .remove("cached_models")
                .putString("current_provider_id", oldProviderId)
                .apply()

            android.util.Log.d("SettingsManager", "Migrated old settings to provider: $oldProviderId")
        }

        return AppSettings(
            currentProviderId = currentProviderId,
            providerConfigs = providerConfigs,
            themeMode = themeMode,
            hasSeenOnboarding = prefs.getBoolean("has_seen_onboarding", false),
            maxSteps = prefs.getInt("max_steps", 25),
            autoTimeoutPauseSeconds = prefs.getInt("auto_timeout_pause_seconds", 0),
            cloudCrashReportEnabled = prefs.getBoolean("cloud_crash_report_enabled", false),
            rootModeEnabled = prefs.getBoolean("root_mode_enabled", false),
            suCommandEnabled = prefs.getBoolean("su_command_enabled", false),
            controlMode = try {
                ControlMode.valueOf(
                    prefs.getString("control_mode", ControlMode.SHIZUKU.name) ?: ControlMode.SHIZUKU.name
                )
            } catch (e: Exception) {
                ControlMode.SHIZUKU
            },
            customSystemPrompt = prefs.getString("custom_system_prompt", "") ?: "",
            longTermMemory = prefs.getString("long_term_memory", "") ?: "",
            compressionModel = prefs.getString("compression_model", "") ?: "",
            compressionTriggerPercent = prefs.getInt("compression_trigger_percent", 80),
            compressionKeepPercent = prefs.getInt("compression_keep_percent", 10),
            modelContextLength = prefs.getInt("model_context_length", 0),
            modelContexts = parseModelContexts(prefs.getString("model_contexts_json", null)),
            webSearchEnabled = prefs.getBoolean("web_search_enabled", false),
            thinkingLevel = prefs.getInt("thinking_level", ThinkingLevel.MEDIUM.ordinal),
            showThinking = prefs.getBoolean("show_thinking", false)
        )
    }

    /**
     * 加载指定服务商的配置
     */
    private fun loadProviderConfig(providerId: String): ProviderConfig {
        val prefix = "provider_${providerId}_"
        return ProviderConfig(
            apiKey = securePrefs.getString("${prefix}api_key", "") ?: "",
            model = prefs.getString("${prefix}model", "") ?: "",
            cachedModels = prefs.getStringSet("${prefix}cached_models", emptySet())?.toList() ?: emptyList(),
            customBaseUrl = prefs.getString("${prefix}custom_base_url", "") ?: ""
        )
    }

    /**
     * 保存指定服务商的配置
     */
    private fun saveProviderConfig(providerId: String, config: ProviderConfig) {
        val prefix = "provider_${providerId}_"
        securePrefs.edit().putString("${prefix}api_key", config.apiKey).apply()
        prefs.edit()
            .putString("${prefix}model", config.model)
            .putStringSet("${prefix}cached_models", config.cachedModels.toSet())
            .putString("${prefix}custom_base_url", config.customBaseUrl)
            .apply()
    }

    /**
     * 更新当前服务商的配置
     */
    private fun updateCurrentConfig(update: (ProviderConfig) -> ProviderConfig) {
        val currentId = _settings.value.currentProviderId
        val currentConfig = _settings.value.currentConfig
        val newConfig = update(currentConfig)

        saveProviderConfig(currentId, newConfig)

        val newConfigs = _settings.value.providerConfigs.toMutableMap()
        newConfigs[currentId] = newConfig
        _settings.value = _settings.value.copy(providerConfigs = newConfigs)
    }

    fun updateApiKey(apiKey: String) {
        updateCurrentConfig { it.copy(apiKey = apiKey) }
    }

    fun updateBaseUrl(baseUrl: String) {
        // 自定义服务商和 MAI-UI 可以修改 URL
        val providerId = _settings.value.currentProviderId
        if (providerId == "custom" || providerId == "mai_ui") {
            updateCurrentConfig { it.copy(customBaseUrl = baseUrl) }
        }
    }

    fun updateModel(model: String) {
        updateCurrentConfig { it.copy(model = model) }
    }

    /**
     * 更新缓存的模型列表（从 API 获取后调用）
     */
    fun updateCachedModels(models: List<String>) {
        val distinctModels = models.distinct()
        updateCurrentConfig { it.copy(cachedModels = distinctModels) }
    }

    /**
     * 清空缓存的模型列表
     */
    fun clearCachedModels() {
        updateCurrentConfig { it.copy(cachedModels = emptyList()) }
    }

    /**
     * 选择服务商（切换时自动加载该服务商的配置）
     */
    fun selectProvider(provider: ApiProvider) {
        prefs.edit().putString("current_provider_id", provider.id).apply()
        _settings.value = _settings.value.copy(currentProviderId = provider.id)
    }

    /**
     * 获取当前服务商
     */
    fun getCurrentProvider(): ApiProvider {
        return _settings.value.currentProvider
    }

    /**
     * 判断是否使用自定义 URL
     */
    fun isCustomUrl(): Boolean {
        return _settings.value.currentProviderId == "custom"
    }

    fun updateThemeMode(themeMode: ThemeMode) {
        prefs.edit().putString("theme_mode", themeMode.name).apply()
        _settings.value = _settings.value.copy(themeMode = themeMode)
    }

    fun setOnboardingSeen() {
        prefs.edit().putBoolean("has_seen_onboarding", true).apply()
        _settings.value = _settings.value.copy(hasSeenOnboarding = true)
    }

    fun updateMaxSteps(maxSteps: Int) {
        val validSteps = maxSteps.coerceIn(5, 100) // 限制范围 5-100
        prefs.edit().putInt("max_steps", validSteps).apply()
        _settings.value = _settings.value.copy(maxSteps = validSteps)
    }

    fun updateAutoTimeoutPauseSeconds(seconds: Int) {
        val validSeconds = if (seconds <= 0) 0 else seconds.coerceIn(5, 3600)
        prefs.edit().putInt("auto_timeout_pause_seconds", validSeconds).apply()
        _settings.value = _settings.value.copy(autoTimeoutPauseSeconds = validSeconds)
    }

    fun updateCloudCrashReportEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("cloud_crash_report_enabled", enabled).apply()
        _settings.value = _settings.value.copy(cloudCrashReportEnabled = enabled)
    }

    fun updateRootModeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("root_mode_enabled", enabled).apply()
        _settings.value = _settings.value.copy(rootModeEnabled = enabled)
        // 关闭 Root 模式时，同时关闭 su -c
        if (!enabled) {
            updateSuCommandEnabled(false)
        }
    }

    fun updateSuCommandEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("su_command_enabled", enabled).apply()
        _settings.value = _settings.value.copy(suCommandEnabled = enabled)
    }

    fun updateControlMode(mode: ControlMode) {
        prefs.edit().putString("control_mode", mode.name).apply()
        _settings.value = _settings.value.copy(controlMode = mode)
    }

    fun updateCustomSystemPrompt(prompt: String) {
        prefs.edit().putString("custom_system_prompt", prompt).apply()
        _settings.value = _settings.value.copy(customSystemPrompt = prompt)
    }

    fun updateWebSearchEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("web_search_enabled", enabled).apply()
        _settings.value = _settings.value.copy(webSearchEnabled = enabled)
    }

    fun updateThinkingLevel(level: Int) {
        prefs.edit().putInt("thinking_level", level).apply()
        _settings.value = _settings.value.copy(thinkingLevel = level)
    }

    fun updateShowThinking(show: Boolean) {
        prefs.edit().putBoolean("show_thinking", show).apply()
        _settings.value = _settings.value.copy(showThinking = show)
    }

    fun updateCompressionModel(model: String) {
        prefs.edit().putString("compression_model", model).apply()
        _settings.value = _settings.value.copy(compressionModel = model)
    }

    fun updateCompressionTriggerPercent(percent: Int) {
        prefs.edit().putInt("compression_trigger_percent", percent).apply()
        _settings.value = _settings.value.copy(compressionTriggerPercent = percent)
    }

    fun updateCompressionKeepPercent(percent: Int) {
        prefs.edit().putInt("compression_keep_percent", percent).apply()
        _settings.value = _settings.value.copy(compressionKeepPercent = percent)
    }

    fun updateModelContextLength(length: Int) {
        prefs.edit().putInt("model_context_length", length).apply()
        _settings.value = _settings.value.copy(modelContextLength = length)
    }

    /** 合并保存从 /models 接口读到的各模型上下文长度 */
    fun updateModelContexts(contexts: Map<String, Int>) {
        if (contexts.isEmpty()) return
        val merged = _settings.value.modelContexts + contexts
        val obj = org.json.JSONObject()
        for ((k, v) in merged) {
            obj.put(k, v)
        }
        prefs.edit().putString("model_contexts_json", obj.toString()).apply()
        _settings.value = _settings.value.copy(modelContexts = merged)
    }

    /**
     * 追加一条长期记忆（任务结束后调用）。
     * 攒到 8000 字即触发模型压缩（任务开始时执行：最新 10% 留原文，其余压成摘要）；
     * 这里的 12000 字只是防止极端情况下无限增长的兜底硬顶。
     */
    fun appendLongTermMemory(entry: String) {
        val trimmed = entry.trim()
        if (trimmed.isEmpty()) {
            return
        }
        val current = _settings.value.longTermMemory
        var combined = if (current.isBlank()) trimmed else current + "\n\n" + trimmed
        if (combined.length > 12000) {
            combined = combined.takeLast(12000)
            // 尽量从一条完整记忆的开头截断
            val firstBreak = combined.indexOf("【任务】")
            if (firstBreak > 0) {
                combined = combined.substring(firstBreak)
            }
        }
        prefs.edit().putString("long_term_memory", combined).apply()
        _settings.value = _settings.value.copy(longTermMemory = combined)
    }

    fun clearLongTermMemory() {
        prefs.edit().remove("long_term_memory").apply()
        _settings.value = _settings.value.copy(longTermMemory = "")
    }

    /**
     * 整体替换长期记忆（模型压缩后回写时使用）
     */
    fun updateLongTermMemory(text: String) {
        prefs.edit().putString("long_term_memory", text).apply()
        _settings.value = _settings.value.copy(longTermMemory = text)
    }
}

private fun parseModelContexts(json: String?): Map<String, Int> {
    if (json.isNullOrBlank()) return emptyMap()
    return try {
        val obj = org.json.JSONObject(json)
        val map = mutableMapOf<String, Int>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optInt(k, 0)
            if (v > 0) map[k] = v
        }
        map
    } catch (e: Exception) {
        emptyMap()
    }
}

/**
 * 某个模型实际生效的上下文长度（tokens）：
 * 手动设置 > 平台接口读到 > 内置对照表 > 默认 128K
 */
fun AppSettings.contextTokensFor(model: String): Int {
    if (modelContextLength > 0) return modelContextLength
    modelContexts[model]?.let { return it }
    return builtinContextTokens(model) ?: 128000
}

/** 上下文长度的来源说明（设置页展示用） */
fun AppSettings.contextSourceFor(model: String): String = when {
    modelContextLength > 0 -> "手动设置"
    modelContexts.containsKey(model) -> "接口读取"
    builtinContextTokens(model) != null -> "内置对照表"
    else -> "默认值"
}

/**
 * 常见模型上下文长度对照表（tokens），按模型名小写包含匹配，先匹配更具体的。
 * 数值于 2026-12-05 逐项按各厂商官方文档/官方页面查证，2026-12-08 复查补齐 11 月新旗舰
 * （GPT-6、Claude 5 代、GLM-5、Qwen4/Qwen3.8、Kimi K3、豆包 Seed 2.1、Grok 4.6/4.7、Mistral Large 4、MiniMax-M4），
 * 2026-12-09 补漏三家此前未收录的百万上下文模型（小米 MiMo-V2.6、蚂蚁 Ling-3.2-flash、Amazon Ergo），
 * 2026-12-10 补 Meta Muse 家族（Wonder/Spark/Ember 全系 1,048,576，Ember 1.1 于 12-08 发布；Spark 须先于讯飞 spark 规则匹配），
 * 2026-12-11 补中国电信星辰 Xing4.1（官方原生 1M，11-23 开源、基线漏收）与微软 MAI Code（官方模型卡 1,050,000）；
 * 同日晚间做厂商前缀审计：Kimi 规则须先于 moonshot 兜底（moonshotai/kimi-k3 此前被低估约 8 倍），豆包旧快照补点号写法；
 * 2026-12-20 发版前复查：DeepSeek V4.1-Flash-1214 与 Gemini Helium 已被现有家族规则覆盖；
 * 新增 Mistral 5 Flash/Nano、Meta Muse Glimmer 1.5、Prime Intellect INTELLECT-4。
 * MAI Code 2.1 仍无微软官方上下文值、Grok 4.8 仍未发布，均不收录。
 * 官方只写 K/M 简写者按其记法换算。
 * 查不到官方值的型号不收录（走接口读取或默认值）。
 */
fun builtinContextTokens(model: String): Int? {
    val m = model.lowercase()
    return when {
        // DeepSeek（api-docs.deepseek.com 定价页：现行型号 1M；VL2 为开源权重 config）
        "deepseek-vl2" in m -> 4096
        "deepseek" in m -> 1048576
        // OpenAI（developers.openai.com 模型页：GPT-6 家族 1,050,000）
        "gpt-6" in m -> 1050000
        "gpt-5-chat" in m -> 128000
        "gpt-5" in m -> 400000
        "gpt-4.1" in m -> 1047576
        "gpt-4-32k" in m -> 32768
        "gpt-4o" in m -> 128000
        "gpt-4-turbo" in m -> 128000
        "gpt-4" in m -> 8192
        "gpt-3.5" in m -> 16385
        "o1-preview" in m -> 128000
        "o1" in m -> 200000
        "o3" in m -> 200000
        "o4-mini" in m -> 200000
        // Anthropic（platform.claude.com 模型页：5 代全系 1M；4 代及更早 200K）
        "claude-fable" in m -> 1000000
        "claude-mythos" in m -> 1000000
        "opus-5" in m -> 1000000
        "sonnet-5" in m -> 1000000
        "haiku-5" in m -> 1000000
        "claude" in m -> 200000
        // Google Gemini（cloud.google.com 模型页）
        "gemini-1.5-pro" in m -> 2000000
        "gemini-1.5" in m -> 1000000
        "gemini" in m -> 1048576
        // 智谱 GLM（Z.ai 模型文档：5 代 1,048,576；4.7/4.6 为 200K，官方 K 记法；4.7 官方权重 config max_position_embeddings=202752）
        "glm-4v-flash" in m -> 4000
        "glm-4v" in m -> 16000
        "glm-4.1v" in m -> 64000
        "glm-5" in m -> 1048576
        "glm-4.7" in m -> 200000
        "glm-4.6" in m -> 200000
        "glm" in m -> 128000
        // 小米 MiMo（官方模型卡/config：V2.6 Pro/Flash 为 1,048,576；Distill-Qwen-9B 不在 API，不收录）
        "mimo-v2.6-pro" in m -> 1048576
        "mimo-v2.6-flash" in m -> 1048576
        // 蚂蚁 inclusionAI Ling（官方模型卡：Ling-3.2-flash 1M 窗口，官方配方 context-length=1048576；部分服务商路由上限更低，接口读取优先可覆盖）
        "ling-3.2-flash" in m -> 1048576
        // Amazon Ergo（Amazon FMR 官方模型卡：1,048,576）
        "ergo" in m -> 1048576
        // 通义 Qwen（百炼模型页：Qwen4 / Qwen3.8 云端 1,000,000）
        "qwen4" in m -> 1000000
        "qwen3.8" in m -> 1000000
        "qwen-long" in m -> 10000000
        "qwen3-max" in m -> 262144
        "qwen-max" in m -> 32768
        "qwen-plus" in m -> 1000000
        "qwen-flash" in m -> 1000000
        "qwen-turbo" in m -> 1000000
        "qwen2.5-vl" in m -> 131072
        "qwen-vl" in m -> 128000
        "qwen2.5" in m -> 131072
        "qwen" in m -> 131072
        // Moonshot Kimi（官方价格说明页：K3 系列 1,048,576、K2 系列 262,144）
        "moonshot-v1-8k" in m -> 8192
        "moonshot-v1-32k" in m -> 32768
        "moonshot-v1-128k" in m -> 131072
        // Kimi 须先于 moonshot 兜底匹配：moonshotai/kimi-k3 等带厂商前缀的 ID 会先命中 moonshot 而被低估约 8 倍（2026-12-11 前缀审计发现）
        "kimi-k3" in m -> 1048576
        "kimi-k2.8" in m -> 1048576
        "kimi-k2-0711" in m -> 131072
        "kimi" in m -> 262144
        "moonshot" in m -> 131072
        // 豆包 Doubao（火山方舟模型列表：Seed 2.1 Pro 现行快照 1024K、旧快照 256K）
        "doubao-seed-2-1-pro-260915" in m -> 1048576
        "doubao-seed-2.1-pro-260628" in m -> 256000
        "doubao-seed-2.1-pro" in m -> 1048576
        "doubao-seed-2.1-lite" in m -> 1048576
        "doubao-seed-evolving" in m -> 1048576
        "doubao-seed-2-1-pro-260628" in m -> 256000
        "doubao-1-5-pro-32k-character" in m -> 32000
        "doubao-1-5-pro" in m -> 128000
        "doubao-1-5-lite" in m -> 32000
        "doubao-1-5-vision" in m -> 32000
        "doubao" in m -> 256000
        // Meta Llama（github.com/meta-llama 官方模型卡）
        "llama-4-scout" in m -> 10000000
        "llama-4" in m -> 1000000
        "llama" in m -> 131072
        // xAI Grok（xAI API 文档：4.6/4.7 为 500,000）
        "grok-4.7" in m -> 500000
        "grok-4.6" in m -> 500000
        "grok-4-fast" in m -> 2000000
        "grok-4" in m -> 256000
        "grok" in m -> 131072
        // Mistral（官方模型卡：Large 4 max_context_length=1048576；Mistral 5 Flash/Nano 官方记 1M）
        "mistral-5" in m -> 1000000
        "mistral-large-4" in m -> 1048576
        "mistral-medium-2508" in m -> 128000
        "mistral-large" in m -> 256000
        "mistral-medium" in m -> 256000
        "mistral-small" in m -> 256000
        "ministral" in m -> 256000
        "codestral" in m -> 128000
        "pixtral" in m -> 128000
        "mistral" in m -> 128000
        // 百度文心 ERNIE（cloud.baidu.com 千帆模型列表 / ai.baidu.com 模型表）
        "ernie-5.5-flash" in m -> 1000000
        "ernie-4.5-turbo-vl-32k" in m -> 32000
        "ernie-4.5-turbo-32k" in m -> 32000
        "ernie-x1.1" in m -> 64000
        "ernie-x1" in m -> 32000
        "ernie-4.0-turbo-8k" in m -> 8000
        "ernie" in m -> 128000
        // 腾讯混元（cloud.tencent.com TokenHub 列表；官方记 1024k / 256k）
        "hy4" in m -> 1048576
        "hy3" in m -> 256000
        "hunyuan-turbos-vision" in m -> 32000
        // MiniMax（minimax.io 发布页：M4 为 1M）
        "minimax-m4" in m -> 1000000
        "minimax-m1" in m -> 1000000
        "minimax-m3.1" in m -> 1000000
        "minimax-m3" in m -> 1000000
        "minimax-text-01" in m -> 1000000
        "minimax" in m -> 204800
        // 阶跃 Step（platform.stepfun.com 模型列表）
        "step-5" in m -> 1000000
        "step-3.7" in m -> 256000
        "step-3.5-flash" in m -> 256000
        "step-1o-turbo-vision" in m -> 32000
        "step-2-16k" in m -> 16000
        "step-1v-32k" in m -> 32000
        "step-1v-8k" in m -> 8000
        "step-1-32k" in m -> 32000
        "step-1-8k" in m -> 8000
        // 零一万物 Yi（platform.lingyiwanwu.com 文档）
        "yi-lightning" in m -> 16384
        "yi-vision-v2" in m -> 16384
        // Meta Muse 家族（dev.meta.ai 官方模型页：Wonder/Spark/Ember 全系 1,048,576；须排在讯飞 spark 规则之前，防 muse-spark 被误伤）
        "muse-wonder" in m -> 1048576
        "muse-spark" in m -> 1048576
        "muse-ember" in m -> 1048576
        "muse-glimmer-1.5" in m -> 1048576
        "muse-glimmer-1-5" in m -> 1048576
        // 讯飞星火 Spark（xfyun.cn 文档：输入 content 累计上限口径）
        "pro-128k" in m -> 131072
        "max-32k" in m -> 32768
        "4.0ultra" in m -> 32768
        "generalv3" in m -> 8192
        "spark" in m -> 8192
        // 中国电信星辰 Xing（官方仓库 XingChen-AGI/Xing4.1-Preview README：原生 1M 上下文；TeleAI 开放平台 OpenAI 兼容 API，模型名 Xing4.1-Preview）
        "xing4.1" in m -> 1000000
        // Microsoft MAI Code（官方模型卡 2026-11-17：1,050,000，输入上限 922,000；现于 Copilot，OpenRouter 等已宣布跟进）
        "mai-code" in m -> 1050000
        // Prime Intellect INTELLECT-4（官方模型卡：1M tokens）
        "intellect-4" in m -> 1000000
        else -> null
    }
}
