package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.agent.model.AgentMessage
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.AgentUltraGuidance
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.model.ProviderSourceTypes
import io.github.mangi.eta.data.model.ProviderTypes
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.provider.ProviderConnectionProfile
import java.util.concurrent.ConcurrentHashMap

/**
 * Ultra 模式下各模型实际发出的思考强度。
 *
 * - 模型能力标了原生 `ultra`（[io.github.mangi.eta.data.model.ModelReasoningCapabilities.nativeUltra]，
 *   即带多代理档的 GPT 型号），且本轮的协议方言与来源确实会把强度写成 `ultra` 时，
 *   思考强度按 OpenAI 写法写成 `ultra`，不再附加编排指引；
 * - 其他情况（没声明、方言/来源不允许写、已被记住拒收）发送自己能选的最高档，
 *   由运行时在系统上下文附上 [AgentUltraGuidance]；
 * - 服务端不接受 `ultra`（HTTP 400/422）时，同一请求改按最高档并附上编排指引重发一次。重发成功后记住
 *   这个服务商与模型，本进程内后续请求直接按最高档 + 指引发送，不再先失败一次；重发也失败说明问题不在
 *   `ultra`，不做记录，按重发的失败上报。
 */
internal object NativeUltraEffort {
    const val WIRE_VALUE = "ultra"

    private val rejectionCodes = setOf("HTTP_400", "HTTP_422")
    private val rejected: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * 允许把强度写成 `ultra` 的来源，与 Maple 的 namedEffortWire 覆盖面一致：
     * OpenAI 官方、自定义网关、OpenRouter、Mistral。其余来源（百炼、DeepSeek、Kimi 等）
     * 即使方言同为 OPENAI_EFFORT 也不写，避免把 `ultra` 发给不认识它的端点。
     */
    private val wireSourceTypes = setOf(
        ProviderSourceTypes.OPENAI,
        ProviderSourceTypes.CUSTOM,
        ProviderSourceTypes.OPENROUTER,
        ProviderSourceTypes.MISTRAL,
    )

    /** 本轮处于 Ultra 模式，且模型声明了原生 `ultra` 档（与方言是否允许写、服务端是否接受无关）。 */
    fun declared(config: AgentModelClient.ModelConfig): Boolean =
        config.ultraMode && config.reasoningCapabilities?.nativeUltra == true

    /**
     * 这次请求是否确实把思考强度写成 `ultra`：已声明、未被记住拒收，且协议方言/来源允许写。
     * 运行时据此决定要不要注入编排指引——只要这里为 false，指引照常注入，不留
     * 「声明了但没接线、指引也被吞掉」的空档。
     */
    fun active(config: AgentModelClient.ModelConfig): Boolean =
        wireEligible(config) && !isRejected(config)

    fun isRejected(config: AgentModelClient.ModelConfig): Boolean = key(config) in rejected

    fun isRejection(failure: AgentModelFailure): Boolean = failure.code in rejectionCodes

    fun markRejected(config: AgentModelClient.ModelConfig) {
        rejected += key(config)
    }

    /**
     * 声明了原生 Ultra 且方言/来源允许写的请求包一层降级重发；其余请求原样返回客户端。
     * 方言不允许写的请求从未发出 `ultra`，包了只会让无关的 400 触发一次无意义重发。
     */
    fun wrap(base: AgentProviderClient, config: AgentModelClient.ModelConfig): AgentProviderClient =
        if (wireEligible(config)) NativeUltraFallbackClient(base) else base

    /** 降级请求：思考强度回到最高档，对话轮次附上 Ultra 编排指引（已有时不重复）。 */
    fun emulated(request: ProviderRequest): ProviderRequest {
        val guided = request.purpose == ProviderRequestPurpose.CHAT && request.config.subagentTools
        return request.copy(
            config = request.config.copy(ultraMode = false),
            messages = if (guided) withGuidance(request.messages) else request.messages,
        )
    }

    /** 编排指引作为一条系统消息插在开头的系统消息之后、首条非 system 之前；已有时不重复。 */
    internal fun withGuidance(messages: List<AgentMessage>): List<AgentMessage> {
        if (messages.any { it is AgentMessage.System && AgentUltraGuidance.TEXT in it.content }) {
            return messages
        }
        val insertAt = messages.indexOfFirst { it !is AgentMessage.System }
            .takeIf { it >= 0 } ?: messages.size
        return messages.toMutableList().apply {
            add(insertAt, AgentMessage.System(AgentUltraGuidance.TEXT))
        }
    }

