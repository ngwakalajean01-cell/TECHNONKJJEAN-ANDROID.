package com.technonkjjean.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal object PrivateCallPushRegistration {
    private const val TAG = "PrivateCallPush"
    private const val PREFS = "technonkjjean_prefs"
    private const val SESSION_TOKEN = "SESSION_TOKEN"

    fun register(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sessionToken = prefs.getString(SESSION_TOKEN, null)?.trim().orEmpty()

        if (sessionToken.isBlank()) {
            Log.w(TAG, "Enregistrement ignoré : aucune session disponible.")
            return
        }

        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { fcmToken ->
                if (fcmToken.isNullOrBlank()) {
                    Log.e(TAG, "Firebase a retourné un jeton vide.")
                    return@addOnSuccessListener
                }

                Thread({
                    var connection: HttpURLConnection? = null
                    try {
                        val url = BuildConfig.SUPABASE_URL.trimEnd('/') +
                            "/rest/v1/rpc/register_private_call_push_token"

                        connection = (URL(url).openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            connectTimeout = 15000
                            readTimeout = 15000
                            doOutput = true
                            setRequestProperty("Content-Type", "application/json")
                            setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
                            setRequestProperty(
                                "Authorization",
                                "Bearer ${BuildConfig.SUPABASE_KEY}"
                            )
                        }

                        val payload = JSONObject()
                            .put("p_session_token", sessionToken)
                            .put("p_fcm_token", fcmToken)
                            .put("p_platform", "android")

                        connection.outputStream.use {
                            it.write(payload.toString().toByteArray(Charsets.UTF_8))
                        }

                        val status = connection.responseCode
                        if (status in 200..299) {
                            connection.inputStream?.use { it.readBytes() }
                            Log.i(TAG, "Jeton d'appareil enregistré sur Supabase (HTTP $status).")
                        } else {
                            connection.errorStream?.use { it.readBytes() }
                            Log.e(TAG, "Échec de l'enregistrement Supabase (HTTP $status).")
                        }
                    } catch (error: Exception) {
                        Log.e(
                            TAG,
                            "Erreur réseau pendant l'enregistrement (${error.javaClass.simpleName})."
                        )
                    } finally {
                        connection?.disconnect()
                    }
                }, "private-call-push-registration").start()
            }
            .addOnFailureListener { error ->
                Log.e(
                    TAG,
                    "Impossible d'obtenir le jeton Firebase (${error.javaClass.simpleName})."
                )
            }
    }
}
class PrivateCallFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        PrivateCallPushRegistration.register(this)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)

        val data = message.data

        // Notifications des menus Tous les services et Bible.
        if (data["menu_notification_open"] == "true") {
            val eventId = data["notification_event_id"]?.takeIf { it.isNotBlank() } ?: return
            val menuKey = data["menu_key"]?.takeIf { it in setOf("services", "bible") } ?: return
            val eventType = data["notification_type"].orEmpty()
            val prefs = getSharedPreferences("technonkjjean_prefs", Context.MODE_PRIVATE)
            val enabled = when {
                menuKey == "bible" -> prefs.getBoolean("notify_bible", true)
                eventType.startsWith("service_payment_") ||
                    eventType == "service_request_status" ||
                    eventType == "service_request_received" ->
                    prefs.getBoolean("notify_service_status", true)
                else -> prefs.getBoolean("notify_services", true)
            }
            if (!enabled) return
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return

            val seenKey = "menu_notification_seen_" + eventId
            if (prefs.getBoolean(seenKey, false)) return
            val title = data["notification_title"]?.takeIf { it.isNotBlank() } ?: "TECHNONKJJEAN"
            val body = data["notification_body"]?.takeIf { it.isNotBlank() } ?: "Une mise à jour est disponible."

            val channelId = "client_menu_notifications"
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    channelId,
                    "Services et Bible",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Notifications des services, des demandes ADM et des mises à jour de la Bible"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    setShowBadge(true)
                }
                manager.createNotificationChannel(channel)
            }

            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("menu_notification_open", true)
                putExtra("menu_key", menuKey)
                putExtra("notification_title", title)
                putExtra("notification_body", body)
                putExtra("notification_route", data["notification_route"].orEmpty())
                putExtra("notification_entity_id", data["notification_entity_id"].orEmpty())
                putExtra("notification_event_id", eventId)
            }
            val pendingIntent = PendingIntent.getActivity(
                this,
                eventId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, channelId)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }.setSmallIcon(applicationInfo.icon)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setCategory(Notification.CATEGORY_EVENT)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPriority(Notification.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            manager.notify(eventId.hashCode(), notification)
            prefs.edit().putBoolean(seenKey, true).apply()
            return
        }

