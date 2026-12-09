package com.quizo.ai.app.navigation


import com.quizo.ai.feature.settings.ui.assistant.AssistantDetailScreen
import com.quizo.ai.feature.settings.ui.assistant.AssistantSettingsScreen
import com.quizo.ai.feature.settings.ui.automation.StaticVibrationSettingsScreen
import com.quizo.ai.feature.settings.ui.debug.DebugLogScreen
import com.quizo.ai.feature.home.ui.QuizoHomeScreen
import com.quizo.ai.feature.home.ui.MainShellScreen
import com.quizo.ai.feature.home.ui.Screen
import com.quizo.ai.feature.settings.ui.model.ModelSelectionDialogState
import com.quizo.ai.feature.settings.ui.model.ModelSelectionDialogs
import com.quizo.ai.feature.settings.ui.model.ModelSettingsScreen
import com.quizo.ai.feature.settings.presentation.ConnectionTestState
import com.quizo.ai.feature.settings.presentation.ModelDetectionState
import com.quizo.ai.core.data.ModelPurpose
import com.quizo.ai.core.data.ModelSelection
import com.quizo.ai.core.data.resolveModelProvider
import com.quizo.ai.feature.history.presentation.HistoryDetailOperation
import com.quizo.ai.feature.home.presentation.LocalScrollToTopController
import com.quizo.ai.feature.home.presentation.rememberScrollToTopController
import com.quizo.ai.feature.settings.ui.provider.ProviderDetailScreen
import com.quizo.ai.feature.settings.ui.provider.ProviderSettingsScreen
import com.quizo.ai.feature.settings.ui.settings.MoreSettingsScreen
import com.quizo.ai.feature.settings.ui.settings.QuestionBankSettingsScreen
import com.quizo.ai.feature.settings.ui.settings.SettingsMenuScreen
import com.quizo.ai.feature.settings.ui.settings.VerificationSettingsScreen
import com.quizo.ai.feature.settings.ui.update.AppUpdateDialog

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.core.app.NotificationManagerCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.quizo.ai.app.QuizoApplication
import com.quizo.ai.platform.capture.ScreenCaptureManager
import com.quizo.ai.platform.capture.ScreenCaptureStartResult
import com.quizo.ai.core.data.availableProviders
import com.quizo.ai.platform.capture.CaptureLaunchMode
import com.quizo.ai.feature.overlay.state.OverlayRuntimeState
import com.quizo.ai.feature.overlay.service.OverlayService
import com.quizo.ai.feature.history.ui.HistoryDetailScreen
import com.quizo.ai.feature.history.ui.HistorySubScreen
import com.quizo.ai.feature.history.ui.HistoryGroupDetailScreen
import com.quizo.ai.feature.history.ui.HistoryActionSheet
import com.quizo.ai.feature.history.ui.GroupPickerSheet
import com.quizo.ai.feature.history.ui.GroupNameDialog
import com.quizo.ai.feature.history.ui.ConfirmDialog
import com.quizo.ai.feature.history.ui.SelectionDock
import com.quizo.ai.core.data.historyMetadataFor
import com.quizo.ai.core.data.historyDisplayTitle
import com.quizo.ai.core.data.QuestionCardArtifact
import com.quizo.ai.core.model.loadHistoryBitmap
import com.quizo.ai.core.ui.image.ImagePreviewOverlay
import com.quizo.ai.core.ui.image.saveBitmapToPictures

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuizoApp(viewModel: AppViewModel) {
    val settings by viewModel.settings.collectAsState()
    val appUpdateState by viewModel.appUpdateState.collectAsState()
    val context = LocalContext.current
    val overlayEnabled by OverlayRuntimeState.running.collectAsState()
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasNotificationPermission by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var modelSelectionDialogState by remember { mutableStateOf(ModelSelectionDialogState()) }
    var historyModelPickerResultId by rememberSaveable { mutableStateOf<String?>(null) }
    var historyQuoteFocused by remember { mutableStateOf(false) }
    var questionCardPreview by remember { mutableStateOf<QuestionCardArtifact?>(null) }
    val previewQuestionCard: (String) -> Unit = { resultId ->
        viewModel.createQuestionCard(resultId) { artifact ->
            if (artifact == null) {
                Toast.makeText(context, "题目卡片创建失败", Toast.LENGTH_SHORT).show()
            } else {
                questionCardPreview = artifact
                Toast.makeText(context, "长按保存", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val saveQuestionCards: (List<String>) -> Unit = { resultIds ->
        if (resultIds.isNotEmpty()) {
            var completed = 0
            var saved = 0
            resultIds.forEach { resultId ->
                viewModel.createQuestionCard(resultId) { artifact ->
                    artifact?.path?.loadHistoryBitmap()?.let { bitmap ->
                        if (saveBitmapToPictures(context, bitmap, "quizo_question_card_${artifact.id}.png")) saved++
                    }
                    completed++
                    if (completed == resultIds.size) {
                        val failed = resultIds.size - saved
                        Toast.makeText(
                            context,
                            if (failed == 0) "已保存 ${saved} 张图片" else if (saved == 0) "保存失败，请检查相册权限或存储空间" else "已保存 ${saved} 张图片，${failed} 张保存失败",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
    }
    val providerModelsApi = remember { QuizoApplication.instance.container.providerModelsApi }
    val scrollToTopController = rememberScrollToTopController()

    LaunchedEffect(modelSelectionDialogState) {
        if (
            historyModelPickerResultId != null &&
            !modelSelectionDialogState.providerPickerOpen &&
            modelSelectionDialogState.modelPickerProviderId == null &&
            modelSelectionDialogState.customModelDialogTitle == null
        ) {
            historyModelPickerResultId = null
        }
    }

    var currentScreen by rememberSaveable { mutableStateOf(Screen.Quizo) }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val topBarScrollToTopEnabled = scrollToTopController.canScrollToTop(currentRoute)

    LaunchedEffect(currentRoute) {
        if (currentRoute?.startsWith("$ROUTE_QUIZO_HISTORY_DETAIL/") != true) {
            historyQuoteFocused = false
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(context)
                hasNotificationPermission = NotificationManagerCompat.from(context).areNotificationsEnabled()
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler(enabled = currentRoute == ROUTE_HOME_SHELL && currentScreen == Screen.Settings) {
        currentScreen = Screen.Quizo
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceContainerLow,
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
    ) {
        Scaffold(
            modifier = if (historyQuoteFocused) Modifier.blur(1.5.dp) else Modifier,
            topBar = {
                CenterAlignedTopAppBar(
                    modifier = Modifier
                        .then(if (topBarScrollToTopEnabled) {
                            Modifier.clickable { scrollToTopController.scrollToTop(currentRoute) }
                        } else Modifier),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                if (currentRoute?.startsWith("$ROUTE_QUIZO_HISTORY_GROUP_DETAIL/") == true) {
                                    val groupId = backStackEntry?.arguments?.getString(ARG_GROUP_ID)
                                    settings.historyGroups.firstOrNull { it.id == groupId }?.name ?: "分组"
                                } else appTitle(currentRoute, currentScreen),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (
                                currentRoute == ROUTE_HOME_SHELL &&
                                currentScreen == Screen.Quizo &&
                                appUpdateState.availableUpdate != null
                            ) {
                                UpgradeIconButton(onClick = viewModel::showUpdateDialog)
                            }
                        }
                    },
                    navigationIcon = {
                        if (currentRoute != null && currentRoute != ROUTE_HOME_SHELL) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = Color.Transparent
                    )
                )
            },
            bottomBar = {
                AnimatedVisibility(
                    visible = currentRoute == ROUTE_HOME_SHELL,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    NavigationBar {
                        Screen.entries.forEach { screen ->
                            NavigationBarItem(
                                selected = currentScreen == screen,
                                onClick = { currentScreen = screen },
                                icon = { Icon(screen.icon, contentDescription = screen.title) },
                                label = { Text(screen.title) }
                            )
                        }
                    }
                }
            },
            containerColor = Color.Transparent
        ) { padding ->
            CompositionLocalProvider(LocalScrollToTopController provides scrollToTopController) {
                NavHost(
                    navController = navController,
                    startDestination = ROUTE_HOME_SHELL,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(padding),
                    enterTransition = {
                        slideInHorizontally { it } + fadeIn()
                    },
                    exitTransition = {
                        slideOutHorizontally { -it / 2 } + fadeOut()
                    },
                    popEnterTransition = {
                        slideInHorizontally { -it / 2 } + fadeIn()
                    },
                    popExitTransition = {
                        slideOutHorizontally { it }
                    }
                ) {
                    composable(ROUTE_HOME_SHELL) {
                        MainShellScreen(
                            currentScreen = currentScreen,
                            onScreenChange = { currentScreen = it },
                            quizoContent = {
                                QuizoHomeScreen(
                                    settings = settings,
                                    overlayEnabled = overlayEnabled,
                                    hasOverlayPermission = hasOverlayPermission,
                                    onOpenOverlayPermission = {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.parse("package:${context.packageName}")
                                            )
                                        )
                                    },
                                    onToggleOverlay = { enabled ->
                                        if (enabled) {
                                            when (
                                                val result = ScreenCaptureManager.requestStart(
                                                    context = context,
                                                    method = settings.screenCaptureMethod,
                                                    launchMode = CaptureLaunchMode.NORMAL
                                                )
                                            ) {
                                                ScreenCaptureStartResult.Started -> Unit
                                                is ScreenCaptureStartResult.UserActionRequired -> {
                                                    Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                                                }
                                                is ScreenCaptureStartResult.Failed -> {
                                                    Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        } else {
                                            context.stopService(Intent(context, OverlayService::class.java))
                                            ScreenCaptureManager.stop(context, settings.screenCaptureMethod)
                                        }
                                    },
                                    onSelectRoute = viewModel::setRoute,
                                    onOpenHistory = { navController.navigate(ROUTE_QUIZO_HISTORY) }
                                )
                            },
                            settingsContent = {
                                SettingsMenuScreen(
                                    onNavigateProvider = { navController.navigate(ROUTE_SETTINGS_PROVIDER) },
                                    onNavigateModel = { navController.navigate(ROUTE_SETTINGS_MODEL) },
                                    onNavigateVerification = { navController.navigate(ROUTE_SETTINGS_VERIFICATION) },
                                    onNavigateQuestionBank = { navController.navigate(ROUTE_SETTINGS_QUESTION_BANK) },
                                    onNavigateAssistant = { navController.navigate(ROUTE_SETTINGS_ASSISTANT) },
                                    onNavigateMore = { navController.navigate(ROUTE_SETTINGS_MORE) },
                                    onNavigateDebugLogs = { navController.navigate(ROUTE_SETTINGS_DEBUG_LOGS) }
                                )
                            }
                        )
                    }
                    composable(ROUTE_QUIZO_HISTORY) {
                        val mergedHistory by viewModel.mergedHistory.collectAsState()
                        HistorySubScreen(
                            scrollRoute = ROUTE_QUIZO_HISTORY,
                            settings = settings,
                            history = mergedHistory,
                            onClearHistory = viewModel::clearHistory,
                            onDeleteHistoryItem = viewModel::deleteHistoryItem,
                            onOpenHistoryDetail = { resultId ->
                                navController.navigate(historyDetailRoute(resultId))
                            },
                            onCreateGroup = viewModel::createHistoryGroup,
                            onRenameGroup = viewModel::renameHistoryGroup,
                            onDeleteGroup = viewModel::deleteHistoryGroup,
                            onSetGroups = viewModel::setHistoryGroups,
                            onSetMarkerColor = viewModel::setHistoryMarkerColor,
                            onCreateQuestionCard = { result -> previewQuestionCard(result.id) },
                            onCreateQuestionCards = { results -> saveQuestionCards(results.map { it.id }) },
                            onOpenGroup = { groupId -> navController.navigate(historyGroupDetailRoute(groupId)) }
                        )
                    }
                    composable(ROUTE_QUIZO_HISTORY_GROUP_DETAIL_PATTERN) { entry ->
                        val groupId = entry.arguments?.getString(ARG_GROUP_ID) ?: return@composable
                        val mergedHistory by viewModel.mergedHistory.collectAsState()
                        var actionTargetId by remember { mutableStateOf<String?>(null) }
                        var groupPickerTargetIds by remember { mutableStateOf<Set<String>?>(null) }
                        var deleteTargetIds by remember { mutableStateOf<Set<String>?>(null) }
                        var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
                        var selectionMode by remember { mutableStateOf(false) }
                        var previewId by remember { mutableStateOf<String?>(null) }
                        var showCreateGroup by remember { mutableStateOf(false) }
                        Box(Modifier.fillMaxSize()) {
                            HistoryGroupDetailScreen(
                                groupId = groupId,
                                history = mergedHistory,
                                settings = settings,
                                selectedIds = selectedIds,
                                selectionMode = selectionMode,
                                previewId = previewId,
                                onOpenHistoryDetail = { resultId -> navController.navigate(historyDetailRoute(resultId)) },
                                onToggleSelection = { id -> selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id },
                                onLongPress = { result ->
                                    if (selectionMode) previewId = result.id else actionTargetId = result.id
                                },
                                onDismissPreview = { previewId = null }
                            )
                            if (selectionMode) {
                                SelectionDock(
                                    selectedCount = selectedIds.size,
                                    onMove = { groupPickerTargetIds = selectedIds },
                                    onColor = { color -> viewModel.setHistoryMarkerColor(selectedIds, color) {} },
                                    onCreateCard = { saveQuestionCards(selectedIds.toList()) },
                                    onDelete = { deleteTargetIds = selectedIds }
                                )
                            }
                        }
                        val actionTarget = mergedHistory.firstOrNull { it.id == actionTargetId }
                        if (actionTarget != null) {
                            HistoryActionSheet(
                                result = actionTarget,
                                selectedColor = settings.historyMetadataFor(actionTarget).markerColor,
                                onDismiss = { actionTargetId = null },
                                onMove = { groupPickerTargetIds = setOf(actionTarget.id); actionTargetId = null },
                                onColor = { color -> viewModel.setHistoryMarkerColor(setOf(actionTarget.id), color) {}; actionTargetId = null },
                                onMultiSelect = { selectionMode = true; selectedIds = setOf(actionTarget.id); actionTargetId = null },
                                onCreateCard = { previewQuestionCard(actionTarget.id); actionTargetId = null },
                                onDelete = { deleteTargetIds = setOf(actionTarget.id); actionTargetId = null }
                            )
                        }
                        groupPickerTargetIds?.let { targetIds ->
                            GroupPickerSheet(
                                groups = settings.historyGroups,
                                initial = targetIds.flatMap { id -> mergedHistory.firstOrNull { it.id == id }?.let(settings::historyMetadataFor)?.groupIds.orEmpty() }.toSet(),
                                onDismiss = { groupPickerTargetIds = null },
                                onConfirm = { groupIds ->
                                    viewModel.setHistoryGroups(targetIds, groupIds) {
                                        groupPickerTargetIds = null
                                        selectedIds = emptySet()
                                        selectionMode = false
                                    }
                                },
                                onCreateGroup = { showCreateGroup = true }
                            )
                        }
                        if (showCreateGroup) {
                            GroupNameDialog("新建分组", onDismiss = { showCreateGroup = false }) { name ->
                                viewModel.createHistoryGroup(name) { showCreateGroup = false }
                            }
                        }
                        deleteTargetIds?.let { ids ->
                            ConfirmDialog(
                                title = "删除历史记录",
                                message = if (ids.size == 1) {
                                    mergedHistory.firstOrNull { it.id in ids }?.let { "确认删除 ${settings.historyDisplayTitle(it)}？" } ?: "确认删除这条记录？"
                                } else "确认删除 ${ids.size} 条历史记录？",
                                onDismiss = { deleteTargetIds = null },
                                onConfirm = {
                                    ids.forEach(viewModel::deleteHistoryItem)
                                    deleteTargetIds = null
                                    selectedIds = emptySet()
                                    selectionMode = false
                                }
                            )
                        }
                    }
                    composable(ROUTE_QUIZO_HISTORY_DETAIL_PATTERN) { entry ->
                        val resultId = entry.arguments?.getString(ARG_HISTORY_ID)
                        val detailStates by viewModel.historyDetailStates.collectAsState()
                        val detailState = resultId?.let(detailStates::get)
                        val operation = detailState?.operation
                        HistoryDetailScreen(
                            scrollRoute = ROUTE_QUIZO_HISTORY_DETAIL_PATTERN,
                            result = detailState?.result,
                            regenerating = operation is HistoryDetailOperation.RegeneratingInitialAnswer,
                            chatSending = operation is HistoryDetailOperation.SendingFollowUp,
                            runningAnswerVersionIndex =
                                (operation as? HistoryDetailOperation.RegeneratingInitialAnswer)?.answerVersionIndex,
                            conversationModelLabel = detailState?.conversationModelLabel ?: "选择模型",
                            onRegenerate = { viewModel.regenerateHistoryResult(it.id) },
                            onSendFollowUp = { prompt, quotedFragments ->
                                resultId?.let { viewModel.sendHistoryFollowUp(it, prompt, quotedFragments) }
                            },
                            onSelectConversationModel = {
                                if (resultId != null) {
                                    historyModelPickerResultId = resultId
                                    modelSelectionDialogState = modelSelectionDialogState.copy(
                                        providerPickerOpen = true
                                    )
                                }
                            },
                            onRetryFollowUp = {
                                resultId?.let { viewModel.retryLatestHistoryFollowUp(it) }
                            },
                            onBlockFocusChanged = { historyQuoteFocused = it }
                        )
                    }
                    composable(ROUTE_SETTINGS_PROVIDER) {
                        val detectionStates by viewModel.modelDetectionStates.collectAsState()
                        ProviderSettingsScreen(
                            scrollRoute = ROUTE_SETTINGS_PROVIDER,
                            settings = settings,
                            onAddProvider = viewModel::addProvider,
                            onDeleteProvider = viewModel::deleteProvider,
                            onOpenProvider = { providerId ->
                                viewModel.selectProvider(providerId)
                                navController.navigate(providerDetailRoute(providerId))
                            },
                            onImportProvider = viewModel::importProvider,
                            onDetectModels = viewModel::detectProviderModels,
                            onResetDetection = viewModel::resetModelDetection,
                            detectionStates = detectionStates,
                            onPromptModelSelection = { providerId ->
                                modelSelectionDialogState = modelSelectionDialogState.copy(
                                    modelPickerProviderId = providerId
                                )
                            }
                        )
                    }
                    composable(ROUTE_SETTINGS_PROVIDER_DETAIL_PATTERN) { entry ->
                        val providerId = entry.arguments?.getString(ARG_PROVIDER_ID)
                        val provider = settings.availableProviders().firstOrNull { it.id == providerId }
                        if (provider != null) {
                        val connectionTestStates by viewModel.connectionTestManager.states.collectAsState()
                        val connectionTestState = connectionTestStates[provider.id] ?: ConnectionTestState()
                        val detectionStates by viewModel.modelDetectionStates.collectAsState()
                        val detectionState = detectionStates[provider.id] ?: ModelDetectionState()
                        val detectedModels by viewModel.detectedModels.collectAsState()
                        ProviderDetailScreen(
                            provider = provider,
                            connectionTestState = connectionTestState,
                            detectionState = detectionState,
                            detectedModels = detectedModels[provider.id].orEmpty(),
                            onUpdateProvider = viewModel::updateProvider,
                            onViewModels = {
                                modelSelectionDialogState = modelSelectionDialogState.copy(
                                    providerModelsPreviewId = provider.id
                                )
                            },
                            onTestConnection = viewModel::testProviderConnection,
                            onDetectModels = viewModel::detectProviderModels,
                            onSelectModel = { model ->
                                viewModel.updateModelSelection(
                                    ModelSelection(provider.id, model.id)
                                )
                            },
                            onClearConnectionTest = { viewModel.resetConnectionTest(provider.id) }
                        )
                    } else {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    }
                    }
                    composable(ROUTE_SETTINGS_MODEL) {
                        val detectedModels by viewModel.detectedModels.collectAsState()
                        val detectionStates by viewModel.modelDetectionStates.collectAsState()
                        val modelTestStates by viewModel.modelTestStates.collectAsState()
                        val currentProvider = settings.resolveModelProvider(ModelPurpose.TEXT)
                        ModelSettingsScreen(
                            settings = settings,
                            detectedModels = detectedModels,
                            detectionState = currentProvider?.id?.let(detectionStates::get) ?: ModelDetectionState(),
                            onPickModel = {
                                // 直接打开当前提供方的模型列表，不再经过提供方选择；
                                // 无提供方时行本身 disabled、不响应（沿用现有语义）。
                                val provider = settings.resolveModelProvider(ModelPurpose.TEXT)
                                if (provider != null) {
                                    modelSelectionDialogState = modelSelectionDialogState.copy(
                                        modelPickerProviderId = provider.id
                                    )
                                }
                            },
                            onDetectModels = viewModel::detectProviderModels,
                            onSelectModel = { model ->
                                // 与提供方详情页现有点选写路径相同：单模型制当前模型
                                currentProvider?.let { provider ->
                                    viewModel.updateModelSelection(
                                        ModelSelection(provider.id, model.id)
                                    )
                                }
                            },
                            modelTestStates = modelTestStates,
                            onTestModel = viewModel::testVerificationModel,
                            onUpdateModels = viewModel::setVerificationAiModels,
                            onToggleFavoriteModel = viewModel::toggleFavoriteModel,
                            onAddFavoriteModel = viewModel::addFavoriteModel
                        )
                    }
                    composable(ROUTE_SETTINGS_VERIFICATION) {
                        VerificationSettingsScreen(
                            verificationEnabled = settings.verificationEnabled,
                            onToggleVerificationEnabled = viewModel::setVerificationEnabled,
                            settings = settings
                        )
                    }
                    composable(ROUTE_SETTINGS_QUESTION_BANK) {
                        val questionBankStats by viewModel.questionBankStats.collectAsState()
                        val questionBankMessage by viewModel.questionBankMessage.collectAsState()
                        val documentKnowledgeDocuments by viewModel.documentKnowledgeDocuments.collectAsState()
                        val documentKnowledgeStats by viewModel.documentKnowledgeStats.collectAsState()
                        val documentKnowledgeMessage by viewModel.documentKnowledgeMessage.collectAsState()
                        QuestionBankSettingsScreen(
                            enabled = settings.questionBankEnabled,
                            stats = questionBankStats,
                            lastMessage = questionBankMessage,
                            onToggleEnabled = viewModel::setQuestionBankEnabled,
                            onImportExcel = viewModel::importQuestionBank,
                            onExportTemplate = viewModel::exportQuestionBankTemplate,
                            onExportTemplateFallback = viewModel::shareQuestionBankTemplate,
                            onExportTemplateCancelled = viewModel::noteQuestionBankExportCancelled,
                            onClear = viewModel::clearQuestionBank,
                            onConsumeMessage = viewModel::consumeQuestionBankMessage,
                            documents = documentKnowledgeDocuments,
                            documentStats = documentKnowledgeStats,
                            documentMessage = documentKnowledgeMessage,
                            onImportDocument = viewModel::importDocumentKnowledge,
                            onDeleteDocument = viewModel::deleteDocumentKnowledge,
                            onClearDocuments = viewModel::clearDocumentKnowledge,
                            onConsumeDocumentMessage = viewModel::consumeDocumentKnowledgeMessage
                        )
                    }
                    composable(ROUTE_SETTINGS_ASSISTANT) {
                        AssistantSettingsScreen(
                            settings = settings,
                            onAddAssistant = viewModel::addAssistant,
                            onDeleteAssistant = viewModel::deleteAssistant,
                            onSelectAssistant = viewModel::selectAssistant,
                            onOpenAssistant = { assistantId ->
                                navController.navigate(assistantDetailRoute(assistantId))
                            }
                        )
                    }
                    composable(ROUTE_SETTINGS_ASSISTANT_DETAIL_PATTERN) { entry ->
                        val assistantId = entry.arguments?.getString(ARG_ASSISTANT_ID)
                        val assistant = settings.assistants.firstOrNull { it.id == assistantId }
                        if (assistant != null) {
                            AssistantDetailScreen(
                                assistant = assistant,
                                onUpdateAssistant = viewModel::updateAssistant
                            )
                        } else {
                            LaunchedEffect(Unit) { navController.popBackStack() }
                        }
                    }
                    composable(ROUTE_SETTINGS_MORE) {
                        MoreSettingsScreen(
                            scrollRoute = ROUTE_SETTINGS_MORE,
                            automationSettings = settings.automation,
                            selectedMethod = settings.screenCaptureMethod,
                            trustAllHttpsCertificates = settings.trustAllHttpsCertificates,
                            hasNotificationPermission = hasNotificationPermission,
                            onToggleCompletionNotification = { enabled ->
                                viewModel.updateAutomationSettings {
                                    it.copy(completionNotificationEnabled = enabled)
                                }
                            },
                            onOpenNotificationPermission = {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                runCatching {
                                    context.startActivity(intent)
                                }.onFailure {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                }
                            },
                            onToggleStaticMode = { enabled ->
                                viewModel.updateAutomationSettings {
                                    it.copy(staticModeEnabled = enabled)
                                }
                            },
                            onNavigateStaticVibrationSettings = { navController.navigate(ROUTE_SETTINGS_STATIC_VIBRATION) },
                            onUpdateAutomationSettings = { automationSettings ->
                                viewModel.updateAutomationSettings { automationSettings }
                            },
                            onSelectMethod = viewModel::setScreenCaptureMethod,
                            onUpdateTimeoutSeconds = { seconds ->
                                viewModel.updateAutomationSettings {
                                    it.copy(autoModeTimeoutSeconds = seconds)
                                }
                            },
                            onToggleTrustAllHttpsCertificates = viewModel::setTrustAllHttpsCertificates
                        )
                    }
                    composable(ROUTE_SETTINGS_STATIC_VIBRATION) {
                        StaticVibrationSettingsScreen(
                            automationSettings = settings.automation,
                            onUpdateSettings = { transform ->
                                viewModel.updateAutomationSettings(transform)
                            }
                        )
                    }
                    composable(ROUTE_SETTINGS_DEBUG_LOGS) {
                        DebugLogScreen(
                            onClearLogs = viewModel::clearDebugLogs
                        )
                    }
                }
            }
        }
    }

    questionCardPreview?.let { artifact ->
        val bitmap = remember(artifact.path) { artifact.path.loadHistoryBitmap() }
        if (bitmap != null) {
            ImagePreviewOverlay(
                visible = true,
                bitmap = bitmap,
                fileName = "quizo_question_card_${artifact.id}",
                onDismiss = { questionCardPreview = null }
            )
        } else {
            LaunchedEffect(artifact.path) {
                Toast.makeText(context, "题目卡片预览失败", Toast.LENGTH_SHORT).show()
                questionCardPreview = null
            }
        }
    }

    ModelSelectionDialogs(
        state = modelSelectionDialogState,
        settings = settings,
        onStateChange = { modelSelectionDialogState = it },
        onUpdateModelSelection = { selection ->
            val resultId = historyModelPickerResultId
            if (resultId != null) {
                viewModel.selectHistoryConversationModel(resultId, selection)
                historyModelPickerResultId = null
            } else {
                viewModel.updateModelSelection(selection)
            }
        },
        onUpdateModelSelectionWithFavorite = { selection, favoriteModel ->
            val resultId = historyModelPickerResultId
            if (resultId != null) {
                viewModel.selectHistoryConversationModel(
                    resultId = resultId,
                    selection = selection,
                    addToFavorites = favoriteModel
                )
                historyModelPickerResultId = null
            } else {
                viewModel.updateModelSelectionWithFavorite(selection, favoriteModel)
            }
        },
        onToggleFavoriteModel = viewModel::toggleFavoriteModel,
        providerModelsApi = providerModelsApi
    )

    val availableUpdate = appUpdateState.availableUpdate
    if (availableUpdate != null && appUpdateState.dialogVisible) {
        AppUpdateDialog(
            update = availableUpdate,
            onDismiss = viewModel::dismissUpdateDialog
        )
    }
}

@Composable
private fun UpgradeIconButton(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(20.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.ArrowUpward,
                contentDescription = "查看更新",
                modifier = Modifier.size(15.dp)
            )
        }
    }
}
