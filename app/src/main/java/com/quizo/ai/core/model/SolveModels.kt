package com.quizo.ai.core.model

import java.util.UUID
import java.nio.charset.StandardCharsets
import kotlinx.serialization.Serializable
import com.quizo.ai.core.data.verification.SourceAnswer
import com.quizo.ai.core.data.verification.VerificationResult

@Serializable
enum class ProcessingRoute {
    OCR_THEN_LLM,
    MULTIMODAL_DIRECT,

    /**
     * 已下线的「语音 + 画面」路线：只为兼容旧历史记录反序列化而保留，
     * 永不新建；[normalizedForStorage] 会把已存的该路由迁回 [OCR_THEN_LLM]。
     */
    @Deprecated("已下线，仅为兼容旧历史记录反序列化而保留，永不新建")
    AUDIO_AND_SCREEN
}

/** 窄区域（悬浮球面板、历史列表）用的短名。 */
val ProcessingRoute.shortLabel: String
    get() = when (this) {
        ProcessingRoute.OCR_THEN_LLM -> "OCR模式"
        // 已下线的语音+画面路线（仅旧历史记录可能带）按多模态兜底显示。
        else -> "多模态模式"
    }

/**
 * 旧数据迁移用：已下线的 [ProcessingRoute.AUDIO_AND_SCREEN] 迁回 [ProcessingRoute.OCR_THEN_LLM]，
 * 其它路线原样返回。[AppSettings.normalize] 在每次读写存储时都会调用，
 * 所以旧历史记录里的语音路线会在首次读取后统一变成 OCR 路线。
 */
@Suppress("DEPRECATION")
internal fun ProcessingRoute.normalizedForStorage(): ProcessingRoute =
    if (this == ProcessingRoute.AUDIO_AND_SCREEN) ProcessingRoute.OCR_THEN_LLM else this

/** 用户可选的路线：已下线的 [AUDIO_AND_SCREEN] 不在其中（UI 入口已删）。 */
val ProcessingRoute.Companion.selectableRoutes: List<ProcessingRoute>
    get() = @Suppress("DEPRECATION") ProcessingRoute.entries.filterNot { it == ProcessingRoute.AUDIO_AND_SCREEN }

@Serializable
data class ProcessingResult(
    val id: String = UUID.randomUUID().toString(),
    val assistantName: String,
    val route: ProcessingRoute,
    val status: ProcessingStatus = ProcessingStatus.SUCCESS,
    val modelSummary: String = "",
    val detail: String = "",
    val extractedText: String = "",
    val answer: String = "",
    val answerVersions: List<AnswerVersion> = emptyList(),
    val followUpTurns: List<FollowUpTurn> = emptyList(),
    val automationThought: String = "",
    val automationAction: AutomationActionRecord? = null,
    val automationActionDelivery: AutomationActionDelivery = AutomationActionDelivery.COMPLETED,
    /**
     * 已废弃：语音功能的转写文本。语音功能已下线，此字段仅为兼容旧历史记录
     * 反序列化而保留，新代码不再填充，恒为空。
     */
    @Deprecated("语音功能已下线，仅为兼容旧历史记录保留，恒为空")
    val audioTranscript: String = "",
    /** 已废弃：语音功能的录音时长。同上，仅为兼容旧历史记录保留，恒为 0。 */
    @Deprecated("语音功能已下线，仅为兼容旧历史记录保留，恒为 0")
    val audioDurationMillis: Long = 0L,
    val screenshotBase64: String? = null,
    val screenshotPath: String? = null,
    val screenshotPaths: List<String> = emptyList(),
    val events: List<ProcessingEvent> = emptyList(),
    val checkpoints: List<ProcessingCheckpointSummary> = emptyList(),
    /** 交叉验证各路独立答案（可信度已调整）；未做验证时为空。 */
    val verifiedAnswers: List<SourceAnswer> = emptyList(),
    /** 交叉验证结论（共识/推荐答案）；未做验证时为 null。 */
    val verification: VerificationResult? = null,
    val lastSearchAtMillis: Long? = null,
    val lastSearchQuery: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val allScreenshotPaths: List<String>
        get() = screenshotPaths.ifEmpty {
            screenshotPath?.let(::listOf) ?: emptyList()
        }
}

