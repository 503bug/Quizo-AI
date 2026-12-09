package com.quizo.ai.core.data

import `fun`.kirari.llm.core.ProviderKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64

data class ImportedProviderConfig(
    val kind: ProviderKind,
    val name: String?,
    val baseUrl: String,
    val apiKey: String
)

private val providerImportJson = Json { ignoreUnknownKeys = true }

fun parseImportedProviderConfig(raw: String): ImportedProviderConfig? {
    val text = raw.trim()
    if (text.isBlank()) return null

    parseNewApiChannelConn(text)?.let { return it }
    parseAiProvider(text)?.let { return it }
    parseFreeTextProvider(text)?.let { return it }
    return null
}

fun normalizeProviderBaseUrl(raw: String): String {
    val suffixes = listOf(
        "/v1/chat/completions",
        "/v1/completions",
        "/v1/models",
        "/v1/messages",
        "/chat/completions",
        "/completions",
        "/models",
        "/messages"
    )

    var result = raw.trim().trimEnd('/')
    var stripped: Boolean

    do {
        stripped = false
        result = result.trimEnd('/')
        val lower = result.lowercase()

        for (suffix in suffixes) {
            if (lower.endsWith(suffix)) {
                val actualSuffix = result.substring(result.length - suffix.length)
                result = result.removeSuffix(actualSuffix).trimEnd('/')
                stripped = true
                break
            }
        }
    } while (stripped)

    val schemeHostOnly = Regex("^[A-Za-z][A-Za-z0-9+.-]*://[^/?#]+$")
    return if (schemeHostOnly.matches(result)) "$result/v1" else result
}

private fun parseFreeTextProvider(text: String): ImportedProviderConfig? {
    val url = extractProviderUrl(text) ?: return null
    val apiKey = extractApiKey(text, url) ?: return null
    val host = extractProviderHost(url)
    return ImportedProviderConfig(
        kind = ProviderKind.OPENAI_COMPATIBLE,
        name = extractProviderName(text, host),
        baseUrl = normalizeProviderBaseUrl(url),
        apiKey = apiKey
    )
}

private fun extractProviderUrl(text: String): String? {
    val candidates = Regex("""https?://[^\s"'<>\]]+""").findAll(text)
        .map { it.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}') }
        .filter { it.isNotBlank() }
        .toList()
    if (candidates.isEmpty()) return null
    return candidates.firstOrNull { url ->
        url.contains("/v1") || extractProviderHost(url).contains("api")
    } ?: candidates.first()
}

private fun extractProviderHost(url: String): String {
    val host = runCatching { java.net.URI(url).host }.getOrNull()
        ?: url.substringAfter("://", "").substringBefore("/").substringBefore(":")
            .substringBefore("?").substringBefore("#")
    return (host ?: "").lowercase().removePrefix("www.")
}

private fun extractProviderName(text: String, fallback: String): String {
    val labeled = Regex("""(?i)(?:^|(?<=[\s"'{,\n]))(?:name|名称)\s*[:=：]\s*["']?([^\r\n"']{1,40})""")
        .find(text)?.groupValues?.getOrNull(1)
        ?.trim()?.trimEnd('"', '\'', ',', ';')?.takeIf { it.isNotBlank() }
    return labeled ?: fallback
}

private fun extractApiKey(text: String, urlInText: String): String? {
    val labeled = Regex("""(?i)(?:api[ _-]?key|密钥|(?:^|(?<=[\s"'{,]))key)\s*[:=：]\s*(?:bearer\s+)?["']?([A-Za-z0-9_\-./+]{16,})""")
    labeled.findAll(text)
        .mapNotNull { it.groupValues.getOrNull(1)?.trimEnd('"', '\'', '.', ',', ';', ':', '!', '?', ')', ']', '}') }
        .firstOrNull { it.isNotBlank() && !it.contains('/') }
        ?.let { return it }

    val token = Regex("""[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}|[A-Za-z0-9_\-]{24,}""")
    val candidates = token.findAll(text).map { it.value }
        .filter { !urlInText.contains(it) && !it.all(Char::isDigit) && !it.all(Char::isLetter) }
        .toList()
    return candidates.firstOrNull { t -> listOf("sk-", "gnk-", "fm_", "app-", "key-").any(t::startsWith) }
        ?: candidates.maxByOrNull { it.length }
}

private fun parseNewApiChannelConn(raw: String): ImportedProviderConfig? {
    if (!raw.contains("newapi_channel_conn")) return null
    val root = runCatching { providerImportJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
    val apiKey = root["key"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    val baseUrl = root["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    if (apiKey.isBlank() || baseUrl.isBlank()) return null
    return ImportedProviderConfig(
        kind = ProviderKind.OPENAI_COMPATIBLE,
        name = root["name"]?.jsonPrimitive?.contentOrNull?.trim().takeUnless { it.isNullOrBlank() } ?: "NewAPI",
        baseUrl = normalizeProviderBaseUrl(baseUrl),
        apiKey = apiKey
    )
}

private fun parseAiProvider(raw: String): ImportedProviderConfig? {
    val prefix = "ai-provider:v1:"
    if (!raw.startsWith(prefix)) return null
    val encoded = raw.removePrefix(prefix).trim()
    val decoded = runCatching {
        String(Base64.getDecoder().decode(encoded), Charsets.UTF_8)
    }.getOrNull() ?: return null
    val root = runCatching { providerImportJson.parseToJsonElement(decoded).jsonObject }.getOrNull() ?: return null
    val apiKey = root["apiKey"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    val baseUrl = root["baseUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    if (apiKey.isBlank() || baseUrl.isBlank()) return null

    val providerType = root["type"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    val useResponseApi = root["useResponseApi"]?.jsonPrimitive?.contentOrNull == "true"
    return ImportedProviderConfig(
        kind = providerKindFromImportedType(providerType, useResponseApi),
        name = root["name"]?.jsonPrimitive?.contentOrNull?.trim(),
        baseUrl = normalizeProviderBaseUrl(baseUrl),
        apiKey = apiKey
    )
}

private fun providerKindFromImportedType(type: String, useResponseApi: Boolean): ProviderKind {
    return when (type.lowercase()) {
        "anthropic" -> ProviderKind.ANTHROPIC
        "google", "gemini" -> ProviderKind.GOOGLE
        "openai" -> if (useResponseApi) ProviderKind.OPENAI_RESPONSES else ProviderKind.OPENAI_COMPATIBLE
        else -> if (useResponseApi) ProviderKind.OPENAI_RESPONSES else ProviderKind.OPENAI_COMPATIBLE
    }
}
