package com.quizo.ai.solve.workflow

import com.quizo.ai.core.model.ProcessingRoute
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 多模态直出先查本地的门（[shouldRunMultimodalLookupOcr]，纯函数）的单测。
 *
 * 完整链路（本地 OCR、仓库检索、命中直接返回）需要 Android Context 与 ML Kit，
 * 项目单测没有 Robolectric/MockK，无法在 JVM 直接跑；这里覆盖门决策，
 * 链路接线由 CI 编译 + 真机验证。
 */
class MultimodalLookupOcrTest {

    @Test
    fun `multimodal with mlkit and local data runs lookup ocr`() {
        assertTrue(
            shouldRunMultimodalLookupOcr(
                route = ProcessingRoute.MULTIMODAL_DIRECT,
                aiAvailable = true,
                hasMlkit = true,
                hasLocalLookupData = true
            )
        )
    }

    @Test
    fun `ocr route never runs lookup ocr`() {
        assertFalse(
            shouldRunMultimodalLookupOcr(
                route = ProcessingRoute.OCR_THEN_LLM,
                aiAvailable = true,
                hasMlkit = true,
                hasLocalLookupData = true
            )
        )
    }

    @Test
    fun `lite without mlkit skips lookup ocr`() {
        assertFalse(
            shouldRunMultimodalLookupOcr(
                route = ProcessingRoute.MULTIMODAL_DIRECT,
                aiAvailable = true,
                hasMlkit = false,
                hasLocalLookupData = true
            )
        )
    }

    @Test
    fun `no local data skips lookup ocr`() {
        assertFalse(
            shouldRunMultimodalLookupOcr(
                route = ProcessingRoute.MULTIMODAL_DIRECT,
                aiAvailable = true,
                hasMlkit = true,
                hasLocalLookupData = false
            )
        )
    }

    @Test
    fun `ai unavailable uses existing local ocr fallback not lookup ocr`() {
        assertFalse(
            shouldRunMultimodalLookupOcr(
                route = ProcessingRoute.MULTIMODAL_DIRECT,
                aiAvailable = false,
                hasMlkit = true,
                hasLocalLookupData = true
            )
        )
    }
}
