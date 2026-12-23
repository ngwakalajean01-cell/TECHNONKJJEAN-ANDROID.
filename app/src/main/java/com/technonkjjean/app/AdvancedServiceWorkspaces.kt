package com.technonkjjean.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.media.MediaCodec
import android.net.Uri
import android.os.Environment
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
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
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private data class ExamQuestion(
    val id: Long, val title: String, val category: String, val level: String,
    val prompt: String, val options: List<String>, val trade: String = ""
)
private data class ExamGradeResult(val correct: Boolean, val expectedAnswer: String, val explanation: String)
private data class ExamAttemptEntry(
    val prompt: String, val userAnswer: String, val expectedAnswer: String,
    val explanation: String, val correct: Boolean
)
private data class ExamAttemptSummary(
    val id: String, val discipline: String, val score: Int, val total: Int,
    val scorePercent: Int, val createdAt: String, val responses: List<ExamAttemptEntry>
)

internal suspend fun callClientServiceTool(
    sessionToken: String, task: String, payload: JSONObject = JSONObject()
): JSONObject = withContext(Dispatchers.IO) {
    if (sessionToken.isBlank()) throw IOException("Reconnectez-vous pour utiliser ce service.")
    val connection = (URL(BuildConfig.SUPABASE_URL.trimEnd('/') + "/functions/v1/client-service-tools")
        .openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"; connectTimeout = 20000; readTimeout = 90000; doOutput = true
        setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
        setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_KEY}")
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setRequestProperty("Accept", "application/json")
    }
    try {
        val request = JSONObject(payload.toString()).put("sessionToken", sessionToken).put("task", task)
        connection.outputStream.use { it.write(request.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        val result = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
        if (code !in 200..299 || !result.optBoolean("success")) {
            throw IOException(result.optString("error").ifBlank { "Service indisponible (HTTP ${code})." })
        }
        result
    } finally { connection.disconnect() }
}

private suspend fun fetchExamQuestions(sessionToken: String, offset: Int, limit: Int = 100): List<ExamQuestion> {
    val response = callClientServiceTool(sessionToken, "exam_list",
        JSONObject().put("offset", offset).put("limit", limit))
    val array = response.optJSONArray("questions") ?: JSONArray()
    return buildList {
        for (i in 0 until array.length()) {
            val q = array.optJSONObject(i) ?: continue
            val options = q.optJSONArray("options") ?: JSONArray()
            add(ExamQuestion(
                q.optLong("id"), q.optString("title"), q.optString("category", "Culture générale"),
                q.optString("level", "Tous niveaux"), q.optString("prompt"),
                (0 until options.length()).map { options.optString(it) }.filter { it.isNotBlank() && it != "null" }, q.optString("trade")
            ))
        }
    }
}

@Composable
internal fun AdvancedServiceWorkspace(number: Int, title: String, sessionToken: String) {
    when (number) {
        25 -> ExamBankWorkspace(sessionToken)
        26 -> CourseSummaryWorkspace(sessionToken)
        27 -> DigitalLearningWorkspace(sessionToken)
        28 -> FrenchCorrectionWorkspace(sessionToken)
        29 -> InventoryWorkspace()
        30 -> QrWorkspace()
        31 -> VoiceRecorderWorkspace()
    }
}

@Composable
private fun ExamBankWorkspace(sessionToken: String) {
    val scope = rememberCoroutineScope()
    var questions by remember { mutableStateOf<List<ExamQuestion>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var answers by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var gradeResults by remember { mutableStateOf<Map<Long, ExamGradeResult>>(emptyMap()) }
    var graded by remember { mutableStateOf(false) }
    var grading by remember { mutableStateOf(false) }
    var offset by remember { mutableIntStateOf(0) }
    var hasMoreQuestions by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var showQuiz by remember { mutableStateOf(false) }
    var questionIndex by remember { mutableIntStateOf(0) }
    var category by remember { mutableStateOf("") }
    var searchText by remember { mutableStateOf("") }
    var showCategoryMenu by remember { mutableStateOf(false) }
    var finalScore by remember { mutableIntStateOf(0) }
    var finalTotal by remember { mutableIntStateOf(0) }
    var showFinalResult by remember { mutableStateOf(false) }
    var attemptSaved by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var historyLoading by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf<List<ExamAttemptSummary>>(emptyList()) }
    var expandedAttemptId by remember { mutableStateOf("") }

    val examCategories = listOf("Tous les domaines", "Agriculture", "Anatomie et physiologie", "Anglais", "Biochimie", "Biologie", "Chimie", "Commerce", "Communication", "Comptabilité", "Construction", "Droit", "Écologie", "Économie", "Éducation civique", "Électricité", "Électronique", "Entrepreneuriat", "Environnement", "Finance", "Fiscalité", "Français", "Géographie", "Géologie", "Gestion", "Histoire", "Informatique", "Latin", "Linguistique", "Littérature", "Logique", "Marketing", "Mathématiques", "Mathématiques financières", "Mécanique", "Microbiologie", "Pédagogie", "Philosophie", "Physique", "Programmation", "Psychologie", "Réseaux informatiques", "Santé et hygiène", "Sciences", "Sciences naturelles", "Sociologie", "Technologie", "Télécommunications")

    suspend fun loadMore() {
        loading = true
        error = ""
        try {
            val response = callClientServiceTool(sessionToken, "exam_list",
                JSONObject().put("offset", offset).put("limit", 100).put("category", category))
            val array = response.optJSONArray("questions") ?: JSONArray()
            val page = buildList {
                for (i in 0 until array.length()) {
                    val q = array.optJSONObject(i) ?: continue
                    val options = q.optJSONArray("options") ?: JSONArray()
                    add(ExamQuestion(
                        q.optLong("id"), q.optString("title"), q.optString("category", "Culture générale"),
                        q.optString("level", "Tous niveaux"), q.optString("prompt"),
                        (0 until options.length()).map { options.optString(it) }.filter { it.isNotBlank() && it != "null" }, q.optString("trade")
                    ))
                }
            }
            questions = (questions + page).distinctBy { it.id }
            offset = response.optInt("nextOffset", offset + page.size)
            hasMoreQuestions = response.optBoolean("hasMore", page.size == 100)
            if (page.isEmpty()) hasMoreQuestions = false
            if (page.isEmpty() && questions.isEmpty()) error = "Aucune question disponible dans ce domaine pour le moment."
        } catch (e: Exception) {
            error = e.message ?: "Chargement impossible."
        } finally {
            loading = false
        }
    }

    suspend fun loadHistory() {
        historyLoading = true
        error = ""
        try {
            val response = callClientServiceTool(sessionToken, "exam_history")
            val array = response.optJSONArray("attempts") ?: JSONArray()
            history = buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val entries = item.optJSONArray("responses") ?: JSONArray()
                    val details = buildList {
                        for (j in 0 until entries.length()) {
                            val row = entries.optJSONObject(j) ?: continue
                            add(ExamAttemptEntry(
                                row.optString("prompt"),
                                row.optString("userAnswer"),
                                row.optString("expectedAnswer"),
                                row.optString("explanation"),
                                row.optBoolean("correct")
                            ))
                        }
                    }
                    add(ExamAttemptSummary(
                        item.optString("id"),
                        item.optString("discipline", "Tous les domaines"),
                        item.optInt("score"),
                        item.optInt("total"),
                        item.optInt("score_percent"),
                        item.optString("created_at"),
                        details
                    ))
                }
            }
            showHistory = true
        } catch (e: Exception) {
            error = e.message ?: "Impossible de charger l’historique."
        } finally {
            historyLoading = false
        }
    }

    LaunchedEffect(sessionToken, category) {
        questions = emptyList()
        selected = emptySet()
        answers = emptyMap()
        gradeResults = emptyMap()
        showQuiz = false
        graded = false
        showFinalResult = false
        showHistory = false
        questionIndex = 0
        offset = 0
        hasMoreQuestions = true
        loadMore()
    }

    val selectedQuestions = questions.filter { it.id in selected }
    val currentQuestion = selectedQuestions.getOrNull(questionIndex)
    val visibleQuestions = questions.filter {
        searchText.isBlank() || it.prompt.contains(searchText, true) ||
            it.title.contains(searchText, true) || it.trade.contains(searchText, true)
    }

    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text("QUESTIONNAIRES ET BANQUE D’EXERCICES", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("Après confirmation du paiement, choisissez votre discipline et vos questions. Répondez une question à la fois, puis consultez votre correction détaillée et votre résultat final.")
        Text("${questions.size} question(s) distincte(s) chargée(s) • ${selected.size} sélectionnée(s)")
        if (category.isNotBlank() && questions.size == 1 && !loading) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("BANQUE EN COURS D’ENRICHISSEMENT", fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error)
                    Text("Une seule question réellement distincte est actuellement disponible dans cette discipline. Les répétitions automatiques ont été écartées. Les questions ne sont pas soumises à l’approbation ADM.")
                }
            }
        }

        if (!showQuiz && !showHistory) {
            OutlinedButton(
                onClick = { scope.launch { loadHistory() } },
                enabled = !historyLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (historyLoading) "Chargement de l’historique…" else "HISTORIQUE DE MES TENTATIVES")
            }
            Box {
                OutlinedButton(onClick = { showCategoryMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (category.isBlank()) "TOUS LES DOMAINES — choisir une discipline" else category)
                }
                DropdownMenu(expanded = showCategoryMenu, onDismissRequest = { showCategoryMenu = false }) {
                    examCategories.forEach { item ->
                        DropdownMenuItem(text = { Text(item) }, onClick = {
                            category = if (item == "Tous les domaines") "" else item
                            showCategoryMenu = false
                        })
                    }
                }
            }
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                label = { Text("Rechercher une question ou un sujet") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }

        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)

        if (showHistory) {
            Text("HISTORIQUE DE MES TENTATIVES", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Vos résultats et vos corrections restent enregistrés dans votre compte.")
            OutlinedButton(onClick = { showHistory = false }, modifier = Modifier.fillMaxWidth()) {
                Text("RETOURNER AUX QUESTIONNAIRES")
            }
            if (history.isEmpty()) {
                Text("Aucune tentative enregistrée pour le moment.")
            } else {
                history.forEach { attempt ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(attempt.discipline, fontWeight = FontWeight.Bold)
                            Text("${attempt.score} / ${attempt.total} — ${attempt.scorePercent} %")
                            Text(attempt.createdAt, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = {
                                expandedAttemptId = if (expandedAttemptId == attempt.id) "" else attempt.id
                            }) {
                                Text(if (expandedAttemptId == attempt.id) "MASQUER LA CORRECTION" else "VOIR LA CORRECTION")
                            }
                            if (expandedAttemptId == attempt.id) {
                                attempt.responses.forEachIndexed { index, entry ->
                                    HorizontalDivider()
                                    Text("QUESTION ${index + 1} — ${if (entry.correct) "Bonne réponse" else "Mauvaise réponse"}",
                                        fontWeight = FontWeight.Bold,
                                        color = if (entry.correct) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                                    Text(entry.prompt, fontWeight = FontWeight.SemiBold)
                                    Text("Votre réponse : ${entry.userAnswer.ifBlank { "Aucune réponse fournie" }}")
                                    Text("Bonne réponse : ${entry.expectedAnswer}", fontWeight = FontWeight.Bold)
                                    Text("Explication : ${entry.explanation}")
                                }
                            }
                        }
                    }
                }
            }
        } else if (showQuiz && graded) {
            val correctCount = gradeResults.values.count { it.correct }
            val wrongCount = (finalTotal - correctCount).coerceAtLeast(0)
            if (!showFinalResult) {
                Text("CORRECTION DÉTAILLÉE", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                selectedQuestions.forEachIndexed { index, q ->
                    val result = gradeResults[q.id]
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("QUESTION ${index + 1}", fontWeight = FontWeight.Bold)
                                Text(if (result?.correct == true) "✓ Bonne réponse" else "✗ Mauvaise réponse",
                                    color = if (result?.correct == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Bold)
                            }
                            Text(q.prompt, fontWeight = FontWeight.SemiBold)
                            val userAnswer = answers[q.id].orEmpty().ifBlank { "Aucune réponse fournie" }
                            val expectedAnswer = result?.expectedAnswer ?: "Correction indisponible"
                            val explanation = result?.explanation ?: "Aucune explication disponible."
                            Text("Votre réponse : $userAnswer")
                            Text("Bonne réponse : $expectedAnswer",
                                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            Text(if (result?.correct == true) "Résultat : Correct" else "Résultat : Incorrect")
                            Text("Explication détaillée : $explanation")
                        }
                    }
                }
                Button(onClick = { showFinalResult = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("VOIR MON RÉSULTAT FINAL")
                }
            } else {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("🏆", style = MaterialTheme.typography.displayMedium)
                        Text("FÉLICITATIONS !", style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                        Text("Vous avez terminé votre questionnaire.", fontWeight = FontWeight.SemiBold)
                        Text("$finalScore / $finalTotal", style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold)
                        Text(if (finalTotal > 0) "${(finalScore * 100) / finalTotal} % de réussite" else "Résultat indisponible")
                        Text("$correctCount bonne(s) réponse(s) • $wrongCount mauvaise(s) réponse(s)")
                        Text("Continuez à apprendre et à progresser !", style = MaterialTheme.typography.bodyMedium)
                        Text(if (attemptSaved) "Tentative enregistrée dans votre historique." else "Résultat affiché ; vérifiez l’historique après reconnexion.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                Button(onClick = {
                    showQuiz = false
                    graded = false
                    showFinalResult = false
                    attemptSaved = false
                    selected = emptySet()
                    answers = emptyMap()
                    gradeResults = emptyMap()
                    questionIndex = 0
                }, modifier = Modifier.fillMaxWidth()) { Text("TERMINER ET CHOISIR UN AUTRE QUESTIONNAIRE") }
            }
        } else if (showQuiz && currentQuestion != null) {
            Text("QUESTION ${questionIndex + 1} SUR ${selectedQuestions.size}",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            LinearProgressIndicator(
                progress = { (questionIndex + 1).toFloat() / selectedQuestions.size.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth()
            )
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(currentQuestion.prompt, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (currentQuestion.options.isNotEmpty()) {
                        currentQuestion.options.forEach { option ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = answers[currentQuestion.id] == option,
                                    onClick = { answers = answers + (currentQuestion.id to option) }
                                )
                                Text(option, modifier = Modifier.weight(1f))
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = answers[currentQuestion.id].orEmpty(),
                            onValueChange = { answers = answers + (currentQuestion.id to it) },
                            label = { Text("Votre réponse") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { questionIndex = (questionIndex - 1).coerceAtLeast(0) },
                    enabled = questionIndex > 0 && !grading, modifier = Modifier.weight(1f)) {
                    Text("PRÉCÉDENT")
                }
                Button(onClick = {
                    if (questionIndex < selectedQuestions.lastIndex) {
                        questionIndex++
                    } else {
                        scope.launch {
                            grading = true
                            error = ""
                            try {
                                val payload = JSONObject()
                                    .put("category", category.ifBlank { "Tous les domaines" })
                                    .put("responses", JSONArray().also { array ->
                                        selectedQuestions.forEach { q ->
                                            array.put(JSONObject().put("id", q.id).put("answer", answers[q.id].orEmpty()))
                                        }
                                    })
                                val result = callClientServiceTool(sessionToken, "exam_grade", payload)
                                val rows = result.optJSONArray("results") ?: JSONArray()
                                gradeResults = buildMap {
                                    for (i in 0 until rows.length()) {
                                        val item = rows.optJSONObject(i) ?: continue
                                        put(item.optLong("id"), ExamGradeResult(
                                            item.optBoolean("correct"),
                                            item.optString("expectedAnswer"),
                                            item.optString("explanation")
                                        ))
                                    }
                                }
                                finalScore = result.optInt("score")
                                finalTotal = result.optInt("total")
                                attemptSaved = result.optString("attemptId").isNotBlank()
                                showFinalResult = false
                                graded = true
                            } catch (e: Exception) {
                                error = e.message ?: "Correction impossible."
                            } finally {
                                grading = false
                            }
                        }
                    }
                }, enabled = !grading, modifier = Modifier.weight(1f)) {
                    Text(when {
                        grading -> "CORRECTION…"
                        questionIndex < selectedQuestions.lastIndex -> "SUIVANT"
                        else -> "TERMINER"
                    })
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { selected = visibleQuestions.map { it.id }.toSet() },
                    enabled = visibleQuestions.isNotEmpty()) { Text("TOUT SÉLECTIONNER") }
                OutlinedButton(onClick = { selected = emptySet() }, enabled = selected.isNotEmpty()) {
                    Text("EFFACER LA SÉLECTION")
                }
            }
            LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(visibleQuestions) { q ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = q.id in selected, onCheckedChange = {
                                selected = if (it) selected + q.id else selected - q.id
                            })
                            Column(Modifier.weight(1f)) {
                                Text(q.title.ifBlank { q.category }, fontWeight = FontWeight.SemiBold)
                                Text(q.prompt)
                                Text(listOf(q.category, q.trade, q.level).filter { it.isNotBlank() }.joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            if (hasMoreQuestions) {
                OutlinedButton(onClick = { scope.launch { loadMore() } }, enabled = !loading,
                    modifier = Modifier.fillMaxWidth()) {
                    Text(if (loading) "Chargement…" else "CHARGER DAVANTAGE DE QUESTIONS")
                }
            } else if (questions.isNotEmpty()) {
                Text("Fin des questions distinctes actuellement disponibles dans cette discipline.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = {
                questionIndex = 0
                answers = emptyMap()
                gradeResults = emptyMap()
                graded = false
                showFinalResult = false
                attemptSaved = false
                showHistory = false
                showQuiz = true
            }, enabled = selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("COMMENCER LE QUESTIONNAIRE (${selected.size})")
            }
        }
    }
}

@Composable
private fun CourseSummaryWorkspace(sessionToken: String) {
    var source by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("RÉSUMEUR DE COURS", fontWeight = FontWeight.Bold)
        OutlinedTextField(source, { source = it; summary = "" }, label = { Text("Collez le texte du cours") },
            minLines = 5, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            scope.launch {
                busy = true; error = ""; summary = ""
                try {
                    summary = callClientServiceTool(sessionToken, "summarize", JSONObject().put("text", source)).optString("answer")
                } catch (e: Exception) { error = e.message ?: "Résumé indisponible." }
                finally { busy = false }
            }
        }, enabled = source.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Analyse du cours…" else "GÉNÉRER LE RÉSUMÉ ET LA FICHE")
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        if (summary.isNotBlank()) SelectionContainer { Text(summary) }
        Text("Vérifiez toujours le résumé avec le cours original.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DigitalLearningWorkspace(sessionToken: String) {
    var lesson by remember { mutableIntStateOf(0) }
    var lessonContent by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val lessons = listOf(
        "Découvrir l’ordinateur" to "Identifier l’écran, l’unité centrale, le clavier, la souris et leurs fonctions.",
        "Utiliser le clavier et la souris" to "Saisir du texte, sélectionner, copier, coller et organiser les fichiers.",
        "Comprendre les fichiers" to "Différencier fichier et dossier, créer un dossier et enregistrer un document.",
        "Internet et sécurité" to "Reconnaître les sites fiables, protéger ses mots de passe et éviter les liens suspects.",
        "Bureautique" to "Découvrir le traitement de texte, les tableaux et les présentations."
    )
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("PARCOURS D’INITIATION AU NUMÉRIQUE", fontWeight = FontWeight.Bold)
        lessons.forEachIndexed { index, item ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text("Leçon ${index + 1} — ${item.first}", fontWeight = FontWeight.Bold)
                    Text(item.second)
                    OutlinedButton(onClick = { lesson = index; lessonContent = ""; error = "" }) {
                        Text(if (lesson == index) "Leçon sélectionnée" else "Étudier cette leçon")
                    }
                }
            }
        }
        Button(onClick = {
            scope.launch {
                busy = true; error = ""; lessonContent = ""
                try {
                    lessonContent = callClientServiceTool(sessionToken, "digital_lesson",
                        JSONObject().put("text", lessons[lesson].first + ". " + lessons[lesson].second)).optString("answer")
                } catch (e: Exception) { error = e.message ?: "Leçon indisponible." }
                finally { busy = false }
            }
        }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Préparation…" else "OUVRIR LA LEÇON DÉTAILLÉE ET SON EXERCICE")
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        if (lessonContent.isNotBlank()) SelectionContainer { Text(lessonContent) }
    }
}

@Composable
private fun FrenchCorrectionWorkspace(sessionToken: String) {
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("CORRECTEUR DE FRANÇAIS", fontWeight = FontWeight.Bold)
        OutlinedTextField(input, { input = it; output = ""; error = "" },
            label = { Text("Votre texte") }, minLines = 4, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            scope.launch {
                busy = true; error = ""; output = ""
                try {
                    output = callClientServiceTool(sessionToken, "correct_french", JSONObject().put("text", input)).optString("answer")
                } catch (e: Exception) { error = e.message ?: "Correction indisponible." }
                finally { busy = false }
            }
        }, enabled = input.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Correction en cours…" else "CORRIGER ORTHOGRAPHE, GRAMMAIRE ET CONJUGAISON")
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        if (output.isNotBlank()) {
            Text("PROPOSITION CORRIGÉE", fontWeight = FontWeight.Bold)
            SelectionContainer { Text(output) }
        }
        Text("Relisez les noms propres, chiffres et termes techniques avant utilisation.", style = MaterialTheme.typography.bodySmall)
    }
}

private data class InventoryRow(val name: String, val quantity: Int, val cost: Double, val sale: Double)
private data class SaleRow(val product: String, val quantity: Int, val amount: Double, val profit: Double, val at: Long)

private fun loadInventory(p: android.content.SharedPreferences): List<InventoryRow> = runCatching {
    val array = JSONArray(p.getString("rows", "[]"))
    (0 until array.length()).map {
        val row = array.getJSONObject(it)
        InventoryRow(row.getString("n"), row.getInt("q"), row.getDouble("c"), row.getDouble("s"))
    }
}.getOrDefault(emptyList())

private fun saveInventory(p: android.content.SharedPreferences, rows: List<InventoryRow>) {
    val array = JSONArray()
    rows.forEach { array.put(JSONObject().put("n", it.name).put("q", it.quantity).put("c", it.cost).put("s", it.sale)) }
    p.edit().putString("rows", array.toString()).apply()
}

private fun loadSales(p: android.content.SharedPreferences): List<SaleRow> = runCatching {
    val array = JSONArray(p.getString("sales", "[]"))
    (0 until array.length()).map {
        val row = array.getJSONObject(it)
        SaleRow(row.getString("p"), row.getInt("q"), row.getDouble("a"), row.getDouble("m"), row.getLong("t"))
    }
}.getOrDefault(emptyList())

private fun saveSales(p: android.content.SharedPreferences, sales: List<SaleRow>) {
    val array = JSONArray()
    sales.forEach {
        array.put(JSONObject().put("p", it.product).put("q", it.quantity).put("a", it.amount).put("m", it.profit).put("t", it.at))
    }
    p.edit().putString("sales", array.toString()).apply()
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
    var sales by remember { mutableStateOf(loadSales(prefs)) }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("GESTION DE STOCK ET DES VENTES", fontWeight = FontWeight.Bold)
        OutlinedTextField(name, { name = it }, label = { Text("Nom du produit") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(quantity, { quantity = it.filter(Char::isDigit) }, label = { Text("Quantité initiale") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(cost, { cost = it }, label = { Text("Prix d’achat unitaire (FC)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(sale, { sale = it }, label = { Text("Prix de vente unitaire (FC)") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            val q = quantity.toIntOrNull() ?: 0
            val c = cost.toDoubleOrNull(); val p = sale.toDoubleOrNull()
            if (name.isNotBlank() && q > 0 && c != null && p != null && c >= 0 && p >= 0) {
                rows = rows + InventoryRow(name.trim(), q, c, p)
                saveInventory(prefs, rows); name = ""; quantity = "1"; cost = "0"; sale = "0"
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("AJOUTER AU STOCK") }
        rows.forEachIndexed { index, row ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.name, fontWeight = FontWeight.Bold)
                    Text("Stock : ${row.quantity} • Achat : ${row.cost} FC • Vente : ${row.sale} FC")
                    Text("Marge unitaire estimée : ${row.sale - row.cost} FC")
                    Row {
                        TextButton(onClick = {
                            rows = rows.toMutableList().also { it[index] = row.copy(quantity = row.quantity + 1) }
                            saveInventory(prefs, rows)
                        }) { Text("Entrée +1") }
                        TextButton(onClick = {
                            if (row.quantity > 0) {
                                rows = rows.toMutableList().also { it[index] = row.copy(quantity = row.quantity - 1) }
                                saveInventory(prefs, rows)
                                sales = sales + SaleRow(row.name, 1, row.sale, row.sale - row.cost, System.currentTimeMillis())
                                saveSales(prefs, sales)
                            }
                        }, enabled = row.quantity > 0) { Text("Vendre 1") }
                        TextButton(onClick = {
                            rows = rows.toMutableList().also { it.removeAt(index) }; saveInventory(prefs, rows)
                        }) { Text("Supprimer") }
                    }
                }
            }
        }
        Text("HISTORIQUE DES VENTES", fontWeight = FontWeight.Bold)
        Text("${sales.size} vente(s) • Chiffre d’affaires : ${sales.sumOf { it.amount }} FC • Marge estimée : ${sales.sumOf { it.profit }} FC")
        sales.takeLast(10).reversed().forEach { Text("${it.product} — ${it.quantity} unité(s) — ${it.amount} FC") }
        Text("Données conservées sur cet appareil. Exportez régulièrement une sauvegarde.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun QrWorkspace() {
    val context = LocalContext.current
    var value by remember { mutableStateOf("") }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    var message by remember { mutableStateOf("Saisissez un texte ou scannez un QR code.") }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("LECTEUR ET GÉNÉRATEUR DE QR CODES", fontWeight = FontWeight.Bold)
        OutlinedTextField(value, { value = it; qr = null }, label = { Text("Texte, lien ou coordonnées") },
            modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            qr = runCatching {
                val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(value,
                    com.google.zxing.BarcodeFormat.QR_CODE, 640, 640)
                Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).also { bitmap ->
                    for (x in 0 until 640) for (y in 0 until 640) {
                        bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                    }
                }
            }.getOrNull()
            message = if (qr == null) "Impossible de générer ce QR code." else "QR code généré."
        }, enabled = value.isNotBlank()) { Text("GÉNÉRER LE QR CODE") }
        qr?.let { Image(it.asImageBitmap(), null, Modifier.size(240.dp)) }
        OutlinedButton(onClick = {
            GmsBarcodeScanning.getClient(context).startScan()
                .addOnSuccessListener { barcode ->
                    value = barcode.rawValue.orEmpty()
                    message = if (value.isBlank()) "Aucun contenu lisible." else "QR code lu avec succès."
                }
                .addOnFailureListener { message = "Lecture indisponible : vérifiez Google Play Services." }
        }, modifier = Modifier.fillMaxWidth()) { Text("SCANNER UN QR CODE") }
        Text(message)
    }
}

private suspend fun convertAudioContainer(context: Context, source: Uri, targetM4a: Boolean): File = withContext(Dispatchers.IO) {
    val outputDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
        ?: throw IOException("Dossier audio indisponible.")
    if (!outputDir.exists()) outputDir.mkdirs()
    val output = File(outputDir, "converti_${System.currentTimeMillis()}.${if (targetM4a) "m4a" else "3gp"}")
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    var started = false
    try {
        extractor.setDataSource(context, source, null)
        val inputTrack = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: throw IOException("Aucune piste audio trouvée dans ce fichier.")
        val format = extractor.getTrackFormat(inputTrack)
        val outputFormat = if (targetM4a) MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4 else MediaMuxer.OutputFormat.MUXER_OUTPUT_3GPP
        muxer = MediaMuxer(output.absolutePath, outputFormat)
        val outputTrack = muxer.addTrack(format)
        muxer.start(); started = true
        extractor.selectTrack(inputTrack)
        val buffer = java.nio.ByteBuffer.allocate(4 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var samples = 0
        while (true) {
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.offset = 0
            info.size = size
            info.presentationTimeUs = extractor.sampleTime
            info.flags = extractor.sampleFlags
            muxer.writeSampleData(outputTrack, buffer, info)
            samples++
            extractor.advance()
        }
        if (samples == 0) throw IOException("Le fichier ne contient aucun échantillon audio exploitable.")
        muxer.stop(); started = false
        output
    } catch (error: Exception) {
        output.delete()
        throw IOException("Conversion impossible avec ce codec ou ce conteneur : ${error.message ?: "format non pris en charge"}.")
    } finally {
        if (started) runCatching { muxer?.stop() }
        runCatching { muxer?.release() }
        runCatching { extractor.release() }
    }
}

@Composable
private fun VoiceRecorderWorkspace() {
    val context = LocalContext.current
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var recording by remember { mutableStateOf(false) }
    var format by remember { mutableStateOf("M4A / AAC") }
    var sourceUri by remember { mutableStateOf<Uri?>(null) }
    var converting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { sourceUri = it }
    var message by remember { mutableStateOf("Choisissez un format puis démarrez un enregistrement.") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) message = "Autorisation du microphone refusée."
    }
    DisposableEffect(Unit) {
        onDispose { runCatching { recorder?.release() }; runCatching { player?.release() } }
    }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("ENREGISTREUR VOCAL ET FORMATS AUDIO", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = format == "M4A / AAC", onClick = { format = "M4A / AAC" }, label = { Text("M4A / AAC") })
            FilterChip(selected = format == "3GP / AMR", onClick = { format = "3GP / AMR" }, label = { Text("3GP / AMR") })
        }
        Button(onClick = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                permission.launch(Manifest.permission.RECORD_AUDIO)
            } else if (!recording) {
                runCatching {
                    val m4a = format == "M4A / AAC"
                    val output = File(context.getExternalFilesDir(null),
                        "vocal_${System.currentTimeMillis()}.${if (m4a) "m4a" else "3gp"}")
                    val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
                    r.setAudioSource(MediaRecorder.AudioSource.MIC)
                    r.setOutputFormat(if (m4a) MediaRecorder.OutputFormat.MPEG_4 else MediaRecorder.OutputFormat.THREE_GPP)
                    r.setAudioEncoder(if (m4a) MediaRecorder.AudioEncoder.AAC else MediaRecorder.AudioEncoder.AMR_NB)
                    r.setOutputFile(output.absolutePath); r.prepare(); r.start()
                    recorder = r; file = output; recording = true; message = "Enregistrement en cours…"
                }.onFailure { message = it.message ?: "Démarrage impossible." }
            } else {
                runCatching { recorder?.stop(); recorder?.release() }
                    .onFailure { message = "Enregistrement trop court ou interrompu." }
                recorder = null; recording = false
                if (file?.exists() == true) message = "Fichier enregistré : ${file?.name}"
            }
        }, modifier = Modifier.fillMaxWidth()) {
            Text(if (recording) "ARRÊTER L’ENREGISTREMENT" else "DÉMARRER L’ENREGISTREMENT")
        }
        OutlinedButton(onClick = {
            val audio = file
            if (audio != null && audio.exists()) {
                runCatching {
                    player?.release()
                    player = MediaPlayer().apply { setDataSource(audio.absolutePath); prepare(); start() }
                    message = "Lecture en cours."
                }.onFailure { message = "Lecture impossible." }
            } else message = "Aucun enregistrement disponible dans cette session."
        }, enabled = !recording && file != null, modifier = Modifier.fillMaxWidth()) { Text("ÉCOUTER") }
        OutlinedButton(onClick = { audioPicker.launch("audio/*") }, enabled = !recording && !converting,
            modifier = Modifier.fillMaxWidth()) { Text("CHOISIR UN FICHIER AUDIO À CONVERTIR") }
        if (sourceUri != null) {
            Text("Fichier source sélectionné.")
            Button(onClick = {
                scope.launch {
                    converting = true
                    try {
                        val converted = convertAudioContainer(context, sourceUri!!, format == "M4A / AAC")
                        file = converted
                        message = "Conversion terminée : ${converted.name}"
                    } catch (e: Exception) {
                        message = e.message ?: "Conversion impossible."
                    } finally { converting = false }
                }
            }, enabled = !converting, modifier = Modifier.fillMaxWidth()) {
                Text(if (converting) "Conversion…" else "CONVERTIR VERS ${format}")
            }
        }
        Text(message)
        Text("Conversion de conteneur audio sans réencodage : le codec du fichier source doit être compatible avec le format choisi. Les fichiers générés restent dans l’espace privé de l’application.",
            style = MaterialTheme.typography.bodySmall)
    }
}
