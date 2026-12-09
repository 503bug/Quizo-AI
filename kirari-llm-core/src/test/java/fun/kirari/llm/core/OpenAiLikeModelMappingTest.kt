package `fun`.kirari.llm.core

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenAiLikeModelMappingTest {

    @Test
    fun mapOpenAiLikeModel_fullPayload_mapsVisionLifecycleAndPrices() {
        val option = mapOpenAiLikeModel(
            buildJsonObject {
                put("id", "gpt-4o-mini")
                put("display_name", "GPT-4o mini")
                put("capabilities", buildJsonObject { put("vision", true) })
                put("lifecycle", "active")
                put("pricing", buildJsonObject {
                    put("prompt", "0.0000015")
                    put("completion", "0.000006")
                })
            }
        )!!

        assertEquals("gpt-4o-mini", option.id)
        assertEquals("GPT-4o mini", option.displayName)
        assertEquals(true, option.supportsVision)
        assertEquals(false, option.unavailable)
        assertEquals(0.0000015, option.promptPricePerToken)
        assertEquals(0.000006, option.completionPricePerToken)
    }

    @Test
    fun mapOpenAiLikeModel_visionFalse_mapsTextOnly() {
        val option = mapOpenAiLikeModel(
            buildJsonObject {
                put("id", "gpt-3.5-turbo")
                put("capabilities", buildJsonObject { put("vision", false) })
            }
        )!!

        assertEquals(false, option.supportsVision)
        assertEquals(false, option.unavailable)
    }

    @Test
    fun mapOpenAiLikeModel_optionalFieldsMissing_fallsBackToDefaults() {
        val option = mapOpenAiLikeModel(
            buildJsonObject { put("id", "llama-3") }
        )!!

        // vision/价格缺失 → null（未知）；lifecycle/deprecated_at 缺失 → 不算下架
        assertNull(option.supportsVision)
        assertEquals(false, option.unavailable)
        assertNull(option.promptPricePerToken)
        assertNull(option.completionPricePerToken)
    }

    @Test
    fun mapOpenAiLikeModel_nonActiveLifecycle_marksUnavailable() {
        val option = mapOpenAiLikeModel(
            buildJsonObject {
                put("id", "gpt-3.5-turbo-0125")
                put("lifecycle", "deprecated")
            }
        )!!

        assertEquals(true, option.unavailable)
    }

    @Test
    fun mapOpenAiLikeModel_deprecatedAt_marksUnavailable() {
        val option = mapOpenAiLikeModel(
            buildJsonObject {
                put("id", "claude-2")
                put("lifecycle", "active")
                put("deprecated_at", "2026-06-30")
            }
        )!!

        assertEquals(true, option.unavailable)
    }

    @Test
    fun mapOpenAiLikeModel_illegalVisionAndPrice_fallBackToDefaults() {
        val option = mapOpenAiLikeModel(
            buildJsonObject {
                put("id", "mixed-model")
                put("capabilities", buildJsonObject { put("vision", "yes") })
                put("pricing", buildJsonObject {
                    put("prompt", "免费")
                    put("completion", "0.002")
                })
            }
        )!!

        assertNull(option.supportsVision)
        assertNull(option.promptPricePerToken)
        assertEquals(0.002, option.completionPricePerToken)
    }

    @Test
    fun mapOpenAiLikeModel_missingId_returnsNull() {
        assertNull(
            mapOpenAiLikeModel(
                buildJsonObject { put("display_name", "no id") }
            )
        )
    }
}
