package io.github.mangi.eta.data.provider

import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.ProviderSourceTypes
import io.github.mangi.eta.data.model.ReasoningEffort

internal object ReasoningCapabilityResolver {
    private val lowToMax = listOf(
        ReasoningEffort.LOW,
        ReasoningEffort.MEDIUM,
        ReasoningEffort.HIGH,
        ReasoningEffort.XHIGH,
        ReasoningEffort.MAX,
    )
    private val lowToXHigh = listOf(
        ReasoningEffort.LOW,
        ReasoningEffort.MEDIUM,
        ReasoningEffort.HIGH,
        ReasoningEffort.XHIGH,
    )

    /**
     * 自定义网关导入模型的默认思考能力。
     *
     * 本地/第三方网关的 `/models` 通常只返回 id 与 owned_by，不带任何思考能力
     * 元数据；把“未知”当成“不支持”会让所有导入模型都没有思考入口。网关模型
     * 默认按支持思考处理，但档位必须按模型实际支持的来：先按模型名推断所属
     * 家族的真实档位（[inferredCapabilities]），推断不出的只给思考开关
     * （Off/Default，Default 不下发额外参数、沿用网关/模型自身默认），
     * 不再给所有模型塞一整套 Low~Max 假档位。用户可在模型编辑页关掉
     * （覆盖为 false）或手动勾选实际支持的档位。
     */
    fun gatewayDefaultCapabilities(modelId: String? = null): ModelReasoningCapabilities =
        modelId?.let(::inferredCapabilities) ?: capabilities(
            supported = emptyList(),
            canDisable = true,
        )

    /**
     * 旧版网关默认落盘的全档位能力指纹：Low~Max 全开、可关闭、无默认档。
     * 这不是任何模型的真实元数据，遇到时按模型名重新推断，让已导入的旧模型
     * 不用重新拉取也能显示真实档位。用户手动覆盖（reasoningOverride）不在此列。
     */
    fun isLegacyGatewayDefault(capabilities: ModelReasoningCapabilities?): Boolean =
        capabilities != null &&
            capabilities.supportedEfforts == lowToMax &&
            capabilities.defaultEffort == null &&
            capabilities.defaultEnabled == true &&
            capabilities.canDisable &&
            !capabilities.mandatory &&
            !capabilities.supportsBudget &&
            capabilities.maxBudgetTokens == null

    fun resolve(
        sourceType: String,
        model: Model,
        inferExactCatalogModel: Boolean = false,
        defaultUnknownToThinking: Boolean = false,
    ): ModelReasoningCapabilities? =
        resolveInternal(sourceType, model, inferExactCatalogModel, defaultUnknownToThinking)
            ?.withNativeUltra(sourceType, model.modelId)

    private fun resolveInternal(
        sourceType: String,
        model: Model,
        inferExactCatalogModel: Boolean,
        defaultUnknownToThinking: Boolean,
    ): ModelReasoningCapabilities? {
        if (model.effectiveReasoning == false) return null
        val stored = model.effectiveReasoningCapabilities
        if (stored != null &&
            !(model.reasoningOverride == null && isLegacyGatewayDefault(stored))
        ) {
            return stored
        }
        if (model.effectiveReasoning != true) {
            if (inferExactCatalogModel) {
                catalogCapabilities(sourceType, model.modelId)?.let { return it }
            }
            return if (defaultUnknownToThinking) {
                gatewayDefaultCapabilities(model.modelId)
            } else {
                null
            }
        }
        return catalogCapabilities(sourceType, model.modelId)
            ?: inferredCapabilities(model.modelId)
            ?: familyCapabilities(sourceType, model.modelId)
            ?: if (defaultUnknownToThinking || sourceType == ProviderSourceTypes.CUSTOM) {
                gatewayDefaultCapabilities(model.modelId)
            } else {
                ModelReasoningCapabilities(
                    defaultEnabled = true,
                    mandatory = true,
                )
            }
    }

