package com.quizo.ai.app.navigation

import com.quizo.ai.feature.settings.presentation.ConnectionTestManager
import com.quizo.ai.feature.settings.presentation.DocumentKnowledgeController
import com.quizo.ai.feature.settings.presentation.QuestionBankController
import com.quizo.ai.core.data.document.DocumentEntry
import com.quizo.ai.core.data.document.DocumentStats
import com.quizo.ai.core.data.questionbank.QuestionBankStats
import com.quizo.ai.feature.settings.presentation.ModelDetectionState
import com.quizo.ai.feature.settings.presentation.ModelTestState
import com.quizo.ai.feature.settings.presentation.ProviderRuntimeController
import com.quizo.ai.feature.settings.presentation.SettingsEditorController
import com.quizo.ai.feature.settings.presentation.AppUpdateController
import com.quizo.ai.feature.settings.presentation.AppUpdateUiState

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quizo.ai.app.QuizoApplication
import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.data.HistoryCommandResult
import com.quizo.ai.core.data.HistoryMarkerColor
import com.quizo.ai.core.data.ImportedProviderConfig
import com.quizo.ai.core.model.QuotedFragment
import com.quizo.ai.core.data.QuestionCardArtifact
import com.quizo.ai.core.data.normalizeProviderBaseUrl
import com.quizo.ai.feature.settings.presentation.ProviderImportOutcome
import com.quizo.ai.core.data.AssistantPreset
import com.quizo.ai.core.data.AutomationSettings
import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.data.ProviderPreset
import com.quizo.ai.core.data.ModelSelection
import com.quizo.ai.core.model.ProcessingResult
import com.quizo.ai.core.model.ProcessingRoute
import com.quizo.ai.core.data.ScreenCaptureMethod
import com.quizo.ai.core.data.SettingsRepository
import com.quizo.ai.core.debug.AppDebugLogStore
import `fun`.kirari.llm.core.RemoteModelOption
import com.quizo.ai.platform.capture.ocr.LocalOcrManager
import com.quizo.ai.feature.history.presentation.HistoryWorkflowController
import com.quizo.ai.feature.history.application.QuestionCardExporter
import com.quizo.ai.feature.history.presentation.HistoryDetailUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as QuizoApplication).container
    private val repository: SettingsRepository = container.settingsRepository
    private val localOcrManager: LocalOcrManager = container.localOcrManager
    val settings: StateFlow<AppSettings> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )
    private val historyWorkflowController = HistoryWorkflowController(
        scope = viewModelScope,
        settings = settings,
        solveOperations = container.workflow.operations,
        settingsRepository = repository,
        questionCardExporter = QuestionCardExporter(application, repository)
    )
    val historyDetailStates: StateFlow<Map<String, HistoryDetailUiState>> =
        historyWorkflowController.historyDetailStates
    val mergedHistory: StateFlow<List<ProcessingResult>> =
        historyWorkflowController.mergedHistory
    private val providerRuntimeController = ProviderRuntimeController(
        scope = viewModelScope,
        settings = settings,
        providerModelsApi = container.providerModelsApi,
        unifiedLLMClient = container.unifiedLLMClient
    )
    val connectionTestManager: ConnectionTestManager =
        providerRuntimeController.connectionTestManager
    val detectedModels: StateFlow<Map<String, List<RemoteModelOption>>> =
        providerRuntimeController.detectedModels
    val modelDetectionStates: StateFlow<Map<String, ModelDetectionState>> =
        providerRuntimeController.detectionStates
    val modelTestStates: StateFlow<Map<Pair<String, String>, ModelTestState>> =
        providerRuntimeController.modelTestStates
    private val settingsEditorController = SettingsEditorController(
        scope = viewModelScope,
        repository = repository
    )
    private val appUpdateController = AppUpdateController(
        scope = viewModelScope,
        appUpdateApi = container.appUpdateApi
    )
    val appUpdateState: StateFlow<AppUpdateUiState> = appUpdateController.state

    // 本地题库（Excel 导入 / 模板导出 / 清空 / 统计）。
    private val questionBankController = QuestionBankController(
        scope = viewModelScope,
        appContext = application,
        repository = container.questionBankRepository
    )
    val questionBankStats: StateFlow<QuestionBankStats> = questionBankController.stats
    val questionBankMessage: StateFlow<String?> = questionBankController.lastMessage

    fun setQuestionBankEnabled(enabled: Boolean) {
        settingsEditorController.setQuestionBankEnabled(enabled)
    }

    fun setVerificationEnabled(enabled: Boolean) {
        settingsEditorController.setVerificationEnabled(enabled)
    }

    fun setVerificationAiModels(models: List<ModelSelection>) {
        settingsEditorController.setVerificationAiModels(models)
    }

    fun addFavoriteModel(providerId: String, modelId: String) {
        settingsEditorController.addFavoriteModel(providerId, modelId)
    }

    fun importQuestionBank(uri: Uri, replace: Boolean) {
        questionBankController.importExcel(uri, replace)
    }

    fun exportQuestionBankTemplate(uri: Uri) {
        questionBankController.exportTemplate(uri)
    }

    /**
     * 系统文件选择器打不开时的兜底：把模板写到缓存目录，
     * 用系统分享面板发出（微信/QQ/保存到文件都行）。
     */
    fun shareQuestionBankTemplate() {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                questionBankController.exportTemplateToCache()
            } ?: return@launch
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            getApplication<Application>().startActivity(
                Intent.createChooser(intent, "分享题库模板")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun noteQuestionBankExportCancelled() {
        questionBankController.noteExportTemplateCancelled()
    }

    fun clearQuestionBank() {
        questionBankController.clear()
    }

    fun consumeQuestionBankMessage() {
        questionBankController.consumeMessage()
    }

    // 文档知识库（手册、规范等文档上传 / 删除 / 统计）。
    private val documentKnowledgeController = DocumentKnowledgeController(
        scope = viewModelScope,
        appContext = application,
        repository = container.documentRepository
    )
    val documentKnowledgeDocuments: StateFlow<List<DocumentEntry>> =
        documentKnowledgeController.documents
    val documentKnowledgeStats: StateFlow<DocumentStats> = documentKnowledgeController.stats
    val documentKnowledgeMessage: StateFlow<String?> = documentKnowledgeController.lastMessage

    fun importDocumentKnowledge(uri: Uri) {
        documentKnowledgeController.importDocument(uri)
    }

    fun deleteDocumentKnowledge(id: String) {
        documentKnowledgeController.deleteDocument(id)
    }

    fun clearDocumentKnowledge() {
        documentKnowledgeController.clear()
    }

    fun consumeDocumentKnowledgeMessage() {
        documentKnowledgeController.consumeMessage()
    }

    init {
        syncLocalOcrInstallation()
        appUpdateController.checkOnceSilently()
    }

    fun updateProvider(provider: ModelProviderConfig) {
        settingsEditorController.updateProvider(provider)
    }

    fun addProvider(preset: ProviderPreset = ProviderPreset.CUSTOM) {
        settingsEditorController.addProvider(preset)
    }

    fun importProvider(imported: ImportedProviderConfig): ProviderImportOutcome {
        val normalizedBaseUrl = normalizeProviderBaseUrl(imported.baseUrl)
        val existing = settings.value.providers.firstOrNull {
            normalizeProviderBaseUrl(it.baseUrl).equals(normalizedBaseUrl, ignoreCase = true)
        }
        return settingsEditorController.importProvider(imported, existing)
    }

    fun selectProvider(providerId: String) {
        settingsEditorController.selectProvider(providerId)
    }

    fun deleteProvider(providerId: String) {
        settingsEditorController.deleteProvider(providerId)
    }

    fun updateAssistant(assistant: AssistantPreset) {
        settingsEditorController.updateAssistant(assistant)
    }

    fun addAssistant() {
        settingsEditorController.addAssistant()
    }

    fun selectAssistant(assistantId: String) = settingsEditorController.selectAssistant(assistantId)

    fun deleteAssistant(assistantId: String) {
        settingsEditorController.deleteAssistant(assistantId)
    }

    fun setRoute(route: ProcessingRoute) {
        settingsEditorController.setRoute(route)
    }

    fun setScreenCaptureMethod(method: ScreenCaptureMethod) {
        settingsEditorController.setScreenCaptureMethod(method)
    }

    /** 单模型制写入入口（设置页 / 弹窗的模型选择统一走这里）。 */
    fun updateModelSelection(selection: ModelSelection) =
        settingsEditorController.updateModelSelection(selection)

    fun syncLocalOcrInstallation() {
        viewModelScope.launch {
            AppDebugLogStore.i("LocalOcrUi", "syncLocalOcrInstallation start")
            val status = withContext(Dispatchers.IO) { localOcrManager.installationStatus() }
            AppDebugLogStore.i("LocalOcrUi", "syncLocalOcrInstallation done installed=${status.installed}")
            repository.update { current ->
                current.copy(
                    localOcr = current.localOcr.copy(
                        installed = status.installed,
                        lastMessage = if (status.installed) "本地 ML Kit 已内置，可直接使用" else "本地 ML Kit 当前不可用"
                    )
                )
            }
        }
    }

    fun updateModelSelectionWithFavorite(
        selection: ModelSelection,
        favoriteModel: Boolean = false
    ) = settingsEditorController.updateModelSelectionWithFavorite(selection, favoriteModel)

    fun toggleFavoriteModel(providerId: String, modelId: String) =
        settingsEditorController.toggleFavoriteModel(providerId, modelId)

    fun selectHistoryConversationModel(
        resultId: String,
        selection: ModelSelection,
        addToFavorites: Boolean = false
    ) {
        historyWorkflowController.selectConversationModel(resultId, selection)
        if (addToFavorites) {
            selection.providerId?.let { providerId ->
                settingsEditorController.addFavoriteModel(providerId, selection.model)
            }
        }
    }

    fun removeFavoriteModel(providerId: String, modelId: String) =
        settingsEditorController.removeFavoriteModel(providerId, modelId)

    fun updateAutomationSettings(transform: (AutomationSettings) -> AutomationSettings) {
        settingsEditorController.updateAutomationSettings(transform)
    }

    fun setTrustAllHttpsCertificates(enabled: Boolean) {
        settingsEditorController.setTrustAllHttpsCertificates(enabled)
    }

    fun clearHistory() {
        historyWorkflowController.clearHistory()
    }

    fun deleteHistoryItem(resultId: String) {
        historyWorkflowController.deleteHistoryItem(resultId)
    }

    fun regenerateHistoryResult(resultId: String) {
        historyWorkflowController.regenerateHistoryResult(resultId)
    }

    fun sendHistoryFollowUp(resultId: String, prompt: String, quotedFragments: List<QuotedFragment> = emptyList()) {
        historyWorkflowController.sendHistoryFollowUp(resultId, prompt, quotedFragments)
    }

    fun retryLatestHistoryFollowUp(resultId: String) {
        historyWorkflowController.retryLatestHistoryFollowUp(resultId)
    }

    fun createHistoryGroup(name: String, onResult: (HistoryCommandResult) -> Unit = {}) =
        historyWorkflowController.createGroup(name, onResult)

    fun renameHistoryGroup(id: String, name: String, onResult: (HistoryCommandResult) -> Unit = {}) =
        historyWorkflowController.renameGroup(id, name, onResult)

    fun deleteHistoryGroup(id: String, onResult: (HistoryCommandResult) -> Unit = {}) =
        historyWorkflowController.deleteGroup(id, onResult)

    fun setHistoryGroups(recordIds: Set<String>, groupIds: Set<String>, onResult: (HistoryCommandResult) -> Unit = {}) =
        historyWorkflowController.setGroups(recordIds, groupIds, onResult)

    fun setHistoryMarkerColor(recordIds: Set<String>, color: HistoryMarkerColor?, onResult: (HistoryCommandResult) -> Unit = {}) =
        historyWorkflowController.setMarkerColor(recordIds, color, onResult)

    fun createQuestionCard(resultId: String, onComplete: (QuestionCardArtifact?) -> Unit = {}) =
        historyWorkflowController.createQuestionCard(resultId, onComplete)

    fun testProviderConnection(provider: ModelProviderConfig) {
        providerRuntimeController.testProviderConnection(provider)
    }

    fun testVerificationModel(provider: ModelProviderConfig, model: String) {
        providerRuntimeController.testVerificationModel(provider, model)
    }

    fun resetConnectionTest(providerId: String) {
        providerRuntimeController.resetConnectionTest(providerId)
    }

    fun detectProviderModels(provider: ModelProviderConfig) {
        providerRuntimeController.detectProviderModels(provider)
    }

    fun resetModelDetection(providerId: String) {
        providerRuntimeController.resetModelDetection(providerId)
    }

    fun clearDebugLogs() {
        AppDebugLogStore.clear()
    }

    fun showUpdateDialog() {
        appUpdateController.showDialog()
    }

    fun dismissUpdateDialog() {
        appUpdateController.dismissDialog()
    }
}
