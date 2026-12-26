package com.technonkjjean.app
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun GroupAudioCallScreen(groupName:String,callerName:String,status:String,message:String,
    participantNames:List<String>,connectedCount:Int,microphoneEnabled:Boolean,incoming:Boolean,
    canEndCall:Boolean,onAccept:()->Unit,onDecline:()->Unit,onToggleMicrophone:()->Unit,
    onLeave:()->Unit,onEnd:()->Unit) {
    Column(Modifier.fillMaxSize().background(Color(0xFF102027)).padding(22.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.SpaceBetween) {
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Text("APPEL AUDIO DE GROUPE",color=Color(0xFFB2DFDB),fontSize=13.sp,fontWeight=FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            Text(groupName.ifBlank{"Groupe privé"},color=Color.White,fontSize=25.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(if(incoming) "$callerName vous appelle" else when(status) {
                "connected"->"Connecté · $connectedCount participant(s) audio"
                "ended"->"Appel terminé";"failed"->"Connexion interrompue";else->"Connexion audio en cours…"
            },color=Color(0xFFE0F2F1),fontSize=15.sp,textAlign=TextAlign.Center)
            if(message.isNotBlank()){Spacer(Modifier.height(8.dp));Text(message,color=Color(0xFFB0BEC5),fontSize=13.sp,textAlign=TextAlign.Center)}
        }
        Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),colors=CardDefaults.cardColors(containerColor=Color(0xFF1D343D))) {
            Column(Modifier.padding(16.dp)) {
                Text("Participants présents",color=Color.White,fontWeight=FontWeight.Bold,fontSize=16.sp)
                Spacer(Modifier.height(10.dp))
                if(participantNames.isEmpty()) Text(if(incoming)callerName else "En attente des membres du groupe…",color=Color(0xFFCFD8DC))
                else Column { participantNames.distinct().take(12).forEach { name ->
                    Text("●  $name",color=Color(0xFFE0F2F1),modifier=Modifier.padding(vertical=5.dp),fontSize=14.sp)
                } }
            }
        }
        if(incoming) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            Button(onClick=onDecline,modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFB3261E))){Text("Refuser")}
            Button(onClick=onAccept,modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF168B55))){Text("Accepter")}
        } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
            Button(onClick=onToggleMicrophone,modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF455A64))){Text(if(microphoneEnabled)"🎙 Micro" else "🔇 Muet")}
            Button(onClick=if(canEndCall)onEnd else onLeave,modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFB3261E))){Text(if(canEndCall)"Terminer" else "Quitter")}
        }
    }
}
