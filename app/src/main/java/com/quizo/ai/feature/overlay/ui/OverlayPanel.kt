package com.quizo.ai.feature.overlay.ui

import com.quizo.ai.feature.overlay.presentation.OverlayViewModel

import com.quizo.ai.feature.overlay.state.OverlaySheetMode

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

@Composable
internal fun OverlayPanel(
    viewModel: OverlayViewModel,
    onDismiss: () -> Unit,
    panelHeightPx: Int = 0
) {
    val uiState by viewModel.uiState.collectAsState()
    when (uiState.sheetMode) {
        OverlaySheetMode.CROP -> {
            CropOverlaySheet(
                uiState = uiState,
                onClose = onDismiss,
                onConfirm = viewModel::process,
                panelHeightPx = panelHeightPx
            )
        }

        OverlaySheetMode.RESULT -> {
            ResultOverlaySheet(
                uiState = uiState,
                onClose = onDismiss,
                panelHeightPx = panelHeightPx,
                onRegenerate = viewModel::regenerateCurrentResult
            )
        }
    }
}
