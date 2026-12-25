package com.technonkjjean.app

import android.content.Context
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.InlineTextContent
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.android.Android
import io.ktor.client.request.post
import io.ktor.client.request.headers
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

private data class UiTranslationRequest(
    val context: Context,
    val language: String,
    val source: String,
    val result: CompletableDeferred<String>
)

private object AppUiTranslation {
    private val client = HttpClient(Android)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<UiTranslationRequest>(Channel.UNLIMITED)

    init {
        scope.launch {
            while (true) {
                val first = queue.receive()
                val batch = mutableListOf(first)
                delay(90)
                while (batch.size < 12) {
                    val next = queue.tryReceive().getOrNull() ?: break
                    if (next.language == first.language) {
                        batch.add(next)
                    } else {
                        queue.trySend(next)
                        break
                    }
                }
                translateBatch(batch)
            }
        }
    }

    suspend fun translate(context: Context, source: String, language: String): String {
        if (language == "Français" || source.isBlank() || !source.any { it.isLetter() }) return source
        if (source.length > 4000 || source.contains("://")) return source
        val prefs = context.getSharedPreferences("technonkjjean_prefs", Context.MODE_PRIVATE)
        val cacheKey = "ui_translation_${language}_${sha256(source)}"
        prefs.getString(cacheKey, null)?.let { return it }
        val deferred = CompletableDeferred<String>()
        queue.send(UiTranslationRequest(context.applicationContext, language, source, deferred))
        return withTimeoutOrNull(20_000) { deferred.await() } ?: source
    }

    private suspend fun translateBatch(batch: List<UiTranslationRequest>) {
        val language = batch.first().language
        val context = batch.first().context
        val prefs = context.getSharedPreferences("technonkjjean_prefs", Context.MODE_PRIVATE)
        val token = prefs.getString("SESSION_TOKEN", "").orEmpty()
        if (token.isBlank()) {
            batch.forEach { it.result.complete(it.source) }
            return
        }

        val unique = batch.distinctBy { it.source }
        val texts = JSONArray()
        unique.forEachIndexed { index, request ->
            texts.put(JSONObject().put("id", index.toString()).put("text", request.source))
        }

        try {
            val response = client.post(
                "${BuildConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/client-service-tools"
            ) {
                headers {
                    append("apikey", BuildConfig.SUPABASE_KEY)
                    append("Authorization", "Bearer $token")
                }
                contentType(ContentType.Application.Json)
                setBody(
                    JSONObject()
                        .put("sessionToken", token)
                        .put("task", "ui_translate_batch")
                        .put("targetLanguage", language)
                        .put("texts", texts)
                        .toString()
                )
            }
            val responseText = response.body<String>()
            if (response.status.value !in 200..299) throw IllegalStateException("HTTP ${response.status.value}")
            val payload = JSONObject(responseText)
            if (!payload.optBoolean("success", false)) throw IllegalStateException("Traduction refusée")
            val rows = payload.optJSONArray("translations") ?: JSONArray()
            val translated = mutableMapOf<String, String>()
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                translated[row.optString("id")] = row.optString("text")
            }
            val editor = prefs.edit()
            unique.forEachIndexed { index, request ->
                val value = translated[index.toString()]?.takeIf { it.isNotBlank() } ?: request.source
                if (value != request.source) {
                    editor.putString("ui_translation_${language}_${sha256(request.source)}", value)
                }
            }
            editor.apply()
            batch.forEach { request ->
                val index = unique.indexOfFirst { it.source == request.source }
                request.result.complete(translated[index.toString()]?.takeIf { it.isNotBlank() } ?: request.source)
            }
        } catch (_: Exception) {
            batch.forEach { it.result.complete(it.source) }
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("technonkjjean_prefs", Context.MODE_PRIVATE)
    }
    val language = prefs.getString("app_language", "Français") ?: "Français"
    var displayedText by remember(text, language) { mutableStateOf(text) }
    LaunchedEffect(text, language) {
        displayedText = AppUiTranslation.translate(context, text, language)
    }
    MaterialText(
        text = displayedText,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        onTextLayout = onTextLayout,
        style = style
    )
}

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = androidx.compose.material3.LocalTextStyle.current
) {
    MaterialText(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        inlineContent = inlineContent,
        onTextLayout = onTextLayout,
        style = style
    )
}