    internal fun resetForTest() {
        rejected.clear()
    }

    /**
     * 方言/来源门：只看现有字段——来源走 [ProtocolCompat.sourceType]（含 OAuth 连接档案改写），
     * 协议与端点模式同样按连接档案归一化，方言格式直接查 [ProtocolCompat] 的描述符，
     * 不另造厂商分支表。强度为 Off 时写的是 `none`，不算写 `ultra`。
     */
    private fun wireEligible(config: AgentModelClient.ModelConfig): Boolean {
        if (!declared(config) || config.effectiveReasoningEffort == ReasoningEffort.OFF) return false
        // authMode 不认识时连接档案解析会抛错；此时按「不会写 ultra」处理让指引照常注入，
        // 真正的配置错误仍由工厂/协议层按原路径报出。
        return runCatching {
            val profile = ProviderConnectionProfile.forAuthMode(config.authMode)
            if ((profile?.providerType ?: config.providerType) != ProviderTypes.OPENAI_COMPATIBLE) {
                return@runCatching false
            }
            if (ProtocolCompat.sourceType(config) !in wireSourceTypes) return@runCatching false
            when (profile?.endpointMode ?: config.openAiEndpointMode) {
                OpenAiEndpointMode.RESPONSES ->
                    ProtocolCompat.openAiResponses(config).thinkingFormat ==
                        OpenAiResponsesThinkingFormat.OPENAI_REASONING
                else ->
                    ProtocolCompat.openAiChat(config).thinkingFormat in setOf(
                        OpenAiChatThinkingFormat.OPENAI_EFFORT,
                        OpenAiChatThinkingFormat.OPENROUTER_OBJECT,
                    )
            }
        }.getOrDefault(false)
    }

    /**
     * 拒收记忆键。baseUrl 按连接档案归一化：入口 config 与 effectiveConfig 在 OAuth
     * （如 Codex）下 baseUrl 不同，归一化后 active 判定与降级记录用的是同一把键。
     */
    private fun key(config: AgentModelClient.ModelConfig): String {
        val baseUrl = runCatching {
            ProviderConnectionProfile.forAuthMode(config.authMode)?.baseUrl
        }.getOrNull() ?: config.baseUrl
        return listOf(
            config.providerId,
            config.authMode,
            baseUrl.trim().trimEnd('/'),
            config.model.trim().lowercase(),
        ).joinToString(separator = "\u0000")
    }
}

internal class NativeUltraFallbackClient(
    private val delegate: AgentProviderClient,
) : AgentProviderClient {
    override val id: String get() = delegate.id
    override val capabilities: ProviderCapabilities get() = delegate.capabilities

    override fun complete(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit,
    ): ProviderResponse {
        // 判定与记忆都以 effectiveConfig 为准，与 ProviderReasoning 实际写请求用的 config 一致。
        val config = request.effectiveConfig
        if (!NativeUltraEffort.declared(config)) {
            return delegate.complete(request, runController, onEvent)
        }
        if (NativeUltraEffort.isRejected(config)) {
            return delegate.complete(NativeUltraEffort.emulated(request), runController, onEvent)
        }
        // 声明了但方言/来源不允许写：这次请求没发出 ultra，指引已由运行时注入，原样发送不重发。
        if (!NativeUltraEffort.active(config)) {
            return delegate.complete(request, runController, onEvent)
        }
        var contentStarted = false
        var callbackFailed = false
        try {
            return delegate.complete(request, runController) { event ->
                if (event is ProviderEvent.BlockStart ||
                    event is ProviderEvent.BlockDelta ||
                    event is ProviderEvent.HostedToolStarted
                ) {
                    contentStarted = true
                }
                try {
                    onEvent(event)
                } catch (failure: Exception) {
                    callbackFailed = true
                    throw failure
                }
            }
        } catch (failure: Exception) {
            if (callbackFailed || contentStarted || runController.isCancelled || Thread.currentThread().isInterrupted) {
                throw failure
            }
            val classified = AgentModelFailure.transport(failure) ?: throw failure
            if (!NativeUltraEffort.isRejection(classified)) throw failure
        }
        val response = delegate.complete(NativeUltraEffort.emulated(request), runController, onEvent)
        NativeUltraEffort.markRejected(config)
        return response
    }
}
