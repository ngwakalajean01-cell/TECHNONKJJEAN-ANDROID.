package com.technonkjjean.app

import com.technonkjjean.app.AppText

import android.content.Context
import android.content.SharedPreferences
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL

private data class ServiceCatalogItem(
    val number: Int,
    val title: String,
    val description: String,
    val price: BigDecimal,
    val feeAmount: BigDecimal,
    val currency: String,
    val photoUrl: String
) {
    val totalPrice: BigDecimal get() = price.add(feeAmount)
}

private data class ServiceRequestFile(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val fileSize: Long,
    val uploadedAt: String
)

private data class ServiceRequestSummary(
    val id: String,
    val serviceNumber: Int,
    val serviceTitle: String,
    val requestTitle: String,
    val status: String,
    val paymentStatus: String,
    val submittedAt: String,
    val requestDescription: String,
    val adminNotes: String,
    val publishedAt: String,
    val files: List<ServiceRequestFile>
)

private data class ServiceFileDownload(
    val signedUrl: String,
    val fileName: String
)

private data class ServiceWorkspaceGuide(
    val objective: String,
    val preparation: List<String>,
    val deliverables: List<String>,
    val nextStep: String
)

private data class ExamDomain(val discipline: String, val questionCount: Int)

private data class ExamQuestion(
    val id: Long,
    val title: String,
    val question: String,
    val options: List<String>,
    val answer: String,
    val explanation: String
)

private data class ServiceMenuGroup(
    val icon: String,
    val title: String,
    val description: String,
    val features: List<String>,
    val serviceNumbers: Set<Int>,
    val photoUrl: String
)

private val serviceMenuGroups = listOf(
    ServiceMenuGroup(
        "📖",
        "DICTIONNAIRE FRANÇAIS",
        "Recherchez des mots français, consultez leurs définitions et leurs informations linguistiques après validation de votre demande par ADM.",
        listOf("Recherche de mots", "Définitions", "Informations linguistiques"),
        setOf(20),
        "https://images.unsplash.com/photo-1544947950-fa07a98d237f?auto=format&fit=crop&w=1000&q=80"
    ),
    ServiceMenuGroup(
        "📝",
        "QUESTIONNAIRES ET EXAMENS",
        "Accédez aux domaines publiés, consultez leurs questions, les choix de réponses et les explications.",
        listOf("Domaines de questions", "Questions à choix multiples", "Réponses et explications"),
        setOf(25),
        "https://images.unsplash.com/photo-1434030216411-0b793f4b4173?auto=format&fit=crop&w=1000&q=80"
    )
)

private suspend fun loadOrDownloadMenuPhoto(context: Context, url: String): Bitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
            val directory = File(context.applicationContext.filesDir, "menu_photos").apply { mkdirs() }
            val cacheFile = File(directory, "${url.hashCode().toUInt().toString(16)}.jpg")
            if (cacheFile.exists()) {
                BitmapFactory.decodeFile(cacheFile.absolutePath)?.let { return@withContext it }
                cacheFile.delete()
            }

            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "TECHNONKJJEAN-Android")
                setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            }
            try {
                if (connection.responseCode !in 200..299) return@withContext null
                val downloaded = connection.inputStream.use { BitmapFactory.decodeStream(it) }
                    ?: return@withContext null
                val temporary = File(directory, cacheFile.name + ".tmp")
                val saved = runCatching {
                    FileOutputStream(temporary).use { output ->
                        if (!downloaded.compress(Bitmap.CompressFormat.JPEG, 84, output)) {
                            throw IOException("Échec de l'enregistrement de la photo.")
                        }
                        output.fd.sync()
                    }
                    if (!temporary.renameTo(cacheFile)) {
                        FileOutputStream(cacheFile).use { output ->
                            if (!downloaded.compress(Bitmap.CompressFormat.JPEG, 84, output)) {
                                throw IOException("Échec de la mise en cache de la photo.")
                            }
                            output.fd.sync()
                        }
                        temporary.delete()
                    }
                }.isSuccess
                if (saved) downloaded else {
                    downloaded.recycle()
                    null
                }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

@Composable
internal fun MenuPresentationPhoto(
    url: String,
    description: String,
    modifier: Modifier = Modifier,
    fallbackResId: Int? = null
) {
    val context = LocalContext.current
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(url) { mutableStateOf(false) }

    LaunchedEffect(url) {
        bitmap = loadOrDownloadMenuPhoto(context, url)
        failed = bitmap == null
    }

    val image = bitmap
    if (image != null) {
        Image(
            bitmap = image.asImageBitmap(),
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(RoundedCornerShape(12.dp))
        )
    } else if (failed && fallbackResId != null) {
        androidx.compose.foundation.layout.Column(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFE8EEF7)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = androidx.compose.ui.res.painterResource(fallbackResId),
                contentDescription = description,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
            AppText(
                "Photo indisponible",
                color = Color(0xFF52647A),
                style = MaterialTheme.typography.labelSmall
            )
        }
    } else {
        androidx.compose.foundation.layout.Box(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFE8EEF7)),
            contentAlignment = Alignment.Center
        ) {
            if (failed) {
                AppText("Photo indisponible", color = Color(0xFF52647A), style = MaterialTheme.typography.labelSmall)
            } else {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
        }
    }
}

@Composable
private fun ServicePhoto(url: String, description: String) {
    MenuPresentationPhoto(
        url = url,
        description = description,
        modifier = Modifier.fillMaxWidth().height(150.dp)
    )
}

private fun servicePhotoForNumber(number: Int): String =
    serviceMenuGroups.firstOrNull { number in it.serviceNumbers }?.photoUrl
        ?: serviceMenuGroups.last().photoUrl

