package com.quizo.ai.solve.workflow

import com.quizo.ai.BuildConfig
import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.data.AssistantPreset
import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.data.ModelPurpose
import com.quizo.ai.core.model.ProcessingRoute
import com.quizo.ai.core.data.resolveModelName
import com.quizo.ai.core.data.resolveModelProvider

internal class ProcessingPipeline {
    data class ResolvedModels(
        val assistant: AssistantPreset,
        val ocrProvider: ModelProviderConfig?,
        val ocrModel: String,
        val textProvider: ModelProviderConfig?,
        val textModel: String,
        val visionProvider: ModelProviderConfig?,
        val visionModel: String,
        val firstDeltaTimeoutMillis: Long,
        val route: ProcessingRoute,
        val usingLocalOcr: Boolean,
        val trustAllHttpsCertificates: Boolean
    )

    fun resolveModels(settings: AppSettings): ResolvedModels {
        val assistant = settings.assistants.firstOrNull { it.id == settings.selectedAssistantId }
            ?: error("请先配置助手")
        // 单模型制：三路按新 resolve 语义取值——文本/多模态共用当前提供方与其
        // chatModel；OCR 按版本区分：full 版恒本地（provider null、模型名为本地
        // ML Kit 显示名，解析结果与 FIX41 前逐值一致）；lite 版走当前主模型的
        // API 视觉识别（provider/模型名与 TEXT 同值，OcrNode 内按 usingLocalOcr
        // 为 false 走现成 API 分支）。
        val useLocalOcr = BuildConfig.HAS_MLKIT
        return ResolvedModels(
            assistant = assistant,
            ocrProvider = if (useLocalOcr) settings.resolveModelProvider(ModelPurpose.OCR)
                          else settings.resolveModelProvider(ModelPurpose.TEXT),
            ocrModel = if (useLocalOcr) settings.resolveModelName(ModelPurpose.OCR)
                       else settings.resolveModelName(ModelPurpose.TEXT),
            textProvider = settings.resolveModelProvider(ModelPurpose.TEXT),
            textModel = settings.resolveModelName(ModelPurpose.TEXT),
            visionProvider = settings.resolveModelProvider(ModelPurpose.VISION),
            visionModel = settings.resolveModelName(ModelPurpose.VISION),
            firstDeltaTimeoutMillis = settings.automation.autoModeTimeoutSeconds.coerceAtLeast(1) * 1000L,
            route = settings.processingRoute,
            // OCR 按版本区分：full 固定走本地 ML Kit，不走提供方；lite 走当前
            // 主模型的 API 视觉识别。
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

    fun validateOcrThenLlmModels(models: ResolvedModels) {
        // OCR 固定本地 ML Kit，不再要求配置 OCR 模型；只校验当前模型
        // （提供方/模型未配置时报错，文案随单模型制微调为“配置模型”）。
        if (models.textProvider == null || models.textModel.isBlank()) {
            error("请先在模型设置中配置模型")
        }
    }

    fun validateVisionModels(models: ResolvedModels) {
        if (models.visionProvider == null || models.visionModel.isBlank()) {
            error("请先在模型设置中配置多模态模型")
        }
    }
}
