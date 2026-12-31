package com.quizo.ai.core.data

import com.quizo.ai.core.model.ProcessingResult
import com.quizo.ai.core.model.ProcessingRoute
import com.quizo.ai.core.model.withStableAnswerVersionIds
import com.quizo.ai.core.llm.ProviderKind
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class ModelProviderConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "OpenAI Compatible",
    val kind: ProviderKind = ProviderKind.OPENAI_COMPATIBLE,
    val baseUrl: String = kind.defaultBaseUrl,
    val apiKey: String = "",
    /** 唯一模型：文本 / 多模态作答都用它；OCR 固定本地 ML Kit，不走提供方。 */
    val chatModel: String = "gpt-4o-mini",
    val favoriteModels: List<String> = emptyList(),
    val enabled: Boolean = true
)

@Serializable
data class ModelSelection(
    val providerId: String? = null,
    val model: String = ""
)

@Serializable
data class LocalOcrSettings(
    val installed: Boolean = false,
    val lastMessage: String? = null,
    val displayName: String = "ML Kit 中文 OCR"
)

val ProviderKind.displayName: String
    get() = when (this) {
        ProviderKind.OPENAI_COMPATIBLE -> "OpenAI Compatible"
        ProviderKind.OPENAI_RESPONSES -> "OpenAI Responses"
        ProviderKind.ANTHROPIC -> "Anthropic"
        ProviderKind.GOOGLE -> "Google Gemini"
    }

val ProviderKind.defaultBaseUrl: String
    get() = when (this) {
        ProviderKind.OPENAI_COMPATIBLE -> "https://api.openai.com/v1"
        ProviderKind.OPENAI_RESPONSES -> "https://api.openai.com/v1"
        ProviderKind.ANTHROPIC -> "https://api.anthropic.com/v1"
        ProviderKind.GOOGLE -> "https://generativelanguage.googleapis.com/v1beta"
    }

val ProviderKind.requestPathSuffix: String
    get() = when (this) {
        ProviderKind.OPENAI_COMPATIBLE -> "/chat/completions"
        ProviderKind.OPENAI_RESPONSES -> "/responses"
        ProviderKind.ANTHROPIC -> "/messages"
        ProviderKind.GOOGLE -> "/models"
    }

fun ModelProviderConfig.requestPreviewUrl(): String = "${baseUrl.trimEnd('/')}${kind.requestPathSuffix}"

@Serializable
data class AssistantPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val ocrPrompt: String,
    val textPrompt: String,
    val visionPrompt: String,
    val titleSummary: TitleSummarySettings = TitleSummarySettings()
)

@Serializable
enum class ScreenCaptureMethod {
    MEDIA_PROJECTION,
    SHIZUKU_ADB
}

/**
 * 单个悬浮球的外观。
 *
 * 颜色是 ARGB 整数而不是十六进制字符串：直接喂给 `GradientDrawable.setColor` / `setTextColor`，
 * 少一层解析，也避免用户输入非法颜色时崩在渲染路径上。
 */
@Serializable
data class BubbleAppearanceSettings(
    val bubbleDiameterDp: Float = DEFAULT_BUBBLE_DIAMETER_DP,
    val spinnerDiameterDp: Float = DEFAULT_SPINNER_DIAMETER_DP,
    val letterTextSizeDp: Float = DEFAULT_BUBBLE_LETTER_TEXT_SIZE_DP,
    val letterOpacity: Float = DEFAULT_BUBBLE_LETTER_OPACITY,
    val overallOpacity: Float = DEFAULT_BUBBLE_OPACITY,
    /** 关闭时配色跟随状态（错误红、加载蓝…），开启后统一用下面三个颜色。 */
    val customColorsEnabled: Boolean = false,
    val backgroundColor: Int = DEFAULT_BUBBLE_BACKGROUND_COLOR,
    /** 图标与字母的颜色。 */
    val contentColor: Int = DEFAULT_BUBBLE_CONTENT_COLOR,
    val borderColor: Int = DEFAULT_BUBBLE_BORDER_COLOR
)

const val DEFAULT_BUBBLE_DIAMETER_DP = 40f
const val DEFAULT_SPINNER_DIAMETER_DP = 50f
const val DEFAULT_BUBBLE_LETTER_TEXT_SIZE_DP = 28f
const val DEFAULT_BUBBLE_LETTER_OPACITY = 100f
const val DEFAULT_BUBBLE_OPACITY = 100f
const val MIN_BUBBLE_DIAMETER_DP = 0f
const val MAX_BUBBLE_DIAMETER_DP = 70f
const val MIN_SPINNER_DIAMETER_DP = 0f
const val MAX_SPINNER_DIAMETER_DP = 70f
const val MIN_BUBBLE_LETTER_TEXT_SIZE_DP = 8f
const val MAX_BUBBLE_LETTER_TEXT_SIZE_DP = 96f