@Composable
internal fun TousLesServicesPage(
    prefs: SharedPreferences,
    onBack: () -> Unit,
    notificationMessage: String = "",
    onNotificationMessageDismiss: () -> Unit = {},
    notificationRequestId: String = "",
    onNotificationRequestHandled: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var services by remember { mutableStateOf<List<ServiceCatalogItem>>(emptyList()) }
    var requests by remember { mutableStateOf<List<ServiceRequestSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf<ServiceMenuGroup?>(null) }
    var selectedService by remember { mutableStateOf<ServiceCatalogItem?>(null) }
    var selectedRequest by remember { mutableStateOf<ServiceRequestSummary?>(null) }
    var requestDescription by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }

    var submitting by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf("") }
    var resultDetails by remember { mutableStateOf("") }
    var downloadingFileId by remember { mutableStateOf("") }
    var fileMessage by remember { mutableStateOf("") }

    // Android Back follows the same hierarchy as the visible service navigation.
    BackHandler(
        enabled = selectedRequest != null || selectedService != null || selectedGroup != null
    ) {
        when {
            selectedRequest != null -> selectedRequest = null
            selectedService != null && !submitting -> selectedService = null
            selectedGroup != null -> selectedGroup = null
        }
    }

    suspend fun reload() {
        loading = true
        errorMessage = ""
        var catalogError = ""
        try {
            val refreshedServices = fetchPublishedServiceCatalog()
            services = refreshedServices
        } catch (error: Exception) {
            catalogError = error.message ?: "Impossible de charger les services pour le moment."
        }

        try {
            requests = fetchClientServiceRequests(prefs.getString("SESSION_TOKEN", "").orEmpty())
            selectedRequest?.let { previous ->
                selectedRequest = requests.firstOrNull { it.id == previous.id }
            }
        } catch (error: Exception) {
            val requestError = error.message ?: "Impossible de charger l'historique des demandes."
            errorMessage = if (catalogError.isBlank()) {
                "Les services sont affichés, mais l'historique n'a pas pu être actualisé : $requestError"
            } else {
                "$catalogError\n$requestError"
            }
        }

        if (catalogError.isNotBlank()) errorMessage = catalogError
        loading = false
    }

    LaunchedEffect(Unit) {
        // Précharger les visuels des catégories afin qu'ils restent visibles hors connexion
        // après le premier chargement réussi. Les images déjà en cache ne sont pas retéléchargées.
        withContext(Dispatchers.IO) {
            serviceMenuGroups.map { it.photoUrl }.distinct().forEach { photoUrl ->
                val cachedBitmap = loadOrDownloadMenuPhoto(context, photoUrl)
                cachedBitmap?.recycle()
            }
        }
    }

    LaunchedEffect(notificationMessage) { reload() }

    LaunchedEffect(notificationRequestId, requests, loading) {
        if (notificationRequestId.isNotBlank()) {
            val notifiedRequest = requests.firstOrNull { it.id == notificationRequestId }
            if (notifiedRequest != null) {
                selectedRequest = notifiedRequest
                onNotificationRequestHandled()
            } else if (!loading) {
                onNotificationRequestHandled()
            }
        }
    }

    val visibleGroups = serviceMenuGroups.filter { group ->
        searchQuery.isBlank() || group.title.contains(searchQuery, ignoreCase = true) ||
            group.description.contains(searchQuery, ignoreCase = true) ||
            services.any { service -> service.number in group.serviceNumbers &&
                (service.title.contains(searchQuery, ignoreCase = true) || service.description.contains(searchQuery, ignoreCase = true)) }
    }
    if (selectedService == null) {
    Column(modifier = Modifier.fillMaxSize().background(Color(0xFFF5F7FB)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { AppText("← Retour", color = Color(0xFF1565C0)) }
            Spacer(Modifier.weight(1f))
            AppText("TECHNONKJJEAN", fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF4527A0))
            TextButton(onClick = { searchOpen = !searchOpen }) { AppText(if (searchOpen) "✕" else "🔍", fontSize = 21.sp) }
        }
        AppText("TOUS LES SERVICES", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        AppText("Découvrez les services disponibles, leurs conditions et leurs tarifs.", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 8.dp))
        if (searchOpen) {
            OutlinedTextField(value = searchQuery, onValueChange = { searchQuery = it }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), singleLine = true, label = { AppText("Rechercher un service ou une catégorie") })
        }
        if (selectedGroup == null && selectedRequest == null) {
            AppText("${services.size} service(s) publié(s) • ${visibleGroups.size} catégorie(s)", color = Color(0xFF4527A0), fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
        }

        if (notificationMessage.isNotBlank()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    AppText("🔔 Information", fontWeight = FontWeight.Bold)
                    AppText(notificationMessage)
                    TextButton(onClick = onNotificationMessageDismiss) { AppText("Fermer") }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (loading) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            AppText("Chargement des services…", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        } else if (selectedRequest != null) {
            val request = selectedRequest!!
            val serviceReleased = request.status.lowercase() in setOf("approved", "published") &&
                request.paymentStatus.lowercase() in setOf("confirmed", "not_required")
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedRequest = null }) { AppText("← Mes demandes") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { scope.launch { reload() } }) { AppText("Actualiser") }
            }
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    AppText(request.serviceTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    AppText(request.requestTitle, fontWeight = FontWeight.SemiBold)
                    AppText("État de la demande : ${serviceStatusLabel(request.status)}")
                    AppText("État du paiement : ${paymentStatusLabel(request.paymentStatus)}")
                    if (request.submittedAt.isNotBlank()) AppText("Envoyée le : ${request.submittedAt}", style = MaterialTheme.typography.bodySmall)
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            AppText("MON DOSSIER", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                            AppText(request.requestDescription.ifBlank { "Aucune précision supplémentaire n’a été ajoutée à la demande." })
                        }
                    }
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            AppText("INSTRUCTIONS DE L’ADM", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                            AppText(request.adminNotes.ifBlank { "Aucune instruction de l’administration n’a encore été publiée." })
                        }
                    }
                }
                if (request.files.isNotEmpty()) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppText("DOCUMENTS ASSOCIÉS", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                                request.files.forEach { file ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            AppText(file.fileName, fontWeight = FontWeight.SemiBold)
                                            AppText(
                                                buildString {
                                                    if (file.fileSize > 0L) append(formatServiceFileSize(file.fileSize))
                                                    if (file.mimeType.isNotBlank()) {
                                                        if (isNotEmpty()) append(" • ")
                                                        append(file.mimeType)
                                                    }
                                                },
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                        Button(
                                            enabled = serviceReleased && downloadingFileId.isBlank(),
                                            onClick = {
                                                scope.launch {
                                                    downloadingFileId = file.id
                                                    fileMessage = ""
                                                    try {
                                                        val session = prefs.getString("SESSION_TOKEN", "").orEmpty()
                                                        val download = requestServiceFileDownload(session, file.id)
                                                        val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(download.signedUrl))
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        context.startActivity(
                                                            Intent.createChooser(viewIntent, "Ouvrir ou télécharger le document")
                                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        )
                                                    } catch (error: Exception) {
                                                        fileMessage = error.message ?: "Impossible de télécharger ce document."
                                                    } finally {
                                                        downloadingFileId = ""
                                                    }
                                                }
                                            }
                                        ) {
                                            AppText(if (downloadingFileId == file.id) "Ouverture…" else if (serviceReleased) "Télécharger" else "Verrouillé")
                                        }
                                    }
                                }
                                if (fileMessage.isNotBlank()) {
                                    AppText(fileMessage, color = MaterialTheme.colorScheme.error)
                                }
                                if (!serviceReleased) {
                                    AppText(
                                        "Les documents seront téléchargeables après validation ADM et confirmation du paiement si nécessaire.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            AppText(if (serviceReleased) "ESPACE DE SERVICE OUVERT" else "SUIVI DU SERVICE", fontWeight = FontWeight.Bold, color = if (serviceReleased) Color(0xFF2E7D32) else Color(0xFF1565C0))
                            AppText(
                                if (serviceReleased) "Votre demande a été validée par ADM et les conditions de paiement sont satisfaites."
                                else "L’espace de travail sera ouvert après validation de la demande par ADM et, lorsque le service est payant, après confirmation du paiement."
                            )
                            if (request.publishedAt.isNotBlank()) AppText("Publication : ${request.publishedAt}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (serviceReleased) {
                    item {
                        ServiceWorkspaceCard(
                            serviceNumber = request.serviceNumber,
                            serviceTitle = request.serviceTitle
                        )
                    }
                }
            }
        } else if (selectedGroup == null) {
            if (errorMessage.isNotBlank()) {
                AppText(errorMessage, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { scope.launch { reload() } }) { AppText("Réessayer") }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(visibleGroups) { group ->
                    val count = services.count { it.number in group.serviceNumbers }
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { selectedGroup = group },
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                            ServicePhoto(group.photoUrl, group.title)
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AppText(group.icon, fontSize = 30.sp)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    AppText(group.title, fontWeight = FontWeight.Bold)
                                    AppText(group.description, style = MaterialTheme.typography.bodySmall)
                                    AppText(
                                        if (count == 1) "1 service publié" else "$count service(s) publié(s)",
                                        color = Color(0xFF1565C0),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                AppText("›", fontSize = 26.sp, color = Color(0xFF1565C0))
                            }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(8.dp))
                    AppText("MES DEMANDES", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                    if (requests.isEmpty()) {
                        AppText("Aucune demande enregistrée pour le moment.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        requests.forEach { request ->
                            Card(modifier = Modifier.fillMaxWidth().padding(top = 7.dp).clickable { selectedRequest = request }) {
                                Column(Modifier.padding(12.dp)) {
                                    AppText(request.serviceTitle, fontWeight = FontWeight.Bold)
                                    AppText(request.requestTitle)
                                    AppText("Demande : ${serviceStatusLabel(request.status)}")
                                    AppText("Paiement : ${paymentStatusLabel(request.paymentStatus)}")
                                    AppText("Toucher pour consulter votre dossier et les instructions ADM  ›", style = MaterialTheme.typography.labelSmall, color = Color(0xFF1565C0))
                                    if (request.submittedAt.isNotBlank()) {
                                        AppText(request.submittedAt, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val group = selectedGroup!!
            val groupServices = services.filter { service -> service.number in group.serviceNumbers && (searchQuery.isBlank() || service.title.contains(searchQuery, ignoreCase = true) || service.description.contains(searchQuery, ignoreCase = true)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedGroup = null }) { AppText("← Catégories") }
                Spacer(Modifier.weight(1f))
                AppText(group.icon, fontSize = 28.sp)
            }
            AppText(group.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            AppText(group.description, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Spacer(Modifier.height(8.dp))
            if (groupServices.isEmpty()) {
                AppText("Aucun service n’est actuellement publié dans cette catégorie. Revenez plus tard.")
                OutlinedButton(onClick = { scope.launch { reload() } }) { AppText("Réessayer le chargement") }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    items(groupServices) { service ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                selectedService = service
                                requestDescription = ""
                            },
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                ServicePhoto(service.photoUrl, service.title)
                                Spacer(Modifier.height(8.dp))
                                AppText(service.title, fontWeight = FontWeight.Bold)
                                AppText(
                                    service.description.ifBlank { "Description détaillée à compléter par l'administration." },
                                    style = MaterialTheme.typography.bodySmall
                                )
                                AppText(
                                    servicePriceLabel(service),
                                    color = Color(0xFF1565C0),
                                    fontWeight = FontWeight.SemiBold
                                )
                                AppText("Voir les détails et demander ce service  ›", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    } else {
        selectedService?.let { service ->
            ServicePaymentPage(
                service = service,
                requestDescription = requestDescription,
                onRequestDescriptionChange = { requestDescription = it },
                submitting = submitting,
                onBack = { if (!submitting) selectedService = null },
                onSubmit = {
                    scope.launch {
                        submitting = true
                        try {
                            val session = prefs.getString("SESSION_TOKEN", "").orEmpty()
                            if (session.isBlank()) throw IOException("Reconnectez-vous pour envoyer une demande.")
                            val existingPending = requests.firstOrNull {
                                it.serviceTitle.equals(service.title, ignoreCase = true) &&
                                    (it.paymentStatus == "pending" || it.status in setOf("pending", "under_review", "correction_requested"))
                            }
                            if (existingPending != null) {
                                resultMessage = "Vous avez déjà une demande en cours pour ce service."
                                resultDetails = "Consultez la rubrique « Mes demandes » pour suivre sa validation par ADM."
                                selectedService = null
                                return@launch
                            }
                            val rpc = if (service.totalPrice > BigDecimal.ZERO) {
                                callClientServiceRpc("create_paid_service_request", JSONObject()
                                    .put("p_session_token", session)
                                    .put("p_service_number", service.number)
                                    .put("p_request_title", service.title)
                                    .put("p_request_description", requestDescription.trim()))
                            } else {
                                callClientServiceRpc("submit_service_request", JSONObject()
                                    .put("p_session_token", session)
                                    .put("p_service_number", service.number)
                                    .put("p_request_title", service.title)
                                    .put("p_request_description", requestDescription.trim()))
                            }
                            if (!rpc.optBoolean("success", false)) {
                                throw IOException(rpc.optString("message", "La demande n'a pas été enregistrée."))
                            }
                            resultMessage = rpc.optString("message", "Votre demande a été transmise à l'administration ADM.")
                            resultDetails = if (service.totalPrice > BigDecimal.ZERO) {
                                "Prix : ${rpc.optString("price", service.price.toPlainString())} ${rpc.optString("currency", service.currency)}\n" +
                                    "Frais : ${rpc.optString("fee_amount", service.feeAmount.toPlainString())} ${rpc.optString("currency", service.currency)}\n" +
                                    "Total à payer : ${rpc.optString("amount")} ${rpc.optString("currency", service.currency)}\n" +
                                    "Numéro de paiement : ${rpc.optString("merchant_number")}\n" +
                                    "Téléphone du profil : ${rpc.optString("client_phone")}\n\n" +
                                    "La validation est effectuée manuellement par ADM. Aucun accès payant n'est accordé avant confirmation."
                            } else {
                                "Votre demande est transmise à ADM. Le tarif devra être confirmé avant toute facturation."
                            }
                            selectedService = null
                            requestDescription = ""
                            reload()
                        } catch (error: Exception) {
                            resultMessage = error.message ?: "Impossible d'envoyer la demande."
                            resultDetails = ""
                        } finally {
                            submitting = false
                        }
                    }
                }
            )
        }
    }

    if (resultMessage.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { resultMessage = ""; resultDetails = "" },
            title = { AppText("TECHNONKJJEAN") },
            text = {
                Column {
                    AppText(resultMessage)
                    if (resultDetails.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        AppText(resultDetails, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { resultMessage = ""; resultDetails = "" }) { AppText("Fermer") }
            }
        )
    }
}


@Composable
private fun ServicePaymentPage(
    service: ServiceCatalogItem,
    requestDescription: String,
    onRequestDescriptionChange: (String) -> Unit,
    submitting: Boolean,
    onBack: () -> Unit,
    onSubmit: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(Color(0xFFF5F7FB)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !submitting) { AppText("← Retour au service", color = Color(0xFF1565C0)) }
            Spacer(Modifier.weight(1f))
            AppText("TECHNONKJJEAN", fontWeight = FontWeight.ExtraBold, color = Color(0xFF4527A0))
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        ServicePhoto(service.photoUrl, service.title)
                        AppText(service.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                        AppText(service.description.ifBlank { "Description détaillée à compléter par l'administration." })
                    }
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        AppText("TARIF DU SERVICE", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                        AppText(servicePriceLabel(service), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, color = Color(0xFFE65100))
                    }
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppText(if (service.totalPrice > BigDecimal.ZERO) "PAIEMENT ET VALIDATION" else "CONDITIONS DE LA DEMANDE", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                        AppText("Le numéro de téléphone enregistré dans votre profil sera joint à votre demande.")
                        AppText("Votre demande sera transmise à ADM. Pour un service payant, le paiement est vérifié manuellement avant l'ouverture de l'accès.")
                        if (service.totalPrice > BigDecimal.ZERO) {
                            AppText("Cette page ne réalise pas encore de paiement automatique. Après transmission, les instructions et le numéro de paiement fournis par le serveur seront affichés.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A4B08))
                        } else {
                            AppText("Aucun paiement ne sera demandé à cette étape : le tarif n'est pas configuré comme montant positif.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppText("DÉTAILS DE VOTRE DEMANDE", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                        OutlinedTextField(value = requestDescription, onValueChange = onRequestDescriptionChange, label = { AppText("Précisions sur votre demande (facultatif)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                        Button(onClick = onSubmit, enabled = !submitting, modifier = Modifier.fillMaxWidth()) {
                            AppText(when {
                                submitting -> "Transmission…"
                                service.totalPrice > BigDecimal.ZERO -> "PAYEZ ICI"
                                else -> "ENVOYER LA DEMANDE"
                            })
                        }
                        TextButton(onClick = onBack, enabled = !submitting, modifier = Modifier.fillMaxWidth()) { AppText("Annuler") }
                    }
                }
            }
        }
    }
}

private fun serviceDescriptionForNumber(number: Int, publishedDescription: String): String {
    if (publishedDescription.trim().length >= 25) return publishedDescription.trim()
    return when (number) {
        1 -> "Conception d’une affiche publicitaire adaptée à votre activité, avec les informations et visuels que vous fournissez."
        2 -> "Création d’un site Web de présentation pour une petite entreprise, avec organisation des pages et des informations commerciales."
        3 -> "Conception d’un logo et d’une identité visuelle cohérente pour votre activité ou votre organisation."
        4 -> "Création et organisation d’un catalogue de produits ou services dans WhatsApp Business."
        5 -> "Accompagnement numérique des églises et associations pour présenter leurs activités et communiquer avec leur communauté."
        6 -> "Préparation et mise en forme d’un dossier professionnel pour présenter votre projet d’entreprise."
        7 -> "Présentation publicitaire d’une entreprise dans l’espace prévu à cet effet sur TECHNONKJJEAN."
        8 -> "Référencement d’un professionnel ou prestataire afin de faciliter la présentation de ses compétences et services."
        9 -> "Création d’une carte de visite numérique contenant vos coordonnées et informations professionnelles."
        10 -> "Demande d’accès à une formation numérique destinée aux professionnels. Le programme et le tarif sont confirmés par ADM."
        11 -> "Publication ou consultation d’une annonce immobilière avec les informations essentielles du bien."
        12 -> "Accompagnement pour organiser et présenter la communication d’une activité évangélique."
        13 -> "Demande de diagnostic, de maintenance ou d’assistance informatique."
        14 -> "Accompagnement numérique pour les écoles et centres de formation."
        15 -> "Amélioration et valorisation des photos de produits à l’aide d’outils d’intelligence artificielle."
        16 -> "Demande de tutorat et de soutien scolaire adapté à la matière et au niveau de l’élève."
        17 -> "Création ou préparation de contenus audio et vidéo selon votre besoin."
        18 -> "Préparation et mise en forme d’un dossier destiné à une association ou une ONG."
        19 -> "Formation et explication pratique de l’utilisation d’applications numériques."
        20 -> "Dictionnaire français basé sur le Wiktionnaire : recherchez des mots et consultez leurs définitions, leur nature grammaticale et leurs informations linguistiques."
        else -> "Consultez les conditions de ce service et transmettez votre demande à ADM."
    }
}

private fun servicePriceLabel(service: ServiceCatalogItem): String =
    if (service.totalPrice > BigDecimal.ZERO) {
        val base = "${service.price.stripTrailingZeros().toPlainString()} ${service.currency}"
        val fees = "${service.feeAmount.stripTrailingZeros().toPlainString()} ${service.currency}"
        val total = "${service.totalPrice.stripTrailingZeros().toPlainString()} ${service.currency}"
        if (service.feeAmount > BigDecimal.ZERO) "Prix : $base • Frais : $fees • Total : $total" else total
    } else {
        "Tarif à confirmer par ADM"
    }

private fun serviceStatusLabel(status: String): String = when (status.lowercase()) {
    "pending" -> "En attente"
    "under_review" -> "En cours d'examen"
    "correction_requested" -> "Correction demandée"
    "approved" -> "Approuvée"
    "published" -> "Publiée"
    "rejected" -> "Rejetée"
    else -> status.ifBlank { "Non renseigné" }
}

private fun paymentStatusLabel(status: String): String = when (status.lowercase()) {
    "pending" -> "En attente de validation ADM"
    "confirmed" -> "Confirmé par ADM"
    "rejected" -> "Rejeté par ADM"
    "not_required" -> "Aucun paiement demandé"
    else -> status.ifBlank { "Non renseigné" }
}

private suspend fun fetchPublishedServiceCatalog(): List<ServiceCatalogItem> =
    withContext(Dispatchers.IO) {
        val url = BuildConfig.SUPABASE_URL.trimEnd('/') +
            "/rest/v1/service_categories?select=service_number,service_title,description,price,fee_amount,currency,is_published&is_published=eq.true&order=service_number.asc"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_KEY}")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IOException("Chargement des services impossible (HTTP $status).")
            val array = JSONArray(body)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    if (!item.optBoolean("is_published", false)) continue
                    add(
                        ServiceCatalogItem(
                            number = item.optInt("service_number"),
                            title = item.optString("service_title"),
                            description = serviceDescriptionForNumber(item.optInt("service_number"), item.optString("description")),
                            price = runCatching { BigDecimal(item.optString("price", "0")) }.getOrDefault(BigDecimal.ZERO),
                            feeAmount = runCatching { BigDecimal(item.optString("fee_amount", "0")) }.getOrDefault(BigDecimal.ZERO),
                            currency = item.optString("currency", "FC").ifBlank { "FC" },
                            photoUrl = servicePhotoForNumber(item.optInt("service_number"))
                        )
                    )
                }
            }
        } finally {
            connection.disconnect()
        }
    }

private suspend fun callClientServiceRpc(name: String, payload: JSONObject): JSONObject =
    withContext(Dispatchers.IO) {
        val url = BuildConfig.SUPABASE_URL.trimEnd('/') + "/rest/v1/rpc/" + name
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_KEY}")
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IOException("Le serveur a refusé la demande (HTTP $status).")
            JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

private suspend fun fetchClientServiceRequests(sessionToken: String): List<ServiceRequestSummary> {
    if (sessionToken.isBlank()) return emptyList()
    val result = callClientServiceRpc(
        "get_client_service_requests",
        JSONObject().put("p_session_token", sessionToken)
    )
    if (!result.optBoolean("success", false)) {
        throw IOException(result.optString("message", "Le serveur n'a pas pu charger vos demandes."))
    }
    val array = result.optJSONArray("requests") ?: JSONArray()
    return buildList {
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            add(
                ServiceRequestSummary(
                    id = item.optString("id"),
                    serviceNumber = item.optInt("service_number"),
                    serviceTitle = item.optString("service_title"),
                    requestTitle = item.optString("request_title"),
                    status = item.optString("status"),
                    paymentStatus = item.optString("payment_status"),
                    submittedAt = item.optString("submitted_at"),
                    requestDescription = item.optString("request_description"),
                    adminNotes = item.optString("admin_notes"),
                    publishedAt = item.optString("published_at"),
                    files = item.optJSONArray("files")?.let { files ->
                        buildList {
                            for (index in 0 until files.length()) {
                                val file = files.optJSONObject(index) ?: continue
                                val fileId = file.optString("file_id")
                                val fileName = file.optString("file_name")
                                if (fileId.isNotBlank() && fileName.isNotBlank()) {
                                    add(
                                        ServiceRequestFile(
                                            id = fileId,
                                            fileName = fileName,
                                            mimeType = file.optString("mime_type"),
                                            fileSize = file.optLong("file_size", 0L),
                                            uploadedAt = file.optString("uploaded_at")
                                        )
                                    )
                                }
                            }
                        }
                    } ?: emptyList()
                )
            )
        }
    }
}


private suspend fun requestServiceFileDownload(
    sessionToken: String,
    fileId: String
): ServiceFileDownload = withContext(Dispatchers.IO) {
    if (sessionToken.isBlank()) throw IOException("Reconnectez-vous pour accéder à vos documents.")
    val url = BuildConfig.SUPABASE_URL.trimEnd('/') + "/functions/v1/client-service-file"
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15000
        readTimeout = 25000
        doOutput = true
        setRequestProperty("Content-Type", "application/json")
        setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
        setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_KEY}")
    }
    try {
        val payload = JSONObject()
            .put("session_token", sessionToken)
            .put("file_id", fileId)
        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val result = runCatching { JSONObject(body) }.getOrElse {
            throw IOException("Réponse de téléchargement invalide.")
        }
        if (status !in 200..299 || !result.optBoolean("success", false)) {
            throw IOException(result.optString("message", "Le document n'est pas accessible."))
        }
        val signedUrl = result.optString("signed_url")
        if (signedUrl.isBlank()) throw IOException("Le serveur n'a pas fourni de lien de téléchargement.")
        ServiceFileDownload(
            signedUrl = signedUrl,
            fileName = result.optString("file_name", "document")
        )
    } finally {
        connection.disconnect()
    }
}

private fun formatServiceFileSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "${"%.1f".format(java.util.Locale.US, bytes / (1024.0 * 1024.0))} Mo"
    bytes >= 1024L -> "${"%.0f".format(java.util.Locale.US, bytes / 1024.0)} Ko"
    else -> "$bytes octets"
}


private suspend fun fetchExamDomains(): List<ExamDomain> = withContext(Dispatchers.IO) {
    val url = BuildConfig.SUPABASE_URL.trimEnd('/') + "/rest/v1/rpc/exam_published_domains"
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15000
        readTimeout = 25000
        doOutput = true
        setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
        setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_KEY}")
        setRequestProperty("Content-Type", "application/json")
        setRequestProperty("Accept", "application/json")
    }
    try {
        connection.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (status !in 200..299) throw IOException("Chargement des domaines impossible (HTTP $status).")
        val array = JSONArray(body)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val name = item.optString("discipline").trim()
                if (name.isNotBlank()) add(ExamDomain(name, item.optInt("question_count")))
            }
        }
    } finally {
        connection.disconnect()
    }
}

