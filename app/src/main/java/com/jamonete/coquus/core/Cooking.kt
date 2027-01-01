package com.jamonete.coquus.core

import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

/**
 * Cómo va una receta que se está cocinando en este dispositivo: por cuánto se multiplican las
 * cantidades y los ingredientes y pasos ya hechos. Vale para una [version] de la receta: en otra, las
 * líneas ya no son las mismas.
 */
@Serializable
data class Progress(val version: Int = 0, val at: Long = 0, val factor: Double = 1.0, val done: Set<String> = emptySet()) {
    fun toggle(id: String) = copy(done = if (id in done) done - id else done + id)
}

/** Una cuenta atrás en marcha, o ya acabada y sin atender. [step] es el número del paso, desde 1. */
@Serializable
data class StepTimer(
    val recipeId: String,
    val title: String,
    val stepId: String,
    val step: Int,
    val seconds: Int,
    /** Milisegundos desde 1970. */
    val endsAt: Long
) {
    /** Solo puede haber uno de cada tiempo en cada paso. */
    val id get() = "$stepId/$seconds"
}

/**
 * Los tiempos de un paso, en segundos: el que tenga apuntado o, si no, los que diga el texto. De «20 ó 25
 * minutos», 20: es mejor ir a mirarlo antes que después.
 */
fun Step.times(): List<Int> = timerSeconds?.let(::listOf) ?: timesIn(text)

internal fun timesIn(text: String): List<Int> = TIME.findAll(text).mapNotNull { match ->
    val (quarters, from, to, unit, part, minutes) = match.destructured
    val amount = listOf(from, to).filter { it.isNotEmpty() }.minOfOrNull(::valueOf) ?: 0.0
    val seconds = when {
        unit.isEmpty() -> if (quarters.equals("tres", ignoreCase = true)) 3.0 * QUARTER else 1.0 * QUARTER

        unit[0] in "hH" -> amount * HOUR + when {
            part.equals("cuarto", ignoreCase = true) -> QUARTER
            part.isNotEmpty() -> 2 * QUARTER
            minutes.isNotEmpty() -> valueOf(minutes).toInt() * MINUTE
            else -> 0
        }

        unit[0] in "mM" -> amount * MINUTE

        else -> amount
    }
    seconds.roundToInt().takeIf { it in SHORTEST..LONGEST }
}.distinct().toList()

private const val MINUTE = 60
private const val HOUR = 60 * MINUTE
private const val QUARTER = 15 * MINUTE

private const val SHORTEST = 5

/** «Dejar 48 horas en la nevera» no es para una cuenta atrás. */
private const val LONGEST = 12 * HOUR

/** «15 min», «de 10 a 15minutos», «1 hora y media», «1 h 20 min», «tres cuartos de hora»… */
private val TIME = Regex(
    "(?<![\\p{L}\\d.,/])(?:" +
        "(?:(un|tres)\\s+)?cuartos?\\s+de\\s+hora|" +
        "($NUMBER)(?:\\s*(?:-|–|a|o|ó|u|y)\\s*($NUMBER))?\\s*(?:de\\s+)?" +
        "(min(?:ut[oe])?s?|mn|h(?:oras?|ours?|rs?)?|seg(?:undo)?s?|sec(?:ond)?s?)(?!\\p{L})" +
        // Solo tras las horas: «30 minutos y 10 minutos en la olla rápida» son dos tiempos
        "(?:(?<=h|hr|hrs|hora|horas|hour|hours)" +
        "(?:\\s+y\\s+(media|cuarto)(?!\\p{L})|\\s*(?:y\\s+)?(\\d+)\\s*min(?:ut[oe])?s?(?!\\p{L})))?" +
        ")",
    RegexOption.IGNORE_CASE
)
