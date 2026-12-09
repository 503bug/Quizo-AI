package com.quizo.ai.solve.workflow

import com.quizo.ai.core.data.verification.AI_BASE_CONFIDENCE
import com.quizo.ai.core.data.verification.SourceAnswer
import com.quizo.ai.core.data.verification.VerificationSource
import com.quizo.ai.core.data.verification.VerificationStatus
import com.quizo.ai.core.data.verification.bankConfidence
import com.quizo.ai.core.data.verification.documentConfidence
import com.quizo.ai.core.model.AutomationActionType
import com.quizo.ai.solve.model.AutomationResult
import com.quizo.ai.solve.model.bubbleLettersAction
import com.quizo.ai.solve.model.clipboardAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动模式交叉验证决策（[verifiedAutomationResult]，纯函数）的单测。
 *
 * 完整链路（仓库检索、文档独立答案那次模型调用、自动化模型调用）需要 Android
 * Context 与真实 LLM，项目单测没有 Robolectric/MockK，无法在 JVM 直接跑；
 * 这里覆盖决策分支，链路接线由 CI 编译 + 真机验证。
 */
class AutomationVerificationTest {

    private fun bankCandidate(option: String, score: Double = 0.95) = SourceAnswer(
        source = VerificationSource.LOCAL_BANK,
        answerText = option,
        option = option,
        confidence = bankConfidence(score)
    )

    private fun documentCandidate(option: String, retrievalScore: Double = 0.5) = SourceAnswer(
        source = VerificationSource.DOCUMENT,
        answerText = option,
        option = option,
        confidence = documentConfidence(retrievalScore, extractedFallback = false)
    )

    private fun aiCandidate(option: String, thought: String = "思考过程：答案是 $option") = SourceAnswer(
        source = VerificationSource.AI,
        answerText = thought,
        option = option,
        confidence = AI_BASE_CONFIDENCE
    )

    private fun automationAction(letters: String) = AutomationResult(
        thought = "思考过程：答案是 $letters",
        action = bubbleLettersAction(letters)
    )

    @Test
    fun `verification disabled leaves the original action untouched`() {
        val candidates = listOf(bankCandidate("A"), documentCandidate("A"), aiCandidate("B"))
        val original = automationAction("B")

        val (result, outcome) = verifiedAutomationResult(
            verificationEnabled = false,
            candidates = candidates,
            original = original
        )

        assertEquals(original, result)
        assertNull(outcome)
    }

    @Test
    fun `bank only candidate does not verify and keeps the fast return action`() {
        // 只有题库一路命中：快速返回、不调模型、不验证（与工厂的题库命中快速返回一致）。
        val candidates = listOf(bankCandidate("A"))
        val original = automationAction("A")

        val (result, outcome) = verifiedAutomationResult(
            verificationEnabled = true,
            candidates = candidates,
            original = original
        )

        assertEquals(original, result)
        assertNull(outcome)
    }

    @Test
    fun `three way consensus overrides the automation action`() {
        // AI 上球 B，题库与文档都说是 A：共识 A，自动动作改成 A。
        val candidates = listOf(bankCandidate("A"), documentCandidate("A"), aiCandidate("B"))
        val original = automationAction("B")

        val (result, outcome) = verifiedAutomationResult(
            verificationEnabled = true,
            candidates = candidates,
            original = original
        )

        assertNotNull(outcome)
        assertEquals(VerificationStatus.PARTIAL_AGREE, outcome!!.verification.status)
        assertEquals("A", outcome.verification.consensusOption)
        assertEquals("A", result.action?.text)
        assertEquals(AutomationActionType.SHOW_BUBBLE_LETTERS, result.action?.type)
    }

    @Test
    fun `three way agreement keeps the action and reports all agree`() {
        val candidates = listOf(bankCandidate("A"), documentCandidate("A"), aiCandidate("A"))
        val original = automationAction("A")

        val (result, outcome) = verifiedAutomationResult(
            verificationEnabled = true,
            candidates = candidates,
            original = original
        )

        assertNotNull(outcome)
        assertEquals(VerificationStatus.ALL_AGREE, outcome!!.verification.status)
        assertEquals("A", result.action?.text)
    }

    @Test
    fun `no consensus recommends the highest confidence source with bank priority on ties`() {
        // 三路各不相同：全部降到 0.45 同分，按题库 > 文档 > AI 破平，推荐题库的 B。
        val candidates = listOf(bankCandidate("B"), documentCandidate("A"), aiCandidate("C"))
        val original = automationAction("C")

        val (result, outcome) = verifiedAutomationResult(
            verificationEnabled = true,
            candidates = candidates,
            original = original
        )

        assertNotNull(outcome)
        assertEquals(VerificationStatus.ALL_CONFLICT, outcome!!.verification.status)
        assertEquals("B", outcome.verification.recommendedOption)
        assertEquals("B", result.action?.text)
    }

