package com.quizo.ai.core.data

import com.quizo.ai.core.model.ProcessingResult
import com.quizo.ai.core.model.ProcessingRoute
import com.quizo.ai.core.model.normalizedForStorage
import com.quizo.ai.core.model.withStableAnswerVersionIds
import `fun`.kirari.llm.core.ProviderKind
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class ModelProviderConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "OpenAI Compatible",
    val kind: ProviderKind = ProviderKind.OPENAI_COMPATIBLE,
    val baseUrl: String = kind.defaultBaseUrl,
    val apiKey: String = "",
    /**
     * 单模型制下三路共用的唯一模型（文本 / 多模态作答都用它；OCR 固定本地 ML Kit，
     * 不走提供方）。UI 一律标为“模型”。字段名与序列化字段名均不变，兼容旧 JSON。
     */
    val chatModel: String = "gpt-4o-mini",
    /** 已废弃：单模型制后不再读取，仅为兼容旧 JSON 反序列化保留在类里。 */
    val visionModel: String = "gpt-4o",
    /** 已废弃：单模型制后不再读取（OCR 固定本地 ML Kit），仅为兼容旧 JSON 反序列化保留在类里。 */
    val ocrModel: String = "gpt-4.1-mini",
    val favoriteModels: List<String> = emptyList(),
    val enabled: Boolean = true
)

@Serializable
enum class ModelPurpose {
    OCR,
    TEXT,
    VISION
}

@Serializable
data class ModelSelection(
    val providerId: String? = null,
    val model: String = ""
)

const val LOCAL_OCR_PROVIDER_ID = "__local_mlkit__"
const val LOCAL_OCR_MODEL_ID = "mlkit_chinese_ocr"
const val KIRARI_PROVIDER_ID = "__kirari_network__"

@Serializable
data class LocalOcrSettings(
    val installed: Boolean = false,
    val lastMessage: String? = null,
    val providerId: String = LOCAL_OCR_PROVIDER_ID,
    val modelId: String = LOCAL_OCR_MODEL_ID,
    val displayName: String = "ML Kit 中文 OCR"
)

val ProviderKind.displayName: String
    get() = when (this) {
        ProviderKind.OPENAI_COMPATIBLE -> "OpenAI Compatible"
        ProviderKind.OPENAI_RESPONSES -> "OpenAI Responses"
        ProviderKind.ANTHROPIC -> "Anthropic"
        ProviderKind.GOOGLE -> "Google Gemini"
        ProviderKind.KIRARI_NETWORK -> "The Kirari Network"
    }

val ProviderKind.defaultBaseUrl: String
    get() = when (this) {
        ProviderKind.OPENAI_COMPATIBLE -> "https://api.openai.com/v1"
        ProviderKind.OPENAI_RESPONSES -> "https://api.openai.com/v1"
        ProviderKind.ANTHROPIC -> "https://api.anthropic.com/v1"
        ProviderKind.GOOGLE -> "https://generativelanguage.googleapis.com/v1beta"
        ProviderKind.KIRARI_NETWORK -> ""
    }

val ProviderKind.requestPathSuffix: String
    get() = when (this) {
        ProviderKind.OPENAI_COMPATIBLE -> "/chat/completions"
        ProviderKind.OPENAI_RESPONSES -> "/responses"
        ProviderKind.ANTHROPIC -> "/messages"
        ProviderKind.GOOGLE -> "/models"
        ProviderKind.KIRARI_NETWORK -> "/api/llm/chat/completions"
    }

fun ModelProviderConfig.requestPreviewUrl(): String = "${baseUrl.trimEnd('/')}${kind.requestPathSuffix}"

fun creatableProviderKinds(): List<ProviderKind> = ProviderKind.entries.filterNot { it == ProviderKind.KIRARI_NETWORK }

fun isProtectedKirariProvider(providerId: String): Boolean = providerId == KIRARI_PROVIDER_ID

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

/**
 * 悬浮窗 2 的默认配色稍微偏粉，开了自定义配色就能一眼分清两颗球。
 * 多悬浮窗功能已下线：只被 [AutomationSettings.secondaryBubbleAppearance]
 * 的废弃默认值引用，随该字段一起仅为兼容旧数据保留。
 */
const val DEFAULT_SECONDARY_BUBBLE_BACKGROUND_COLOR = 0xFFFFD8E4.toInt()
const val DEFAULT_SECONDARY_BUBBLE_CONTENT_COLOR = 0xFF8C1D18.toInt()

