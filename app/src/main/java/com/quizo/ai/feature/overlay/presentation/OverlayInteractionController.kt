package com.quizo.ai.feature.overlay.presentation

import com.quizo.ai.feature.overlay.state.AutoRunState
import com.quizo.ai.platform.capture.CaptureLaunchMode
import com.quizo.ai.feature.overlay.state.OverlayUiState

import com.quizo.ai.feature.overlay.state.BubbleEvent
import com.quizo.ai.feature.overlay.state.BubbleSlot
import com.quizo.ai.feature.overlay.state.BubbleState
import com.quizo.ai.feature.overlay.state.BubbleStateMachine
import com.quizo.ai.core.debug.AppDebugLogStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal class OverlayInteractionController(
    private val uiState: MutableStateFlow<OverlayUiState>,
    private val bubbleStateMachine: BubbleStateMachine,
    private val openCropSheet: () -> Unit,
    private val capturePage: () -> Unit,
    private val sendCaptures: () -> Unit,
    private val exitMultiPageCaptureMode: () -> Unit,
    private val cancelActiveProcessing: () -> Unit,
    private val enterMultiPageCaptureMode: () -> Unit
) {
    private val tag = "QuizoOverlayInteraction"

    fun consumeAutoCompletedState() {
        val currentState = bubbleStateMachine.currentState
        AppDebugLogStore.d(tag, "consumeAutoCompletedState state=${uiState.value.autoRunState} bubble=${currentState::class.simpleName}")

        if (uiState.value.launchMode == CaptureLaunchMode.AUTO && uiState.value.autoRunState == AutoRunState.COMPLETED) {
            if (currentState is BubbleState.Copied ||
                (uiState.value.settings.automation.staticModeEnabled && currentState is BubbleState.ShowingLetters)
            ) {
                uiState.update { it.copy(autoRunState = AutoRunState.IDLE, pendingVibrationLetters = null) }
                bubbleStateMachine.forceState(BubbleState.Idle)
            } else {
                uiState.update { it.copy(autoRunState = AutoRunState.IDLE, pendingVibrationLetters = null) }
            }
        }
    }

    fun consumePendingVibrationLetters() {
        uiState.update { it.copy(pendingVibrationLetters = null) }
    }

    fun onBubbleTappedAfterLettersShown() {
        val currentState = bubbleStateMachine.currentState
        AppDebugLogStore.i(tag, "onBubbleTappedAfterLettersShown launchMode=${uiState.value.launchMode} bubble=${currentState::class.simpleName}")

        if (uiState.value.launchMode == CaptureLaunchMode.AUTO && currentState is BubbleState.ShowingLetters) {
            AppDebugLogStore.i(tag, "onBubbleTappedAfterLettersShown clearing letters and entering pending reset")
            bubbleStateMachine.dispatch(BubbleEvent.SingleTap)
        }
    }

    fun handleSingleTap(slot: BubbleSlot = BubbleSlot.PRIMARY) {
        val currentState = bubbleStateMachine.currentState
        AppDebugLogStore.i(tag, "handleSingleTap slot=$slot state=${currentState::class.simpleName}")

        when (currentState) {
            is BubbleState.MultiPageCapture -> {
                capturePage()
            }
            is BubbleState.MultiPageCapturing -> {
                AppDebugLogStore.i(tag, "handleSingleTap ignored, capturing in progress")
            }
            is BubbleState.MultiPageCaptureSuccess -> {
                AppDebugLogStore.i(tag, "handleSingleTap ignored, showing capture success")
            }
            is BubbleState.Copied -> {
                bubbleStateMachine.dispatch(BubbleEvent.SingleTap)
            }
            is BubbleState.Error -> {
                bubbleStateMachine.dispatch(BubbleEvent.SingleTap)
            }
            else -> {
                openCropSheet()
            }
        }
    }

    fun handleLongPress(slot: BubbleSlot = BubbleSlot.PRIMARY, anchorX: Int = 0, anchorY: Int = 0) {
        val currentState = bubbleStateMachine.currentState
        AppDebugLogStore.i(tag, "handleLongPress slot=$slot state=${currentState::class.simpleName} anchor=($anchorX,$anchorY)")

        when (currentState) {
            is BubbleState.MultiPageCapture -> {
                if (currentState.capturedBitmaps.isNotEmpty()) {
                    sendCaptures()
                }
            }
            is BubbleState.MultiPageCapturing -> {
                AppDebugLogStore.i(tag, "handleLongPress ignored, capturing in progress")
            }
            is BubbleState.MultiPageCaptureSuccess -> {
                if (currentState.capturedBitmaps.isNotEmpty()) {
                    sendCaptures()
                }
            }
            is BubbleState.Idle, is BubbleState.ShowingLetters,
            is BubbleState.Copied, is BubbleState.Error -> {
                enterMultiPageCaptureMode()
            }
            else -> {
                AppDebugLogStore.i(tag, "handleLongPress ignored in state=${currentState::class.simpleName}")
            }
        }
    }

    fun handleDoubleTap(slot: BubbleSlot = BubbleSlot.PRIMARY, anchorX: Int = 0, anchorY: Int = 0) {
        val currentState = bubbleStateMachine.currentState
        AppDebugLogStore.i(tag, "handleDoubleTap slot=$slot state=${currentState::class.simpleName}")

        when (currentState) {
            is BubbleState.MultiPageCapture,
            is BubbleState.MultiPageCapturing,
            is BubbleState.MultiPageCaptureSuccess -> {
                exitMultiPageCaptureMode()
            }
            is BubbleState.Processing -> {
                cancelActiveProcessing()
            }
            else -> {}
        }
    }
}