private suspend fun fetchExamQuestions(
    discipline: String,
    offset: Int,
    limit: Int = 30
): List<ExamQuestion> = withContext(Dispatchers.IO) {
    val url = BuildConfig.SUPABASE_URL.trimEnd('/') + "/rest/v1/rpc/exam_distinct_questions"
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15000
        readTimeout = 30000
        doOutput = true
        setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
        setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_KEY}")
        setRequestProperty("Content-Type", "application/json")
        setRequestProperty("Accept", "application/json")
    }
    try {
        val payload = JSONObject()
            .put("p_category", discipline)
            .put("p_offset", offset.coerceAtLeast(0))
            .put("p_limit", limit.coerceIn(1, 100))
        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (status !in 200..299) throw IOException("Chargement des questions impossible (HTTP $status).")
        val array = JSONArray(body)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val raw = item.optString("description")
                val details = runCatching { JSONObject(raw) }.getOrNull()
                val optionsArray = details?.optJSONArray("options")
                val options = buildList {
                    if (optionsArray != null) {
                        for (optionIndex in 0 until optionsArray.length()) {
                            optionsArray.optString(optionIndex).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                val questionText = details?.optString("question").orEmpty().ifBlank {
                    item.optString("title").ifBlank { "Question" }
                }
                add(
                    ExamQuestion(
                        id = item.optLong("id"),
                        title = item.optString("title"),
                        question = questionText,
                        options = options,
                        answer = details?.optString("answer").orEmpty(),
                        explanation = details?.optString("explanation").orEmpty()
                    )
                )
            }
        }
    } finally {
        connection.disconnect()
    }
}

