package com.technonkjjean.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Sonnerie continue : arrêtée à la réponse, au refus ou à la fin côté appelant. */
internal class IncomingCallRingtoneService : Service() {
    companion object {
        const val ACTION_START = "com.technonkjjean.app.INCOMING_CALL_RING_START"
        private const val CHANNEL = "incoming_call_ringtone_service"
        private const val NOTIFICATION_ID = 7402
        private const val EXTRA_CALL_ID = "incoming_ring_call_id"
        private const val EXTRA_CALLER = "incoming_ring_caller"
        private const val EXTRA_TYPE = "incoming_ring_type"
        private const val EXTRA_GROUP = "incoming_ring_group"
        private const val EXTRA_CONVERSATION = "incoming_ring_conversation"

        fun start(context: Context, callId: String, caller: String, type: String, group: Boolean, conversationId: String = "") {
            if (callId.isBlank()) return
            val intent = Intent(context, IncomingCallRingtoneService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_CALLER, caller)
                putExtra(EXTRA_TYPE, type)
                putExtra(EXTRA_GROUP, group)
                putExtra(EXTRA_CONVERSATION, conversationId)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                else context.startService(intent)
            } catch (_: Exception) { }
        }

        fun stop(context: Context) {
            try { context.stopService(Intent(context, IncomingCallRingtoneService::class.java)) }
            catch (_: Exception) { }
        }
    }

    private var player: MediaPlayer? = null
    private var activeCallId = ""
    @Volatile private var monitorActive = false
    private var statusThread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START) return START_NOT_STICKY
        val callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
        if (callId.isBlank()) { stopSelf(); return START_NOT_STICKY }
        if (activeCallId == callId && player?.isPlaying == true) return START_NOT_STICKY

        stopRinging()
        activeCallId = callId
        val caller = intent.getStringExtra(EXTRA_CALLER).orEmpty().ifBlank { "Votre contact" }
        val type = intent.getStringExtra(EXTRA_TYPE).orEmpty()
        val group = intent.getBooleanExtra(EXTRA_GROUP, false)
        val conversationId = intent.getStringExtra(EXTRA_CONVERSATION).orEmpty()

        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, "Sonnerie des appels entrants", NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Sonnerie maintenue jusqu'à la réponse ou la fin de l'appel"
                setSound(null, null)
                enableVibration(false)
            })
        }
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle(if (group) "Appel audio de groupe" else if (type == "video") "Appel vidéo entrant" else "Appel vocal entrant")
            .setContentText("$caller vous appelle — sonnerie active")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)
        startRinging()
        startStatusMonitor(callId, group, conversationId)
        return START_NOT_STICKY
    }

    private fun startRinging() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
                setDataSource(this@IncomingCallRingtoneService, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (_: Exception) { stopRinging() }
    }

    private fun startStatusMonitor(callId: String, group: Boolean, conversationId: String) {
        val token = getSharedPreferences("technonkjjean_prefs", Context.MODE_PRIVATE)
            .getString("SESSION_TOKEN", null)?.trim().orEmpty()
        if (token.isBlank()) return
        monitorActive = true
        statusThread = Thread({
            while (monitorActive && activeCallId == callId) {
                var connection: HttpURLConnection? = null
                try {
                    val rpc = if (group) "private_get_incoming_group_call_status" else "get_private_call_status"
                    connection = (URL(BuildConfig.SUPABASE_URL.trimEnd('/') + "/rest/v1/rpc/" + rpc)
                        .openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 8000
                        readTimeout = 8000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
                        setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_KEY}")
                    }
                    val body = JSONObject().put("p_session_token", token).put("p_call_id", callId)
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    if (connection.responseCode in 200..299) {
                        val response = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                        val ended = if (group) {
                            response.optString("call_status") != "active" ||
                                response.optString("participant_status") in setOf("joined", "declined", "left", "rejected")
                        } else {
                            response.optString("status") in setOf("accepted", "connected", "rejected", "cancelled", "missed", "failed", "ended", "declined", "expired")
                        }
                        if (ended) {
                            monitorActive = false
                            stopSelf()
                            break
                        }
                    }
                } catch (_: Exception) {
                    // Une coupure réseau ne doit pas arrêter prématurément la sonnerie.
                } finally {
                    connection?.disconnect()
                }
                try { Thread.sleep(1400) } catch (_: InterruptedException) { break }
            }
        }, "incoming-call-status-monitor").apply { isDaemon = true; start() }
    }

    private fun stopRinging() {
        monitorActive = false
        try { statusThread?.interrupt() } catch (_: Exception) { }
        statusThread = null
        try { player?.stop() } catch (_: Exception) { }
        try { player?.release() } catch (_: Exception) { }
        player = null
        activeCallId = ""
    }

    override fun onDestroy() {
        stopRinging()
        super.onDestroy()
    }
}
