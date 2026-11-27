package com.technonkjjean.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat

/**
 * Sonnerie d'appel entrante répétée. Les alertes de messages n'utilisent jamais ce service.
 * Arrêtée par l'action Accepter/Refuser ou automatiquement après 60 secondes.
 */
internal class IncomingCallRingtoneService : Service() {
    companion object {
        const val ACTION_START = "com.technonkjjean.app.INCOMING_CALL_RING_START"
        const val ACTION_STOP = "com.technonkjjean.app.INCOMING_CALL_RING_STOP"
        private const val CHANNEL_ID = "incoming_call_ringtone_service"
        private const val NOTIFICATION_ID = 7392
        private const val MAX_RING_MS = 60_000L
    }

    private var ringtone: Ringtone? = null
    private val handler = Handler(Looper.getMainLooper())
    private val stopTask = Runnable { stopRinging() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRinging()
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        val ongoing = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle("Appel entrant")
            .setContentText("Votre téléphone sonne")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setSilent(true)
            .build()
        startForeground(NOTIFICATION_ID, ongoing)

        stopRinging()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ringtone = uri?.let { RingtoneManager.getRingtone(applicationContext, it) }
            ringtone?.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ringtone?.isLooping = true
            }
            ringtone?.play()
        } catch (_: Exception) {
            // La notification d'appel reste visible même si le téléphone ne fournit aucune sonnerie.
        }

        handler.removeCallbacks(stopTask)
        handler.postDelayed(stopTask, MAX_RING_MS)
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Service de sonnerie des appels",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { setSound(null, null); setShowBadge(false) }
            )
        }
    }

    private fun stopRinging() {
        handler.removeCallbacks(stopTask)
        try { ringtone?.stop() } catch (_: Exception) {}
        ringtone = null
    }

    override fun onDestroy() {
        stopRinging()
        super.onDestroy()
    }
}

/** Arrête d'abord la sonnerie, puis ouvre l'écran d'appel avec ses données. */
internal class IncomingCallActionReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: android.content.Context, intent: Intent?) {
        if (intent?.action != "com.technonkjjean.app.ACCEPT_INCOMING_CALL") return
        context.stopService(Intent(context, IncomingCallRingtoneService::class.java).setAction(IncomingCallRingtoneService.ACTION_STOP))
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            intent.extras?.let { putExtras(it) }
        }
        context.startActivity(open)
    }
}