@Serializable
data class AutomationSettings(
    val completionNotificationEnabled: Boolean = true,
    val autoModeTimeoutSeconds: Int = 30,
    val staticModeEnabled: Boolean = false,
    val staticIntraLetterGapMs: Int = 400,
    val staticInterLetterGapMs: Int = 1000,
    val bubbleMenuEnabled: Boolean = true,
    /** 唯一悬浮球的外观（截图直接问多模态模型 / 先 OCR 再作答）。 */
    val bubbleAppearance: BubbleAppearanceSettings = BubbleAppearanceSettings(),
    /**
     * 已下线：多悬浮窗开关。仅为兼容旧数据反序列化而保留，永不生效；
     * [AutomationSettings.normalize] 会强制把它写成 false，悬浮球永远只有一颗。
     */
    @Deprecated("多悬浮窗已下线，仅为兼容旧数据保留，永不生效")
    val multiBubbleEnabled: Boolean = false,
    /**
     * 已下线：悬浮窗 2 外观。多悬浮窗功能已下线，仅为兼容旧数据反序列化而保留，
     * 永不生效；界面只编辑 [bubbleAppearance] 一份。
     */
    @Deprecated("悬浮窗 2 已下线，仅为兼容旧数据保留，永不生效")
    val secondaryBubbleAppearance: BubbleAppearanceSettings = BubbleAppearanceSettings(
        backgroundColor = DEFAULT_SECONDARY_BUBBLE_BACKGROUND_COLOR,
        contentColor = DEFAULT_SECONDARY_BUBBLE_CONTENT_COLOR
    )
)

@Serializable
data class AppSettings(
    val schemaVersion: Int = StorageSchema.CURRENT_APP_DATA_VERSION,
    val providers: List<ModelProviderConfig> = emptyList(),
    val selectedProviderId: String? = null,
    val assistants: List<AssistantPreset> = defaultAssistants(),
    val selectedAssistantId: String? = assistants.firstOrNull()?.id,
    val processingRoute: ProcessingRoute = ProcessingRoute.OCR_THEN_LLM,
    val screenCaptureMethod: ScreenCaptureMethod = ScreenCaptureMethod.MEDIA_PROJECTION,
    val automation: AutomationSettings = AutomationSettings(),
    val trustAllHttpsCertificates: Boolean = false,
    /**
     * 旧三路模型选择（文本）：单模型制后仅作存储兼容保留，不再被解析层读取
     * （[resolveModelProvider] / [resolveModelName] 一律按单模型语义取值）；
     * 旧值只在 [normalize] 的一次性迁移里搬运到提供方 chatModel，字段本身原样保留。
     */
    val textModelSelection: ModelSelection = ModelSelection(),
    /** 旧三路模型选择（多模态）：保留原因同 [textModelSelection]。 */
    val visionModelSelection: ModelSelection = ModelSelection(),
    /** 旧三路模型选择（OCR）：保留原因同 [textModelSelection]；OCR 现固定本地 ML Kit。 */
    val ocrModelSelection: ModelSelection = ModelSelection(),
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
     * 空列表 = 不做额外核验，只走原有三路。
     */
    val verificationAiModels: List<ModelSelection> = emptyList(),
    val lastResult: ProcessingResult? = null,
    val history: List<ProcessingResult> = emptyList(),
    val historyGroups: List<HistoryGroup> = emptyList(),
    val historyMetadata: List<HistoryRecordMetadata> = emptyList()
)

fun defaultProvider(): ModelProviderConfig = ModelProviderConfig()

/** 新增提供方时可选的预设：只有自定义（填自己的网关地址、Key 与模型）。 */
enum class ProviderPreset(val label: String) {
    CUSTOM("自定义提供方")
}

fun defaultAssistants(): List<AssistantPreset> = listOf(defaultAssistant())

fun defaultAssistant(): AssistantPreset = problemSolvingAssistantPreset()

private fun problemSolvingAssistantPreset(): AssistantPreset = AssistantPreset(
    name = "题目解答助手",
    ocrPrompt = "请准确提取图片中的题目、选项、公式和注释，尽量保持原有结构，不要解释。",
    textPrompt = "你是题目解答助手。请先识别题目内容，再给出解题思路、关键知识点和答案。",
    visionPrompt = "你是题目解答助手。请直接阅读图片中的题目内容，给出解题思路、关键知识点和答案。"
)

