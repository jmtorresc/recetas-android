package com.jamonete.coquus

import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.LineRow
import com.jamonete.coquus.core.RecipeBody
import com.jamonete.coquus.core.RecipeForm
import com.jamonete.coquus.data.DocumentRow
import com.jamonete.coquus.data.Draft
import com.jamonete.coquus.ui.Shortcut
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Escribir, cambiar, duplicar y borrar recetas. */
class EditorTest : AppHarness() {
    private val RecordedRequest.path get() = url.encodedPath.removePrefix("/api/v1/")
    private val field = hasSetTextAction()

    private fun fieldWith(text: String) = compose.onNode(field and hasText(text))

    /** Directamente de la base de datos: Drafts necesita el hilo principal, que es el que espera aquí. */
    private fun draft(key: String) = runBlocking { dao.document("draft.$key") }?.let { AppJson.decodeFromString<Draft>(it.data) }

    /** Lo último que se ha enviado al guardar. */
    private fun sent() = AppJson.decodeFromString<RecipeBody>(bodies.last { "\"title\"" in it })

    private fun parsed(vararg lines: String, servings: Int? = null) = json(
        """{"data":{"servings":$servings,"notes":[],"ingredients":[${lines.joinToString {
            """{"section":null,"text":"$it","quantity":2,"unit_id":"g","ingredient_id":null}"""
        }}]}}"""
    )

    private fun save() = compose.onNodeWithText("Guardar").performClick()

    private fun edit() {
        openRecipe2()
        compose.onNodeWithContentDescription("Editar").performClick()
        waitFor("Editar receta")
        waitForNode { fieldWith("Receta 2").assertExists() }
    }

    @Test
    fun `una receta nueva se escribe, se guarda y se abre`() {
        writes = {
            when {
                it.path == "ingredients/parse" -> parsed("2 g de sal")
                it.method == "POST" && it.path == "recipes" -> recipeAnswer(created(it), 201)
                else -> null
            }
        }
        open()
        waitFor("Receta 1")
        compose.onNodeWithContentDescription("Añadir receta").performClick()
        waitForNode { compose.onNode(field and isFocused()).assertExists() }
        // Sin título no se puede, y se dice dónde
        save()
        waitFor("Ponle un título a la receta.")
        assertTrue(requests.none { it.startsWith("POST recipes") })
        compose.onNode(field and isFocused()).performTextInput("Pan")
        waitUntilGone("Ponle un título a la receta.")

        tab("Ingredientes").performClick()
        fieldWith("200 g de harina").performTextInput("Para la masa:")
        fieldWith("Para la masa:").performImeAction()
        // El grupo, y debajo una línea en la que seguir
        waitForNode { compose.onNode(field and isFocused() and hasText("200 g de harina")).assertExists() }
        compose.onNode(field and isFocused()).performTextInput("2 g de sal")
        tab("Preparación").performClick()
        waitForRequest { it == "POST ingredients/parse" }
        fieldWith("Mezclar la harina con los huevos.").performTextInput("1. Mezclar.\n2. Hornear.")
        waitForNode { fieldWith("Hornear.").assertExists() }
        save()
        waitFor("Receta guardada")
        waitFor("200 g de harina")

        val body = sent()
        assertEquals("Pan", body.title)
        assertEquals(listOf("Para la masa" to "2 g de sal"), body.ingredients.map { it.section to it.text })
        assertEquals(2.0, body.ingredients.single().quantity)
        assertEquals(listOf("Mezclar.", "Hornear."), body.steps.map { it.text })
        assertNotNull(body.id)
        waitForNode { assertNull(draft("new")) }
    }

