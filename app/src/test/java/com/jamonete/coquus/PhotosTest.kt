package com.jamonete.coquus

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.ImagesBody
import com.jamonete.coquus.core.Photo
import com.jamonete.coquus.core.RecipeBody
import com.jamonete.coquus.data.UploadStatus
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Añadir fotos a una receta, ordenarlas, recortarlas y verlas. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotosTest : AppHarness() {
    private val RecordedRequest.path get() = url.encodedPath.removePrefix("/api/v1/")
    private val two = listOf(photo("f1", "Recién hecho"), photo("f2"))

    /** Lo que contesta la API al subir una foto. */
    @Volatile
    private var upload: () -> MockResponse = { json("""{"data":${AppJson.encodeToString(photo("subida"))}}""", 201) }

    private fun edit(photos: List<Photo> = emptyList()) {
        writes = {
            when {
                it.path == "images" -> upload()
                it.method == "PATCH" -> recipeAnswer(2, version = 2, photos = photos)
                else -> null
            }
        }
        has(photos)
        openRecipe2()
        compose.onNodeWithContentDescription("Editar").performClick()
        waitFor("Editar receta")
        waitForNode { compose.onNodeWithText("Elegir fotos").performScrollTo() }
    }

    /** La receta 2 llega con estas fotos. */
    private fun has(photos: List<Photo>) {
        recipes = { changes(listOf(whole(1), whole(2, photos = photos), whole(3), whole(4))) }
    }

    /** Lo que se elige en el selector de fotos de Android. */
    private fun pick(count: Int = 1) {
        compose.onNodeWithText("Elegir fotos").performScrollTo().performClick()
        compose.waitForIdle()
        val activity = shadowOf(view.context as Activity)
        val uris = List(count) {
            val bitmap = createBitmap(80, 60).apply { eraseColor(Color.RED) }
            val file = File.createTempFile("foto", ".png", view.context.cacheDir)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Uri.fromFile(file)
        }
        val clip = ClipData.newRawUri("", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        activity.receiveResult(activity.nextStartedActivityForResult.intent, Activity.RESULT_OK, Intent().apply { clipData = clip })
    }

    private fun options(name: String, option: String) {
        compose.onNodeWithContentDescription("Opciones de «$name»").performScrollTo().performClick()
        // Lo mismo puede estar escrito debajo, en la pantalla
        compose.onAllNodesWithText(option).onLast().performClick()
    }

    private fun save() = compose.onNodeWithText("Guardar").performClick()

    private fun left(name: String) = compose.onNodeWithContentDescription("Recortar «$name»").fetchSemanticsNode().boundsInRoot.left

    private fun sent() = AppJson.decodeFromString<RecipeBody>(bodies.last { "\"title\"" in it }).images!!

    private fun waitForPhoto(description: String) = compose.waitUntil(WAIT_MS) {
        compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
    }

    private fun uploads() = runBlocking { graph.uploads.photos.first() }

    /** Hasta que las fotos de este dispositivo estén así, en su orden. */
    private fun waitForUploads(vararg statuses: UploadStatus) = compose.waitUntil(WAIT_MS) {
        compose.waitForIdle()
        uploads().values.map { it.status } == statuses.toList()
    }

    @Test
    fun `una foto elegida se sube y se guarda con la receta`() {
        edit()
        pick()
        waitForPhoto("Recortar «Foto 1»")
        waitForRequest { it == "POST images" }
        waitForUploads(UploadStatus.Sent)
        val id = uploads().keys.single()
        save()
        waitFor("Cambios guardados")
        assertEquals(listOf(id), sent().map { it.id })
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    @Config(qualifiers = "es-w1480dp-h924dp")
    fun `las fotos se ordenan, se describen y se quitan`() {
        edit(two + photo("f3"))
        waitForPhoto("Recortar «Recién hecho»")
        options("Foto 2", "Usar como portada")
        waitForPhoto("Recortar «Foto 1»")
        options("Foto 1", "Decir qué se ve")
        compose.onNode(hasSetTextAction() and hasText("Qué se ve en ella")).performTextInput("La miga")
        compose.onNodeWithText("Listo").performClick()
        waitForPhoto("Recortar «La miga»")
        // Como la mueve TalkBack
        compose.onNodeWithContentDescription("Recortar «La miga»").performCustomAccessibilityActionWithLabel("Mover después")
        compose.waitUntil(WAIT_MS) { left("La miga") > left("Recién hecho") }
        // Basta con tapar a medias la otra
        compose.onNodeWithContentDescription("Recortar «La miga»").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(10) { moveBy(Offset(-12.dp.toPx(), 0f)) }
            up()
        }
        compose.waitUntil(WAIT_MS) { left("La miga") < left("Recién hecho") }
        options("Foto 3", "Quitar")
        save()
        waitFor("Cambios guardados")
        assertEquals(listOf("f2" to "La miga", "f1" to "Recién hecho"), sent().map { it.id to it.alt })
    }

    @Test
    fun `con una foto que no se ha podido subir no se guarda hasta quitarla`() {
        upload = { invalid("file" to "La foto es demasiado grande.") }
        edit(two)
        pick()
        waitFor("La foto es demasiado grande.")
        save()
        waitFor("Hay fotos sin subir. Reinténtalo o quítalas antes de guardar.")
        assertTrue(requests.none { it.startsWith("PATCH") })
        options("Foto 3", "Quitar")
        waitUntilGone("La foto es demasiado grande.")
        save()
        waitFor("Cambios guardados")
        assertEquals(listOf("f1", "f2"), sent().map { it.id })
    }

    @Test
    fun `se guarda sin esperar a las fotos, y la receta las recibe después`() {
        upload = { problem(503, "unavailable", "Ahora no.") }
        edit()
        pick(2)
        waitForPhoto("Recortar «Foto 2»")
        waitForUploads(UploadStatus.Waiting, UploadStatus.Waiting)
        val ids = uploads().keys.toList()
        save()
        waitFor("Quedan 2 fotos por subir. Se subirán solas en cuanto haya conexión.")
        assertEquals(emptyList<String>(), sent().map { it.id })
        upload = { json("""{"data":${AppJson.encodeToString(photo("subida"))}}""", 201) }
        writes = {
            when {
                it.path == "images" -> upload()
                it.method == "PATCH" -> recipeAnswer(2, version = 3, photos = ids.map(::photo))
                it.path == "recipes/recipe-2" -> recipeAnswer(2, version = 2)
                else -> null
            }
        }
        // El siguiente intento del trabajador
        graph.scope.launch { graph.uploads.run() }
        waitUntilGone("Quedan 2 fotos por subir. Se subirán solas en cuanto haya conexión.")
        assertEquals(ids, AppJson.decodeFromString<ImagesBody>(bodies.last()).images.map { it.id })
        waitForPhoto("Ampliar la foto 2")
    }

    @Test
    fun `al salir sin guardar no queda nada de las fotos nuevas`() {
        edit()
        pick()
        waitForUploads(UploadStatus.Sent)
        compose.onNodeWithContentDescription("Volver").performClick()
        compose.onNodeWithText("Salir sin guardar").performClick()
        waitForUploads()
    }

    @Test
    fun `recortar una foto la cambia por otra`() {
        edit()
        pick()
        waitForUploads(UploadStatus.Sent)
        val before = uploads().keys.single()
        compose.onNodeWithContentDescription("Recortar «Foto 1»").performClick()
        waitForPhoto("Esquina superior izquierda")
        compose.onNodeWithContentDescription("Esquina superior izquierda").requestFocus().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Girar").performClick()
        compose.onNodeWithText("Listo").performClick()
        compose.waitUntil(WAIT_MS) {
            compose.waitForIdle()
            before !in uploads()
        }
        waitForUploads(UploadStatus.Sent)
        val after = uploads().keys.single()
        assertNotEquals(before, after)
        // De 80 × 60 a lo alto, y con un 2 % menos de lo que era el ancho
        val size = BitmapFactory.decodeFile(graph.uploads.files.of(after).path)
        assertEquals(60 to 78, size.width to size.height)
        // Al volver a recortar se sigue desde donde se dejó
        compose.onNodeWithContentDescription("Recortar «Foto 1»").performClick()
        waitFor("Foto entera")
        compose.onNodeWithText("Foto entera").performClick().assertIsNotEnabled()
    }

    @Test
    fun `las fotos de una receta se ven a pantalla completa`() {
        has(two)
        openRecipe2()
        compose.onAllNodesWithContentDescription("Ampliar la foto: Recién hecho").onLast().performClick()
        waitFor("Foto 1 de 2")
        compose.onNodeWithText("Recién hecho").assertIsDisplayed()
        compose.onNodeWithContentDescription("Foto anterior").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Foto siguiente").performClick()
        waitFor("Foto 2 de 2")
        compose.onAllNodesWithContentDescription("Foto 2").onLast().performTouchInput { doubleClick() }
        compose.onAllNodesWithContentDescription("Foto 2").onLast().performTouchInput { doubleClick() }
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.DirectionLeft) }
        waitFor("Foto 1 de 2")
        compose.onNodeWithContentDescription("Cerrar").performClick()
        waitUntilGone("Foto 1 de 2")
    }
}
