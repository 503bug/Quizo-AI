package com.quizo.ai.feature.history.presentation

import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.data.ModelPurpose
import com.quizo.ai.core.data.ModelSelection
import com.quizo.ai.core.model.ProcessingResult
import com.quizo.ai.core.model.ProcessingRoute
import com.quizo.ai.solve.application.ActiveSolveTask
import com.quizo.ai.solve.application.SolveHistoryState
import com.quizo.ai.solve.model.WorkflowTaskKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryWorkflowControllerTest {

    @Test
    fun detailState_projectsResultOperationAndConversationModelAtomically() {
        val result = ProcessingResult(
            id = "history-1",
            assistantName = "assistant",
            route = ProcessingRoute.OCR_THEN_LLM
        )
        val override = ModelSelection("provider", "conversation-model")
        val state = SolveHistoryState(
            results = listOf(result),
            activeTasks = mapOf(
                result.id to ActiveSolveTask(
                    taskId = "conversation-task",
                    historyId = result.id,
                    kind = WorkflowTaskKind.CONVERSATION,
                    answerVersionIndex = null,
                    conversationTurnId = "turn-1"
                )
            )
        )

        val detail = buildHistoryDetailStates(
            state = state,
            modelOverrides = mapOf(result.id to override),
            settings = AppSettings()
        ).getValue(result.id)

        assertEquals(result, detail.result)
        assertEquals(ModelPurpose.TEXT, detail.conversationModelPurpose)
        assertEquals(override, detail.conversationModelSelection)
        assertEquals("conversation-model", detail.conversationModelLabel)
        assertTrue(detail.operation is HistoryDetailOperation.SendingFollowUp)
        assertEquals(
            "turn-1",
            (detail.operation as HistoryDetailOperation.SendingFollowUp).activeTurnId
        )
    }

    @Test
    fun detailState_withoutOverride_fallsBackToCurrentSingleModel() {
        // 无逐条覆盖时，下方显示的应是单模型制当前模型（提供方 chatModel），
        // 而不是旧三路选择里残留的 gpt-4o-mini / gpt-4o。
        val provider = ModelProviderConfig(
            name = "crowllm",
            baseUrl = "https://crowllm.com/v1",
            chatModel = "nemotron-3.5-super-vl:free"
        )
        val result = ProcessingResult(
            id = "history-2",
            assistantName = "assistant",
            route = ProcessingRoute.MULTIMODAL_DIRECT
        )
        val detail = buildHistoryDetailStates(
            state = SolveHistoryState(results = listOf(result), activeTasks = emptyMap()),
            modelOverrides = emptyMap(),
            settings = AppSettings(
                providers = listOf(provider),
                selectedProviderId = provider.id
            )
        ).getValue(result.id)

        assertEquals(ModelPurpose.VISION, detail.conversationModelPurpose)
        assertEquals(
            ModelSelection(provider.id, "nemotron-3.5-super-vl:free"),
            detail.conversationModelSelection
        )
        assertEquals("nemotron-3.5-super-vl:free", detail.conversationModelLabel)
    }
}
