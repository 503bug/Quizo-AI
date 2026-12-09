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

/**
 * 悬浮球槽位。
 *
 * 多悬浮窗功能已下线，屏幕上永远只有一颗球，所有动作都用 [PRIMARY]；
 * [SECONDARY] 仅为兼容旧数据/旧调用方保留，不再有 coordinator 创建第二颗球。
 */
internal enum class BubbleSlot {
    PRIMARY,
    /** 已下线：第二颗球。仅为兼容保留，永不新建，[OverlayBubbleCoordinator.centerOf] 回落到 PRIMARY。 */
    @Deprecated("第二颗球已下线，仅为兼容保留，永不新建")
    SECONDARY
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
    /** 当前这次动作是哪颗球发起的；状态只画在这颗球上。 */
    val activeSlot: BubbleSlot = BubbleSlot.PRIMARY,
) {
    /** 面板与结果卡片展示用，和真正跑的处理链路保持一致。 */
    internal val effectiveRoute: ProcessingRoute
        get() = settings.processingRoute

    /** 真正传给作答链路的设置。 */
    internal fun effectiveSettings(): AppSettings {
        return settings
    }
}
