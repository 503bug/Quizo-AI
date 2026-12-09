package `fun`.kirari.llm.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

data class RemoteModelOption(
    val id: String,
    val displayName: String = id,
    val pricePerTokenCredits: Double? = null,
    val tag: String? = null,
    val recentTestResults: List<Boolean>? = null,
    val supportsVision: Boolean? = null,
    val unavailable: Boolean = false,
    val promptPricePerToken: Double? = null,
    val completionPricePerToken: Double? = null
)

data class ConnectionTestResult(
    val success: Boolean,
    val latencyMs: Long = 0,
    val errorMessage: String = ""
)

data class ProviderCatalog(
    val models: List<RemoteModelOption>
)

/**
 * 单条 OpenAI-like 模型 JSON → [RemoteModelOption] 的纯映射（抽出便于单测）：
 * - capabilities.vision → supportsVision（缺失/非法为 null，即未知）；
 * - lifecycle 存在且不为 "active"，或 deprecated_at 非空 → unavailable = true
 *   （字段缺失不算下架，落默认值 false，保持普通 OpenAI 兼容端点的现有展示）；
 * - pricing.prompt / pricing.completion（字符串数字）→ 两个美元/Token 价格字段
 *   （缺失/非法为 null）。
 * 注意：不写 pricePerTokenCredits——那是 Kirari 目录价，由模型选择弹窗读取。
 */
internal fun mapOpenAiLikeModel(modelObject: JsonObject): RemoteModelOption? {
    val id = modelObject["id"]?.jsonPrimitive?.contentOrNull ?: return null
    val displayName = modelObject["display_name"]?.jsonPrimitive?.contentOrNull
        ?: modelObject["name"]?.jsonPrimitive?.contentOrNull
        ?: id
    val supportsVision = modelObject["capabilities"]?.jsonObject
        ?.get("vision")?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
    val lifecycle = modelObject["lifecycle"]?.jsonPrimitive?.contentOrNull
    val deprecatedAt = modelObject["deprecated_at"]?.jsonPrimitive?.contentOrNull
    val unavailable = (lifecycle != null && lifecycle != "active") || !deprecatedAt.isNullOrBlank()
    val pricing = modelObject["pricing"]?.jsonObject
    return RemoteModelOption(
        id = id,
        displayName = displayName,
        supportsVision = supportsVision,
        unavailable = unavailable,
        promptPricePerToken = pricing?.get("prompt")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull(),
        completionPricePerToken = pricing?.get("completion")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
    )
}

private const val CROWLLM_HOST = "crowllm.com"

private val crowllmPricingJson = Json { ignoreUnknownKeys = true }

/**
 * crowllm `/api/pricing` 响应与 OpenAI-like 模型列表合并（纯函数，便于单测）：
 * - 只按 `model_name` 与模型 `id` 精确相等匹配，不做去前缀/模糊匹配；
 * - 只取 `quota_type == 0`（按 Token 计费）条目；`quota_type == 1`（按次计费，
 *   `model_price` 为单次价）不参与；
 * - 只填映射后仍为 null 的价格字段，不覆盖已有 `pricing`；
 * - `prompt = 2 × model_ratio / 1_000_000`、`completion = prompt × completion_ratio`
 *   （美元/Token）；`model_ratio`/`completion_ratio` 缺失或非法的条目整条跳过。
 * pricingJson 非法或无可用条目时原样返回。
 */
internal fun mergeCrowllmPricing(
    models: List<RemoteModelOption>,
    pricingJson: String
): List<RemoteModelOption> {
    val pricingByModel = parseCrowllmPricing(pricingJson)
    if (pricingByModel.isEmpty()) return models
    return models.map { model ->
        val pricing = pricingByModel[model.id] ?: return@map model
        model.copy(
            promptPricePerToken = model.promptPricePerToken ?: pricing.first,
            completionPricePerToken = model.completionPricePerToken ?: pricing.second
        )
    }
}

