package com.technonkjjean.app

import android.content.Intent
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaCodec
import java.nio.ByteBuffer
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private data class ToolQuestion(val id: Long, val prompt: String, val options: List<String>)
private data class ExamDomain(val name: String, val count: Int)
private data class ExamReview(
    val id: Long,
    val prompt: String,
    val userAnswer: String,
    val correct: Boolean,
    val expectedAnswer: String,
    val explanation: String
)

@Composable
internal fun ClientServiceToolsPage(
    serviceNumber: Int,
    serviceTitle: String,
    prefs: android.content.SharedPreferences,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var input by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("Mathématiques") }
    var sourceLanguage by remember { mutableStateOf("Français") }
    var targetLanguage by remember { mutableStateOf("Lingala") }
    var result by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var qrBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var scanned by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var audioFile by remember { mutableStateOf<File?>(null) }
    var audioFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var audioPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var recordingMessage by remember { mutableStateOf("") }
    var stockName by remember { mutableStateOf("") }
    var stockQuantity by remember { mutableStateOf("1") }
    var stockBuy by remember { mutableStateOf("") }
    var stockSell by remember { mutableStateOf("") }
    var stockJson by remember { mutableStateOf(prefs.getString("client_service_stock_v1", "[]") ?: "[]") }
    var questions by remember { mutableStateOf<List<ToolQuestion>>(emptyList()) }
    var answers by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var selectedQuestionIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var examDomains by remember { mutableStateOf<List<ExamDomain>>(emptyList()) }
    var selectedExamDomain by remember { mutableStateOf("") }
    var examStage by remember { mutableStateOf("domains") }
    var currentQuestionIndex by remember { mutableStateOf(0) }
    var examReview by remember { mutableStateOf<ExamReview?>(null) }
    var examFinalResult by remember { mutableStateOf("") }
    var examLoading by remember { mutableStateOf(false) }
    var examHistory by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var examHistoryLoading by remember { mutableStateOf(false) }

    suspend fun callTool(task: String, extra: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
        val token = prefs.getString("SESSION_TOKEN", "").orEmpty()
        if (token.isBlank()) throw IOException("Session expirée. Reconnectez-vous.")
        val payload = JSONObject(extra.toString()).put("sessionToken", token).put("task", task)
        val url = BuildConfig.SUPABASE_URL.trimEnd('/') + "/functions/v1/client-service-tools"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 90000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_KEY}")
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(body) }.getOrElse { throw IOException("Réponse serveur illisible (HTTP $code).") }
            if (code !in 200..299 || !json.optBoolean("success", false)) {
                throw IOException(json.optString("error", "Service temporairement indisponible."))
            }
            json
        } finally { connection.disconnect() }
    }

 
    suspend fun loadExamQuestions(domain: String) {
        val loaded = mutableListOf<ToolQuestion>()
        var offset = 0
        var hasMore = true
        while (hasMore) {
            val response = callTool(
                "exam_list",
                JSONObject().put("category", domain).put("offset", offset).put("limit", 1000)
            )
            val array = response.optJSONArray("questions") ?: JSONArray()
            for (i in 0 until array.length()) {
                val q = array.optJSONObject(i) ?: continue
                val opts = q.optJSONArray("options") ?: JSONArray()
                val options = (0 until opts.length())
                    .map { opts.optString(it).trim() }
                    .filter { it.isNotBlank() && it.lowercase(Locale.ROOT) != "null" }
                loaded.add(ToolQuestion(q.optLong("id"), q.optString("prompt"), options))
            }
            val nextOffset = response.optInt("nextOffset", offset + array.length())
            hasMore = response.optBoolean("hasMore", array.length() == 1000) &&
                nextOffset > offset && array.length() > 0
            offset = nextOffset
        }
        questions = loaded
        if (loaded.isEmpty()) error = "Aucune question publiée et exploitable dans ce domaine."
    }

    suspend fun loadExamHistory() {
        examHistoryLoading = true
        try {
            val response = callTool("exam_history")
            val array = response.optJSONArray("attempts") ?: JSONArray()
            examHistory = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
        } finally {
            examHistoryLoading = false
        }
    }

    LaunchedEffect(serviceNumber) {
        if (serviceNumber == 25) {
            examLoading = true
            error = ""
            try {
                val response = callTool("exam_domains")
                val array = response.optJSONArray("domains") ?: JSONArray()
                examDomains = (0 until array.length()).mapNotNull { i ->
                    val row = array.optJSONObject(i) ?: return@mapNotNull null
                    val name = row.optString("name").trim()
                    val count = row.optInt("count")
                    if (name.isBlank() || count <= 0) null else ExamDomain(name, count)
                }.sortedBy { it.name.lowercase(Locale.ROOT) }
            } catch (e: Exception) {
                error = e.message ?: "Impossible de charger les domaines publiés."
            } finally {
                examLoading = false
            }
        }
    }

    fun runAi(task: String, extra: JSONObject = JSONObject()) {
        if (input.isBlank()) { error = "Saisissez d'abord un texte ou un exercice."; return }
        val dictionaryKey = "dictionary_cache_" + input.trim().lowercase(Locale.ROOT)
        if (task == "dictionary_lookup") {
            val cached = prefs.getString(dictionaryKey, null)
            if (!cached.isNullOrBlank()) { result = cached; error = "Résultat du cache local (consultable hors connexion)."; return }
        }
        scope.launch {
            busy = true; error = ""; result = ""
            try {
                result = callTool(task, extra.put("text", input.trim())).optString("answer")
                if (task == "dictionary_lookup" && result.isNotBlank()) {
                    prefs.edit().putString(dictionaryKey, result).apply()
                }
            } catch (e: Exception) { error = e.message ?: "Traitement impossible." }
            finally { busy = false }
        }
    }

    fun beginAudioRecording() {
        runCatching {
            val file = File(context.filesDir, "audio_${System.currentTimeMillis()}.m4a")
            val rec = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setOutputFile(file.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
            audioFile = file
            recording = true
            error = ""
        }.onFailure { error = "Enregistrement impossible : ${it.message}" }
    }

    val recordPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) beginAudioRecording()
        else error = "L'autorisation du microphone est nécessaire pour enregistrer."
    }

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
        if (response.resultCode == android.app.Activity.RESULT_OK) {
            input = response.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        }
    }
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { response ->
        scanned = response.contents.orEmpty()
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { recorder?.release() }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp)) {
        TextButton(onClick = onBack) { Text("← Retour aux services") }
        Text(serviceTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Votre espace de travail reste accessible après validation ADM et confirmation du paiement.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))

        when (serviceNumber) {
            20, 21, 22, 23, 26, 27, 28 -> {
                if (serviceNumber == 22) OutlinedTextField(subject, { subject = it }, label = { Text("Matière scolaire") }, modifier = Modifier.fillMaxWidth())
                if (serviceNumber == 23) {
                    OutlinedTextField(sourceLanguage, { sourceLanguage = it }, label = { Text("Langue source") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(targetLanguage, { targetLanguage = it }, label = { Text("Langue cible") }, modifier = Modifier.fillMaxWidth())
                    Text("Langues prises en charge : Français, English, Lingala, Kikongo, Swahili et Tshiluba.")
                }
                OutlinedTextField(
                    input, { input = it },
                    label = { Text(when (serviceNumber) {
                        20 -> "Mot à rechercher"; 21 -> "Exercice mathématique"; 22 -> "Votre question"
                        23 -> "Texte à traduire"; 26 -> "Cours à résumer"; 27 -> "Thème informatique"
                        else -> "Texte à corriger"
                    }) },
                    modifier = Modifier.fillMaxWidth(), minLines = 4
                )
                Button(enabled = !busy, onClick = {
                    when (serviceNumber) {
                        20 -> runAi("dictionary_lookup")
                        21 -> runAi("math_assistant")
                        22 -> runAi("school_assistant", JSONObject().put("subject", subject))
                        23 -> runAi("translate", JSONObject().put("sourceLanguage", sourceLanguage).put("targetLanguage", targetLanguage))
                        26 -> runAi("summarize")
                        27 -> runAi("digital_lesson")
                        28 -> runAi("correct_french")
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Traitement…" else "LANCER") }
            }
            24 -> {
                Text("Transcription vocale en texte à l'aide du moteur de reconnaissance installé sur Android.")
                OutlinedButton(onClick = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Parlez maintenant")
                    }
                    runCatching { speechLauncher.launch(intent) }.onFailure { error = "Aucun moteur de reconnaissance vocale n'est installé." }
                }, modifier = Modifier.fillMaxWidth()) { Text("🎙 DÉMARRER LA TRANSCRIPTION") }
                OutlinedTextField(input, { input = it }, label = { Text("Texte transcrit") }, modifier = Modifier.fillMaxWidth(), minLines = 5)
                Button(onClick = {
                    (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("Transcription", input))
                    result = "Texte copié."
                }, modifier = Modifier.fillMaxWidth()) { Text("COPIER LE TEXTE") }
            }
            25 -> {
                Text("BANQUE DE QUESTIONS ET EXAMENS", fontWeight = FontWeight.Bold)
                when (examStage) {
                    "domains" -> {
                        Text("CHOISISSEZ UN DOMAINE", fontWeight = FontWeight.Bold)
                        OutlinedButton(
                            enabled = !examHistoryLoading,
                            onClick = {
                                scope.launch {
                                    examHistoryLoading = true
                                    error = ""
                                    try {
                                        loadExamHistory()
                                        examStage = "history"
                                    } catch (e: Exception) {
                                        error = e.message ?: "Impossible de charger l'historique des examens."
                                    } finally {
                                        examHistoryLoading = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("MON HISTORIQUE DES EXAMENS") }
                        Text("Les domaines sont classés par ordre alphabétique. Sélectionnez celui que vous souhaitez étudier.")
                        if (examLoading) {
                            CircularProgressIndicator()
                            Text("Chargement des domaines publiés…")
                        } else if (examDomains.isEmpty() && error.isBlank()) {
                            Text("Aucun domaine publié n'a été retourné.")
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().height(520.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(examDomains, key = { it.name }) { domain ->
                                Card(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        scope.launch {
                                            selectedExamDomain = domain.name
                                            questions = emptyList()
                                            selectedQuestionIds = emptySet()
                                            answers = emptyMap()
                                            currentQuestionIndex = 0
                                            examReview = null
                                            examFinalResult = ""
                                            examStage = "questions"
                                            examLoading = true
                                            error = ""
                                            try {
                                                loadExamQuestions(domain.name)
                                            } catch (e: Exception) {
                                                error = e.message ?: "Chargement des questions impossible."
                                            } finally {
                                                examLoading = false
                                            }
                                        }
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(domain.name, fontWeight = FontWeight.Bold)
                                            Text("${domain.count} question(s) publiée(s)", style = MaterialTheme.typography.bodySmall)
                                        }
                                        Text("›", style = MaterialTheme.typography.headlineSmall)
                                    }
                                }
                            }
                        }
                    }
                    "questions" -> {
                        TextButton(onClick = {
                            examStage = "domains"
                            selectedExamDomain = ""
                            questions = emptyList()
                            selectedQuestionIds = emptySet()
                            answers = emptyMap()
                            error = ""
                        }) { Text("← RETOUR AUX DOMAINES") }
                        Text(selectedExamDomain, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("${questions.size} question(s) chargée(s). Cochez toutes celles que vous souhaitez traiter.")
                        Button(
                            enabled = selectedQuestionIds.isNotEmpty() && !examLoading,
                            onClick = {
                                currentQuestionIndex = 0
                                examReview = null
                                examStage = "answering"
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("VALIDER MES QUESTIONS (${selectedQuestionIds.size})") }
                        if (examLoading) {
                            CircularProgressIndicator()
                            Text("Chargement de toutes les questions du domaine…")
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().height(520.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(questions, key = { it.id }) { q ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = q.id in selectedQuestionIds,
                                            onCheckedChange = { checked ->
                                                selectedQuestionIds = if (checked) {
                                                    selectedQuestionIds + q.id
                                                } else {
                                                    selectedQuestionIds - q.id
                                                }
                                            }
                                        )
                                        Text(q.prompt, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                    "answering" -> {
                        val selectedQuestions = questions.filter { it.id in selectedQuestionIds }
                        val q = selectedQuestions.getOrNull(currentQuestionIndex)
                        TextButton(onClick = { examStage = "questions" }) { Text("← RETOUR À LA SÉLECTION") }
                        if (q == null) {
                            Text("Aucune question sélectionnée.")
                        } else {
                            Text(
                                "QUESTION ${currentQuestionIndex + 1} / ${selectedQuestions.size}",
                                fontWeight = FontWeight.Bold
                            )
                            Text(q.prompt, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if (q.options.isNotEmpty()) {
                                Text("Choisissez une proposition ou saisissez votre réponse :")
                                q.options.forEach { option ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            answers = answers + (q.id to option)
                                        },
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = answers[q.id] == option,
                                            onClick = { answers = answers + (q.id to option) }
                                        )
                                        Text(option)
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = answers[q.id].orEmpty(),
                                onValueChange = { answers = answers + (q.id to it) },
                                label = { Text("VOTRE RÉPONSE") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 3
                            )
                            Button(
                                enabled = answers[q.id].orEmpty().isNotBlank() && !busy,
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        error = ""
                                        try {
                                            val response = callTool(
                                                "exam_review",
                                                JSONObject().put("id", q.id).put("answer", answers[q.id].orEmpty())
                                            )
                                            val row = response.optJSONObject("review")
                                                ?: throw IOException("La correction de cette question est indisponible.")
                                            examReview = ExamReview(
                                                id = row.optLong("id"),
                                                prompt = row.optString("prompt"),
                                                userAnswer = row.optString("userAnswer"),
                                                correct = row.optBoolean("correct"),
                                                expectedAnswer = row.optString("expectedAnswer"),
                                                explanation = row.optString("explanation")
                                            )
                                            examStage = "review"
                                        } catch (e: Exception) {
                                            error = e.message ?: "Impossible de corriger cette réponse."
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("SUIVANT") }
                        }
                    }
                    "review" -> {
                        val selectedQuestions = questions.filter { it.id in selectedQuestionIds }
                        val review = examReview
                        Text("CORRECTION — QUESTION ${currentQuestionIndex + 1}", fontWeight = FontWeight.Bold)
                        Text(review?.prompt.orEmpty(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("VOTRE RÉPONSE", fontWeight = FontWeight.Bold)
                                Text(review?.userAnswer.orEmpty())
                            }
                        }
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("RÉPONSE CORRECTE", fontWeight = FontWeight.Bold, color = Color(0xFF168A3D))
                                Text(review?.expectedAnswer.orEmpty())
                            }
                        }
                        Text("DÉTAILS ET EXPLICATION", fontWeight = FontWeight.Bold)
                        Text(review?.explanation.orEmpty())
                        Text(
                            if (review?.correct == true) "✓ Bonne réponse"
                            else "✗ Réponse à corriger",
                            fontWeight = FontWeight.Bold,
                            color = if (review?.correct == true) Color(0xFF168A3D) else MaterialTheme.colorScheme.error
                        )
                        Button(
                            enabled = !busy,
                            onClick = {
                                if (currentQuestionIndex < selectedQuestions.lastIndex) {
                                    currentQuestionIndex++
                                    examReview = null
                                    examStage = "answering"
                                } else {
                                    scope.launch {
                                        busy = true
                                        error = ""
                                        try {
                                            val responses = JSONArray()
                                            selectedQuestions.forEach { question ->
                                                responses.put(
                                                    JSONObject()
                                                        .put("id", question.id)
                                                        .put("answer", answers[question.id].orEmpty())
                                                )
                                            }
                                            val graded = callTool(
                                                "exam_grade",
                                                JSONObject()
                                                    .put("category", selectedExamDomain)
                                                    .put("responses", responses)
                                            )
                                            examFinalResult =
                                                "RÉSULTAT : ${graded.optInt("score")} / ${graded.optInt("total")}\n\n" +
                                                "Votre évaluation a été enregistrée. Les réponses correctes et les explications détaillées ont été présentées question par question."
                                            examStage = "results"
                                        } catch (e: Exception) {
                                            error = e.message ?: "Impossible d'enregistrer le résultat."
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (currentQuestionIndex < selectedQuestions.lastIndex) "QUESTION SUIVANTE"
                                else "TERMINER ET ENREGISTRER"
                            )
                        }
                    }
                    "history" -> {
                        TextButton(onClick = { examStage = "domains" }) { Text("← RETOUR AUX DOMAINES") }
                        Text("HISTORIQUE DE MES EXAMENS", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        if (examHistoryLoading) {
                            CircularProgressIndicator()
                            Text("Chargement de votre historique…")
                        } else if (examHistory.isEmpty()) {
                            Text("Aucun examen terminé n'est encore enregistré.")
                        } else {
                            examHistory.forEach { attempt ->
                                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(attempt.optString("discipline", "Examen"), fontWeight = FontWeight.Bold)
                                        Text("Score : ${attempt.optInt("score")} / ${attempt.optInt("total")}")
                                        Text("Résultat : ${attempt.optInt("score_percent")}%")
                                        Text("Date : ${attempt.optString("created_at")}", style = MaterialTheme.typography.bodySmall)
                                        val responses = attempt.optJSONArray("responses") ?: JSONArray()
                                        if (responses.length() > 0) {
                                            Spacer(Modifier.height(8.dp))
                                            Text("CORRECTIONS ENREGISTRÉES", fontWeight = FontWeight.Bold)
                                            for (index in 0 until responses.length()) {
                                                val response = responses.optJSONObject(index) ?: continue
                                                Text("${index + 1}. ${response.optString("prompt")}", fontWeight = FontWeight.SemiBold)
                                                Text("Votre réponse : ${response.optString("userAnswer")}")
                                                Text("Réponse correcte : ${response.optString("expectedAnswer")}")
                                                Text("Explication : ${response.optString("explanation")}")
                                                Spacer(Modifier.height(5.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    "results" -> {
                        Text("RÉSULTAT FINAL", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(examFinalResult)
                        OutlinedButton(
                            enabled = !examHistoryLoading,
                            onClick = {
                                scope.launch {
                                    error = ""
                                    try {
                                        loadExamHistory()
                                        examStage = "history"
                                    } catch (e: Exception) {
                                        error = e.message ?: "Impossible de charger l'historique des examens."
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("VOIR MON HISTORIQUE") }
                        Button(
                            onClick = {
                                examStage = "domains"
                                selectedExamDomain = ""
                                questions = emptyList()
                                selectedQuestionIds = emptySet()
                                answers = emptyMap()
                                currentQuestionIndex = 0
                                examReview = null
                                examFinalResult = ""
                                error = ""
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("RETOURNER AUX DOMAINES") }
                    }
                }
            }
            29 -> {
                Text("Gestion des achats, des ventes, des quantités disponibles et des bénéfices. Les données restent enregistrées sur cet appareil.")
                OutlinedTextField(stockName, { stockName = it }, label = { Text("Produit") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(stockQuantity, { stockQuantity = it }, label = { Text("Quantité achetée / ajoutée") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(stockBuy, { stockBuy = it }, label = { Text("Prix d'achat unitaire (FC)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(stockSell, { stockSell = it }, label = { Text("Prix de vente unitaire (FC)") }, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    val qty = stockQuantity.toIntOrNull()
                    val buy = stockBuy.toDoubleOrNull()
                    val sell = stockSell.toDoubleOrNull()
                    if (stockName.isBlank() || qty == null || qty <= 0 || buy == null || buy < 0 || sell == null || sell < 0) {
                        error = "Vérifiez le nom, la quantité et les prix."
                    } else {
                        val arr = JSONArray(stockJson)
                        var found = false
                        for (i in 0 until arr.length()) {
                            val row = arr.optJSONObject(i) ?: continue
                            if (row.optString("name").equals(stockName.trim(), true)) {
                                row.put("quantity", row.optInt("quantity") + qty)
                                    .put("purchasePrice", buy).put("salePrice", sell)
                                found = true
                                break
                            }
                        }
                        if (!found) arr.put(JSONObject().put("name", stockName.trim()).put("quantity", qty).put("purchasePrice", buy).put("salePrice", sell))
                        stockJson = arr.toString()
                        prefs.edit().putString("client_service_stock_v1", stockJson).apply()
                        stockName = ""; stockQuantity = "1"; stockBuy = ""; stockSell = ""; error = ""
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("ENREGISTRER UN ACHAT / ENTRÉE") }
                val items = runCatching { JSONArray(stockJson) }.getOrDefault(JSONArray())
                var stockValue = 0.0
                var profit = 0.0
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    stockValue += item.optInt("quantity") * item.optDouble("purchasePrice")
                    profit += item.optInt("quantity") * (item.optDouble("salePrice") - item.optDouble("purchasePrice"))
                }
                Text("Valeur d'achat du stock : ${"%.0f".format(stockValue)} FC")
                Text("Bénéfice potentiel si tout est vendu : ${"%.0f".format(profit)} FC")
                Text("Bénéfice réalisé : ${"%.0f".format(prefs.getFloat("client_stock_realized_profit", 0f))} FC")
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(10.dp)) {
                            Text(item.optString("name"), fontWeight = FontWeight.Bold)
                            Text("En stock : ${item.optInt("quantity")} | Achat : ${item.optDouble("purchasePrice")} FC | Vente : ${item.optDouble("salePrice")} FC")
                            OutlinedButton(enabled = item.optInt("quantity") > 0, onClick = {
                                item.put("quantity", item.optInt("quantity") - 1)
                                val realized = prefs.getFloat("client_stock_realized_profit", 0f) +
                                    (item.optDouble("salePrice") - item.optDouble("purchasePrice")).toFloat()
                                stockJson = items.toString()
                                prefs.edit().putString("client_service_stock_v1", stockJson)
                                    .putFloat("client_stock_realized_profit", realized).apply()
                            }) { Text("ENREGISTRER UNE VENTE") }
                        }
                    }
                }
            }
            30 -> {
                OutlinedTextField(input, { input = it }, label = { Text("Texte, lien ou coordonnées") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                Button(onClick = {
                    if (input.isBlank()) { error = "Saisissez le contenu du QR code."; return@Button }
                    runCatching {
                        val matrix = QRCodeWriter().encode(input, BarcodeFormat.QR_CODE, 640, 640)
                        val bitmap = android.graphics.Bitmap.createBitmap(640, 640, android.graphics.Bitmap.Config.ARGB_8888)
                        for (x in 0 until 640) for (y in 0 until 640) bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                        qrBitmap = bitmap; error = ""
                    }.onFailure { error = "Génération impossible." }
                }, modifier = Modifier.fillMaxWidth()) { Text("GÉNÉRER LE QR CODE") }
                qrBitmap?.let { bitmap ->
                    Image(bitmap.asImageBitmap(), "QR code généré", Modifier.fillMaxWidth().height(230.dp))
                    OutlinedButton(onClick = {
                        runCatching {
                            val file = File(context.filesDir, "QR_${System.currentTimeMillis()}.png")
                            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                            result = "QR code enregistré dans les fichiers de l'application : ${file.name}"
                        }.onFailure { error = "Enregistrement du QR impossible." }
                    }, modifier = Modifier.fillMaxWidth()) { Text("ENREGISTRER LE QR CODE") }
                }
                Button(onClick = { scanLauncher.launch(ScanOptions().setPrompt("Scanner un QR code").setBeepEnabled(false).setOrientationLocked(false)) }, modifier = Modifier.fillMaxWidth()) { Text("SCANNER UN QR CODE") }
                if (scanned.isNotBlank()) Text("Résultat : $scanned")
            }
            31 -> {
                Text("Enregistrement vocal M4A/AAC, écoute, conservation et conversion vers 3GP lorsque le codec audio est compatible.")
                Button(onClick = {
                    if (!recording) {
                        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                            android.content.pm.PackageManager.PERMISSION_GRANTED) beginAudioRecording()
                        else recordPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                    } else {
                        runCatching { recorder?.stop() }.onFailure { error = "L'enregistrement était trop court ou a échoué." }
                        runCatching { recorder?.release() }
                        recorder = null
                        recording = false
                        audioFiles = context.filesDir.listFiles()
                            ?.filter { it.isFile && it.name.startsWith("audio_") && (it.extension == "m4a" || it.extension == "3gp") }
                            ?.sortedByDescending { it.lastModified() }.orEmpty()
                        result = "Enregistrement sauvegardé."
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (recording) "ARRÊTER ET SAUVEGARDER" else "DÉMARRER L'ENREGISTREMENT")
                }
                Text("MES ENREGISTREMENTS", fontWeight = FontWeight.Bold)
                audioFiles.forEach { file ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(10.dp)) {
                            Text(file.name, fontWeight = FontWeight.Bold)
                            Text("${file.length() / 1024} Ko")
                            OutlinedButton(onClick = {
                                runCatching {
                                    audioPlayer?.release()
                                    audioPlayer = MediaPlayer().apply { setDataSource(file.absolutePath); prepare(); start() }
                                }.onFailure { error = "Lecture impossible : ${it.message}" }
                            }, modifier = Modifier.fillMaxWidth()) { Text("ÉCOUTER") }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    busy = true; error = ""
                                    try {
                                        val target = File(context.filesDir, file.nameWithoutExtension + "_converti.3gp")
                                        convertAudioTo3gp(file.absolutePath, target.absolutePath)
                                        audioFiles = context.filesDir.listFiles()
                                            ?.filter { it.isFile && it.name.startsWith("audio_") && (it.extension == "m4a" || it.extension == "3gp") }
                                            ?.sortedByDescending { it.lastModified() }.orEmpty()
                                        result = "Conversion terminée : ${target.name}"
                                    } catch (e: Exception) { error = e.message ?: "Conversion non prise en charge par le codec." }
                                    finally { busy = false }
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("CONVERTIR EN 3GP (CODEC COMPATIBLE)") }
                        }
                    }
                }
            }
            else -> Text("Fonction non disponible.")
        }
        if (busy) CircularProgressIndicator()
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        if (result.isNotBlank()) Card(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text("RÉSULTAT", fontWeight = FontWeight.Bold)
                Text(result)
                TextButton(onClick = {
                    (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                        .setPrimaryClip(android.content.ClipData.newPlainText("Résultat", result))
                }) { Text("COPIER") }
            }
        }
    }
}


private suspend fun convertAudioTo3gp(inputPath: String, outputPath: String) = withContext(Dispatchers.IO) {
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    try {
        extractor.setDataSource(inputPath)
        var selectedTrack = -1
        var selectedFormat: android.media.MediaFormat? = null
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            if (format.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                selectedTrack = index
                selectedFormat = format
                break
            }
        }
        if (selectedTrack < 0 || selectedFormat == null) throw IOException("Aucune piste audio trouvée.")
        val mime = selectedFormat.getString(android.media.MediaFormat.KEY_MIME).orEmpty()
        if (mime !in setOf("audio/mp4a-latm", "audio/3gpp", "audio/amr-wb")) {
            throw IOException("Le codec $mime ne peut pas être converti en conteneur 3GP sur cet appareil.")
        }
        muxer = MediaMuxer(outputPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_3GPP)
        val outTrack = muxer.addTrack(selectedFormat)
        extractor.selectTrack(selectedTrack)
        muxer.start()
        val buffer = ByteBuffer.allocate(1024 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.offset = 0
            info.size = size
            info.presentationTimeUs = extractor.sampleTime
            info.flags = extractor.sampleFlags
            muxer.writeSampleData(outTrack, buffer, info)
            extractor.advance()
        }
        muxer.stop()
    } finally {
        runCatching { muxer?.release() }
        extractor.release()
    }
}
