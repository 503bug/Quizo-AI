package com.quizo.ai.core.network

import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.llm.ProviderConfig

/** Owns the provider -> transport configuration projection for every network API. */
internal class ProviderConfigResolver {
    suspend fun resolve(
        provider: ModelProviderConfig,
        trustAllHttpsCertificates: Boolean
    ): ProviderConfig {
        return ProviderConfig(kind = provider.kind, baseUrl = provider.baseUrl, apiKey = provider.apiKey)
    }
}
