package com.jamonete.coquus

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.GroupRow
import com.jamonete.coquus.core.IngredientLine
import com.jamonete.coquus.core.IngredientList
import com.jamonete.coquus.core.LineRow
import com.jamonete.coquus.core.PhotoRow
import com.jamonete.coquus.core.ReadLine
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.RecipeDetail
import com.jamonete.coquus.core.RecipeForm
import com.jamonete.coquus.core.SourceBody
import com.jamonete.coquus.core.Step
import com.jamonete.coquus.core.StepRow
import com.jamonete.coquus.core.Tag
import com.jamonete.coquus.core.asCopy
import com.jamonete.coquus.core.fold
import com.jamonete.coquus.core.groupName
import com.jamonete.coquus.core.inserted
import com.jamonete.coquus.core.mergedWith
import com.jamonete.coquus.core.newId
import com.jamonete.coquus.core.newSource
import com.jamonete.coquus.core.readQuantity
import com.jamonete.coquus.core.splitSteps
import com.jamonete.coquus.core.toForm
import com.jamonete.coquus.core.toRequest
import com.jamonete.coquus.core.toRows
import com.jamonete.coquus.data.Draft
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Los mismos casos que la web (features/recipes/editor/editor.spec.ts). */
class RecipeFormTest {
    private val recipe = Recipe(
        recipe(1),
        RecipeDetail(
            version = 3,
            listOf(
                IngredientLine("1", null, "1 huevo", 1.0, unitId = "u", ingredientId = "i", note = "de corral"),
                IngredientLine("2", "Masa", "1 taza de harina"),
                IngredientLine("3", null, "1 pizca de sal")
            ),
            listOf(Step("p", "Hornear.", 60)),
            listOf(Tag("Horno")),
            listOf(photo("f1", "Recién hecho"), photo("f2"))
        )
    )

    private val RecipeForm.rows get() = ingredients.map { if (it is GroupRow) "[${it.name}]" else it.content }

    @Test
    fun `los grupos son una fila más, también al volver a las líneas sin grupo`() =
        assertEquals(listOf("1 huevo", "[Masa]", "1 taza de harina", "[]", "1 pizca de sal"), recipe.toForm().rows)

    @Test
    fun `sin cambios se envía lo mismo que había`() {
        val (body) = recipe.toForm().toRequest()
        assertEquals("Receta 1", body.title)
        assertEquals("c1", body.categoryId)
        assertEquals(listOf("Horno"), body.tags)
        assertEquals(listOf("1" to null, "2" to "Masa", "3" to null), body.ingredients.map { it.id to it.section })
        assertEquals(listOf("u", "i", "de corral"), body.ingredients.first().run { listOf(unitId, ingredientId, note) })
        assertEquals(60, body.steps.single().timerSeconds)
        assertEquals(listOf("f1" to "Recién hecho", "f2" to null), body.images?.map { it.id to it.alt })
    }

    @Test
    fun `las fotos van en su orden, y las que no se han subido no van`() {
        val local = PhotoRow("  ", key = "nueva")
        val form = recipe.toForm().with(local, null).moved("nueva", "f1").changePhoto("f2") { it.copy(alt = " La miga ") }
        assertEquals(
            listOf("nueva" to null, "f1" to "Recién hecho", "f2" to "La miga"),
            form.toRequest().body.images?.map {
                it.id to it.alt
            }
        )
        val outgoing = form.toRequest { it.image != null }
        assertEquals(listOf("f1", "f2"), outgoing.body.images?.map { it.id })
        assertEquals("f2", outgoing.fieldOf("images.1.id"))
        assertEquals(emptyList<PhotoRow>(), recipe.toForm().asCopy("Otra").photos)
    }

    @Test
    fun `un borrador de antes de las fotos no las borra`() {
        val older = AppJson.decodeFromString<RecipeForm>("""{"title":"Pan"}""")
        assertNull(older.photos)
        assertTrue("images" !in AppJson.encodeToString(older.toRequest().body))
        assertTrue("\"images\":[]" in AppJson.encodeToString(older.copy(photos = emptyList()).toRequest().body))
    }

