package com.quizo.ai.core.data.verification

import com.quizo.ai.core.data.ModelSelection
import kotlinx.serialization.Serializable
import kotlin.math.min

/**
 * 答案交叉验证（纯函数模块，不依赖 Android / 网络，可 JVM 单测）。
 *
 * 参与方最多三路：本地题库、文档知识库、AI 主答案。每路先独立给出答案，
 * 再按“选项”投票：多数选项即共识；无共识时推荐可信度最高的那路。
 *
 * 没有题库、文档候选时（AI-only 模式），还可以用配置的额外 AI 模型
 * （[selectExtraAiModels]）与主答案一起投票：AI 候选总数同样不超过 5 个，
 * 主答案算 1 个，额外模型按配置顺序补。
 *
 * 可信度全部是启发式估算，不是模型给出的真实概率，UI 必须标注“估算”。
 * 公式（见 [bankConfidence] / [documentConfidence] / [AI_BASE_CONFIDENCE]
 * 与 [verifyCandidates] 里的调整）：
 * - 题库：hit.score，精确匹配封顶 0.98；
 * - 文档：召回分 × 0.85，段落抽取回退 × 0.6；
 * - AI：基础 0.75；
 * - 与另一路选项一致 +0.15（封顶 0.95）；
 * - 与其余两路都冲突时降至 0.45。
 */

/** 答案来源。 */
@Serializable
enum class VerificationSource {
    LOCAL_BANK,
    DOCUMENT,
    AI
}

val VerificationSource.label: String
    get() = when (this) {
        VerificationSource.LOCAL_BANK -> "本地题库"
        VerificationSource.DOCUMENT -> "文档"
        VerificationSource.AI -> "AI"
    }

/** 同分时按来源优先级破平：题库 > 文档 > AI。 */
fun verificationSourcePriority(source: VerificationSource): Int = when (source) {
    VerificationSource.LOCAL_BANK -> 0
    VerificationSource.DOCUMENT -> 1
    VerificationSource.AI -> 2
}

/** 一路来源给出的独立答案。 */
@Serializable
data class SourceAnswer(
    val source: VerificationSource,
    val label: String = source.label,
    val answerText: String,
    /** 归一化后的选项：单选 A、多选 AB（字母排序去重）、对/错；非选择题为 null。 */
    val option: String? = null,
    /** 启发式可信度 0.0~1.0，见文件头公式；UI 展示时必须标注“估算”。 */
    val confidence: Double = 0.0,
    /** 备注，如“段落抽取”（无模型配置时从召回段落里正则抽选项的回退）。 */
    val note: String = ""
)

/** 交叉验证结论。 */
@Serializable
enum class VerificationStatus {
    /** 有 ≥2 路能抽出选项且全部相同。 */
    ALL_AGREE,
    /** 有 ≥2 路选项相同，但另有路不同。 */
    PARTIAL_AGREE,
    /** 能抽出选项的路各不相同。 */
    ALL_CONFLICT,
    /** 能抽出选项的路不足 2 路（非选择题或只有一路有选项），无法投票。 */
    NO_CHOICE
}

/** 一次交叉验证的结果（不含候选明细，明细在 ProcessingResult.verifiedAnswers 里）。 */
@Serializable
data class VerificationResult(
    val status: VerificationStatus = VerificationStatus.NO_CHOICE,
    /** 多数选项（≥2 路相同），无多数时为 null。 */
    val consensusOption: String? = null,
    /** 推荐选项：有共识即共识，否则可信度最高那路的选项；非选择题为 null。 */
    val recommendedOption: String? = null,
    val recommendedSource: VerificationSource? = null,
    /** 推荐答案全文（共识路里可信度最高那路的全文，或可信度最高那路的全文）。 */
    val recommendedAnswerText: String = ""
)

/** 验证后的候选（可信度已按一致/冲突调整）与结论。 */
data class VerifiedOutcome(
    val answers: List<SourceAnswer>,
    val verification: VerificationResult
)

/** AI 主答案的基础可信度（启发式）。 */
const val AI_BASE_CONFIDENCE = 0.75

/** AI 候选总数上限（含主答题模型）：主答案算 1 个，额外模型按配置顺序补。 */
const val MAX_AI_CANDIDATES = 5

/**
 * 从配置里挑额外核验模型（纯函数）：去空模型名、按（提供方，模型）去重、
 * 跳过与主模型相同（同 providerId+model）的配置，最多补到
 * [MAX_AI_CANDIDATES] 个 AI 候选（即最多 [MAX_AI_CANDIDATES] - 1 个额外模型）。
 */
fun selectExtraAiModels(
    mainProviderId: String?,
    mainModel: String,
    configured: List<ModelSelection>
): List<ModelSelection> =
    configured
        .filter { it.model.isNotBlank() }
        .distinctBy { it.providerId to it.model }
        .filterNot { it.providerId == mainProviderId && it.model == mainModel }
        .take((MAX_AI_CANDIDATES - 1).coerceAtLeast(0))

