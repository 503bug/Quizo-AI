package `fun`.kirari.llm.core

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CrowllmPricingMergeTest {

    private fun model(
        id: String,
        promptPricePerToken: Double? = null,
        completionPricePerToken: Double? = null
    ) = RemoteModelOption(
        id = id,
        promptPricePerToken = promptPricePerToken,
        completionPricePerToken = completionPricePerToken
    )

    @Test
    fun mergeCrowllmPricing_exactMatch_fillsPricesWithHandCalcFormula() {
        // hand-calc：model_ratio 0.06、completion_ratio 3.666666666667
        // → prompt = 2 × 0.06 / 1_000_000 = 1.2E-7
        // → completion = 1.2E-7 × 3.666666666667 ≈ 4.4E-7
        val pricingJson = """
            {"data":[
                {"model_name":"glm-5.3-flash","model_ratio":0.06,"completion_ratio":3.666666666667,"quota_type":0}
            ]}
        """.trimIndent()

        val merged = mergeCrowllmPricing(listOf(model("glm-5.3-flash")), pricingJson)

        val option = merged.single()
        assertEquals("glm-5.3-flash", option.id)
        assertEquals(1.2E-7, option.promptPricePerToken!!, 1e-15)
        assertEquals(4.4E-7, option.completionPricePerToken!!, 1e-13)
    }

    @Test
    fun mergeCrowllmPricing_noExactMatch_leavesPricesNull() {
        val pricingJson = """
            {"data":[
                {"model_name":"other-model","model_ratio":0.06,"completion_ratio":2.0,"quota_type":0}
            ]}
        """.trimIndent()

        val merged = mergeCrowllmPricing(listOf(model("glm-5.3-flash")), pricingJson)

        assertNull(merged.single().promptPricePerToken)
        assertNull(merged.single().completionPricePerToken)
    }

    @Test
    fun mergeCrowllmPricing_prefixedAndPlainEntries_matchExactlyNoGuessing() {
        // /api/pricing 同时存在 glm-5.3-flash 与 z-ai/glm-5.3-flash（ratio 相差百倍），
        // 必须按 id 精确匹配，猜错会显示错误价格
        val pricingJson = """
            {"data":[
                {"model_name":"glm-5.3-flash","model_ratio":0.06,"completion_ratio":3.666666666667,"quota_type":0},
                {"model_name":"z-ai/glm-5.3-flash","model_ratio":6.0,"completion_ratio":3.666666666667,"quota_type":0}
            ]}
        """.trimIndent()

        val merged = mergeCrowllmPricing(
            listOf(model("glm-5.3-flash"), model("z-ai/glm-5.3-flash")),
            pricingJson
        )

        assertEquals(1.2E-7, merged[0].promptPricePerToken!!, 1e-15)
        assertEquals(1.2E-5, merged[1].promptPricePerToken!!, 1e-15)
    }

    @Test
    fun mergeCrowllmPricing_quotaTypeOnePerCall_notFilled() {
        val pricingJson = """
            {"data":[
                {"model_name":"per-call-model","model_ratio":0.06,"completion_ratio":2.0,"quota_type":1,"model_price":0.5}
            ]}
        """.trimIndent()

        val merged = mergeCrowllmPricing(listOf(model("per-call-model")), pricingJson)

        assertNull(merged.single().promptPricePerToken)
        assertNull(merged.single().completionPricePerToken)
    }

    @Test
    fun mergeCrowllmPricing_existingPrices_notOverwritten() {
        val pricingJson = """
            {"data":[
                {"model_name":"gpt-4o-mini","model_ratio":0.15,"completion_ratio":2.0,"quota_type":0}
            ]}
        """.trimIndent()

        // prompt 已有价、completion 为 null → 只填 null 字段，prompt 不覆盖
        // hand-calc：prompt = 2 × 0.15 / 1_000_000 = 3.0E-7，completion = 3.0E-7 × 2.0 = 6.0E-7
        val promptOnly = mergeCrowllmPricing(
            listOf(model("gpt-4o-mini", promptPricePerToken = 0.0000015)),
            pricingJson
        )
        assertEquals(0.0000015, promptOnly.single().promptPricePerToken!!, 0.0)
        assertEquals(6.0E-7, promptOnly.single().completionPricePerToken!!, 1e-15)

        // 两路都已有价 → 原样不动
        val bothSet = mergeCrowllmPricing(
            listOf(model("gpt-4o-mini", promptPricePerToken = 0.0000015, completionPricePerToken = 0.000006)),
            pricingJson
        )
        assertEquals(0.0000015, bothSet.single().promptPricePerToken!!, 0.0)
        assertEquals(0.000006, bothSet.single().completionPricePerToken!!, 0.0)
    }

    @Test
    fun mergeCrowllmPricing_zeroRatio_fillsZero() {
        val pricingJson = """
            {"data":[
                {"model_name":"free-model","model_ratio":0,"completion_ratio":0,"quota_type":0}
            ]}
        """.trimIndent()

        val merged = mergeCrowllmPricing(listOf(model("free-model")), pricingJson)

        assertEquals(0.0, merged.single().promptPricePerToken!!, 0.0)
        assertEquals(0.0, merged.single().completionPricePerToken!!, 0.0)
    }

    @Test
    fun mergeCrowllmPricing_invalidOrMissingRatioOrQuotaType_notFilled() {
        val pricingJson = """
            {"data":[
                {"model_name":"bad-ratio","model_ratio":"abc","completion_ratio":2.0,"quota_type":0},
                {"model_name":"missing-ratio","completion_ratio":2.0,"quota_type":0},
                {"model_name":"no-quota-type","model_ratio":0.06,"completion_ratio":2.0}
            ]}
        """.trimIndent()

        val merged = mergeCrowllmPricing(
            listOf(model("bad-ratio"), model("missing-ratio"), model("no-quota-type")),
            pricingJson
        )

        merged.forEach { option ->
            assertNull(option.id, option.promptPricePerToken)
            assertNull(option.id, option.completionPricePerToken)
        }
    }

    @Test
    fun mergeCrowllmPricing_malformedJson_modelsUnchanged() {
        val models = listOf(model("glm-5.3-flash"))

        val merged = mergeCrowllmPricing(models, "{not a json")

        assertEquals(models.map { it.id }, merged.map { it.id })
        assertNull(merged.single().promptPricePerToken)
        assertNull(merged.single().completionPricePerToken)
    }

    @Test
    fun mergeCrowllmPricing_bareArrayRoot_andStringRatios_supported() {
        // 根为裸数组也可解析；ratio 以字符串给出时同样按数字读
        val pricingJson = """
            [{"model_name":"glm-5.3-flash","model_ratio":"0.06","completion_ratio":"3.666666666667","quota_type":0}]
        """.trimIndent()

        val merged = mergeCrowllmPricing(listOf(model("glm-5.3-flash")), pricingJson)

        assertEquals(1.2E-7, merged.single().promptPricePerToken!!, 1e-15)
        assertEquals(4.4E-7, merged.single().completionPricePerToken!!, 1e-13)
    }

    @Test
    fun crowllmPricingUrlOrNull_derivesOriginWithApiPricing() {
        assertEquals(
            "https://crowllm.com/api/pricing",
            ProviderConfig(kind = ProviderKind.OPENAI_COMPATIBLE, baseUrl = "https://crowllm.com/v1")
                .crowllmPricingUrlOrNull()
        )
        // 尾斜杠同样只保留 origin
        assertEquals(
            "https://crowllm.com/api/pricing",
            ProviderConfig(kind = ProviderKind.OPENAI_COMPATIBLE, baseUrl = "https://crowllm.com/v1/")
                .crowllmPricingUrlOrNull()
        )
        // 非默认端口保留
        assertEquals(
            "http://crowllm.com:8080/api/pricing",
            ProviderConfig(kind = ProviderKind.OPENAI_COMPATIBLE, baseUrl = "http://crowllm.com:8080/v1")
                .crowllmPricingUrlOrNull()
        )
        // 默认端口不出现
        assertEquals(
            "http://crowllm.com/api/pricing",
            ProviderConfig(kind = ProviderKind.OPENAI_COMPATIBLE, baseUrl = "http://crowllm.com:80/v1")
                .crowllmPricingUrlOrNull()
        )
    }

    @Test
    fun crowllmPricingUrlOrNull_nonCrowllmOrInvalidUrl_returnsNull() {
        // 其它提供方
        assertNull(
            ProviderConfig(kind = ProviderKind.OPENAI_COMPATIBLE, baseUrl = "https://api.example.com/v1")
                .crowllmPricingUrlOrNull()
        )
        // 子域名不算 crowllm.com
        assertNull(
            ProviderConfig(kind = ProviderKind.OPENAI_COMPATIBLE, baseUrl = "https://api.crowllm.com/v1")
                .crowllmPricingUrlOrNull()
        )
        // 无 scheme，origin 推导失败
        assertNull(
            ProviderConfig(kind = ProviderKind.OPENAI_COMPATIBLE, baseUrl = "crowllm.com/v1")
                .crowllmPricingUrlOrNull()
        )
    }

    @Test
    fun getCatalog_nonCrowllmHost_makesOnlyModelsRequest() = runBlocking {
        // 非 crowllm 提供方：除 /models 外不多发任何请求（检测流程一个字节也不得多发）
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"data":[{"id":"gpt-4o-mini","pricing":{"prompt":"0.0000015","completion":"0.000006"}}]}"""
                )
            )

            val catalog = ProviderModelsApi().getCatalog(
                ProviderConfig(
                    kind = ProviderKind.OPENAI_COMPATIBLE,
                    baseUrl = server.url("/v1").toString()
                )
            )

            assertEquals(1, catalog.models.size)
            assertEquals(0.0000015, catalog.models.single().promptPricePerToken!!, 0.0)
            assertEquals("/v1/models", server.takeRequest().path)
            assertEquals(1, server.requestCount)
        }
    }
}
