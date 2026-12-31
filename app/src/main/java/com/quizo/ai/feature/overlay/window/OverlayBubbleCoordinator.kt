package com.quizo.ai.feature.overlay.window

import android.content.Context
import android.view.WindowManager
import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.feature.overlay.state.OverlayUiState

/**
 * 悬浮球手势回调集合。
 *
 * 由 [OverlayBubbleCoordinator] 在创建窗口时把具体手势（单击/双击/长按/长按震动）
 * 转成这些回调；谁消费由 Service 层决定（目前统一接到 OverlayViewModel）。
 */
internal class BubbleGestureSink(
    val onSingleTap: () -> Unit,
    val onDoubleTap: () -> Unit,
    val onLongPress: () -> Unit,
    val onLongPressHaptic: () -> Unit
)

/** 管理屏幕上唯一悬浮球窗口的创建/更新/销毁。 */
internal class OverlayBubbleCoordinator(
    private val context: Context,
    private val windowManager: WindowManager,
    private val gestureSink: BubbleGestureSink,
    private val settingsProvider: () -> AppSettings,
    private val isStaticModeEnabled: () -> Boolean
) {
    private val controller = BubbleWindowController(
        context = context,
        windowManager = windowManager,
        onSingleTap = gestureSink.onSingleTap,
        onDoubleTap = gestureSink.onDoubleTap,
        onLongPress = gestureSink.onLongPress,
        onLongPressHaptic = gestureSink.onLongPressHaptic,
        isStaticModeEnabled = isStaticModeEnabled,
        bubbleAppearanceSettings = { settingsProvider().automation.bubbleAppearance }
    )

    /** 把悬浮球挂上窗口。 */
    fun attach() {
        controller.show()
    }

    /** 根据 UI 状态更新悬浮球外观。 */
    fun update(state: OverlayUiState) {
        controller.update(state.bubbleState, state.launchMode)
    }

    /** 移除悬浮球窗口。 */
    fun destroy() {
        controller.destroy()
    }

    /** 返回悬浮球的屏幕中心坐标。 */
    fun center(): Pair<Int, Int>? = controller.getBubbleCenter()
}
