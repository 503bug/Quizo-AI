package com.quizo.ai.feature.overlay.service

import com.quizo.ai.core.debug.AppDebugLogStore
import com.quizo.ai.feature.overlay.presentation.OverlayViewModel
import com.quizo.ai.feature.overlay.state.AutoRunState
import com.quizo.ai.feature.overlay.state.OverlayUiState
import com.quizo.ai.feature.overlay.window.OverlayBubbleCoordinator
import com.quizo.ai.feature.overlay.window.PanelWindowController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class OverlayStateObserver(
    private val scope: CoroutineScope,
    private val viewModel: OverlayViewModel,
    private val bubbles: OverlayBubbleCoordinator,
    private val panelWindowController: PanelWindowController
) {
    private val logTag = "QuizoOverlayState"
    private var completionResetJob: Job? = null
    private var lastHandledCompletionId: String? = null

    fun start(): Job {
        return scope.launch {
            viewModel.uiState.collect { state ->
                AppDebugLogStore.d(
                    logTag,
                    "uiState launchMode=${state.launchMode} autoRunState=${state.autoRunState} bubble=${state.bubbleState::class.simpleName} sheetVisible=${state.sheetVisible} working=${state.working} resultId=${state.result?.id} error=${state.error}"
                )
                bubbles.update(state)
                if (state.sheetVisible) {
                    panelWindowController.showOrUpdate(state.sheetMode)
                } else {
                    panelWindowController.hideWithAnimation()
                }
                scheduleCompletionReset(state)
            }
        }
    }

    fun stop() {
        completionResetJob?.cancel()
        completionResetJob = null
    }

    private fun scheduleCompletionReset(state: OverlayUiState) {
        if (state.autoRunState != AutoRunState.COMPLETED) {
            completionResetJob?.cancel()
            completionResetJob = null
            return
        }
        val completionId = state.result?.id ?: return
        if (completionId == lastHandledCompletionId) return
        lastHandledCompletionId = completionId
        completionResetJob?.cancel()
        completionResetJob = scope.launch {
            delay(AUTO_COMPLETED_VISIBLE_MS)
            viewModel.consumeAutoCompletedState()
        }
    }

    private companion object {
        const val AUTO_COMPLETED_VISIBLE_MS = 2800L
    }
}