@Composable
private fun ExamQuestionBankCard() {
    val scope = rememberCoroutineScope()
    var domains by remember { mutableStateOf<List<ExamDomain>>(emptyList()) }
    var selectedDomain by remember { mutableStateOf<ExamDomain?>(null) }
    var questions by remember { mutableStateOf<List<ExamQuestion>>(emptyList()) }
    var offset by remember { mutableStateOf(0) }
    var loadingDomains by remember { mutableStateOf(true) }
    var loadingQuestions by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf<Set<Long>>(emptySet()) }

    fun loadDomains() {
        scope.launch {
            loadingDomains = true
            error = ""
            try {
                domains = fetchExamDomains()
                if (domains.isEmpty()) error = "Aucun domaine publié n’est disponible pour le moment."
            } catch (failure: Exception) {
                error = failure.message ?: "Impossible de charger les domaines."
            } finally {
                loadingDomains = false
            }
        }
    }

    LaunchedEffect(Unit) { loadDomains() }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            AppText("BANQUE DE QUESTIONS ET DOMAINES", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
            AppText("Choisissez un domaine pour afficher ses questions publiées, les propositions de réponse et les explications.")
            if (selectedDomain == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppText("${domains.size} domaine(s) disponible(s)", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { loadDomains() }, enabled = !loadingDomains) { AppText("Actualiser") }
                }
                if (loadingDomains) {
                    CircularProgressIndicator()
                } else {
                    domains.forEach { domain ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                selectedDomain = domain
                                questions = emptyList()
                                offset = 0
                                revealed = emptySet()
                                loadingQuestions = true
                                error = ""
                                scope.launch {
                                    try {
                                        questions = fetchExamQuestions(domain.discipline, 0)
                                    } catch (failure: Exception) {
                                        error = failure.message ?: "Impossible de charger les questions."
                                    } finally {
                                        loadingQuestions = false
                                    }
                                }
                            }
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    AppText(domain.discipline, fontWeight = FontWeight.SemiBold)
                                    AppText("${domain.questionCount} question(s)", style = MaterialTheme.typography.bodySmall)
                                }
                                AppText("Ouvrir  ›", color = Color(0xFF1565C0))
                            }
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        selectedDomain = null
                        questions = emptyList()
                        offset = 0
                        error = ""
                    }) { AppText("← Domaines") }
                    Column(Modifier.weight(1f)) {
                        AppText(selectedDomain!!.discipline, fontWeight = FontWeight.Bold)
                        AppText("${selectedDomain!!.questionCount} question(s) publiées", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (loadingQuestions) {
                    CircularProgressIndicator()
                } else if (questions.isEmpty() && error.isBlank()) {
                    AppText("Aucune question disponible dans ce domaine.")
                }
                questions.forEachIndexed { index, question ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppText("QUESTION ${offset + index + 1}", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                            AppText(question.question, fontWeight = FontWeight.SemiBold)
                            question.options.forEachIndexed { optionIndex, option ->
                                AppText("${('A'.code + optionIndex).toChar()}. $option")
                            }
                            TextButton(onClick = {
                                revealed = if (question.id in revealed) revealed - question.id else revealed + question.id
                            }) {
                                AppText(if (question.id in revealed) "Masquer la réponse" else "Voir la réponse et l’explication")
                            }
                            if (question.id in revealed) {
                                if (question.answer.isNotBlank()) AppText("Bonne réponse : ${question.answer}", color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                                if (question.explanation.isNotBlank()) AppText("Explication : ${question.explanation}")
                            }
                        }
                    }
                }
                if (questions.isNotEmpty() && offset + questions.size < selectedDomain!!.questionCount) {
                    OutlinedButton(
                        onClick = {
                            val nextOffset = offset + questions.size
                            loadingQuestions = true
                            error = ""
                            scope.launch {
                                try {
                                    val next = fetchExamQuestions(selectedDomain!!.discipline, nextOffset)
                                    questions = questions + next
                                    offset = 0
                                } catch (failure: Exception) {
                                    error = failure.message ?: "Impossible de charger la suite."
                                } finally {
                                    loadingQuestions = false
                                }
                            }
                        },
                        enabled = !loadingQuestions,
                        modifier = Modifier.fillMaxWidth()
                    ) { AppText(if (loadingQuestions) "Chargement…" else "Charger les questions suivantes") }
                }
            }
            if (error.isNotBlank()) {
                AppText(error, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = {
                    if (selectedDomain == null) loadDomains() else {
                        val domain = selectedDomain!!
                        loadingQuestions = true
                        scope.launch {
                            try {
                                questions = fetchExamQuestions(domain.discipline, questions.size)
                                offset = 0
                                error = ""
                            } catch (failure: Exception) {
                                error = failure.message ?: "Chargement impossible."
                            } finally {
                                loadingQuestions = false
                            }
                        }
                    }
                }) { AppText("Réessayer") }
            }
        }
    }
}

