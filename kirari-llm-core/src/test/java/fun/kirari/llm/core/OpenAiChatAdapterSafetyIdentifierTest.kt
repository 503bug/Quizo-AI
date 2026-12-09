package `fun`.kirari.llm.core

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * FIX43：kado.so 商业 Key 要求 chat/completions 请求带稳定非个人信息 `safety_identifier`。
 * 验证 OpenAiChatAdapter 仅在 [StreamRequest.safetyIdentifier] 非空时写入该字段。
 */
class OpenAiChatAdapterSafetyIdentifierTest {
    @Test
    fun stream_sendsSafetyIdentifier_whenPresent() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    """
                    data: {"choices":[{"delta":{"content":"答"},"index":0}]}

                    data: [DONE]

                    """.trimIndent()
                )
        )
        server.start()
        try {
            val client = LlmClient()
            client.stream(
                StreamRequest(
                    provider = ProviderConfig(
                        kind = ProviderKind.OPENAI_COMPATIBLE,
                        baseUrl = server.url("/v1").toString(),
                        apiKey = "test-key"
                    ),
                    model = "test-model",
                    systemPrompt = "system",
                    userPrompt = "user",
                    firstDeltaTimeoutMillis = 1_000L,
                    trustAllHttpsCertificates = false,
                    safetyIdentifier = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
                )
            ).toList()

            val requestBody = server.takeRequest().body.readUtf8()
            val payload = Json.Default.parseToJsonElement(requestBody).jsonObject
            assertEquals(
                "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
                payload["safety_identifier"]?.jsonPrimitive?.content
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun stream_omitsSafetyIdentifier_whenAbsent() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    """
                    data: {"choices":[{"delta":{"content":"答"},"index":0}]}

                    data: [DONE]

                    """.trimIndent()
                )
        )
        server.start()
        try {
            val client = LlmClient()
            client.stream(
                StreamRequest(
                    provider = ProviderConfig(
                        kind = ProviderKind.OPENAI_COMPATIBLE,
                        baseUrl = server.url("/v1").toString(),
                        apiKey = "test-key"
                    ),
                    model = "test-model",
                    systemPrompt = "system",
                    userPrompt = "user",
                    firstDeltaTimeoutMillis = 1_000L,
                    trustAllHttpsCertificates = false
                )
            ).toList()

            val requestBody = server.takeRequest().body.readUtf8()
            val payload = Json.Default.parseToJsonElement(requestBody).jsonObject
            assertNull(payload["safety_identifier"])
        } finally {
            server.shutdown()
        }
    }
}
