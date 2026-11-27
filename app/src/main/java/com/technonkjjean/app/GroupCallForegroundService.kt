package com.technonkjjean.app
import android.app.*
import android.content.*
import android.os.*
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal class GroupCallForegroundService:Service(){
    companion object{const val ACTION_START="com.technonkjjean.app.GROUP_CALL_START";const val ACTION_STOP="com.technonkjjean.app.GROUP_CALL_STOP";private const val CHANNEL="group_audio_call_active";private const val ID=7301}
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action==ACTION_STOP){if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.N)stopForeground(STOP_FOREGROUND_REMOVE)else{@Suppress("DEPRECATION") stopForeground(true)};stopSelf();return START_NOT_STICKY}
        val nm=getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O)nm.createNotificationChannel(NotificationChannel(CHANNEL,"Appel audio de groupe en cours",NotificationManager.IMPORTANCE_LOW))
        val pi=PendingIntent.getActivity(this,ID,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        startForeground(ID,NotificationCompat.Builder(this,CHANNEL).setSmallIcon(applicationInfo.icon).setContentTitle("Appel audio de groupe").setContentText("TECHNONKJJEAN maintient votre connexion audio.").setCategory(Notification.CATEGORY_CALL).setOngoing(true).setContentIntent(pi).build())
        return START_NOT_STICKY
    }
}
internal class GroupCallActionReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent?){
        if(intent?.action!="com.technonkjjean.app.DECLINE_GROUP_CALL")return
        val id=intent.getStringExtra("group_call_id")?.takeIf{it.isNotBlank()}?:return
        IncomingCallRingtoneService.stop(context)
        val token=context.getSharedPreferences("technonkjjean_prefs",Context.MODE_PRIVATE).getString("SESSION_TOKEN",null)?.trim().orEmpty()
        if(token.isBlank())return
        val pendingResult = goAsync()
        Thread({
            var c:HttpURLConnection?=null
            try{
                c=(URL(BuildConfig.SUPABASE_URL.trimEnd('/')+"/rest/v1/rpc/private_decline_group_call").openConnection() as HttpURLConnection).apply{
                    requestMethod="POST";connectTimeout=15000;readTimeout=15000;doOutput=true
                    setRequestProperty("Content-Type","application/json");setRequestProperty("apikey",BuildConfig.SUPABASE_KEY);setRequestProperty("Authorization","Bearer ${BuildConfig.SUPABASE_KEY}")
                }
                val body=JSONObject().put("p_session_token",token).put("p_call_id",id)
                c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}
                if(c.responseCode in 200..299)c.inputStream?.use{it.readBytes()}else c.errorStream?.use{it.readBytes()}
            }catch(e:Exception){Log.e("GroupCall","Refus d'appel impossible.",e)}
            finally{
                c?.disconnect()
                IncomingCallRingtoneService.stop(context)
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(id.hashCode())
                pendingResult.finish()
            }
        },"group-call-decline").start()
    }
}
