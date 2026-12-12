package com.roubao.autopilot.data

import org.json.JSONObject

/**
 * 思考等级（输入框右半边滑块，五档，英文标签）。
 * Off = 明确关闭思考；Low/Medium/High/Max 强度递增。
 */
enum class ThinkingLevel(val label: String) {
    OFF("Off"),
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High"),
    MAX("Max");

    companion object {
        fun fromIndex(index: Int): ThinkingLevel =
            values().getOrElse(index) { MEDIUM }
    }
}

/**
 * 把思考等级映射成各厂商的请求参数，写进 chat/completions 请求体。
 *
 * 映射表（按模型名识别厂商，查不到的用通用 OpenAI 兼容字段兜底）：
 * - Claude：thinking {type: enabled, budget_tokens: 1024/4096/8192/16384}；Off → {type: disabled}
 * - Qwen（通义）：enable_thinking + thinking_budget 1024/4096/8192/16384；Off → enable_thinking=false
 * - DeepSeek / GLM / Kimi / 豆包 / MiniMax / 混元 / 文心等：thinking {type: enabled/disabled}（这类只有开关、无强度档）
 * - Grok：reasoning_effort low/low/high/high；Off → none
 * - 通用（GPT-5/6、o 系列、Codex、Muse、Ergo、Ling、MiMo 等及未知厂商）：
 *   reasoning_effort low/medium/high/high（Max 取最高兼容档 high）；Off → minimal（近乎不思考）
 *
 * 不支持思考参数的模型由调用方在请求失败时去掉这些字段重试（见 VLMClient），不会报错卡死。
 * 返回写入的字段名集合，供失败重试时精确移除。
 */
fun applyThinkingParams(body: JSONObject, model: String, level: ThinkingLevel): Set<String> {
    val m = model.lowercase()
    val written = mutableSetOf<String>()
    fun put(key: String, value: Any) {
        body.put(key, value)
        written.add(key)
    }
    val budgets = intArrayOf(0, 1024, 4096, 8192, 16384)
    val budget = budgets[level.ordinal]
    when {
        m.contains("claude") -> {
            if (level == ThinkingLevel.OFF) {
                put("thinking", JSONObject().put("type", "disabled"))
            } else {
                put(
                    "thinking", JSONObject()
                        .put("type", "enabled")
                        .put("budget_tokens", budget)
                )
                // Claude 要求 max_tokens 必须大于思考预算
                val maxTokens = body.optInt("max_tokens", 8192)
                if (maxTokens <= budget) body.put("max_tokens", budget + 4096)
            }
        }
        m.contains("qwen") || m.contains("qwq") -> {
            put("enable_thinking", level != ThinkingLevel.OFF)
            if (level != ThinkingLevel.OFF) put("thinking_budget", budget)
        }
        m.contains("deepseek") || m.contains("glm") || m.contains("chatglm") ||
            m.contains("kimi") || m.contains("moonshot") || m.contains("doubao") ||
            m.contains("seed") || m.contains("minimax") || m.contains("hunyuan") ||
            m.contains("ernie") || m.contains("step") || m.contains("yi-") ||
            m.contains("spark") || m.contains("xing") -> {
            put(
                "thinking", JSONObject()
                    .put("type", if (level == ThinkingLevel.OFF) "disabled" else "enabled")
            )
        }
        m.contains("grok") -> {
            put(
                "reasoning_effort", when (level) {
                    ThinkingLevel.OFF -> "none"
                    ThinkingLevel.LOW, ThinkingLevel.MEDIUM -> "low"
                    ThinkingLevel.HIGH, ThinkingLevel.MAX -> "high"
                }
            )
        }
        else -> {
            // 通用 OpenAI 兼容字段兜底（GPT / o 系列 / Gemini / Muse / 未知厂商）
            put(
                "reasoning_effort", when (level) {
                    ThinkingLevel.OFF -> "minimal"
                    ThinkingLevel.LOW -> "low"
                    ThinkingLevel.MEDIUM -> "medium"
                    ThinkingLevel.HIGH, ThinkingLevel.MAX -> "high"
                }
            )
        }
    }
    return written
}
