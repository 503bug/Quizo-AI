package com.quizo.ai.feature.overlay.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.app.Service
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.NotificationCompat
import com.quizo.ai.R
import com.quizo.ai.core.data.AutomationSettings
import com.quizo.ai.core.debug.AppDebugLogStore
import com.quizo.ai.core.model.AutomationActionRecord
import com.quizo.ai.core.model.AutomationActionType
import kotlinx.coroutines.delay

internal fun OverlayService.buildNotification(mainActivityIntent: Intent): Notification {
    val openIntent = PendingIntent.getActivity(
        this,
        0,
        mainActivityIntent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
    return NotificationCompat.Builder(this, OverlayService.CHANNEL_ID)
        .setContentTitle(getString(R.string.overlay_notification_title))
        .setContentText(getString(R.string.overlay_notification_text))
        .setSmallIcon(R.mipmap.ic_launcher_round)
        .setContentIntent(openIntent)
        .setOngoing(true)
        .build()
}

internal fun OverlayService.notifyAutomationCompleted(action: AutomationActionRecord, mainActivityIntent: Intent) {
    val content = when (action.type) {
        AutomationActionType.SET_CLIPBOARD -> getString(R.string.overlay_automation_copied_answer, action.text)
        AutomationActionType.SHOW_BUBBLE_LETTERS -> getString(R.string.overlay_automation_answer, action.text)
    }
    val notification = NotificationCompat.Builder(this, OverlayService.AUTOMATION_CHANNEL_ID)
        .setContentTitle(getString(R.string.overlay_automation_done_title))
        .setContentText(content)
        .setStyle(NotificationCompat.BigTextStyle().bigText(content))
        .setSmallIcon(R.mipmap.ic_launcher_round)
        .setAutoCancel(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                1,
                mainActivityIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        )
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()
    NotificationManagerCompat.from(this).notify(
        OverlayService.AUTOMATION_COMPLETE_NOTIFICATION_ID,
        notification
    )
}

internal fun OverlayService.vibrateShort() {
    vibrateShort(30L)
}

internal fun OverlayService.vibrateShort(durationMs: Long) {
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = getSystemService(VibratorManager::class.java)
            val vibrator = vibratorManager?.defaultVibrator
            if (vibrator == null || !vibrator.hasVibrator()) {
                AppDebugLogStore.i("QuizoOverlayService", "vibrateShort skipped: no vibrator on device")
                return
            }
            vibrator.vibrate(
                VibrationEffect.createOneShot(
                    durationMs,
                    VibrationEffect.DEFAULT_AMPLITUDE
                )
            )
        } else {
            @Suppress("DEPRECATION")
            val vibrator = getSystemService(Service.VIBRATOR_SERVICE) as? Vibrator
            if (vibrator == null || !vibrator.hasVibrator()) {
                AppDebugLogStore.i("QuizoOverlayService", "vibrateShort skipped: no vibrator on device")
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(
                    VibrationEffect.createOneShot(
                        durationMs,
                        VibrationEffect.DEFAULT_AMPLITUDE
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(durationMs)
            }
        }
        AppDebugLogStore.d("QuizoOverlayService", "vibrateShort triggered")
    }.onFailure { error ->
        AppDebugLogStore.e("QuizoOverlayService", "vibrateShort failed", error)
    }
}

internal suspend fun OverlayService.vibrateLetters(
    text: String,
    settings: AutomationSettings
) {
    AppDebugLogStore.i("QuizoOverlayService", "vibrateLetters text=$text")
    text.uppercase().forEachIndexed { index, ch ->
        val count = ch.code - 'A'.code + 1
        if (count <= 0) return@forEachIndexed
        repeat(count) { pulseIndex ->
            vibrateShort()
            if (pulseIndex != count - 1) {
                delay(settings.staticIntraLetterGapMs.toLong())
            }
        }
        if (index != text.lastIndex) {
            delay(settings.staticInterLetterGapMs.toLong())
        }
    }
}

internal fun OverlayService.createNotificationChannel() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val overlayChannel = NotificationChannel(
        OverlayService.CHANNEL_ID,
        "Quizo Overlay",
        NotificationManager.IMPORTANCE_LOW
    )
    val automationChannel = NotificationChannel(
        OverlayService.AUTOMATION_CHANNEL_ID,
        "Quizo Automation",
        NotificationManager.IMPORTANCE_DEFAULT
    )
    getSystemService(NotificationManager::class.java).apply {
        createNotificationChannel(overlayChannel)
        createNotificationChannel(automationChannel)
    }
}
