package com.jamonete.coquus

import android.content.Context
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jamonete.coquus.data.CacheDao
import com.jamonete.coquus.data.CacheDatabase
import com.jamonete.coquus.ui.CookRoute
import com.jamonete.coquus.ui.MainScreen
import com.jamonete.coquus.ui.Shortcut
import com.jamonete.coquus.ui.theme.RecetasTheme
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

const val WAIT_MS = 5_000L

/** La aplicación con la sesión abierta, contra una API de mentira. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-w411dp-h891dp")
abstract class AppHarness {
    @get:Rule
    val compose = createComposeRule()

    protected val server = MockWebServer()
    protected val requests = CopyOnWriteArrayList<String>()

    /** Lo que se ha enviado, en orden. */
    protected val bodies = CopyOnWriteArrayList<String>()

    /** Lo que contesta a las demás peticiones, por delante de lo habitual: null es lo habitual. */
    @Volatile
    protected var writes: (RecordedRequest) -> MockResponse? = { null }

    /** Lo que contesta al sincronizar; se puede cambiar en mitad de una prueba. */
    @Volatile
    protected var recipes: (RecordedRequest) -> MockResponse = { changes(1..4) }

    /** Si no se puede llegar al servidor. */
    @Volatile
    protected var isDown = false

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (isDown) return MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
                val path = request.url.encodedPath.removePrefix("/api/v1/")
                requests += "${request.method} $path ${request.url.query.orEmpty()}".trim()
                if (request.method != "GET") bodies += request.body?.utf8().orEmpty()
                writes(request)?.let { return it }
                return when {
                    path == "categories" -> json(CATEGORIES)
                    path in listOf("sources", "tags", "units", "ingredients") -> json("""{"data":[]}""")
                    path == "me" -> json(ME)
                    path == "sync" -> recipes(request)
                    path.endsWith("/personal") -> favoriteAnswer(1, true)
                    "/cooked" in path -> cookedAnswer(request.method == "POST")
                    path.startsWith("recipes/recipe-") -> recipeAnswer(path.substringAfterLast('-').toInt())
                    else -> problem(404, "not_found", "No existe.")
                }
            }
        }
        server.start()
    }

    @After
    fun stop() = server.close()

    protected lateinit var view: View
    protected lateinit var dao: CacheDao
    protected lateinit var graph: AppGraph
    protected val shortcuts = MutableSharedFlow<Shortcut>(extraBufferCapacity = 1)
    protected val cooking = MutableStateFlow<CookRoute?>(null)

    /** [frame]: dónde se pinta la aplicación, para poder cambiarle el tamaño. */
    protected fun open(setContent: (@Composable () -> Unit) -> Unit = compose::setContent, frame: Frame = { it() }) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, CacheDatabase::class.java).build()
        dao = database.dao()
        // Las fotos se suben al momento, sin esperar a WorkManager
        graph = AppGraph(context, server.address(), MemoryVault(), database, { it.scope.launch { it.uploads.run() } }, enqueueSync = {})
        graph.listen()
        runBlocking { graph.session.signIn(server.stored()) }
        setContent {
            view = LocalView.current
            frame { RecetasTheme { MainScreen(graph, server.config(), shortcuts, cooking) } }
        }
    }

    protected fun tab(label: String) = compose.onNode(hasText(label) and isSelectable())

    protected fun waitFor(text: String) = compose.waitUntil(WAIT_MS) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    protected fun openRecipe2() {
        open()
        waitFor("Receta 1")
        tab("Recetas").performClick()
        waitFor("4 recetas")
        compose.onNodeWithText("Receta 2").performClick()
        waitFor("200 g de harina")
    }

    protected fun waitForRequest(matches: (String) -> Boolean) = compose.waitUntil(WAIT_MS) {
        // Mirar solo la lista no deja avanzar a la pantalla, que es quien hace la petición
        compose.waitForIdle()
        requests.any(matches)
    }

    /** Hasta que se cumpla lo que comprueba [check]. */
    protected fun waitForNode(check: () -> Unit) = compose.waitUntil(WAIT_MS) {
        compose.waitForIdle()
        runCatching(check).isSuccess
    }

    protected fun card(title: String) = compose.onNode(hasText(title) and hasClickAction())

    protected fun waitUntilGone(text: String) = compose.waitUntil(WAIT_MS) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
    }

    protected fun top(text: String) = with(compose.density) {
        compose.onNode(hasText(text) and hasClickAction()).fetchSemanticsNode().boundsInRoot.top.toDp()
    }
}

/** De la última no hay ninguna receta. */
private const val CATEGORIES = """{"data":[
    {"id":"c1","name":"Postres","slug":"postres","icon":"dessert","recipes_count":2},
    {"id":"c2","name":"Carnes","slug":"carnes","icon":"meat","recipes_count":2},
    {"id":"c3","name":"Bebidas","slug":"bebidas","icon":"drink","recipes_count":0}
]}"""

typealias Frame = @Composable (@Composable () -> Unit) -> Unit
