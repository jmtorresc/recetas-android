package com.jamonete.coquus

import com.jamonete.coquus.core.IngredientLine
import com.jamonete.coquus.core.MeasureUnit
import com.jamonete.coquus.core.Step
import com.jamonete.coquus.core.formatQuantity
import com.jamonete.coquus.core.nextFactor
import com.jamonete.coquus.core.scaleLine
import com.jamonete.coquus.core.times
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** Los casos de las raciones son los de la web (Web/src/features/recipes/scale.spec.ts). */
class CookingTest {
    private val gram = MeasureUnit("gramo", "gramo", "gramos", "g", 1.0)
    private val kilo = MeasureUnit("kilo", "kilo", "kilos", "kg", 1000.0)
    private val liter = MeasureUnit("litro", "litro", "litros", "l", 1000.0)
    private val spoon = MeasureUnit("cucharada", "cucharada", "cucharadas", null, 15.0)
    private val glass = MeasureUnit("vaso", "vaso", "vasos")
    private val brick = MeasureUnit("brick", "brick", "bricks")
    private val tin = MeasureUnit("lata", "lata", "latas")

    private fun scale(text: String, quantity: Double?, factor: Double, unit: MeasureUnit? = null): String {
        val (result, multiply) = scaleLine(IngredientLine("i", null, text, quantity, unit), factor, SPANISH)
        return if (multiply) "$result (×)" else result
    }

    @Test
    fun `una línea se reescribe si el resultado es seguro`() {
        assertEquals("300 gr de margarina", scale("150 gr de margarina", 150.0, 2.0, gram))
        assertEquals("31 gr. de mantequilla", scale("25 gr. de mantequilla", 25.0, 1.25, gram))
        assertEquals("2 kg. de cerezas", scale("1 kg. de cerezas", 1.0, 2.0, kilo))
        assertEquals("0,75 kg. Azúcar glass", scale("1,500 kg. Azúcar glass", 1.5, 0.5, kilo))
        assertEquals("1 litro de leche", scale("1/2 litro de leche", 0.5, 2.0, liter))
        assertEquals("2 litros de leche", scale("1/2 litro de leche", 0.5, 4.0, liter))
        assertEquals("12 huevos", scale("8 huevos", 8.0, 1.5))
        assertEquals("1 cucharada de perejil picado", scale("2 cucharadas de perejil picado", 2.0, 0.5, spoon))
        assertEquals("½ cucharada de queso rallado", scale("1 cucharada de queso rallado", 1.0, 0.5, spoon))
        assertEquals("3 vasos de leche", scale("1 ½ vasos de leche", 1.5, 2.0, glass))
        assertEquals("3 vasos de leche", scale("1 1/2 vasos de leche", 1.5, 2.0, glass))
        assertEquals("3 vasos de leche", scale("1 y medio vasos de leche", 1.5, 2.0, glass))
        assertEquals("1½ copas de vino blanco", scale("Media copa de vino blanco", 0.5, 3.0, MeasureUnit("copa", "copa", "copas")))
        assertEquals("20 cucharadas de aceite", scale("10cucharadas de aceite", 10.0, 2.0, spoon))
        assertEquals("1500 gr de harina", scale("1.000 gr de harina", 1000.0, 1.5, gram))
        assertEquals("2 chorros de aceite de oliva", scale("un chorro de aceite de oliva", 1.0, 2.0))
        assertEquals("3 limones.", scale("1 limón.", 1.0, 3.0))
        assertEquals("2 calabacines", scale("1 calabacín", 1.0, 2.0))
        assertEquals("2 nueces", scale("1 nuez", 1.0, 2.0))
        assertEquals("1 huevo", scale("2 huevos", 2.0, 0.5))
        assertEquals("1½ huevos", scale("3 huevos", 3.0, 0.5))
        // El tamaño de cada pieza no cambia
        assertEquals("2 redondos de 1,5 Kg.", scale("1 redondo de 1,5 Kg.", 1.0, 2.0))
        assertEquals("2 bricks de ½ litro de leche", scale("Un brick de ½ litro de leche", 1.0, 2.0, brick))
        assertEquals("1 lata de atún", scale("2 latas de atún", 2.0, 0.5, tin))
    }

