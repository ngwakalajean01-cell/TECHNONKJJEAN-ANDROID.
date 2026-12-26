package com.technonkjjean.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

private enum class MathMode(val label: String) {
    CALCUL("Calcul"),
    EQUATION("Équation"),
    PERCENT("Pourcentage"),
    AVERAGE("Moyenne")
}

private data class LinearValue(val x: Double = 0.0, val constant: Double = 0.0) {
    operator fun plus(other: LinearValue) = LinearValue(x + other.x, constant + other.constant)
    operator fun minus(other: LinearValue) = LinearValue(x - other.x, constant - other.constant)
    operator fun unaryMinus() = LinearValue(-x, -constant)
    fun scale(value: Double) = LinearValue(x * value, constant * value)
    fun multiply(other: LinearValue): LinearValue {
        require(abs(x) < 1e-12 || abs(other.x) < 1e-12) {
            "Cette version résout les équations du premier degré uniquement."
        }
        return LinearValue(x * other.constant + other.x * constant, constant * other.constant)
    }
    fun divide(other: LinearValue): LinearValue {
        require(abs(other.x) < 1e-12) { "La division par une expression contenant x n'est pas prise en charge." }
        require(abs(other.constant) > 1e-12) { "Division par zéro impossible." }
        return scale(1.0 / other.constant)
    }
}

private class MathExpressionParser(raw: String) {
    private val source = raw
        .replace("×", "*").replace("÷", "/").replace("−", "-")
        .replace(",", ".").replace(" ", "").replace("X", "x")
        .replace(Regex("(\\d)(x)")) { "${it.groupValues[1]}*${it.groupValues[2]}" }
        .replace(Regex("(x)\\(")) { "${it.groupValues[1]}*(" }
        .replace(Regex("(\\d)\\(")) { "${it.groupValues[1]}*(" }
        .replace(")(", ")*(")
    private var index = 0

    fun parse(): LinearValue {
        val value = expression()
        require(index == source.length) { "Expression non comprise près de « ${source.drop(index)} »." }
        return value
    }

    private fun expression(): LinearValue {
        var value = term()
        while (index < source.length && (source[index] == '+' || source[index] == '-')) {
            val operator = source[index++]
            val right = term()
            value = if (operator == '+') value + right else value - right
        }
        return value
    }

    private fun term(): LinearValue {
        var value = power()
        while (index < source.length && (source[index] == '*' || source[index] == '/')) {
            val operator = source[index++]
            val right = power()
            value = if (operator == '*') value.multiply(right) else value.divide(right)
        }
        return value
    }

    private fun power(): LinearValue {
        var value = unary()
        if (index < source.length && source[index] == '^') {
            index++
            val exponent = unary()
            require(abs(exponent.x) < 1e-12 && abs(exponent.constant - exponent.constant.toInt()) < 1e-10) {
                "L'exposant doit être un nombre entier."
            }
            require(abs(value.x) < 1e-12) { "Les puissances de x ne sont pas prises en charge : utilisez une équation du premier degré." }
            value = LinearValue(constant = value.constant.pow(exponent.constant.toInt()))
        }
        return value
    }

    private fun unary(): LinearValue {
        if (index < source.length && source[index] == '+') {
            index++
            return unary()
        }
        if (index < source.length && source[index] == '-') {
            index++
            return -unary()
        }
        return primary()
    }

    private fun primary(): LinearValue {
        require(index < source.length) { "Il manque une valeur dans l'expression." }
        if (source[index] == '(') {
            index++
            val value = expression()
            require(index < source.length && source[index] == ')') { "Parenthèse fermante manquante." }
            index++
            return value
        }
        if (source[index] == 'x') {
            index++
            return LinearValue(x = 1.0)
        }
        val start = index
        var dots = 0
        while (index < source.length && (source[index].isDigit() || source[index] == '.')) {
            if (source[index] == '.') dots++
            require(dots <= 1) { "Nombre décimal invalide." }
            index++
        }
        require(index > start) { "Valeur inattendue : « ${source[index]} »." }
        val number = source.substring(start, index).toDoubleOrNull()
            ?: throw IllegalArgumentException("Nombre invalide.")
        require(number.isFinite()) { "Nombre trop grand ou invalide." }
        return LinearValue(constant = number)
    }
}

private data class MathAnswer(val result: String, val steps: List<String>)

private fun formatMathNumber(value: Double): String {
    val safe = if (abs(value) < 1e-10) 0.0 else value
    return String.format(Locale.FRANCE, "%.10f", safe).trimEnd('0').trimEnd(',').ifBlank { "0" }
}