private data class WiktionnaireEntry(
    val title: String,
    val extract: String,
    val sourceUrl: String
)

private suspend fun fetchWiktionnaireEntry(word: String): WiktionnaireEntry =
    withContext(Dispatchers.IO) {
        val encoded = Uri.encode(word.trim())
        val url = "https://fr.wiktionary.org/api/rest_v1/page/summary/$encoded"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 18000
            setRequestProperty("Accept", "application/json")
            setRequestProperty(
                "User-Agent",
                "TECHNONKJJEAN-Android/1.0 (https://ngwakalajean01-cell.github.io/technonkjjean/; ngwakalajean01@gmail.com)"
            )
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status == 404) throw IOException("Ce mot n’a pas été trouvé dans le Wiktionnaire français.")
            if (status !in 200..299) throw IOException("Le dictionnaire est momentanément indisponible (HTTP $status).")
            val json = JSONObject(body)
            val extract = json.optString("extract").trim()
            if (extract.isBlank()) throw IOException("Aucune définition textuelle disponible pour ce mot.")
            WiktionnaireEntry(
                title = json.optString("title", word).ifBlank { word },
                extract = extract,
                sourceUrl = json.optJSONObject("content_urls")
                    ?.optJSONObject("desktop")
                    ?.optString("page")
                    ?.takeIf { !it.isNullOrBlank() }
                    ?: "https://fr.wiktionary.org/wiki/$encoded"
            )
        } finally {
            connection.disconnect()
        }
    }

