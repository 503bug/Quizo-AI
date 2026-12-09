package com.quizo.ai.platform.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import com.quizo.ai.core.data.ScreenCaptureMethod
import com.quizo.ai.platform.capture.projection.MediaProjectionForegroundService
import com.quizo.ai.platform.capture.projection.ProjectionPermissionActivity
import com.quizo.ai.platform.capture.projection.ProjectionSessionManager
import com.quizo.ai.platform.capture.shizuku.ShellScreencap
import com.quizo.ai.platform.capture.shizuku.ShizukuAuthorizationManager
import com.quizo.ai.platform.capture.shizuku.ShizukuPermissionActivity
import com.quizo.ai.platform.capture.shizuku.ShizukuShellScreencap
import com.quizo.ai.platform.capture.shizuku.ShizukuUserServiceClient
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

internal sealed interface ScreenCaptureStartResult {
    data object Started : ScreenCaptureStartResult
    data class UserActionRequired(val message: String) : ScreenCaptureStartResult
    data class Failed(val message: String) : ScreenCaptureStartResult
}

internal interface ScreenCaptureBackend {
    val method: ScreenCaptureMethod
    val sessionActive: StateFlow<Boolean>

    fun hasActiveSession(): Boolean

    fun requestStart(context: Context, launchMode: CaptureLaunchMode): ScreenCaptureStartResult

    suspend fun captureLatestBitmap(context: Context): Bitmap

    fun stop(context: Context)
}

/** 等待用户在系统授权框里做出选择的上限；超时按既有失败形态落到截图报错。 */
private const val AUTHORIZATION_WAIT_TIMEOUT_MILLIS = 30_000L

/** 授权通过后等前台服务/授权回调把会话建立起来的宽限时间。 */
private const val SESSION_SETTLE_TIMEOUT_MILLIS = 10_000L

/** 轮询授权结果时每次等待用户选择信号的间隔。 */
private const val AUTHORIZATION_POLL_INTERVAL_MILLIS = 500L

internal object ScreenCaptureManager {
    private val backends: Map<ScreenCaptureMethod, ScreenCaptureBackend> = listOf(
        MediaProjectionCaptureBackend,
        ShizukuCaptureBackend
    ).associateBy(ScreenCaptureBackend::method)

    fun requestStart(
        context: Context,
        method: ScreenCaptureMethod,
        launchMode: CaptureLaunchMode
    ): ScreenCaptureStartResult = backend(method).requestStart(context, launchMode)

    suspend fun captureLatestBitmap(
        context: Context,
        method: ScreenCaptureMethod
    ): Bitmap = backend(method).captureLatestBitmap(context)

    fun stop(context: Context, method: ScreenCaptureMethod) {
        backend(method).stop(context)
    }

    /** 截屏会话是否已在内存中建立。悬浮球流程用它判断会话是否缺失。 */
    fun hasActiveSession(method: ScreenCaptureMethod): Boolean = backend(method).hasActiveSession()

    fun sessionActive(method: ScreenCaptureMethod): StateFlow<Boolean> = backend(method).sessionActive

    /**
     * 悬浮球/自动流程的截图入口。会话正常时与 [captureLatestBitmap] 完全一致；
     * 会话缺失时走现有授权入口 [requestStart] 拉起系统截屏授权框：
     * 用户同意并建立会话后继续本次截图（同一动作不丢、不重复触发）；
     * 用户拒绝/取消或授权迟迟没有结果时落到截图步骤，按既有失败形态报错。
     */
    suspend fun captureLatestBitmapWithAuthorization(
        context: Context,
        method: ScreenCaptureMethod,
        launchMode: CaptureLaunchMode
    ): Bitmap {
        if (hasActiveSession(method)) {
            return captureLatestBitmap(context, method)
        }
        return when (val result = requestStart(context, method, launchMode)) {
            ScreenCaptureStartResult.Started -> {
                val granted = withTimeoutOrNull(AUTHORIZATION_WAIT_TIMEOUT_MILLIS) {
                    awaitAuthorizationOutcome(method)
                } ?: false
                if (granted) {
                    // 授权框已通过，但建立会话（startForegroundService / 授权回调）是异步的，等它就绪。
                    withTimeoutOrNull(SESSION_SETTLE_TIMEOUT_MILLIS) {
                        sessionActive(method).first { it }
                    }
                }
                captureLatestBitmap(context, method)
            }
            is ScreenCaptureStartResult.UserActionRequired -> throw IllegalStateException(result.message)
            is ScreenCaptureStartResult.Failed -> throw IllegalStateException(result.message)
        }
    }

