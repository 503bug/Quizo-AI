package com.quizo.ai.core.network

import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.llm.ConnectionTestResult
import com.quizo.ai.core.llm.ProviderCatalog
import com.quizo.ai.core.llm.RemoteModelOption

internal class ProviderModelsApi(
    private val clientProvider: NetworkClientProvider = NetworkClientProvider()
) {
    private val coreApi = com.quizo.ai.core.llm.ProviderModelsApi(clientProvider)
    private val providerResolver = ProviderConfigResolver()

    suspend fun getCatalog(
        provider: ModelProviderConfig,
        trustAllHttpsCertificates: Boolean = false
    ): ProviderCatalog = coreApi.getCatalog(
        provider = providerResolver.resolve(provider, trustAllHttpsCertificates),
        trustAllHttpsCertificates = trustAllHttpsCertificates
    )

    suspend fun listModels(
        provider: ModelProviderConfig,
        trustAllHttpsCertificates: Boolean = false
    ): List<RemoteModelOption> = coreApi.listModels(
        provider = providerResolver.resolve(provider, trustAllHttpsCertificates),
        trustAllHttpsCertificates = trustAllHttpsCertificates
    )

    suspend fun testConnection(
        provider: ModelProviderConfig,
        trustAllHttpsCertificates: Boolean = false
    ): ConnectionTestResult = coreApi.testConnection(
        provider = providerResolver.resolve(provider, trustAllHttpsCertificates),
        trustAllHttpsCertificates = trustAllHttpsCertificates
    )

}