/**
 * AI-only 模式判定（纯函数）：只有题库与文档都无候选时才用额外 AI 模型；
 * 有任一候选时返回空列表，不多调模型（省 token）。
 */
fun aiOnlyExtraSelections(
    hasBankCandidate: Boolean,
    hasDocumentCandidate: Boolean,
    mainProviderId: String?,
    mainModel: String,
    configured: List<ModelSelection>
): List<ModelSelection> {
    if (hasBankCandidate || hasDocumentCandidate) return emptyList()
    return selectExtraAiModels(mainProviderId, mainModel, configured)
}

/** 题库可信度：hit.score（精确 1.0 / 包含 0.95 / 模糊 ≥0.72），封顶 0.98。 */
fun bankConfidence(hitScore: Double): Double = min(hitScore.coerceIn(0.0, 1.0), 0.98)

/**
 * 文档可信度：召回分（命中段落的 bigram 覆盖率，0.12~1.0）× 0.85；
 * 无模型配置、从召回段落里正则抽选项的回退 × 0.6。
 */
fun documentConfidence(retrievalScore: Double, extractedFallback: Boolean): Double {
    val factor = if (extractedFallback) 0.6 else 0.85
    return (retrievalScore.coerceIn(0.0, 1.0) * factor).coerceIn(0.0, 1.0)
}

/**
 * 从一段答案文本里抽选项（归一化）。
 *
 * 顺序：整段就是选项（题库答案 "A" / "AB" / "对"）→ “答案：A / 答案是 B” →
 * 段首 “(A)” → “选 A”。多选字母排序去重（"B,A" → "AB"），
 * 对/错兼容 正确/错误/√/×/True/False。抽不到返回 null。
 */
fun extractOption(raw: String?): String? {
    val text = raw?.trim().orEmpty()
    if (text.isBlank()) return null
    // 整段就是选项：A / AB / A,B / 对 / 错。
    normalizeOptionLetters(text)?.let { return it }
    if (text == "对" || text == "正确" || text == "√" || text.equals("True", ignoreCase = true)) return "对"
    if (text == "错" || text == "错误" || text == "×" || text.equals("False", ignoreCase = true)) return "错"
    // “答案：A”“答案是 B”“最终答案：AB”。
    val answerMatch = Regex("答案\\s*[：:]\\s*([A-Fa-f](?:[，,、\\s]+[A-Fa-f]){0,5})")
        .find(text)
        ?: Regex("答案\\s*(?:是|为|选)\\s*([A-Fa-f](?:[，,、\\s]+[A-Fa-f]){0,5})").find(text)
    answerMatch?.groupValues?.getOrNull(1)?.let { normalizeOptionLetters(it) }?.let { return it }
    val answerTf = Regex("答案\\s*[：:]\\s*(对|错|正确|错误|√|×)").find(text)
        ?.groupValues?.getOrNull(1)
        ?: Regex("答案\\s*(?:是|为)\\s*(对|错|正确|错误)").find(text)?.groupValues?.getOrNull(1)
    if (answerTf != null) return if (answerTf == "错" || answerTf == "错误" || answerTf == "×") "错" else "对"
    // 段首 “(A) …” / “A. …”。
    Regex("^[（(]([A-Fa-f])[)）]").find(text)?.groupValues?.getOrNull(1)
        ?.let { normalizeOptionLetters(it) }?.let { return it }
    // “选 A”。
    Regex("选\\s*([A-Fa-f])\\b").find(text)?.groupValues?.getOrNull(1)
        ?.let { normalizeOptionLetters(it) }?.let { return it }
    return null
}

/** 字母归一化：只留 A-F，大写、去重、排序；不是纯选项文本返回 null。 */
private fun normalizeOptionLetters(raw: String): String? {
    val letters = raw.uppercase()
        .filter { it in 'A'..'F' }
    if (letters.isEmpty()) return null
    // 整段除字母、分隔符（，、空格）外不能有其他字符，否则不是“整段就是选项”。
    val rest = raw.replace(Regex("[A-Fa-f，,、\\s]"), "")
    if (rest.isNotEmpty()) return null
    return letters.toSet().sorted().joinToString("")
}

/**
 * 对候选做投票与可信度调整（纯函数）。
 *
 * - 共识：出现 ≥2 次的选项；全部带选项的路都相同 → [VerificationStatus.ALL_AGREE]，
 *   有共识但另有路不同 → PARTIAL_AGREE，无共识且 ≥2 路带选项 → ALL_CONFLICT，
 *   带选项的路不足 2 路 → NO_CHOICE。
 * - 可信度调整：与另一路选项一致 +0.15（封顶 0.95）；与其余两路都冲突时降至 0.45
 *   （只有两路且冲突时不降，只是不加分）。
 * - 推荐答案：有共识取共识路里可信度最高那路的全文，否则取可信度最高那路的全文；
 *   同分按题库 > 文档 > AI 破平。
 */
