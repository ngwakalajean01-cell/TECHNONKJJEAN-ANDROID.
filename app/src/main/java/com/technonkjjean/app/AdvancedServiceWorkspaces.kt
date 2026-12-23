package com.technonkjjean.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale

private data class ExamQuestion(val id: Long, val title: String, val category: String, val level: String,
    val prompt: String, val options: List<String>, val answer: String, val explanation: String)

private suspend fun fetchExamQuestions(offset: Int, limit: Int = 100): List<ExamQuestion> = withContext(Dispatchers.IO) {
    val url = BuildConfig.SUPABASE_URL.trimEnd('/') +
        "/rest/v1/content?select=id,title,description&content_type=eq.exam_question&is_published=eq.true&order=id.asc&limit=$limit&offset=$offset"
    val c = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000; readTimeout = 20000
        setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
        setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_KEY}")
        setRequestProperty("Accept", "application/json")
    }
    try {
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("Chargement des questions impossible (HTTP $code).")
        val arr = JSONArray(body)
        buildList {
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val data = runCatching { JSONObject(row.optString("description")) }.getOrNull() ?: continue
                val prompt = data.optString("question").ifBlank { data.optString("prompt") }
                val answer = data.optString("answer").ifBlank { data.optString("correct_answer") }
                if (prompt.isBlank() || answer.isBlank()) continue
                val opts = data.optJSONArray("options") ?: JSONArray()
                add(ExamQuestion(row.optLong("id"), row.optString("title"), data.optString("category", "Culture générale"),
                    data.optString("level", "Tous niveaux"), prompt, (0 until opts.length()).map { opts.optString(it) },
                    answer, data.optString("explanation", "Aucune explication détaillée n’a été publiée pour cette question.")))
            }
        }
    } finally { c.disconnect() }
}