    /**
     * 等待用户在本应用拉起的系统授权框上做出选择。
     * 授权通过时两个后端都会把会话状态翻成 true（投影经前台服务、富乙经授权回调），
     * 所以会话就绪本身即代表通过；拒绝/取消只经 [CaptureAuthorizationSignal] 送达。
     */
    private suspend fun awaitAuthorizationOutcome(method: ScreenCaptureMethod): Boolean {
        while (true) {
            if (sessionActive(method).value) return true
            val denied = withTimeoutOrNull(AUTHORIZATION_POLL_INTERVAL_MILLIS) {
                CaptureAuthorizationSignal.await()
            }
            if (denied == false) return false
        }
    }

    private fun backend(method: ScreenCaptureMethod): ScreenCaptureBackend {
        return backends.getValue(method)
    }
}

/**
 * 最近一次系统截屏授权框（ProjectionPermissionActivity / ShizukuPermissionActivity）的选择结果。
 * 由授权 Activity 在既有结果处理里记录，供缺失会话的悬浮球流程等待。
 * 无缓冲通道：没有等待者时的结果直接丢弃，避免上一次授权的结果串到下一次流程。
 */
internal object CaptureAuthorizationSignal {
    private val channel = Channel<Boolean>(Channel.RENDEZVOUS)

    fun tryRecord(granted: Boolean) {
        channel.trySend(granted)
    }

    suspend fun await(): Boolean = channel.receive()
}

internal object MediaProjectionCaptureBackend : ScreenCaptureBackend {
    override val method: ScreenCaptureMethod = ScreenCaptureMethod.MEDIA_PROJECTION
    override val sessionActive: StateFlow<Boolean> = ProjectionSessionManager.sessionActive

    override fun hasActiveSession(): Boolean = ProjectionSessionManager.hasActiveSession()

    override fun requestStart(context: Context, launchMode: CaptureLaunchMode): ScreenCaptureStartResult {
        context.startActivity(
            Intent(context, ProjectionPermissionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(CaptureLaunchContract.EXTRA_LAUNCH_MODE, launchMode.name)
            }
        )
        return ScreenCaptureStartResult.Started
    }

    override suspend fun captureLatestBitmap(context: Context): Bitmap {
        return ProjectionSessionManager.captureLatestBitmap()
    }

    override fun stop(context: Context) {
        context.stopService(
            Intent(context, MediaProjectionForegroundService::class.java).apply {
                action = MediaProjectionForegroundService.ACTION_STOP
            }
        )
    }
}

internal object ShizukuCaptureBackend : ScreenCaptureBackend {
    override val method: ScreenCaptureMethod = ScreenCaptureMethod.SHIZUKU_ADB
    override val sessionActive: StateFlow<Boolean> = ShizukuAuthorizationManager.authorized

    override fun hasActiveSession(): Boolean = ShizukuAuthorizationManager.authorized.value

    override fun requestStart(context: Context, launchMode: CaptureLaunchMode): ScreenCaptureStartResult {
        if (!Shizuku.pingBinder()) {
            return ScreenCaptureStartResult.Failed("Shizuku 未运行，请先启动 Shizuku 服务。")
        }
        context.startActivity(
            Intent(context, ShizukuPermissionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(CaptureLaunchContract.EXTRA_LAUNCH_MODE, launchMode.name)
            }
        )
        return ScreenCaptureStartResult.Started
    }

    override suspend fun captureLatestBitmap(context: Context): Bitmap {
        if (!Shizuku.pingBinder()) {
            error("Shizuku 未运行，请先启动 Shizuku 服务。")
        }
        if (Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            ShizukuAuthorizationManager.setAuthorized(false)
            error("Shizuku 尚未授权，请重新启动悬浮球完成授权。")
        }
        ShizukuAuthorizationManager.setAuthorized(true)
        return ShellScreencap.captureBitmap(ShizukuShellScreencap)
    }

    override fun stop(context: Context) {
        ShizukuUserServiceClient.invalidate()
    }
}
