package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable

/**
 * 输入预测配置：回复结束后额外调用预测模型，生成用户下一句最可能输入的文本，
 * 在空输入框中以灰色占位显示，按空格或长按填充后可编辑。
 *
 * [modelId] 为空表示跟随当前对话模型；[reasoningEffort] 取值：
 * [EFFORT_FOLLOW] 跟随当前会话思考档位、"default" 模型默认、"low"/"high"/"max" 固定档位
 * （超出模型支持范围时由能力表归一化）。
 */
@Serializable
internal data class InputPredictionSettings(
    val enabled: Boolean = true,
    val modelId: String? = null,
    val reasoningEffort: String? = ReasoningEffort.LOW.wireValue,
) {
    val followsSessionEffort: Boolean get() = reasoningEffort == EFFORT_FOLLOW

    val resolvedReasoningEffort: ReasoningEffort?
        get() = ReasoningEffort.fromWireValue(reasoningEffort)

    companion object {
        const val EFFORT_FOLLOW = "follow"
    }
}
