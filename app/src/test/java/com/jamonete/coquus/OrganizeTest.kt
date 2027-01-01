package com.jamonete.coquus

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTextExactly
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.Envelope
import com.jamonete.coquus.core.Tag
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Ver las recetas de una etiqueta, y organizar las categorías y las etiquetas. */
class OrganizeTest : AppHarness() {
    private val categories = CopyOnWriteArrayList(
        listOf(
            Category("c1", "Postres", "postres", "dessert", 1),
            Category("c2", "Carnes", "carnes", "meat", 2),
            Category("c3", "Bebidas", "bebidas", "drink", 3)
        )
    )
    private val tags = CopyOnWriteArrayList(listOf(Tag("Horno", "t1"), Tag("Rápida", "t2")))

    @Volatile
    private var isAdmin = true

    @Before
    fun remember() {
        writes = ::answer
    }

    /** Un servidor que se acuerda de los catálogos. */
    private fun answer(request: RecordedRequest): MockResponse? {
        val path = request.url.encodedPath.removePrefix("/api/v1/").split('/')
        if (path == listOf("me")) return json("""{"data":{"id":"u1","name":"Ana","email":"ana@example.com","is_admin":$isAdmin}}""")
        if (path[0] !in listOf("categories", "tags")) return null
        val isTag = path[0] == "tags"
        val id = path.getOrNull(1)
        if (request.method == "GET") {
            return json(
                AppJson.encodeToString(Envelope(categories.toList())).takeUnless { isTag }
                    ?: AppJson.encodeToString(Envelope(tags.toList()))
            )
        }
        if (request.method == "DELETE") {
            if (isTag) tags.removeIf { it.id == id } else categories.removeIf { it.id == id }
            return MockResponse(204)
        }
        val body = AppJson.parseToJsonElement(request.body?.utf8().orEmpty()).jsonObject
        val name = body["name"]?.jsonPrimitive?.content
        if (name == "Repetida") return invalid("name" to "Ya hay una con ese nombre.")
        return if (isTag) save(id, checkNotNull(name)) else save(id, name, body)
    }

    private fun save(id: String?, name: String): MockResponse {
        val tag = Tag(name, id ?: "nueva")
        tags.removeIf { it.id == id }
        tags += tag
        return json(AppJson.encodeToString(Envelope(tag)))
    }

    private fun save(id: String?, name: String?, body: JsonObject): MockResponse {
        val before = categories.find { it.id == id } ?: Category("nueva", "", "nueva")
        val category = before.copy(
            name = name ?: before.name,
            icon = if ("icon" in body) body.getValue("icon").jsonPrimitive.contentOrNull else before.icon,
            position = body["position"]?.jsonPrimitive?.int ?: before.position
        )
        categories.removeIf { it.id == id }
        categories += category
        return json(AppJson.encodeToString(Envelope(category)))
    }

    private fun sent(method: String) = requests.filter { it.startsWith(method) && "recipes" !in it }

    private fun openOrganize() {
        open()
        waitFor("Receta 1")
        tab("Cuenta").performClick()
        waitFor("Organizar el recetario")
        compose.onNodeWithText("Organizar el recetario").performClick()
        waitFor("Bebidas")
    }

    private fun option(name: String, option: String) {
        compose.onNodeWithContentDescription("Opciones de «$name»").performClick()
        compose.onNodeWithText(option).performClick()
    }

    private fun namesFromTop() = listOf("Postres", "Carnes", "Bebidas").sortedBy { top(it) }

    @Test
    fun `del inicio y de una receta se va a las de una etiqueta`() {
        open()
        waitFor("Receta 1")
        compose.onNode(hasTextExactly("Horno") and hasClickAction()).performClick()
        waitFor("4 recetas")
        compose.onNodeWithText("Receta 2").performClick()
        waitFor("200 g de harina")
        // Ya se venía de ahí: se vuelve al mismo listado
        compose.onNode(hasTextExactly("Horno") and hasClickAction()).performScrollTo()
        compose.onNode(hasTextExactly("Horno") and hasClickAction()).performClick()
        waitFor("4 recetas")
        compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("Últimas recetas")
    }