fun verifyCandidates(candidates: List<SourceAnswer>): VerifiedOutcome {
    if (candidates.isEmpty()) {
        return VerifiedOutcome(emptyList(), VerificationResult())
    }
    val withOptions = candidates.filter { it.option != null }
    val groups = withOptions.groupBy { it.option }
    val consensusEntry = groups.entries
        .filter { it.value.size >= 2 }
        .maxByOrNull { it.value.size }
    val consensusOption = consensusEntry?.key
    val status = when {
        withOptions.size < 2 -> VerificationStatus.NO_CHOICE
        consensusOption != null && withOptions.all { it.option == consensusOption } ->
            VerificationStatus.ALL_AGREE
        consensusOption != null -> VerificationStatus.PARTIAL_AGREE
        else -> VerificationStatus.ALL_CONFLICT
    }
    val adjusted = candidates.mapIndexed { index, candidate ->
        var confidence = candidate.confidence.coerceIn(0.0, 1.0)
        if (candidate.option != null) {
            val otherOptions = candidates
                .filterIndexed { i, _ -> i != index }
                .mapNotNull { it.option }
            when {
                otherOptions.size >= 2 && otherOptions.all { it != candidate.option } -> confidence = 0.45
                otherOptions.any { it == candidate.option } -> confidence = min(confidence + 0.15, 0.95)
            }
        }
        candidate.copy(confidence = confidence)
    }
    val recommended = when {
        consensusOption != null ->
            adjusted.filter { it.option == consensusOption }.bestCandidate()
        else -> adjusted.bestCandidate()
    }
    return VerifiedOutcome(
        answers = adjusted,
        verification = VerificationResult(
            status = status,
            consensusOption = consensusOption,
            recommendedOption = recommended?.option,
            recommendedSource = recommended?.source,
            recommendedAnswerText = recommended?.answerText.orEmpty()
        )
    )
}

private fun List<SourceAnswer>.bestCandidate(): SourceAnswer? =
    sortedWith(
        compareByDescending<SourceAnswer> { it.confidence }
            .thenBy { verificationSourcePriority(it.source) }
    ).firstOrNull()

/** 判定分支（FIX11）的题型：只有明确信号才算判断题/选择题，其余一律不判定。 */
enum class JudgeQuestionKind {
    /** 判断题：模型输出“正确/错误”，按题库约定映射为字母（A=正确、B=错误）。 */
    TRUE_FALSE,

    /** 选择题：模型输出选项字母。 */
    CHOICE
}

/** 选项标记：A．/ A. / A、/ (A)/（A）/ A）。字母按 A-Z。 */
private val judgeOptionMarker = Regex("([A-Z])[．.、]|[(（]([A-Z])[)）]|([A-Z])[）]")

/**
 * 判定题型识别（纯函数，只做文本判断，不联网、不读设置）。
 *
 * 保守判定，只有明确信号才算：
 * - 选择题：题干含“单选/多选/选择题”，或正文含两个及以上不同字母的选项标记
 *   （A．/A./A、/(A)/A）形式）。选择题信号优先于判断题——题干里的“判断/正确”
 *   字样（如“下列判断错误的是”）只要配得上选项标记，仍是选择题。
 * - 判断题：题干含“判断”+（“正确/错误/对错/是否属实”任一；“是否正确”含
 *   “正确”已被覆盖），或以“判断下列说法”开头。
 * 信号不足返回 null，调用方走现有流程。
 */
fun detectJudgeQuestionKind(text: String?): JudgeQuestionKind? {
    val stem = text?.trim().orEmpty()
    if (stem.isBlank()) return null
    if (stem.contains("单选") || stem.contains("多选") || stem.contains("选择题")) {
        return JudgeQuestionKind.CHOICE
    }
    val markerLetters = judgeOptionMarker.findAll(stem)
        .map { it.value.first { c -> c in 'A'..'Z' } }
        .distinct()
    if (markerLetters.count() >= 2) return JudgeQuestionKind.CHOICE
    val judgmentSignal = stem.contains("判断") && (
        stem.contains("正确") || stem.contains("错误") ||
            stem.contains("对错") || stem.contains("是否属实")
        )
    if (judgmentSignal || stem.startsWith("判断下列说法")) return JudgeQuestionKind.TRUE_FALSE
    return null
}

/**
 * 解析选择题判定输出：取首个有效字母（A-F，与 [extractOption] 的字母域一致）。
 * 无有效字母（空答、纯文字、“无法判断”）时返回 null——调用方丢弃判定结果。
 */
fun parseJudgeChoiceLetter(output: String): String? =
    Regex("[A-F]").find(output.uppercase())?.value

/**
 * 解析判断题判定输出：取最先出现的 verdict 词，按题库约定映射为字母
 * （正确→A、错误→B）。先剔除“不正确”，避免否定句里的“正确”被误当 verdict；
 * 最先出现“无法判断”或全文无“正确/错误”时返回 null——调用方丢弃判定结果。
 */
fun parseJudgeVerdictLetter(output: String): String? {
    val cleaned = output.replace("不正确", "")
    val first = Regex("正确|错误|无法判断").find(cleaned)?.value ?: return null
    return when (first) {
        "正确" -> "A"
        "错误" -> "B"
        else -> null
    }
}
