package com.quizo.ai.core.network

import com.quizo.ai.core.data.ModelProviderConfig
import `fun`.kirari.llm.core.ProviderConfig

/** Owns the provider -> transport configuration projection for every network API. */
internal class ProviderConfigResolver {
    suspend fun resolve(
        provider: ModelProviderConfig
    ): ProviderConfig {
        return ProviderConfig(kind = provider.kind, baseUrl = provider.baseUrl, apiKey = provider.apiKey)
    }
}
