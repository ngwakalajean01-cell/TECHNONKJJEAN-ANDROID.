package com.technonkjjean.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
    var optionThree by remember(tool) { mutableStateOf("") }
    var optionFour by remember(tool) { mutableStateOf("") }
    var locationStatus by remember(tool) { mutableStateOf("") }
    val context = LocalContext.current
    val emojis = listOf("😀", "😂", "🥰", "😍", "😎", "😭", "🙏", "👍", "❤️", "🎉", "🔥", "👏")
    val heading = when (tool) {
        "gif" -> "GIF"
        "stickers" -> "AUTOCOLLANTS"
        "contacts" -> "PARTAGER UN CONTACT"
        "polls" -> "CRÉER UN SONDAGE"
        "events" -> "CRÉER UN ÉVÉNEMENT"
        else -> "PARTAGER UNE POSITION"
    }

    fun shareCurrentLocation() {
        try {
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val provider = when {
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                else -> null
            }
            if (provider == null) {
                locationStatus = "Activez le GPS ou la localisation réseau Android."
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                manager.getCurrentLocation(provider, null, context.mainExecutor) { location ->
                    if (location == null) {
                        locationStatus = "Position indisponible. Saisissez une adresse ou réessayez."
                    } else {
                        onSendText(
                            "📍 POSITION ACTUELLE\nhttps://maps.google.com/?q=${location.latitude},${location.longitude}"
                        )
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val location = manager.getLastKnownLocation(provider)
                if (location == null) {
                    locationStatus = "Aucune position récente. Saisissez une adresse ou réessayez."
                } else {
                    onSendText(
                        "📍 DERNIÈRE POSITION CONNUE\nhttps://maps.google.com/?q=${location.latitude},${location.longitude}"
                    )
                }
            }
        } catch (_: SecurityException) {
            locationStatus = "Autorisation de localisation refusée."
        } catch (_: Exception) {
            locationStatus = "Impossible de récupérer la position. Vous pouvez saisir une adresse."
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            shareCurrentLocation()
        } else {
            locationStatus = "Autorisez la localisation pour partager votre position GPS."
        }
    }

    fun requestCurrentLocation() {
        val fineGranted = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarseGranted = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (fineGranted || coarseGranted) {
            shareCurrentLocation()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Color.White)
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onBack) { Text("← Retour", color = green) }
            Text(heading, color = green, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        when (tool) {
            "gif" -> {
                Text("Sélectionnez un fichier GIF animé dans votre téléphone. Il sera joint à la conversation.")
                Button(onClick = onPickGif, modifier = Modifier.fillMaxWidth()) { Text("Choisir un GIF animé") }
                Text("Le fichier sélectionné apparaîtra dans la conversation avant l'envoi.", color = Color.Gray, fontSize = 12.sp)
            }
            "stickers" -> {
                Text("Choisissez un autocollant rapide ou une image depuis votre téléphone.")
                Button(onClick = onPickSticker, modifier = Modifier.fillMaxWidth()) { Text("Choisir une image autocollant") }
                emojis.chunked(4).forEach { line ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        line.forEach { emoji ->
                            TextButton(onClick = { onSendText("STICKER:$emoji") }) {
                                Text(emoji, fontSize = 30.sp)
                            }
                        }
                    }
                }
            }
            "contacts" -> {
                Text("Choisissez un contact enregistré sur le téléphone ou saisissez ses coordonnées.")
                Button(onClick = onPickContact, modifier = Modifier.fillMaxWidth()) {
                    Text("Choisir dans mes contacts")
                }
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Nom du contact") }, singleLine = true
                )
                OutlinedTextField(
                    value = detail, onValueChange = { detail = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Téléphone") }, singleLine = true
                )
                OutlinedTextField(
                    value = extra, onValueChange = { extra = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("E-mail (facultatif)") }, singleLine = true
                )
                Button(
                    onClick = {
                        onSendText("👤 CONTACT PARTAGÉ\nNom : ${title.trim()}\nTéléphone : ${detail.trim()}\nE-mail : ${extra.trim()}")
                    },
                    enabled = title.isNotBlank() && detail.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Préparer le contact") }
            }
            "polls" -> {
                Text("Saisissez une question et au moins deux choix. Le sondage sera envoyé comme message dans cette conversation.")
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Question du sondage") }
                )
                OutlinedTextField(
                    value = detail, onValueChange = { detail = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Choix 1") }, singleLine = true
                )
                OutlinedTextField(
                    value = extra, onValueChange = { extra = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Choix 2") }, singleLine = true
                )
                OutlinedTextField(
                    value = optionThree, onValueChange = { optionThree = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Choix 3 (facultatif)") }, singleLine = true
                )
                OutlinedTextField(
                    value = optionFour, onValueChange = { optionFour = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Choix 4 (facultatif)") }, singleLine = true
                )
                val choices = listOf(detail, extra, optionThree, optionFour).map { it.trim() }.filter { it.isNotBlank() }
                Button(
                    onClick = {
                        val lines = choices.mapIndexed { index, choice -> "${index + 1}. $choice" }.joinToString("\n")
                        onSendText("📊 SONDAGE\n${title.trim()}\n$lines\nRépondez avec le numéro de votre choix.")
                    },
                    enabled = title.isNotBlank() && detail.isNotBlank() && extra.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Préparer le sondage") }
            }
            "events" -> {
                Text("Préparez une invitation à partager dans la discussion.")
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Nom de l'événement") }
                )
                OutlinedTextField(
                    value = detail, onValueChange = { detail = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Date et heure") }
                )
                OutlinedTextField(
                    value = extra, onValueChange = { extra = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Lieu") }
                )
                OutlinedTextField(
                    value = optionThree, onValueChange = { optionThree = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Détails (facultatif)") }
                )
                Button(
                    onClick = {
                        onSendText("📅 ÉVÉNEMENT\n${title.trim()}\nDate et heure : ${detail.trim()}\nLieu : ${extra.trim()}\nDétails : ${optionThree.trim()}")
                    },
                    enabled = title.isNotBlank() && detail.isNotBlank() && extra.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Préparer l'invitation") }
            }
            else -> {
                Text("Partagez votre position GPS actuelle ou saisissez une adresse / un lien de carte.")
                Button(onClick = { requestCurrentLocation() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Utiliser ma position GPS actuelle")
                }
                if (locationStatus.isNotBlank()) {
                    Text(locationStatus, color = Color(0xFFB3261E), fontSize = 12.sp)
                }
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Adresse ou lien de position") }, minLines = 2
                )
                OutlinedTextField(
                    value = detail, onValueChange = { detail = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Précision (facultatif)") }
                )
                Button(
                    onClick = { onSendText("📍 POSITION PARTAGÉE\n${title.trim()}\n${detail.trim()}") },
                    enabled = title.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Préparer le partage de position") }
                TextButton(onClick = onPickLocation) { Text("Ouvrir une application de cartes", color = green) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
