package com.jamonete.coquus.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Los aros de las portadas dibujadas, iguales que en la web (Web/src/lib/rings.ts): salen del
 * identificador, así que cada receta tiene la misma portada en todas las aplicaciones.
 */
data class Point(val x: Double, val y: Double)

/** Un tramo de curva: dos puntos de control y el final. */
data class Curve(val control1: Point, val control2: Point, val end: Point)

data class Ring(val start: Point, val curves: List<Curve>)

/** Números entre 0 y 1 que dependen solo del texto (FNV-1a y mulberry32). */
fun seeded(text: String): () -> Double {
    var state = 0x811c9dc5.toInt()
    text.codePoints().forEach { state = (state xor it) * 0x01000193 }
    return {
        state += 0x6d2b79f5
        var mixed = (state xor (state ushr 15)) * (1 or state)
        mixed = (mixed + (mixed xor (mixed ushr 7)) * (61 or mixed)) xor mixed
        (mixed xor (mixed ushr 14)).toUInt().toDouble() / 4294967296.0
    }
}

/** Los cinco aros de la portada de una receta, en un lienzo de 160 × 100. */
fun coverRings(recipeId: String): List<Ring> {
    val random = seeded(recipeId)
    val center = Point(45 + random() * 70, 36 + random() * 28)
    return listOf(22.0, 34.0, 48.0, 64.0, 82.0).map { ring(random, center, it) }
}

private const val VERTICES = 7
private const val WOBBLE = 0.09

private fun ring(random: () -> Double, center: Point, radius: Double): Ring {
    val points = List(VERTICES) { index ->
        val angle = index.toDouble() / VERTICES * 2 * PI
        val distance = radius * (1 + (random() * 2 - 1) * WOBBLE)
        Point(center.x + cos(angle) * distance, center.y + sin(angle) * distance)
    }

    fun at(index: Int) = points[(index + VERTICES) % VERTICES]
    // Catmull-Rom: los puntos de control salen de los vecinos y las uniones quedan suaves
    val curves = points.mapIndexed { index, point ->
        val before = at(index - 1)
        val next = at(index + 1)
        val after = at(index + 2)
        Curve(
            Point(point.x + (next.x - before.x) / 6, point.y + (next.y - before.y) / 6),
            Point(next.x - (after.x - point.x) / 6, next.y - (after.y - point.y) / 6),
            next
        )
    }
    return Ring(points.first(), curves)
}