    /**
     * 按模型名推断真实思考档位，与提供商无关：网关里的模型 id 常带渠道前缀
     * （`cn:deepseek-v4.1-flash`、`raccoon/sn-deepseek-v4-1-flash-1214`、
     * `Kimi-K3.1-Pro`），先剥前缀、统一版本分隔符，再按家族规则匹配。
     * 档位数据与 [catalogCapabilities] 的官方目录保持一致；认不出具体型号的
     * 只给思考开关（空档位 + 可关闭），不臆造档位。完全认不出的返回 null。
     */
    fun inferredCapabilities(modelId: String): ModelReasoningCapabilities? {
        val model = coreModelId(modelId)
        val lowHighMax = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX)
        return when {
            model.startsWith("kimi-k3") -> capabilities(
                lowHighMax, mandatory = true, defaultEffort = ReasoningEffort.MAX,
            )
            model.startsWith("kimi-k2.7-code") -> mandatoryDefault()
            model.startsWith("kimi-") -> toggleOnly()

            model.startsWith("deepseek-v4.1-flash") ||
                model.startsWith("deepseek-v4-flash") ||
                model == "deepseek-flash" -> capabilities(
                lowHighMax, canDisable = true, defaultEffort = ReasoningEffort.HIGH,
            )
            model.startsWith("deepseek-v4-pro") -> capabilities(
                listOf(ReasoningEffort.HIGH, ReasoningEffort.MAX),
                canDisable = true,
                defaultEffort = ReasoningEffort.HIGH,
            )
            model.startsWith("deepseek") -> toggleOnly()

            model.startsWith("qwen3.8") -> capabilities(
                listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.XHIGH),
                canDisable = true,
                defaultEffort = ReasoningEffort.XHIGH,
            )
            model.startsWith("qwen3.7") -> capabilities(
                lowToMax,
                canDisable = true,
                supportsBudget = true,
                maxBudgetTokens = 262_144,
                defaultEffort = ReasoningEffort.MAX,
            )
            model.startsWith("qwen") -> toggleOnly()

            model.startsWith("glm-5.4") -> capabilities(
                lowHighMax, mandatory = true, defaultEffort = ReasoningEffort.HIGH,
            )
            model.startsWith("glm-5.2") || model.startsWith("glm-5.3") -> capabilities(
                lowHighMax, canDisable = true, defaultEffort = ReasoningEffort.HIGH,
            )
            model.startsWith("glm-") -> toggleOnly()

            model.startsWith("claude-fable-5") -> capabilities(
                lowToMax, mandatory = true, defaultEffort = ReasoningEffort.HIGH,
            )
            model.startsWith("claude-opus-5") -> capabilities(
                lowToMax, mandatory = true, defaultEffort = ReasoningEffort.MEDIUM,
            )
            model.startsWith("claude-opus-4.8") || model.startsWith("claude-sonnet-5") ->
                capabilities(lowToMax, canDisable = true, defaultEffort = ReasoningEffort.HIGH)
            model.startsWith("claude-") -> toggleOnly()

            model.startsWith("gpt-6-astra") -> capabilities(lowToMax, mandatory = true)
            model.startsWith("gpt-6.1") -> capabilities(
                lowToMax, mandatory = true, defaultEffort = ReasoningEffort.MEDIUM,
            )
            model.startsWith("gpt-6") || model.startsWith("gpt-5.6") -> capabilities(
                lowToMax, canDisable = true, defaultEffort = ReasoningEffort.MEDIUM,
            )
            model.startsWith("gpt-5.5") -> capabilities(
                lowToXHigh, canDisable = true, defaultEffort = ReasoningEffort.MEDIUM,
            )
            model.startsWith("gpt-") || model.startsWith("o1") ||
                model.startsWith("o3") || model.startsWith("o4") -> toggleOnly()

            model.startsWith("gemini-") || model.startsWith("gemma") ->
                GeminiModelCapabilities.reasoningCapabilities(model) ?: when {
                    "2.5-pro" in model -> capabilities(
                        listOf(
                            ReasoningEffort.MINIMAL,
                            ReasoningEffort.LOW,
                            ReasoningEffort.MEDIUM,
                            ReasoningEffort.HIGH,
                        ),
                        mandatory = true,
                        supportsBudget = true,
                        maxBudgetTokens = 32_768,
                    )
                    "2.5-flash" in model -> capabilities(
                        listOf(
                            ReasoningEffort.MINIMAL,
                            ReasoningEffort.LOW,
                            ReasoningEffort.MEDIUM,
                            ReasoningEffort.HIGH,
                        ),
                        canDisable = true,
                        supportsBudget = true,
                        maxBudgetTokens = 24_576,
                    )
                    else -> toggleOnly()
                }

            model.startsWith("doubao-seed") -> capabilities(
                listOf(
                    ReasoningEffort.MINIMAL,
                    ReasoningEffort.LOW,
                    ReasoningEffort.MEDIUM,
                    ReasoningEffort.HIGH,
                ),
                canDisable = true,
                defaultEffort = ReasoningEffort.HIGH,
            )
            model.startsWith("doubao") -> toggleOnly()

