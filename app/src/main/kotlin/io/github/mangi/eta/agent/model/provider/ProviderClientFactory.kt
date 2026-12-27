package io.github.mangi.eta.agent.model.provider

import io.github.mangi.eta.data.model.GeminiEndpointMode
import io.github.mangi.eta.data.model.ProviderTypes
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.provider.ProviderConnectionProfile
import io.github.mangi.eta.agent.model.provider.anthropic.AnthropicMessagesProvider
import io.github.mangi.eta.agent.model.provider.gemini.GeminiGenerateContentProvider
import io.github.mangi.eta.agent.model.provider.gemini.GeminiInteractionsProvider
import io.github.mangi.eta.agent.model.provider.gemini.VertexGenerateContentProvider
import io.github.mangi.eta.agent.model.provider.openai.OpenAiChatCompletionsProvider
import io.github.mangi.eta.agent.model.provider.openai.OpenAiResponsesProvider

internal object ProviderClientFactory {

    fun getClient(config: AgentModelClient.ModelConfig): AgentProviderClient {
        // Ultra 模式下带原生 `ultra` 档且方言允许写的模型包一层降级重发
        // （服务端不接受时改发最高档 + 编排指引）；其余请求原样返回。两条返回路都要包。
        ProviderConnectionProfile.forAuthMode(config.authMode)?.let { profile ->
            val connected = when (profile.endpointMode) {
                OpenAiEndpointMode.RESPONSES -> OpenAiResponsesProvider
                else -> OpenAiChatCompletionsProvider
            }
            return NativeUltraEffort.wrap(connected, config)
        }
        val base = when (config.providerType) {
            ProviderTypes.OPENAI_COMPATIBLE -> when (config.openAiEndpointMode) {
                OpenAiEndpointMode.RESPONSES -> OpenAiResponsesProvider
                else -> OpenAiChatCompletionsProvider
            }
            ProviderTypes.ANTHROPIC -> AnthropicMessagesProvider
            ProviderTypes.GEMINI -> when (GeminiEndpointMode.normalize(config.geminiEndpointMode)) {
                GeminiEndpointMode.VERTEX_AI -> VertexGenerateContentProvider
                GeminiEndpointMode.GENERATE_CONTENT -> GeminiGenerateContentProvider
                else -> GeminiInteractionsProvider
            }
            else -> error("不支持的 Provider 协议类型：${config.providerType}")
        }
        return NativeUltraEffort.wrap(base, config)
    }
}
