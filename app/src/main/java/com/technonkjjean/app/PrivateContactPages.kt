package com.technonkjjean.app

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun PrivateContactProfilePage(
    name: String,
    phone: String,
    photo: Bitmap?,
    green: Color,
    onBack: () -> Unit,
    onManage: () -> Unit,
    onEphemeral: () -> Unit,
    onClear: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color.White)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← Retour", color = green, fontSize = 17.sp) }
            Text(
                "FICHE DU CONTACT",
                modifier = Modifier.weight(1f),
                color = green,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        }
        HorizontalDivider(color = Color(0xFFE8ECE9))
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(22.dp))
            if (photo != null) {
                Image(
                    bitmap = photo.asImageBitmap(),
                    contentDescription = "Photo du contact",
                    modifier = Modifier.size(112.dp).clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text("👤", fontSize = 76.sp)
            }
            Spacer(Modifier.height(14.dp))
            Text(name.ifBlank { "Contact privé" }, color = Color(0xFF17231C), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(phone.ifBlank { "Numéro non disponible" }, color = Color.Gray, fontSize = 15.sp)
            Spacer(Modifier.height(28.dp))
            ContactActionCard("Bloquer / supprimer cette personne", "Gérer ce contact", green, onManage)
            ContactActionCard("Messages éphémères", "Choisir une durée pour cette conversation", green, onEphemeral)
            ContactActionCard("Supprimer notre discussion", "Gérer les messages de cette discussion", green, onClear)
        }
    }
}

@Composable
internal fun PrivateContactChoicePage(
    title: String,
    subtitle: String,
    options: List<Pair<String, String>>,
    green: Color,
    onBack: () -> Unit,
    onSelect: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(Color.White)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← Retour", color = green, fontSize = 17.sp) }
            Text(title, modifier = Modifier.weight(1f), color = green, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        HorizontalDivider(color = Color(0xFFE8ECE9))
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
        ) {
            Text(subtitle, color = Color.Gray, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            options.forEach { (key, label) ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFF7FAF8))
                ) {
                    TextButton(
                        onClick = { onSelect(key) },
                        modifier = Modifier.fillMaxWidth().padding(10.dp)
                    ) {
                        Text(label, modifier = Modifier.fillMaxWidth(), color = Color(0xFF202820), fontSize = 16.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PrivateContactEphemeralPage(
    selectedSeconds: Int,
    saving: Boolean,
    feedback: String,
    green: Color,
    onBack: () -> Unit,
    onSelect: (Int) -> Unit
) {
    val options = listOf(
        86400 to "24 heures",
        151200 to "42 heures",
        2592000 to "30 jours",
        259200 to "72 heures",
        0 to "Non"
    )
    Column(modifier = Modifier.fillMaxSize().background(Color.White)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← Retour", color = green, fontSize = 17.sp) }
            Text("MESSAGES ÉPHÉMÈRES", modifier = Modifier.weight(1f), color = green, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        HorizontalDivider(color = Color(0xFFE8ECE9))
        Column(modifier = Modifier.fillMaxSize().padding(18.dp)) {
            Text("Choisir la durée souhaitée pour cette conversation", color = Color.Gray)
            Spacer(Modifier.height(12.dp))
            options.forEach { (seconds, label) ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start
                ) {
                    RadioButton(
                        selected = selectedSeconds == seconds,
                        onClick = { if (!saving) onSelect(seconds) },
                        enabled = !saving
                    )
                    Text(label, color = Color(0xFF202820), fontSize = 16.sp)
                }
            }
            if (saving) Text("Enregistrement…", color = green)
            if (feedback.isNotBlank()) Text(feedback, color = Color(0xFFB3261E), fontSize = 13.sp)
        }
    }
}

@Composable
private fun ContactActionCard(
    title: String,
    description: String,
    green: Color,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF7FAF8))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, color = green, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(description, color = Color.Gray, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onClick,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = green)
            ) { Text("Ouvrir") }
        }
    }
}
