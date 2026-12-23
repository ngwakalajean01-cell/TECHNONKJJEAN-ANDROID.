package com.technonkjjean.app

import com.technonkjjean.app.AppText

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

private const val UPDATE_RELEASE_API =
    "https://api.github.com/repos/ngwakalajean01-cell/TECHNONKJJEAN-ANDROID./releases?per_page=30"
private val UPDATE_APK_NAMES = setOf(
    "app-debug.apk",
    "TECHNONKJJEAN.apk",
    "TECHNONKJJEAN.V01.ORG.apk"
)
private const val UPDATE_APK_NAME = "TECHNONKJJEAN.apk"

private fun compareUpdateVersions(left: String, right: String): Int {
    val a = left.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
    val b = right.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
    for (index in 0 until maxOf(a.size, b.size)) {
        val difference = (a.getOrElse(index) { 0 }).compareTo(b.getOrElse(index) { 0 })
        if (difference != 0) return difference
    }
    return 0
}

@Composable
internal fun GitHubAppUpdaterPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Vérifiez si une nouvelle version est disponible.") }
    var releaseName by remember { mutableStateOf("") }
    var latestTag by remember { mutableStateOf("") }
    var downloadUrl by remember { mutableStateOf("") }
    var expectedSha256 by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(false) }

    suspend fun loadLatestRelease(): String {
        val release = withContext(Dispatchers.IO) {
            val connection = (URL(UPDATE_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 20000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "TECHNONKJJEAN-Android-Updater")
            }
            try {
                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException("GitHub a répondu : HTTP ${connection.responseCode}")
                }
                val json = connection.inputStream.bufferedReader().use { it.readText() }
                val releases = org.json.JSONArray(json)
                var selectedRelease: JSONObject? = null
                var selectedAsset: JSONObject? = null
                for (index in 0 until releases.length()) {
                    val candidateRelease = releases.optJSONObject(index) ?: continue
                    if (candidateRelease.optBoolean("draft") || candidateRelease.optBoolean("prerelease")) continue
                    val tag = candidateRelease.optString("tag_name")
                    if (tag.isBlank() || compareUpdateVersions(tag, BuildConfig.VERSION_NAME) <= 0) continue
                    val assets = candidateRelease.optJSONArray("assets") ?: continue
                    var apk: JSONObject? = null
                    for (assetIndex in 0 until assets.length()) {
                        val candidateAsset = assets.optJSONObject(assetIndex) ?: continue
                        if (candidateAsset.optString("name") in UPDATE_APK_NAMES) {
                            apk = candidateAsset
                            break
                        }
                    }
                    if (apk != null) {
                        selectedRelease = candidateRelease
                        selectedAsset = apk
                        break
                    }
                }
                val chosenRelease = selectedRelease
                    ?: return@withContext null
                val asset = selectedAsset
                    ?: return@withContext null
                val assetName = asset.optString("name")
                var digest = asset.optString("digest").removePrefix("sha256:")
                if (digest.isBlank()) {
                    val assets = chosenRelease.optJSONArray("assets") ?: org.json.JSONArray()
                    var checksumUrl = ""
                    for (i in 0 until assets.length()) {
                        val candidate = assets.optJSONObject(i) ?: continue
                        if (candidate.optString("name") == "$assetName.sha256") {
                            checksumUrl = candidate.optString("browser_download_url")
                            break
                        }
                    }
                    if (checksumUrl.isNotBlank()) {
                        digest = URL(checksumUrl).openStream().bufferedReader().use { it.readText() }
                            .trim().split(Regex("\\s+")).firstOrNull().orEmpty()
                    }
                }
                if (!digest.matches(Regex("[a-fA-F0-9]{64}"))) {
                    throw IllegalStateException("La publication ne fournit pas d’empreinte SHA-256 vérifiable.")
                }
                Triple(
                    chosenRelease.optString("tag_name"),
                    asset.optString("browser_download_url"),
                    digest
                )
            } finally {
                connection.disconnect()
            }
        }
        if (release == null) {
            latestTag = ""
            releaseName = ""
            downloadUrl = ""
            expectedSha256 = ""
            checked = true
            status = "Aucune version plus récente avec un APK officiel vérifiable n’est disponible. La publication V9.0.0 actuelle ne contient pas encore de fichier APK."
            return ""
        }
        latestTag = release.first
        releaseName = release.first
        downloadUrl = release.second
        expectedSha256 = release.third
        checked = true
        return latestTag
    }

    suspend fun downloadAndInstall() {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, UPDATE_APK_NAME)
        withContext(Dispatchers.IO) {
            val connection = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "TECHNONKJJEAN-Android-Updater")
                setRequestProperty("Accept", "application/octet-stream")
            }
            try {
                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException("Téléchargement impossible : HTTP ${connection.responseCode}")
                }
                val total = connection.contentLengthLong
                val digest = MessageDigest.getInstance("SHA-256")
                var received = 0L
                connection.inputStream.use { input ->
                    apkFile.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            received += count
                            if (total > 0L) {
                                val value = ((received * 100L) / total).toInt().coerceIn(0, 100)
                                withContext(Dispatchers.Main) { progress = value }
                            }
                        }
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expectedSha256, ignoreCase = true)) {
                    apkFile.delete()
                    throw SecurityException("Vérification SHA-256 échouée. Le fichier téléchargé a été rejeté.")
                }
            } finally {
                connection.disconnect()
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            status = "Autorisez l’installation de cette application dans Android, puis revenez ici et relancez le téléchargement."
            return
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        status = "APK vérifié. Confirmez maintenant l’installation dans Android."
    }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppText("Mise à jour depuis GitHub", style = MaterialTheme.typography.titleMedium)
        AppText("Source officielle : GitHub. Vos données ne sont pas effacées par ce module. Android vous demandera de confirmer l’installation.")
        if (releaseName.isNotBlank()) AppText("Version disponible : $releaseName")
        AppText(status)
        if (busy) {
            LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            AppText(if (progress > 0) "Téléchargement : $progress %" else "Préparation du téléchargement…")
        }
        Button(
            enabled = !busy,
            onClick = {
                scope.launch {
                    busy = true
                    status = "Recherche de la dernière version…"
                    progress = 0
                    try {
                        val availableVersion = loadLatestRelease()
                        if (availableVersion.isBlank()) return@launch
                        if (compareUpdateVersions(availableVersion, BuildConfig.VERSION_NAME) <= 0) {
                            status = "Votre application est déjà à jour (version ${BuildConfig.VERSION_NAME})."
                            return@launch
                        }
                        if (downloadUrl.isBlank()) throw IllegalStateException("Aucun APK disponible.")
                        status = "Téléchargement de la version $releaseName…"
                        downloadAndInstall()
                    } catch (error: Exception) {
                        status = error.message ?: "Une erreur est survenue pendant la mise à jour."
                    } finally {
                        busy = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { AppText(if (busy) "Mise à jour en cours…" else "Rechercher et installer la mise à jour") }
        if (checked && !busy) {
            AppText("La recherche ignore les anciennes versions et ne propose que les publications plus récentes contenant un APK et une empreinte SHA-256 vérifiable.")
        }
    }
}