    @Test
    fun `open answers with no options keep the action but still record verification`() {
        val candidates = listOf(
            SourceAnswer(
                source = VerificationSource.LOCAL_BANK,
                answerText = "能量守恒定律",
                option = null,
                confidence = bankConfidence(0.95)
            ),
            SourceAnswer(
                source = VerificationSource.AI,
                answerText = "这道题考察能量守恒。",
                option = null,
                confidence = AI_BASE_CONFIDENCE
            )
        )
        val original = AutomationResult(
            thought = "这道题考察能量守恒。",
            action = clipboardAction("能量守恒定律")
        )

        val (result, outcome) = verifiedAutomationResult(
            verificationEnabled = true,
            candidates = candidates,
            original = original
        )

        assertNotNull(outcome)
        assertEquals(VerificationStatus.NO_CHOICE, outcome!!.verification.status)
        assertEquals(original, result)
    }

    @Test
    fun `actionForOption maps letters to bubble action and free text to clipboard`() {
        assertEquals(AutomationActionType.SHOW_BUBBLE_LETTERS, actionForOption("AB").type)
        assertEquals("AB", actionForOption("AB").text)
        assertEquals(AutomationActionType.SHOW_BUBBLE_LETTERS, actionForOption("对").type)
        assertEquals(AutomationActionType.SET_CLIPBOARD, actionForOption("能量守恒定律").type)
        assertTrue(actionForOption("a").text == "A")
    }

    // FIX33：自动流程题库命中分流（automationBankHitRoute，纯函数）用例。
    // 只有文档库（题库未命中）不经过这道门，走现有无题库命中路径，无纯函数可测；
    // 该路径一字未改，由不改动本身保证。

    @Test
    fun `fuzzy bank hit with AI falls to main model path with or without document hits`() {
        // 只有题库（文档无命中）：FUZZY + 总开关开 + 有 AI → 主模型作答路径，
        // 核验后投票把题库答案作独立候选计入。
        assertEquals(
            AutomationBankHitRoute.MAIN_MODEL_THEN_VERIFY,
            automationBankHitRoute(
                verificationEnabled = true,
                fuzzyMatch = true,
                documentHitsNonEmpty = false,
                aiAvailable = true
            )
        )
        // 题库文档库都存在：同样落到主模型作答路径（有意行为变化，对齐手动流程）。
        assertEquals(
            AutomationBankHitRoute.MAIN_MODEL_THEN_VERIFY,
            automationBankHitRoute(
                verificationEnabled = true,
                fuzzyMatch = true,
                documentHitsNonEmpty = true,
                aiAvailable = true
            )
        )
    }

    @Test
    fun `fuzzy bank hit without AI keeps local document verification only when documents hit`() {
        // 无 AI、文档有命中：本地题库 + 文档核验（不调模型），行为不变。
        assertEquals(
            AutomationBankHitRoute.LOCAL_BANK_DOCUMENT_VERIFY,
            automationBankHitRoute(
                verificationEnabled = true,
                fuzzyMatch = true,
                documentHitsNonEmpty = true,
                aiAvailable = false
            )
        )
        // 无 AI、文档无命中（只有题库）：与手动流程一致，直接返回题库答案。
        assertEquals(
            AutomationBankHitRoute.DIRECT_BANK_RETURN,
            automationBankHitRoute(
                verificationEnabled = true,
                fuzzyMatch = true,
                documentHitsNonEmpty = false,
                aiAvailable = false
            )
        )
    }

    @Test
    fun `bank hit returns directly when switch off or match kind is not fuzzy`() {
        // 总开关关闭：三种配置（有无文档、有无 AI）都直接返回题库答案。
        for (documentHitsNonEmpty in listOf(false, true)) {
            for (aiAvailable in listOf(false, true)) {
                assertEquals(
                    AutomationBankHitRoute.DIRECT_BANK_RETURN,
                    automationBankHitRoute(
                        verificationEnabled = false,
                        fuzzyMatch = true,
                        documentHitsNonEmpty = documentHitsNonEmpty,
                        aiAvailable = aiAvailable
                    )
                )
            }
        }
        // EXACT / CONTAINS 命中：直接返回题库答案（不要求文档命中）。
        assertEquals(
            AutomationBankHitRoute.DIRECT_BANK_RETURN,
            automationBankHitRoute(
                verificationEnabled = true,
                fuzzyMatch = false,
                documentHitsNonEmpty = true,
                aiAvailable = true
            )
        )
    }
}