if(data["group_call"]=="true"){
            val callId=data["call_id"]?.takeIf{it.isNotBlank()}?:return
            val conversationId=data["conversation_id"]?.takeIf{it.isNotBlank()}?:return
            val callerId=data["caller_user_id"].orEmpty()
            val callerName=data["caller_name"]?.takeIf{it.isNotBlank()}?:"Un membre du groupe"
            IncomingCallRingtoneService.start(this, callId, callerName, "audio", true, conversationId)
            val nm=getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel="private_group_incoming_calls_continuous"
            if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O) nm.createNotificationChannel(NotificationChannel(channel,"Appels audio de groupe",NotificationManager.IMPORTANCE_HIGH).apply{
                description="Appels audio entrants des groupes TECHNONKJJEAN";lockscreenVisibility=Notification.VISIBILITY_PUBLIC;enableVibration(true);setSound(null,null)
            })
            val open=Intent(this,MainActivity::class.java).apply{
                flags=Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("group_call_open_incoming",true);putExtra("group_call_id",callId);putExtra("group_call_conversation_id",conversationId)
                putExtra("group_call_caller_id",callerId);putExtra("group_call_caller_name",callerName)
            }
            val accept=PendingIntent.getActivity(this,callId.hashCode()+1,open,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val declineIntent=Intent(this,GroupCallActionReceiver::class.java).apply{action="com.technonkjjean.app.DECLINE_GROUP_CALL";putExtra("group_call_id",callId)}
            val decline=PendingIntent.getBroadcast(this,callId.hashCode()+2,declineIntent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notification=NotificationCompat.Builder(this,channel).setSmallIcon(applicationInfo.icon)
                .setContentTitle("Appel audio de groupe").setContentText("$callerName appelle le groupe.")
                .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setAutoCancel(true).setContentIntent(accept)
                .addAction(0,"Refuser",decline).addAction(0,"Accepter",accept).build()
            nm.notify(callId.hashCode(),notification);return
        }

        //

        // Invitation à une discussion privée : notification distincte des messages et des appels.
        if (data["private_access_request_open"] == "true") {
            val requestId = data["private_access_request_id"]
                ?.takeIf { it.isNotBlank() } ?: return
            val senderName = data["private_access_request_sender_name"]
                ?.takeIf { it.isNotBlank() } ?: "Un contact"
            val channelId = "private_access_requests"
            val manager = getSystemService(
                android.content.Context.NOTIFICATION_SERVICE
            ) as android.app.NotificationManager

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val channel = android.app.NotificationChannel(
                    channelId,
                    "Demandes d’accès aux discussions",
                    android.app.NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alertes lorsqu’une personne demande l’autorisation de discuter"
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
                    setShowBadge(true)
                }
                manager.createNotificationChannel(channel)
            }

            val intent = android.content.Intent(this, MainActivity::class.java).apply {
                flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("private_access_request_open", true)
                putExtra("private_access_request_id", requestId)
                putExtra("private_access_request_sender_name", senderName)
            }

            val pendingIntent = android.app.PendingIntent.getActivity(
                this,
                requestId.hashCode(),
                intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_IMMUTABLE
            )

            val notification = if (
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
            ) {
                android.app.Notification.Builder(this, channelId)
            } else {
                @Suppress("DEPRECATION")
                android.app.Notification.Builder(this)
            }.setSmallIcon(applicationInfo.icon)
                .setContentTitle("🛑 ALERTE ET DEMANDE D'ACCÈS")
                .setContentText("$senderName souhaite discuter avec vous.")
                .setCategory(android.app.Notification.CATEGORY_MESSAGE)
                .setVisibility(android.app.Notification.VISIBILITY_PRIVATE)
                .setPriority(android.app.Notification.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            manager.notify(requestId.hashCode(), notification)
            return
        }

        // Notification des messages privés, sans exposer leur contenu.
        if (data["private_message_open"] == "true") {
            val conversationId = data["private_conversation_id"]
                ?.takeIf { it.isNotBlank() } ?: return
            val messageId = data["private_message_id"]
                ?.takeIf { it.isNotBlank() } ?: return
            val messageType = data["private_message_type"]
                ?.takeIf { it in setOf("text", "image", "video", "file", "audio") }
                ?: return

            val manager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "private_messages"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    channelId,
                    "Messages privés",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Notifications des nouveaux messages privés"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    setShowBadge(true)
                }
                manager.createNotificationChannel(channel)
            }

            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("private_message_open", true)
                putExtra("private_conversation_id", conversationId)
                putExtra("private_message_id", messageId)
                putExtra("private_message_type", messageType)
            }

            val pendingIntent = PendingIntent.getActivity(
                this,
                messageId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
            )

            val notificationText = when (messageType) {
                "audio" -> "Vous avez reçu un message audio."
                "image" -> "Vous avez reçu une photo."
                "video" -> "Vous avez reçu une vidéo."
                "file" -> "Vous avez reçu un fichier."
                else -> "Vous avez reçu un nouveau message."
            }

            val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, channelId)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }
                .setSmallIcon(applicationInfo.icon)
                .setContentTitle("Nouveau message privé")
                .setContentText(notificationText)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPriority(Notification.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            manager.notify(messageId.hashCode(), notification)
            return
        }

        // Traitement des appels entrants existant : conservé.
        val callId = data["call_id"]?.takeIf { it.isNotBlank() } ?: return
        val callType = data["call_type"]?.takeIf { it == "video" } ?: "audio"
        val callerId = data["caller_user_id"].orEmpty()
        val callerName = data["caller_name"]?.takeIf { it.isNotBlank() }
            ?: "Votre contact"
        IncomingCallRingtoneService.start(this, callId, callerName, callType, false)

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "private_incoming_calls"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Appels privés entrants",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications des appels audio et vidéo privés"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(true)
            }
            manager.createNotificationChannel(channel)
        }

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("private_call_open_incoming", true)
            putExtra("private_call_id", callId)
            putExtra("private_call_type", callType)
            putExtra("private_call_caller_id", callerId)
            putExtra("private_call_caller_name", callerName)
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            callId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }.setSmallIcon(applicationInfo.icon)
            .setContentTitle(if (callType == "video") "Appel vidéo entrant" else "Appel audio entrant")
            .setContentText("$callerName vous appelle")
            .setCategory(Notification.CATEGORY_CALL)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setPriority(Notification.PRIORITY_MAX)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        manager.notify(callId.hashCode(), notification)
    }
}
