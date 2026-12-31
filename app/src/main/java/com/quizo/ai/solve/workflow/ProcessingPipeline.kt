package com.quizo.ai.solve.workflow

import com.quizo.ai.BuildConfig
import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.data.AssistantPreset
import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.data.currentModelName
import com.quizo.ai.core.data.currentProvider
import com.quizo.ai.core.model.ProcessingRoute

internal class ProcessingPipeline {
    data class ResolvedModels(
        val assistant: AssistantPreset,
        /** OCR 专用：full 版恒为 null（本地 ML Kit），lite 版为当前提供方（API 视觉识别）。 */
        val ocrProvider: ModelProviderConfig?,
        val ocrModel: String,
        /** 当前提供方与当前模型，文本 / 多模态共用。 */
        val provider: ModelProviderConfig?,
        val model: String,
        val firstDeltaTimeoutMillis: Long,
        val route: ProcessingRoute,
        val usingLocalOcr: Boolean,
        val trustAllHttpsCertificates: Boolean
    )

    fun resolveModels(settings: AppSettings): ResolvedModels {
        val assistant = settings.assistants.firstOrNull { it.id == settings.selectedAssistantId }
            ?: error("请先配置助手")
        // OCR 按版本区分：full 版恒本地（provider null、模型名为本地 ML Kit 显示名）；
        // lite 版走当前主模型的 API 视觉识别。
        val useLocalOcr = BuildConfig.HAS_MLKIT
        return ResolvedModels(
            assistant = assistant,
            ocrProvider = if (useLocalOcr) null else settings.currentProvider(),
            ocrModel = if (useLocalOcr) settings.localOcr.displayName else settings.currentModelName(),
            provider = settings.currentProvider(),
            model = settings.currentModelName(),
            firstDeltaTimeoutMillis = settings.automation.autoModeTimeoutSeconds.coerceAtLeast(1) * 1000L,
            route = settings.processingRoute,
            usingLocalOcr = useLocalOcr,
            trustAllHttpsCertificates = settings.trustAllHttpsCertificates
        )
    }

    fun buildModelSummary(model: String, providerName: String?): String {
        val trimmedModel = model.trim()
        val trimmedProvider = providerName?.trim().orEmpty()
        if (trimmedModel.isBlank()) return ""
        return if (trimmedProvider.isBlank()) trimmedModel else "$trimmedModel（$trimmedProvider）"
    }

    fun validateModels(models: ResolvedModels) {
        if (models.provider == null || models.model.isBlank()) {
            error("请先在模型设置中配置模型")
        }
    }
}
