package com.quizo.ai.solve.runtime

import android.content.Context
import com.quizo.ai.core.data.SettingsRepository
import com.quizo.ai.core.data.availableProviders
import com.quizo.ai.core.data.document.DocumentRepository
import com.quizo.ai.core.data.questionbank.QuestionBankRepository
import com.quizo.ai.platform.capture.ocr.LocalOcrManager
import com.quizo.ai.core.network.UnifiedLLMClient
import com.quizo.ai.solve.workflow.ProcessingPipeline
import com.quizo.ai.solve.workflow.ConversationWorkflow
import com.quizo.ai.solve.workflow.QuizoWorkflowFactory
import com.quizo.ai.solve.application.SolveOperations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal class WorkflowContainer(
    appContext: Context,
    settingsRepository: SettingsRepository,
    unifiedLLMClient: UnifiedLLMClient,
    localOcrManager: LocalOcrManager,
    questionBankRepository: QuestionBankRepository? = null,
    documentRepository: DocumentRepository? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val historyRepository = SettingsWorkflowHistoryRepository(settingsRepository)
    private val pipeline = ProcessingPipeline()
    private val workflowFactory = QuizoWorkflowFactory(
        appContext = appContext,
        unifiedClient = unifiedLLMClient,
        localOcrManager = localOcrManager,
        pipeline = pipeline,
        questionBankRepository = questionBankRepository,
        questionBankEnabledProvider = { settingsRepository.read().questionBankEnabled },
        verificationEnabledProvider = { settingsRepository.read().verificationEnabled },
        verificationAiModelsProvider = { settingsRepository.read().verificationAiModels },
        providersProvider = { settingsRepository.read().availableProviders() },
        documentRepository = documentRepository
    )
    private val conversationWorkflow = ConversationWorkflow(
        unifiedClient = unifiedLLMClient,
        pipeline = pipeline
    )
    private val resultStore = WorkflowResultStore(
        repository = historyRepository,
        scope = scope
    )
    private val titleSummaryService = TitleSummaryService(
        repository = historyRepository,
        client = unifiedLLMClient
    )
    private val taskRegistry = WorkflowTaskRegistry()
    private val taskManager = WorkflowTaskManager(
        repository = historyRepository,
        resultStore = resultStore,
        taskRegistry = taskRegistry,
        workflowFactory = workflowFactory,
        conversationWorkflow = conversationWorkflow,
        titleSummaryService = titleSummaryService,
        scope = scope
    )
    private val interruptedTaskReconciliation = scope.launch {
        taskManager.reconcileInterruptedTasks()
    }
    val operations = SolveOperations(
        pipeline = pipeline,
        taskManager = taskManager
    )
}
