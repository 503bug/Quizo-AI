package com.quizo.ai.feature.settings.ui.provider

import com.quizo.ai.feature.settings.ui.settings.DeleteConfirmDialog


import android.content.ClipDescription
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.data.ImportedProviderConfig
import com.quizo.ai.core.data.ModelProviderConfig
import com.quizo.ai.core.data.ProviderPreset
import com.quizo.ai.core.data.availableProviders
import com.quizo.ai.core.data.displayName
import com.quizo.ai.core.data.isProtectedKirariProvider
import com.quizo.ai.core.data.parseImportedProviderConfig
import `fun`.kirari.llm.core.RemoteModelOption
import com.quizo.ai.feature.home.presentation.RegisterScrollToTopHandler
import com.quizo.ai.feature.settings.presentation.ConnectionTestState
import com.quizo.ai.feature.settings.presentation.ModelDetectionState
import com.quizo.ai.feature.settings.presentation.ModelDetectionStatus
import com.quizo.ai.feature.settings.presentation.ProviderImportOutcome
import kotlinx.coroutines.launch

@Composable
fun ProviderSettingsScreen(
    scrollRoute: String,
    settings: AppSettings,
    onAddProvider: (ProviderPreset) -> Unit,
    onDeleteProvider: (String) -> Unit,
    onOpenProvider: (String) -> Unit,
    onImportProvider: (ImportedProviderConfig) -> ProviderImportOutcome,
    onDetectModels: (ModelProviderConfig) -> Unit,
    onResetDetection: (String) -> Unit,
    detectionStates: Map<String, ModelDetectionState>,
    /** 导入检测成功后提示用户为指定提供方（参数为提供方 id）选择模型。 */
    onPromptModelSelection: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var deleteTargetId by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<PendingProviderImport?>(null) }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    RegisterScrollToTopHandler(route = scrollRoute) {
        coroutineScope.launch {
            listState.animateScrollToItem(0)
        }
    }

    // 粘贴导入后立即检测模型，检测出结果时用 Toast 告诉用户。
    val pendingDetection = detectionStates[pendingImport?.providerId]
    LaunchedEffect(pendingDetection) {
        val pending = pendingImport ?: return@LaunchedEffect
        val state = pendingDetection ?: return@LaunchedEffect
        val verb = if (pending.updatedExisting) "已更新" else "已导入"
        when (state.status) {
            ModelDetectionStatus.SUCCESS -> {
                // 检测成功且该提供方的模型仍是空或占位默认值时，弹一次性的模型选择
                // 弹窗（弹窗本身就是提示）；用户不选则 chatModel 保持原样。
                val importedChatModel = settings.availableProviders()
                    .firstOrNull { it.id == pending.providerId }
                    ?.chatModel.orEmpty()
                val modelStillPlaceholder = importedChatModel.isBlank() ||
                    importedChatModel == PLACEHOLDER_CHAT_MODEL
                if (state.modelCount > 0 && modelStillPlaceholder) {
                    onPromptModelSelection(pending.providerId)
                    pendingImport = null
                } else {
                    Toast.makeText(context, "$verb${pending.name}，检测到 ${state.modelCount} 个模型", Toast.LENGTH_SHORT).show()
                    pendingImport = null
                }
            }
            ModelDetectionStatus.FAILED -> {
                val reason = state.errorMessage.take(80)
                Toast.makeText(context, "$verb${pending.name}，检测失败：$reason", Toast.LENGTH_LONG).show()
                pendingImport = null
            }
            else -> Unit
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "模型提供方",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Box {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            val text = clipboard
                                ?.takeIf { it.hasPrimaryClip() }
                                ?.primaryClip
                                ?.takeIf { clip ->
                                    val description = clipboard.primaryClipDescription
                                    description == null ||
                                        description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                                        description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
                                }
                                ?.getItemAt(0)
                                ?.coerceToText(context)
                                ?.toString()
                                .orEmpty()
                            val imported = parseImportedProviderConfig(text)
                            if (imported == null) {
                                Toast.makeText(context, "未识别到 URL 或 API Key", Toast.LENGTH_SHORT).show()
                            } else {
                                val outcome = onImportProvider(imported)
                                val provider = outcome.provider
                                onResetDetection(provider.id)
                                onDetectModels(provider)
                                pendingImport = PendingProviderImport(
                                    providerId = provider.id,
                                    name = provider.name,
                                    updatedExisting = outcome.updatedExisting
                                )
                                val verb = if (outcome.updatedExisting) "已更新" else "已导入"
                                Toast.makeText(context, "$verb${provider.name}，正在检测模型…", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Text("粘贴导入")
                        }
                        TextButton(onClick = { onAddProvider(ProviderPreset.CUSTOM) }) {
                            Text("新增自定义")
                        }
                    }
                }
            }
        }
        if (settings.availableProviders().isEmpty()) {
            item {
                Text(
                    text = "暂无提供方，可点「新增自定义」或「粘贴导入」添加",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                )
            }
        }
        items(settings.availableProviders(), key = { it.id }) { provider ->
            ProviderListItem(
                provider = provider,
                onOpenProvider = onOpenProvider,
                onRequestDelete = { deleteTargetId = it }
            )
        }
        item { Spacer(modifier = Modifier.height(80.dp)) }
    }

    val deleteTarget = settings.availableProviders().firstOrNull { it.id == deleteTargetId }
    if (deleteTarget != null) {
        DeleteConfirmDialog(
            title = "删除提供方",
            message = "确认删除 ${deleteTarget.name}？",
            onDismiss = { deleteTargetId = null },
            onConfirm = {
                onDeleteProvider(deleteTarget.id)
                deleteTargetId = null
            }
        )
    }
}

