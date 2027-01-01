package com.jamonete.coquus.core

import java.math.RoundingMode
import java.text.Normalizer
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Una línea de ingrediente para otra cantidad. Con [multiply] no se ha podido reescribir: hay que multiplicarla entera. */
data class ScaledLine(val text: String, val multiply: Boolean)

/**
 * Recalcula una línea con las reglas de docs/modelo-datos.md, las mismas que la web (scale.ts): el texto
 * lo ha escrito una persona y solo se cambia si el resultado es seguro. Nunca da una cantidad falsa.
 */
fun scaleLine(line: IngredientLine, factor: Double, locale: Locale): ScaledLine {
    if (factor == 1.0) return ScaledLine(line.text, multiply = false)
    val asWritten = ScaledLine(line.text, ANY_NUMBER.containsMatchIn(line.text))
    val (written, rest) = LEADING.find(line.text.trim())?.destructured ?: return asWritten
    // La API ya ha entendido la línea: si aquí se lee otra cantidad, no se toca
    val quantity = line.quantity?.takeIf { abs(valueOf(written) - it) <= 0.005 } ?: return asWritten
    // «125 gr. (5 cucharadas)»: habría que cambiar también la segunda cantidad
    if (ANY_NUMBER.containsMatchIn(rest.replace(SIZE, "$1"))) return asWritten
    val scaled = quantity * factor
    val noun = agree(rest, quantity, line.unit, scaled) ?: return asWritten
    return ScaledLine("${formatQuantity(scaled, locale, line.unit)} $noun".trim(), multiply = false)
}

/** «½», «1¼», «2,5» o «350»: fracciones para lo que se cuenta y decimales para lo que se pesa o se mide. */
fun formatQuantity(value: Double, locale: Locale, unit: MeasureUnit? = null): String {
    fun format(digits: Int) = NumberFormat.getInstance(locale).run {
        maximumFractionDigits = digits
        roundingMode = RoundingMode.HALF_UP
        isGroupingUsed = false
        format(value)
    }
    if (unit?.symbol != null && unit.baseFactor != null) return format(if (unit.baseFactor == 1.0 && value >= 10) 0 else 2)

    val whole = floor(value + CLOSE).toInt()
    val part = value - whole
    if (abs(part) <= CLOSE && whole > 0) return "$whole"
    val glyph = GLYPHS.entries.find { abs(it.value - part) <= CLOSE }?.key
    if (glyph != null) return if (whole > 0) "$whole$glyph" else "$glyph"
    return format(
        if (value >= 10) {
            0
        } else if (value < 0.1) {
            2
        } else {
            1
        }
    )
}

/** La cantidad escrita en un campo: «1,5», «1/2» o «1 ½». El punto es siempre decimal. */
fun readQuantity(text: String): Double? {
    val written = text.trim().replace(DECIMAL_POINT, "$1,$2")
    return if (ONLY_NUMBER.matches(written)) valueOf(written).takeIf { it > 0 } else null
}

/** Para cuántos sale, si la receta dice para cuántos es. */
fun people(servings: Int?, factor: Double): Int? = servings?.takeIf { it > 0 }?.let { (it * factor).roundToInt() }

/** El factor siguiente al pedir una ración más o menos o, si no se sabe para cuántos es, más o menos cantidad. */
fun nextFactor(servings: Int?, factor: Double, up: Boolean): Double? {
    val people = people(servings, factor)
    if (servings == null || people == null) return if (up) FACTORS.find { it > factor } else FACTORS.findLast { it < factor }
    val next = if (up) people + 1 else people - 1
    return if (next in 1..MAX_SERVINGS) next.toDouble() / servings else null
}

private val FACTORS = listOf(0.5, 1.0, 1.5, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0)
private const val MAX_SERVINGS = 99
private const val CLOSE = 0.02

private val WORDS = mapOf(
    "un" to 1.0, "una" to 1.0, "uno" to 1.0, "medio" to 0.5, "media" to 0.5, "dos" to 2.0, "tres" to 3.0, "cuatro" to 4.0,
    "cinco" to 5.0, "seis" to 6.0, "ocho" to 8.0, "diez" to 10.0, "doce" to 12.0
)
private val GLYPHS = mapOf('¼' to 0.25, '⅓' to 1.0 / 3, '½' to 0.5, '⅔' to 2.0 / 3, '¾' to 0.75)
private val GLYPH = "[${GLYPHS.keys.joinToString("")}]"

