package github.ponyhuang.gimi.data.modelaccess.deepseek.llm

import com.anthropic.core.JsonMissing
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.ThinkingConfigAdaptive
import com.anthropic.models.messages.ThinkingConfigDisabled
import com.anthropic.models.messages.ThinkingConfigEnabled
import com.anthropic.models.messages.ThinkingConfigParam
import com.google.adk.kt.types.ThinkingConfig
import com.google.adk.kt.types.ThinkingLevel

/**
 * 一次请求解析出的思考参数。
 *
 * @property thinking 明确的开关或 adaptive 模式；null 保留模型默认行为。
 * @property effort adaptive 模式的推理强度；与 JSON 输出格式合并后写入 output_config。
 */
internal data class DeepSeekMessageThinkingParameters(
    val thinking: ThinkingConfigParam? = null,
    val effort: OutputConfig.Effort? = null,
) {
    val isEnabled: Boolean get() = effort != null || thinking?.isDisabled() == false
}

/** DeepSeek 不使用 thinking.budget_tokens；保留调用方选择的思考模式。 */
internal object DeepSeekMessageThinkingPolicy {
    fun resolve(config: ThinkingConfig?): DeepSeekMessageThinkingParameters {
        if (config == null) return DeepSeekMessageThinkingParameters()
        if (config.includeThoughts == false || config.thinkingBudget == 0) {
            return DeepSeekMessageThinkingParameters(ThinkingConfigParam.ofDisabled(ThinkingConfigDisabled.builder().build()))
        }
        if ((config.thinkingBudget ?: 0) < 0) return adaptive(config.thinkingLevel)
        if (config.thinkingBudget == null && config.thinkingLevel == null && config.includeThoughts != true) {
            return DeepSeekMessageThinkingParameters()
        }
        return DeepSeekMessageThinkingParameters(
            thinking = ThinkingConfigParam.ofEnabled(
                ThinkingConfigEnabled.builder().budgetTokens(JsonMissing.of()).build(),
            ),
        )
    }

    private fun adaptive(level: ThinkingLevel?) = DeepSeekMessageThinkingParameters(
        thinking = ThinkingConfigParam.ofAdaptive(ThinkingConfigAdaptive.builder()
            .display(ThinkingConfigAdaptive.Display.SUMMARIZED).build()),
        effort = when (level) {
            null -> null
            // adaptive 没有 minimal；不使用部分模型不支持的 max 来凑四档。
            ThinkingLevel.MINIMAL, ThinkingLevel.LOW -> OutputConfig.Effort.LOW
            ThinkingLevel.MEDIUM -> OutputConfig.Effort.MEDIUM
            ThinkingLevel.HIGH, ThinkingLevel.THINKING_LEVEL_UNSPECIFIED -> OutputConfig.Effort.HIGH
        },
    )
}
