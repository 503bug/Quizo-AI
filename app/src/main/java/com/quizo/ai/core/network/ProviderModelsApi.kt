package com.quizo.ai.core.network

import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.llm.ConnectionTestResult
import com.quizo.ai.core.llm.NetworkClientProvider
import com.quizo.ai.core.llm.ProviderCatalog
import com.quizo.ai.core.llm.RemoteModelOption

/** 以 [ModelProviderConfig] 为入参的模型目录 / 连通性 API，内部转传输层配置。 */
internal class ProviderModelsApi(
    clientProvider: NetworkClientProvider = NetworkClientProvider(QuizoLlmLogger)
) {
    private val coreApi = com.quizo.ai.core.llm.ProviderModelsApi(clientProvider)

    suspend fun getCatalog(
        provider: ModelProviderConfig,
        trustAllHttpsCertificates: Boolean = false
    ): ProviderCatalog = coreApi.getCatalog(
        provider = provider.toProviderConfig(),
        trustAllHttpsCertificates = trustAllHttpsCertificates
    )

    suspend fun listModels(
        provider: ModelProviderConfig,
        trustAllHttpsCertificates: Boolean = false
    ): List<RemoteModelOption> = coreApi.listModels(
        provider = provider.toProviderConfig(),
        trustAllHttpsCertificates = trustAllHttpsCertificates
    )

    suspend fun testConnection(
        provider: ModelProviderConfig,
        trustAllHttpsCertificates: Boolean = false
    ): ConnectionTestResult = coreApi.testConnection(
        provider = provider.toProviderConfig(),
        trustAllHttpsCertificates = trustAllHttpsCertificates
    )
}
