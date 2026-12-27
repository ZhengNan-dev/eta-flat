package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable

/**
 * 独立卡片生成模型配置。
 *
 * [modelId] 是 provider_models 的 [Model.id]（不是 API modelId）。为空表示关闭独立生成，
 * 沿用当前主模型在回复内直接输出 eta-widget；指定具体模型且对应服务商与模型仍启用时，
 * 主模型通过 `generate_widget` 工具请求独立模型生成卡片 HTML。
 * [reasoningEffort] 为空表示自动选择最低可用思考等级（优先关闭思考），与未加此字段前的
 * 行为一致；显式指定时按该档位生成，超出模型支持范围时由能力表归一化。
 */
@Serializable
internal data class CardGenerationSettings(
    val modelId: String? = null,
    val reasoningEffort: String? = null,
) {
    val resolvedReasoningEffort: ReasoningEffort?
        get() = ReasoningEffort.fromWireValue(reasoningEffort)
}