private fun solveMath(mode: MathMode, input: String): MathAnswer {
    require(input.isNotBlank()) { "Saisissez d'abord votre exercice." }
    return when (mode) {
        MathMode.CALCUL -> {
            val value = MathExpressionParser(input).parse()
            require(abs(value.x) < 1e-12) { "Pour résoudre une équation, choisissez le mode Équation." }
            MathAnswer(formatMathNumber(value.constant), listOf("Expression de départ : $input", "Respect des parenthèses et des priorités opératoires.", "Résultat : ${formatMathNumber(value.constant)}"))
        }
        MathMode.EQUATION -> {
            val parts = input.split("=")
            require(parts.size == 2) { "Écrivez une équation avec un seul signe égal, par exemple : 2x + 5 = 17." }
            val left = MathExpressionParser(parts[0]).parse()
            val right = MathExpressionParser(parts[1]).parse()
            val coefficient = left.x - right.x
            val constant = right.constant - left.constant
            require(abs(coefficient) > 1e-12) {
                if (abs(constant) < 1e-12) "Cette égalité est vraie pour toutes les valeurs de x."
                else "Cette équation n'a pas de solution."
            }
            val x = constant / coefficient
            MathAnswer("x = ${formatMathNumber(x)}", listOf("Équation : $input", "Regrouper les termes en x : ${formatMathNumber(coefficient)}x = ${formatMathNumber(constant)}", "Diviser les deux membres par ${formatMathNumber(coefficient)}.", "Solution : x = ${formatMathNumber(x)}"))
        }
        MathMode.PERCENT -> {
            val match = Regex("^\\s*([0-9]+(?:[.,][0-9]+)?)\\s*%\\s*(?:de|sur)\\s*([0-9]+(?:[.,][0-9]+)?)\\s*$", RegexOption.IGNORE_CASE).matchEntire(input)
                ?: throw IllegalArgumentException("Format attendu : 15 % de 200.")
            val percent = match.groupValues[1].replace(',', '.').toDouble()
            val base = match.groupValues[2].replace(',', '.').toDouble()
            val result = percent * base / 100.0
            MathAnswer(formatMathNumber(result), listOf("Pour calculer $percent % de $base :", "$percent ÷ 100 × $base", "Résultat : ${formatMathNumber(result)}"))
        }
        MathMode.AVERAGE -> {
            val values = input.split(';').mapNotNull { it.trim().replace(',', '.').toDoubleOrNull() }
            require(values.size >= 2 && values.size == input.split(';').size) { "Séparez au moins deux nombres par un point-virgule, par exemple : 12;15;18." }
            val sum = values.sum()
            val average = sum / values.size
            MathAnswer(formatMathNumber(average), listOf("Addition : ${values.joinToString(" + ")} = ${formatMathNumber(sum)}", "Nombre de valeurs : ${values.size}", "Moyenne = ${formatMathNumber(sum)} ÷ ${values.size}", "Résultat : ${formatMathNumber(average)}"))
        }
    }
}

@Composable
internal fun MathAssistantCard() {
    var mode by remember { mutableStateOf(MathMode.CALCUL) }
    var input by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf<MathAnswer?>(null) }
    var error by remember { mutableStateOf("") }

    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("ASSISTANT MATHÉMATIQUE TECHNONKJJEAN", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Un outil de calcul local : vos exercices sont traités sur l'appareil, sans API commerciale ni connexion Internet.", style = MaterialTheme.typography.bodySmall)
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(MathMode.CALCUL, MathMode.EQUATION).forEach { option ->
                        TextButton(onClick = { mode = option; answer = null; error = "" }) {
                            Text(if (mode == option) "✓ ${option.label}" else option.label)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(MathMode.PERCENT, MathMode.AVERAGE).forEach { option ->
                        TextButton(onClick = { mode = option; answer = null; error = "" }) {
                            Text(if (mode == option) "✓ ${option.label}" else option.label)
                        }
                    }
                }
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it; error = ""; answer = null },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(when (mode) {
                    MathMode.CALCUL -> "Expression (ex. 12 × (5 + 3))"
                    MathMode.EQUATION -> "Équation (ex. 2x + 5 = 17)"
                    MathMode.PERCENT -> "Pourcentage (ex. 15 % de 200)"
                    MathMode.AVERAGE -> "Valeurs séparées par ; (ex. 12;15;18)"
                }) },
                minLines = 2
            )
            Button(
                onClick = {
                    try {
                        answer = solveMath(mode, input)
                        error = ""
                    } catch (exception: Exception) {
                        answer = null
                        error = exception.message ?: "Impossible de résoudre cet exercice."
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("RÉSOUDRE L'EXERCICE") }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            answer?.let { result ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("RÉSULTAT", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Text(result.result, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("EXPLICATION ÉTAPE PAR ÉTAPE", fontWeight = FontWeight.Bold)
                        result.steps.forEachIndexed { index, step -> Text("${index + 1}. $step") }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text("Fonctions disponibles : opérations, parenthèses, fractions par division, puissances numériques, équations du premier degré, pourcentages et moyennes.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