    @Test
    fun `en un móvil se filtra por etiqueta desde la hoja`() {
        recipes = { changes(listOf(whole(1), whole(2).run { copy(detail = detail.copy(tags = listOf(Tag("Rápida")))) })) }
        open()
        waitFor("Receta 1")
        tab("Recetas").performClick()
        waitFor("2 recetas")
        compose.onNodeWithContentDescription("Filtrar y ordenar").performClick()
        compose.onNode(hasTextExactly("Rápida") and isSelectable()).performScrollTo().performClick()
        waitFor("1 receta")
        compose.onNodeWithText("Quitar los filtros").performScrollTo().performClick()
        waitFor("2 recetas")
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp")
    fun `en una tableta se filtra por etiqueta desde su menú, junto con la categoría`() {
        recipes = { changes(listOf(whole(1), whole(3).run { copy(detail = detail.copy(tags = listOf(Tag("Rápida")))) })) }
        open()
        waitFor("Receta 1")
        tab("Recetas").performClick()
        waitFor("2 recetas")
        compose.onNodeWithText("Etiquetas").performClick()
        compose.onNodeWithText("Rápida").performClick()
        waitFor("1 receta")
        card("Receta 3").assertIsDisplayed()
        compose.onNode(hasTextExactly("Postres") and isSelectable()).performClick()
        waitFor("Prueba a quitar algún filtro.")
    }

    @Test
    fun `quien administra llega a los usuarios desde Cuenta`() {
        open()
        waitFor("Receta 1")
        tab("Cuenta").performClick()
        waitFor("Gestionar los usuarios")
        compose.onNodeWithText("Gestionar los usuarios").performScrollTo().performClick()
        val intent = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals("/cuenta/usuarios", intent.data?.path)
    }

    @Test
    fun `quien no administra no ve cómo organizar`() {
        isAdmin = false
        open()
        waitFor("Receta 1")
        tab("Cuenta").performClick()
        waitFor("ana@example.com")
        waitForRequest { it == "GET me" }
        compose.onNodeWithText("Organizar el recetario").assertDoesNotExist()
        compose.onNodeWithText("Gestionar los usuarios").assertDoesNotExist()
    }

    @Test
    fun `se añade una categoría con su icono, y lo que no vale se dice sin perder lo escrito`() {
        openOrganize()
        compose.onNodeWithContentDescription("Nueva categoría").performClick()
        compose.onNodeWithText("Añadir").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("Repetida")
        compose.onNodeWithContentDescription("Salsas").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Salsas").assertIsOn()
        compose.onNodeWithText("Añadir").performClick()
        waitFor("Ya hay una con ese nombre.")
        compose.onNode(hasSetTextAction()).performTextReplacement("Mojos")
        compose.onNodeWithText("Añadir").performClick()
        waitUntilGone("Añadir")
        waitFor("Mojos")
        assertEquals("""{"name":"Mojos","icon":"sauce","position":4}""", bodies.last { "Mojos" in it })
    }

    @Test
    fun `se cambia y se elimina una categoría, diciendo a cuántas recetas afecta`() {
        openOrganize()
        compose.onNode(hasText("Postres") and hasClickAction()).performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Dulces")
        compose.onNodeWithText("Guardar").performClick()
        waitUntilGone("Guardar")
        waitFor("Dulces")
        assertEquals("""{"name":"Dulces","icon":"dessert"}""", bodies.last { "Dulces" in it })
        option("Carnes", "Eliminar")
        compose.onNodeWithText("2 recetas se quedarán sin categoría.").assertIsDisplayed()
        compose.onNodeWithText("Eliminar").performClick()
        waitUntilGone("Carnes")
        assertEquals(listOf("DELETE categories/c2"), sent("DELETE"))
    }

    @Test
    fun `las categorías se ordenan desde el menú, con el teclado y arrastrando`() {
        openOrganize()
        option("Bebidas", "Subir")
        waitForNode { assertEquals(listOf("Postres", "Bebidas", "Carnes"), namesFromTop()) }
        waitForNode { assertEquals(2, sent("PATCH").size) }
        val handle = compose.onNodeWithContentDescription("Mover «Postres»")
        handle.performSemanticsAction(SemanticsActions.RequestFocus)
        handle.performKeyInput { pressKey(Key.DirectionDown) }
        waitForNode { assertEquals(listOf("Bebidas", "Postres", "Carnes"), namesFromTop()) }
        waitForNode { assertEquals(4, sent("PATCH").size) }
        handle.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, height * .2f)) }
            up()
        }
        waitForNode { assertEquals(listOf("Bebidas", "Carnes", "Postres"), namesFromTop()) }
        waitForNode { assertEquals(6, sent("PATCH").size) }
        assertEquals(listOf("Bebidas", "Carnes", "Postres"), categories.sortedBy { it.position }.map { it.name })
    }

    @Test
    fun `sin conexión no se cambia nada, y se dice`() {
        openOrganize()
        isDown = true
        option("Bebidas", "Subir")
        waitFor("No se puede llegar al servidor. Comprueba la conexión y vuelve a intentarlo.")
        waitForNode { assertEquals(listOf("Postres", "Carnes", "Bebidas"), namesFromTop()) }
    }

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp")
    fun `en una tableta se añade, se cambia y se elimina una etiqueta`() {
        openOrganize()
        tab("Etiquetas").performClick()
        waitFor("Rápida")
        compose.onNode(hasText("Horno") and hasText("4 recetas")).assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Subir").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("Nueva etiqueta").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement(" Navidad ")
        compose.onNodeWithText("Añadir").performClick()
        waitFor("Navidad")
        option("Rápida", "Cambiar")
        compose.onNode(hasSetTextAction()).performTextReplacement("Exprés")
        compose.onNodeWithText("Guardar").performClick()
        waitUntilGone("Guardar")
        waitFor("Exprés")
        option("Exprés", "Eliminar")
        compose.onNodeWithText("No la tiene ninguna receta.").assertIsDisplayed()
        compose.onNodeWithText("Eliminar").performClick()
        waitUntilGone("Exprés")
        assertEquals(listOf("POST tags", "PATCH tags/t2", "DELETE tags/t2"), requests.filter { "tags" in it && !it.startsWith("GET") })
        assertTrue("""{"name":"Navidad"}""" in bodies)
    }
}
