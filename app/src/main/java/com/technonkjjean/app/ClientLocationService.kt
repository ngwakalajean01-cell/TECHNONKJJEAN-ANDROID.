package com.technonkjjean.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ClientLocationService : Service(), LocationListener {

    companion object {
        const val ACTION_START = "com.technonkjjean.app.LOCATION_START"
        const val ACTION_CAPTURE_ONCE = "com.technonkjjean.app.LOCATION_CAPTURE_ONCE"
        const val ACTION_STOP = "com.technonkjjean.app.LOCATION_STOP"

        private const val CHANNEL_ID = "technonkjjean_location_tracking"
        private const val NOTIFICATION_ID = 73104
        private const val PREFS_NAME = "technonkjjean_prefs"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var locationManager: LocationManager
    private var updatesRequested = false
    private val activeProviders = mutableSetOf<String>()
    private val retryHandler = Handler(Looper.getMainLooper())
    private var captureOnce = false
    private var captureInProgress = false
    private val captureTimeoutRunnable = Runnable {
        if (captureOnce && !captureInProgress) {
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean("LOCATION_SYNCED", false)
                .putString("LOCATION_SYNC_MESSAGE", "Aucune position obtenue dans le délai imparti. Réessayez lorsque le GPS est disponible.")
                .apply()
            stopTracking()
            stopSelf()
        }
    }

    private val retryRunnable = object : Runnable {
        override fun run() {
            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

            if (!prefs.getBoolean("location_confirmed", false) ||
                !prefs.getBoolean("location_background_enabled", false) ||
                !hasLocationPermission() ||
                !hasBackgroundPermission()
            ) {
                prefs.edit()
                    .putString(
                        "LOCATION_SYNC_MESSAGE",
                        "Le suivi en arrière-plan est désactivé. Votre première position enregistrée est conservée."
                    )
                    .apply()
                stopTracking()
                stopSelf()
                return
            }

            try {
                ensureLocationUpdates()
            } catch (_: Exception) {
            }

            retryHandler.postDelayed(this, 15_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val action = intent?.action

        if (action == ACTION_STOP) {
            prefs.edit()
                .putBoolean("location_background_enabled", false)
                .putString(
                    "LOCATION_SYNC_MESSAGE",
                    "Le suivi permanent a été arrêté. La première position enregistrée est conservée."
                )
                .apply()
            stopTracking()
            stopSelf()
            return START_NOT_STICKY
        }

        captureOnce = action == ACTION_CAPTURE_ONCE
        captureInProgress = false

        if (!prefs.getBoolean("location_confirmed", false) ||
            !hasLocationPermission()
        ) {
            stopTracking()
            stopSelf()
            return START_NOT_STICKY
        }

        if (!captureOnce &&
            (!prefs.getBoolean("location_background_enabled", false) ||
             !hasBackgroundPermission())
        ) {
            prefs.edit()
                .putString(
                    "LOCATION_SYNC_MESSAGE",
                    "Le suivi permanent nécessite votre accord et l'autorisation Android en arrière-plan."
                )
                .apply()
            stopTracking()
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }

            ensureLocationUpdates()

            if (captureOnce) {
                retryHandler.removeCallbacks(retryRunnable)
                retryHandler.removeCallbacks(captureTimeoutRunnable)
                retryHandler.postDelayed(captureTimeoutRunnable, 45_000L)
                return START_NOT_STICKY
            }

            retryHandler.removeCallbacks(retryRunnable)
            retryHandler.postDelayed(retryRunnable, 15_000L)
        } catch (_: SecurityException) {
            stopTracking()
            stopSelf()
            return START_NOT_STICKY
        } catch (_: Exception) {
            stopTracking()
            stopSelf()
            return START_NOT_STICKY
        }

        return START_STICKY
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarse = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        return fine || coarse
    }

    private fun hasBackgroundPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Suivi de localisation",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Indique lorsque le partage de position TECHNONKJJEAN est actif."
                setShowBadge(false)
            }

            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, ClientLocationService::class.java).apply {
            action = ACTION_STOP
        }

        val stopPendingIntent = PendingIntent.getService(
            this,
            73105,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("TECHNONKJJEAN — Position partagée")
            .setContentText("Le suivi de votre position est actif.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Arrêter le partage",
                stopPendingIntent
            )
            .build()
    }

    private fun ensureLocationUpdates() {
        if (!hasLocationPermission()) return

        val enabledProviders = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        ).filter { provider ->
            try {
                locationManager.isProviderEnabled(provider)
            } catch (_: Exception) {
                false
            }
        }.toSet()

        if (enabledProviders == activeProviders) return

        try {
            locationManager.removeUpdates(this)
        } catch (_: Exception) {
        }

        activeProviders.clear()
        updatesRequested = false

        var newestLocation: Location? = null

        for (provider in enabledProviders) {
            try {
                locationManager.requestLocationUpdates(
                    provider,
                    10_000L,
                    20f,
                    this,
                    Looper.getMainLooper()
                )
                activeProviders.add(provider)

                val lastLocation = try {
                    locationManager.getLastKnownLocation(provider)
                } catch (_: Exception) {
                    null
                }

                if (lastLocation != null &&
                    (newestLocation == null ||
                     lastLocation.time > newestLocation!!.time)
                ) {
                    newestLocation = lastLocation
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }

        updatesRequested = activeProviders.isNotEmpty()
        newestLocation?.let { onLocationChanged(it) }
    }

    override fun onLocationChanged(location: Location) {
        if (!hasLocationPermission()) {
            stopTracking()
            stopSelf()
            return
        }

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        if (!prefs.getBoolean("location_confirmed", false)) {
            stopTracking()
            stopSelf()
            return
        }

        if (captureOnce && captureInProgress) return
        if (captureOnce) {
            captureInProgress = true
            retryHandler.removeCallbacks(captureTimeoutRunnable)
        }

        // Conserver localement la première position, même si le réseau échoue.
        prefs.edit()
            .putString("location_latitude", location.latitude.toString())
            .putString("location_longitude", location.longitude.toString())
            .putBoolean("LOCATION_SYNCED", false)
            .putString("LOCATION_SYNC_MESSAGE", "Position capturée. Transmission au serveur en cours.")
            .apply()

        serviceScope.launch {
            val sent = transmitClientLocation(
                prefs,
                location.latitude,
                location.longitude,
                location.time
            )

            if (sent) {
                prefs.edit()
                    .putString("location_latitude", location.latitude.toString())
                    .putString("location_longitude", location.longitude.toString())
                    .putBoolean("LOCATION_SYNCED", true)
                    .apply()
            }

            if (captureOnce) {
                stopTracking()
                stopSelf()
            }
        }
    }

    override fun onProviderDisabled(provider: String) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("LOCATION_SYNCED", false)
            .putString(
                "LOCATION_SYNC_MESSAGE",
                "Un fournisseur de localisation est désactivé. Le service recherche une autre source et reprendra automatiquement dès que possible."
            )
            .apply()

        try {
            ensureLocationUpdates()
        } catch (_: Exception) {
        }
    }

    override fun onProviderEnabled(provider: String) {
        try {
            ensureLocationUpdates()
        } catch (_: Exception) {
        }
    }

    @Deprecated("Deprecated by Android")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {
    }

    private fun stopTracking() {
        retryHandler.removeCallbacks(retryRunnable)
        retryHandler.removeCallbacks(captureTimeoutRunnable)

        try {
            locationManager.removeUpdates(this)
        } catch (_: Exception) {
        }

        activeProviders.clear()
        updatesRequested = false
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        stopTracking()
        serviceScope.cancel()
        super.onDestroy()
    }
}
