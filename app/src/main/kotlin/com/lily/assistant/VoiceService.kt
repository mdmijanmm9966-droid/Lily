package com.lily.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps Lili alive while the screen is off or another app is open: a foreground service with a notification
 * (Mute / Sleep / Stop buttons) and a CPU wake lock. The conversation itself is still run by [Assistant].
 */
class VoiceService : Service() {
    companion object {
        private const val CHANNEL = "lili_voice"
        private const val NOTIF_ID = 7
        const val ACT_MUTE = "com.lily.assistant.MUTE"
        const val ACT_SLEEP = "com.lily.assistant.SLEEP"
        const val ACT_STOP = "com.lily.assistant.STOP"

        fun begin(c: Context) {
            try { c.startForegroundService(Intent(c, VoiceService::class.java)) } catch (_: Exception) {}
        }

        fun end(c: Context?) {
            if (c == null) return
            try { c.stopService(Intent(c, VoiceService::class.java)) } catch (_: Exception) {}
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Lili voice", NotificationManager.IMPORTANCE_LOW))
        try {
            val pm = getSystemService(PowerManager::class.java)
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lili:voice").also { it.acquire(6 * 60 * 60 * 1000L) }
        } catch (_: Exception) {}
        scope.launch {
            AppState.status.collect { s -> nm.notify(NOTIF_ID, build(s)); Bubble.refresh() }
        }
        scope.launch { AppState.muted.collect { Bubble.refresh() } }
        Bubble.serviceUp = true
        Bubble.sync(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = build(AppState.status.value)
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(NOTIF_ID, n)
        when (intent?.action) {
            ACT_MUTE -> Assistant.toggleMute()
            ACT_SLEEP -> Assistant.sleep()
            ACT_STOP -> Assistant.stop()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Bubble.serviceUp = false
        Bubble.hide()
        scope.cancel()
        try { wake?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun action(act: String, code: Int): PendingIntent =
        PendingIntent.getService(
            this, code, Intent(this, VoiceService::class.java).setAction(act),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    @Suppress("DEPRECATION")
    private fun build(status: String): Notification {
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Lili")
            .setContentText(status)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_lock_silent_mode, "মিউট", action(ACT_MUTE, 1))
            .addAction(android.R.drawable.ic_media_pause, "স্লিপ", action(ACT_SLEEP, 2))
            .addAction(android.R.drawable.ic_delete, "স্টপ", action(ACT_STOP, 3))
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            b.setContentIntent(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
        return b.build()
    }
}
