package com.quizo.ai.core.data.verification

import com.quizo.ai.core.data.ModelSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VerificationTest {

    private fun closeTo(actual: Double, expected: Double) {
        assertTrue("expected $expected but was $actual", abs(actual - expected) < 1e-9)
    }

    // ---- extractOption ----

    @Test
    fun `extractOption whole text is a single option`() {
        assertEquals("A", extractOption("A"))
        assertEquals("AB", extractOption("B,A"))
        assertEquals("AB", extractOption("AB"))
        assertEquals("对", extractOption("对"))
        assertEquals("错", extractOption("错"))
        assertEquals("对", extractOption("√"))
        assertEquals("错", extractOption("×"))
    }

    @Test
    fun `extractOption answer marker forms`() {
        assertEquals("A", extractOption("答案：A"))
        assertEquals("C", extractOption("最终答案：C。"))
        assertEquals("B", extractOption("答案是 B，因为第二项正确。"))
        assertEquals("AB", extractOption("答案：A、B"))
        assertEquals("对", extractOption("答案：对"))
        assertEquals("错", extractOption("答案是错"))
    }

    @Test
    fun `extractOption parenthesised and picked forms`() {
        assertEquals("A", extractOption("(A) 是正确选项"))
        assertEquals("D", extractOption("选 D"))
    }

    @Test
    fun `extractOption returns null for open answers`() {
        assertNull(extractOption("这道题考察的是能量守恒定律。"))
        assertNull(extractOption(""))
        assertNull(extractOption(null))
        assertNull(extractOption("答案是能量守恒。"))
    }

    // ---- confidence bases ----

    @Test
    fun `bank confidence caps exact match at 0_98`() {
        closeTo(bankConfidence(1.0), 0.98)
        closeTo(bankConfidence(0.95), 0.95)
        closeTo(bankConfidence(0.72), 0.72)
    }

    @Test
    fun `document confidence factors`() {
        closeTo(documentConfidence(0.8, extractedFallback = false), 0.68)
        closeTo(documentConfidence(0.8, extractedFallback = true), 0.48)
    }

    // ---- verifyCandidates ----

    private fun bank(option: String, score: Double = 1.0) = SourceAnswer(
        source = VerificationSource.LOCAL_BANK,
        answerText = "答案：$option",
        option = option,
        confidence = bankConfidence(score)
    )

    private fun doc(option: String, score: Double = 0.8) = SourceAnswer(
        source = VerificationSource.DOCUMENT,
        answerText = "答案：$option",
        option = option,
        confidence = documentConfidence(score, extractedFallback = false)
    )

    private fun ai(option: String) = SourceAnswer(
        source = VerificationSource.AI,
        answerText = "答案：$option",
        option = option,
        confidence = AI_BASE_CONFIDENCE
    )

    @Test
    fun `three-way agreement is ALL_AGREE with bonus capped`() {
        val outcome = verifyCandidates(listOf(bank("A"), doc("A"), ai("A")))
        assertEquals(VerificationStatus.ALL_AGREE, outcome.verification.status)
        assertEquals("A", outcome.verification.consensusOption)
        assertEquals("A", outcome.verification.recommendedOption)
        // 题库 0.98 + 0.15 封顶 0.95；文档 0.68 + 0.15 = 0.83；AI 0.75 + 0.15 = 0.90。
        closeTo(outcome.answers[0].confidence, 0.95)
        closeTo(outcome.answers[1].confidence, 0.83)
        closeTo(outcome.answers[2].confidence, 0.90)
        assertEquals(VerificationSource.LOCAL_BANK, outcome.verification.recommendedSource)
    }

    @Test
    fun `partial agreement recommends consensus even when AI is wrong`() {
        val outcome = verifyCandidates(listOf(bank("A"), doc("A"), ai("B")))
        assertEquals(VerificationStatus.PARTIAL_AGREE, outcome.verification.status)
        assertEquals("A", outcome.verification.consensusOption)
        assertEquals("A", outcome.verification.recommendedOption)
        // AI 与两路都冲突 → 0.45。
        closeTo(outcome.answers[2].confidence, 0.45)
    }

    @Test
    fun `all conflict recommends highest base confidence`() {
        val outcome = verifyCandidates(listOf(bank("A", score = 0.95), doc("B"), ai("C")))
        assertEquals(VerificationStatus.ALL_CONFLICT, outcome.verification.status)
        assertNull(outcome.verification.consensusOption)
        assertEquals("A", outcome.verification.recommendedOption)
        assertEquals(VerificationSource.LOCAL_BANK, outcome.verification.recommendedSource)
        // 三路互斥：每路都与另两路冲突 → 全部降至 0.45。
        outcome.answers.forEach { closeTo(it.confidence, 0.45) }
    }

    @Test
    fun `two-way conflict keeps base confidence`() {
        val outcome = verifyCandidates(listOf(bank("A"), ai("B")))
        assertEquals(VerificationStatus.ALL_CONFLICT, outcome.verification.status)
        closeTo(outcome.answers[0].confidence, 0.98)
        closeTo(outcome.answers[1].confidence, 0.75)
        assertEquals("A", outcome.verification.recommendedOption)
    }

    @Test
    fun `non-choice answers are NO_CHOICE and keep confidence`() {
        val outcome = verifyCandidates(
            listOf(
                SourceAnswer(VerificationSource.LOCAL_BANK, answerText = "能量守恒", confidence = 0.98),
                SourceAnswer(VerificationSource.AI, answerText = "能量守恒定律", confidence = 0.75)
            )
        )
        assertEquals(VerificationStatus.NO_CHOICE, outcome.verification.status)
        assertNull(outcome.verification.recommendedOption)
        assertEquals("能量守恒", outcome.verification.recommendedAnswerText)
        closeTo(outcome.answers[0].confidence, 0.98)
    }

    @Test
    fun `empty candidates`() {
        val outcome = verifyCandidates(emptyList())
        assertEquals(VerificationStatus.NO_CHOICE, outcome.verification.status)
        assertTrue(outcome.answers.isEmpty())
    }

    // ---- AI-only mode: extra AI models ----

    private fun aiLabeled(option: String, model: String) = SourceAnswer(
        source = VerificationSource.AI,
        label = "AI · $model",
        answerText = "答案：$option",
        option = option,
        confidence = AI_BASE_CONFIDENCE
    )

    @Test
    fun `three AI candidates two agree is PARTIAL_AGREE with consensus`() {
        val outcome = verifyCandidates(
            listOf(ai("A"), aiLabeled("A", "model-b"), aiLabeled("B", "model-c"))
        )
        assertEquals(VerificationStatus.PARTIAL_AGREE, outcome.verification.status)
        assertEquals("A", outcome.verification.consensusOption)
        assertEquals("A", outcome.verification.recommendedOption)
        // 两路一致的 AI 各 +0.15 → 0.90；冲突那路降至 0.45。
        closeTo(outcome.answers[0].confidence, 0.90)
        closeTo(outcome.answers[1].confidence, 0.90)
        closeTo(outcome.answers[2].confidence, 0.45)
    }

    @Test
    fun `three AI candidates all agree is ALL_AGREE main answer first on tie`() {
        val main = SourceAnswer(
            source = VerificationSource.AI,
            answerText = "主模型答案：A",
            option = "A",
            confidence = AI_BASE_CONFIDENCE
        )
        val outcome = verifyCandidates(
            listOf(
                main,
                aiLabeled("A", "model-b").copy(answerText = "模型 b 答案：A"),
                aiLabeled("A", "model-c").copy(answerText = "模型 c 答案：A")
            )
        )
        assertEquals(VerificationStatus.ALL_AGREE, outcome.verification.status)
        assertEquals("A", outcome.verification.recommendedOption)
        // 三路同分（0.90），按候选顺序稳定取第一个，即主答案的全文。
        assertEquals("主模型答案：A", outcome.verification.recommendedAnswerText)
    }

    @Test
    fun `five AI candidates three agree is PARTIAL_AGREE with consensus`() {
        val outcome = verifyCandidates(
            listOf(
                ai("A"),
                aiLabeled("A", "model-b"),
                aiLabeled("A", "model-c"),
                aiLabeled("B", "model-d"),
                aiLabeled("B", "model-e")
            )
        )
        assertEquals(VerificationStatus.PARTIAL_AGREE, outcome.verification.status)
        assertEquals("A", outcome.verification.consensusOption)
        assertEquals("A", outcome.verification.recommendedOption)
        // 三路一致的 AI 各 +0.15 → 0.90；两路 B 互相一致也 +0.15 → 0.90。
        closeTo(outcome.answers[0].confidence, 0.90)
        closeTo(outcome.answers[3].confidence, 0.90)
    }

    @Test
    fun `selectExtraAiModels caps at four extras and skips main model`() {
        val configured = listOf(
            ModelSelection(providerId = "p1", model = "main"),
            ModelSelection(providerId = "p1", model = "main"),
            ModelSelection(providerId = "p2", model = "extra-a"),
            ModelSelection(providerId = "p2", model = ""),
            ModelSelection(providerId = "p3", model = "extra-b"),
            ModelSelection(providerId = "p4", model = "extra-c"),
            ModelSelection(providerId = "p5", model = "extra-d"),
            ModelSelection(providerId = "p6", model = "extra-e")
        )
        assertEquals(
            listOf(
                ModelSelection(providerId = "p2", model = "extra-a"),
                ModelSelection(providerId = "p3", model = "extra-b"),
                ModelSelection(providerId = "p4", model = "extra-c"),
                ModelSelection(providerId = "p5", model = "extra-d")
            ),
            selectExtraAiModels(mainProviderId = "p1", mainModel = "main", configured = configured)
        )
    }

    @Test
    fun `aiOnlyExtraSelections returns empty when bank or document has a candidate`() {
        val configured = listOf(ModelSelection(providerId = "p2", model = "extra-a"))
        assertTrue(
            aiOnlyExtraSelections(
                hasBankCandidate = true, hasDocumentCandidate = false,
                mainProviderId = "p1", mainModel = "main", configured = configured
            ).isEmpty()
        )
        assertTrue(
            aiOnlyExtraSelections(
                hasBankCandidate = false, hasDocumentCandidate = true,
                mainProviderId = "p1", mainModel = "main", configured = configured
            ).isEmpty()
        )
        assertEquals(
            configured,
            aiOnlyExtraSelections(
                hasBankCandidate = false, hasDocumentCandidate = false,
                mainProviderId = "p1", mainModel = "main", configured = configured
            )
        )
    }
}
