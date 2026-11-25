package com.technonkjjean.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

class ClientLocationBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return

        val prefs = context.getSharedPreferences(
            "technonkjjean_prefs",
            Context.MODE_PRIVATE
        )

        if (!prefs.getBoolean("location_confirmed", false)) return

        // Le suivi après redémarrage exige un accord explicite du client.
        if (!prefs.getBoolean("location_background_enabled", false)) return

        val fineGranted = context.checkSelfPermission(
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarseGranted = context.checkSelfPermission(
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!fineGranted && !coarseGranted) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val backgroundGranted = context.checkSelfPermission(
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

            if (!backgroundGranted) return
        }

        val serviceIntent = Intent(
            context,
            ClientLocationService::class.java
        ).apply {
            action = ClientLocationService.ACTION_START
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                androidx.core.content.ContextCompat.startForegroundService(
                    context,
                    serviceIntent
                )
            } else {
                context.startService(serviceIntent)
            }
        } catch (_: Exception) {
            prefs.edit()
                .putBoolean("LOCATION_SYNCED", false)
                .putString(
                    "LOCATION_SYNC_MESSAGE",
                    "Le suivi reprendra lorsque Android permettra le redémarrage du service."
                )
                .apply()
        }
    }
}
