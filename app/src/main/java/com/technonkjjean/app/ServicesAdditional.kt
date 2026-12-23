package com.technonkjjean.app

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import java.util.Locale
import kotlinx.coroutines.launch
import org.json.JSONObject

private data class StudyLesson(val subject: String, val title: String, val explanation: String, val example: String, val exercise: String, val answer: String)

private val studyLessons = listOf(
    StudyLesson("Mathématiques", "Les fractions", "Une fraction représente une ou plusieurs parts égales d'un tout. Le numérateur indique les parts prises et le dénominateur le nombre total de parts égales.", "Pour 3/4, on partage une unité en 4 parts égales et on en prend 3.", "Quelle fraction représente 2 parts prises sur 5 ?", "2/5"),
    StudyLesson("Mathématiques", "Le pourcentage", "Un pourcentage est une proportion exprimée sur 100. Pour calculer p % d'un nombre n, on fait p × n ÷ 100.", "20 % de 150 = 20 × 150 ÷ 100 = 30.", "Calcule 10 % de 250.", "25"),
    StudyLesson("Français", "Le sujet et le verbe", "Le sujet indique qui fait l'action ou de qui l'on parle. Le verbe exprime l'action ou l'état. Le verbe s'accorde avec son sujet.", "Dans « Les élèves étudient », « Les élèves » est le sujet et « étudient » est le verbe.", "Dans « Le professeur explique », quel est le sujet ?", "Le professeur"),
    StudyLesson("Sciences", "Les états de l'eau", "L'eau existe principalement sous trois états : solide (glace), liquide (eau) et gazeux (vapeur d'eau). La température peut provoquer un changement d'état.", "La glace fond et devient liquide lorsque la température augmente suffisamment.", "Comment appelle-t-on le passage de l'état liquide à l'état gazeux ?", "La vaporisation"),
    StudyLesson("Histoire", "Les sources historiques", "Une source historique est une trace qui permet d'étudier le passé : document écrit, objet, monument, témoignage ou image.", "Une lettre ancienne peut renseigner sur la vie quotidienne d'une époque.", "Citez une source historique matérielle.", "Un outil ancien (ou un monument, un objet archéologique).")
)

