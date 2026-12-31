package com.quizo.ai.core.data

import com.quizo.ai.core.model.ProcessingResult
import com.quizo.ai.core.model.ProcessingRoute
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppModelsTest {
    @Test
    fun settings_removingScreenshotTogglePreservesLegacySettings() {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        listOf(false, true).forEach { legacyEnabled ->
            val settings = json.decodeFromString<AppSettings>(
                """{"automation":{"skipScreenshotEnabled":$legacyEnabled,"autoModeTimeoutSeconds":45,"staticModeEnabled":true,"bubbleAppearance":{"bubbleDiameterDp":24}}}"""
            )

            assertEquals(45, settings.automation.autoModeTimeoutSeconds)
            assertTrue(settings.automation.staticModeEnabled)
            assertEquals(24f, settings.automation.bubbleAppearance.bubbleDiameterDp, 0f)
            val savedAutomation = json.encodeToJsonElement(AppSettings.serializer(), settings)
                .jsonObject.getValue("automation").jsonObject
            assertFalse(savedAutomation.containsKey("skipScreenshotEnabled"))
        }
    }

    @Test
    fun verificationToggle_defaultsToEnabled() {
        assertFalse(AppSettings().verificationEnabled)
    }

    @Test
    fun verificationToggle_survivesNormalizeWhenDisabled() {
        // SettingsStore 每次读写都走 normalize()：开关关掉后落盘、再读出来不能被归一化重置。
        assertFalse(AppSettings(verificationEnabled = false).normalize().verificationEnabled)
        assertTrue(AppSettings(verificationEnabled = true).normalize().verificationEnabled)
    }

    @Test
    fun verificationAiModels_normalizeTruncatesToFiveAndDedupes() {
        val models = listOf(
            ModelSelection(providerId = "p1", model = "m1"),
            ModelSelection(providerId = "p1", model = "m1"),
            ModelSelection(providerId = "p1", model = ""),
            ModelSelection(providerId = "p2", model = "m2"),
            ModelSelection(providerId = null, model = "m3"),
            ModelSelection(providerId = "p3", model = "m4"),
            ModelSelection(providerId = "p4", model = "m5"),
            ModelSelection(providerId = "p5", model = "m6")
        )
        val normalized = AppSettings(verificationAiModels = models).normalize().verificationAiModels
        assertEquals(
            listOf(
                ModelSelection(providerId = "p1", model = "m1"),
                ModelSelection(providerId = "p2", model = "m2"),
                ModelSelection(providerId = null, model = "m3"),
                ModelSelection(providerId = "p3", model = "m4"),
                ModelSelection(providerId = "p4", model = "m5")
            ),
            normalized
        )
    }

    @Test
    fun verificationAiModels_defaultsToEmpty() {
        assertTrue(AppSettings().verificationAiModels.isEmpty())
    }

    @Test
    fun normalize_advancesHistoryDataSchemaForQuoteFields() {
        assertEquals(StorageSchema.CURRENT_APP_DATA_VERSION, AppSettings(schemaVersion = 2).normalize().schemaVersion)
        assertTrue(StorageSchema.ANSWER_VERSION_IDS_MIGRATION in StorageSchema.completedMigrations)
        assertTrue(StorageSchema.QUOTED_FRAGMENTS_MIGRATION in StorageSchema.completedMigrations)
    }

    @Test
    fun defaultAssistants_onlyKeepsProblemSolvingAssistant() {
        val assistants = defaultAssistants()

        assertEquals(1, assistants.size)
        assertEquals("题目解答助手", assistants.single().name)
    }

    @Test
    fun normalize_migratesLegacyDefaultAssistantsToSingleProblemSolvingAssistant() {
        val chatSummary = AssistantPreset(
            id = "legacy-chat",
            name = "聊天记录总结助手",
            ocrPrompt = "请准确提取图片中的全部文字，按原有结构输出，不要解释。",
            textPrompt = "你是聊天记录总结助手。请提炼重点、待办、情绪倾向，并用简洁中文输出。",
            visionPrompt = "你是聊天记录总结助手。请直接阅读图片内容，提炼重点、待办、情绪倾向，并用简洁中文输出。"
        )
        val problemSolving = AssistantPreset(
            id = "legacy-problem",
            name = "题目解答助手",
            ocrPrompt = "请准确提取图片中的题目、选项、公式和注释，尽量保持原有结构，不要解释。",
            textPrompt = "你是题目解答助手。请先识别题目内容，再给出解题思路、关键知识点和答案。",
            visionPrompt = "你是题目解答助手。请直接阅读图片中的题目内容，给出解题思路、关键知识点和答案。"
        )

        val normalized = AppSettings(
            assistants = listOf(chatSummary, problemSolving),
            selectedAssistantId = problemSolving.id
        ).normalize()

        assertEquals(1, normalized.assistants.size)
        assertEquals("题目解答助手", normalized.assistants.single().name)
        assertEquals(normalized.assistants.single().id, normalized.selectedAssistantId)
    }

    @Test
    fun normalize_preservesCustomizedAssistants() {
        val customized = AssistantPreset(
            id = "customized",
            name = "聊天记录总结助手 Plus",
            ocrPrompt = "请准确提取图片中的全部文字，按原有结构输出，不要解释。",
            textPrompt = "你是聊天记录总结助手。请提炼重点、待办、情绪倾向，并用简洁中文输出。",
            visionPrompt = "你是聊天记录总结助手。请直接阅读图片内容，提炼重点、待办、情绪倾向，并用简洁中文输出。"
        )
        val problemSolving = AssistantPreset(
            id = "problem",
            name = "题目解答助手",
            ocrPrompt = "请准确提取图片中的题目、选项、公式和注释，尽量保持原有结构，不要解释。",
            textPrompt = "你是题目解答助手。请先识别题目内容，再给出解题思路、关键知识点和答案。",
            visionPrompt = "你是题目解答助手。请直接阅读图片中的题目内容，给出解题思路、关键知识点和答案。"
        )

        val normalized = AppSettings(
            assistants = listOf(customized, problemSolving),
            selectedAssistantId = problemSolving.id
        ).normalize()

        assertEquals(2, normalized.assistants.size)
        assertEquals(problemSolving.id, normalized.selectedAssistantId)
        assertNotNull(normalized.assistants.firstOrNull { it.id == customized.id })
    }

    @Test
    fun normalize_clampsAutomationValues() {
        val normalized = AppSettings(
            automation = AutomationSettings(
                autoModeTimeoutSeconds = 0,
                bubbleAppearance = BubbleAppearanceSettings(
                    bubbleDiameterDp = -1f,
                    spinnerDiameterDp = 100f,
                    letterTextSizeDp = 200f,
                    letterOpacity = -5f,
                    overallOpacity = 120f
                )
            )
        ).normalize()

        assertEquals(1, normalized.automation.autoModeTimeoutSeconds)
        assertEquals(MIN_BUBBLE_DIAMETER_DP, normalized.automation.bubbleAppearance.bubbleDiameterDp, 0f)
        assertEquals(MAX_SPINNER_DIAMETER_DP, normalized.automation.bubbleAppearance.spinnerDiameterDp, 0f)
        assertEquals(MAX_BUBBLE_LETTER_TEXT_SIZE_DP, normalized.automation.bubbleAppearance.letterTextSizeDp, 0f)
        assertEquals(0f, normalized.automation.bubbleAppearance.letterOpacity, 0f)
        assertEquals(100f, normalized.automation.bubbleAppearance.overallOpacity, 0f)
    }

    @Test
    fun normalize_repairsBlankSelectionsForExistingProvider() {
        val provider = ModelProviderConfig(
            id = "provider-1",
            name = "P1",
            chatModel = "chat-1",
            visionModel = "vision-1",
            ocrModel = "ocr-1"
        )

        val normalized = AppSettings(
            providers = listOf(provider),
            selectedProviderId = provider.id,
            textModelSelection = ModelSelection(providerId = provider.id, model = ""),
            visionModelSelection = ModelSelection(providerId = provider.id, model = ""),
            ocrModelSelection = ModelSelection(providerId = provider.id, model = "")
        ).normalize()

        assertEquals(provider.id, normalized.selectedProviderId)
        assertEquals(ModelSelection(provider.id, "chat-1"), normalized.textModelSelection)
        assertEquals(ModelSelection(provider.id, "vision-1"), normalized.visionModelSelection)
        assertEquals(ModelSelection(provider.id, "ocr-1"), normalized.ocrModelSelection)
    }

    @Test
    fun normalize_invalidSelectedProviderFallsBackToFirstAvailableProvider() {
        val provider = ModelProviderConfig(id = "provider-1", name = "P1")

        val normalized = AppSettings(
            providers = listOf(provider),
            selectedProviderId = "missing"
        ).normalize()

        assertEquals(provider.id, normalized.selectedProviderId)
    }

    @Test
    fun normalize_legacyModelMigration_appliesOnceAndStopsPinningSelectedProvider() {
        val legacyProvider = ModelProviderConfig(id = "provider-legacy", name = "Legacy", chatModel = "gpt-4o-mini")
        val otherProvider = ModelProviderConfig(id = "provider-other", name = "Other", chatModel = "other-model")
        val legacySelection = ModelSelection(providerId = legacyProvider.id, model = "legacy-model")

        // 首次归一化：旧三路文本选择搬进目标提供方 chatModel，并把当前提供方指过去。
        val migrated = AppSettings(
            providers = listOf(legacyProvider, otherProvider),
            textModelSelection = legacySelection
        ).normalize()
        assertEquals(legacyProvider.id, migrated.selectedProviderId)
        assertEquals("legacy-model", migrated.providers.first { it.id == legacyProvider.id }.chatModel)

        // 迁移完成后，用户改选其他提供方的模型：normalize 不得再把当前提供方
        // 拽回旧三路文本选择的提供方，选中的模型必须原样保留。
        val userPicked = migrated.withSingleModel(
            ModelSelection(providerId = otherProvider.id, model = "user-model")
        ).normalize()
        assertEquals(otherProvider.id, userPicked.selectedProviderId)
        assertEquals("user-model", userPicked.providers.first { it.id == otherProvider.id }.chatModel)
        assertEquals("legacy-model", userPicked.providers.first { it.id == legacyProvider.id }.chatModel)
    }

    @Test
    fun normalize_legacyModelMigration_skipsWhenTargetProviderHasUserModel() {
        val legacyProvider = ModelProviderConfig(id = "provider-legacy", name = "Legacy", chatModel = "user-model")
        val otherProvider = ModelProviderConfig(id = "provider-other", name = "Other", chatModel = "other-model")

        // 目标提供方已是用户显式填好的模型（迁移守卫放行）：不搬运、不拽回当前提供方，
        // 用户在其他提供方上的选择不受旧三路字段影响。
        val normalized = AppSettings(
            providers = listOf(legacyProvider, otherProvider),
            selectedProviderId = otherProvider.id,
            textModelSelection = ModelSelection(providerId = legacyProvider.id, model = "legacy-model")
        ).normalize()

        assertEquals(otherProvider.id, normalized.selectedProviderId)
        assertEquals("user-model", normalized.providers.first { it.id == legacyProvider.id }.chatModel)
        assertEquals("other-model", normalized.providers.first { it.id == otherProvider.id }.chatModel)
    }

    @Test
    fun normalize_legacyModelMigration_doesNotFireForRepopulatedDefaultSelection() {
        val firstProvider = ModelProviderConfig(id = "provider-first", name = "First", chatModel = "gpt-4o-mini")
        val secondProvider = ModelProviderConfig(id = "provider-second", name = "Second", chatModel = "gpt-4o")

        // 新装/无旧选择：归一化会从兜底提供方补出默认三路选择（提供方 + 其默认
        // chatModel），补出的选择不得把当前提供方钉死在兜底提供方上。
        val normalized = AppSettings(
            providers = listOf(firstProvider, secondProvider),
            selectedProviderId = secondProvider.id
        ).normalize()

        assertEquals(secondProvider.id, normalized.selectedProviderId)
        assertEquals("gpt-4o", normalized.providers.first { it.id == secondProvider.id }.chatModel)
    }

    @Test
    fun normalize_preservesLocalOcrSelectionAndAssignsDefaultModelId() {
        val normalized = AppSettings(
            ocrModelSelection = ModelSelection(providerId = LOCAL_OCR_PROVIDER_ID, model = "")
        ).normalize()

        assertEquals(LOCAL_OCR_PROVIDER_ID, normalized.ocrModelSelection.providerId)
        assertEquals(LOCAL_OCR_MODEL_ID, normalized.ocrModelSelection.model)
    }

    @Test
    fun availableProviders_returnsAllCustomProviders() {
        val first = ModelProviderConfig(id = "custom-1", name = "Custom")
        val second = ModelProviderConfig(id = "custom-2", name = "Custom 2")
        val providers = AppSettings(providers = listOf(first, second)).availableProviders()

        assertEquals(listOf(first, second), providers)
    }

    @Test
    fun processingResult_allScreenshotPaths_prefersListButFallsBackToSinglePath() {
        val withSingle = ProcessingResult(
            assistantName = "助手",
            route = ProcessingRoute.OCR_THEN_LLM,
            screenshotPath = "/tmp/a.jpg"
        )
        val withList = ProcessingResult(
            assistantName = "助手",
            route = ProcessingRoute.OCR_THEN_LLM,
            screenshotPath = "/tmp/a.jpg",
            screenshotPaths = listOf("/tmp/b.jpg", "/tmp/c.jpg")
        )

        assertEquals(listOf("/tmp/a.jpg"), withSingle.allScreenshotPaths)
        assertEquals(listOf("/tmp/b.jpg", "/tmp/c.jpg"), withList.allScreenshotPaths)
    }

    @Test
    fun assistantPreviewPrompt_prefersTextThenVisionThenOcr() {
        val withText = AssistantPreset(
            name = "A",
            ocrPrompt = "ocr",
            textPrompt = "text",
            visionPrompt = "vision"
        )
        val withVision = AssistantPreset(
            name = "B",
            ocrPrompt = "ocr",
            textPrompt = "",
            visionPrompt = "vision"
        )
        val withOcr = AssistantPreset(
            name = "C",
            ocrPrompt = "ocr",
            textPrompt = "",
            visionPrompt = ""
        )

        assertEquals("text", withText.previewPrompt())
        assertEquals("vision", withVision.previewPrompt())
        assertEquals("ocr", withOcr.previewPrompt())
    }

    @Test
    fun requestPreviewUrl_usesProviderSpecificSuffixAndTrimsTrailingSlash() {
        val openAi = ModelProviderConfig(
            kind = com.quizo.ai.core.llm.ProviderKind.OPENAI_COMPATIBLE,
            baseUrl = "https://example.com/v1/"
        )
        val google = ModelProviderConfig(
            kind = com.quizo.ai.core.llm.ProviderKind.GOOGLE,
            baseUrl = "https://googleapis.com/v1beta/"
        )

        assertEquals("https://example.com/v1/chat/completions", openAi.requestPreviewUrl())
        assertEquals("https://googleapis.com/v1beta/models", google.requestPreviewUrl())
    }

    @Test
    fun modelSelectionHelpers_coverLocalOcrAndRemoteProviders() {
        val provider = ModelProviderConfig(id = "provider-1", name = "P1", chatModel = "chat-remote")
        val remoteSettings = AppSettings(
            providers = listOf(provider),
            ocrModelSelection = ModelSelection(providerId = provider.id, model = "ocr-remote")
        )
        val localSettings = AppSettings(
            providers = listOf(provider),
            localOcr = LocalOcrSettings(displayName = "本地 OCR"),
            ocrModelSelection = ModelSelection(providerId = LOCAL_OCR_PROVIDER_ID, model = "")
        )

        assertEquals(false, remoteSettings.ocrModelSelection.isLocalOcrSelection())
        assertEquals(null, remoteSettings.resolveModelProvider(ModelPurpose.OCR))
        assertEquals("ML Kit 中文 OCR", remoteSettings.resolveModelName(ModelPurpose.OCR))
        assertEquals(provider.id, remoteSettings.resolveModelProvider(ModelPurpose.TEXT)?.id)
        assertEquals("chat-remote", remoteSettings.resolveModelName(ModelPurpose.TEXT))

        assertEquals(true, localSettings.ocrModelSelection.isLocalOcrSelection())
        assertEquals(null, localSettings.resolveModelProvider(ModelPurpose.OCR))
        assertEquals("本地 OCR", localSettings.resolveModelName(ModelPurpose.OCR))
    }
}
