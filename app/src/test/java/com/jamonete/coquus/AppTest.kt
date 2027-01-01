package com.jamonete.coquus

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTextExactly
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jamonete.coquus.core.Author
import com.jamonete.coquus.core.RecipeQuery
import com.jamonete.coquus.ui.CookRoute
import com.jamonete.coquus.ui.Shortcut
import com.jamonete.coquus.ui.recipes.today
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** La aplicación con la sesión abierta, contra una API de mentira. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-w411dp-h891dp")
class AppTest : AppHarness() {
    @Test
    fun `del inicio a una receta y vuelta`() {
        open()
        waitFor("Receta 1")
        compose.onNode(hasTextExactly("Postres")).assertIsDisplayed()
        compose.onNodeWithText("Receta 1").performClick()
        waitFor("200 g de harina")
        compose.onNodeWithText("Para la masa").assertIsDisplayed()
        compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("Últimas recetas")
    }

    @Test
    fun `una receta que sale dos veces en Inicio se abre desde las dos tarjetas`() {
        open()
        waitFor("Receta 1")
        compose.onAllNodesWithContentDescription("Favorita").onFirst().performClick()
        val cards = compose.onAllNodes(hasText("Receta 4") and hasClickAction())
        compose.waitUntil(WAIT_MS) { cards.fetchSemanticsNodes().size == 2 }
        repeat(2) {
            cards[it].performClick()
            waitFor("200 g de harina")
            compose.onNodeWithContentDescription("Volver").performClick()
            waitUntilGone("200 g de harina")
            cards.assertCountEquals(2)
        }
    }

    @Test
    fun `cada sección de la barra conserva lo que tenía abierto`() {
        open()
        waitFor("Receta 1")
        tab("Recetas").performClick()
        waitFor("4 recetas")
        compose.onNodeWithText("Receta 2").performClick()
        waitFor("200 g de harina")
        tab("Cuenta").performClick()
        waitFor("ana@example.com")
        tab("Cuenta").assertIsSelected()
        tab("Recetas").performClick()
        waitFor("200 g de harina")
        // Otra vez en la misma sección: vuelve a su principio
        tab("Recetas").performClick()
        waitFor("4 recetas")
    }

    @Test
    fun `se busca en lo que hay en el dispositivo`() {
        open()
        waitFor("Receta 1")
        compose.onNodeWithText("Buscar recetas").performClick()
        val field = compose.onNode(hasSetTextAction())
        "receta 4".forEach { field.performTextInput("$it") }
        waitFor("1 receta")
        compose.onNodeWithContentDescription("Borrar la búsqueda").performClick()
        field.performTextInput("nada")
        waitFor("No hay ninguna receta así")
        assertTrue(requests.none { "q=" in it })
    }

    @Test
    fun `lo que se ha buscado se recuerda hasta que se olvida`() {
        open()
        waitFor("Receta 1")
        compose.onNodeWithText("Buscar recetas").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("receta 4")
        waitFor("1 receta")
        compose.onNodeWithText("Receta 4").performClick()
        waitFor("200 g de harina")
        compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("1 receta")
        compose.onNodeWithContentDescription("Borrar la búsqueda").performClick()
        waitFor("Búsquedas recientes")
        compose.onNodeWithText("receta 4").performClick()
        waitFor("1 receta")
        compose.onNodeWithContentDescription("Borrar la búsqueda").performClick()
        waitFor("Búsquedas recientes")
        compose.onNodeWithText("Olvidar").performClick()
        waitFor("Busca por plato, por ingrediente o por cualquier palabra de la receta.")
    }