            model.startsWith("mimo") -> toggleOnly()
            model.startsWith("minimax") -> mandatoryDefault()

            model.startsWith("step-5") || model.startsWith("step-3.7-flash") -> capabilities(
                listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH),
                mandatory = true,
                defaultEffort = ReasoningEffort.MEDIUM,
            )
            model.startsWith("step-3.5-flash") -> capabilities(
                listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH),
                mandatory = true,
            )
            model.startsWith("step-") -> mandatoryDefault()

            model.startsWith("hy4") || model.startsWith("hunyuan") -> toggleOnly()
            model.startsWith("grok") -> toggleOnly()

            else -> null
        }
    }

    private fun toggleOnly() = capabilities(supported = emptyList(), canDisable = true)

    /** 剥渠道前缀并统一版本分隔符：`raccoon/sn-deepseek-v4-1-flash-1214` → `deepseek-v4.1-flash-1214`。 */
    private fun coreModelId(modelId: String): String {
        var model = modelId.trim().lowercase()
        model = model.substringAfterLast('/').substringAfterLast(':')
        val markerIndex = FAMILY_MARKERS
            .map { model.indexOf(it) }
            .filter { it > 0 }
            .minOrNull()
        if (markerIndex != null) model = model.substring(markerIndex)
        return model.replace(VERSION_SEPARATOR, ".")
    }

    /**
     * 带原生 `ultra` 档的 GPT 型号：Sol 与 Astra 的 GPT-6 系列（含 6.x 小版本与日期快照）和 GPT-5.6 Sol。
     * Luna、Terra 等型号没有这一档；此元数据不影响用户手动选择的思考档位。
     *
     * 网关模型 id 常带渠道前缀，先剥前缀再匹配；[coreModelId] 会把日期快照的分隔符
     * （`2026-01-01`）也统一成点，所以原始剥前缀结果与 core id 两个候选都试。
     */
    fun supportsNativeUltra(modelId: String): Boolean {
        val stripped = modelId.trim().lowercase().substringAfterLast('/').substringAfterLast(':')
        return NATIVE_ULTRA_MODEL.matches(stripped) ||
            NATIVE_ULTRA_MODEL.matches(coreModelId(modelId))
    }

    /**
     * resolve 出口统一补标：stored 提前 return、gpt-6/gpt-5.6 推断、官方目录三条路都覆盖。
     * 只认 OPENAI/CUSTOM 来源——同一型号挂在百炼等来源下不标；该标记不改写请求强度。
     */
    private fun ModelReasoningCapabilities.withNativeUltra(
        sourceType: String,
        modelId: String,
    ): ModelReasoningCapabilities =
        if (!nativeUltra &&
            (sourceType == ProviderSourceTypes.OPENAI || sourceType == ProviderSourceTypes.CUSTOM) &&
            supportsNativeUltra(modelId)
        ) {
            copy(nativeUltra = true)
        } else {
            this
        }

    private val NATIVE_ULTRA_MODEL =
        Regex("""^gpt-(?:6(?:\.\d+)?-(?:sol|astra)|5\.6-sol)(?:-\d{4}-\d{2}-\d{2})?$""")

    private val VERSION_SEPARATOR = Regex("""(?<=\d)-(?=\d)""")
    private val FAMILY_MARKERS = listOf(
        "kimi-", "deepseek", "qwen", "glm-", "claude-", "gpt-", "gemini-", "gemma",
        "doubao", "mimo", "minimax", "step-", "hy4", "hunyuan", "grok",
    )

    fun catalogCapabilities(
        sourceType: String,
        modelId: String,
    ): ModelReasoningCapabilities? {
        val model = modelId.trim().lowercase()
        return when (sourceType) {
            ProviderSourceTypes.OPENAI -> when {
                model == "gpt-6.3-astra" || model == "gpt-6-astra" -> capabilities(lowToMax, mandatory = true)
                model == "gpt-6.2-sol" || model == "gpt-6.1-sol" -> capabilities(
                    lowToMax, mandatory = true, defaultEffort = ReasoningEffort.MEDIUM,
                )
                model == "gpt-6.1-terra" || model == "gpt-6-sol" || model == "gpt-6-luna" -> capabilities(
                    lowToMax,
                    canDisable = true,
                    defaultEffort = ReasoningEffort.MEDIUM,
                )
                model == "gpt-5.6" || model in setOf(
                    "gpt-5.6-sol", "gpt-5.6-terra", "gpt-5.6-luna",
                ) -> capabilities(
                    lowToMax,
                    canDisable = true,
                    defaultEffort = ReasoningEffort.MEDIUM,
                )
                model == "gpt-5.5" ->
                    capabilities(
                        lowToXHigh,
                        canDisable = true,
                        defaultEffort = ReasoningEffort.MEDIUM,
                    )
                else -> null
            }

            ProviderSourceTypes.GEMINI -> GeminiModelCapabilities.reasoningCapabilities(model)

            ProviderSourceTypes.ANTHROPIC -> when (model) {
                "claude-fable-5", "claude-fable-5-1", "claude-fable-5-2" ->
                    capabilities(
                        lowToMax,
                        mandatory = true,
                        defaultEffort = ReasoningEffort.HIGH,
                    )
                "claude-opus-5-5", "claude-opus-5-6", "claude-sonnet-5-6" ->
                    capabilities(
                        lowToMax,
                        mandatory = true,
                        defaultEffort = ReasoningEffort.MEDIUM,
                    )
                "claude-opus-4-8", "claude-sonnet-5", "claude-haiku-5-5" ->
                    capabilities(
                        lowToMax,
                        canDisable = true,
                        defaultEffort = ReasoningEffort.HIGH,
                    )
                else -> null
            }

            ProviderSourceTypes.BAILIAN -> when {
                model.startsWith("qwen4-") -> capabilities(
                    supported = listOf(
                        ReasoningEffort.LOW,
                        ReasoningEffort.HIGH,
                        ReasoningEffort.XHIGH,
                    ),
                    canDisable = true,
                    defaultEffort = ReasoningEffort.XHIGH,
                )
                model.startsWith("qwen3.8-") -> capabilities(
                    supported = listOf(
                        ReasoningEffort.LOW,
                        ReasoningEffort.MEDIUM,
                        ReasoningEffort.XHIGH,
                    ),
                    canDisable = true,
                    defaultEffort = ReasoningEffort.XHIGH,
                )
                model.startsWith("qwen3.7-") -> capabilities(
                    supported = lowToMax,
                    canDisable = true,
                    supportsBudget = true,
                    maxBudgetTokens = 262_144,
                    defaultEffort = ReasoningEffort.MAX,
                )
                model.startsWith("deepseek-v4.1-flash") -> capabilities(
                    supported = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX),
                    canDisable = true,
                    defaultEffort = ReasoningEffort.HIGH,
                )
                model.startsWith("kimi-k3") -> capabilities(
                    supported = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX),
                    mandatory = true,
                    defaultEffort = ReasoningEffort.MAX,
                )
                model.startsWith("kimi-k2.7-code") -> mandatoryDefault()
                model.startsWith("kimi-k2.6") -> capabilities(emptyList(), canDisable = true)
                else -> null
            }

            ProviderSourceTypes.VOLCENGINE -> when {
                model.startsWith("doubao-seed-") || "deepseek" in model -> capabilities(
                    supported = listOf(
                        ReasoningEffort.MINIMAL,
                        ReasoningEffort.LOW,
                        ReasoningEffort.MEDIUM,
                        ReasoningEffort.HIGH,
                    ),
                    canDisable = true,
                    defaultEffort = ReasoningEffort.HIGH,
                )
                else -> null
            }

            ProviderSourceTypes.ZHIPU -> when {
                model == "glm-5.4" -> capabilities(
                    supported = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX),
                    mandatory = true,
                    defaultEffort = ReasoningEffort.HIGH,
                )
                model.startsWith("glm-5.2") || model.startsWith("glm-5.3") -> capabilities(
                    supported = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX),
                    canDisable = true,
                    defaultEffort = ReasoningEffort.HIGH,
                )
                model.startsWith("glm-5") ||
                    model.startsWith("glm-4.7") ||
                    model.startsWith("glm-4.6") ||
                    model.startsWith("glm-4.5") -> capabilities(emptyList(), canDisable = true)
                else -> null
            }

            ProviderSourceTypes.HUNYUAN -> when {
                model == "hy4" || model.startsWith("hy4-") || "deepseek" in model ->
                    capabilities(emptyList(), canDisable = true)
                else -> null
            }

            ProviderSourceTypes.DEEPSEEK -> when {
                model == "deepseek-flash" ->
                    capabilities(
                        listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX),
                        canDisable = true,
                        defaultEffort = ReasoningEffort.HIGH,
                    )
                model.startsWith("deepseek-v4-flash") ->
                    capabilities(
                        listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX),
                        canDisable = true,
                        defaultEffort = ReasoningEffort.HIGH,
                    )
                model.startsWith("deepseek-v4-pro") ->
                    capabilities(
                        listOf(ReasoningEffort.HIGH, ReasoningEffort.MAX),
                        canDisable = true,
                        defaultEffort = ReasoningEffort.HIGH,
                    )
                else -> null
            }

            ProviderSourceTypes.MOONSHOT -> when {
                model.startsWith("kimi-k3.2") -> capabilities(
                    supported = lowToMax,
                    mandatory = true,
                    defaultEffort = ReasoningEffort.MAX,
                )
                model.startsWith("kimi-k3") -> capabilities(
                    supported = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX),
                    mandatory = true,
                    defaultEffort = ReasoningEffort.MAX,
                )
                model.startsWith("kimi-k2.7-code") -> mandatoryDefault()
                model.startsWith("kimi-k2.6") || model.startsWith("kimi-k2.5") ->
                    capabilities(emptyList(), canDisable = true)
                else -> null
            }

            ProviderSourceTypes.MIMO -> when {
                model.startsWith("mimo-v2.5") || model.startsWith("mimo-v2.6") ->
                    capabilities(emptyList(), canDisable = true)
                else -> null
            }

            ProviderSourceTypes.MINIMAX -> when {
                model.startsWith("minimax-m4") || model.startsWith("minimax-m3.1") -> capabilities(
                    supported = lowToMax,
                    mandatory = true,
                    defaultEffort = ReasoningEffort.MAX,
                )
                "deepseek" in model -> capabilities(emptyList(), canDisable = true)
                else -> mandatoryDefault()
            }
            ProviderSourceTypes.STEPFUN -> when {
                model == "step-5-preview" || model == "step-3.7-flash" -> capabilities(
                    listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH),
                    mandatory = true,
                    defaultEffort = ReasoningEffort.MEDIUM,
                )
                model.startsWith("step-3.5-flash-2603") -> capabilities(
                    listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH),
                    mandatory = true,
                )
                else -> mandatoryDefault()
            }

            else -> null
        }
    }

    private fun familyCapabilities(
        sourceType: String,
        modelId: String,
    ): ModelReasoningCapabilities? {
        val model = modelId.trim().lowercase()
        return when (sourceType) {
            ProviderSourceTypes.BAILIAN -> when {
                model.startsWith("qwen4-") -> catalogCapabilities(sourceType, model)
                model.startsWith("qwen3.7-") -> catalogCapabilities(sourceType, model)
                model.startsWith("qwen3.8-") -> catalogCapabilities(sourceType, model)
                model.startsWith("deepseek-v4.1-flash") -> catalogCapabilities(sourceType, model)
                model == "kimi-k3" -> catalogCapabilities(sourceType, model)
                "deepseek" in model -> capabilities(
                    listOf(ReasoningEffort.HIGH, ReasoningEffort.MAX),
                    canDisable = true,
                    defaultEffort = ReasoningEffort.HIGH,
                )
                model.startsWith("kimi-k3") -> capabilities(
                    listOf(ReasoningEffort.MAX),
                    mandatory = true,
                    defaultEffort = ReasoningEffort.MAX,
                )
                model.startsWith("kimi-k2.7-code") -> mandatoryDefault()
                model.startsWith("kimi-k2.6") -> capabilities(emptyList(), canDisable = true)
                else -> null
            }

            ProviderSourceTypes.DEEPSEEK,
            ProviderSourceTypes.MOONSHOT,
            ProviderSourceTypes.MIMO,
            ProviderSourceTypes.MINIMAX,
            ProviderSourceTypes.STEPFUN -> catalogCapabilities(sourceType, model)

            else -> null
        }
    }

    private fun mandatoryDefault() = ModelReasoningCapabilities(
        defaultEnabled = true,
        mandatory = true,
    )

    private fun capabilities(
        supported: List<ReasoningEffort>,
        canDisable: Boolean = false,
        mandatory: Boolean = false,
        supportsBudget: Boolean = false,
        maxBudgetTokens: Int? = null,
        defaultEffort: ReasoningEffort? = null,
    ) = ModelReasoningCapabilities(
        supportedEfforts = supported,
        defaultEffort = defaultEffort,
        defaultEnabled = true,
        mandatory = mandatory,
        canDisable = canDisable,
        supportsBudget = supportsBudget,
        maxBudgetTokens = maxBudgetTokens,
    )
}