private fun normalizedAnswer(s: String): String = Normalizer.normalize(s.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace("\\p{Mn}+".toRegex(), "").replace("[^\\p{L}\\p{N}]+".toRegex(), " ").trim()

@Composable
internal fun AdvancedServiceWorkspace(number: Int, title: String) {
    when (number) {
        25 -> ExamBankWorkspace()
        26 -> CourseSummaryWorkspace()
        27 -> DigitalLearningWorkspace()
        28 -> FrenchCorrectionWorkspace()
        29 -> InventoryWorkspace()
        30 -> QrWorkspace()
        31 -> VoiceRecorderWorkspace()
    }
}

@Composable
private fun ExamBankWorkspace() {
    val scope = rememberCoroutineScope()
    var questions by remember { mutableStateOf<List<ExamQuestion>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var answers by remember { mutableStateOf<Map<Long,String>>(emptyMap()) }
    var graded by remember { mutableStateOf(false) }
    var offset by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var showSelected by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf("") }
    suspend fun loadMore() {
        loading = true; error = ""
        try {
            val page = fetchExamQuestions(offset)
            questions = (questions + page).distinctBy { it.id }
            offset += page.size
            if (page.isEmpty() && questions.isEmpty()) error = "Aucune question publiée pour le moment. Les questions apparaîtront ici après publication dans la banque de contenus."
        } catch (e: Exception) { error = e.message ?: "Erreur de chargement." }
        finally { loading = false }
    }
    LaunchedEffect(Unit) { loadMore() }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text("BANQUE ÉVOLUTIVE DE QUESTIONNAIRES", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("Capacité non limitée à 5 000 questions. Chargement par pages pour préserver les performances.")
        Text("${questions.size} question(s) chargée(s) • ${selected.size} sélectionnée(s)")
        OutlinedTextField(category, { category = it }, label = { Text("Filtrer par domaine ou métier") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { showSelected = false; graded = false }) { Text("Choisir des questions") }
            OutlinedButton(onClick = { showSelected = true; graded = false }, enabled = selected.isNotEmpty()) { Text("Voir mes questions choisies") }
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        if (showSelected) {
            Text("MES QUESTIONS ET MES RÉPONSES", fontWeight = FontWeight.Bold)
            questions.filter { it.id in selected }.forEach { q ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(q.title.ifBlank { q.category }, fontWeight = FontWeight.Bold)
                        Text(q.prompt)
                        if (q.options.isNotEmpty()) q.options.forEach { option ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(answers[q.id] == option, { answers = answers + (q.id to option); graded = false })
                                Text(option)
                            }
                        } else OutlinedTextField(answers[q.id].orEmpty(), { answers = answers + (q.id to it); graded = false },
                            label = { Text("Votre réponse") }, modifier = Modifier.fillMaxWidth())
                        if (graded) {
                            val ok = normalizedAnswer(answers[q.id].orEmpty()) == normalizedAnswer(q.answer)
                            Text(if (ok) "Bonne réponse" else "Réponse incorrecte", color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                            Text("Réponse attendue : ${q.answer}")
                            Text("Explication : ${q.explanation}")
                        }
                    }
                }
            }
            Button(onClick = { graded = true }, modifier = Modifier.fillMaxWidth()) { Text("VALIDER MES RÉPONSES") }
        } else {
            LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(questions.filter { category.isBlank() || it.category.contains(category, true) || it.title.contains(category, true) }) { q ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(q.id in selected, { selected = if (it) selected + q.id else selected - q.id })
                            Column(Modifier.weight(1f)) {
                                Text(q.title.ifBlank { q.category }, fontWeight = FontWeight.SemiBold)
                                Text(q.prompt)
                                Text("${q.category} • ${q.level}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            OutlinedButton(onClick = { scope.launch { loadMore() } }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                Text(if (loading) "Chargement…" else "Charger davantage de questions")
            }
        }
    }
}

@Composable
private fun CourseSummaryWorkspace() {
    var source by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("RÉSUMEUR DE COURS", fontWeight = FontWeight.Bold)
        OutlinedTextField(source, { source = it; summary = "" }, label = { Text("Collez le texte du cours") }, minLines = 5, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            val paragraphs = source.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotBlank() }
            summary = if (source.isBlank()) "Ajoutez d’abord le contenu du cours." else paragraphs.take(5).joinToString("\n\n") { p -> p.take(650) } +
                "\n\nPOINTS À RETENIR\n" + source.split(Regex("[.!?]")).map { it.trim() }.filter { it.length in 25..180 }.take(8).joinToString("\n• ", prefix = "• ")
        }, modifier = Modifier.fillMaxWidth()) { Text("GÉNÉRER LA FICHE DE RÉVISION") }
        if (summary.isNotBlank()) SelectionContainer { Text(summary) }
        Text("Traitement local du texte fourni : vérifiez les éléments essentiels avec le cours original.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DigitalLearningWorkspace() {
    var lesson by remember { mutableIntStateOf(0) }
    val lessons = listOf(
        "Découvrir l’ordinateur" to "Identifier l’écran, l’unité centrale, le clavier, la souris et leurs fonctions.",
        "Utiliser le clavier et la souris" to "Apprendre à saisir du texte, sélectionner, copier, coller et organiser les fichiers.",
        "Comprendre les fichiers" to "Différencier fichier et dossier, créer un dossier et enregistrer un document.",
        "Internet et sécurité" to "Reconnaître les sites fiables, protéger ses mots de passe et éviter les liens suspects.",
        "Bureautique" to "Découvrir le traitement de texte, les tableaux et les présentations."
    )
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("PARCOURS D’INITIATION AU NUMÉRIQUE", fontWeight = FontWeight.Bold)
        lessons.forEachIndexed { i, item ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text("Leçon ${i+1} — ${item.first}", fontWeight = FontWeight.Bold)
                    Text(item.second)
                    OutlinedButton(onClick = { lesson = i }) { Text(if (lesson == i) "Leçon sélectionnée" else "Étudier cette leçon") }
                }
            }
        }
        Text("Leçon active : ${lessons[lesson].first}")
        Text("Exercice : expliquez avec vos mots comment créer un dossier et y enregistrer un document.")
    }
}