    @Test
    fun `marcar una favorita la apunta en el servidor`() {
        open()
        waitFor("Receta 1")
        compose.onAllNodesWithContentDescription("Favorita").onFirst().performClick()
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(isOn()).fetchSemanticsNodes().size == 2 }
        // En las últimas y, ya, entre las favoritas. La primera es la última que se añadió
        waitForRequest { it == "PATCH recipes/recipe-4/personal" }
    }

    @Test
    fun `lo que contesta la página de una wifi es estar sin conexión, no un cierre`() {
        recipes = { json("<html>Entra en la wifi del hotel</html>") }
        open()
        waitFor("Sin conexión")
        recipes = { changes(1..4) }
        compose.onNodeWithText("Reintentar").performClick()
        waitFor("Receta 1")
        recipes = { json("<html>Entra en la wifi del hotel</html>") }
        graph.scope.launch { graph.sync.run() }
        waitFor("Sin conexión. Ves lo que hay guardado en este dispositivo.")
    }

    @Test
    fun `sin favoritas se explica cómo tenerlas`() {
        open()
        waitFor("Receta 1")
        tab("Favoritas").performClick()
        waitFor("Aún no tienes favoritas")
    }

    @Test
    fun `si el servidor falla se dice y se puede reintentar`() {
        recipes = { problem(500, "server_error", "El servidor está cansado.") }
        open()
        waitFor("El servidor está cansado.")
        tab("Recetas").performClick()
        waitFor("El servidor está cansado.")
        recipes = { changes(1..4) }
        compose.onNodeWithText("Reintentar").performClick()
        waitFor("4 recetas")
        waitUntilGone("El servidor está cansado.")
    }

    @Test
    fun `en un móvil la barra va abajo`() {
        open()
        waitFor("Receta 1")
        assertTrue(top("Cuenta") > 800.dp)
    }

    @Test
    @Config(qualifiers = "es-w1480dp-h924dp")
    fun `en una tableta la barra va a un lado y caben más recetas por fila`() {
        open()
        waitFor("Receta 1")
        assertTrue(top("Cuenta") < 500.dp)
        val rows = (1..4).map { top("Receta $it") }.distinct()
        assertEquals(1, rows.size)
    }

    @Test
    @Config(qualifiers = "es-w1480dp-h924dp")
    fun `en una tableta la receta se abre al lado del listado, que la marca`() {
        openRecipe2()
        compose.onNodeWithText("4 recetas").assertIsDisplayed()
        card("Receta 2").assertIsSelected()
        card("Receta 3").assertIsNotSelected().performClick()
        waitForNode { card("Receta 3").assertIsSelected() }
        compose.onNodeWithContentDescription("Cerrar la receta").performClick()
        waitUntilGone("200 g de harina")
        compose.onNodeWithText("4 recetas").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "es-w800dp-h1280dp")
    fun `de pie, en la tableta pequeña, la receta ocupa todo y va en columnas`() {
        openRecipe2()
        waitUntilGone("4 recetas")
        val ingredients = compose.onNodeWithText("Ingredientes").fetchSemanticsNode().boundsInRoot
        val steps = compose.onNodeWithText("Preparación").fetchSemanticsNode().boundsInRoot
        assertEquals(ingredients.top, steps.top, 1f)
        assertTrue(ingredients.right < steps.left)
    }

    @Test
    @Config(qualifiers = "es-w800dp-h1280dp")
    fun `de pie, en una tableta, el modo cocina pone los ingredientes arriba y a todo lo ancho`() {
        openRecipe2()
        compose.onNodeWithText("Cocinar", useUnmergedTree = true).performClick()
        waitFor("Paso 1 de 2")
        val ingredient = compose.onNodeWithText("200 g de harina").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val step = compose.onNodeWithText("Mezclar todo.").fetchSemanticsNode().boundsInRoot
        assertTrue(ingredient.bottom < step.top)
        compose.onNodeWithText("Ingredientes").assertIsDisplayed().assertHasNoClickAction()
    }

    @Test
    @Config(qualifiers = "es-w1480dp-h924dp")
    fun `tumbada, el modo cocina los pone a un lado`() {
        openRecipe2()
        compose.onNodeWithText("Cocinar", useUnmergedTree = true).performClick()
        waitFor("Paso 1 de 2")
        val ingredient = compose.onNodeWithText("200 g de harina").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val step = compose.onNodeWithText("Mezclar todo.").fetchSemanticsNode().boundsInRoot
        assertTrue(ingredient.right < step.left)
    }

    @Test
    @Config(qualifiers = "es-w1480dp-h1480dp")
    fun `al cambiar de tamaño y al recrearse sigue abierto lo que había`() {
        var size by mutableStateOf(PHONE)
        val restoration = StateRestorationTester(compose)
        open(restoration::setContent) { content ->
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Box(Modifier.size(size)) { content() } }
        }
        waitFor("Receta 1")
        tab("Recetas").performClick()
        waitFor("4 recetas")
        compose.onNodeWithContentDescription("Filtrar y ordenar").performClick()
        compose.onNodeWithText("Mejor valoradas").performClick()
        compose.onNodeWithText("Listo").performClick()
        waitUntilGone("Listo")
        compose.onNodeWithText("Receta 2").performClick()
        waitFor("200 g de harina")
        waitUntilGone("4 recetas")

        size = TABLET
        waitFor("4 recetas")
        card("Receta 2").assertIsSelected()
        compose.onNodeWithContentDescription("Ordenar por: Mejor valoradas").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()
        waitFor("200 g de harina")
        card("Receta 2").assertIsSelected()
        compose.onNodeWithContentDescription("Ordenar por: Mejor valoradas").assertIsDisplayed()

        size = PHONE
        waitUntilGone("4 recetas")
        compose.onNodeWithText("200 g de harina").assertIsDisplayed()
        compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("4 recetas")
    }

    @Test
    fun `en un móvil los filtros van en una hoja`() {
        open()
        waitFor("Receta 1")
        tab("Recetas").performClick()
        waitFor("4 recetas")
        compose.onNodeWithContentDescription("Filtrar y ordenar").performClick()
        compose.onNode(hasTextExactly("Postres") and isSelectable()).performClick().assertIsSelected()
        waitFor("2 recetas")
        compose.onNodeWithText("Quitar los filtros").performClick()
        waitFor("4 recetas")
    }

    @Test
    @Config(qualifiers = "es-w800dp-h1280dp")
    fun `en una tableta los filtros están a la vista`() {
        open()
        waitFor("Receta 1")
        tab("Recetas").performClick()
        waitFor("4 recetas")
        compose.onNode(hasTextExactly("Bebidas") and isSelectable()).performClick()
        waitFor("No hay ninguna receta así")
        compose.onNodeWithText("Prueba con otra categoría o quita el filtro.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ordenar por: Título").performClick()
        compose.onNodeWithText("Últimas añadidas").performClick()
        compose.onNode(hasTextExactly("Carnes") and isSelectable()).performClick()
        waitFor("2 recetas")
        fun left(title: String) = card(title).fetchSemanticsNode().boundsInRoot.left
        waitForNode { assertTrue(left("Receta 4") < left("Receta 3")) }
    }

    @Test
    fun `el modo cocina va paso a paso y al terminar vuelve a la receta`() {
        openRecipe2()
        compose.onNodeWithContentDescription("Cocinar").performClick()
        waitFor("Paso 1 de 2")
        assertTrue(view.keepScreenOn)
        // Ocupa toda la pantalla
        tab("Recetas").assertDoesNotExist()
        compose.onNodeWithText("Ingredientes").performClick()
        waitFor("200 g de harina")
        compose.onNode(isDialog()).assertExists()
        compose.onNodeWithText("Mezclar todo.").assertExists()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
        waitUntilGone("200 g de harina")
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).performTouchInput { swipeLeft() }
        compose.onNodeWithText("Hornear media hora.").assertIsDisplayed()
        compose.onNodeWithText("Anterior").performClick()
        compose.onNodeWithText("Mezclar todo.").assertIsDisplayed()
        compose.onNodeWithText("Siguiente").performClick()
        compose.onNodeWithText("Terminar").performClick()
        waitFor("Preparación")
        tab("Recetas").assertIsSelected()
        compose.waitForIdle()
        assertFalse(view.keepScreenOn)
        // Es cuando se acuerda uno de apuntarlo
        waitFor("¡Que aproveche! ¿Apuntar que la has cocinado hoy?")
        compose.onNodeWithText("Apuntar").performClick()
        waitForNode { compose.onNodeWithText("Cocinada hoy").assertIsSelected() }
        waitForRequest { it == "POST recipes/recipe-2/cooked" }
    }

    @Test
    fun `se valora, se apunta el día y se escriben notas, también sin conexión`() = annotates()

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp")
    fun `en una tableta se apunta igual, con el listado al lado`() = annotates()

    private fun annotates() {
        open()
        waitFor("Receta 1")
        tab("Recetas").performClick()
        waitFor("4 recetas")
        isDown = true
        compose.onNodeWithText("Receta 2").performClick()
        waitFor("200 g de harina")
        compose.onNodeWithContentDescription("Quitar la valoración").assertDoesNotExist()
        compose.onNodeWithContentDescription("4 estrellas").performClick()
        waitForNode { compose.onNodeWithContentDescription("4 estrellas").assertIsSelected() }
        compose.onNodeWithContentDescription("3 estrellas").assertIsNotSelected()
        compose.onNodeWithText("Cocinada hoy").performClick()
        waitForNode { compose.onNodeWithText("Cocinada hoy").assertIsSelected() }
        waitFor("1 vez")
        compose.onNodeWithText("Añadir una nota").performClick()
        compose.onNodeWithText("Guardar").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("  Con menos sal.\n")
        compose.onNodeWithText("Guardar").performClick()
        waitFor("Con menos sal.")
        compose.onNodeWithText("Añadir una nota").assertDoesNotExist()
        // Y se puede quitar
        compose.onNodeWithContentDescription("Quitar la valoración").performClick()
        waitForNode { compose.onNodeWithContentDescription("Quitar la valoración").assertDoesNotExist() }
        compose.onNodeWithText("Cocinada hoy").performClick()
        waitUntilGone("1 vez")
        compose.onNodeWithContentDescription("Cambiar tus notas").performClick()
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNodeWithText("Guardar").performClick()
        waitFor("Añadir una nota")

        isDown = false
        graph.scope.launch { graph.sync.run() }
        // De cada cosa, solo cómo ha quedado
        waitForNode { assertEquals(listOf("""{"rating":null}""", "", """{"notes":null}"""), bodies.toList()) }
        assertTrue("DELETE recipes/recipe-2/cooked/${today()}" in requests)
    }

    @Test
    fun `lo escrito en las notas no se pierde sin preguntar`() {
        openRecipe2()
        compose.onNodeWithText("Añadir una nota").performClick()
        // Sin nada escrito se sale sin más
        compose.onNodeWithText("Cancelar").performClick()
        waitUntilGone("Guardar")
        compose.onNodeWithText("Añadir una nota").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Con menos sal.")
        compose.onNodeWithText("Cancelar").performClick()
        waitFor("¿Salir sin guardar?")
        compose.onNode(hasText("Cancelar") and hasAnyAncestor(hasAnyDescendant(hasText("¿Salir sin guardar?")))).performClick()
        waitUntilGone("¿Salir sin guardar?")
        // Ctrl + Intro guarda
        compose.onNode(hasSetTextAction()).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Enter) } }
        waitUntilGone("Guardar")
        waitForRequest { it == "PATCH recipes/recipe-2/personal" }
        assertEquals("""{"notes":"Con menos sal."}""", bodies.single())
    }

    @Test
    @Config(qualifiers = "es-w1480dp-h924dp")
    fun `en una tableta el modo cocina tiene los ingredientes al lado y obedece a las flechas`() {
        open()
        waitFor("Receta 1")
        card("Receta 2").performMouseInput { rightClick() }
        compose.onNodeWithText("Cocinar").performClick()
        waitFor("Paso 1 de 2")
        compose.onNodeWithText("200 g de harina").assertIsDisplayed()
        val screen = compose.onNode(isFocused())
        screen.performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Hornear media hora.").assertIsDisplayed()
        // En el último, la flecha no se sale
        screen.performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Hornear media hora.").assertIsDisplayed()
        screen.performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithText("Mezclar todo.").assertIsDisplayed()
    }

    @Test
    fun `en un móvil los ingredientes y los pasos van en dos pestañas`() {
        openRecipe2()
        compose.onNodeWithText("Mezclar todo.").assertDoesNotExist()
        compose.onNode(hasText("Preparación") and isSelectable()).performClick()
        compose.onNodeWithText("Mezclar todo.").assertExists()
        compose.onNodeWithText("200 g de harina").assertDoesNotExist()
    }

    @Test
    fun `las raciones recalculan los ingredientes y lo marcado se recuerda`() {
        openRecipe2()
        repeat(4) { compose.onNodeWithContentDescription("Una ración más").performClick() }
        waitFor("400 g de harina")
        compose.onNodeWithText("8 raciones").assertExists()
        compose.onNodeWithText("6 huevos").assertExists()
        // La que no se puede recalcular se queda como está
        compose.onNodeWithText("1 cebolla grande").assertExists()
        compose.onNodeWithContentDescription("multiplicado por 2").assertExists()
        compose.onNodeWithText("400 g de harina").performScrollTo().performClick()
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText("400 g de harina") and isOn()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("4 recetas")
        compose.onNodeWithText("Receta 2").performClick()
        waitFor("400 g de harina")
        compose.onNodeWithText("400 g de harina").assertIsOn()
        // En el modo cocina, igual
        compose.onNodeWithContentDescription("Cocinar").performClick()
        waitFor("Paso 1 de 2")
        compose.onNodeWithText("Ingredientes").performClick()
        waitFor("400 g de harina")
        compose.onNodeWithText("400 g de harina").assertIsOn()
    }

    @Test
    fun `el paso que se deja atrás queda hecho y se sigue por el siguiente`() {
        openRecipe2()
        compose.onNodeWithContentDescription("Cocinar").performClick()
        waitFor("Paso 1 de 2")
        compose.onNodeWithText("Siguiente").performClick()
        compose.onNodeWithText("Hornear media hora.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Salir del modo cocina").performClick()
        waitFor("Preparación")
        compose.onNode(hasText("Preparación") and isSelectable()).performClick()
        waitForNode { compose.onAllNodesWithContentDescription("Paso 1").onFirst().assertIsOn() }
        compose.onNodeWithContentDescription("Paso 2").assertIsOff()
        compose.onNodeWithContentDescription("Cocinar").performClick()
        waitFor("Paso 2 de 2")
        compose.onNodeWithText("Hornear media hora.").assertIsDisplayed()
    }

    @Test
    fun `un temporizador sigue a la vista desde otro paso y lleva al suyo`() {
        openRecipe2()
        compose.onNodeWithContentDescription("Cocinar").performClick()
        waitFor("Paso 1 de 2")
        compose.onNodeWithText("Siguiente").performClick()
        // El paso dice «media hora»
        compose.onNodeWithText("30 min").performClick()
        waitForNode { compose.onNodeWithContentDescription("Paso 2: quedan 30 min").assertIsDisplayed() }
        compose.onNodeWithText("30 min").assertDoesNotExist()
        compose.onNodeWithText("+1 min").performClick()
        waitForNode { compose.onNodeWithContentDescription("Paso 2: quedan 31 min").assertExists() }
        compose.onNodeWithText("Anterior").performClick()
        compose.onNodeWithText("Mezclar todo.").assertIsDisplayed()
        // En la cuenta atrás: en el centro está «+1 min»
        compose.onNodeWithContentDescription("Paso 2: quedan 31 min").assertIsDisplayed()
            .performTouchInput { click(centerLeft + Offset(20f, 0f)) }
        waitForNode { compose.onNodeWithText("Hornear media hora.").assertIsDisplayed() }
        compose.onNodeWithContentDescription("Parar").performClick()
        waitFor("30 min")
        // Y otro cualquiera
        compose.onNodeWithContentDescription("Otro temporizador").performClick()
        compose.onNodeWithText("8 min").performClick()
        waitForNode { compose.onNodeWithContentDescription("Paso 2: quedan 8 min").assertExists() }
    }

    @Test
    fun `se denuncia una receta de otra persona, o a quien la escribió`() {
        recipes = { changes(listOf(whole(1), whole(2, canEdit = false, author = Author("u2", "Luis")), whole(3), whole(4))) }
        writes = { if (it.url.encodedPath.endsWith("/reports")) MockResponse(204) else null }
        openRecipe2()
        compose.onNodeWithContentDescription("Más opciones").performClick()
        compose.onNodeWithText("Eliminar").assertDoesNotExist()
        compose.onNodeWithText("Denunciar").performClick()
        compose.onNodeWithText("Enviar").assertIsNotEnabled()
        compose.onNodeWithText("A quien la ha escrito: Luis").performClick()
        compose.onNodeWithText("Es publicidad o un engaño").performClick()
        compose.onNodeWithText("Qué pasa (opcional)").performTextInput(" Vende cosas ")
        compose.onNodeWithText("Enviar").performClick()
        waitFor("Gracias por avisar")
        assertTrue("POST recipes/recipe-2/reports" in requests)
        assertEquals("""{"subject":"author","reason":"spam","details":"Vende cosas"}""", bodies.last())
        compose.onNodeWithText("Cerrar").performClick()
        compose.onNodeWithText("Gracias por avisar").assertDoesNotExist()
    }

    @Test
    fun `las recetas propias no se denuncian`() {
        openRecipe2()
        compose.onNodeWithContentDescription("Más opciones").performClick()
        compose.onNodeWithText("Eliminar").assertIsDisplayed()
        compose.onNodeWithText("Denunciar").assertDoesNotExist()
    }

    @Test
    fun `sin permiso para alarmas exactas se avisa y se lleva a darlo`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        openRecipe2()
        compose.onNodeWithContentDescription("Cocinar").performClick()
        waitFor("Paso 1 de 2")
        compose.onNodeWithText("Permitir").assertDoesNotExist()
        compose.onNodeWithText("Siguiente").performClick()
        compose.onNodeWithText("30 min").performClick()
        waitFor("Permitir")
        compose.onNodeWithText("Permitir").performClick()
        val opened = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, opened.action)
        assertEquals("package:com.jamonete.coquus", opened.dataString)
    }

    @Test
    fun `la notificación de un temporizador abre su receta por su paso`() {
        open()
        waitFor("Receta 1")
        cooking.value = CookRoute("recipe-3", 2)
        waitFor("Paso 2 de 2")
        compose.onNodeWithText("Hornear media hora.").assertIsDisplayed()
        // Otra, sin salir: ocupa su sitio
        cooking.value = CookRoute("recipe-1", 1)
        waitFor("Paso 1 de 2")
        compose.onNodeWithContentDescription("Salir del modo cocina").performClick()
        waitFor("Últimas recetas")
    }

    @Test
    fun `sin conexión se lee, se cocina y se marca todo, y al volver llega al servidor`() {
        open()
        waitFor("Receta 1")
        isDown = true
        // Ni siquiera se había abierto
        compose.onNodeWithText("Receta 2").performClick()
        waitFor("200 g de harina")
        compose.onNodeWithContentDescription("Favorita").performClick()
        waitForNode { compose.onNodeWithContentDescription("Favorita").assertIsOn() }
        compose.onNodeWithContentDescription("Cocinar").performClick()
        waitFor("Paso 1 de 2")
        compose.onNodeWithContentDescription("Salir del modo cocina").performClick()
        waitFor("Preparación")
        tab("Recetas").performClick()
        val offline = "Sin conexión. Ves lo que hay guardado en este dispositivo. Hay 1 cambio por enviar."
        waitFor(offline)
        assertTrue(requests.none { it.startsWith("PATCH") })
        isDown = false
        compose.onNodeWithText("Reintentar").performClick()
        waitUntilGone(offline)
        assertTrue("PATCH recipes/recipe-2/personal" in requests)
    }

    @Test
    fun `lo que el servidor no acepta se deshace y se dice`() {
        writes = { if (it.method == "PATCH") problem(403, "forbidden", "No puedes.") else null }
        open()
        waitFor("Receta 1")
        compose.onAllNodesWithContentDescription("Favorita").onFirst().performClick()
        waitFor("Se ha deshecho un cambio en «Receta 4»: No puedes.")
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(isOn()).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `antes de cerrar la sesión se avisa de lo que se perdería`() {
        openRecipe2()
        isDown = true
        compose.onNodeWithContentDescription("Favorita").performClick()
        tab("Cuenta").performClick()
        waitFor("Sincronizar")
        compose.onNodeWithText("Cerrar sesión").performScrollTo().performClick()
        waitFor("Has hecho cambios que todavía no se han enviado. Si cierras la sesión, se perderán.")
        compose.onNodeWithText("Cancelar").performClick()
        assertTrue(runBlocking { graph.unsent.first() })
        compose.onNodeWithText("Cerrar sesión").performScrollTo().performClick()
        waitFor("¿Cerrar sesión?")
        compose.onNode(hasTextExactly("Cerrar sesión") and hasAnyAncestor(isDialog())).performClick()
        waitForNode { assertFalse(runBlocking { graph.unsent.first() }) }
        waitForNode { assertTrue(runBlocking { graph.recipes.list(RecipeQuery()).first() }.isEmpty()) }
    }

    @Test
    fun `lo que se hizo sin conexión es de quien lo hizo`() {
        open()
        waitFor("Receta 1")
        isDown = true
        compose.onAllNodesWithContentDescription("Favorita").onFirst().performClick()
        waitForNode { assertTrue(runBlocking { graph.sync.status.first() }.run { waiting.changes == 1 && problem != null }) }
        // Entra otra persona: no ve los cambios de la primera ni los manda
        isDown = false
        var who = "u2"
        writes = { if (it.url.encodedPath.endsWith("/me")) json(ME.replace("u1", who)) else null }
        // La pantalla se abre otra vez, y hace un momento que se sincronizó
        graph.scope.launch {
            graph.signIn(server.stored())
            graph.sync.keepUp()
        }
        waitForNode { assertFalse(runBlocking { graph.unsent.first() }) }
        waitForNode { assertEquals(4, runBlocking { graph.recipes.list(RecipeQuery()).first() }.size) }
        assertTrue(requests.none { it.startsWith("PATCH") })
        who = "u1"
        graph.scope.launch {
            graph.signIn(server.stored())
            graph.sync.keepUp()
        }
        waitForRequest { it == "PATCH recipes/recipe-4/personal" }
    }

    @Test
    fun `una receta se comparte como texto, con las raciones elegidas`() {
        openRecipe2()
        repeat(4) { compose.onNodeWithContentDescription("Una ración más").performClick() }
        waitFor("400 g de harina")
        compose.onNodeWithContentDescription("Compartir").performClick()
        val application = ApplicationProvider.getApplicationContext<Application>()
        val send = shadowOf(application).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        val text = """
            Receta 2
            8 raciones · 1 h 30 min

            INGREDIENTES

            Para la masa
            - 400 g de harina
            - 6 huevos
            - 1 cebolla grande (× 2)

            PREPARACIÓN
            1. Mezclar todo.
            2. Hornear media hora.
        """.trimIndent()
        assertEquals(text, send.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun `los atajos del teclado van a cada sección y a la búsqueda`() {
        open()
        waitFor("Receta 1")
        shortcuts.tryEmit(Shortcut.Favorites)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasText("Favoritas") and isSelected()).fetchSemanticsNodes().isNotEmpty() }
        shortcuts.tryEmit(Shortcut.Search)
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction()).assertIsFocused()
    }

    private companion object {
        val PHONE = DpSize(411.dp, 891.dp)
        val TABLET = DpSize(1480.dp, 924.dp)
    }
}
