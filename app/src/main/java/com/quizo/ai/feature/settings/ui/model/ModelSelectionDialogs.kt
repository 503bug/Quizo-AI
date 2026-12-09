package com.quizo.ai.feature.settings.ui.model

import com.quizo.ai.feature.settings.ui.provider.ProviderSelectDialog

import androidx.compose.runtime.Composable
import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.data.ModelSelection
import com.quizo.ai.core.data.availableProviders
import com.quizo.ai.core.network.ProviderModelsApi
import com.quizo.ai.feature.settings.ui.model.components.CustomModelDialog
import com.quizo.ai.feature.settings.ui.model.components.ModelPickerDialog

@Composable
internal fun ModelSelectionDialogs(
    state: ModelSelectionDialogState,
    settings: AppSettings,
    onStateChange: (ModelSelectionDialogState) -> Unit,
    onUpdateModelSelection: (ModelSelection) -> Unit,
    onUpdateModelSelectionWithFavorite: (ModelSelection, Boolean) -> Unit,
    onToggleFavoriteModel: (String, String) -> Unit,
    providerModelsApi: ProviderModelsApi
) {
    ProviderSelectionDialogHost(
        state = state,
        settings = settings,
        onStateChange = onStateChange
    )
    ModelPickerDialogHost(
        state = state,
        settings = settings,
        onStateChange = onStateChange,
        onUpdateModelSelection = onUpdateModelSelection,
        onUpdateModelSelectionWithFavorite = onUpdateModelSelectionWithFavorite,
        onToggleFavoriteModel = onToggleFavoriteModel,
        providerModelsApi = providerModelsApi
    )
}

/**
 * 单模型制下的模型选择弹窗状态：不再有用途维度。
 *
 * - [providerPickerOpen]：无用途的开关——为当前模型换提供方时打开提供方选择弹窗；
 * - [modelPickerProviderId]：模型选择弹窗的提供方指向（非空且提供方存在时打开模型选择）；
 * - [customModelDialogTitle]：自定义模型输入弹窗的标题（非空时打开）；
 * - [providerModelsPreviewId]：提供方详情页“查看可用模型”的预览弹窗指向的提供方 id。
 */
internal data class ModelSelectionDialogState(
    val providerModelsPreviewId: String? = null,
    val providerPickerOpen: Boolean = false,
    val modelPickerProviderId: String? = null,
    val customModelDialogTitle: String? = null
)

@Composable
private fun ProviderSelectionDialogHost(
    state: ModelSelectionDialogState,
    settings: AppSettings,
    onStateChange: (ModelSelectionDialogState) -> Unit
) {
    if (!state.providerPickerOpen) return
    // 单模型制：OCR 固定本地 ML Kit，提供方选择只列出真实提供方（不挂本地 OCR 选项）。
    ProviderSelectDialog(
        providers = settings.availableProviders(),
        includeLocalOcr = false,
        localOcrInstalled = settings.localOcr.installed,
        title = "选择提供方",
        onDismiss = { onStateChange(state.copy(providerPickerOpen = false)) },
        onPick = { providerId ->
            // 先只指向提供方（不动模型），随后打开该提供方的模型选择。
            onStateChange(
                state.copy(
                    providerPickerOpen = false,
                    modelPickerProviderId = providerId
                )
            )
        }
    )
}

@Composable
private fun ModelPickerDialogHost(
    state: ModelSelectionDialogState,
    settings: AppSettings,
    onStateChange: (ModelSelectionDialogState) -> Unit,
    onUpdateModelSelection: (ModelSelection) -> Unit,
    onUpdateModelSelectionWithFavorite: (ModelSelection, Boolean) -> Unit,
    onToggleFavoriteModel: (String, String) -> Unit,
    providerModelsApi: ProviderModelsApi
) {
    val pickerProvider = settings.availableProviders().firstOrNull { it.id == state.modelPickerProviderId }
    if (pickerProvider != null) {
        ModelPickerDialog(
            provider = pickerProvider,
            title = "选择模型",
            onDismiss = {
                onStateChange(state.copy(modelPickerProviderId = null))
            },
            onPick = { model, isFavorite ->
                onUpdateModelSelectionWithFavorite(
                    ModelSelection(providerId = pickerProvider.id, model = model),
                    isFavorite
                )
                onStateChange(state.copy(modelPickerProviderId = null))
            },
            onToggleFavorite = { model, _ ->
                onToggleFavoriteModel(pickerProvider.id, model)
            },
            onCustomModelRequest = { dialogTitle ->
                onStateChange(state.copy(customModelDialogTitle = dialogTitle))
            },
            trustAllHttpsCertificates = settings.trustAllHttpsCertificates,
            api = providerModelsApi
        )
    }

    state.customModelDialogTitle?.let { title ->
        CustomModelDialog(
            title = title,
            onDismiss = {
                onStateChange(
                    state.copy(
                        customModelDialogTitle = null,
                        modelPickerProviderId = null
                    )
                )
            },
            onConfirm = { model ->
                val providerId = state.modelPickerProviderId ?: return@CustomModelDialog
                onUpdateModelSelectionWithFavorite(
                    ModelSelection(providerId = providerId, model = model),
                    true
                )
                onStateChange(
                    state.copy(
                        customModelDialogTitle = null,
                        modelPickerProviderId = null
                    )
                )
            }
        )
    }

    // 提供方详情页“查看可用模型”预览弹窗：纯只读展示，点选只关闭，
    // 不把模型写为当前模型。当前模型只在「模型设置」页设置。
    val previewProvider = settings.availableProviders().firstOrNull { it.id == state.providerModelsPreviewId }
    if (previewProvider != null) {
        ModelPickerDialog(
            provider = previewProvider,
            title = "查看可用模型",
            onDismiss = { onStateChange(state.copy(providerModelsPreviewId = null)) },
            onPick = { _, _ ->
                onStateChange(state.copy(providerModelsPreviewId = null))
            },
            onToggleFavorite = { model, _ ->
                onToggleFavoriteModel(previewProvider.id, model)
            },
            onCustomModelRequest = { },
            trustAllHttpsCertificates = settings.trustAllHttpsCertificates,
            api = providerModelsApi
        )
    }
}