/** Material 3 的浅紫球体，和 Idle 状态默认配色一致。 */
const val DEFAULT_BUBBLE_BACKGROUND_COLOR = 0xFFD0BCFF.toInt()
const val DEFAULT_BUBBLE_CONTENT_COLOR = 0xFF381E72.toInt()
const val DEFAULT_BUBBLE_BORDER_COLOR = 0xFFFFFFFF.toInt()

@Serializable
data class AutomationSettings(
    val completionNotificationEnabled: Boolean = true,
    val autoModeTimeoutSeconds: Int = 30,
    val staticModeEnabled: Boolean = false,
    val staticIntraLetterGapMs: Int = 400,
    val staticInterLetterGapMs: Int = 1000,
    /** 唯一悬浮球的外观。 */
    val bubbleAppearance: BubbleAppearanceSettings = BubbleAppearanceSettings()
)

@Serializable
data class AppSettings(
    val providers: List<ModelProviderConfig> = emptyList(),
    val selectedProviderId: String? = null,
    val assistants: List<AssistantPreset> = defaultAssistants(),
    val selectedAssistantId: String? = assistants.firstOrNull()?.id,
    val processingRoute: ProcessingRoute = ProcessingRoute.OCR_THEN_LLM,
    val screenCaptureMethod: ScreenCaptureMethod = ScreenCaptureMethod.MEDIA_PROJECTION,
    val automation: AutomationSettings = AutomationSettings(),
    val trustAllHttpsCertificates: Boolean = false,
    val localOcr: LocalOcrSettings = LocalOcrSettings(),
    /** 本地题库总开关：关闭后作答链路跳过本地检索，直接走 LLM。 */
    val questionBankEnabled: Boolean = true,
    /** 交叉验证总开关：关闭后恢复旧行为（题库命中直接返回、单次模型作答）。 */
    val verificationEnabled: Boolean = false,
    /**
     * AI 交叉核验模型（最多 [MAX_VERIFICATION_AI_MODELS] 个）：
     * 没有题库命中且文档无命中时（AI-only 模式），用这些模型与主答题模型
     * 各独立作答一次再投票；题库/文档有候选时是否调它们由交叉核验总开关
     * [verificationEnabled] 决定（开启时参与核验，关闭时只在 AI-only 模式下调，省 token）。
     * 空列表 = 不做额外核验。
     */
    val verificationAiModels: List<ModelSelection> = emptyList(),
    val lastResult: ProcessingResult? = null,
    val history: List<ProcessingResult> = emptyList(),
    val historyGroups: List<HistoryGroup> = emptyList(),
    val historyMetadata: List<HistoryRecordMetadata> = emptyList()
)

fun defaultAssistants(): List<AssistantPreset> = listOf(defaultAssistant())

fun defaultAssistant(): AssistantPreset = problemSolvingAssistantPreset()

private fun problemSolvingAssistantPreset(): AssistantPreset = AssistantPreset(
    name = "题目解答助手",
    ocrPrompt = "请准确提取图片中的题目、选项、公式和注释，尽量保持原有结构，不要解释。",
    textPrompt = "你是题目解答助手。请先识别题目内容，再给出解题思路、关键知识点和答案。",
    visionPrompt = "你是题目解答助手。请直接阅读图片中的题目内容，给出解题思路、关键知识点和答案。"
)

fun AssistantPreset.previewPrompt(): String {
    return textPrompt.ifBlank {
        visionPrompt.ifBlank {
            ocrPrompt
        }
    }
}

val ScreenCaptureMethod.displayName: String
    get() = when (this) {
        ScreenCaptureMethod.MEDIA_PROJECTION -> "系统屏幕录制"
        ScreenCaptureMethod.SHIZUKU_ADB -> "Shizuku + adb 截屏"
    }

val ScreenCaptureMethod.description: String
    get() = when (this) {
        ScreenCaptureMethod.MEDIA_PROJECTION -> "通过系统屏幕录制权限建立截图会话，兼容当前悬浮球流程。"
        ScreenCaptureMethod.SHIZUKU_ADB -> "通过 Shizuku 授权后调用 adb 截屏，避免每次启动都请求屏幕录制。"
    }

/** 当前提供方：[selectedProviderId] 匹配的提供方，无匹配时取第一个。 */
fun AppSettings.currentProvider(): ModelProviderConfig? =
    providers.firstOrNull { it.id == selectedProviderId } ?: providers.firstOrNull()

/** 当前模型名：当前提供方的 [ModelProviderConfig.chatModel]，无提供方时 ""。 */
fun AppSettings.currentModelName(): String = currentProvider()?.chatModel.orEmpty()

/** 单模型制下的“当前模型”选择（当前提供方 + chatModel），供会话模型等显示默认值用。 */
fun AppSettings.currentModelSelection(): ModelSelection {
    val provider = currentProvider()
    return if (provider == null) ModelSelection() else ModelSelection(providerId = provider.id, model = provider.chatModel)
}

