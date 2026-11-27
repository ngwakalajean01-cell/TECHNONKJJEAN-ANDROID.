package com.technonkjjean.app

import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PrivateAttachmentToolPage(
    tool: String,
    friends: List<Pair<String, String>>,
    onBack: () -> Unit,
    onSendText: (String) -> Unit,
    onSendSticker: (String) -> Unit,
    onChooseGif: () -> Unit
) {
    val blue = Color(0xFF1565C0)
    var question by remember(tool) { mutableStateOf("") }
    var optionOne by remember(tool) { mutableStateOf("") }
    var optionTwo by remember(tool) { mutableStateOf("") }
    var optionThree by remember(tool) { mutableStateOf("") }
    var optionFour by remember(tool) { mutableStateOf("") }
    var eventTitle by remember(tool) { mutableStateOf("") }
    var eventDate by remember(tool) { mutableStateOf("") }
    var eventPlace by remember(tool) { mutableStateOf("") }
    var eventDetails by remember(tool) { mutableStateOf("") }
    var locationText by remember(tool) { mutableStateOf("") }
    var locationStatus by remember(tool) { mutableStateOf("") }
    val context = LocalContext.current
    fun shareCurrentLocation() {
        try {
            val manager = context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager
            val provider = when {
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                else -> null
            }
            if (provider == null) { locationStatus = "Activez le GPS ou le réseau de localisation Android."; return }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                manager.getCurrentLocation(provider, null, context.mainExecutor) { location ->
                    if (location == null) locationStatus = "Position indisponible. Vous pouvez saisir une adresse ci-dessous."
                    else onSendText("📍 MA POSITION ACTUELLE\\nhttps://maps.google.com/?q=" + location.latitude + "," + location.longitude)
                }
            } else {
                val location = manager.getLastKnownLocation(provider)
                if (location == null) locationStatus = "Position récente indisponible. Saisissez une adresse ci-dessous."
                else onSendText("📍 DERNIÈRE POSITION DISPONIBLE\\nhttps://maps.google.com/?q=" + location.latitude + "," + location.longitude)
            }
        } catch (_: SecurityException) { locationStatus = "Autorisation de localisation refusée." }
        catch (_: Exception) { locationStatus = "Impossible de récupérer la position." }
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true || result[Manifest.permission.ACCESS_COARSE_LOCATION] == true) shareCurrentLocation()
        else locationStatus = "Autorisez la localisation pour partager votre position GPS."
    }
    fun requestCurrentLocation() {
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fine || coarse) shareCurrentLocation()
        else locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    val title = when (tool) {
        "gif" -> "GIF"
        "stickers" -> "AUTOCOLLANTS"
        "contacts" -> "PARTAGER UN CONTACT"
        "polls" -> "CRÉER UN SONDAGE"
        "events" -> "CRÉER UN ÉVÉNEMENT"
        "location" -> "PARTAGER UNE POSITION"
        else -> "PIÈCE JOINTE"
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFFF5F7FA))
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← RETOUR", color = blue) }
            Text(title, color = blue, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        when (tool) {
            "gif" -> {
                Text("Choisissez un GIF enregistré sur votre téléphone. Il sera envoyé dans cette conversation.")
                Button(onClick = onChooseGif, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = blue)) {
                    Text("CHOISIR UN GIF")
                }
                Text("Format accepté : GIF animé. Taille maximale : 20 Mo.", color = Color.DarkGray, fontSize = 12.sp)
            }
            "stickers" -> {
                Text("Sélectionnez un autocollant pour l'envoyer.")
                val stickers = listOf("😀", "😂", "🥰", "😍", "😘", "🤗", "😎", "🥳", "😭", "🙏", "👏", "👍", "❤️", "🔥", "🎉", "🌹", "💯", "🤝", "🙌", "💪", "😇", "🤔", "😴", "🤣")
                stickers.chunked(4).forEach { group ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { sticker ->
                            Card(modifier = Modifier.weight(1f).clickable { onSendSticker(sticker) }, colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(14.dp)) {
                                Text(sticker, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp), fontSize = 30.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        }
                        repeat(4 - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            "contacts" -> {
                Text("Choisissez un ami de votre liste pour partager ses coordonnées.")
                if (friends.isEmpty()) Text("Aucun contact TECHNONKJJEAN disponible.", color = Color.DarkGray)
                friends.forEach { (_, namePhone) ->
                    Card(modifier = Modifier.fillMaxWidth().clickable { onSendText("CONTACT PARTAGÉ\n" + namePhone) }, colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Text(namePhone, modifier = Modifier.padding(14.dp), color = Color(0xFF202124))
                    }
                }
            }
            "polls" -> {
                Text("Le sondage sera partagé dans la discussion. Les participants peuvent répondre avec le numéro de leur choix.")
                OutlinedTextField(question, { question = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Question du sondage") })
                OutlinedTextField(optionOne, { optionOne = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Choix 1") }, singleLine = true)
                OutlinedTextField(optionTwo, { optionTwo = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Choix 2") }, singleLine = true)
                OutlinedTextField(optionThree, { optionThree = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Choix 3 (facultatif)") }, singleLine = true)
                OutlinedTextField(optionFour, { optionFour = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Choix 4 (facultatif)") }, singleLine = true)
                Button(onClick = {
                    val choices = listOf(optionOne, optionTwo, optionThree, optionFour).map { it.trim() }.filter { it.isNotBlank() }
                    if (question.isNotBlank() && choices.size >= 2) {
                        val lines = choices.mapIndexed { index, value -> (index + 1).toString() + ". " + value }.joinToString("\n")
                        onSendText("📊 SONDAGE\n" + question.trim() + "\n" + lines)
                    }
                }, modifier = Modifier.fillMaxWidth(), enabled = question.isNotBlank() && optionOne.isNotBlank() && optionTwo.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = blue)) {
                    Text("ENVOYER LE SONDAGE")
                }
            }
            "events" -> {
                Text("Préparez une invitation et partagez-la dans la discussion.")
                OutlinedTextField(eventTitle, { eventTitle = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Nom de l'événement") })
                OutlinedTextField(eventDate, { eventDate = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Date et heure") })
                OutlinedTextField(eventPlace, { eventPlace = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Lieu") })
                OutlinedTextField(eventDetails, { eventDetails = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Détails (facultatif)") }, minLines = 2)
                Button(onClick = {
                    onSendText("📅 ÉVÉNEMENT\n" + eventTitle.trim() + "\nDate : " + eventDate.trim() + "\nLieu : " + eventPlace.trim() + "\n" + eventDetails.trim())
                }, modifier = Modifier.fillMaxWidth(), enabled = eventTitle.isNotBlank() && eventDate.isNotBlank() && eventPlace.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = blue)) {
                    Text("PARTAGER L'ÉVÉNEMENT")
                }
            }
            "location" -> {
                Text("Partagez votre position GPS actuelle ou saisissez une adresse / un lien Google Maps.")
                Button(onClick = { requestCurrentLocation() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = blue)) {
                    Text("UTILISER MA POSITION ACTUELLE")
                }
                if (locationStatus.isNotBlank()) Text(locationStatus, color = Color.DarkGray, fontSize = 12.sp)
                OutlinedTextField(locationText, { locationText = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Adresse ou lien de position (facultatif)") }, minLines = 2)
                Button(onClick = { onSendText("📍 POSITION PARTAGÉE\n" + locationText.trim()) }, modifier = Modifier.fillMaxWidth(), enabled = locationText.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = blue)) {
                    Text("ENVOYER L’ADRESSE")
                }
            }
        }
    }
}
