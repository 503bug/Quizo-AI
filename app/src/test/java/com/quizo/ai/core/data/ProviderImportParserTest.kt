package com.quizo.ai.core.data

import `fun`.kirari.llm.core.ProviderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class ProviderImportParserTest {

    @Test
    fun parseImportedProviderConfig_parsesNewApiChannelConn() {
        val raw = """
            {
              "newapi_channel_conn": true,
              "name": "NewAPI Channel",
              "url": "https://example.com/v1",
              "key": "secret"
            }
        """.trimIndent()

        val config = parseImportedProviderConfig(raw)

        requireNotNull(config)
        assertEquals(ProviderKind.OPENAI_COMPATIBLE, config.kind)
        assertEquals("NewAPI Channel", config.name)
        assertEquals("https://example.com/v1", config.baseUrl)
        assertEquals("secret", config.apiKey)
    }

    @Test
    fun parseImportedProviderConfig_parsesAiProviderPayload() {
        val payload = """
            {
              "type": "openai",
              "useResponseApi": "true",
              "name": "Imported",
              "baseUrl": "https://api.openai.com/v1",
              "apiKey": "k"
            }
        """.trimIndent()
        val raw = "ai-provider:v1:${Base64.getEncoder().encodeToString(payload.toByteArray())}"

        val config = parseImportedProviderConfig(raw)

        requireNotNull(config)
        assertEquals(ProviderKind.OPENAI_RESPONSES, config.kind)
        assertEquals("Imported", config.name)
        assertEquals("https://api.openai.com/v1", config.baseUrl)
        assertEquals("k", config.apiKey)
    }

    @Test
    fun parseImportedProviderConfig_mapsAnthropicAndGoogleTypes() {
        val anthropic = encodedProvider(type = "anthropic")
        val google = encodedProvider(type = "gemini")

        assertEquals(ProviderKind.ANTHROPIC, parseImportedProviderConfig(anthropic)?.kind)
        assertEquals(ProviderKind.GOOGLE, parseImportedProviderConfig(google)?.kind)
    }

    @Test
    fun parseImportedProviderConfig_unknownTypeFallsBackToOpenAiCompatibleOrResponses() {
        val plainUnknown = encodedProvider(type = "unknown")
        val responsesUnknown = encodedProvider(type = "unknown", useResponseApi = true)

        assertEquals(ProviderKind.OPENAI_COMPATIBLE, parseImportedProviderConfig(plainUnknown)?.kind)
        assertEquals(ProviderKind.OPENAI_RESPONSES, parseImportedProviderConfig(responsesUnknown)?.kind)
    }

    @Test
    fun parseImportedProviderConfig_returnsNullForInvalidPayloads() {
        assertNull(parseImportedProviderConfig(""))
        assertNull(parseImportedProviderConfig("ai-provider:v1:not-base64"))
        assertNull(parseImportedProviderConfig("""{"newapi_channel_conn":true,"url":"","key":"x"}"""))
    }

@Test
fun normalizeProviderBaseUrl_stripsEndpointSuffixes() {
    assertEquals(
        "https://api.example.com/v1",
        normalizeProviderBaseUrl("https://api.example.com/v1/chat/completions")
    )
    assertEquals(
        "https://api.example.com/v1",
        normalizeProviderBaseUrl("https://api.example.com/v1/models/")
    )
    assertEquals(
        "https://api.example.com/v1",
        normalizeProviderBaseUrl("https://api.example.com/chat/completions")
    )
    assertEquals(
        "https://api.example.com/v1",
        normalizeProviderBaseUrl("https://api.example.com/v1/")
    )
}

@Test
fun normalizeProviderBaseUrl_appendsV1WhenNoPath() {
    assertEquals(
        "https://api.example.com/v1",
        normalizeProviderBaseUrl("https://api.example.com")
    )
    assertEquals(
        "https://api.example.com/v1",
        normalizeProviderBaseUrl("https://api.example.com/")
    )
}

@Test
fun normalizeProviderBaseUrl_keepsOtherPaths() {
    assertEquals(
        "https://api.example.com/api/v2",
        normalizeProviderBaseUrl("https://api.example.com/api/v2")
    )
    assertEquals(
        "https://api.example.com/v1beta",
        normalizeProviderBaseUrl("https://api.example.com/v1beta")
    )
}

@Test
fun parseImportedProviderConfig_parsesFreeTextWithLabeledKey() {
    val parsed = requireNotNull(
        parseImportedProviderConfig(
            "接口地址：https://api.example.com/v1\nAPI Key: sk-test1234567890abcdef"
        )
    )
    assertEquals(ProviderKind.OPENAI_COMPATIBLE, parsed.kind)
    assertEquals("https://api.example.com/v1", parsed.baseUrl)
    assertEquals("sk-test1234567890abcdef", parsed.apiKey)
    assertEquals("api.example.com", parsed.name)
}

@Test
fun parseImportedProviderConfig_parsesFreeTextWithUnlabeledKey() {
    val token = "gnk-abcdef1234567890abcdef12345678"
    val parsed = requireNotNull(
        parseImportedProviderConfig(
            "https://api.example.com/v1\n$token"
        )
    )
    assertEquals(ProviderKind.OPENAI_COMPATIBLE, parsed.kind)
    assertEquals("https://api.example.com/v1", parsed.baseUrl)
    assertEquals(token, parsed.apiKey)
    assertEquals("api.example.com", parsed.name)
}

@Test
fun parseImportedProviderConfig_parsesFreeTextWithNonSkPrefix() {
    val gnkParsed = requireNotNull(
        parseImportedProviderConfig(
            "接口地址：https://api.example.com/v1\nAPI Key: gnk-abcdef1234567890abcdef"
        )
    )
    assertEquals("https://api.example.com/v1", gnkParsed.baseUrl)
    assertEquals("gnk-abcdef1234567890abcdef", gnkParsed.apiKey)

    val fmParsed = requireNotNull(
        parseImportedProviderConfig(
            "Base URL: https://api.example.com/v1\nAPI Key: fm_abcdef1234567890abcdef"
        )
    )
    assertEquals("https://api.example.com/v1", fmParsed.baseUrl)
    assertEquals("fm_abcdef1234567890abcdef", fmParsed.apiKey)
}

@Test
fun parseImportedProviderConfig_parsesFreeTextWithSuffixedUrl() {
    val parsed = requireNotNull(
        parseImportedProviderConfig(
            "接口地址：https://api.example.com/v1/chat/completions\nAPI Key: sk-suffixed1234567890abcdef"
        )
    )
    assertEquals(ProviderKind.OPENAI_COMPATIBLE, parsed.kind)
    assertEquals("https://api.example.com/v1", parsed.baseUrl)
    assertEquals("sk-suffixed1234567890abcdef", parsed.apiKey)
    assertEquals("api.example.com", parsed.name)
}

@Test
fun parseImportedProviderConfig_parsesFreeTextWithBareHostUrl() {
    val parsed = requireNotNull(
        parseImportedProviderConfig(
            "接口地址：https://api.example.com\nAPI Key: sk-barehost1234567890abcdef"
        )
    )
    assertEquals(ProviderKind.OPENAI_COMPATIBLE, parsed.kind)
    assertEquals("https://api.example.com/v1", parsed.baseUrl)
    assertEquals("sk-barehost1234567890abcdef", parsed.apiKey)
    assertEquals("api.example.com", parsed.name)
}

@Test
fun parseImportedProviderConfig_returnsNullWhenFreeTextMissesUrlOrKey() {
    assertNull(
        parseImportedProviderConfig("https://api.example.com/v1")
    )
    assertNull(
        parseImportedProviderConfig("API Key: sk-nourl1234567890abcdef")
    )
    assertNull(
        parseImportedProviderConfig("This text contains neither an endpoint nor a key.")
    )
}

@Test
fun parseImportedProviderConfig_freeTextPrefersApiUrl() {
    val parsed = requireNotNull(
        parseImportedProviderConfig(
            "文档：https://docs.example.com/guide\n接口地址：https://api.example.com/v1\nAPI Key: sk-preferapi1234567890abcdef"
        )
    )
    assertEquals(ProviderKind.OPENAI_COMPATIBLE, parsed.kind)
    assertEquals("https://api.example.com/v1", parsed.baseUrl)
    assertEquals("sk-preferapi1234567890abcdef", parsed.apiKey)
    assertEquals("api.example.com", parsed.name)
}
    private fun encodedProvider(type: String, useResponseApi: Boolean = false): String {
        val payload = """
            {
              "type": "$type",
              "useResponseApi": "${useResponseApi}",
              "baseUrl": "https://example.com",
              "apiKey": "key"
            }
        """.trimIndent()
        return "ai-provider:v1:${Base64.getEncoder().encodeToString(payload.toByteArray())}"
    }
}