private fun legacyChatSummaryAssistantPreset(): AssistantPreset = AssistantPreset(
    name = "聊天记录总结助手",
    ocrPrompt = "请准确提取图片中的全部文字，按原有结构输出，不要解释。",
    textPrompt = "你是聊天记录总结助手。请提炼重点、待办、情绪倾向，并用简洁中文输出。",
    visionPrompt = "你是聊天记录总结助手。请直接阅读图片内容，提炼重点、待办、情绪倾向，并用简洁中文输出。"
)

private fun legacyDefaultAssistants(): List<AssistantPreset> = listOf(
    legacyChatSummaryAssistantPreset(),
    problemSolvingAssistantPreset()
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

/**
 * 旧三路选择读取入口：单模型制后不再被解析层使用，仅为存储兼容保留。
 * 当前模型一律看 [resolveModelProvider] / [resolveModelName]（当前提供方 + chatModel）。
 */
fun AppSettings.modelSelectionFor(purpose: ModelPurpose): ModelSelection = when (purpose) {
    ModelPurpose.OCR -> ocrModelSelection
    ModelPurpose.TEXT -> textModelSelection
    ModelPurpose.VISION -> visionModelSelection
}

/** 对外可见的提供方：只含用户自己添加的自定义提供方，不含 Kirari 网关。 */
fun AppSettings.availableProviders(): List<ModelProviderConfig> {
    return providers.filterNot { it.id == KIRARI_PROVIDER_ID }
}

/** 是否 DeepSeek 官方地址（旧数据迁移用：该预设已下架，normalize 时清掉）。 */
private fun ModelProviderConfig.isDeepSeekOfficial(): Boolean =
    runCatching { java.net.URI(baseUrl.trim()).host }.getOrNull() == "api.deepseek.com"

/**
 * 单模型制解析：文本与多模态一律返回当前选中提供方
 * （[selectedProviderId] 匹配的可用提供方，无匹配时取第一个可用提供方，沿用既有
 * fallback）；OCR 固定本地 ML Kit，恒返回 null。
 */
fun AppSettings.resolveModelProvider(purpose: ModelPurpose): ModelProviderConfig? {
    if (purpose == ModelPurpose.OCR) return null
    val providers = availableProviders()
    return providers.firstOrNull { it.id == selectedProviderId } ?: providers.firstOrNull()
}

/**
 * 单模型制解析：文本与多模态返回当前提供方的 [ModelProviderConfig.chatModel]
 * （无提供方时 ""）；OCR 返回本地 ML Kit 显示名（[localOcr.displayName]）。
 */
fun AppSettings.resolveModelName(purpose: ModelPurpose): String {
    if (purpose == ModelPurpose.OCR) return localOcr.displayName
    return resolveModelProvider(purpose)?.chatModel.orEmpty()
}

/** 单模型制下的“当前模型”选择（当前提供方 + chatModel），供会话模型等显示默认值用。 */
fun AppSettings.currentModelSelection(): ModelSelection {
    val provider = resolveModelProvider(ModelPurpose.TEXT)
    return if (provider == null) ModelSelection() else ModelSelection(providerId = provider.id, model = provider.chatModel)
}

/**
 * 单模型制写入：把 [selection] 设为当前模型——写该提供方的
 * [ModelProviderConfig.chatModel] 并把 [selectedProviderId] 指到它（即本机“当前使用”）。
 * model 为空时只切当前提供方、不动 chatModel（先选提供方再选模型的流程）；
 * 提供方不在可用列表里时原样返回。
 */
fun AppSettings.withSingleModel(selection: ModelSelection): AppSettings {
    val provider = availableProviders().firstOrNull { it.id == selection.providerId } ?: return this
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
    // 旧数据迁移：Kirari 网关与 DeepSeek 官方预设已下架，清掉，不再出现在提供方列表里。
    val normalizedProviders = providers.filterNot { it.id == KIRARI_PROVIDER_ID || it.isDeepSeekOfficial() }
    val normalizedAssistants = normalizeAssistants(
        assistants = assistants,
        selectedAssistantId = selectedAssistantId
    )
    val availableProviders = copy(
        providers = normalizedProviders
    ).availableProviders()
    val fallbackProvider = availableProviders.firstOrNull { it.id == selectedProviderId } ?: availableProviders.firstOrNull()
    // 单模型制迁移（一次性值搬运）：从旧三路选择里取第一个“提供方 + 非空模型”，
    // 把模型写进该提供方 chatModel 并把 selectedProviderId 指过去（见 migrateLegacyModelSelections）。
    val legacyModelMigration = migrateLegacyModelSelections(
        providers = availableProviders,
        textSelection = textModelSelection,
        visionSelection = visionModelSelection,
        ocrSelection = ocrModelSelection
    )
    val normalizedGroups = historyGroups
        .map { it.copy(name = it.name.normalizedHistoryGroupName()) }
        .filter { it.name.isNotBlank() }
        .distinctBy { it.name.lowercase() }
    val normalizedHistoryResults = history.map {
        it.withStableAnswerVersionIds().copy(route = it.route.normalizedForStorage())
    }
    val normalizedLastResult = lastResult?.let {
        it.withStableAnswerVersionIds().copy(route = it.route.normalizedForStorage())
    }
    val canonicalHistory = (listOfNotNull(normalizedLastResult) + normalizedHistoryResults)
        .distinctBy { it.id }
    val normalizedHistory = copy(
        history = canonicalHistory,
        lastResult = canonicalHistory.firstOrNull(),
        historyGroups = normalizedGroups
    )
        .normalizedHistoryMetadata()
    return copy(
        schemaVersion = maxOf(schemaVersion, StorageSchema.CURRENT_APP_DATA_VERSION),
        // 语音+画面路线已下线：已存的全局设置迁回 OCR_THEN_LLM。
        processingRoute = processingRoute.normalizedForStorage(),
        automation = automation.normalize(),
        verificationEnabled = verificationEnabled,
        verificationAiModels = normalizeVerificationAiModels(verificationAiModels),
        selectedProviderId = legacyModelMigration?.providerId
            ?: selectedProviderId
                ?.takeIf { candidate -> availableProviders.any { it.id == candidate } }
                ?: fallbackProvider?.id,
        assistants = normalizedAssistants.assistants,
        selectedAssistantId = normalizedAssistants.selectedAssistantId,
        // 旧三个选择字段的归一化逻辑原样保留（字段仅作存储兼容，不再被解析层读）。
        textModelSelection = textModelSelection.normalize(
            providers = availableProviders,
            fallbackProvider = fallbackProvider,
            fallbackModel = fallbackProvider?.chatModel.orEmpty()
        ),
        visionModelSelection = visionModelSelection.normalize(
            providers = availableProviders,
            fallbackProvider = fallbackProvider,
            fallbackModel = fallbackProvider?.visionModel.orEmpty()
        ),
        ocrModelSelection = ocrModelSelection.normalize(
            providers = availableProviders,
            fallbackProvider = fallbackProvider,
            fallbackModel = fallbackProvider?.ocrModel?.ifBlank {
                fallbackProvider.visionModel
            } ?: fallbackProvider?.visionModel.orEmpty()
        ),
        lastResult = canonicalHistory.firstOrNull(),
        history = canonicalHistory,
        historyGroups = normalizedGroups,
        historyMetadata = normalizedHistory,
        // 单模型制迁移：把搬来的模型写进对应提供方的 chatModel（守卫：仅在空或仍是
        // 旧三路默认值时才写，绝不覆盖用户已显式填好的模型名）。
        providers = normalizedProviders.map { provider ->
            if (legacyModelMigration != null &&
                provider.id == legacyModelMigration.providerId &&
                (provider.chatModel.isBlank() || provider.chatModel in LEGACY_PROVIDER_MODEL_DEFAULTS)
            ) {
                provider.copy(chatModel = legacyModelMigration.model)
            } else provider
        }
    )
}

/** 旧三路提供方字段的默认模型值：迁移守卫用，chatModel 仍是这些值时才允许搬入。 */
private val LEGACY_PROVIDER_MODEL_DEFAULTS = listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini")

/** 一次性迁移结果：模型要搬进的提供方 id 与模型名。 */
private data class LegacyModelMigration(val providerId: String, val model: String)

/**
 * 旧三路选择 → 单模型的一次性值搬运：按 文本选择 → 多模态选择 → OCR 选择（非本地）
 * 的优先级，取第一个“提供方（在可用列表里）+ 非空模型”。
 *
 * 三级都取不到时返回 null——此时当前模型就是“已选/首个提供方的 chatModel”，
 * 由 [AppSettings.normalize] 既有的 selectedProviderId fallback 负责指向它，
 * 不需要任何写操作。迁移幂等：只有目标提供方的 chatModel 仍是空或旧三路默认值、
 * 且与待搬模型不同时才算「尚未搬运」；搬过一次（或用户已显式填过模型）后守卫
 * 不再放行，重复 normalize 既不会重写 chatModel，也不会再把 selectedProviderId
 * 拽回旧三路提供方。selectedProviderId 的拽回与 chatModel 的搬运同受这道守卫：
 * normalize 每次读写都会跑本函数，旧三路字段又永不清零，若拽回不设守卫，用户
 * 首次搬运之后更换提供方/模型的选择会被每次 normalize 静默丢弃。
 */
private fun migrateLegacyModelSelections(
    providers: List<ModelProviderConfig>,
    textSelection: ModelSelection,
    visionSelection: ModelSelection,
    ocrSelection: ModelSelection
): LegacyModelMigration? {
    val candidate = listOf(textSelection, visionSelection, ocrSelection)
        .filterNot { it.isLocalOcrSelection() }
        .firstNotNullOfOrNull { selection ->
            val provider = providers.firstOrNull { it.id == selection.providerId }
            if (provider == null || selection.model.isBlank()) null
            else LegacyModelMigration(providerId = provider.id, model = selection.model)
        } ?: return null
    // 「尚未搬运」守卫：目标提供方 chatModel 仍是空/旧默认值，且与待搬模型不同。
    // chatModel 与待搬模型相同（如归一化从兜底提供方补出的默认选择）说明无可搬
    // 之物，同样视为搬运已完成。
    val targetChatModel = providers.firstOrNull { it.id == candidate.providerId }?.chatModel.orEmpty()
    val migrationPending =
        (targetChatModel.isBlank() || targetChatModel in LEGACY_PROVIDER_MODEL_DEFAULTS) &&
            targetChatModel != candidate.model
    return if (migrationPending) candidate else null
}

@Suppress("DEPRECATION")
private fun AutomationSettings.normalize(): AutomationSettings {
    return copy(
        autoModeTimeoutSeconds = autoModeTimeoutSeconds.coerceAtLeast(1),
        bubbleAppearance = bubbleAppearance.normalize(),
        // 多悬浮窗已下线：旧数据里即使开着也强制关闭，悬浮球永远只有一颗。
        multiBubbleEnabled = false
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
    val normalizedAssistants = when {
        assistants.isEmpty() -> defaultAssistants()
        assistants.matchesLegacyDefaultAssistants() -> defaultAssistants()
        else -> assistants
    }
    val normalizedSelectedAssistantId = normalizedAssistants.firstOrNull { it.id == selectedAssistantId }?.id
        ?: normalizedAssistants.firstOrNull()?.id
    return NormalizedAssistants(
        assistants = normalizedAssistants,
        selectedAssistantId = normalizedSelectedAssistantId
    )
}

private fun List<AssistantPreset>.matchesLegacyDefaultAssistants(): Boolean {
    val legacyDefaults = legacyDefaultAssistants()
    return size == legacyDefaults.size && zip(legacyDefaults).all { (current, legacy) ->
        current.samePromptProfileAs(legacy)
    }
}

private fun AssistantPreset.samePromptProfileAs(other: AssistantPreset): Boolean {
    return name == other.name &&
        ocrPrompt == other.ocrPrompt &&
        textPrompt == other.textPrompt &&
        visionPrompt == other.visionPrompt
}

private fun ModelSelection.normalize(
    providers: List<ModelProviderConfig>,
    fallbackProvider: ModelProviderConfig?,
    fallbackModel: String
): ModelSelection {
    if (isLocalOcrSelection()) {
        return copy(
            providerId = LOCAL_OCR_PROVIDER_ID,
            model = model.ifBlank { LOCAL_OCR_MODEL_ID }
        )
    }
    val currentProvider = providers.firstOrNull { it.id == providerId }
    return when {
        currentProvider != null && model.isNotBlank() -> this
        currentProvider != null -> copy(model = fallbackModelFrom(currentProvider, fallbackModel))
        fallbackProvider != null -> ModelSelection(
            providerId = fallbackProvider.id,
            model = model.ifBlank { fallbackModel }
        )
        else -> this
    }
}

private fun fallbackModelFrom(provider: ModelProviderConfig, fallbackModel: String): String {
    return fallbackModel.ifBlank { provider.chatModel.ifBlank { provider.visionModel.ifBlank { provider.ocrModel } } }
}

fun ModelSelection.isLocalOcrSelection(): Boolean = providerId == LOCAL_OCR_PROVIDER_ID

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