    @Test
    fun `si no es seguro, se deja como está y se dice que hay que multiplicar`() {
        fun assertLeft(text: String, quantity: Double?, unit: MeasureUnit? = null, factor: Double = 2.0) =
            assertEquals("$text (×)", scale(text, quantity, factor, unit))
        assertLeft("125 gr. (5 cucharadas) de azúcar", 125.0, gram)
        assertLeft("2 brik de nata para montar o 2 vasos de nata montada", 2.0, brick)
        assertLeft("1 cebolla grande", 1.0)
        assertLeft("1 brick pequeño de nata líquida", 1.0, brick)
        assertLeft("2 ó 3 dientes de ajo", null)
        assertLeft("zumo de un limón", null)
        assertLeft("Masa de hojaldre (2 planchas)", null)
        assertLeft("12 vaso de leche", 0.5, glass)
        assertLeft("2 tomates", 2.0, factor = 0.5)
        assertLeft("1/0 vasos de leche", 1.0, glass)
    }

    @Test
    fun `no cambia lo que no lleva cantidad, ni nada con las raciones de la receta`() {
        listOf("Sal y pimienta", "Aceite de girasol", "un poquito de coñac").forEach { assertEquals(it, scale(it, null, 2.0)) }
        assertEquals("1,500 kg. Azúcar glass (1000) (750)", scale("1,500 kg. Azúcar glass (1000) (750)", 1.5, 1.0, kilo))
    }

    @Test
    fun `las cantidades se escriben como se dirían en una cocina`() {
        val shown = listOf(0.25, 1.0 / 3, 0.5, 1.75, 5.0 / 6, 2.4, 16.7, 2.999).map { formatQuantity(it, SPANISH) }
        assertEquals(listOf("¼", "⅓", "½", "1¾", "0,8", "2,4", "17", "3"), shown)
        assertEquals("0.38", formatQuantity(0.375, Locale.ENGLISH, kilo))
        assertEquals("7,5", formatQuantity(7.5, SPANISH, gram))
    }

    @Test
    fun `se sube y se baja de ración en ración o, sin saber para cuántos es, multiplicando`() {
        assertEquals(1.25, nextFactor(4, 1.0, up = true)!!, 1e-9)
        assertEquals(null, nextFactor(4, 0.25, up = false))
        assertEquals(null, nextFactor(1, 99.0, up = true))
        assertEquals(1.5, nextFactor(null, 1.0, up = true)!!, 1e-9)
        assertEquals(0.5, nextFactor(null, 1.0, up = false)!!, 1e-9)
        assertEquals(null, nextFactor(null, 0.5, up = false))
    }

    /** Escritos como en las recetas del Access. */
    @Test
    fun `los tiempos de un paso se leen de su texto`() {
        fun minutes(text: String) = Step("s", text).times().map { it / 60.0 }
        assertEquals(listOf(45.0), minutes("Horno a 150º, precalentado durante 45 minutos."))
        assertEquals(listOf(20.0), minutes("Hornear durante 20 ó 25 min"))
        assertEquals(listOf(20.0), minutes("Freír durante 25 ó 20 min"))
        assertEquals(listOf(10.0), minutes("Horno precalentado de 10 a 15minutos"))
        assertEquals(listOf(3.0), minutes("Al máximo de presión 3-5 min"))
        assertEquals(listOf(30.0), minutes("Meter en el horno ½ hora"))
        assertEquals(listOf(30.0), minutes("Con el perejil durante media hora"))
        assertEquals(listOf(60.0), minutes("Cocer 1 o 1 1/4 horas"))
        assertEquals(listOf(75.0), minutes("Cocer 1 1/4 horas"))
        assertEquals(listOf(90.0), minutes("Dejar reposar una hora y media."))
        assertEquals(listOf(80.0), minutes("Cocer 1 h 20 min"))
        assertEquals(listOf(45.0), minutes("Dejar tres cuartos de hora"))
        assertEquals(listOf(15.0), minutes("Dejar un cuarto de hora"))
        assertEquals(listOf(0.5), minutes("Remover 30 segundos"))
        assertEquals(listOf(75.0), minutes("Dejar 1 hora y cuarto"))
        assertEquals(listOf(30.0, 10.0), minutes("En la olla normal durante 30 minutos y 10 minutos en la rápida"))
        assertEquals(listOf(10.0, 40.0), minutes("Dorar 10 minutos por un lado y 40 minutos por el otro, y otros 40 minutos"))
    }

    @Test
    fun `lo que no es un tiempo no lo parece`() {
        listOf(
            "Cocer unos minutos",
            "Dejar en la nevera unas horas",
            "Servir a la hora de comer",
            "Dejar en remojo 48 horas",
            "Cortar 2 hojas de laurel y 3 minis",
            "Poner 200 g de harina a 180º"
        ).forEach { assertEquals(it, emptyList<Int>(), Step("s", it).times()) }
    }

    @Test
    fun `el tiempo apuntado en el paso manda sobre el texto`() = assertEquals(listOf(90), Step("s", "Cocer 10 minutos", 90).times())

    private companion object {
        val SPANISH: Locale = Locale.forLanguageTag("es-ES")
    }
}
