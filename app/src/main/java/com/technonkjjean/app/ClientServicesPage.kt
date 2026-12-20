package com.technonkjjean.app

import android.content.SharedPreferences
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
    val currency: String,
    val photoUrl: String
)

private data class ServiceRequestSummary(
    val id: String,
    val serviceTitle: String,
    val requestTitle: String,
    val status: String,
    val paymentStatus: String,
    val submittedAt: String,
    val requestDescription: String,
    val adminNotes: String,
    val publishedAt: String,
    val files: List<String>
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
    ServiceMenuGroup("🎓", "Apprentissage et accompagnement des élèves", "Tutorat, soutien scolaire et accompagnement pédagogique.", listOf("Tutorat", "Exercices et révisions", "Préparation aux examens"), setOf(16), "https://images.unsplash.com/photo-1503676260728-1c00da094a0b?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🏫", "Écoles et centres de formation", "Solutions numériques destinées aux établissements scolaires et centres de formation.", listOf("Services numériques scolaires", "Gestion et communication des établissements"), setOf(14), "https://images.unsplash.com/photo-1562774053-701939374585?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("💻", "Informatique et technologies", "Création de sites Web, maintenance informatique et formations aux applications.", listOf("Création de sites Web", "Maintenance informatique", "Formation aux applications"), setOf(2, 10, 13, 19), "https://images.unsplash.com/photo-1498050108023-c5249f4df085?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🌐", "Entrepreneuriat, commerce et publicité", "Outils de visibilité commerciale, catalogues et accompagnement des entrepreneurs.", listOf("Catalogues WhatsApp Business", "Dossiers professionnels", "Publicité des entreprises", "Photos de produits avec IA"), setOf(4, 6, 7, 15), "https://images.unsplash.com/photo-1556761175-b413da4baf72?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🤝", "Églises, associations et ONG", "Services numériques, communication et préparation de dossiers pour les organisations.", listOf("Services numériques pour églises", "Communication évangélique", "Dossiers pour associations et ONG"), setOf(5, 12, 18), "https://images.unsplash.com/photo-1529156069898-49953e39b3ac?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🎨", "Création graphique et identité professionnelle", "Affiches publicitaires, logos et cartes de visite numériques.", listOf("Affiches publicitaires", "Logos et identités visuelles", "Cartes de visite numériques"), setOf(1, 3, 9), "https://images.unsplash.com/photo-1455390582262-044cdea277a8?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🏘️", "Immobilier et logement", "Publication et consultation d'annonces immobilières.", listOf("Annonces immobilières"), setOf(11), "https://images.unsplash.com/photo-1560518883-ce09059eeffa?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🎬", "Médias, audio et vidéo", "Création de contenus audio et vidéo.", listOf("Création de contenus audio", "Création de contenus vidéo"), setOf(17), "https://images.unsplash.com/photo-1492619375914-88005aa9e8fb?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("👥", "Professionnels et prestataires", "Annuaire et visibilité des professionnels et prestataires.", listOf("Annuaire des professionnels", "Référencement des prestataires"), setOf(8), "https://images.unsplash.com/photo-1521737711867-e3b97375f902?auto=format&fit=crop&w=1000&q=80")
)

@Composable
internal fun MenuPresentationPhoto(
    url: String,
    description: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(url) { mutableStateOf(false) }

    LaunchedEffect(url) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val directory = File(context.filesDir, "menu_photos").apply { mkdirs() }
                val cacheFile = File(directory, "${url.hashCode().toUInt().toString(16)}.jpg")
                val cached = if (cacheFile.exists()) BitmapFactory.decodeFile(cacheFile.absolutePath) else null
                if (cached != null) {
                    cached
                } else {
                    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10000
                        readTimeout = 15000
                        requestMethod = "GET"
                        setRequestProperty("User-Agent", "TECHNONKJJEAN-Android")
                    }
                    try {
                        if (connection.responseCode !in 200..299) null
                        else {
                            val downloaded = connection.inputStream.use { BitmapFactory.decodeStream(it) }
                            if (downloaded != null) {
                                runCatching {
                                    FileOutputStream(cacheFile).use {
                                        downloaded.compress(Bitmap.CompressFormat.JPEG, 82, it)
                                    }
                                }
                            }
                            downloaded
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
            }.getOrNull()
        }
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
    } else {
        androidx.compose.foundation.layout.Box(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFE8EEF7)),
            contentAlignment = Alignment.Center
        ) {
            if (failed) {
                Text("Photo indisponible", color = Color(0xFF52647A), style = MaterialTheme.typography.labelSmall)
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
    onNotificationMessageDismiss: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var services by remember { mutableStateOf<List<ServiceCatalogItem>>(emptyList()) }
    var requests by remember { mutableStateOf<List<ServiceRequestSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf<ServiceMenuGroup?>(null) }
    var selectedService by remember { mutableStateOf<ServiceCatalogItem?>(null) }
    var selectedRequest by remember { mutableStateOf<ServiceRequestSummary?>(null) }
    var requestDescription by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf("") }
    var resultDetails by remember { mutableStateOf("") }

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

    LaunchedEffect(notificationMessage) { reload() }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Retour") }
            Spacer(Modifier.weight(1f))
            Text("🛍️", fontSize = 30.sp)
        }
        Text(
            "TOUS LES SERVICES",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF1565C0),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "Découvrez les services disponibles, leurs conditions et leurs tarifs.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 10.dp)
        )

        if (notificationMessage.isNotBlank()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("🔔 Information", fontWeight = FontWeight.Bold)
                    Text(notificationMessage)
                    TextButton(onClick = onNotificationMessageDismiss) { Text("Fermer") }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (loading) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            Text("Chargement des services…", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        } else if (selectedRequest != null) {
            val request = selectedRequest!!
            val serviceReleased = request.status.lowercase() in setOf("approved", "published") &&
                request.paymentStatus.lowercase() in setOf("confirmed", "not_required")
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedRequest = null }) { Text("← Mes demandes") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { scope.launch { reload() } }) { Text("Actualiser") }
            }
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(request.serviceTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(request.requestTitle, fontWeight = FontWeight.SemiBold)
                    Text("État de la demande : ${serviceStatusLabel(request.status)}")
                    Text("État du paiement : ${paymentStatusLabel(request.paymentStatus)}")
                    if (request.submittedAt.isNotBlank()) Text("Envoyée le : ${request.submittedAt}", style = MaterialTheme.typography.bodySmall)
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("MON DOSSIER", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                            Text(request.requestDescription.ifBlank { "Aucune précision supplémentaire n’a été ajoutée à la demande." })
                        }
                    }
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("INSTRUCTIONS DE L’ADM", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                            Text(request.adminNotes.ifBlank { "Aucune instruction de l’administration n’a encore été publiée." })
                        }
                    }
                }
                if (request.files.isNotEmpty()) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("DOCUMENTS ASSOCIÉS", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                                request.files.forEach { fileName -> Text("• $fileName") }
                            }
                        }
                    }
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(if (serviceReleased) "ESPACE DE SERVICE OUVERT" else "SUIVI DU SERVICE", fontWeight = FontWeight.Bold, color = if (serviceReleased) Color(0xFF2E7D32) else Color(0xFF1565C0))
                            Text(
                                if (serviceReleased) "Votre demande a été validée par ADM et les conditions de paiement sont satisfaites. Consultez les instructions et les documents publiés ci-dessus pour poursuivre ce service."
                                else "L’espace de travail sera ouvert après validation de la demande par ADM et, lorsque le service est payant, après confirmation du paiement."
                            )
                            if (request.publishedAt.isNotBlank()) Text("Publication : ${request.publishedAt}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        } else if (selectedGroup == null) {
            if (errorMessage.isNotBlank()) {
                Text(errorMessage, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { scope.launch { reload() } }) { Text("Réessayer") }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(serviceMenuGroups.filter { group -> services.any { it.number in group.serviceNumbers } }) { group ->
                    val count = services.count { it.number in group.serviceNumbers }
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { selectedGroup = group },
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                            ServicePhoto(group.photoUrl, group.title)
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(group.icon, fontSize = 30.sp)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(group.title, fontWeight = FontWeight.Bold)
                                    Text(group.description, style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        if (count == 1) "1 service publié" else "$count service(s) publié(s)",
                                        color = Color(0xFF1565C0),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                Text("›", fontSize = 26.sp, color = Color(0xFF1565C0))
                            }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(8.dp))
                    Text("MES DEMANDES", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                    if (requests.isEmpty()) {
                        Text("Aucune demande enregistrée pour le moment.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        requests.forEach { request ->
                            Card(modifier = Modifier.fillMaxWidth().padding(top = 7.dp).clickable { selectedRequest = request }) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(request.serviceTitle, fontWeight = FontWeight.Bold)
                                    Text(request.requestTitle)
                                    Text("Demande : ${serviceStatusLabel(request.status)}")
                                    Text("Paiement : ${paymentStatusLabel(request.paymentStatus)}")
                                    Text("Toucher pour consulter votre dossier et les instructions ADM  ›", style = MaterialTheme.typography.labelSmall, color = Color(0xFF1565C0))
                                    if (request.submittedAt.isNotBlank()) {
                                        Text(request.submittedAt, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val group = selectedGroup!!
            val groupServices = services.filter { it.number in group.serviceNumbers }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedGroup = null }) { Text("← Catégories") }
                Spacer(Modifier.weight(1f))
                Text(group.icon, fontSize = 28.sp)
            }
            Text(group.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(group.description, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Text("DOMAINES ET ÉLÉMENTS", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
            group.features.forEach { feature ->
                Text("• " + feature, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            if (groupServices.isEmpty()) {
                Text("Aucun service n’est actuellement publié dans cette catégorie. Revenez plus tard.")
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
                                Text(service.title, fontWeight = FontWeight.Bold)
                                Text(
                                    service.description.ifBlank { "Description détaillée à compléter par l'administration." },
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    servicePriceLabel(service),
                                    color = Color(0xFF1565C0),
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text("Voir les détails et demander ce service  ›", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    selectedService?.let { service ->
        AlertDialog(
            onDismissRequest = { if (!submitting) selectedService = null },
            title = { Text("🛍️ ${service.title}") },
            text = {
                Column {
                    ServicePhoto(service.photoUrl, service.title)
                    Spacer(Modifier.height(8.dp))
                    Text(service.description.ifBlank { "Description détaillée à compléter par l'administration." })
                    Spacer(Modifier.height(8.dp))
                    Text("Tarif : ${servicePriceLabel(service)}", fontWeight = FontWeight.Bold)
                    Text("Avantages : suivi de la demande, historique et notification de son évolution.")
                    Text("Conditions : fournir les précisions nécessaires. Pour un service payant, ADM doit confirmer le paiement avant la suite du traitement.")
                    Text("Le numéro de téléphone enregistré dans votre profil sera utilisé pour votre demande.")
                    OutlinedTextField(
                        value = requestDescription,
                        onValueChange = { requestDescription = it },
                        label = { Text("Précisions sur votre demande (facultatif)") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                    if (service.price > BigDecimal.ZERO) {
                        Text(
                            "Après transmission, ADM vérifiera manuellement le paiement. L'accès ne sera ouvert qu'après confirmation.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Text(
                            "Le tarif de ce service n'est pas configuré. Votre demande sera transmise à ADM sans créer de paiement.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !submitting,
                    onClick = {
                        scope.launch {
                            submitting = true
                            try {
                                val session = prefs.getString("SESSION_TOKEN", "").orEmpty()
                                if (session.isBlank()) throw IOException("Reconnectez-vous pour envoyer une demande.")
                                val existingPending = requests.firstOrNull {
                                    it.serviceTitle.equals(service.title, ignoreCase = true) &&
                                        (it.paymentStatus == "pending" ||
                                            it.status in setOf("pending", "under_review", "correction_requested"))
                                }
                                if (existingPending != null) {
                                    resultMessage = "Vous avez déjà une demande en cours pour ce service."
                                    resultDetails = "Consultez la rubrique « Mes demandes » pour suivre sa validation par ADM."
                                    selectedService = null
                                    return@launch
                                }
                                val rpc = if (service.price > BigDecimal.ZERO) {
                                    callClientServiceRpc(
                                        "create_paid_service_request",
                                        JSONObject()
                                            .put("p_session_token", session)
                                            .put("p_service_number", service.number)
                                            .put("p_request_title", service.title)
                                            .put("p_request_description", requestDescription.trim())
                                    )
                                } else {
                                    callClientServiceRpc(
                                        "submit_service_request",
                                        JSONObject()
                                            .put("p_session_token", session)
                                            .put("p_service_number", service.number)
                                            .put("p_request_title", service.title)
                                            .put("p_request_description", requestDescription.trim())
                                    )
                                }
                                if (!rpc.optBoolean("success", false)) {
                                    throw IOException(rpc.optString("message", "La demande n'a pas été enregistrée."))
                                }
                                resultMessage = rpc.optString(
                                    "message",
                                    "Votre demande a été transmise à l'administration ADM."
                                )
                                resultDetails = if (service.price > BigDecimal.ZERO) {
                                    "Montant : ${rpc.optString("amount")} ${rpc.optString("currency", service.currency)}\n" +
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
                ) {
                    Text(if (submitting) "Transmission…" else if (service.price > BigDecimal.ZERO) "ENVOYER LA DEMANDE DE PAIEMENT" else "ENVOYER LA DEMANDE")
                }
            },
            dismissButton = {
                TextButton(enabled = !submitting, onClick = { selectedService = null }) { Text("Annuler") }
            }
        )
    }

    if (resultMessage.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { resultMessage = ""; resultDetails = "" },
            title = { Text("TECHNONKJJEAN") },
            text = {
                Column {
                    Text(resultMessage)
                    if (resultDetails.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(resultDetails, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { resultMessage = ""; resultDetails = "" }) { Text("Fermer") }
            }
        )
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
        else -> "Consultez les conditions de ce service et transmettez votre demande à ADM."
    }
}

private fun servicePriceLabel(service: ServiceCatalogItem): String =
    if (service.price > BigDecimal.ZERO) {
        "${service.price.stripTrailingZeros().toPlainString()} ${service.currency}"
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
            "/rest/v1/service_categories?select=service_number,service_title,description,price,currency,is_published&is_published=eq.true&order=service_number.asc"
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
                                val fileName = files.optJSONObject(index)?.optString("file_name").orEmpty()
                                if (fileName.isNotBlank()) add(fileName)
                            }
                        }
                    } ?: emptyList()
                )
            )
        }
    }
}
