package com.technonkjjean.app

import androidx.activity.compose.BackHandler

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.Html
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private data class BibleBook(val name: String, val section: String, val chapters: Int, val pageTitle: String)

private val oldBibleBookRows = listOf(
    "Genèse|50|Genèse", "Exode|40|Exode", "Lévitique|27|Lévitique", "Nombres|36|Nombres",
    "Deutéronome|34|Deutéronome", "Josué|24|Josué", "Juges|21|Juges", "Ruth|4|Ruth",
    "1 Samuel|31|1_Samuel", "2 Samuel|24|2_Samuel", "1 Rois|22|1_Rois", "2 Rois|25|2_Rois",
    "1 Chroniques|29|1_Chroniques", "2 Chroniques|36|2_Chroniques", "Esdras|10|Esdras",
    "Néhémie|13|Néhémie", "Tobie|14|Tobie", "Judith|16|Judith", "Esther|10|Esther",
    "1 Maccabées|16|1_Machabées", "2 Maccabées|15|2_Machabées", "Job|42|Job",
    "Psaumes|150|Psaumes", "Proverbes|31|Proverbes", "Ecclésiaste|12|Ecclésiaste",
    "Cantique des cantiques|8|Cantique", "Sagesse|19|Sagesse", "Siracide (Ecclésiastique)|51|Ecclésiastique",
    "Isaïe|66|Isaïe", "Jérémie|52|Jérémie", "Lamentations|5|Lamentations", "Baruch|6|Baruch",
    "Ézéchiel|48|Ézéchiel", "Daniel|14|Daniel", "Osée|14|Osée", "Joël|3|Joël", "Amos|9|Amos",
    "Abdias|1|Abdias", "Jonas|4|Jonas", "Michée|7|Michée", "Nahum|3|Nahum", "Habacuc|3|Habacuc",
    "Sophonie|3|Sophonie", "Aggée|2|Aggée", "Zacharie|14|Zacharie", "Malachie|4|Malachie"
)

private val newBibleBookRows = listOf(
    "Matthieu|28|Matthieu", "Marc|16|Marc", "Luc|24|Luc", "Jean|21|Jean",
    "Actes des Apôtres|28|Actes_des_Apôtres", "Romains|16|Romains", "1 Corinthiens|16|1_Corinthiens",
    "2 Corinthiens|13|2_Corinthiens", "Galates|6|Galates", "Éphésiens|6|Éphésiens",
    "Philippiens|4|Philippiens", "Colossiens|4|Colossiens", "1 Thessaloniciens|5|1_Thessaloniciens",
    "2 Thessaloniciens|3|2_Thessaloniciens", "1 Timothée|6|1_Timothée", "2 Timothée|4|2_Timothée",
    "Tite|3|Tite", "Philémon|1|Philémon", "Hébreux|13|Hébreux", "Jacques|5|Jacques",
    "1 Pierre|5|1_Pierre", "2 Pierre|3|2_Pierre", "1 Jean|5|1_Jean", "2 Jean|1|2_Jean",
    "3 Jean|1|3_Jean", "Jude|1|Jude", "Apocalypse|22|Apocalypse"
)

private fun parseBibleRows(rows: List<String>, section: String): List<BibleBook> =
    rows.mapNotNull { row ->
        val parts = row.split("|")
        if (parts.size != 3) null else BibleBook(parts[0], section, parts[1].toInt(), parts[2])
    }

private val bibleBooks = parseBibleRows(oldBibleBookRows, "Ancien Testament") +
    parseBibleRows(newBibleBookRows, "Nouveau Testament")

private const val BIBLE_LAST_BOOK = "bible_last_book"
private const val BIBLE_LAST_CHAPTER = "bible_last_chapter"
private const val BIBLE_FAVORITES = "bible_favorites"
private const val BIBLE_TEXT_ZOOM = "bible_text_zoom"