@Serializable
data class FollowUpTurn(
    val id: String = UUID.randomUUID().toString(),
    val userText: String,
    val quotedFragments: List<QuotedFragment> = emptyList(),
    val assistantText: String = "",
    val assistantVersions: List<AnswerVersion> = emptyList(),
    val pendingAssistantText: String = "",
    val modelSummary: String = "",
    val completed: Boolean = false,
    val errorMessage: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Serializable
data class AnswerVersion(
    val text: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val id: String = UUID.randomUUID().toString()
)

@Serializable
enum class RichTextBlockKind {
    PARAGRAPH,
    DISPLAY_MATH
}

@Serializable
data class ContentAnchor(
    val historyId: String,
    val messageId: String,
    val answerVersionId: String? = null,
    val blockId: String,
    val blockKind: RichTextBlockKind,
    val sourceRevision: Long,
    val rawMarkdown: String,
    val previewLabel: String
)

@Serializable
data class QuotedFragment(
    val id: String = UUID.randomUUID().toString(),
    val anchor: ContentAnchor,
    val quotedAtMillis: Long = System.currentTimeMillis()
)

fun AnswerVersion.stableFor(messageId: String, index: Int): AnswerVersion {
    val stableId = UUID.nameUUIDFromBytes(
        "quizo-answer-version:$messageId:$index:$createdAtMillis:$text".toByteArray(StandardCharsets.UTF_8)
    ).toString()
    return copy(id = stableId)
}

fun ProcessingResult.withStableAnswerVersionIds(): ProcessingResult {
    val initialMessageId = "$id:initial"
    val sourceVersions = answerVersions.ifEmpty {
        answer.takeIf(String::isNotBlank)?.let { listOf(AnswerVersion(it, createdAtMillis)) }.orEmpty()
    }
    val stableVersions = sourceVersions.mapIndexed { index, version ->
        version.stableFor(initialMessageId, index)
    }
    val stableTurns = followUpTurns.map { turn ->
        val turnSourceVersions = turn.assistantVersions.ifEmpty {
            turn.assistantText.takeIf(String::isNotBlank)?.let { listOf(AnswerVersion(it, turn.createdAtMillis)) }.orEmpty()
        }
        turn.copy(
            assistantVersions = turnSourceVersions.mapIndexed { index, version ->
                version.stableFor(turn.id, index)
            }
        )
    }
    return copy(
        answerVersions = stableVersions,
        followUpTurns = stableTurns
    )
}

@Serializable
data class ProcessingEvent(
    val title: String,
    val detail: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Serializable
data class ProcessingCheckpointSummary(
    val nodeId: String,
    val inputSummary: String,
    val outputSummary: String,
    val artifacts: Map<String, String> = emptyMap(),
    val replayable: Boolean,
    val resumable: Boolean,
    val createdAtMillis: Long
)

@Serializable
enum class ProcessingStatus {
    RUNNING,
    SUCCESS,
    ERROR,
    TIMEOUT
}

@Serializable
data class AutomationActionRecord(
    val type: AutomationActionType,
    val text: String
)

@Serializable
enum class AutomationActionType {
    SET_CLIPBOARD,
    SHOW_BUBBLE_LETTERS
}

@Serializable
enum class AutomationActionDelivery {
    PENDING,
    DELIVERING,
    COMPLETED,
    FAILED,
    ABANDONED
}

fun ProcessingResult.displayedAnswerVersions(): List<AnswerVersion> {
    return answerVersions.ifEmpty {
        answer.takeIf(String::isNotBlank)?.let(::AnswerVersion)?.let(::listOf) ?: emptyList()
    }
}

fun ProcessingResult.latestAnswerText(): String {
    return displayedAnswerVersions().lastOrNull()?.text ?: answer
}

fun ProcessingResult.withAppendedAnswerVersion(newAnswer: String): ProcessingResult {
    val existingVersions = displayedAnswerVersions().toMutableList()
    if (newAnswer.isNotBlank()) existingVersions += AnswerVersion(newAnswer)
    return copy(answer = newAnswer, answerVersions = existingVersions)
}

fun ProcessingResult.withMergedAnswerVersionsFrom(previous: ProcessingResult): ProcessingResult {
    val mergedVersions = previous.displayedAnswerVersions().toMutableList()
    answer.takeIf(String::isNotBlank)?.let { mergedVersions += AnswerVersion(it) }
    return copy(answerVersions = mergedVersions)
}

fun FollowUpTurn.displayedAssistantVersions(): List<AnswerVersion> {
    return assistantVersions.ifEmpty {
        assistantText.takeIf(String::isNotBlank)?.let(::AnswerVersion)?.let(::listOf) ?: emptyList()
    }
}

fun FollowUpTurn.latestAssistantText(): String {
    return displayedAssistantVersions().lastOrNull()?.text ?: assistantText
}

fun FollowUpTurn.currentAssistantText(): String {
    return pendingAssistantText.ifBlank { latestAssistantText() }
}

fun FollowUpTurn.withStreamingAssistantText(text: String): FollowUpTurn {
    return copy(pendingAssistantText = text)
}

fun FollowUpTurn.withCommittedAssistantVersion(): FollowUpTurn {
    val versions = assistantVersions.toMutableList()
    if (pendingAssistantText.isNotBlank()) versions += AnswerVersion(pendingAssistantText)
    return copy(
        assistantVersions = versions,
        pendingAssistantText = "",
        completed = true,
        errorMessage = null
    )
}

fun FollowUpTurn.withAssistantError(message: String): FollowUpTurn {
    return copy(
        pendingAssistantText = "",
        completed = true,
        errorMessage = message
    )
}