    @Test
    @Config(qualifiers = "es-w1480dp-h924dp")
    fun `en una tableta se ve todo a la vez y Ctrl + S guarda`() {
        writes = { if (it.method == "PATCH" && it.path == "recipes/recipe-2") recipeAnswer(2, version = 2) else null }
        edit()
        for (text in listOf("Receta 2", "200 g de harina", "Mezclar todo.")) fieldWith(text).assertIsDisplayed()
        fieldWith("Mezclar todo.").performTextReplacement("Mezclar bien.")
        shortcuts.tryEmit(Shortcut.Save)
        waitFor("Cambios guardados")
        waitUntilGone("Editar receta")
        val body = sent()
        assertEquals(1, body.version)
        assertEquals(listOf("s1" to "Mezclar bien.", "s2" to "Hornear media hora."), body.steps.map { it.id to it.text })
        assertEquals(listOf("Horno"), body.tags)
        compose.onNodeWithText("4 recetas").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "es-w800dp-h1280dp")
    fun `las filas se mueven con el teclado, con el menú y arrastrando`() {
        edit()
        fun steps() = listOf("Mezclar todo.", "Hornear media hora.").sortedBy { fieldWith(it).fetchSemanticsNode().boundsInRoot.top }
        fieldWith("Mezclar todo.").performClick().performKeyInput { withKeyDown(Key.AltLeft) { pressKey(Key.DirectionDown) } }
        compose.waitUntil(WAIT_MS) { steps().first() == "Hornear media hora." }
        compose.onNodeWithContentDescription("Opciones de «Mezclar todo.»").performClick()
        compose.onNodeWithText("Subir").performClick()
        compose.waitUntil(WAIT_MS) { steps().first() == "Mezclar todo." }
        compose.onNodeWithContentDescription("Mover «Mezclar todo.»").performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 12.dp.toPx())) }
            up()
        }
        compose.waitUntil(WAIT_MS) { steps().first() == "Hornear media hora." }
    }

    @Test
    fun `Retroceso en una fila vacía la quita y sigue al final de la anterior`() {
        edit()
        tab("Preparación").performClick()
        // Con el botón, para que la fila de antes no se haya tocado nunca
        compose.onNodeWithText("Paso").performClick()
        waitForNode { compose.onNodeWithContentDescription("Mover «Paso 3»").assertExists() }
        waitForNode { compose.onNode(field and isFocused()).assertExists() }
        compose.onNode(field and isFocused()).performKeyInput { pressKey(Key.Backspace) }
        waitForNode { compose.onNodeWithContentDescription("Mover «Paso 3»").assertDoesNotExist() }
        waitForNode { fieldWith("Hornear media hora.").assertIsFocused() }
        compose.onNode(field and isFocused()).performKeyInput { pressKey(Key.Backspace) }
        waitForNode { fieldWith("Hornear media hora").assertExists() }
    }

    @Test
    fun `cada error se ve en su fila y desaparece al corregirla`() {
        writes = { if (it.method == "PATCH") invalid("steps.1.text" to "El paso es demasiado largo.") else null }
        edit()
        save()
        waitFor("El paso es demasiado largo.")
        // Estaba en otra pestaña
        tab("Preparación").assertExists()
        fieldWith("Hornear media hora.").performTextReplacement("Hornear.")
        waitUntilGone("El paso es demasiado largo.")
    }

    @Test
    fun `si alguien la ha cambiado se pregunta antes de guardar encima`() {
        writes = {
            when {
                it.method != "PATCH" -> null
                "\"version\":5" in it.body?.utf8().orEmpty() -> recipeAnswer(2, version = 6)
                else -> problem(409, "conflict", "La receta ha cambiado.")
            }
        }
        edit()
        fieldWith("Receta 2").performTextReplacement("Otra")
        writes =
            writes.let { before ->
                {
                    if (it.method == "GET" &&
                        it.path == "recipes/recipe-2"
                    ) {
                        recipeAnswer(2, version = 5)
                    } else {
                        before(it)
                    }
                }
            }
        save()
        waitFor("La receta ha cambiado mientras la editabas")
        compose.onNodeWithText("Guardar los míos").performClick()
        waitFor("Cambios guardados")
        assertEquals("Otra" to 5, sent().run { title to version })
    }

    @Test
    fun `sin conexión se guarda en el dispositivo y se envía después, con lo escrito entendido`() {
        writes = {
            when {
                it.path == "ingredients/parse" -> parsed("x")
                it.method == "PATCH" -> recipeAnswer(titled("Otra", version = 2))
                else -> null
            }
        }
        edit()
        isDown = true
        fieldWith("Receta 2").performTextReplacement("Otra")
        tab("Ingredientes").performClick()
        fieldWith("200 g de harina").performTextReplacement("2 g de sal")
        save()
        waitFor("Guardada. Se enviará en cuanto haya conexión.")
        waitFor("Los cambios de esta receta se enviarán en cuanto haya conexión.")
        waitFor("Otra")
        compose.onNodeWithText("2 g de sal").assertExists()
        isDown = false
        graph.scope.launch { graph.sync.run() }
        waitUntilGone("Los cambios de esta receta se enviarán en cuanto haya conexión.")
        assertEquals("Otra" to 1, sent().run { title to version })
        assertEquals(listOf("2 g de sal", 2.0, "g"), sent().ingredients.first().run { listOf(text, quantity, unitId) })
        assertTrue(requests.count { it.startsWith("PATCH") } == 1)
    }

    /** Se guarda sin conexión con el título «Otra», y al enviarla el servidor contesta [answer]. */
    private fun saveOffline(answer: MockResponse) {
        edit()
        isDown = true
        fieldWith("Receta 2").performTextReplacement("Otra")
        save()
        waitFor("Los cambios de esta receta se enviarán en cuanto haya conexión.")
        writes = {
            when {
                it.method == "PATCH" -> answer
                it.method == "POST" && it.path == "recipes" -> recipeAnswer(created(it), 201)
                it.path == "recipes/recipe-2" -> recipeAnswer(titled("La suya", version = 5))
                else -> null
            }
        }
        recipes = { changes(listOf(whole(1), titled("La suya", version = 5), whole(3), whole(4))) }
        isDown = false
        graph.scope.launch { graph.sync.run() }
        waitFor("Lo que escribiste en esta receta no se ha guardado.")
        compose.onNodeWithText("Decidir").performClick()
    }

    /** La receta que se manda crear, con el identificador que ha elegido la aplicación. */
    private fun created(request: RecordedRequest) = whole(3).run {
        val body = AppJson.decodeFromString<RecipeBody>(request.body!!.utf8())
        copy(summary = summary.copy(id = body.id!!, title = body.title))
    }

    private fun titled(title: String, version: Int) = whole(2, version).run { copy(summary = summary.copy(title = title)) }

    @Test
    fun `si otra persona la cambió mientras tanto, se elige con cuál quedarse`() {
        saveOffline(problem(409, "conflict", "Ha cambiado."))
        waitFor("Alguien ha cambiado esta receta")
        compose.onNodeWithText("Decidir más tarde").performClick()
        waitUntilGone("Alguien ha cambiado esta receta")
        compose.onNodeWithText("Otra").assertExists()
        compose.onNodeWithText("Decidir").performClick()
        compose.onNodeWithText("Quedarme con las dos").performClick()
        waitForRequest { it == "POST recipes" }
        assertEquals("Otra (la mía)" to null, sent().run { title to version })
        // Se abre la copia
        waitFor("Otra (la mía)")
        waitUntilGone("Lo que escribiste en esta receta no se ha guardado.")
        compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("5 recetas")
        waitFor("La suya")
    }

    @Test
    fun `si el servidor no la quiere, se puede volver a escribir`() {
        saveOffline(invalid("title" to "Ya hay otra."))
        waitFor("El servidor no ha aceptado «Otra»: Ya hay otra.")
        compose.onNodeWithText("Editar").performClick()
        waitFor("Editar receta")
        waitForNode { fieldWith("Otra").assertExists() }
        fieldWith("Otra").performTextReplacement("Otra más")
        writes = { if (it.method == "PATCH") recipeAnswer(titled("Otra más", version = 2)) else null }
        save()
        waitFor("Cambios guardados")
        assertEquals("Otra más" to 1, sent().run { title to version })
        waitUntilGone("Lo que escribiste en esta receta no se ha guardado.")
    }

    @Test
    fun `si no se guarda, lo escrito se queda y se avisa al salir`() {
        writes = { if (it.method == "PATCH") problem(500, "server_error", "El servidor está cansado.") else null }
        edit()
        fieldWith("Receta 2").performTextReplacement("Otra")
        // El borrador espera a que se deje de escribir, y ese reloj no corre solo
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        compose.waitUntil(WAIT_MS) { draft("recipe-2")?.form?.title == "Otra" }
        compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("¿Salir sin guardar?")
        compose.onNodeWithText("Cancelar").performClick()
        fieldWith("Otra").assertExists()
        compose.onNodeWithContentDescription("Volver").performClick()
        compose.onNodeWithText("Salir sin guardar").performClick()
        waitUntilGone("Editar receta")
        waitForNode { assertNull(draft("recipe-2")) }
    }

    @Test
    fun `lo que se dejó a medias se recupera y se puede descartar`() {
        open()
        waitFor("Receta 1")
        val left = Draft("id", null, RecipeForm("A medias", ingredients = listOf(LineRow("sal"))))
        runBlocking { dao.saveDocument(DocumentRow("draft.new", AppJson.encodeToString(left), null)) }
        compose.onNodeWithContentDescription("Añadir receta").performClick()
        waitFor("Hemos recuperado lo que dejaste a medias.")
        fieldWith("A medias").assertExists()
        compose.onNodeWithText("Descartarlo").performClick()
        waitUntilGone("A medias")
        waitForNode { assertNull(draft("new")) }
    }

    @Test
    fun `una copia es otra receta con lo mismo`() {
        writes = { if (it.method == "POST" && it.path == "recipes") recipeAnswer(4, status = 201) else null }
        openRecipe2()
        compose.onNodeWithContentDescription("Más opciones").performClick()
        compose.onNodeWithText("Duplicar").performClick()
        waitFor("Duplicar receta")
        waitForNode { fieldWith("Copia de Receta 2").assertExists() }
        save()
        waitFor("Receta guardada")
        assertTrue(sent().run { version == null && id != "recipe-2" && ingredients.none { it.id in listOf("i1", "i2", "i3") } })
    }

    @Test
    fun `una receta se borra con confirmación y se recupera`() {
        writes = {
            when ("${it.method} ${it.path}") {
                "DELETE recipes/recipe-2" -> json("", 204)
                "POST recipes/recipe-2/restore" -> recipeAnswer(2)
                else -> null
            }
        }
        openRecipe2()
        compose.onNodeWithContentDescription("Más opciones").performClick()
        compose.onNodeWithText("Eliminar").performClick()
        waitFor("¿Eliminar «Receta 2»?")
        recipes = { changes(emptyList(), deleted = listOf("recipe-2")) }
        compose.onNodeWithText("Eliminar").performClick()
        waitFor("«Receta 2» se ha eliminado")
        waitFor("3 recetas")
        recipes = { changes(1..4) }
        compose.onNodeWithText("Deshacer").performClick()
        waitForRequest { it == "POST recipes/recipe-2/restore" }
        waitFor("200 g de harina")
    }

    @Test
    fun `lo que se entiende de una línea se corrige sin tocar el texto`() {
        writes = {
            when {
                it.path == "units" -> json("""{"data":[{"id":"g","name":"gramo","plural":"gramos","symbol":"g","base_factor":1}]}""")
                it.path == "ingredients" && it.method == "GET" -> json("""{"data":[{"id":"h","name":"Harina"}]}""")
                it.path == "ingredients" -> json("""{"data":{"id":"e","name":"Espelta"}}""", 201)
                it.method == "PATCH" -> recipeAnswer(2, version = 2)
                else -> null
            }
        }
        edit()
        tab("Ingredientes").performClick()
        compose.onNodeWithContentDescription("Opciones de «200 g de harina»").performClick()
        compose.onNodeWithText("Cantidad, unidad e ingrediente").performClick()
        fieldWith("Cantidad").performTextReplacement("1/2")
        fieldWith("Ingrediente").performTextReplacement("espelta")
        compose.onNodeWithText("Añadir «espelta»").performClick()
        compose.onNodeWithText("Listo").performClick()
        waitUntilGone("Listo")
        waitFor("½ · Espelta")
        save()
        waitFor("Cambios guardados")
        assertEquals(listOf("200 g de harina", 0.5, "e"), sent().ingredients.first().run { listOf(text, quantity, ingredientId) })
    }

    @Test
    fun `una lista pegada rellena los ingredientes y las raciones`() {
        writes = {
            when (it.path) {
                "ingredients/parse" -> parsed("2 huevos", "1 pizca de sal", servings = 6)
                else -> null
            }
        }
        open()
        waitFor("Receta 1")
        compose.onNodeWithContentDescription("Añadir receta").performClick()
        waitFor("Nueva receta")
        tab("Ingredientes").performClick()
        compose.onNodeWithText("Pegar una lista").performClick()
        fieldWith("Lista de ingredientes").performTextReplacement("Para 6:\n2 huevos\n1 pizca de sal")
        compose.onNodeWithText("Añadir").performClick()
        waitUntilGone("Añadir")
        waitForNode { fieldWith("1 pizca de sal").assertExists() }
        // La línea en blanco del principio ha dejado su sitio
        compose.onNodeWithContentDescription("Mover «Ingrediente 1»").assertDoesNotExist()
        tab("Datos").performClick()
        fieldWith("6").assertExists()
    }

    @Test
    fun `de quién es se añade sin salir, y si no se puede se dice allí`() {
        var answer = problem(422, "validation_failed", "Esa ya está.")
        writes = { if (it.method == "POST" && it.path == "sources") answer else null }
        edit()
        fieldWith("De quién o de dónde es").performTextReplacement("https://www.example.com/pan")
        compose.onNodeWithText("Añadir «https://www.example.com/pan»").performClick()
        waitForNode { fieldWith("example.com").assertExists() }
        compose.onNodeWithText("Añadir").performClick()
        waitFor("Esa ya está.")
        answer = json("""{"data":{"id":"s9","name":"example.com","type":"web"}}""", 201)
        compose.onNodeWithText("Añadir").performClick()
        waitUntilGone("Añadir")
        waitForNode { fieldWith("example.com").assertExists() }
        assertTrue(bodies.last(), """"type":"web","name":"example.com","url":"https://www.example.com/pan"""" in bodies.last())
    }
}