/**
 * 单模型制写入：把 [selection] 设为当前模型——写该提供方的
 * [ModelProviderConfig.chatModel] 并把 [selectedProviderId] 指到它（即本机“当前使用”）。
 * model 为空时只切当前提供方、不动 chatModel（先选提供方再选模型的流程）；
 * 提供方不在可用列表里时原样返回。
 */
fun AppSettings.withSingleModel(selection: ModelSelection): AppSettings {
    val provider = providers.firstOrNull { it.id == selection.providerId } ?: return this
    return if (selection.model.isNotBlank()) {
        copy(
            selectedProviderId = provider.id,
            providers = providers.map {
                if (it.id == provider.id) it.copy(chatModel = selection.model) else it
            }
        )
    } else {
        copy(selectedProviderId = provider.id)
    }
}

fun AppSettings.normalize(): AppSettings {
    val normalizedAssistants = normalizeAssistants(
        assistants = assistants,
        selectedAssistantId = selectedAssistantId
    )
    val fallbackProvider = providers.firstOrNull { it.id == selectedProviderId } ?: providers.firstOrNull()
    val normalizedGroups = historyGroups
        .map { it.copy(name = it.name.normalizedHistoryGroupName()) }
        .filter { it.name.isNotBlank() }
        .distinctBy { it.name.lowercase() }
    val normalizedHistoryResults = history.map { it.withStableAnswerVersionIds() }
    val normalizedLastResult = lastResult?.withStableAnswerVersionIds()
    val canonicalHistory = (listOfNotNull(normalizedLastResult) + normalizedHistoryResults)
        .distinctBy { it.id }
    val normalizedHistory = copy(
        history = canonicalHistory,
        lastResult = canonicalHistory.firstOrNull(),
        historyGroups = normalizedGroups
    )
        .normalizedHistoryMetadata()
    return copy(
        automation = automation.normalize(),
        verificationAiModels = normalizeVerificationAiModels(verificationAiModels),
        selectedProviderId = selectedProviderId
            ?.takeIf { candidate -> providers.any { it.id == candidate } }
            ?: fallbackProvider?.id,
        assistants = normalizedAssistants.assistants,
        selectedAssistantId = normalizedAssistants.selectedAssistantId,
        lastResult = canonicalHistory.firstOrNull(),
        history = canonicalHistory,
        historyGroups = normalizedGroups,
        historyMetadata = normalizedHistory
    )
}

private fun AutomationSettings.normalize(): AutomationSettings {
    return copy(
        autoModeTimeoutSeconds = autoModeTimeoutSeconds.coerceAtLeast(1),
        bubbleAppearance = bubbleAppearance.normalize()
    )
}

private fun BubbleAppearanceSettings.normalize(): BubbleAppearanceSettings {
    return copy(
        bubbleDiameterDp = bubbleDiameterDp.coerceIn(MIN_BUBBLE_DIAMETER_DP, MAX_BUBBLE_DIAMETER_DP),
        spinnerDiameterDp = spinnerDiameterDp.coerceIn(MIN_SPINNER_DIAMETER_DP, MAX_SPINNER_DIAMETER_DP),
        letterTextSizeDp = letterTextSizeDp.coerceIn(
            MIN_BUBBLE_LETTER_TEXT_SIZE_DP,
            MAX_BUBBLE_LETTER_TEXT_SIZE_DP
        ),
        letterOpacity = letterOpacity.coerceIn(0f, 100f),
        overallOpacity = overallOpacity.coerceIn(0f, 100f)
    )
}

private data class NormalizedAssistants(
    val assistants: List<AssistantPreset>,
    val selectedAssistantId: String?
)

private fun normalizeAssistants(
    assistants: List<AssistantPreset>,
    selectedAssistantId: String?
): NormalizedAssistants {
    val normalizedAssistants = assistants.ifEmpty { defaultAssistants() }
    val normalizedSelectedAssistantId = normalizedAssistants.firstOrNull { it.id == selectedAssistantId }?.id
        ?: normalizedAssistants.firstOrNull()?.id
    return NormalizedAssistants(
        assistants = normalizedAssistants,
        selectedAssistantId = normalizedSelectedAssistantId
    )
}

/** AI 交叉核验模型上限（含主答题模型在内，AI 候选总数不超过该数）。 */
const val MAX_VERIFICATION_AI_MODELS = 5

/**
 * AI 交叉核验模型归一化（纯函数）：去空模型名、按（提供方，模型）去重、
 * 截断到 [MAX_VERIFICATION_AI_MODELS] 个。提供方被删时不自动改指，
 * 作答时按 id 找不到提供方就跳过该路。
 */
fun normalizeVerificationAiModels(models: List<ModelSelection>): List<ModelSelection> =
    models
        .filter { it.model.isNotBlank() }
        .distinctBy { it.providerId to it.model }
        .take(MAX_VERIFICATION_AI_MODELS)
