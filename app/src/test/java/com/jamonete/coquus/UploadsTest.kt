package com.jamonete.coquus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jamonete.coquus.core.Account
import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Frame
import com.jamonete.coquus.core.ImagesBody
import com.jamonete.coquus.core.PhotoEdit
import com.jamonete.coquus.core.PhotoRow
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.data.AccountRepository
import com.jamonete.coquus.data.Api
import com.jamonete.coquus.data.CacheDatabase
import com.jamonete.coquus.data.PendingPhotos
import com.jamonete.coquus.data.PhotoFiles
import com.jamonete.coquus.data.RecipeRepository
import com.jamonete.coquus.data.Session
import com.jamonete.coquus.data.UploadStatus
import com.jamonete.coquus.data.Uploads
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** Las fotos que se añaden en este dispositivo: cómo se preparan, cuándo se reintentan y cómo llegan a su receta. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UploadsTest {
    private val server = MockWebServer()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, CacheDatabase::class.java).build()
    private val files = PhotoFiles(context)
    private val thread = Dispatchers.IO.limitedParallelism(1)
    private val asked = AtomicInteger()
    private lateinit var accounts: AccountRepository
    private lateinit var recipes: RecipeRepository
    private lateinit var uploads: Uploads

    @Before
    fun start() {
        server.start()
        uploads = reopened()
        runBlocking { accounts.save(Account("u1", "Ana", "ana@example.com")) }
    }

    @After
    fun stop() {
        server.close()
        database.close()
    }

    /** Como si Android hubiera cerrado la aplicación: solo queda lo guardado. */
    private fun reopened(): Uploads {
        val http = OkHttpClient()
        val session = Session(MemoryVault(), http)
        runBlocking { session.signIn(server.stored()) }
        val api = Api(http, server.address(), session) { "es" }
        accounts = AccountRepository(api, database.dao())
        recipes = RecipeRepository(api, database, accounts)
        return Uploads(api, recipes, database.dao(), files, CoroutineScope(thread)) { asked.incrementAndGet() }
    }

    /** Roja a la izquierda y azul a la derecha. */
    private fun picture(width: Int = 400, height: Int = 200): File {
        val bitmap = createBitmap(width, height)
        Canvas(bitmap).apply {
            drawColor(Color.BLUE)
            drawRect(0f, 0f, width / 2f, height.toFloat(), Paint().apply { color = Color.RED })
        }
        return File.createTempFile("foto", ".png", context.cacheDir).also { file ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun prepared(id: String) = BitmapFactory.decodeFile(files.of(id).path)

    /** La siguiente petición; si no la hay, falla en vez de esperar para siempre. */
    private fun taken() = checkNotNull(server.takeRequest(5, TimeUnit.SECONDS)) { "No se ha pedido nada más" }

    /** La receta llega a la copia. */
    private suspend fun receive(recipe: Recipe) {
        server.enqueue(changes(listOf(recipe)))
        recipes.pull()
        taken()
    }

    private fun uploaded(id: String) = json("""{"data":${AppJson.encodeToString(photo(id))}}""", 201)

    private fun run(test: suspend () -> Unit) = runBlocking(thread) { test() }

    @Test
    fun `se reduce, y el recorte se cuenta con la foto ya girada`() = run {
        uploads.add("grande", picture(4000, 1000))
        assertEquals(2048 to 512, prepared("grande").run { width to height })

        uploads.add("girada", picture(), PhotoEdit(1, Frame(0f, .5f, 1f, 1f)))
        val turned = prepared("girada")
        assertEquals(200 to 200, turned.width to turned.height)
        // Lo de la izquierda ha quedado arriba: abajo solo hay azul
        for (y in listOf(20, 180)) assertTrue(turned[100, y].let { Color.blue(it) > 200 && Color.red(it) < 60 })
    }

    @Test
    fun `lo que no se puede leer no se queda en la cola`() = run {
        val text = File.createTempFile("texto", ".jpg", context.cacheDir).apply { writeText("no es una foto") }
        assertTrue(runCatching { uploads.add("a", text) }.exceptionOrNull() is IOException)
        assertEquals(emptyMap<String, Any>(), uploads.photos.first())
        assertEquals(0, asked.get())
    }

    @Test
    fun `se reintenta lo que no es culpa de la foto, y una que ya llegó no se repite`() = run {
        uploads.add("a", picture())
        assertEquals(1, asked.get())
        server.enqueue(problem(503, "unavailable", "Ahora no."))
        assertFalse(uploads.run())
        assertEquals(UploadStatus.Waiting, uploads.status("a"))
        taken().run {
            assertEquals("POST /api/v1/images", "$method ${url.encodedPath}")
            assertTrue("name=\"id\"" in body!!.utf8() && "name=\"file\"" in body!!.utf8())
        }
        server.enqueue(problem(409, "conflict", "Ya existe."))
        assertTrue(uploads.run())
        assertEquals(UploadStatus.Sent, uploads.status("a"))
        assertTrue(uploads.run())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `si la API no la quiere, se dice por qué y se puede volver a intentar`() = run {
        uploads.add("a", picture())
        server.enqueue(invalid("file" to "La foto es demasiado grande."))
        assertTrue(uploads.run())
        assertEquals("La foto es demasiado grande.", uploads.photos.first().getValue("a").problem)
        uploads.retry("a").join()
        server.enqueue(uploaded("a"))
        assertTrue(uploads.run())
        assertEquals(UploadStatus.Sent, uploads.status("a"))
    }

    @Test
    fun `una receta guardada antes de tiempo recibe después sus fotos, aunque se cierre la aplicación`() = run {
        uploads.add("a", picture())
        receive(whole(1, photos = listOf(photo("f1"))))
        val saved = recipes.recipe("recipe-1").first()!!
        uploads.saved(saved, listOf(PhotoRow("La nueva", key = "a"), PhotoRow(photo("f1"))))
        assertEquals(PendingPhotos(waiting = 1, failed = 0, problem = null), uploads.pending("recipe-1").first())

        uploads = reopened()
        uploads.resume(emptySet())
        server.enqueue(uploaded("a"))
        // Mientras tanto alguien ha añadido otra
        server.enqueue(recipeAnswer(1, version = 4, photos = listOf(photo("f1"), photo("f2"))))
        server.enqueue(recipeAnswer(1, version = 5, photos = listOf(photo("a", "La nueva"), photo("f1"), photo("f2"))))
        assertTrue(uploads.run())
        repeat(2) { taken() }
        val body = AppJson.decodeFromString<ImagesBody>(taken().body!!.utf8())
        assertEquals(listOf("a" to "La nueva", "f1" to null, "f2" to null), body.images.map { it.id to it.alt })
        assertEquals(4, body.version)
        assertNull(uploads.pending("recipe-1").first())
        assertFalse(files.of("a").exists())
        assertEquals("a", recipes.recipe("recipe-1").first()?.detail?.images?.first()?.id)
    }

    @Test
    fun `mientras se edita la receta, sus fotos esperan`() = run {
        uploads.add("a", picture())
        receive(whole(1))
        uploads.saved(recipes.recipe("recipe-1").first()!!, listOf(PhotoRow(key = "a")))
        assertEquals(listOf("a"), uploads.hold("recipe-1")?.map { it.key })
        server.enqueue(uploaded("a"))
        assertTrue(uploads.run())
        assertEquals(2, server.requestCount)
        // Al salir sin guardar se quedan como estaban, también las que se estén quitando
        uploads.discard(listOf(PhotoRow(key = "a"))).join()
        val before = asked.get()
        uploads.release("recipe-1")
        assertEquals(before + 1, asked.get())
        server.enqueue(recipeAnswer(1))
        server.enqueue(recipeAnswer(1, version = 2, photos = listOf(photo("a"))))
        assertTrue(uploads.run())
        assertNull(uploads.pending("recipe-1").first())
    }

    @Test
    fun `si a una receta le falla una foto, las demás llegan`() = run {
        for (id in listOf("a", "b")) uploads.add(id, picture())
        receive(whole(1))
        uploads.saved(recipes.recipe("recipe-1").first()!!, listOf(PhotoRow(key = "a"), PhotoRow(key = "b")))
        server.enqueue(invalid("file" to "No vale."))
        server.enqueue(uploaded("b"))
        server.enqueue(recipeAnswer(1))
        server.enqueue(recipeAnswer(1, version = 2, photos = listOf(photo("b"))))
        assertTrue(uploads.run())
        assertEquals(PendingPhotos(waiting = 0, failed = 1, problem = "No vale."), uploads.pending("recipe-1").first())
        uploads.dropFailed("recipe-1").join()
        assertNull(uploads.pending("recipe-1").first())
        assertEquals(emptyMap<String, Any>(), uploads.photos.first())
    }

    @Test
    fun `al abrir solo quedan las que esperan una receta o un borrador`() = run {
        for (id in listOf("borrador", "de-nadie")) uploads.add(id, picture())
        uploads = reopened()
        uploads.resume(setOf("borrador"))
        assertEquals(setOf("borrador"), uploads.photos.first().keys)
        assertFalse(files.of("de-nadie").exists())
        // Al cerrar la sesión no queda ninguna
        uploads.clear()
        assertFalse(files.of("borrador").exists())
        uploads = reopened()
        uploads.resume(emptySet())
        assertEquals(emptyMap<String, Any>(), uploads.photos.first())
    }
}