@Composable
private fun WiktionnaireDictionaryCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var word by remember { mutableStateOf("") }
    var entry by remember { mutableStateOf<WiktionnaireEntry?>(null) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            AppText("DICTIONNAIRE FRANÇAIS", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
            AppText("Recherchez un mot français pour consulter sa définition et ses informations linguistiques.")
            OutlinedTextField(
                value = word,
                onValueChange = { word = it },
                label = { AppText("Mot à rechercher") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    val term = word.trim()
                    if (term.isBlank()) {
                        message = "Saisissez un mot à rechercher."
                    } else {
                        scope.launch {
                            loading = true
                            message = ""
                            val cache = context.getSharedPreferences("wiktionnaire_cache", Context.MODE_PRIVATE)
                            val cacheKey = "entry_" + term.lowercase(java.util.Locale.ROOT)
                            val cached = cache.getString(cacheKey, null)
                            if (!cached.isNullOrBlank()) {
                                runCatching {
                                    val saved = JSONObject(cached)
                                    entry = WiktionnaireEntry(
                                        saved.optString("title"),
                                        saved.optString("extract"),
                                        saved.optString("sourceUrl")
                                    )
                                }
                            }
                            try {
                                val fresh = fetchWiktionnaireEntry(term)
                                entry = fresh
                                cache.edit().putString(
                                    cacheKey,
                                    JSONObject()
                                        .put("title", fresh.title)
                                        .put("extract", fresh.extract)
                                        .put("sourceUrl", fresh.sourceUrl)
                                        .toString()
                                ).apply()
                            } catch (error: Exception) {
                                message = error.message ?: "Recherche impossible."
                                if (entry != null) message += " Affichage de la dernière définition enregistrée sur cet appareil."
                            } finally {
                                loading = false
                            }
                        }
                    }
                },
                enabled = !loading,
                modifier = Modifier.fillMaxWidth()
            ) {
                AppText(if (loading) "Recherche…" else "RECHERCHER")
            }
            if (message.isNotBlank()) AppText(message, color = MaterialTheme.colorScheme.error)
            entry?.let { result ->
                androidx.compose.material3.HorizontalDivider()
                AppText(result.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                AppText(result.extract)
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(result.sourceUrl)))
                        }.onFailure { message = "Impossible d’ouvrir la page source." }
                    }
                ) { AppText("Consulter l’article complet du Wiktionnaire") }
                AppText(
                    "Source : Wiktionnaire, dictionnaire libre. Texte sous licence CC BY-SA 4.0 (attribution et partage dans les mêmes conditions).",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF52647A)
                )
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://creativecommons.org/licenses/by-sa/4.0/")))
                        }
                    }
                ) { AppText("Conditions de la licence CC BY-SA 4.0") }
            }
            AppText(
                "Les définitions sont consultées depuis le Wiktionnaire. Une recherche déjà effectuée peut rester disponible hors connexion sur cet appareil.",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF52647A)
            )
        }
    }
}