@Composable
internal fun SchoolAssistantCard(sessionToken: String) {
    var subject by remember { mutableStateOf("Mathématiques") }
    var selected by remember { mutableStateOf(0) }
    var response by remember { mutableStateOf("") }
    var showAnswer by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf("") }
    var assistantAnswer by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val subjects = listOf("Mathématiques", "Français", "Sciences", "Histoire")
    val lessons = studyLessons.filter { it.subject == subject }
    LaunchedEffect(subject) { selected = 0; response = ""; showAnswer = false }
    val lesson = lessons.getOrNull(selected)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("ASSISTANT SCOLAIRE TECHNONKJJEAN", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Révisions hors connexion et assistant pédagogique pour poser vos propres questions.")
            Text("CHOISIR UNE MATIÈRE", fontWeight = FontWeight.Bold)
            subjects.forEach { item ->
                TextButton(onClick = { subject = item }) { Text(if (subject == item) "✓ $item" else item) }
            }
            if (lesson != null) {
                Text(lesson.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(lesson.explanation)
                Text("EXEMPLE", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(lesson.example)
                Text("EXERCICE", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(lesson.exercise)
                OutlinedTextField(value = response, onValueChange = { response = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Votre réponse") })
                Button(onClick = { showAnswer = true }, modifier = Modifier.fillMaxWidth()) { Text("VÉRIFIER / VOIR LA CORRECTION") }
                if (showAnswer) {
                    Text("Correction : ${lesson.answer}", fontWeight = FontWeight.Bold)
                    Text(if (response.trim().equals(lesson.answer, ignoreCase = true)) "Bonne réponse !" else "Comparez votre réponse avec la correction, puis réessayez.")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { selected = (selected - 1 + lessons.size) % lessons.size; response = ""; showAnswer = false }) { Text("Précédent") }
                    TextButton(onClick = { selected = (selected + 1) % lessons.size; response = ""; showAnswer = false }) { Text("Suivant") }
                }
            }
            androidx.compose.material3.HorizontalDivider()
            Text("POSER UNE QUESTION SCOLAIRE", fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = question,
                onValueChange = { question = it; assistantAnswer = ""; error = "" },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                label = { Text("Votre question ou votre exercice") }
            )
            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        error = ""
                        assistantAnswer = ""
                        try {
                            assistantAnswer = callClientServiceTool(
                                sessionToken,
                                "school_assistant",
                                JSONObject().put("text", question.trim()).put("subject", subject)
                            ).optString("answer")
                        } catch (e: Exception) {
                            error = e.message ?: "L'assistant scolaire est momentanément indisponible."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = question.isNotBlank() && !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Réponse en préparation…" else "POSER MA QUESTION") }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            if (assistantAnswer.isNotBlank()) {
                Text("EXPLICATION", fontWeight = FontWeight.Bold)
                androidx.compose.foundation.text.selection.SelectionContainer { Text(assistantAnswer) }
            }
        }
    }
}

private data class TranslationEntry(val french: String, val english: String, val lingala: String, val kikongo: String, val swahili: String, val tshiluba: String)

private val translationEntries = listOf(
    TranslationEntry("Bonjour", "Hello", "Mbote", "Mboté", "Habari", "Moyo"),
    TranslationEntry("Bonsoir", "Good evening", "Mbote na pokwa", "Mbote na nkokila", "Habari za jioni", "Moyo wa mpokwa"),
    TranslationEntry("Merci", "Thank you", "Matondi", "Matondo", "Asante", "Traduction à valider"),
    TranslationEntry("S'il vous plaît", "Please", "Nabondeli", "Mono lombi", "Tafadhali", "Ndi musue"),
    TranslationEntry("Comment allez-vous ?", "How are you?", "Ozali malamu?", "Ngeye kele mbote?", "Habari yako?", "Udi bimpe?"),
    TranslationEntry("Je m'appelle…", "My name is…", "Kombo na ngai ezali…", "Nkumbu na mono kele…", "Jina langu ni…", "Dina dianyi ndi…"),
    TranslationEntry("Au revoir", "Goodbye", "Tokomonana", "Tukamonana", "Kwaheri", "Tshilamunyi"),
    TranslationEntry("Oui", "Yes", "Iyo", "Ee", "Ndiyo", "Ee"),
    TranslationEntry("Non", "No", "Te", "Ve", "Hapana", "To"),
    TranslationEntry("Eau", "Water", "Mai", "Maza", "Maji", "Mema"),
    TranslationEntry("Aidez-moi", "Help me", "Salisa ngai", "Sadisa mono", "Nisaidie", "Ndisadile"),
    TranslationEntry("Je ne comprends pas", "I do not understand", "Nayebi te", "Mono bakisi ve", "Sielewi", "Kena kuakula")
)

@Composable
internal fun MultilingualTranslatorCard(sessionToken: String) {
    val languages = listOf("Français", "English", "Lingala", "Kikongo", "Swahili", "Tshiluba")
    var source by remember { mutableStateOf("Français") }
    var target by remember { mutableStateOf("Lingala") }
    var query by remember { mutableStateOf("") }
    var translated by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var translating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val index = languages.indexOf(source).coerceAtLeast(0)
    val targetIndex = languages.indexOf(target).coerceAtLeast(0)
    val offlineMatch = translationEntries.firstOrNull { entry ->
        listOf(entry.french, entry.english, entry.lingala, entry.kikongo, entry.swahili, entry.tshiluba)[index]
            .equals(query.trim(), ignoreCase = true)
    }
    val offlineResult = offlineMatch?.let {
        listOf(it.french, it.english, it.lingala, it.kikongo, it.swahili, it.tshiluba)[targetIndex]
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("TRADUCTEUR MULTILINGUE TECHNONKJJEAN", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Traduction de mots, phrases et textes entre les langues prises en charge. Les expressions de référence restent disponibles hors connexion.")
            Text("LANGUE SOURCE", fontWeight = FontWeight.Bold)
            languages.forEach { language ->
                TextButton(onClick = { source = language; translated = ""; note = ""; error = "" }) {
                    Text(if (source == language) "✓ $language" else language)
                }
            }
            Text("LANGUE CIBLE", fontWeight = FontWeight.Bold)
            languages.forEach { language ->
                TextButton(onClick = { target = language; translated = ""; note = ""; error = "" }) {
                    Text(if (target == language) "✓ $language" else language)
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; translated = ""; note = ""; error = "" },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                label = { Text("Mot, phrase ou texte à traduire") }
            )
            Button(
                onClick = {
                    scope.launch {
                        translating = true
                        translated = ""
                        note = ""
                        error = ""
                        try {
                            val result = callClientServiceTool(
                                sessionToken,
                                "translate",
                                JSONObject()
                                    .put("text", query.trim())
                                    .put("sourceLanguage", source)
                                    .put("targetLanguage", target)
                            )
                            translated = result.optString("answer")
                            note = "Traduction automatique. Vérifiez les expressions idiomatiques et les variantes locales."
                        } catch (e: Exception) {
                            if (!offlineResult.isNullOrBlank() && offlineResult != "Traduction à valider") {
                                translated = offlineResult
                                note = "Traduction de référence hors connexion. La traduction complète nécessite une connexion Internet."
                            } else {
                                error = e.message ?: "Traduction indisponible."
                            }
                        } finally {
                            translating = false
                        }
                    }
                },
                enabled = query.isNotBlank() && !translating && source != target,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (translating) "Traduction en cours…" else "TRADUIRE") }
            if (source == target) Text("Choisissez deux langues différentes.", color = MaterialTheme.colorScheme.secondary)
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            if (translated.isNotBlank()) {
                Text("TRADUCTION", fontWeight = FontWeight.Bold)
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(translated, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
            }
            if (note.isNotBlank()) Text(note, color = MaterialTheme.colorScheme.secondary)
            Text("Langues disponibles : français, anglais, lingala, kikongo, swahili et tshiluba.")
        }
    }
}

@Composable
internal fun AudioTranscriptionCard() {
    val context = LocalContext.current
    var transcript by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Prêt. Autorisez le microphone pour commencer.") }
    var listening by remember { mutableStateOf(false) }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            status = "Microphone autorisé. Appuyez sur Démarrer."
        } else {
            status = "Autorisation du microphone refusée."
        }
    }
    DisposableEffect(Unit) {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).also { speech ->
                speech.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { status = "Écoute en cours…" }
                    override fun onBeginningOfSpeech() { status = "Parlez maintenant…" }
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { listening = false; status = "Traitement de la voix…" }
                    override fun onError(error: Int) {
                        listening = false
                        status = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "Aucune parole reconnue. Réessayez."
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Aucune parole détectée."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Autorisation du microphone manquante."
                            else -> "Reconnaissance indisponible (code $error). Vérifiez le service vocal Android."
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        listening = false
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (text.isNotBlank()) {
                            transcript = listOf(transcript, text).filter { it.isNotBlank() }.joinToString("\n")
                            status = "Transcription reçue."
                        } else status = "Aucun texte reconnu."
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!partial.isNullOrBlank()) status = "En cours : $partial"
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
        } else status = "Aucun service de reconnaissance vocale n'est installé sur cet appareil."
        onDispose {
            recognizer?.destroy()
            recognizer = null
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("TRANSCRIPTION AUDIO ET TEXTE", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Conversion de la parole en texte via le service vocal fourni par Android. La disponibilité hors connexion et les langues reconnues dépendent du moteur installé sur le téléphone.")
            Text(status, color = MaterialTheme.colorScheme.secondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (!granted) permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    else if (recognizer == null) status = "Service vocal Android indisponible."
                    else {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                        }
                        try { listening = true; recognizer?.startListening(intent) }
                        catch (exception: Exception) { listening = false; status = exception.message ?: "Impossible de démarrer l'écoute." }
                    }
                }, enabled = !listening) { Text("DÉMARRER") }
                TextButton(onClick = { recognizer?.stopListening(); listening = false }) { Text("Arrêter") }
                TextButton(onClick = { transcript = ""; status = "Texte effacé." }) { Text("Effacer") }
            }
            OutlinedTextField(value = transcript, onValueChange = { transcript = it }, modifier = Modifier.fillMaxWidth(), minLines = 4, label = { Text("Texte transcrit (modifiable)") })
            Text("Vous pouvez corriger le texte manuellement et le copier depuis le champ.")
        }
    }
}
