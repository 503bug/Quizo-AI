package com.quizo.ai.feature.overlay.window

import android.content.Context
import android.view.WindowManager
import com.quizo.ai.core.data.AppSettings
import com.quizo.ai.feature.overlay.state.BubbleSlot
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

/**
 * 管理屏幕上悬浮球窗口的创建/更新/销毁。
 *
 * 多悬浮窗功能已下线：这里永远只创建/更新 PRIMARY 一颗球，原来的 SECONDARY
 * （第二颗球）创建分支与第二个手势 sink 参数已删除。旧数据里的槽位信息
 * （[BubbleSlot.SECONDARY]）仅为兼容保留，见该枚举的废弃说明。
 */
internal class OverlayBubbleCoordinator(
    private val context: Context,
    private val windowManager: WindowManager,
    private val primarySink: BubbleGestureSink,
    private val settingsProvider: () -> AppSettings,
    private val isStaticModeEnabled: () -> Boolean
) {
    private val primaryController = BubbleWindowController(
        context = context,
        windowManager = windowManager,
        onSingleTap = primarySink.onSingleTap,
        onDoubleTap = primarySink.onDoubleTap,
        onLongPress = primarySink.onLongPress,
        onLongPressHaptic = primarySink.onLongPressHaptic,
        isStaticModeEnabled = isStaticModeEnabled,
        bubbleAppearanceSettings = { settingsProvider().automation.bubbleAppearance },
        slotName = "primary"
    )

    /** 把唯一的球挂上窗口。 */
    fun attach() {
        primaryController.show()
    }

    /**
     * 根据 UI 状态更新悬浮球外观。
     *
     * 只有一颗球，所有状态都画在它上面。
     */
    fun update(state: OverlayUiState) {
        primaryController.update(state.bubbleState, state.launchMode)
    }

    /** 移除悬浮球窗口。 */
    fun destroy() {
        primaryController.destroy()
    }

    /**
     * 返回槽位球的屏幕中心坐标。
     *
     * 第二颗球已下线：[BubbleSlot.SECONDARY] 一律回落到 PRIMARY（唯一的球）。
     */
    @Suppress("DEPRECATION")
    fun centerOf(slot: BubbleSlot): Pair<Int, Int>? {
        return when (slot) {
            BubbleSlot.PRIMARY, BubbleSlot.SECONDARY -> primaryController.getBubbleCenter()
        }
    }
}
