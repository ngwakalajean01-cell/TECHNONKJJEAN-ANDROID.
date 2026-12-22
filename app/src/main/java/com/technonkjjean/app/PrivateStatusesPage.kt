package com.technonkjjean.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.android.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

private val privateStatusHttpClient = HttpClient(Android)

private suspend fun privateStatusRequest(payload: JSONObject): JSONObject {
    val response = privateStatusHttpClient.post(
        "${BuildConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/private-statuses"
    ) {
        headers { append("apikey", BuildConfig.SUPABASE_KEY) }
        contentType(ContentType.Application.Json)
        setBody(payload.toString())
    }
    val responseText = response.body<String>()
    if (response.status.value !in 200..299) {
        val message = runCatching { JSONObject(responseText).optString("message") }.getOrNull()
        throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "Erreur du service de statuts (${response.status.value}).")
    }
    return JSONObject(responseText)
}

@Composable
internal fun PrivateStatusesPage(
    sessionToken: String,
    privateGreen: Color,
    profilePhoto: Bitmap?,
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var statuses by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var currentUserId by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showComposer by remember { mutableStateOf(false) }
    var composerText by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf("#128C4A") }
    var selectedFont by remember { mutableStateOf("classic") }
    var publishing by remember { mutableStateOf(false) }
    var viewerAuthorId by remember { mutableStateOf("") }
    var viewerIndex by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    val statusMedia = remember { mutableStateMapOf<String, Bitmap>() }
    val authorPhotos = remember { mutableStateMapOf<String, Bitmap>() }

    suspend fun publishPhoto(bitmap: Bitmap) {
        publishing = true
        feedback = ""
        try {
            val maxSide = 1600
            val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat())
            val resized = if (scale < 1f) {
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
            } else bitmap
            val output = ByteArrayOutputStream()
            resized.compress(Bitmap.CompressFormat.JPEG, 82, output)
            val base64 = android.util.Base64.encodeToString(output.toByteArray(), android.util.Base64.NO_WRAP)
            if (base64.length > 11_000_000) throw IllegalStateException("Cette photo est trop volumineuse. Choisissez une photo plus légère.")
            val result = privateStatusRequest(
                JSONObject()
                    .put("action", "publish_photo")
                    .put("session_token", sessionToken)
                    .put("media_type", "image/jpeg")
                    .put("image_base64", base64)
            )
            if (!result.optBoolean("success", false)) throw IllegalStateException(result.optString("message", "Publication impossible."))
            showComposer = false
            feedback = "Photo publiée. Elle sera visible pendant 24 heures."
            refresh++
        } catch (e: Exception) {
            feedback = e.message ?: "Impossible de publier cette photo."
        } finally {
            publishing = false
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val bitmap = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    } ?: throw IllegalStateException("Impossible de lire cette photo.")
                    publishPhoto(bitmap)
                } catch (e: Exception) {
                    feedback = e.message ?: "Impossible de charger la photo."
                }
            }
        }
    }
    val cameraPicker = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap: Bitmap? ->
        if (bitmap != null) scope.launch { publishPhoto(bitmap) }
    }

    LaunchedEffect(sessionToken, refresh) {
        loading = true
        feedback = ""
        try {
            val result = privateStatusRequest(
                JSONObject().put("action", "list").put("session_token", sessionToken)
            )
            if (!result.optBoolean("success", false)) throw IllegalStateException(result.optString("message", "Chargement des statuts impossible."))
            currentUserId = result.optString("current_user_id")
            val rows = result.optJSONArray("statuses") ?: JSONArray()
            val loaded = mutableListOf<JSONObject>()
            for (i in 0 until minOf(rows.length(), 60)) {
                rows.optJSONObject(i)?.let { loaded.add(JSONObject(it.toString())) }
            }
            statuses = loaded
            val avatarUrls = loaded.map { it.optString("user_id") to it.optString("author_photo_url") }
                .filter { it.first.isNotBlank() && it.second.startsWith("https://") }
                .distinctBy { it.first }
            for ((userId, url) in avatarUrls) {
                if (authorPhotos[userId] == null) {
                    runCatching {
                        val bytes = privateStatusHttpClient.get(url).body<ByteArray>()
                        val bitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
                        if (bitmap != null) authorPhotos[userId] = bitmap
                    }
                }
            }
            for (row in loaded) {
                val id = row.optString("id")
                val url = row.optString("media_url")
                if (id.isNotBlank() && url.startsWith("https://") && statusMedia[id] == null) {
                    runCatching {
                        val bytes = privateStatusHttpClient.get(url).body<ByteArray>()
                        val bitmap = withContext(Dispatchers.IO) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
                        if (bitmap != null) statusMedia[id] = bitmap
                    }
                }
            }
        } catch (e: Exception) {
            feedback = e.message ?: "Erreur lors du chargement des statuts."
        } finally {
            loading = false
        }
    }

    val ownStatuses = statuses.filter { it.optString("user_id") == currentUserId }
    val otherGroups = statuses.filter { it.optString("user_id") != currentUserId }
        .groupBy { it.optString("user_id") }
        .values
        .filter { group ->
            val name = group.firstOrNull()?.optString("author_name").orEmpty()
            searchQuery.isBlank() || name.contains(searchQuery, ignoreCase = true)
        }
        .sortedByDescending { group -> group.maxOfOrNull { it.optString("created_at") }.orEmpty() }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("‹", color = privateGreen, fontSize = 30.sp) }
            Text("STATUTS", modifier = Modifier.weight(1f), color = privateGreen, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            IconButton(onClick = { searchVisible = !searchVisible; if (!searchVisible) searchQuery = "" }) {
                Text("⌕", color = privateGreen, fontSize = 27.sp)
            }
            IconButton(onClick = { refresh++ }) { Text("↻", color = privateGreen, fontSize = 23.sp) }
        }
        if (searchVisible) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                singleLine = true,
                label = { Text("Rechercher un contact") }
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        ) {
            item {
                Text("MON STATUT", color = privateGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        if (ownStatuses.isNotEmpty()) { viewerAuthorId = currentUserId; viewerIndex = 0 }
                        else showComposer = true
                    }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(54.dp), contentAlignment = Alignment.BottomEnd) {
                        Box(Modifier.size(50.dp).clip(CircleShape).background(Color(0xFFE8F3EC)), contentAlignment = Alignment.Center) {
                            if (profilePhoto != null) Image(profilePhoto.asImageBitmap(), contentDescription = "Ma photo", modifier = Modifier.fillMaxSize())
                            else Text("👤", fontSize = 24.sp)
                        }
                        Box(
                            Modifier.size(21.dp).clip(CircleShape).background(privateGreen).border(2.dp, Color.White, CircleShape),
                            contentAlignment = Alignment.Center
                        ) { Text("+", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Mon statut", color = Color(0xFF202124), fontWeight = FontWeight.SemiBold)
                        Text(
                            when {
                                ownStatuses.isEmpty() -> "Appuyez pour ajouter une mise à jour"
                                ownStatuses.size == 1 -> "1 mise à jour · visible pendant 24 h"
                                else -> "${ownStatuses.size} mises à jour · visibles pendant 24 h"
                            },
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                    TextButton(onClick = { showComposer = true }) { Text("AJOUTER", color = privateGreen, fontWeight = FontWeight.Bold) }
                }
                HorizontalDivider(color = Color(0xFFECECEC))
                Spacer(Modifier.height(16.dp))
                Text("MISES À JOUR RÉCENTES", color = privateGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                if (loading && statuses.isEmpty()) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = privateGreen)
                }
                if (feedback.isNotBlank()) {
                    Text(feedback, color = if (feedback.contains("impossible", true) || feedback.contains("erreur", true)) Color(0xFFB3261E) else privateGreen, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                }
                if (otherGroups.isEmpty() && !loading) {
                    Text("Aucun statut récent de vos contacts autorisés.", color = Color.Gray, modifier = Modifier.padding(vertical = 18.dp))
                }
            }
            items(otherGroups, key = { it.firstOrNull()?.optString("user_id").orEmpty() }) { group ->
                val first = group.first()
                val userId = first.optString("user_id")
                val name = first.optString("author_name").ifBlank { "Contact privé" }
                val avatar = authorPhotos[userId]
                val latest = group.maxByOrNull { it.optString("created_at") } ?: first
                val hasUnseen = group.any { !it.optBoolean("viewed", false) }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { viewerAuthorId = userId; viewerIndex = 0 }.padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(56.dp).border(2.dp, if (hasUnseen) privateGreen else Color.LightGray, CircleShape).padding(3.dp)
                            .clip(CircleShape).background(Color(0xFFE8F3EC)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (avatar != null) Image(avatar.asImageBitmap(), contentDescription = "Photo de $name", modifier = Modifier.fillMaxSize())
                        else Text(name.take(1).uppercase(), color = privateGreen, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, color = Color(0xFF202124), fontWeight = FontWeight.SemiBold)
                        Text(
                            if (latest.optString("status_kind") == "photo") "Photo · ${formatPrivateStatusTime(latest.optString("created_at"))}"
                            else "Texte · ${formatPrivateStatusTime(latest.optString("created_at"))}",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                    Text(if (hasUnseen) "●" else "○", color = if (hasUnseen) privateGreen else Color.LightGray, fontSize = 12.sp)
                }
                HorizontalDivider(color = Color(0xFFF0F0F0))
            }
        }
    }

    if (showComposer) {
        AlertDialog(
            onDismissRequest = { if (!publishing) showComposer = false },
            title = { Text("Ajouter un statut") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("STATUT TEXTE", color = privateGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    OutlinedTextField(
                        value = composerText,
                        onValueChange = { composerText = it.take(700) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        label = { Text("Écrivez votre statut") }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("#128C4A", "#075E54", "#3F51B5", "#7B1FA2", "#C2185B", "#EF6C00", "#263238").forEach { hex ->
                            Box(
                                Modifier.size(27.dp).clip(CircleShape).background(Color(android.graphics.Color.parseColor(hex)))
                                    .border(if (selectedColor == hex) 3.dp else 1.dp, if (selectedColor == hex) Color.Black else Color.LightGray, CircleShape)
                                    .clickable { selectedColor = hex }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("classic" to "Classique", "bold" to "Gras", "italic" to "Italique").forEach { (value, label) ->
                            FilterChip(selected = selectedFont == value, onClick = { selectedFont = value }, label = { Text(label, fontSize = 11.sp) })
                        }
                    }
                    HorizontalDivider()
                    Text("STATUT PHOTO", color = privateGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { galleryPicker.launch("image/*") }, enabled = !publishing, modifier = Modifier.weight(1f)) { Text("GALERIE") }
                        OutlinedButton(onClick = { cameraPicker.launch(null) }, enabled = !publishing, modifier = Modifier.weight(1f)) { Text("CAMÉRA") }
                    }
                    if (publishing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = privateGreen)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = composerText.isNotBlank() && !publishing,
                    onClick = {
                        scope.launch {
                            publishing = true
                            feedback = ""
                            try {
                                val result = privateStatusRequest(
                                    JSONObject()
                                        .put("action", "publish_text")
                                        .put("session_token", sessionToken)
                                        .put("text_content", composerText.trim())
                                        .put("background_color", selectedColor)
                                        .put("font_style", selectedFont)
                                )
                                if (!result.optBoolean("success", false)) throw IllegalStateException(result.optString("message", "Publication impossible."))
                                showComposer = false
                                composerText = ""
                                feedback = "Statut publié. Il expirera automatiquement après 24 heures."
                                refresh++
                            } catch (e: Exception) {
                                feedback = e.message ?: "Impossible de publier le statut."
                            } finally {
                                publishing = false
                            }
                        }
                    }
                ) { Text("PUBLIER", color = privateGreen) }
            },
            dismissButton = { TextButton(onClick = { showComposer = false }, enabled = !publishing) { Text("FERMER") } }
        )
    }

    if (viewerAuthorId.isNotBlank()) {
        val viewerStatuses = statuses.filter { it.optString("user_id") == viewerAuthorId }
            .sortedByDescending { it.optString("created_at") }
        if (viewerStatuses.isEmpty()) {
            viewerAuthorId = ""
        } else {
            val safeIndex = viewerIndex.coerceIn(0, viewerStatuses.lastIndex)
            val current = viewerStatuses[safeIndex]
            LaunchedEffect(viewerAuthorId, current.optString("id")) {
                runCatching {
                    privateStatusRequest(
                        JSONObject().put("action", "view").put("session_token", sessionToken).put("status_id", current.optString("id"))
                    )
                }
            }
            Dialog(
                onDismissRequest = { viewerAuthorId = "" },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                val photo = statusMedia[current.optString("id")]
                val bg = runCatching { Color(android.graphics.Color.parseColor(current.optString("background_color", "#128C4A"))) }.getOrDefault(Color(0xFF128C4A))
                val isPhoto = current.optString("status_kind") == "photo"
                val fontWeight = if (current.optString("font_style") == "bold") FontWeight.Bold else FontWeight.Normal
                val fontStyle = if (current.optString("font_style") == "italic") FontStyle.Italic else FontStyle.Normal
                Column(Modifier.fillMaxSize().background(if (isPhoto) Color.Black else bg).padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { viewerAuthorId = "" }) { Text("‹", color = Color.White, fontSize = 28.sp) }
                        Column(Modifier.weight(1f)) {
                            Text(current.optString("author_name").ifBlank { "Statut" }, color = Color.White, fontWeight = FontWeight.Bold)
                            Text(formatPrivateStatusTime(current.optString("created_at")), color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp)
                        }
                        Text("${safeIndex + 1}/${viewerStatuses.size}", color = Color.White, fontSize = 12.sp)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (isPhoto && photo != null) {
                            Image(photo.asImageBitmap(), contentDescription = "Statut photo", modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                        } else if (isPhoto) {
                            CircularProgressIndicator(color = Color.White)
                        } else {
                            Text(
                                current.optString("text_content"),
                                color = Color.White,
                                fontSize = 25.sp,
                                fontWeight = fontWeight,
                                fontStyle = fontStyle,
                                modifier = Modifier.padding(24.dp)
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { if (safeIndex > 0) viewerIndex = safeIndex - 1 }) { Text("PRÉCÉDENT", color = Color.White) }
                        TextButton(onClick = {
                            if (safeIndex < viewerStatuses.lastIndex) viewerIndex = safeIndex + 1 else viewerAuthorId = ""
                        }) { Text(if (safeIndex < viewerStatuses.lastIndex) "SUIVANT" else "FERMER", color = Color.White) }
                    }
                }
            }
        }
    }
}

private fun formatPrivateStatusTime(value: String): String {
    return try {
        val instant = java.time.Instant.parse(value)
        java.time.format.DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.getDefault())
            .withZone(java.time.ZoneId.systemDefault()).format(instant)
    } catch (_: Exception) {
        value.replace("T", " ").take(16)
    }
}
