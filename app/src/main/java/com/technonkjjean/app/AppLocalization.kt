package com.technonkjjean.app

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextLayoutResult

internal val supportedAppLanguages = listOf(
    "Français", "English", "Lingala", "Kikongo", "Kiswahili", "Tshiluba",
    "Español", "Português", "Deutsch", "Italiano", "Nederlands", "Русский",
    "中文", "日本語", "한국어", "हिन्दी", "اردو", "বাংলা", "Türkçe", "Ελληνικά",
    "עברית", "فارسی", "العربية", "Kinyarwanda", "Kirundi", "Luganda",
    "Kikuyu", "Shona", "isiZulu", "isiXhosa", "Afrikaans", "Hausa",
    "Yorùbá", "Igbo", "Somali", "Oromo", "አማርኛ", "Wolof", "Malagasy",
    "Chichewa", "Setswana", "Sesotho", "Ewe", "Akan (Twi)", "Bambara",
    "Fulfulde", "Indonesian", "Bahasa Melayu", "ไทย", "Tiếng Việt",
    "Polski", "Українська", "Română", "Svenska", "Norsk", "Dansk",
    "Suomi", "Čeština", "Magyar", "Српски", "Hrvatski", "Български",
    "नेपाली", "ភាសាខ្មែរ", "မြန်မာဘာသာ", "ລາວ", "ქართული", "Հայերեն"
).distinct()

internal val LocalAppLanguage = compositionLocalOf { "Français" }
internal val LocalHighContrast = compositionLocalOf { false }
internal val LocalAppFontFamily = compositionLocalOf { FontFamily.Default }

internal val appFontFamilyOptions = listOf(
    "Par défaut" to FontFamily.Default,
    "Sans serif" to FontFamily.SansSerif,
    "Serif" to FontFamily.Serif,
    "Monospace" to FontFamily.Monospace,
    "Cursive" to FontFamily.Cursive
)

private val englishUi = mapOf(
    "Classement" to "Categories",
    "📚 Cours" to "📚 Courses",
    "🔔 Annonces" to "🔔 Announcements",
    "🧰 Outils numériques" to "🧰 Digital tools",
    "🛠️ Outils pratiques" to "🛠️ Practical tools",
    "🛍️ TOUS LES SERVICES" to "🛍️ ALL SERVICES",
    "QUESTIONNAIRES ET EXAMENS" to "QUESTIONNAIRES AND EXAMS",
    "BANQUE DE QUESTIONS ET DOMAINES" to "QUESTION BANK AND DOMAINS",
    "Choisissez un domaine pour afficher ses questions publiées, les propositions de réponse et les explications." to "Choose a subject to view its published questions, answer options and explanations.",
    "Voir la réponse et l’explication" to "Show answer and explanation",
    "Masquer la réponse" to "Hide answer",
    "Charger les questions suivantes" to "Load more questions",
    "🌐 NAVIGATION EN LIGNE" to "🌐 ONLINE NAVIGATION",
    "📝 TYPE DE LETTRES 🧾" to "📝 LETTER TEMPLATES 🧾",
    "Posez votre problème ici" to "Submit your problem here",
    "Paramètres" to "Settings",
    "Choisissez la page que vous souhaitez ouvrir." to "Choose the page you want to open.",
    "👤 Mon profil" to "👤 My profile",
    "⬇️ Mettre à jour l’application" to "⬇️ Update the application",
    "🌍 Langue" to "🌍 Language",
    "🔠 Affichage" to "🔠 Display",
    "♿ Accessibilité" to "♿ Accessibility",
    "🔔 Notifications" to "🔔 Notifications",
    "🔐 Confidentialité et sécurité" to "🔐 Privacy and security",
    "🧭 Préférences de navigation" to "🧭 Navigation preferences",
    "📞 Contacts directs" to "📞 Direct contacts",
    "💡 Proposer une amélioration" to "💡 Suggest an improvement",
    "🚩 Signaler un problème" to "🚩 Report a problem",
    "❓ Page d’aide" to "❓ Help",
    "Langue de l’application" to "Application language",
    "L’interface est complète en français. La traduction anglaise est partielle et sera complétée progressivement. Les contenus publiés par l’administration restent dans leur langue d’origine." to "The interface is fully available in French. English translation is partial and will be completed progressively. Content published by the administration remains in its original language.",
    "Le français est sélectionné." to "French selected.",
    "English interface selected." to "English interface selected.",
    "Réglage de l’affichage" to "Display settings",
    "Textes plus grands" to "Larger text",
    "Contraste renforcé" to "High contrast",
    "Le réglage « Textes plus grands » agrandit immédiatement les textes dans toute l’application." to "The Larger text setting immediately enlarges text throughout the app.",
    "Le réglage est appliqué immédiatement à la taille des textes dans toute l’application." to "This setting immediately changes text size throughout the app.",
    "Photo indisponible" to "Photo unavailable",
    "Galerie" to "Gallery",
    "Appareil photo" to "Camera",
    "Enregistrer" to "Save",
    "Annuler" to "Cancel",
    "Retour" to "Back",
    "Continuer" to "Continue",
    "Ignorer" to "Skip",
    "Envoyer" to "Send",
    "Rechercher" to "Search",
    "Chargement..." to "Loading...",
    "Actualisation..." to "Refreshing...",
    "Aucune donnée disponible." to "No data available.",
    "Mise à jour depuis GitHub" to "Update from GitHub",
    "Source officielle : GitHub. Vos données ne sont pas effacées par ce module. Android vous demandera de confirmer l’installation." to "Official source: GitHub. This module does not erase your data. Android will ask you to confirm installation.",
    "Recherche de la dernière version…" to "Checking for the latest version…",
    "Téléchargement impossible" to "Download failed",
    "Mise à jour en cours…" to "Updating…",
    "Rechercher et installer la mise à jour" to "Check for and install update",
    "Aucune version plus récente avec un APK officiel vérifiable n’est disponible. La publication V9.0.0 actuelle ne contient pas encore de fichier APK." to "No newer version with a verifiable official APK is available. The current V9.0.0 release does not yet contain an APK file."
)

private fun translateUiText(value: String, language: String): String {
    if (language != "English") return value
    englishUi[value]?.let { return it }
    if (value.startsWith("Taille du texte : ")) {
        return "Text size: " + value.substringAfter("Taille du texte : ")
    }
    if (value.startsWith("Version disponible : ")) {
        return "Available version: " + value.substringAfter("Version disponible : ")
    }
    if (value.startsWith("Téléchargement : ")) {
        return "Downloading: " + value.substringAfter("Téléchargement : ")
    }
    return value
}

@Composable
fun AppText(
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
    style: TextStyle = LocalTextStyle.current
) {
    val translated = translateUiText(text, LocalAppLanguage.current)
    val highContrast = LocalHighContrast.current
    val inheritedColor = LocalContentColor.current
    val effectiveColor = if (highContrast && color == Color.Unspecified) {
        if (inheritedColor.luminance() >= 0.5f) Color.White else Color.Black
    } else color
    Text(
        text = translated,
        modifier = modifier,
        color = effectiveColor,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = if (highContrast) FontWeight.Bold else fontWeight,
        fontFamily = fontFamily ?: LocalAppFontFamily.current,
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
