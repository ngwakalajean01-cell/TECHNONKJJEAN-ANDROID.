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
    val submittedAt: String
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
    ServiceMenuGroup("🎓", "Apprentissage et accompagnement des élèves", "Soutien scolaire et accompagnement pédagogique.", listOf("Soutien scolaire", "Accompagnement pédagogique", "Exercices et révisions", "Préparation aux examens", "Orientation scolaire"), setOf(16)), "https://images.unsplash.com/photo-1503676260728-1c00da094a0b?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🏫", "Écoles, universités et vie étudiante", "Informations sur les établissements et la vie étudiante.", listOf("Informations sur les établissements", "Orientation universitaire", "Inscriptions et démarches", "Informations sur les formations", "Vie étudiante"), setOf(14)), "https://images.unsplash.com/photo-1562774053-701939374585?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("💼", "Emploi, carrière et opportunités", "Emploi, stages et développement de carrière.", listOf("Offres d'emploi", "Recherche de stage", "Formation professionnelle", "Conseils pour les CV", "Opportunités de carrière"), setOf(8)), "https://images.unsplash.com/photo-1521737711867-e3b97375f902?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("📅", "Gestion personnelle et organisation", "Organisation des activités et gestion du temps.", listOf("Organisation des activités", "Gestion des tâches", "Planification", "Gestion du temps", "Suivi des objectifs"), emptySet()), "https://images.unsplash.com/photo-1506784983877-45594efa4cbe?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("💻", "Informatique, numérique et technologies", "Assistance, maintenance et solutions numériques.", listOf("Assistance informatique", "Formation numérique", "Maintenance et dépannage", "Conseils technologiques", "Services informatiques"), setOf(2, 10, 13, 15, 19)), "https://images.unsplash.com/photo-1498050108023-c5249f4df085?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🌱", "Agriculture et environnement", "Informations agricoles et protection de l'environnement.", listOf("Informations agricoles", "Accompagnement des activités agricoles", "Techniques de production", "Protection de l'environnement", "Sensibilisation écologique"), emptySet()), "https://images.unsplash.com/photo-1500382017468-9049fed747ef?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🏥", "Santé et éducation sanitaire", "Prévention et éducation à la santé.", listOf("Sensibilisation sanitaire", "Informations de prévention", "Éducation à la santé", "Conseils d'hygiène", "Orientation vers les ressources sanitaires"), emptySet()), "https://images.unsplash.com/photo-1576091160399-112ba8d25d1d?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🎭", "Culture et patrimoine", "Culture, patrimoine et création de contenus.", listOf("Culture générale", "Découverte du patrimoine", "Activités culturelles", "Informations historiques", "Promotion des talents"), setOf(17)), "https://images.unsplash.com/photo-1518998053901-5348d3961a04?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🚗", "Transport et automobile", "Informations sur les transports et les véhicules.", listOf("Informations sur les transports", "Services automobiles", "Conseils d'entretien", "Informations sur les véhicules", "Orientation vers les services concernés"), emptySet()), "https://images.unsplash.com/photo-1492144534655-ae79c964c9d7?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🏢", "Entrepreneuriat, commerce et gestion", "Accompagnement des activités commerciales et entrepreneuriales.", listOf("Création d'entreprise", "Gestion commerciale", "Conseils aux entrepreneurs", "Gestion des activités", "Développement des affaires"), setOf(4, 6, 11)), "https://images.unsplash.com/photo-1556761175-b413da4baf72?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🤝", "Communauté, collaboration et événements", "Services pour les communautés et les organisations.", listOf("Activités communautaires", "Collaboration", "Organisation d'événements", "Informations sur les rencontres", "Opportunités de participation"), setOf(5, 12)), "https://images.unsplash.com/photo-1529156069898-49953e39b3ac?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("📄", "Documents et outils numériques avancés", "Création et gestion de documents numériques.", listOf("Création de documents", "Traitement de documents", "Gestion de fichiers", "Outils numériques", "Assistance documentaire"), setOf(1, 3, 9)), "https://images.unsplash.com/photo-1450101499163-c8848c66ca85?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🏛️", "Établissements, événements et administration", "Informations et accompagnement administratif.", listOf("Informations administratives", "Établissements et organismes", "Événements", "Formalités et démarches", "Informations institutionnelles"), setOf(18)), "https://images.unsplash.com/photo-1454165804606-c3d57bc86b40?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🛡️", "Confiance, sécurité et protection", "Bonnes pratiques et protection numérique.", listOf("Conseils de sécurité numérique", "Protection des données", "Protection des comptes", "Bonnes pratiques numériques", "Prévention des risques"), emptySet()), "https://images.unsplash.com/photo-1563013544-824ae1b704d3?auto=format&fit=crop&w=1000&q=80"),
    ServiceMenuGroup("🌟", "Services professionnels et opportunités commerciales", "Prestations professionnelles et opportunités commerciales.", listOf("Prestations professionnelles", "Services spécialisés", "Opportunités commerciales", "Collaboration professionnelle", "Mise en relation"), setOf(7), "https://images.unsplash.com/photo-1522071820081-009f0129c71c?auto=format&fit=crop&w=1000&q=80"),
)

@Composable
private fun ServicePhoto(url: String, description: String) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(url) { mutableStateOf(false) }

    LaunchedEffect(url) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 15000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "TECHNONKJJEAN-Android")
                }
                try {
                    if (connection.responseCode !in 200..299) null
                    else connection.inputStream.use { BitmapFactory.decodeStream(it) }
                } finally {
                    connection.disconnect()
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
            modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp))
        )
    } else {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier.fillMaxWidth().height(150.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFE8EEF7)),
            contentAlignment = Alignment.Center
        ) {
            if (failed) {
                Text("Photo momentanément indisponible", color = Color(0xFF52647A))
            } else {
                CircularProgressIndicator()
            }
        }
    }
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
        } else if (selectedGroup == null) {
            if (errorMessage.isNotBlank()) {
                Text(errorMessage, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { scope.launch { reload() } }) { Text("Réessayer") }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(serviceMenuGroups) { group ->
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
                            Card(modifier = Modifier.fillMaxWidth().padding(top = 7.dp)) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(request.serviceTitle, fontWeight = FontWeight.Bold)
                                    Text(request.requestTitle)
                                    Text("Demande : ${serviceStatusLabel(request.status)}")
                                    Text("Paiement : ${paymentStatusLabel(request.paymentStatus)}")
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
                Text("Les éléments de présentation de cette catégorie sont disponibles ci-dessous. Les prestations payantes apparaîtront après publication par ADM.")
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    items(group.features) { feature ->
                        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                ServicePhoto(group.photoUrl, feature)
                                Spacer(Modifier.height(8.dp))
                                Text(feature, fontWeight = FontWeight.Bold)
                                Text("Information et orientation — prestation à publier par ADM si une demande ou un paiement est nécessaire.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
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
                    Text(if (submitting) "Transmission…" else if (service.price > BigDecimal.ZERO) "PAYER ICI" else "ENVOYER LA DEMANDE")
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
                            description = item.optString("description"),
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
                    submittedAt = item.optString("submitted_at")
                )
            )
        }
    }
}