@Composable
fun ProviderDetailScreen(
    provider: ModelProviderConfig,
    connectionTestState: ConnectionTestState,
    detectionState: ModelDetectionState,
    detectedModels: List<RemoteModelOption> = emptyList(),
    onUpdateProvider: (ModelProviderConfig) -> Unit,
    onViewModels: () -> Unit,
    onTestConnection: (ModelProviderConfig) -> Unit,
    onDetectModels: (ModelProviderConfig) -> Unit,
    onClearConnectionTest: () -> Unit,
    onSelectModel: (RemoteModelOption) -> Unit = {}
) {
    DisposableEffect(provider.id) {
        onDispose {
            onClearConnectionTest()
        }
    }

    GenericProviderDetailScreen(
        provider = provider,
        connectionTestState = connectionTestState,
        detectionState = detectionState,
        detectedModels = detectedModels,
        onUpdateProvider = onUpdateProvider,
        onViewModels = onViewModels,
        onTestConnection = onTestConnection,
        onDetectModels = onDetectModels,
        onSelectModel = onSelectModel
    )
}

@Composable
private fun ProviderListItem(
    provider: ModelProviderConfig,
    onOpenProvider: (String) -> Unit,
    onRequestDelete: (String) -> Unit
) {
    Surface(
        modifier = Modifier.combinedClickable(
            onClick = { onOpenProvider(provider.id) },
            onLongClick = {
                if (!isProtectedKirariProvider(provider.id)) {
                    onRequestDelete(provider.id)
                }
            }
        ),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    provider.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    provider.kind.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            androidx.compose.material3.Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline
            )
        }
    }
}

/** 粘贴导入后等待模型检测结果的提供方。 */
private data class PendingProviderImport(
    val providerId: String,
    val name: String,
    val updatedExisting: Boolean
)

/**
 * 新建提供方的占位默认模型（与 [ModelProviderConfig.chatModel] 默认值保持一致，
 * 此处仅用于判断「用户还没选过模型」，不修改该默认值本身）。
 */
private const val PLACEHOLDER_CHAT_MODEL = "gpt-4o-mini"
