package com.quizo.ai.feature.history.presentation

import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.data.HistoryCommandResult
import com.quizo.ai.core.data.HistoryMarkerColor
import com.quizo.ai.core.data.QuestionCardArtifact
import com.quizo.ai.core.data.ModelSelection
import com.quizo.ai.core.data.ModelPurpose
import com.quizo.ai.core.data.SettingsRepository
import com.quizo.ai.core.data.currentModelSelection
import com.quizo.ai.core.model.ProcessingResult
import com.quizo.ai.core.model.QuotedFragment
import com.quizo.ai.core.model.ProcessingRoute
import com.quizo.ai.solve.application.SolveOperations
import com.quizo.ai.feature.history.application.QuestionCardExporter
import com.quizo.ai.solve.application.SolveHistoryState
import com.quizo.ai.solve.model.WorkflowTaskKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface HistoryDetailOperation {
    data object Idle : HistoryDetailOperation
    data class RegeneratingInitialAnswer(val answerVersionIndex: Int?) : HistoryDetailOperation
    data class SendingFollowUp(val activeTurnId: String?) : HistoryDetailOperation
}

data class HistoryDetailUiState(
    val result: ProcessingResult,
    val operation: HistoryDetailOperation,
    val conversationModelPurpose: ModelPurpose,
    val conversationModelSelection: ModelSelection,
    val conversationModelLabel: String
)

internal class HistoryWorkflowController(
    private val scope: CoroutineScope,
    private val settings: StateFlow<AppSettings>,
    private val solveOperations: SolveOperations,
    private val settingsRepository: SettingsRepository,
    private val questionCardExporter: QuestionCardExporter? = null
) {
    private val _conversationModelSelections = MutableStateFlow<Map<String, ModelSelection>>(emptyMap())
    private val historyState = solveOperations.observeHistory(settings.map { it.history })
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = com.quizo.ai.solve.application.SolveHistoryState(
                results = emptyList(),
                activeTasks = emptyMap()
            )
        )

    val historyDetailStates: StateFlow<Map<String, HistoryDetailUiState>> = combine(
        historyState,
        _conversationModelSelections,
        settings
    ) { state, modelOverrides, currentSettings ->
        buildHistoryDetailStates(state, modelOverrides, currentSettings)
    }
        .stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyMap()
        )

    val mergedHistory: StateFlow<List<ProcessingResult>> = historyState
        .map { it.results }
        .stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    fun clearHistory() {
        _conversationModelSelections.value = emptyMap()
        questionCardExporter?.deleteAllArtifacts()
        scope.launch {
            solveOperations.clearHistory()
        }
    }

    fun deleteHistoryItem(resultId: String) {
        _conversationModelSelections.value = _conversationModelSelections.value - resultId
        questionCardExporter?.deleteArtifacts(resultId)
        scope.launch {
            solveOperations.removeHistoryResult(resultId)
        }
    }

    fun regenerateHistoryResult(resultId: String) {
        scope.launch {
            solveOperations.regenerate(settings.value, resultId)
        }
    }

    fun sendHistoryFollowUp(resultId: String, prompt: String, quotedFragments: List<QuotedFragment> = emptyList()) {
        scope.launch {
            solveOperations.continueConversation(
                settings = settings.value,
                historyId = resultId,
                prompt = prompt,
                quotedFragments = quotedFragments,
                modelSelection = _conversationModelSelections.value[resultId]
            )
        }
    }

    fun retryLatestHistoryFollowUp(resultId: String) {
        scope.launch {
            solveOperations.retryLatestConversation(
                settings = settings.value,
                historyId = resultId,
                modelSelection = _conversationModelSelections.value[resultId]
            )
        }
    }

    fun selectConversationModel(resultId: String, selection: ModelSelection) {
        _conversationModelSelections.value = _conversationModelSelections.value + (resultId to selection)
    }

    fun createGroup(name: String, onResult: (HistoryCommandResult) -> Unit = {}) {
        scope.launch { onResult(settingsRepository.createHistoryGroup(name)) }
    }

    fun renameGroup(id: String, name: String, onResult: (HistoryCommandResult) -> Unit = {}) {
        scope.launch { onResult(settingsRepository.renameHistoryGroup(id, name)) }
    }

    fun deleteGroup(id: String, onResult: (HistoryCommandResult) -> Unit = {}) {
        scope.launch { onResult(settingsRepository.deleteHistoryGroup(id)) }
    }

    fun setGroups(recordIds: Set<String>, groupIds: Set<String>, onResult: (HistoryCommandResult) -> Unit = {}) {
        scope.launch { onResult(settingsRepository.setHistoryGroups(recordIds, groupIds)) }
    }

    fun setMarkerColor(recordIds: Set<String>, color: HistoryMarkerColor?, onResult: (HistoryCommandResult) -> Unit = {}) {
        scope.launch { onResult(settingsRepository.setHistoryMarkerColor(recordIds, color)) }
    }

    fun createQuestionCard(resultId: String, onComplete: (QuestionCardArtifact?) -> Unit = {}) {
        val exporter = questionCardExporter ?: return
        scope.launch {
            val result = settings.value.history.firstOrNull { it.id == resultId } ?: return@launch onComplete(null)
            onComplete(exporter.export(result).getOrNull())
        }
    }
}

internal fun buildHistoryDetailStates(
    state: SolveHistoryState,
    modelOverrides: Map<String, ModelSelection>,
    settings: AppSettings
): Map<String, HistoryDetailUiState> {
    return state.results.associate { result ->
        val purpose = when (result.route) {
            ProcessingRoute.OCR_THEN_LLM -> ModelPurpose.TEXT
            // 已下线的 AUDIO_AND_SCREEN 只可能来自旧历史记录，按多模态对话模型处理
            else -> ModelPurpose.VISION
        }
        val selection = modelOverrides[result.id] ?: settings.currentModelSelection()
        val operation = when (val task = state.activeTasks[result.id]) {
            null -> HistoryDetailOperation.Idle
            else -> when (task.kind) {
                WorkflowTaskKind.REGENERATE_ANSWER ->
                    HistoryDetailOperation.RegeneratingInitialAnswer(task.answerVersionIndex)
                WorkflowTaskKind.CONVERSATION ->
                    HistoryDetailOperation.SendingFollowUp(task.conversationTurnId)
                else -> HistoryDetailOperation.Idle
            }
        }
        result.id to HistoryDetailUiState(
            result = result,
            operation = operation,
            conversationModelPurpose = purpose,
            conversationModelSelection = selection,
            conversationModelLabel = selection.model.takeIf(String::isNotBlank)
                ?: when (purpose) {
                    ModelPurpose.TEXT -> "选择文本模型"
                    ModelPurpose.VISION -> "选择多模态模型"
                    ModelPurpose.OCR -> "选择模型"
                }
        )
    }
}
