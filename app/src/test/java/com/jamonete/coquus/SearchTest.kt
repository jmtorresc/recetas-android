package com.jamonete.coquus

import com.jamonete.coquus.core.Search
import com.jamonete.coquus.core.searchable
import com.jamonete.coquus.ui.recipes.complete
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** El buscador, con los casos del escritorio (Desktop/core/src/search.rs). */
class SearchTest {
    private fun score(text: String, title: String, ingredients: String = "", rest: String = "") =
        Search.of(text)!!.score(searchable(title, ingredients, rest))

    private fun matches(text: String, title: String) = score(text, title) != null

    @Test
    fun `encuentra todas las palabras sin mirar tildes ni plurales`() {
        assertTrue(matches("LIMON", "Bizcocho de limón") && matches("limones", "Bizcocho de limón"))
        assertTrue(matches("limón bizcocho", "Bizcocho de limón"))
        assertFalse(matches("limón tarta", "Bizcocho de limón"))
        for ((one, other) in listOf(
            "tomate" to "tomates",
            "huevo" to "huevos",
            "arroz" to "arroces",
            "pan" to "panes",
            "asado" to "asada"
        )) {
            assertTrue("$one, $other", matches(one, other) && matches(other, one))
        }
        // «con» no filtra, pero mientras es lo único escrito puede ser el principio de «conejo»
        assertTrue(matches("arroz con leche", "Arroz de leche") && matches("con", "Conejo al ajillo"))
        assertFalse(matches("sal", "Ensalada"))
        assertFalse(matches("pan", "Empanada"))
        assertNull(Search.of("  ¿?  "))
    }

    @Test
    fun `resalta las palabras que casan, enteras`() {
        fun found(text: String, title: String) = Search.of(text)!!.found(title).map(title::substring)
        assertEquals(listOf("limón"), found("LIMO", "Bizcocho de limón"))
        assertEquals(listOf("Tomates", "arroz"), found("tomate con arroces", "Tomates con arroz"))
        assertEquals(emptyList<String>(), found("sal", "Ensalada"))
    }

    @Test
    fun `completa la última palabra con los ingredientes`() {
        val names = listOf("Chocolate", "Aceite de oliva", "Azúcar", "Olivas")
        assertEquals(listOf("chocolate"), complete("cho", names))
        assertEquals(listOf("tarta azúcar"), complete("tarta AZU", names))
        assertEquals(listOf("aceite de oliva", "olivas"), complete("oliva", names))
        assertEquals(emptyList<String>(), complete("c", names))
        val white = listOf("Chocolate blanco", "Vino blanco")
        assertEquals(emptyList<String>(), complete("chocolate blanco", white))
        assertEquals(listOf("chocolate vino blanco"), complete("chocolate bla", white))
        assertEquals(emptyList<String>(), complete("chocolate", names))
    }

    @Test
    fun `el título pesa más, y en los pasos hace falta la palabra entera`() {
        val title = score("ajo", "Ajo blanco")!!
        val ingredient = score("ajo", "Pan", "2 dientes de ajo")!!
        val step = score("ajo", "Pan", "", "Pica el ajo.")!!
        assertTrue(title > ingredient && ingredient > step)
        assertTrue(score("sal", "Pan", "1 pizca de sal")!! > score("sal", "Pan", "Salsa de tomate")!!)
        assertTrue(score("hor", "Bollos al horno") != null)
        assertEquals(null, score("hor", "Pan", "", "Calienta el horno."))
    }
}
