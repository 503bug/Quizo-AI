package com.quizo.ai.core.network

import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.debug.AppDebugLogStore
import `fun`.kirari.llm.core.ChatMessage
import `fun`.kirari.llm.core.LlmClient
import `fun`.kirari.llm.core.LlmEvent
import `fun`.kirari.llm.core.StreamRequest
import `fun`.kirari.llm.core.ToolDef
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

internal class UnifiedLLMClient(
    private val clientProvider: NetworkClientProvider = NetworkClientProvider(),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val safetyIdentifier: String? = null
) {
    private val tag = "QuizoUnifiedLLM"
    private val coreClient = LlmClient(clientProvider, QuizoLlmLogger)
    private val providerResolver = ProviderConfigResolver()

    suspend fun stream(
        provider: ModelProviderConfig,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        imagesBase64: List<String> = emptyList(),
        tools: List<ToolDef>? = null,
        firstDeltaTimeoutMillis: Long,
        trustAllHttpsCertificates: Boolean = false
    ): Flow<LlmEvent> {
        AppDebugLogStore.i(tag, "stream provider=${provider.kind} model=$model imageCount=${imagesBase64.size} hasTools=${tools != null} trustAllHttps=$trustAllHttpsCertificates")
        val resolvedProvider = providerResolver.resolve(provider, trustAllHttpsCertificates)

        return coreClient.stream(
            StreamRequest(
                provider = resolvedProvider,
                model = model,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                imagesBase64 = imagesBase64,
                tools = tools,
                firstDeltaTimeoutMillis = firstDeltaTimeoutMillis,
                trustAllHttpsCertificates = trustAllHttpsCertificates,
                safetyIdentifier = safetyIdentifierFor(provider)
            )
        )
    }

    suspend fun streamMessages(
        provider: ModelProviderConfig,
        model: String,
        messages: List<ChatMessage>,
        tools: List<ToolDef>? = null,
        firstDeltaTimeoutMillis: Long,
        trustAllHttpsCertificates: Boolean = false
    ): Flow<LlmEvent> {
        AppDebugLogStore.i(tag, "streamMessages provider=${provider.kind} model=$model messageCount=${messages.size} hasTools=${tools != null} trustAllHttps=$trustAllHttpsCertificates")
        val resolvedProvider = providerResolver.resolve(provider, trustAllHttpsCertificates)
        return coreClient.stream(
            StreamRequest(
                provider = resolvedProvider,
                model = model,
                messages = messages,
                tools = tools,
                firstDeltaTimeoutMillis = firstDeltaTimeoutMillis,
                trustAllHttpsCertificates = trustAllHttpsCertificates,
                safetyIdentifier = safetyIdentifierFor(provider)
            )
        )
    }

    /**
     * kado.so 商业 Key 要求 chat/completions 请求带稳定的非个人信息 `safety_identifier`。
     * 仅当 host 精确等于 api.kado.so 时透传构造注入的稳定标识；子域名、其它域名、
     * 无 scheme/非法 URL 一律返回 null，不多发字段。
     */
    private fun safetyIdentifierFor(provider: ModelProviderConfig): String? =
        if (runCatching { java.net.URI(provider.baseUrl.trim()).host }.getOrNull() == "api.kado.so") {
            safetyIdentifier
        } else {
            null
        }

}
