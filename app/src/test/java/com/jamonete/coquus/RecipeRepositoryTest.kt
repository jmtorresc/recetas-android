package com.jamonete.coquus

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.Choice
import com.jamonete.coquus.core.CookedChange
import com.jamonete.coquus.core.Creation
import com.jamonete.coquus.core.Edition
import com.jamonete.coquus.core.FavoriteChange
import com.jamonete.coquus.core.NotesChange
import com.jamonete.coquus.core.RatingChange
import com.jamonete.coquus.core.Reason
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.RecipeBody
import com.jamonete.coquus.core.RecipeQuery
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.Tag
import com.jamonete.coquus.data.AccountRepository
import com.jamonete.coquus.data.Api
import com.jamonete.coquus.data.ApiException
import com.jamonete.coquus.data.CacheDatabase
import com.jamonete.coquus.data.DocumentRow
import com.jamonete.coquus.data.Pushed
import com.jamonete.coquus.data.RecipeRepository
import com.jamonete.coquus.data.Saved
import com.jamonete.coquus.data.Session
import com.jamonete.coquus.data.Waiting
import com.jamonete.coquus.ui.recipes.sheetName
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import mockwebserver3.MockResponse
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** La copia local y la cola: qué se ve, qué se manda y qué pasa cuando falla la red o alguien ha cambiado lo mismo. */
@RunWith(AndroidJUnit4::class)
class RecipeRepositoryTest {
    private val server = RecipeServer()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, CacheDatabase::class.java).build()
    private val cache = database.dao()
    private lateinit var recipes: RecipeRepository

    @Before
    fun start() {
        server.web.start()
        for (number in 1..3) server.put(whole(number))
        recipes = reopened()
    }

    @After
    fun stop() {
        server.web.close()
        database.close()
    }

    /** Como si se hubiera cerrado la aplicación: solo queda lo guardado. */
    private fun reopened(patience: Int = 10_000): RecipeRepository {
        val http = OkHttpClient()
        val session = Session(MemoryVault(), http)
        runBlocking { session.signIn(server.web.stored()) }
        val api = Api(http, server.web.address(), session) { "es" }
        return RecipeRepository(api, database, AccountRepository(api, cache), patience.milliseconds)
    }

    /** Con un límite: lo que se quede esperando es un fallo, no una prueba que no acaba. */
    private fun run(test: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(20.seconds, test) }

    private suspend fun pull() {
        while (recipes.pull()) Unit
    }

    /** Las recetas que hay, por su número. */
    private suspend fun ids(query: RecipeQuery = RecipeQuery()) = recipes.list(query).first().map { it.id.removePrefix("recipe-") }

    @Test
    fun `las recetas de una etiqueta, con las que lleva cada una`() = run {
        fun tagged(number: Int, vararg tags: String) = whole(number).run { copy(detail = detail.copy(tags = tags.map { Tag(it) })) }
        server.put(tagged(1, "Rápida", "Horno"))
        server.put(tagged(2, "Rápida"))
        server.put(tagged(3))
        pull()
        assertEquals(listOf("1", "2"), ids(RecipeQuery(tag = "Rápida")))
        // Entera, sin mirar tildes ni mayúsculas
        assertEquals(listOf("1", "2"), ids(RecipeQuery(tag = "rapida")))
        assertEquals(emptyList<String>(), ids(RecipeQuery(tag = "Rápi")))
        assertEquals(emptyList<String>(), ids(RecipeQuery("cebolla", category = "carnes", tag = "Rápida")))
        assertEquals(listOf("Horno" to 1, "Rápida" to 2), recipes.tags.first().map { it.name to it.recipesCount })
    }

    private suspend fun recipe(id: String = "recipe-1") = recipes.recipe(id).first()

    private suspend fun title(id: String = "recipe-1") = recipe(id)?.summary?.title

    private suspend fun waiting() = recipes.waiting.first()

    private suspend fun trouble() = waiting().troubles.single().trouble.reason

    private fun titled(number: Int, title: String, version: Int = 2) = whole(number, version).run {
        copy(summary = summary.copy(title = title))
    }

    private fun sent(index: Int = server.bodies.lastIndex) = AppJson.decodeFromString<RecipeBody>(server.bodies[index])

    @Test
    fun `se reciben todas una vez y después solo lo que cambia`() = runBlocking {
        assertFalse(recipes.received.first().complete)
        // Vienen por partes, y se ven según llegan
        assertTrue(recipes.pull())
        assertEquals(listOf("1", "2"), ids())
        assertFalse(recipes.received.first().complete)
        assertFalse(recipes.pull())
        assertEquals(listOf("1", "2", "3"), ids())
        assertTrue(recipes.received.first().run { complete && cursor == "3" && at != null })
        assertEquals(listOf("200 g de harina", "3 huevos", "1 cebolla grande"), recipe()?.detail?.ingredients?.map { it.text })

        server.put(titled(2, "Otra"))
        server.remove("recipe-3")
        pull()
        assertEquals(listOf("2", "1"), ids())
        assertEquals("Otra", title("recipe-2"))
    }

    @Test
    fun `si el servidor ya no sabe por dónde se iba, se empieza otra vez sin dejar de ver nada`() = runBlocking {
        pull()
        server.remove("recipe-1")
        server.instead = { problem(410, "gone", "Ya no vale.").takeIf { _ -> it.url.queryParameter("cursor") != null } }
        assertTrue(recipes.pull())
        assertEquals(3, ids().size)
        assertTrue(recipes.received.first().complete)
        server.instead = { null }
        pull()
        assertEquals(listOf("2", "3"), ids())
    }

    @Test
    fun `la ficha en PDF se pide con las cantidades que se ven y se deja en un fichero`() = runBlocking {
        val file = File.createTempFile("ficha", ".pdf").apply { deleteOnExit() }
        recipes.sheet("recipe-1", 1.0, file)
        assertEquals("%PDF-1.7 null", file.readText())
        recipes.sheet("recipe-1", 1.5, file)
        assertEquals("%PDF-1.7 1.5", file.readText())
        assertEquals("GET recipes/recipe-1/pdf", server.requests.last())

        val missing = runCatching { recipes.sheet("no-existe", 1.0, file) }.exceptionOrNull()
        assertTrue(missing is ApiException.Http && missing.isGone)
        assertEquals("Tarta el de «limón» 2.pdf", sheetName(" Tarta: el de «limón» / 2 "))
        assertEquals("receta.pdf", sheetName("///"))
    }

    @Test
    fun `con otra versión de la aplicación se vuelve a pedir todo`() = runBlocking {
        pull()
        recipes.startOver()
        assertEquals(3, ids().size)
        assertNull(recipes.received.first().cursor)
        server.requests.clear()
        pull()
        assertEquals(listOf("GET sync", "GET sync"), server.requests.toList())
    }

    @Test
    fun `se filtra, se ordena y se busca en la copia`() = runBlocking {
        fun summary(id: String, title: String, category: String, average: Double?, ratings: Int, day: Int, favorite: Boolean = false) =
            recipe(1, favorite).copy(
                id = id,
                title = title,
                category = Category(category, category, category, "other"),
                averageRating = average,
                ratingsCount = ratings,
                createdAt = "2026-12-0${day}T10:00:00.000000Z"
            )
        for (number in 1..3) server.remove("recipe-$number")
        val detail = whole(1).detail
        server.put(Recipe(summary("a", "Ñoquis", "pasta", 4.0, 1, day = 3), detail))
        server.put(Recipe(summary("b", "Árbol de Navidad", "postres", 4.0, 3, day = 1), detail))
        val tomatoes = detail.copy(ingredients = detail.ingredients.take(1).map { it.copy(text = "2 tomates") })
        server.put(Recipe(summary("c", "Bizcocho", "postres", null, 0, day = 2, favorite = true), tomatoes))
        pull()
        assertEquals(listOf("b", "c", "a"), ids())
        assertEquals(listOf("a", "c", "b"), ids(RecipeQuery(sort = RecipeQuery.NEWEST)))
        // A igual media, la que tiene más valoraciones; las que nadie ha valorado, al final
        assertEquals(listOf("b", "a", "c"), ids(RecipeQuery(sort = RecipeQuery.BEST_RATED)))
        assertEquals(listOf("b", "c"), ids(RecipeQuery(category = "postres")))
        assertEquals(listOf("c"), ids(RecipeQuery(favorite = true)))
        assertEquals(listOf("c"), ids(RecipeQuery("tomate")))
        assertEquals(listOf("a"), ids(RecipeQuery("NOQUI")))
        assertEquals(emptyList<String>(), ids(RecipeQuery("¿?")))
        assertEquals(emptyList<String>(), ids(RecipeQuery("tomate", category = "pasta")))
    }

    @Test
    fun `cada categoría cuenta las recetas que hay ahora`() = runBlocking {
        server.instead = {
            val category = """{"id":"c1","name":"Postres","slug":"postres","icon":"dessert","recipes_count":9}"""
            if (it.url.encodedPath.endsWith("categories")) json("""{"data":[$category]}""") else null
        }
        recipes.catalogs.categories.refresh()
        assertEquals(9, recipes.categories.first()?.single()?.recipesCount)
        pull()
        assertEquals(2, recipes.categories.first()?.single()?.recipesCount)
        recipes.delete("recipe-1")
        assertEquals(1, recipes.categories.first()?.single()?.recipesCount)
    }

    @Test
    fun `una favorita se ve al momento y se manda cuando hay conexión`() = runBlocking {
        val favorites = RecipeQuery(favorite = true)
        pull()
        server.isDown = true
        recipes.annotate("recipe-1", FavoriteChange(true))
        recipes.annotate("recipe-2", FavoriteChange(true))
        recipes.annotate("recipe-1", FavoriteChange(false))
        recipes.annotate("recipe-1", FavoriteChange(true))
        assertEquals(listOf("1", "2"), ids(favorites))
        assertEquals(Waiting(2, setOf("recipe-1", "recipe-2")), waiting())
        val failed = recipes.push()
        assertTrue(failed.sent == 0 && failed.stopped is ApiException.Network)

        // Lo que llegue mientras tanto no lo quita de la vista
        recipes = reopened()
        server.isDown = false
        server.put(titled(1, "Otra"))
        pull()
        assertEquals("Otra", title())
        assertEquals(listOf("1", "2"), ids(favorites).sorted())
        assertEquals(Pushed(2, emptyList(), null), recipes.push())
        // De cada cosa, solo lo último, y en su orden
        assertEquals(listOf("PATCH recipes/recipe-1/personal", "PATCH recipes/recipe-2/personal"), server.writes)
        assertEquals("""{"is_favorite":true}""", server.bodies[server.bodies.lastIndex - 1])
        assertEquals(Waiting(), waiting())
        assertEquals(listOf("1", "2"), ids(favorites).sorted())
    }

    @Test
    fun `lo que se apunta sin conexión se ve al momento y manda lo que diga el servidor`() = runBlocking {
        server.put(titled(1, "Pan").run { copy(summary = summary.copy(averageRating = 4.5, ratingsCount = 2)) })
        server.cooked["recipe-1"] = sortedSetOf("2026-12-03")
        pull()
        fun RecipeSummary.shown() = personal.run { listOf(averageRating, ratingsCount, rating, notes, lastCookedOn, timesCooked) }
        server.isDown = true
        recipes.annotate("recipe-1", RatingChange(5))
        recipes.annotate("recipe-1", RatingChange(3))
        recipes.annotate("recipe-1", NotesChange("Con menos sal."))
        recipes.annotate("recipe-1", CookedChange("2026-12-25", true))
        assertEquals(listOf(4.0, 3, 3, "Con menos sal.", "2026-12-25", 1), recipe()!!.summary.shown())
        assertEquals(Waiting(3, setOf("recipe-1")), waiting())
        assertEquals(0, recipes.push().sent)

        server.isDown = false
        assertEquals(Pushed(3, emptyList(), null), recipes.push())
        val sent = server.requests.zip(server.bodies).filterNot { it.first.startsWith("GET") }
        assertEquals(
            listOf(
                "PATCH recipes/recipe-1/personal" to """{"rating":3}""",
                "PATCH recipes/recipe-1/personal" to """{"notes":"Con menos sal."}""",
                "POST recipes/recipe-1/cooked" to """{"date":"2026-12-25"}"""
            ),
            sent
        )
        // El servidor sabe de otro día que aquí no constaba
        assertEquals(listOf(4.0, 3, 3, "Con menos sal.", "2026-12-25", 2), recipe()!!.summary.shown())

        // Al quitarlo todo se manda en blanco, no se deja sin mandar
        recipes.annotate("recipe-1", RatingChange(null))
        recipes.annotate("recipe-1", NotesChange(null))
        recipes.annotate("recipe-1", CookedChange("2026-12-25", false))
        assertEquals(listOf(4.5, 2, null, null, null, 1), recipe()!!.summary.shown())
        assertEquals(3, recipes.push().sent)
        assertEquals("DELETE recipes/recipe-1/cooked/2026-12-25", server.writes.last())
        assertEquals(listOf("""{"rating":null}""", """{"notes":null}""", ""), server.bodies.takeLast(3))
        assertEquals(listOf(4.5, 2, null, null, "2026-12-03", 1), recipe()!!.summary.shown())
    }

    @Test
    fun `cocinarla no se cuenta dos veces aunque se pierda la respuesta`() = runBlocking {
        pull()
        server.losesAnswers = true
        recipes.annotate("recipe-1", CookedChange("2026-12-25", true))
        assertEquals(0, recipes.push().sent)
        server.losesAnswers = false
        // Lo trae el servidor con lo de aquí aún por mandar
        pull()
        assertEquals("2026-12-25" to 1, recipe()!!.summary.personal.run { lastCookedOn to timesCooked })
        assertEquals(1, recipes.push().sent)
        assertEquals("2026-12-25" to 1, recipe()!!.summary.personal.run { lastCookedOn to timesCooked })
    }

    @Test
    fun `lo que el servidor no acepta se deshace y se dice`() = runBlocking {
        pull()
        recipes.annotate("recipe-1", FavoriteChange(true))
        recipes.delete("recipe-2")
        server.instead = { if (it.method == "GET") null else problem(403, "forbidden", "No puedes.") }
        val refused = recipes.push().refused
        assertEquals(listOf("Receta 1", "Receta 2"), refused.map { it.title })
        assertEquals(listOf("1", "2", "3"), ids())
        assertFalse(recipe()!!.summary.personal.isFavorite)
        assertEquals(Waiting(), waiting())
    }

    @Test
    fun `se crea sin conexión y llega una sola vez, aunque se pierda la respuesta`() = runBlocking {
        pull()
        server.isDown = true
        assertEquals(Saved.Waiting, recipes.save("nueva", Creation(written("Pan")), online = true))
        assertEquals("Pan", title("nueva"))
        // Volver a escribirla antes de mandarla es la misma creación
        val opened = recipe("nueva")!!.detail
        assertEquals(0, opened.version)
        assertEquals(Saved.Waiting, recipes.save("nueva", Edition(written("Pan de molde", 0)), online = false))
        assertEquals(1, waiting().changes)

        server.isDown = false
        server.losesAnswers = true
        assertTrue(recipes.push().stopped is ApiException.Network)
        server.losesAnswers = false
        // Mientras tanto se escribe otra cosa
        recipes.save("nueva", Edition(written("Pan de pueblo", 0)), online = false)
        assertNull(recipes.push().stopped)
        assertEquals("Pan de pueblo", server.recipes.getValue("nueva").summary.title)
        assertEquals(4, server.recipes.size)
        // La línea se escribió sin conexión: se ha entendido al mandarla
        assertEquals(2.0 to "u", sent().ingredients.single().run { quantity to unitId })
        assertEquals("taza", recipe("nueva")!!.detail.ingredients.single().unit?.name)
        assertEquals(Waiting(), waiting())
    }

    @Test
    fun `con conexión se guarda en el servidor, y lo que no vale se dice a quien escribe`() = runBlocking {
        pull()
        assertEquals(Saved.Sent, recipes.save("recipe-1", Edition(written("Otra", 1)), online = true))
        assertEquals("Otra" to 2, recipe()!!.run { summary.title to detail.version })
        server.instead = { if (it.method == "PATCH") invalid("title" to "No vale.") else null }
        val error = runCatching { recipes.save("recipe-1", Edition(written("Mal", 2)), online = true) }.exceptionOrNull()
        assertEquals("No vale.", (error as ApiException.Http).errors["title"]?.single())
        assertEquals("Otra", title())
        // Si alguien la ha cambiado, se pregunta antes de guardarla encima
        server.instead = { null }
        server.put(titled(1, "Suya", version = 7))
        val conflict = runCatching { recipes.save("recipe-1", Edition(written("Mía", 2)), online = true) }.exceptionOrNull()
        assertTrue((conflict as ApiException.Http).isConflict)
        recipes.saveOver("recipe-1", written("Mía", 2))
        assertEquals("Mía" to 8, server.recipes.getValue("recipe-1").run { summary.title to detail.version })
        assertEquals("Mía", title())
        assertEquals(Waiting(), waiting())
    }

    @Test
    fun `quien guarda no espera sin fin`() = runBlocking {
        pull()
        recipes = reopened(patience = 300)
        server.instead = { if (it.method == "PATCH") MockResponse.Builder().headersDelay(20, TimeUnit.SECONDS).build() else null }
        assertEquals(Saved.Waiting, recipes.save("recipe-1", Edition(written("Lenta", 1)), online = true))
        assertEquals("Lenta", title())
        assertEquals(1, waiting().changes)
    }

    @Test
    fun `lo que se ha enviado mientras se editaba no es un conflicto`() = runBlocking {
        pull()
        recipes.save("recipe-1", Edition(written("Una", 1)), online = false)
        // Se vuelve a abrir con la versión que hay, y mientras se escribe sale lo anterior
        val renumbered = async { recipes.renumbered.first() }
        yield()
        recipes.push()
        assertEquals(listOf(1, 2), renumbered.await().run { listOf(from, to) })
        assertEquals(Saved.Sent, recipes.save("recipe-1", Edition(written("Dos", 1)), online = true))
        assertEquals("Dos" to 3, server.recipes.getValue("recipe-1").run { summary.title to detail.version })
        // Tampoco si para entonces ya no hay conexión
        recipes.save("recipe-1", Edition(written("Tres", 3)), online = false)
        recipes.push()
        recipes.save("recipe-1", Edition(written("Cuatro", 3)), online = false)
        recipes.push()
        assertEquals("Cuatro" to 5, server.recipes.getValue("recipe-1").run { summary.title to detail.version })
    }

    /** Se cambia sin conexión la receta 1 mientras otra persona hace [meanwhile]. */
    private suspend fun conflict(meanwhile: () -> Unit) {
        pull()
        recipes.save("recipe-1", Edition(written("Mía", 1)), online = false)
        meanwhile()
        assertEquals(1, recipes.push().sent)
        pull()
        // Se sigue viendo lo escrito aquí hasta que se decida
        assertEquals("Mía", title())
        assertEquals(0, waiting().changes)
        // Y no se vuelve a intentar solo
        val before = server.requests.size
        recipes.push()
        assertEquals(before, server.requests.size)
    }

    @Test
    fun `un conflicto se resuelve con la mía, con la suya o con las dos`() = runBlocking {
        conflict { server.put(titled(1, "Suya")) }
        assertEquals(Reason.Changed, trouble())
        // Sin conexión no se puede, y no se pierde nada
        server.isDown = true
        assertTrue(runCatching { recipes.resolve("recipe-1", Choice.Theirs) }.exceptionOrNull() is ApiException.Network)
        assertEquals("Mía", title())
        server.isDown = false
        assertNull(recipes.resolve("recipe-1", Choice.Mine))
        assertEquals("Mía" to 3, server.recipes.getValue("recipe-1").run { summary.title to detail.version })
        assertEquals(Waiting(), waiting())

        recipes.save("recipe-1", Edition(written("Mía", 3)), online = false)
        server.put(titled(1, "Suya", version = 9))
        recipes.push()
        assertNull(recipes.resolve("recipe-1", Choice.Theirs))
        assertEquals("Suya", title())
        assertEquals(Waiting(), waiting())

        recipes.save("recipe-1", Edition(written("Mía", 9)), online = false)
        server.put(titled(1, "Suya otra vez", version = 10))
        recipes.push()
        val copy = recipes.resolve("recipe-1", Choice.Both("Mía (la mía)"))!!
        assertEquals("Suya otra vez" to "Mía (la mía)", title() to title(copy))
        recipes.push()
        assertEquals("Mía (la mía)", server.recipes.getValue(copy).summary.title)
        assertEquals(Waiting(), waiting())
    }

    @Test
    fun `lo escrito en una receta borrada se conserva hasta decidir`() = runBlocking {
        conflict { server.remove("recipe-1") }
        assertEquals(Reason.Gone, trouble())
        val copy = recipes.resolve("recipe-1", Choice.Both("Mía"))!!
        assertNull(recipe())
        recipes.push()
        assertEquals("Mía", server.recipes.getValue(copy).summary.title)
    }

    @Test
    fun `lo que el servidor no quiere se puede corregir o descartar`() = runBlocking {
        pull()
        recipes.save("nueva", Creation(written("Pan")), online = false)
        recipes.annotate("nueva", FavoriteChange(true))
        server.instead = { if (it.method == "POST" && it.url.encodedPath.endsWith("recipes")) invalid("title" to "Ya hay otra.") else null }
        recipes.push()
        val stuck = waiting().troubles.single()
        assertEquals(listOf(true, Reason.Refused, "Ya hay otra."), listOf(stuck.isNew, stuck.trouble.reason, stuck.trouble.detail))
        // Lo demás de una receta que no se ha creado espera con ella
        assertTrue(server.writes.none { "personal" in it })
        server.instead = { null }
        assertEquals(Saved.Next, recipes.save("nueva", Edition(written("Pan de molde", 0)), online = true))
        assertNull(recipes.push().stopped)
        assertEquals("Pan de molde" to true, server.recipes.getValue("nueva").summary.run { title to personal.isFavorite })

        recipes.save("otra", Creation(written("Mal")), online = false)
        server.instead = { if (it.method == "POST") invalid("title" to "No.") else null }
        recipes.push()
        recipes.resolve("otra", Choice.Theirs)
        assertNull(recipe("otra"))
        assertEquals(Waiting(), waiting())
    }

    @Test
    fun `se borra y se recupera, con conexión o sin ella`() = runBlocking {
        pull()
        recipes.save("recipe-1", Edition(written("Mía", 1)), online = false)
        recipes.delete("recipe-1")
        assertEquals(listOf("2", "3"), ids())
        // Lo que llega no la trae de vuelta, y al deshacerlo vuelve lo que estaba por mandar
        server.put(whole(1))
        pull()
        assertEquals(listOf("2", "3"), ids())
        recipes.restore("recipe-1")
        assertEquals("Mía", title())
        assertEquals(1, waiting().changes)
        assertTrue(server.writes.isEmpty())

        recipes.delete("recipe-2")
        recipes.push()
        assertFalse("recipe-2" in server.recipes)
        recipes.restore("recipe-2")
        assertNotNull(server.recipes["recipe-2"])
        assertEquals("Receta 2", title("recipe-2"))
        // Que ya la hubiera borrado otra persona no es un problema
        server.remove("recipe-3")
        recipes.delete("recipe-3")
        assertEquals(Pushed(1, emptyList(), null), recipes.push())
    }

    @Test
    fun `si contesta otro que no es la API, todo sigue esperando`() = runBlocking {
        pull()
        recipes.save("recipe-1", Edition(written("Mía", 1)), online = false)
        for (status in listOf(200, 404, 511)) {
            server.instead = { MockResponse(status, body = "<html>Entra en la wifi del hotel</html>") }
            assertNotNull(recipes.push().stopped)
            assertEquals(1, waiting().changes)
        }
        server.instead = { problem(503, "unavailable", "Ahora no.") }
        assertNotNull(recipes.push().stopped)
        assertEquals("Mía", title())
        server.instead = { null }
        assertEquals(1, recipes.push().sent)
    }

    @Test
    fun `lo que no se mandó sigue al volver a entrar, y es de quien lo hizo`() = runBlocking {
        pull()
        recipes.save("nueva", Creation(written("Pan")), online = false)
        // El servidor cierra la sesión: la copia se vacía
        cache.clear(keepDrafts = true)
        assertTrue(ids().isEmpty())
        assertEquals(1, waiting().changes)
        // Entra otra persona
        server.instead = { if (it.url.encodedPath.endsWith("/me")) json(ME.replace("u1", "u2")) else null }
        recipes = reopened()
        pull()
        assertEquals(0, recipes.push().sent)
        assertEquals(listOf("1", "2", "3"), ids())
        // Y vuelve la de antes
        server.instead = { null }
        cache.clear(keepDrafts = true)
        recipes = reopened()
        pull()
        assertEquals("Pan", title("nueva"))
        assertEquals(1, recipes.push().sent)
        assertEquals("Pan", server.recipes.getValue("nueva").summary.title)
    }

    @Test
    fun `al salir de la cuenta no queda nada`() = runBlocking {
        pull()
        recipes.annotate("recipe-1", FavoriteChange(true))
        cache.saveDocument(DocumentRow("draft.new", "{}", null))
        recipes.discardWaiting()
        cache.clear()
        assertTrue(ids().isEmpty())
        assertNull(cache.document("draft.new"))
        assertEquals(Waiting(), waiting())
    }

    @Test
    fun `lo que se añade a un catálogo se ve sin volver a pedirlo`() = runBlocking {
        val catalogs = recipes.catalogs
        val headers = mutableListOf<String?>()
        server.instead = {
            headers += it.headers["If-None-Match"]
            when (it.method) {
                "POST" -> json("""{"data":{"id":"s","name":"Sal"}}""", 201)
                else -> json("""{"data":[{"id":"h","name":"Harina"}]}""", etag = "\"uno\"")
            }
        }
        catalogs.ingredients.refresh()
        catalogs.ingredients.refresh()
        catalogs.addIngredient("sal")
        assertEquals(listOf("Harina", "Sal"), catalogs.ingredients.all.first()?.map { it.name })
        catalogs.ingredients.refresh()
        assertEquals(listOf(null, "\"uno\"", null, null), headers)
    }
}