@Composable
internal fun BiblePage(
    prefs: android.content.SharedPreferences,
    onBack: () -> Unit,
    notificationMessage: String = "",
    onNotificationMessageDismiss: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf("Ancien Testament") }
    var selectedBook by remember { mutableStateOf<BibleBook?>(null) }
    var html by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<BibleBook>>(emptyList()) }
    var chapter by remember { mutableStateOf(prefs.getInt(BIBLE_LAST_CHAPTER, 1).coerceAtLeast(1)) }
    val initialTextZoom = (prefs.getFloat("display_text_scale", 1.0f) * 100).toInt() +
        if (prefs.getBoolean("large_text_enabled", false)) 10 else 0
    var textZoom by remember {
        mutableStateOf(prefs.getInt(BIBLE_TEXT_ZOOM, initialTextZoom).coerceIn(80, 150))
    }
    var readerView by remember { mutableStateOf<WebView?>(null) }
    val highContrast = prefs.getBoolean("high_contrast_enabled", false)
    var favorites by remember {
        mutableStateOf(prefs.getStringSet(BIBLE_FAVORITES, emptySet())?.toSet() ?: emptySet())
    }
    val cachedCount = bibleBooks.count { bibleCacheFile(context, it).exists() }

    BackHandler(enabled = selectedBook != null) {
        selectedBook = null
        readerView = null
        searchResults = emptyList()
    }

    LaunchedEffect(selectedBook) {
        val book = selectedBook ?: return@LaunchedEffect
        loading = true
        message = ""
        try {
            val cached = bibleCacheFile(context, book)
            html = try {
                fetchAndCacheBibleBook(context, book)
            } catch (networkError: Exception) {
                if (cached.exists()) {
                    withContext(Dispatchers.IO) { cached.readText(Charsets.UTF_8) }
                } else {
                    throw networkError
                }
            }
            chapter = if (prefs.getString(BIBLE_LAST_BOOK, "") == book.name) {
                prefs.getInt(BIBLE_LAST_CHAPTER, 1).coerceIn(1, book.chapters)
            } else 1
            prefs.edit().putString(BIBLE_LAST_BOOK, book.name).putInt(BIBLE_LAST_CHAPTER, chapter).apply()
        } catch (error: Exception) {
            html = ""
            message = error.message ?: "Impossible de charger ce livre. Vérifiez votre connexion."
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                if (selectedBook != null) {
                    selectedBook = null
                    readerView = null
                } else onBack()
            }) { Text(if (selectedBook != null) "← Livres" else "← Retour") }
            Spacer(Modifier.weight(1f))
            Text("📖", fontSize = 30.sp)
        }

        if (selectedBook == null) {
            Text(
                "BIBLE",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1565C0),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "Bienvenue dans la Bible de TECHNONKJJEAN. Découvrez les Saintes Écritures et poursuivez gratuitement votre lecture.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                item {
                    RemoteBibleImage(
                        "https://upload.wikimedia.org/wikipedia/commons/f/f5/Gutenberg_open.jpg",
                        "bible_gutenberg_open.jpg",
                        Modifier.fillMaxWidth().height(150.dp)
                    )
                    Text("📜 ANCIEN TESTAMENT — 46 livres", fontWeight = FontWeight.Bold)
                    Text("Les livres de la première partie de la Bible catholique.")
                    RemoteBibleImage(
                        "https://thumb.wikimedia.org/wikipedia/commons/thumb/8/85/Open_Bible_with_pen_%284543060842%29.jpg/960px-Open_Bible_with_pen_%284543060842%29.jpg",
                        "bible_open_pen.jpg",
                        Modifier.fillMaxWidth().height(130.dp)
                    )
                    Text("✝️ NOUVEAU TESTAMENT — 27 livres", fontWeight = FontWeight.Bold)
                    Text("Les Évangiles, les Actes des Apôtres, les lettres et l'Apocalypse.")
                    Text("Entièrement gratuit : aucun paiement, ticket ou abonnement.", color = Color(0xFF2E7D32), fontWeight = FontWeight.SemiBold)
                    Text("Livres disponibles hors connexion : " + cachedCount + " / 73", style = MaterialTheme.typography.labelMedium)
                    val lastBookName = prefs.getString(BIBLE_LAST_BOOK, "").orEmpty()
                    val lastBook = bibleBooks.firstOrNull { it.name == lastBookName }
                    if (lastBook != null) {
                        Button(
                            onClick = {
                                chapter = prefs.getInt(BIBLE_LAST_CHAPTER, 1).coerceIn(1, lastBook.chapters)
                                selectedBook = lastBook
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Reprendre la lecture : " + lastBook.name + " — chapitre " + prefs.getInt(BIBLE_LAST_CHAPTER, 1)) }
                    }
                    if (favorites.isNotEmpty()) {
                        Text("MES FAVORIS", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                        favorites.sorted().forEach { favorite ->
                            val parts = favorite.split("|")
                            val favoriteBook = bibleBooks.firstOrNull { it.name == parts.firstOrNull() }
                            val favoriteChapter = parts.getOrNull(1)?.toIntOrNull() ?: 1
                            if (favoriteBook != null) {
                                TextButton(onClick = {
                                    prefs.edit().putInt(BIBLE_LAST_CHAPTER, favoriteChapter).apply()
                                    selectedBook = favoriteBook
                                }) {
                                    Text("☆ " + favoriteBook.name + " — chapitre " + favoriteChapter)
                                }
                            }
                        }
                    }
                    Button(
                        onClick = {
                            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                            val request = OneTimeWorkRequestBuilder<BibleDownloadWorker>().setConstraints(constraints).build()
                            WorkManager.getInstance(context).enqueueUniqueWork(
                                "technonkjjean_bible_download_all",
                                ExistingWorkPolicy.KEEP,
                                request
                            )
                            message = "Le téléchargement de la Bible a été programmé. Il continuera en arrière-plan lorsque le réseau sera disponible."
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Télécharger les 73 livres pour lecture hors connexion") }
                    if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { section = "Ancien Testament" }) { Text("Ancien Testament") }
                        OutlinedButton(onClick = { section = "Nouveau Testament" }) { Text("Nouveau Testament") }
                    }
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Rechercher un mot ou un passage") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                val query = searchQuery.trim()
                                if (query.isBlank()) return@launch
                                searchResults = withContext(Dispatchers.IO) {
                                    bibleBooks.filter { book ->
                                        val file = bibleCacheFile(context, book)
                                        file.exists() && runCatching {
                                            Html.fromHtml(file.readText(Charsets.UTF_8), Html.FROM_HTML_MODE_LEGACY)
                                                .toString().contains(query, ignoreCase = true)
                                        }.getOrDefault(false)
                                    }
                                }
                                message = if (searchResults.isEmpty()) {
                                    "Aucun résultat dans les livres déjà téléchargés. Téléchargez la Bible pour étendre la recherche hors connexion."
                                } else {
                                    "Résultats trouvés dans " + searchResults.size + " livre(s) téléchargé(s)."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Rechercher dans les livres téléchargés") }
                    searchResults.forEach { result ->
                        TextButton(onClick = {
                            section = result.section
                            selectedBook = result
                            message = ""
                        }) { Text("📖 " + result.name + " — ouvrir le résultat") }
                    }
                    if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
                    Text(section.uppercase(), fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                }
                items(bibleBooks.filter { it.section == section }) { book ->
                    val isCached = bibleCacheFile(context, book).exists()
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable {
                            selectedBook = book
                            chapter = 1
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("📖", fontSize = 22.sp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(book.name, fontWeight = FontWeight.Bold)
                                Text(book.chapters.toString() + " chapitre(s)", style = MaterialTheme.typography.bodySmall)
                            }
                            Text(if (isCached) "Hors ligne ✓" else "›", color = Color(0xFF2E7D32))
                        }
                    }
                }
                item {
                    Text(
                        "Texte : Bible Crampon 1923, consultée sur Wikisource. Attribution à Augustin Crampon et à l'édition de 1923 ; texte Wikisource sous licence CC BY-SA.",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text("Photos : Lunkwill (domaine public) et Ryk Neethling (CC BY 2.0).", style = MaterialTheme.typography.labelSmall)
                }
            }
        } else {
            val book = selectedBook!!
            Text(book.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(book.section, style = MaterialTheme.typography.labelMedium, color = Color(0xFF1565C0))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    enabled = chapter > 1,
                    onClick = {
                        chapter = (chapter - 1).coerceAtLeast(1)
                        prefs.edit().putInt(BIBLE_LAST_CHAPTER, chapter).apply()
                        readerView?.let { jumpToBibleChapter(it, chapter) }
                    }
                ) { Text("←") }
                Text("Chapitre " + chapter + " / " + book.chapters, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                OutlinedButton(
                    enabled = chapter < book.chapters,
                    onClick = {
                        chapter = (chapter + 1).coerceAtMost(book.chapters)
                        prefs.edit().putInt(BIBLE_LAST_CHAPTER, chapter).apply()
                        readerView?.let { jumpToBibleChapter(it, chapter) }
                    }
                ) { Text("→") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val updated = favorites.toMutableSet()
                    updated.add(book.name + "|" + chapter)
                    favorites = updated
                    prefs.edit().putStringSet(BIBLE_FAVORITES, updated).apply()
                    message = "Lecture enregistrée dans vos favoris."
                }) { Text("☆ Favori") }
                OutlinedButton(onClick = {
                    if (searchQuery.isNotBlank()) readerView?.findAllAsync(searchQuery.trim())
                    message = if (searchQuery.isBlank()) "Saisissez un mot dans la recherche pour le retrouver dans ce livre." else "Recherche dans " + book.name + "."
                }) { Text("Rechercher") }
            }
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Rechercher dans ce livre") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { copySelectedBibleText(context, readerView) }) { Text("Copier le passage sélectionné") }
                OutlinedButton(onClick = { shareSelectedBibleText(context, readerView) }) { Text("Partager") }
            }
            Text("Taille du texte : " + textZoom + " %", style = MaterialTheme.typography.labelSmall)
            Slider(
                value = textZoom.toFloat(),
                onValueChange = {
                    textZoom = it.toInt().coerceIn(80, 150)
                    prefs.edit().putInt(BIBLE_TEXT_ZOOM, textZoom).apply()
                    readerView?.settings?.textZoom = textZoom
                },
                valueRange = 80f..150f
            )
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                Text("Chargement du texte biblique…")
            } else if (html.isNotBlank()) {
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { viewContext ->
                        WebView(viewContext).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = false
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.textZoom = textZoom
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val host = request?.url?.host.orEmpty()
                                    return host.isNotBlank() && host != "fr.wikisource.org"
                                }
                            }
                            loadBibleHtml(this, html, highContrast)
                            readerView = this
                        }
                    },
                    update = { view ->
                        view.settings.textZoom = textZoom
                        val expectedTag = html.hashCode().toString() + ":" + highContrast
                        if (view.tag != expectedTag) loadBibleHtml(view, html, highContrast)
                        readerView = view
                    }
                )
            } else if (message.isNotBlank()) {
                Text(message, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { selectedBook = null }) { Text("Retour aux livres") }
            }
            if (message.isNotBlank() && html.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
            TextButton(onClick = {
                val sourceUrl = "https://fr.wikisource.org/wiki/Bible_Crampon_1923/" + book.pageTitle
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(sourceUrl))) }
            }) { Text("Source et texte original sur Wikisource") }
        }
    }

    if (notificationMessage.isNotBlank()) {
        AlertDialog(
            onDismissRequest = onNotificationMessageDismiss,
            title = { Text("📖 Bible") },
            text = { Text(notificationMessage) },
            confirmButton = { TextButton(onClick = onNotificationMessageDismiss) { Text("Fermer") } }
        )
    }
}

