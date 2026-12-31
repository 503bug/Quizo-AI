package com.quizo.ai.core.network

import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.debug.AppDebugLogStore
import com.quizo.ai.core.llm.ChatMessage
import com.quizo.ai.core.llm.LlmClient
import com.quizo.ai.core.llm.LlmEvent
import com.quizo.ai.core.llm.StreamRequest
import com.quizo.ai.core.llm.NetworkClientProvider
import com.quizo.ai.core.llm.ProviderConfig
import com.quizo.ai.core.llm.ToolDef
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

internal class UnifiedLLMClient(
    private val clientProvider: NetworkClientProvider = NetworkClientProvider(QuizoLlmLogger),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val safetyIdentifier: String? = null
) {
    private val tag = "QuizoUnifiedLLM"
    private val coreClient = LlmClient(clientProvider, QuizoLlmLogger)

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

        return coreClient.stream(
            StreamRequest(
                provider = provider.toProviderConfig(),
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
        return coreClient.stream(
            StreamRequest(
                provider = provider.toProviderConfig(),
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

/** 提供方配置 → 传输层配置的投影。 */
internal fun ModelProviderConfig.toProviderConfig(): ProviderConfig =
    ProviderConfig(kind = kind, baseUrl = baseUrl, apiKey = apiKey)
