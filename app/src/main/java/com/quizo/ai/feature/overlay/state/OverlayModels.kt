package com.quizo.ai.feature.overlay.state

import android.graphics.Bitmap
import androidx.compose.ui.unit.dp
import com.quizo.ai.feature.overlay.state.BubbleState
import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.core.model.ProcessingResult
import com.quizo.ai.core.model.ProcessingRoute
import com.quizo.ai.platform.capture.CaptureLaunchMode

internal val SheetDockOffset = 88.dp
internal val PanelHandleYOffset = 38.dp
internal const val SheetAnimationDurationMs = 260

internal enum class OverlaySheetMode {
    CROP,
    RESULT
}

internal enum class AutoRunState {
    IDLE,
    RUNNING,
    COMPLETED
}

internal data class OverlayUiState(
    val settings: AppSettings = AppSettings(),
    val screenshot: Bitmap? = null,
    val selectedBitmap: Bitmap? = null,
    val liveOcrText: String = "",
    val liveAnswerText: String = "",
    val result: ProcessingResult? = null,
    val error: String? = null,
    val working: Boolean = false,
    val sheetVisible: Boolean = false,
    val sheetMode: OverlaySheetMode = OverlaySheetMode.CROP,
    val launchMode: CaptureLaunchMode = CaptureLaunchMode.NORMAL,
    val autoRunState: AutoRunState = AutoRunState.IDLE,
    val autoCopiedLabel: String? = null,
    val pendingVibrationLetters: String? = null,
    val bubbleState: BubbleState = BubbleState.Idle,
) {
    /** 面板与结果卡片展示用，和真正跑的处理链路保持一致。 */
    internal val effectiveRoute: ProcessingRoute
        get() = settings.processingRoute

    /** 真正传给作答链路的设置。 */
    internal fun effectiveSettings(): AppSettings {
        return settings
    }
}