@Composable
private fun RemoteBibleImage(url: String, cacheName: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = withContext(Dispatchers.IO) {
            val file = File(context.filesDir, cacheName)
            if (file.exists()) {
                runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            } else {
                runCatching {
                    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 12000
                        readTimeout = 15000
                        setRequestProperty("User-Agent", "TECHNONKJJEAN Android")
                    }
                    try {
                        val image = connection.inputStream.use { BitmapFactory.decodeStream(it) }
                        if (image != null) file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                        image
                    } finally {
                        connection.disconnect()
                    }
                }.getOrNull()
            }
        }
    }
    if (bitmap != null) {
        Image(bitmap = bitmap!!.asImageBitmap(), contentDescription = "Photo biblique", modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Card(modifier = modifier) { Text("📖", modifier = Modifier.padding(20.dp), fontSize = 34.sp) }
    }
}

private fun bibleCacheFile(context: Context, book: BibleBook): File {
    val folder = File(context.filesDir, "bible_cache")
    if (!folder.exists()) folder.mkdirs()
    val safeName = book.pageTitle.replace(Regex("[^A-Za-z0-9_-]"), "_")
    return File(folder, safeName + ".html")
}

private suspend fun fetchAndCacheBibleBook(context: Context, book: BibleBook): String =
    withContext(Dispatchers.IO) {
        val page = "Bible_Crampon_1923/" + book.pageTitle
        val encoded = URLEncoder.encode(page, "UTF-8")
        val url = "https://fr.wikisource.org/w/api.php?action=parse&page=" + encoded + "&prop=text&format=json&formatversion=2&redirects=1"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20000
            readTimeout = 30000
            setRequestProperty("User-Agent", "TECHNONKJJEAN Android Bible Reader")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IOException("Téléchargement biblique impossible (HTTP " + status + ").")
            val root = JSONObject(body)
            val parse = root.optJSONObject("parse") ?: throw IOException("Page biblique introuvable : " + book.name + ".")
            val rawText = parse.opt("text")
            val sourceHtml = when (rawText) {
                is String -> rawText
                is JSONObject -> rawText.optString("*")
                else -> ""
            }
            if (sourceHtml.isBlank()) throw IOException("Le texte de " + book.name + " n'est pas disponible sur la source.")
            val safeHtml = sourceHtml
                .replace(Regex("(?is)<script[^>]*>.*?</script>"), "")
                .replace(Regex("(?is)<iframe[^>]*>.*?</iframe>"), "")
                .replace(Regex("(?i)\\s+on[a-z]+\\s*=\\s*\"[^\"]*\""), "")
            val file = bibleCacheFile(context, book)
            file.writeText(safeHtml, Charsets.UTF_8)
            safeHtml
        } finally {
            connection.disconnect()
        }
    }