/** Una cantidad escrita de cualquiera de las formas que hay en las recetas: «2», «1,5», «1 1/2», «½», «media»… */
internal val NUMBER = listOf(
    "\\d+\\s*$GLYPH",
    "\\d+\\s+(?:y\\s+)?\\d/\\d",
    "\\d+\\s+y\\s+medi[oa](?!\\p{L})",
    "\\d/\\d",
    GLYPH,
    "\\d{1,3}(?:\\.\\d{3})+",
    "\\d+(?:[.,]\\d+)?",
    "(?:${WORDS.keys.joinToString("|")})(?!\\p{L})"
).joinToString("|")
private val LEADING = Regex("^($NUMBER)(?![\\d/])\\s*(.*)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

private val ONLY_NUMBER = Regex(NUMBER, RegexOption.IGNORE_CASE)
private val DECIMAL_POINT = Regex("^(\\d+)\\.(\\d+)$")

/** «Un poco de sal» no es una cantidad. */
private val ANY_NUMBER = Regex("(?<!\\p{L})(?!un\\s+p(?:oco|oquito|elín))(?:$NUMBER)", RegexOption.IGNORE_CASE)

/** El tamaño de cada pieza no cambia con las raciones: «2 latas de 200 gr», «1 redondo de 1,5 kg». */
private val SIZE = Regex("^(\\p{L}+\\.?\\s+de\\s+)(?:$NUMBER)", RegexOption.IGNORE_CASE)

/** Tras el nombre no hay un adjetivo que también tendría que concordar («1 vaso pequeño»). */
private val STANDS_ALONE = Regex("^(?:\\.?\\s*$|\\s*[,(]|\\.?\\s+(?:de|del|con|en|para|sin|al|a|por)\\s)", RegexOption.IGNORE_CASE)
private val WORD = Regex("^(\\p{L}+)(.*)$", RegexOption.DOT_MATCHES_ALL)

internal fun valueOf(written: String): Double {
    val text = written.lowercase()
    WORDS[text]?.let { return it }
    if (Regex("\\d{1,3}(\\.\\d{3})+").matches(text)) return text.replace(".", "").toDouble()
    val fraction = Regex("(\\d)/(\\d)$").find(text)?.destructured
        // «1/0» no es nada
        ?.let { (top, bottom) -> if (bottom == "0") 0.0 else top.toDouble() / bottom.toDouble() }
        ?: GLYPHS[text.last()]
        ?: if (Regex("y\\s+medi[oa]$").containsMatchIn(text)) 0.5 else 0.0
    val whole = Regex("^(\\d+(?:[.,]\\d+)?)(?![/\\d])").find(text)?.groupValues?.get(1)
    return (whole?.replace(',', '.')?.toDouble() ?: 0.0) + fraction
}

/** Lo que sigue al número, en singular o plural según la cantidad nueva; null si no es seguro. */
private fun agree(rest: String, quantity: Double, unit: MeasureUnit?, scaled: Double): String? {
    val singular = scaled <= 1
    if (singular == quantity <= 1) return rest
    val (word, after) = WORD.find(rest)?.destructured ?: return null
    val written = word.lowercase()
    // «gr», «kg.» o «l» no tienen plural
    if (unit != null && word.length <= 3 && written != "de") return rest
    if (!STANDS_ALONE.containsMatchIn(after)) return null
    val next = when {
        unit?.plural != null && written in listOf(unit.name, unit.plural) -> if (singular) unit.name else unit.plural
        singular -> toSingular(written)
        else -> toPlural(written)
    }
    return next?.plus(after)
}

private fun toPlural(word: String): String? = when {
    word == "de" -> null
    word.last() in "aeiouáéó" -> "${word}s"
    Regex("[áéíó]n$").containsMatchIn(word) -> "${word.dropLast(2)}${plain(word[word.length - 2])}nes"
    word.endsWith('z') -> "${word.dropLast(1)}ces"
    word.last() in "lrdn" -> "${word}es"
    else -> null
}

/** Solo lo que no admite duda: «limones» sería «limón», pero «tomates» es «tomate». */
private fun toSingular(word: String): String? = word.dropLast(1).takeIf { Regex("\\p{L}{2}[ao]s$").containsMatchIn(word) }

private fun plain(letter: Char) = Normalizer.normalize("$letter", Normalizer.Form.NFD).first()