/** 解析 crowllm `/api/pricing`（根为裸数组或 `{"data":[...]}`）→ model_name → (输入价, 输出价)。 */
private fun parseCrowllmPricing(pricingJson: String): Map<String, Pair<Double, Double>> {
    val root = runCatching { crowllmPricingJson.parseToJsonElement(pricingJson) }.getOrNull() ?: return emptyMap()
    val entries = when (root) {
        is JsonArray -> root
        is JsonObject -> root["data"] as? JsonArray
        else -> null
    } ?: return emptyMap()
    val result = mutableMapOf<String, Pair<Double, Double>>()
    for (entry in entries) {
        val entryObject = entry as? JsonObject ?: continue
        if ((entryObject["quota_type"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() != 0) continue
        val modelName = (entryObject["model_name"] as? JsonPrimitive)?.contentOrNull ?: continue
        val modelRatio = (entryObject["model_ratio"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: continue
        val completionRatio =
            (entryObject["completion_ratio"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: continue
        val promptPrice = 2.0 * modelRatio / 1_000_000
        result[modelName] = promptPrice to promptPrice * completionRatio
    }
    return result
}

/**
 * crowllm 价格接口 URL：由 baseUrl 的 origin（scheme + host + 非默认端口）派生
 * `/api/pricing`。host 非 crowllm.com 或 origin 推导失败（无 scheme 等）时返回 null，
 * 调用方静默跳过价格合并。
 */
internal fun ProviderConfig.crowllmPricingUrlOrNull(): String? {
    val source = baseUrl.toHttpUrlOrNull() ?: return null
    if (source.host != CROWLLM_HOST) return null
    return HttpUrl.Builder()
        .scheme(source.scheme)
        .host(source.host)
        .port(source.port)
        .encodedPath("/api/pricing")
        .build()
        .toString()
}

class ProviderModelsApi(
    private val clientProvider: NetworkClientProvider = NetworkClientProvider(),
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private companion object {
        const val TIMEOUT_MILLIS = 60_000L
    }

    suspend fun getCatalog(
        provider: ProviderConfig,
        trustAllHttpsCertificates: Boolean = false
    ): ProviderCatalog = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(provider.modelsRequestUrl())
            .applyProviderHeaders(provider)
            .get()
            .build()

        clientProvider.clientWithTimeout(trustAllHttpsCertificates, TIMEOUT_MILLIS)
            .newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Failed to get models: ${response.code} ${response.body?.string()}")
            }

            val body = response.body?.string().orEmpty()
            return@withContext when (provider.kind) {
                ProviderKind.GOOGLE -> ProviderCatalog(models = parseGoogleModels(body))
                ProviderKind.KIRARI_NETWORK -> parseKirariCatalog(body)
                ProviderKind.OPENAI_COMPATIBLE,
                ProviderKind.OPENAI_RESPONSES,
                ProviderKind.ANTHROPIC -> ProviderCatalog(
                    models = withCrowllmPricing(provider, parseOpenAiLikeModels(body), trustAllHttpsCertificates)
                )
            }
        }
    }

    /**
     * crowllm（baseUrl host 为 crowllm.com）的 `/v1/models` 不返回价格：尽力而为地拉同源
     * `/api/pricing` 并合并。非 crowllm 提供方不会多发任何请求；价格接口请求失败、非 2xx、
     * 解析失败时静默返回原列表——价格缺失绝不拖垮模型检测。
     */
    private fun withCrowllmPricing(
        provider: ProviderConfig,
        models: List<RemoteModelOption>,
        trustAllHttpsCertificates: Boolean
    ): List<RemoteModelOption> {
        val pricingUrl = provider.crowllmPricingUrlOrNull() ?: return models
        if (models.isEmpty()) return models
        val pricingJson = try {
            val request = Request.Builder()
                .url(pricingUrl)
                .applyProviderHeaders(provider)
                .get()
                .build()
            clientProvider.clientWithTimeout(trustAllHttpsCertificates, TIMEOUT_MILLIS)
                .newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.string().orEmpty()
                }
        } catch (e: Exception) {
            null
        }
        if (pricingJson == null) return models
        return mergeCrowllmPricing(models, pricingJson)
    }

    suspend fun listModels(
        provider: ProviderConfig,
        trustAllHttpsCertificates: Boolean = false
    ): List<RemoteModelOption> = getCatalog(provider, trustAllHttpsCertificates).models

    suspend fun testConnection(
        provider: ProviderConfig,
        trustAllHttpsCertificates: Boolean = false
    ): ConnectionTestResult = withContext(Dispatchers.IO) {
        // 空 API Key 早返回，不发网络请求
        if (provider.apiKey.isBlank()) {
            return@withContext ConnectionTestResult(
                success = false,
                errorMessage = "请填写 API 密钥"
            )
        }
        val startTime = System.currentTimeMillis()
        try {
            val request = Request.Builder()
                .url(provider.connectionTestUrl())
                .applyProviderHeaders(provider)
                .get()
                .build()

            clientProvider.clientWithTimeout(trustAllHttpsCertificates, TIMEOUT_MILLIS)
                .newCall(request).execute().use { response ->
                    val latency = System.currentTimeMillis() - startTime
                    if (!response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        val message = parseErrorMessage(body) ?: "HTTP ${response.code}"
                        return@withContext ConnectionTestResult(
                            success = false,
                            latencyMs = latency,
                            errorMessage = message
                        )
                    }
                    return@withContext ConnectionTestResult(success = true, latencyMs = latency)
                }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - startTime
            val message = when {
                e is java.net.UnknownHostException -> "无法解析主机名"
                e is java.net.ConnectException -> "连接被拒绝"
                e is java.net.SocketTimeoutException -> "连接超时"
                e is javax.net.ssl.SSLException -> "SSL 证书错误"
                else -> e.message ?: "未知错误"
            }
            return@withContext ConnectionTestResult(
                success = false,
                latencyMs = latency,
                errorMessage = message
            )
        }
    }

    private fun ProviderConfig.modelsRequestUrl(): String {
        val suffix = when (kind) {
            ProviderKind.OPENAI_COMPATIBLE -> "/models"
            ProviderKind.OPENAI_RESPONSES -> "/models"
            ProviderKind.ANTHROPIC -> "/models"
            ProviderKind.GOOGLE -> "/models?pageSize=100"
            ProviderKind.KIRARI_NETWORK -> "/meta"
        }
        return "${baseUrl.trimEnd('/')}$suffix"
    }

    private fun ProviderConfig.connectionTestUrl(): String {
        val suffix = when (kind) {
            ProviderKind.GOOGLE -> "/models?pageSize=100"
            else -> "/models"
        }
        return "${baseUrl.trimEnd('/')}$suffix"
    }

    private fun parseOpenAiLikeModels(body: String): List<RemoteModelOption> {
        val root = json.parseToJsonElement(body).jsonObject
        val data = root["data"]?.jsonArray ?: return emptyList()
        return data.mapNotNull { modelJson ->
            mapOpenAiLikeModel(modelJson.jsonObject)
        }
    }

    private fun parseGoogleModels(body: String): List<RemoteModelOption> {
        val root = json.parseToJsonElement(body).jsonObject
        val data = root["models"]?.jsonArray ?: return emptyList()
        return data.mapNotNull { modelJson ->
            val modelObject = modelJson.jsonObject
            val id = modelObject["name"]?.jsonPrimitive?.contentOrNull?.substringAfterLast('/') ?: return@mapNotNull null
            val displayName = modelObject["displayName"]?.jsonPrimitive?.contentOrNull ?: id
            RemoteModelOption(id = id, displayName = displayName)
        }
    }

    private fun parseKirariCatalog(body: String): ProviderCatalog {
        val root = json.parseToJsonElement(body).jsonObject
        val models = root["models"]?.jsonArray ?: return ProviderCatalog(models = emptyList())
        return ProviderCatalog(
            models = models.mapNotNull { element ->
                val modelObject = element.jsonObject
                val id = modelObject["name"]?.jsonPrimitive?.contentOrNull
                    ?: modelObject["model_ref"]?.jsonPrimitive?.contentOrNull
                    ?: modelObject["id"]?.jsonPrimitive?.contentOrNull
                    ?: return@mapNotNull null
                val display = modelObject["display_name"]?.jsonPrimitive?.contentOrNull
                    ?: modelObject["name"]?.jsonPrimitive?.contentOrNull
                    ?: modelObject["model_name"]?.jsonPrimitive?.contentOrNull
                    ?: id
                RemoteModelOption(
                    id = id,
                    displayName = display,
                    pricePerTokenCredits = modelObject["price_per_token_credits"]?.jsonPrimitive?.doubleOrNull,
                    tag = modelObject["model_tag"]?.jsonPrimitive?.contentOrNull,
                    recentTestResults = modelObject["recent_test_results"]?.jsonArray?.mapNotNull {
                        it.jsonPrimitive.booleanOrNull
                    }
                )
            }
        )
    }

    private val kotlinx.serialization.json.JsonPrimitive.doubleOrNull: Double?
        get() = contentOrNull?.toDoubleOrNull()

    private val kotlinx.serialization.json.JsonPrimitive.booleanOrNull: Boolean?
        get() = contentOrNull?.toBooleanStrictOrNull()

    private fun parseErrorMessage(body: String): String? {
        return runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
    }
}