@Composable
private fun FrenchCorrectionWorkspace() {
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("CORRECTEUR DE FRANÇAIS", fontWeight = FontWeight.Bold)
        OutlinedTextField(input, { input = it; output = "" }, label = { Text("Votre texte") }, minLines = 4, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            output = input.trim().replace(Regex("[ \\t]+"), " ")
                .replace(Regex("\\s+([,;:.!?])"), "$1")
                .replace(Regex("([,;:.!?])(?=\\S)"), "$1 ")
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.FRENCH) else it.toString() }
                .let { if (it.isNotBlank() && it.last() !in ".!?") "$it." else it }
        }, modifier = Modifier.fillMaxWidth()) { Text("CORRIGER LA PONCTUATION ET LA TYPOGRAPHIE") }
        if (output.isNotBlank()) {
            Text("PROPOSITION", fontWeight = FontWeight.Bold)
            SelectionContainer { Text(output) }
        }
        Text("Cette version locale corrige la typographie et la ponctuation courantes ; elle ne prétend pas détecter toutes les fautes grammaticales ou de conjugaison.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun InventoryWorkspace() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("service_inventory_local", Context.MODE_PRIVATE) }
    var name by remember { mutableStateOf("") }
    var quantity by remember { mutableStateOf("1") }
    var cost by remember { mutableStateOf("0") }
    var sale by remember { mutableStateOf("0") }
    var rows by remember { mutableStateOf(loadInventory(prefs)) }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("GESTION DE STOCK ET DES VENTES", fontWeight = FontWeight.Bold)
        OutlinedTextField(name, { name = it }, label = { Text("Nom du produit") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(quantity, { quantity = it.filter(Char::isDigit) }, label = { Text("Quantité") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(cost, { cost = it }, label = { Text("Prix d’achat unitaire (FC)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(sale, { sale = it }, label = { Text("Prix de vente unitaire (FC)") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            val q = quantity.toIntOrNull() ?: 0
            val c = cost.toDoubleOrNull(); val s = sale.toDoubleOrNull()
            if (name.isNotBlank() && q > 0 && c != null && s != null && c >= 0 && s >= 0) {
                rows = rows + InventoryRow(name.trim(), q, c, s)
                saveInventory(prefs, rows); name = ""; quantity = "1"; cost = "0"; sale = "0"
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("AJOUTER AU STOCK") }
        rows.forEachIndexed { index, row ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(row.name, fontWeight = FontWeight.Bold)
                        Text("Stock : ${row.quantity} • Achat : ${row.cost} FC • Vente : ${row.sale} FC")
                        Text("Marge unitaire estimée : ${row.sale-row.cost} FC")
                    }
                    TextButton(onClick = { rows = rows.toMutableList().also { it.removeAt(index) }; saveInventory(prefs, rows) }) { Text("Supprimer") }
                }
            }
        }
        Text("Données enregistrées sur cet appareil. Faites une sauvegarde externe pour éviter toute perte en cas de désinstallation.", style = MaterialTheme.typography.bodySmall)
    }
}
private data class InventoryRow(val name:String,val quantity:Int,val cost:Double,val sale:Double)
private fun loadInventory(p: android.content.SharedPreferences): List<InventoryRow> = runCatching {
    val a=JSONArray(p.getString("rows","[]"))
    (0 until a.length()).map { val o=a.getJSONObject(it); InventoryRow(o.getString("n"),o.getInt("q"),o.getDouble("c"),o.getDouble("s")) }
}.getOrDefault(emptyList())
private fun saveInventory(p: android.content.SharedPreferences, rows:List<InventoryRow>) {
    val a=JSONArray(); rows.forEach { a.put(JSONObject().put("n",it.name).put("q",it.quantity).put("c",it.cost).put("s",it.sale)) }
    p.edit().putString("rows",a.toString()).apply()
}

@Composable
private fun QrWorkspace() {
    val context = LocalContext.current
    var value by remember { mutableStateOf("") }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("Pour scanner, utilisez la fonction appareil photo/scan QR de votre téléphone.") }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("LECTEUR ET GÉNÉRATEUR DE QR CODES", fontWeight = FontWeight.Bold)
        OutlinedTextField(value, { value=it; qr=null }, label={Text("Texte, lien ou coordonnées")}, modifier=Modifier.fillMaxWidth())
        Button(onClick = {
            qr = runCatching {
                val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(value, com.google.zxing.BarcodeFormat.QR_CODE, 640, 640)
                Bitmap.createBitmap(640,640,Bitmap.Config.ARGB_8888).also { b ->
                    for (x in 0 until 640) for (y in 0 until 640) b.setPixel(x,y,if(matrix[x,y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                }
            }.getOrNull()
            message = if(qr==null) "Impossible de générer ce QR code." else "QR code généré."
        }, enabled=value.isNotBlank()) { Text("GÉNÉRER LE QR CODE") }
        qr?.let { Image(it.asImageBitmap(), null, Modifier.size(240.dp)) }
        OutlinedButton(onClick = {
            GmsBarcodeScanning.getClient(context).startScan()
                .addOnSuccessListener { barcode -> value = barcode.rawValue.orEmpty(); message = if (value.isBlank()) "Aucun contenu lisible." else "QR code lu avec succès." }
                .addOnFailureListener { message = "Lecture indisponible : vérifiez Google Play Services et réessayez." }
        }, modifier=Modifier.fillMaxWidth()) { Text("SCANNER UN QR CODE") }
        Text(message)
        Text("Le scanner utilise Google Code Scanner lorsqu’il est disponible sur l’appareil.", style=MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun VoiceRecorderWorkspace() {
    val context = LocalContext.current
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var recording by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Enregistrement au format M4A/AAC.") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) message = "Autorisation du microphone refusée."
    }
    DisposableEffect(Unit) { onDispose { runCatching { recorder?.release() }; runCatching { player?.release() } } }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("ENREGISTREUR VOCAL", fontWeight=FontWeight.Bold)
        Button(onClick = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                permission.launch(Manifest.permission.RECORD_AUDIO)
            } else if (!recording) {
                runCatching {
                    val f=File(context.getExternalFilesDir(null), "vocal_${System.currentTimeMillis()}.m4a")
                    val r=if(Build.VERSION.SDK_INT>=31) MediaRecorder(context) else MediaRecorder()
                    r.setAudioSource(MediaRecorder.AudioSource.MIC); r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); r.setOutputFile(f.absolutePath); r.prepare(); r.start()
                    recorder=r; file=f; recording=true; message="Enregistrement en cours…"
                }.onFailure { message=it.message ?: "Démarrage impossible." }
            } else {
                runCatching { recorder?.stop(); recorder?.release() }.onFailure { message="Enregistrement trop court ou interrompu." }
                recorder=null; recording=false; message="Enregistrement enregistré dans le stockage privé de l’application."
            }
        }, modifier=Modifier.fillMaxWidth()) { Text(if(recording) "ARRÊTER L’ENREGISTREMENT" else "DÉMARRER L’ENREGISTREMENT") }
        OutlinedButton(onClick = {
            val f=file
            if(f!=null && f.exists()) runCatching { player?.release(); player=MediaPlayer().apply { setDataSource(f.absolutePath); prepare(); start() }; message="Lecture en cours." }
                .onFailure { message="Lecture impossible." }
            else message="Aucun enregistrement disponible dans cette session."
        }, enabled=!recording && file!=null, modifier=Modifier.fillMaxWidth()) { Text("ÉCOUTER") }
        Text(message)
        Text("Format disponible : M4A (AAC). La conversion vers d’autres formats n’est pas activée dans cette version.", style=MaterialTheme.typography.bodySmall)
    }
}