    @Test
    fun `las fotos que esperaban se juntan con las que haya ahora`() {
        val waiting = listOf(PhotoRow(photo("f1", "Lo mío")), PhotoRow("Nueva", key = "n"), PhotoRow(photo("f2")))
        // Mientras tanto alguien ha quitado la segunda y ha añadido otra
        val merged = waiting.mergedWith(listOf(photo("f3"), photo("f1", "Lo suyo")))
        assertEquals(listOf("f1" to "Lo mío", "n" to "Nueva", "f3" to ""), merged.map { it.key to it.alt })
        assertEquals(listOf("f1", "f3"), merged.filter { it.image != null }.map { it.key })
        // La que esperaba ya está puesta
        assertEquals(0, waiting.mergedWith(listOf(photo("n"))).count { it.image == null })
    }

    @Test
    fun `lo que se deja en blanco se envía en blanco, y sin identificador no se envía ninguno`() {
        val json = Json.encodeToString(RecipeForm(title = "Pan", ingredients = listOf(LineRow("agua"))).toRequest().body)
        assertTrue(json, """"description":null""" in json && """"category_id":null""" in json && """"quantity":null""" in json)
        assertTrue(json, """"id"""" !in json && """"version"""" !in json && """"images"""" !in json)
    }

    @Test
    fun `una copia lleva lo mismo, pero sus líneas y sus pasos son otros`() {
        val (body) = recipe.toForm().asCopy("x".repeat(200)).toRequest()
        assertEquals(150, body.title.length)
        assertEquals(3, body.ingredients.size)
        assertTrue(body.ingredients.all { it.id == null } && body.steps.all { it.id == null })
    }

    @Test
    fun `las filas vacías no se envían y cada error va a la suya`() {
        val salt = LineRow(" sal\ngorda ")
        val step = StepRow("Mezclar.")
        val form = RecipeForm(
            title = " Pan ",
            tags = listOf(" ", "Horno "),
            typedTag = "horno",
            ingredients = listOf(GroupRow("  "), LineRow("  "), salt),
            steps = listOf(StepRow(), step)
        )
        val sent = form.toRequest()
        assertEquals("Pan", sent.body.title)
        assertEquals(listOf("Horno"), sent.body.tags)
        assertEquals(listOf(null to "sal gorda"), sent.body.ingredients.map { it.section to it.text })
        assertEquals(salt.key, sent.fieldOf("ingredients.0.text"))
        assertEquals(step.key, sent.fieldOf("steps.0.text"))
        assertEquals("servings", sent.fieldOf("servings"))
        assertEquals("ingredients", sent.fieldOf("ingredients"))
        assertEquals("tags", sent.fieldOf("tags.3"))
    }

    @Test
    fun `una lista entendida por la API abre un grupo cada vez que cambia`() {
        val list =
            IngredientList(null, emptyList(), listOf(ReadLine("Masa", "harina"), ReadLine("Masa", "agua"), ReadLine("Relleno", "nata")))
        assertEquals(listOf("[Masa]", "harina", "agua", "[Relleno]", "nata"), RecipeForm(ingredients = list.toRows()).rows)
    }

    @Test
    fun `las filas se mueven solo dentro de su lista`() {
        val (a, b, c) = listOf("a", "b", "c").map { LineRow(it) }
        val form = RecipeForm(ingredients = listOf(a, b, c), steps = listOf(StepRow("paso")))
        assertEquals(listOf("b", "c", "a"), form.moved(a.key, c.key).rows)
        assertEquals(listOf("c", "a", "b"), form.moved(c.key, a.key).rows)
        assertEquals(listOf("b", "a", "c"), form.movedBy(a.key, 1).rows)
        assertEquals(form, form.movedBy(a.key, -1))
        assertEquals(form, form.moved(a.key, form.steps[0].key))
        assertEquals(listOf("a", "c"), form.without(b.key).rows)
    }

    @Test
    fun `lo que se añade va detrás de su fila, y ocupa el sitio de una en blanco`() {
        val (a, blank) = listOf(LineRow("a"), LineRow(""))
        val new = listOf(LineRow("x"), LineRow("y"))
        assertEquals(listOf("a", "x", "y", ""), RecipeForm(ingredients = listOf(a, blank)).addIngredients(new, a.key).rows)
        assertEquals(listOf("x", "y", "a"), RecipeForm(ingredients = listOf(blank, a)).addIngredients(new, blank.key).rows)
        assertEquals(listOf("a", "x", "y"), RecipeForm(ingredients = listOf(a, blank)).addIngredients(new).rows)
        assertEquals(listOf("x", "y"), RecipeForm(ingredients = emptyList()).addIngredients(new).rows)
        // La fila de la que se partía ya no está: al final, no al principio
        assertEquals(listOf("a", "x"), RecipeForm(ingredients = listOf(a)).with(new[0], "otra").rows)
    }

    @Test
    fun `preparación pegada`() {
        assertEquals(listOf("Mezclar.", "Hornear.", "Servir."), splitSteps("1. Mezclar.\n2) Hornear.\r\n\r\n3 - Servir."))
        assertEquals(listOf("Mezclar.", "Hornear."), splitSteps("Paso 1: Mezclar.\nPaso 2: Hornear."))
        assertEquals(listOf("Mezclar", "Hornear"), splitSteps("• Mezclar\n- Hornear"))
        // Un número que es parte del texto se queda
        val text = listOf("200 g de harina se tamizan", "10-15 minutos de horno")
        assertEquals(text, splitSteps(text.joinToString("\n")))
        assertEquals(listOf("1.5 litros de agua a hervir"), splitSteps("1.5 litros de agua a hervir"))
        assertEquals(emptyList<String>(), splitSteps(" \n "))
    }

    @Test
    fun `cantidad escrita en un campo`() {
        val cases = mapOf(
            "2" to 2.0, "1,5" to 1.5, "1.5" to 1.5, "1.500" to 1.5, "1/2" to 0.5, "1 1/2" to 1.5, "1 ½" to 1.5,
            "" to null, "0" to null, "mucha" to null, "2 kg" to null, "1/0" to null
        )
        assertEquals(cases, cases.mapValues { readQuantity(it.key) })
    }

    @Test
    fun `una línea acabada en dos puntos es un grupo`() {
        assertEquals("Para la masa", groupName(" Para la masa: "))
        assertNull(groupName("200 g de harina"))
        assertNull(groupName(":"))
    }

    @Test
    fun `se sabe qué se ha metido en un campo`() {
        assertEquals("\n", inserted("harina", "harina\n"))
        assertEquals("\n", inserted("harina y agua", "harina\n y agua"))
        assertEquals("sal\nagua", inserted("", "sal\nagua"))
        assertEquals("b\n", inserted("aa", "ab\na"))
    }

    @Test
    fun `una dirección pegada es una web`() {
        assertEquals(SourceBody("web", "example.com", "https://www.example.com/pan?a=1"), newSource(" https://www.example.com/pan?a=1 "))
        assertEquals(SourceBody("person", "Marina", null), newSource("Marina "))
        assertEquals(SourceBody("web", "", "https://esto no vale"), newSource("https://esto no vale"))
    }

    @Test
    fun `un borrador se recupera igual, con sus filas`() {
        val form = recipe.toForm().copy(typedTag = "ver").let { it.copy(ingredients = it.ingredients + LineRow("agua", read = "")) }
        val draft = Draft("id", 3, form)
        assertEquals(draft, AppJson.decodeFromString<Draft>(AppJson.encodeToString(draft)))
    }

    @Test
    fun `los identificadores son UUIDv7 y salen en orden`() {
        val ids = List(50) { newId() }
        assertTrue(ids[0].matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")))
        assertEquals(ids.sorted(), ids)
    }

    @Test
    fun `se busca sin distinguir tildes ni mayúsculas`() = assertEquals("azucar glase", fold(" Azúcar GLASÉ "))
}
