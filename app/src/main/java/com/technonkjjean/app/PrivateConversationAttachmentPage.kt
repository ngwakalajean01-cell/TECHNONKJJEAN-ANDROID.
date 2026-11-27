package com.technonkjjean.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun PrivateConversationAttachmentPage(
    tool: String,
    green: Color,
    onBack: () -> Unit,
    onSendText: (String) -> Unit,
    onPickGif: () -> Unit,
    onPickSticker: () -> Unit,
    onPickContact: () -> Unit,
    onPickLocation: () -> Unit
) {
    var title by remember(tool) { mutableStateOf("") }
    var detail by remember(tool) { mutableStateOf("") }
    var extra by remember(tool) { mutableStateOf("") }
    val emojis = listOf("😀", "😂", "🥰", "😍", "😎", "😭", "🙏", "👍", "❤️", "🎉", "🔥", "👏")
    val heading = when (tool) {
        "gif" -> "GIF"
        "stickers" -> "AUTOCOLLANTS"
        "contacts" -> "PARTAGER UN CONTACT"
        "polls" -> "CRÉER UN SONDAGE"
        "events" -> "CRÉER UN ÉVÉNEMENT"
        else -> "PARTAGER UNE POSITION"
    }
    Column(
        modifier = Modifier.fillMaxSize().background(Color.White)
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onBack) { Text("← Retour", color = green) }
            Text(heading, color = green, fontSize = 18.sp)
        }
        when (tool) {
            "gif" -> {
                Text("Choisissez un fichier GIF animé à joindre à cette conversation.")
                Button(onClick = onPickGif, modifier = Modifier.fillMaxWidth()) { Text("Choisir un GIF") }
            }
            "stickers" -> {
                Text("Choisissez une image d'autocollant depuis votre téléphone ou utilisez un autocollant rapide.")
                Button(onClick = onPickSticker, modifier = Modifier.fillMaxWidth()) { Text("CHOISIR UNE IMAGE AUTOCOLLANT") }
                emojis.chunked(4).forEach { line ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        line.forEach { emoji -> TextButton(onClick = { onSendText("STICKER:$emoji") }) { Text(emoji, fontSize = 30.sp) } }
                    }
                }
            }
            "contacts" -> {
                Text("Choisissez un contact de votre téléphone ou saisissez ses coordonnées.")
                Button(onClick = onPickContact, modifier = Modifier.fillMaxWidth()) { Text("CHOISIR DANS MES CONTACTS") }
                OutlinedTextField(title, { title = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Nom du contact") }, singleLine = true)
                OutlinedTextField(detail, { detail = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Numéro de téléphone") }, singleLine = true)
                OutlinedTextField(extra, { extra = it }, modifier = Modifier.fillMaxWidth(), label = { Text("E-mail (facultatif)") }, singleLine = true)
                Button(onClick = { if (title.isNotBlank() && detail.isNotBlank()) onSendText("CONTACT PARTAGÉ\nNom : $title\nTéléphone : $detail\nE-mail : $extra") }, enabled = title.isNotBlank() && detail.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Partager le contact") }
            }
            "polls" -> {
                Text("Créez un sondage. Séparez les choix par des virgules.")
                OutlinedTextField(title, { title = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Question du sondage") })
                OutlinedTextField(detail, { detail = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Choix (ex. Oui, Non)") })
                Button(onClick = { if (title.isNotBlank() && detail.split(",").count { it.isNotBlank() } >= 2) onSendText("SONDAGE\n$title\nChoix : " + detail.split(",").map { it.trim() }.filter { it.isNotBlank() }.joinToString(" • ")) }, enabled = title.isNotBlank() && detail.split(",").count { it.isNotBlank() } >= 2, modifier = Modifier.fillMaxWidth()) { Text("Envoyer le sondage") }
            }
            "events" -> {
                Text("Préparez les informations de l'événement.")
                OutlinedTextField(title, { title = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Nom de l'événement") })
                OutlinedTextField(detail, { detail = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Date et heure") })
                OutlinedTextField(extra, { extra = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Lieu (facultatif)") })
                Button(onClick = { if (title.isNotBlank() && detail.isNotBlank()) onSendText("ÉVÉNEMENT\n$title\nDate : $detail\nLieu : $extra") }, enabled = title.isNotBlank() && detail.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Partager l'événement") }
            }
            else -> {
                Text("Ouvrez votre application de cartes pour choisir un lieu, ou saisissez directement une adresse.")
                Button(onClick = onPickLocation, modifier = Modifier.fillMaxWidth()) { Text("OUVRIR LES CARTES") }
                OutlinedTextField(title, { title = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Adresse ou lien de position") })
                OutlinedTextField(detail, { detail = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Précision (facultatif)") })
                Button(onClick = { if (title.isNotBlank()) onSendText("POSITION PARTAGÉE\n$title\n$detail") }, enabled = title.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Partager la position") }
            }
        }
    }
}
