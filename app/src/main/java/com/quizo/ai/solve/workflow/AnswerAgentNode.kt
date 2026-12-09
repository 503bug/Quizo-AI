package com.quizo.ai.solve.workflow

import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.model.ProcessingRoute
import com.quizo.ai.core.debug.AppDebugLogStore
import com.quizo.ai.core.network.UnifiedLLMClient
import com.quizo.ai.solve.workflow.NodeResult
import com.quizo.ai.solve.workflow.WorkflowContext
import com.quizo.ai.solve.workflow.WorkflowNode
import `fun`.kirari.llm.core.LlmEvent

internal class AnswerAgentNode(
    private val unifiedClient: UnifiedLLMClient,
    private val onAnswerDelta: suspend (String) -> Unit
) : WorkflowNode<AnswerNodeInput, AnswerNodeOutput> {
    override val id: String = "answer_agent"

    override suspend fun run(input: AnswerNodeInput, ctx: WorkflowContext): NodeResult<AnswerNodeOutput> {
        val models = input.models
        val provider = when (models.route) {
            ProcessingRoute.OCR_THEN_LLM -> requireNotNull(models.textProvider)
            // 视觉路线（含已下线、仅旧历史可能残留的 AUDIO_AND_SCREEN）
            else -> requireNotNull(models.visionProvider)
        }
        val model = when (models.route) {
            ProcessingRoute.OCR_THEN_LLM -> models.textModel
            else -> models.visionModel
        }
        val assistantPrompt = when (models.route) {
            ProcessingRoute.OCR_THEN_LLM -> assistantPromptWithCopyMarker(models.assistant.textPrompt)
            else -> assistantPromptWithCopyMarker(models.assistant.visionPrompt)
        }
        val basePrompt = when {
            else -> "请直接基于图片内容完成任务。"
        }
        val imagesBase64 = if (input.ocrOutput == null) {
            input.capturedImages.bitmaps.map { it.toBase64Jpeg() }
        } else {
            emptyList()
        }
        // 文档知识库：召回的资料放在用户提示词最前面，优先依据资料作答。
        val documentContext = input.documentContext?.trim().orEmpty()
        val userPrompt = if (documentContext.isNotBlank()) {
            "以下是与本题相关的资料内容（来自用户上传的文档），请优先依据这些资料作答；" +
                "资料中没有的内容再按你的知识回答：\n$documentContext\n\n$basePrompt"
        } else {
            basePrompt
        }
        // 联网搜索已下架：作答固定单次流式直出，不再走工具循环。
        val answer = collectTextStream(
            provider = provider,
            model = model,
            systemPrompt = assistantPrompt,
            userPrompt = userPrompt,
            imagesBase64 = imagesBase64,
            firstDeltaTimeoutMillis = models.firstDeltaTimeoutMillis,
            trustAllHttpsCertificates = models.trustAllHttpsCertificates,
            onDelta = onAnswerDelta
        )
        AppDebugLogStore.i("QuizoAnswerNode", "answer complete length=${answer.length}")
        return NodeResult(
            output = AnswerNodeOutput(
                answer = answer,
                messageTraceSummary = "single_pass"
            ),
            checkpointSummary = "answer ${answer.length} chars"
        )
    }

    private suspend fun collectTextStream(
        provider: ModelProviderConfig,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        imagesBase64: List<String>,
        firstDeltaTimeoutMillis: Long,
        trustAllHttpsCertificates: Boolean,
        onDelta: suspend (String) -> Unit
    ): String {
        val text = StringBuilder()
        unifiedClient.stream(
            provider = provider,
            model = model,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            imagesBase64 = imagesBase64,
            firstDeltaTimeoutMillis = firstDeltaTimeoutMillis,
            trustAllHttpsCertificates = trustAllHttpsCertificates
        ).collect { event ->
            when (event) {
                is LlmEvent.TextDelta -> {
                    text.append(event.text)
                    onDelta(event.text)
                }
                is LlmEvent.Done -> {}
                else -> {}
            }
        }
        return text.toString()
    }
}
