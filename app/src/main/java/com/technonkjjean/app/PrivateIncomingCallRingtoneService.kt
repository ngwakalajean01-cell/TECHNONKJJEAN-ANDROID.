package com.technonkjjean.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

class PrivateIncomingCallRingtoneService : Service() {
    companion object {
        private const val TAG = "PrivateCallRingtone"
        private const val ACTION_START = "com.technonkjjean.app.action.START_INCOMING_CALL"
        private const val ACTION_STOP = "com.technonkjjean.app.action.STOP_INCOMING_CALL"
        private const val CHANNEL_ID = "private_incoming_call_ringing"
        private const val NOTIFICATION_ID = 74031
        private const val PREFS = "technonkjjean_prefs"
        private const val SESSION_TOKEN = "SESSION_TOKEN"

        fun start(context: Context, callId: String, callType: String, callerId: String, callerName: String = "Votre contact") {
            if (callId.isBlank()) return
            val intent = Intent(context, PrivateIncomingCallRingtoneService::class.java).apply {
                action = ACTION_START
                putExtra("call_id", callId)
                putExtra("call_type", if (callType == "video") "video" else "audio")
                putExtra("caller_id", callerId)
                putExtra("caller_name", callerName)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
        }

        fun stop(context: Context, callId: String = "") {
            val intent = Intent(context, PrivateIncomingCallRingtoneService::class.java).apply {
                action = ACTION_STOP
                putExtra("call_id", callId)
            }
            context.startService(intent)
        }
    }

    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeCallId = ""
    private var sessionToken = ""
    private var monitor: Thread? = null
    private val running = AtomicBoolean(false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Sonnerie des appels privés", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Sonnerie continue jusqu'à acceptation, refus ou fin de l'appel"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 900, 450, 900, 450)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val requestedId = intent.getStringExtra("call_id").orEmpty()
            if (requestedId.isBlank() || requestedId == activeCallId) stopRinging()
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) return START_NOT_STICKY

        val callId = intent.getStringExtra("call_id").orEmpty()
        if (callId.isBlank()) { stopSelf(); return START_NOT_STICKY }
        if (activeCallId == callId && running.get()) return START_NOT_STICKY
        activeCallId = callId
        sessionToken = getSharedPreferences(PREFS, MODE_PRIVATE).getString(SESSION_TOKEN, "").orEmpty()
        val type = intent.getStringExtra("call_type").orEmpty()
        val name = intent.getStringExtra("caller_name").orEmpty().ifBlank { "Votre contact" }

        val callActivityIntent = Intent(this, MainActivity::class.java).apply {
            setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("private_call_open_incoming", true)
            putExtra("private_call_id", callId)
            putExtra("private_call_type", type)
        }
        val pending = PendingIntent.getActivity(this, callId.hashCode(), callActivityIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder.setSmallIcon(applicationInfo.icon)
            .setContentTitle(if (type == "video") "Appel vidéo entrant" else "Appel vocal entrant")
            .setContentText("$name vous appelle — sonnerie en cours")
            .setCategory(Notification.CATEGORY_CALL)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setPriority(Notification.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setFullScreenIntent(pending, true)
            .setContentIntent(pending)
            .setVibrate(longArrayOf(0, 900, 450, 900, 450))
            .build()

        startForeground(NOTIFICATION_ID, notification)
        startLoopingRingtone()
        acquireWakeLock()
        monitorCallStatus(callId)
        return START_NOT_STICKY
    }

    private fun startLoopingRingtone() {
        runCatching {
            player?.release()
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            val mp = MediaPlayer()
            mp.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build())
            mp.setDataSource(this, uri)
            mp.isLooping = true
            mp.prepare()
            mp.start()
            player = mp
        }.onFailure { Log.e(TAG, "Impossible de lancer la sonnerie continue.", it) }
    }

    private fun acquireWakeLock() {
        runCatching {
            val power = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TECHNONKJJEAN:IncomingCall").apply {
                setReferenceCounted(false)
                acquire(180000L)
            }
        }.onFailure { Log.w(TAG, "Wake lock indisponible.", it) }
    }

    private fun monitorCallStatus(callId: String) {
        if (running.getAndSet(true)) return
        monitor = Thread({
            while (running.get() && activeCallId == callId) {
                val status = requestCallStatus(callId)
                if (status in setOf("accepted", "connected", "rejected", "cancelled", "missed", "failed", "ended")) {
                    stopRinging()
                    break
                }
                try { Thread.sleep(1800L) } catch (_: InterruptedException) { break }
            }
        }, "private-call-status-monitor").apply { isDaemon = true; start() }
    }

    private fun requestCallStatus(callId: String): String {
        var connection: HttpURLConnection? = null
        return try {
            val url = BuildConfig.SUPABASE_URL.trimEnd('/') + "/rest/v1/rpc/get_private_call_status"
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 7000
                readTimeout = 7000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
                setRequestProperty("Authorization", "Bearer " + BuildConfig.SUPABASE_KEY)
            }
            val payload = JSONObject().put("p_session_token", sessionToken).put("p_call_id", callId)
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode !in 200..299) return ""
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).optString("status")
        } catch (error: Exception) {
            Log.w(TAG, "État de l'appel non vérifié pendant la sonnerie.", error)
            ""
        } finally {
            connection?.disconnect()
        }
    }

    private fun stopRinging() {
        running.set(false)
        monitor?.interrupt()
        monitor = null
        runCatching { player?.stop(); player?.release() }
        player = null
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
        wakeLock = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running.set(false)
        monitor?.interrupt()
        runCatching { player?.stop(); player?.release() }
        player = null
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
        wakeLock = null
        super.onDestroy()
    }
}
