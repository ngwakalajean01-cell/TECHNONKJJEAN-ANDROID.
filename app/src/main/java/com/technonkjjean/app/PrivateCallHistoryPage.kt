package com.technonkjjean.app

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun PrivateCallHistoryPage(
    sessionToken: String,
    privateGreen: Color,
    contacts: List<JSONObject>,
    profilePhotos: Map<String, Bitmap>,
    onRpc: suspend (String, JSONObject) -> JSONObject,
    onRequestPhotos: (List<String>) -> Unit,
    onStartCall: (String, String, String) -> Unit,
    onOpenGroup: (String, String) -> Unit,
    onBack: () -> Unit
) {
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var calls by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var contactsDialog by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val uniqueContacts = remember(contacts) {
        contacts.filter { it.optString("user_id").isNotBlank() }
            .distinctBy { it.optString("user_id") }
            .sortedBy { it.optString("full_name").lowercase(Locale.getDefault()) }
    }

    LaunchedEffect(sessionToken, searchQuery, refresh) {
        delay(220)
        loading = true
        error = ""
        try {
            val result = onRpc(
                "private_call_history",
                JSONObject()
                    .put("p_session_token", sessionToken)
                    .put("p_search", searchQuery.trim())
                    .put("p_limit", 150)
            )
            if (!result.optBoolean("success", false)) {
                throw IllegalStateException(result.optString("message", "Impossible de charger les appels."))
            }
            val rows = result.optJSONArray("calls") ?: JSONArray()
            val loaded = mutableListOf<JSONObject>()
            val photoIds = linkedSetOf<String>()
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                loaded.add(JSONObject(row.toString()))
                row.optString("other_user_id").takeIf { it.isNotBlank() }?.let(photoIds::add)
            }
            calls = loaded
                .groupBy { row ->
                    row.optString("call_kind") + "|" +
                        row.optString("conversation_id").ifBlank { row.optString("other_user_id") } + "|" +
                        row.optString("call_type") + "|" + row.optString("direction")
                }
                .values
                .mapNotNull { group -> group.maxByOrNull { it.optString("created_at") } }
                .sortedByDescending { it.optString("created_at") }
            if (photoIds.isNotEmpty()) onRequestPhotos(photoIds.toList())
        } catch (e: Exception) {
            error = e.message ?: "Erreur lors du chargement du journal."
        } finally {
            loading = false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Color.White)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("‹", color = privateGreen, fontSize = 30.sp) }
            Text(
                "APPELS",
                modifier = Modifier.weight(1f),
                color = privateGreen,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            )
            IconButton(onClick = { searchVisible = !searchVisible; if (!searchVisible) searchQuery = "" }) {
                Text("⌕", color = privateGreen, fontSize = 27.sp)
            }
        }
        if (searchVisible) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                singleLine = true,
                label = { Text("Rechercher un correspondant ou un groupe") }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { confirmClear = true }) {
                Text("VIDER LE JOURNAL DES APPELS", color = Color(0xFFB3261E), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        HorizontalDivider(color = Color(0xFFECECEC))
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading && calls.isEmpty() -> CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = privateGreen
                )
                error.isNotBlank() && calls.isEmpty() -> Text(
                    error,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    color = Color(0xFFB3261E)
                )
                calls.isEmpty() -> Text(
                    "Aucun appel récent.",
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    color = Color.Gray
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 92.dp)
                ) {
                    items(calls, key = { it.optString("call_kind") + ":" + it.optString("call_id") }) { call ->
                        val isGroup = call.optString("call_kind") == "group"
                        val userId = call.optString("other_user_id")
                        val name = call.optString("other_name").ifBlank { "Contact privé" }
                        val photo = profilePhotos[userId]
                        val status = call.optString("status")
                        val direction = call.optString("direction")
                        val missed = status == "missed"
                        val count = call.optInt("group_count", 1)
                        val kindLabel = when {
                            isGroup -> "Appel audio de groupe"
                            call.optString("call_type") == "video" -> "Appel vidéo"
                            else -> "Appel vocal"
                        }
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .clickable {
                                        if (isGroup) {
                                            val conversationId = call.optString("conversation_id")
                                            if (conversationId.isNotBlank()) onOpenGroup(conversationId, name)
                                        } else if (userId.isNotBlank()) {
                                            onStartCall(userId, name, call.optString("call_type").ifBlank { "audio" })
                                        }
                                    }
                                    .padding(vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier.size(50.dp).clip(CircleShape).background(Color(0xFFE7F3EB)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (photo != null && !isGroup) {
                                        Image(photo.asImageBitmap(), contentDescription = "Photo de $name", modifier = Modifier.fillMaxSize())
                                    } else {
                                        Text(if (isGroup) "👥" else name.take(1).uppercase(), color = privateGreen, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(name, color = Color(0xFF202124), fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        if (count > 1) {
                                            Spacer(Modifier.width(5.dp))
                                            Text("($count)", color = Color.Gray, fontSize = 12.sp)
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            when {
                                                missed -> "Appel manqué"
                                                direction == "incoming" -> "↙ Appel entrant"
                                                else -> "↗ Appel sortant"
                                            },
                                            color = if (missed) Color(0xFFB3261E) else privateGreen,
                                            fontSize = 12.sp,
                                            fontWeight = if (missed) FontWeight.Bold else FontWeight.Normal
                                        )
                                        Text("  ·  $kindLabel", color = Color.Gray, fontSize = 11.sp, maxLines = 1)
                                    }
                                    Text(formatPrivateCallDate(call.optString("created_at")), color = Color.Gray, fontSize = 11.sp)
                                }
                                if (!isGroup) {
                                    IconButton(onClick = { onStartCall(userId, name, call.optString("call_type").ifBlank { "audio" }) }) {
                                        Text("☎", color = privateGreen, fontSize = 22.sp)
                                    }
                                } else {
                                    Text("›", color = privateGreen, fontSize = 25.sp)
                                }
                            }
                            HorizontalDivider(color = Color(0xFFF0F0F0))
                        }
                    }
                }
            }
            FloatingActionButton(
                onClick = { contactsDialog = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp),
                containerColor = privateGreen,
                contentColor = Color.White
            ) {
                Text("☎+", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Vider le journal des appels ?") },
            text = { Text("Cette action masque uniquement votre historique. Les contacts, conversations et journaux des autres participants restent intacts.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        loading = true
                        error = ""
                        try {
                            val result = onRpc(
                                "private_call_history_clear",
                                JSONObject().put("p_session_token", sessionToken)
                            )
                            if (!result.optBoolean("success", false)) {
                                throw IllegalStateException(result.optString("message", "Suppression impossible."))
                            }
                            calls = emptyList()
                            refresh++
                        } catch (e: Exception) {
                            error = e.message ?: "Impossible de vider le journal."
                        } finally {
                            loading = false
                        }
                    }
                }) { Text("VIDER", color = Color(0xFFB3261E)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("ANNULER") } }
        )
    }

    if (contactsDialog) {
        AlertDialog(
            onDismissRequest = { contactsDialog = false },
            title = { Text("Nouvel appel privé") },
            text = {
                if (uniqueContacts.isEmpty()) {
                    Text("Aucun contact privé accepté n'est disponible pour le moment.")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                        items(uniqueContacts, key = { it.optString("user_id") }) { contact ->
                            val id = contact.optString("user_id")
                            val name = contact.optString("full_name").ifBlank { "Contact privé" }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(name, modifier = Modifier.weight(1f), color = Color.DarkGray, fontWeight = FontWeight.Medium)
                                TextButton(onClick = { contactsDialog = false; onStartCall(id, name, "audio") }) {
                                    Text("☎", color = privateGreen)
                                }
                                TextButton(onClick = { contactsDialog = false; onStartCall(id, name, "video") }) {
                                    Text("▣", color = privateGreen)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { contactsDialog = false }) { Text("FERMER") } }
        )
    }
}

private fun formatPrivateCallDate(value: String): String {
    return try {
        DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm", Locale.getDefault())
            .withZone(ZoneId.systemDefault())
            .format(Instant.parse(value))
    } catch (_: Exception) {
        value.replace("T", " ").take(16)
    }
}