private fun loadBibleHtml(webView: WebView, sourceHtml: String, highContrast: Boolean) {
    val textColor = if (highContrast) "#000000" else "#222222"
    val backgroundColor = if (highContrast) "#FFFFFF" else "#FAFAFA"
    val html = """
        <!doctype html>
        <html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1.0">
        <style>
          body { font-family: sans-serif; font-size: 18px; line-height: 1.65; padding: 12px; color: $textColor; background: $backgroundColor; }
          h1,h2,h3,h4 { color: #174b83; }
          a { color: #174b83; }
          sup { color: #174b83; }
          img { max-width: 100%; height: auto; }
        </style></head><body>$sourceHtml</body></html>
    """.trimIndent()
    webView.tag = sourceHtml.hashCode().toString() + ":" + highContrast
    webView.loadDataWithBaseURL("https://fr.wikisource.org/", html, "text/html", "UTF-8", null)
}

private fun jumpToBibleChapter(webView: WebView, chapter: Int) {
    val script = "(function(){var target='" + chapter + "';" +
        "var links=Array.from(document.querySelectorAll('a[href^=\"#\"]'));" +
        "var found=links.find(function(a){return a.textContent.trim().replace(/[.]/g,'')===target;});" +
        "if(found){found.click();return 'ok';}return 'not-found';})()"
    webView.evaluateJavascript(script, null)
}

private fun copySelectedBibleText(context: Context, webView: WebView?) {
    webView?.evaluateJavascript("(function(){return JSON.stringify(window.getSelection().toString());})()") { result ->
        val selected = runCatching { org.json.JSONArray("[$result]").getString(0) }.getOrDefault("")
        if (selected.isNotBlank()) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Passage biblique", selected))
        }
    }
}

private fun shareSelectedBibleText(context: Context, webView: WebView?) {
    webView?.evaluateJavascript("(function(){return JSON.stringify(window.getSelection().toString());})()") { result ->
        val selected = runCatching { org.json.JSONArray("[$result]").getString(0) }.getOrDefault("")
        if (selected.isNotBlank()) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, selected)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Partager le passage biblique").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

class BibleDownloadWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            var completed = 0
            for (book in bibleBooks) {
                val file = bibleCacheFile(applicationContext, book)
                if (!file.exists() || file.length() == 0L) fetchAndCacheBibleBook(applicationContext, book)
                completed++
                setProgress(androidx.work.workDataOf("completed" to completed, "total" to bibleBooks.size))
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