@Composable
private fun ServiceWorkspaceCard(serviceNumber: Int, serviceTitle: String) {
    if (serviceNumber == 20) {
        WiktionnaireDictionaryCard()
    } else if (serviceNumber == 25) {
        ExamQuestionBankCard()
    } else {
        val guide = serviceWorkspaceGuide(serviceNumber)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppText("ESPACE DE TRAVAIL — $serviceTitle", fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                AppText(guide.objective)
                AppText("PRÉPARATION ET ÉTAPES", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                guide.preparation.forEachIndexed { index, step ->
                    AppText("${index + 1}. $step")
                }
                AppText("LIVRABLES ATTENDUS", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                guide.deliverables.forEach { deliverable -> AppText("• $deliverable") }
                AppText("PROCHAINE ÉTAPE", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                AppText(guide.nextStep)
                AppText(
                    "Les fichiers finaux sont ajoutés par ADM dans « Documents associés ». Cette fiche vous aide à préparer et suivre la prestation ; elle ne remplace pas la réalisation ni la validation par ADM.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF52647A)
                )
            }
        }
    }
}

private fun serviceWorkspaceGuide(number: Int): ServiceWorkspaceGuide = when (number) {
    1 -> ServiceWorkspaceGuide(
        "Préparer une affiche publicitaire claire et adaptée à votre activité.",
        listOf("Indiquez le nom de l'activité, le slogan et l'objectif de l'affiche.", "Fournissez les coordonnées, dates, lieux et tarifs à afficher.", "Ajoutez votre logo et les photos à utiliser, si vous en avez.", "Relisez le projet avant de confirmer la version finale."),
        listOf("Visuel publicitaire final dans le format convenu avec ADM.", "Version prête à être partagée sur les canaux numériques."),
        "Transmettez les textes exacts et les images à intégrer à ADM."
    )
    2 -> ServiceWorkspaceGuide(
        "Préparer le site Web de présentation de votre petite entreprise.",
        listOf("Présentez l'entreprise, ses activités et ses coordonnées.", "Listez les pages souhaitées : accueil, services, à propos et contact.", "Fournissez le logo, les photos et les liens de vos réseaux.", "Vérifiez le contenu et l'affichage du site avant validation."),
        listOf("Site Web de présentation publié ou lien de prévisualisation.", "Coordonnées et informations commerciales vérifiées."),
        "Rassemblez les textes, images et coordonnées de l'entreprise."
    )
    3 -> ServiceWorkspaceGuide(
        "Définir une identité visuelle reconnaissable pour votre marque.",
        listOf("Précisez le nom exact et le domaine d'activité.", "Décrivez le style souhaité et les couleurs préférées.", "Joignez des exemples ou références visuelles, si disponibles.", "Validez la proposition avant la livraison finale."),
        listOf("Logo final dans les formats convenus.", "Déclinaisons et indications de couleurs selon le dossier validé."),
        "Envoyez le nom de marque, le secteur et vos préférences graphiques."
    )
    4 -> ServiceWorkspaceGuide(
        "Organiser vos produits ou services dans un catalogue WhatsApp Business.",
        listOf("Préparez les noms et descriptions de chaque produit ou service.", "Ajoutez les prix, variantes et photos correspondantes.", "Confirmez le numéro WhatsApp Business à utiliser.", "Vérifiez l'ordre et les informations du catalogue."),
        listOf("Catalogue structuré et contenus produits prêts à intégrer.", "Fiches produits avec noms, descriptions et prix validés."),
        "Préparez les photos, prix et descriptions de vos articles."
    )
    5 -> ServiceWorkspaceGuide(
        "Structurer la présentation et la communication numérique de votre église ou association.",
        listOf("Indiquez le nom officiel, la mission et les contacts.", "Présentez les activités, programmes et horaires.", "Fournissez le logo, les photos et les liens utiles.", "Validez les informations destinées au public."),
        listOf("Présentation numérique de l'organisation.", "Supports ou contenus de communication convenus avec ADM."),
        "Rassemblez les informations officielles et les contacts de l'organisation."
    )
    6 -> ServiceWorkspaceGuide(
        "Préparer un dossier professionnel de présentation de votre projet entrepreneurial.",
        listOf("Décrivez le projet, le problème traité et la solution proposée.", "Précisez les clients visés, les produits et les services.", "Fournissez les informations financières et administratives disponibles.", "Relisez les données et corrigez toute information inexacte."),
        listOf("Dossier professionnel structuré et mis en forme.", "Synthèse du projet et éléments fournis par le porteur."),
        "Préparez les informations du projet et les pièces déjà disponibles."
    )
    7 -> ServiceWorkspaceGuide(
        "Préparer la présentation publicitaire de votre entreprise sur TECHNONKJJEAN.",
        listOf("Indiquez le nom, le secteur et la localisation de l'entreprise.", "Rédigez un texte court présentant l'offre.", "Ajoutez un visuel et les coordonnées de contact.", "Vérifiez la publicité avant sa mise en ligne."),
        listOf("Contenu publicitaire validé.", "Publication ou emplacement publicitaire selon les modalités confirmées par ADM."),
        "Fournissez la présentation, le visuel et le contact professionnel."
    )
    8 -> ServiceWorkspaceGuide(
        "Préparer votre fiche dans l'annuaire des professionnels et prestataires.",
        listOf("Indiquez votre nom professionnel et votre spécialité.", "Décrivez vos compétences et les services proposés.", "Ajoutez vos contacts et votre zone d'intervention.", "Vérifiez les informations publiques avant publication."),
        listOf("Fiche professionnelle structurée.", "Référencement dans l'annuaire après validation ADM."),
        "Complétez votre identité professionnelle, vos services et vos coordonnées."
    )
    9 -> ServiceWorkspaceGuide(
        "Créer une carte de visite numérique professionnelle.",
        listOf("Confirmez votre nom, fonction et entreprise.", "Fournissez téléphone, e-mail et adresse professionnelle.", "Ajoutez logo, photo et liens à faire apparaître.", "Vérifiez l'exactitude de chaque coordonnée."),
        listOf("Carte de visite numérique finalisée.", "Fichier ou lien de partage selon le format convenu."),
        "Envoyez les coordonnées exactes et les éléments visuels."
    )
    10 -> ServiceWorkspaceGuide(
        "Organiser votre demande de formation numérique pour professionnels.",
        listOf("Précisez le sujet et les compétences à acquérir.", "Indiquez votre niveau actuel et vos objectifs.", "Proposez vos disponibilités et le mode de formation souhaité.", "Consultez le programme et les conditions confirmés par ADM."),
        listOf("Programme ou plan de formation confirmé.", "Instructions d'accès aux contenus ou séances publiées par ADM."),
        "Décrivez le sujet, votre niveau et le résultat attendu."
    )
    11 -> ServiceWorkspaceGuide(
        "Préparer une annonce immobilière complète et vérifiable.",
        listOf("Précisez le type de bien et sa localisation.", "Indiquez le prix, les caractéristiques et les conditions.", "Ajoutez des photos récentes et un contact autorisé.", "Vérifiez l'exactitude de l'annonce avant publication."),
        listOf("Annonce immobilière mise en forme.", "Publication après vérification et validation ADM."),
        "Rassemblez les caractéristiques, le prix et les photos du bien."
    )
    12 -> ServiceWorkspaceGuide(
        "Organiser la communication d'une activité ou d'un événement évangélique.",
        listOf("Indiquez l'église, le thème et l'objectif de l'activité.", "Précisez date, horaires, lieu et intervenants.", "Fournissez les textes, logos et visuels autorisés.", "Validez les annonces et le calendrier de communication."),
        listOf("Plan de communication de l'activité.", "Supports d'annonce convenus et validés."),
        "Transmettez le programme officiel et les informations de l'événement."
    )
    13 -> ServiceWorkspaceGuide(
        "Suivre votre demande de diagnostic, maintenance ou assistance informatique.",
        listOf("Indiquez l'appareil, sa marque et son modèle.", "Décrivez les symptômes et les messages d'erreur.", "Précisez les essais déjà effectués et joignez des photos utiles.", "Attendez le diagnostic et les consignes d'intervention d'ADM."),
        listOf("Diagnostic ou compte rendu d'intervention.", "Consignes, résultat et éventuelles recommandations techniques."),
        "Décrivez la panne et identifiez précisément l'appareil concerné."
    )
    14 -> ServiceWorkspaceGuide(
        "Définir les besoins numériques de votre école ou centre de formation.",
        listOf("Présentez l'établissement et ses coordonnées.", "Décrivez les besoins : communication, gestion ou information.", "Précisez les catégories d'utilisateurs concernés.", "Validez le périmètre et les modalités proposées par ADM."),
        listOf("Proposition de solution numérique adaptée.", "Supports ou documents de prise en main convenus."),
        "Présentez l'établissement et les difficultés à résoudre."
    )
    15 -> ServiceWorkspaceGuide(
        "Préparer l'amélioration des photos de vos produits.",
        listOf("Envoyez les photos originales en bonne résolution.", "Précisez le nom du produit et son usage commercial.", "Indiquez le fond, le style et le format souhaités.", "Vérifiez que le rendu respecte fidèlement le produit réel."),
        listOf("Photos de produits retouchées selon les consignes validées.", "Fichiers finaux dans les formats convenus avec ADM."),
        "Sélectionnez les photos originales et décrivez le rendu souhaité."
    )
    16 -> ServiceWorkspaceGuide(
        "Organiser un accompagnement scolaire adapté au niveau de l'élève.",
        listOf("Indiquez la classe, le niveau et la matière.", "Précisez les chapitres ou difficultés à travailler.", "Décrivez l'objectif : révision, devoir ou préparation d'examen.", "Convenez des horaires et du mode d'accompagnement avec ADM."),
        listOf("Plan de soutien ou programme de séances.", "Exercices et ressources pédagogiques convenus."),
        "Précisez la classe, la matière et les difficultés rencontrées."
    )
    17 -> ServiceWorkspaceGuide(
        "Préparer la création d'un contenu audio ou vidéo.",
        listOf("Décrivez le sujet, le public et l'objectif du contenu.", "Fournissez le script ou les idées principales.", "Indiquez la durée, la langue et le format souhaités.", "Joignez les logos, images, voix ou séquences autorisés."),
        listOf("Contenu audio ou vidéo final dans le format convenu.", "Fichier prêt à être diffusé selon les spécifications validées."),
        "Transmettez le sujet, le script et les médias disponibles."
    )
    18 -> ServiceWorkspaceGuide(
        "Structurer un dossier de présentation ou de projet pour une association ou une ONG.",
        listOf("Présentez l'organisation, sa mission et sa zone d'action.", "Décrivez le problème, les bénéficiaires et les objectifs du projet.", "Fournissez activités, calendrier, budget et partenaires connus.", "Ajoutez les documents administratifs disponibles et vérifiez les données."),
        listOf("Dossier associatif ou de projet structuré.", "Synthèse et annexes fournies ou validées."),
        "Rassemblez les informations du projet et les documents de l'organisation."
    )
    19 -> ServiceWorkspaceGuide(
        "Préparer une formation pratique à l'utilisation d'une application numérique.",
        listOf("Indiquez le nom de l'application et l'appareil utilisé.", "Décrivez les actions que vous souhaitez apprendre.", "Précisez votre niveau et les difficultés rencontrées.", "Suivez les instructions, exercices et supports publiés par ADM."),
        listOf("Guide pratique ou support de formation.", "Explications et étapes d'utilisation convenues."),
        "Indiquez l'application concernée et ce que vous voulez apprendre à faire."
    )
    else -> ServiceWorkspaceGuide(
        "Préparer et suivre cette prestation avec l'administration ADM.",
        listOf("Décrivez précisément votre besoin.", "Fournissez les informations et documents nécessaires.", "Consultez les instructions publiées par ADM.", "Validez les éléments avant la livraison."),
        listOf("Livrables confirmés dans les instructions ADM."),
        "Consultez les instructions ADM et complétez les informations manquantes."
    )
}
