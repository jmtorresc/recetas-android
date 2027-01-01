package com.jamonete.coquus

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.data.Api
import com.jamonete.coquus.data.ApiException
import com.jamonete.coquus.data.Session
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** La sesión y el cliente de la API: sobre todo, que el token de renovación no se pierda ni se gaste dos veces. */
class SessionTest {
    private val server = MockWebServer()
    private val http = OkHttpClient()
    private val vault = MemoryVault()
    private val session = Session(vault, http)
    private val api by lazy { Api(http, server.address(), session) { "es" } }

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun signedIn(seconds: Long = 900) = runBlocking { session.signIn(server.stored(seconds)) }

    private fun categories(etag: String? = null) = json("""{"data":[]}""", etag = etag)

    @Test
    fun `al arrancar se recupera la sesión guardada`() = runBlocking {
        session.open()
        assertEquals(Session.State.SignedOut(expired = false), session.state.value)

        vault.saved = AppJson.encodeToString(server.stored())
        session.open()
        assertEquals(Session.State.SignedIn(server.config()), session.state.value)
        assertEquals("access-1", session.accessToken())
    }

    @Test
    fun `renueva antes de que caduque y guarda el token nuevo`() = runBlocking {
        signedIn(seconds = 30)
        server.enqueue(tokens(2))
        server.enqueue(categories())
        api.catalog("categories", Category.serializer(), null)
        val form = server.takeRequest().body!!.utf8()
        assertTrue(form, "grant_type=refresh_token" in form && "refresh_token=refresh-1" in form && "client_id=android-id" in form)
        assertEquals("Bearer access-2", server.takeRequest().headers["Authorization"])
        assertEquals("refresh-2", vault.tokens?.refresh)
    }

    @Test
    fun `varias peticiones a la vez renuevan una sola vez`() = runBlocking {
        signedIn(seconds = 0)
        server.enqueue(tokens(2))
        assertEquals(List(8) { "access-2" }, List(8) { async { session.accessToken() } }.awaitAll())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `si nadie espera la renovación, el token nuevo se guarda igual`() = runBlocking {
        signedIn(seconds = 0)
        server.enqueue(tokens(2).newBuilder().headersDelay(300, TimeUnit.MILLISECONDS).build())
        val screen = launch(Dispatchers.IO) { session.accessToken() }
        // La pantalla se cierra con la petición ya en el servidor
        assertEquals("/oauth/token", server.takeRequest().url.encodedPath)
        screen.cancel()
        withTimeout(5_000) { while (vault.tokens?.refresh != "refresh-2") delay(20) }
        assertEquals("access-2", session.accessToken())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `ante un 401 renueva y repite la petición una vez`() = runBlocking {
        signedIn()
        server.enqueue(problem(401, "unauthenticated", "Hay que entrar."))
        server.enqueue(tokens(2))
        server.enqueue(categories())
        assertEquals(emptyList<Category>(), api.catalog("categories", Category.serializer(), null)?.value)
        assertEquals(listOf("Bearer access-1", null, "Bearer access-2"), List(3) { server.takeRequest().headers["Authorization"] })
    }

    @Test
    fun `si el servidor ya no renueva, la sesión ha caducado`() = runBlocking {
        signedIn(seconds = 0)
        server.enqueue(json("""{"error":"invalid_grant","error_description":"The refresh token is invalid."}""", 400))
        assertThrows(ApiException.SignedOut::class.java) { runBlocking { api.catalog("categories", Category.serializer(), null) } }
        assertEquals(Session.State.SignedOut(expired = true), session.state.value)
        assertNull(vault.saved)
    }

    @Test
    fun `si ni el token nuevo vale, la sesión ha caducado`() = runBlocking {
        signedIn()
        server.enqueue(problem(401, "session_closed", "Se ha cerrado."))
        server.enqueue(tokens(2))
        server.enqueue(problem(401, "session_closed", "Se ha cerrado."))
        assertThrows(ApiException.SignedOut::class.java) { runBlocking { api.catalog("categories", Category.serializer(), null) } }
        assertEquals(Session.State.SignedOut(expired = true), session.state.value)
    }

    @Test
    fun `un fallo del servidor o de la red no cierra la sesión`() = runBlocking {
        signedIn(seconds = 0)
        server.enqueue(MockResponse(503))
        val down = assertThrows(ApiException.Http::class.java) { runBlocking { api.catalog("categories", Category.serializer(), null) } }
        assertEquals(503, down.status)
        server.close()
        assertThrows(ApiException.Network::class.java) { runBlocking { api.catalog("categories", Category.serializer(), null) } }
        assertEquals("refresh-1", vault.tokens?.refresh)
        assertEquals(Session.State.SignedIn(server.config()), session.state.value)
    }

    @Test
    fun `pregunta con la huella y un 304 es que no ha cambiado`() = runBlocking {
        signedIn()
        server.enqueue(categories(etag = "\"abc\""))
        assertEquals("\"abc\"", api.catalog("categories", Category.serializer(), null)?.etag)
        server.enqueue(MockResponse(304))
        assertNull(api.catalog("categories", Category.serializer(), "\"abc\""))
        assertNull(server.takeRequest().headers["If-None-Match"])
        assertEquals("\"abc\"", server.takeRequest().headers["If-None-Match"])
    }

    @Test
    fun `los errores traen el código y el texto de la API`() = runBlocking {
        signedIn()
        server.enqueue(problem(404, "not_found", "No existe."))
        val error = assertThrows(ApiException.Http::class.java) { runBlocking { api.recipe("una") } }
        assertEquals(listOf(404, "not_found", "No existe."), listOf(error.status, error.code, error.detail))
    }

    @Test
    fun `las peticiones llevan el idioma y los datos bien escritos`() = runBlocking {
        signedIn()
        server.enqueue(changes(1..1))
        api.changes("ajo & perejil")
        val list = server.takeRequest()
        assertEquals("es", list.headers["Accept-Language"])
        assertEquals("ajo & perejil", list.url.queryParameter("cursor"))

        // Un identificador raro no puede llevar la petición a otra ruta
        server.enqueue(problem(404, "not_found", "No existe."))
        assertThrows(ApiException.Http::class.java) { runBlocking { api.recipe("../me?x=1") } }
        assertEquals("/api/v1/recipes/..%2Fme%3Fx=1", server.takeRequest().url.encodedPath)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { api.recipe("..") } }
        Unit
    }

    @Test
    fun `los tokens no salen en los registros`() {
        assertTrue("access-1" !in server.stored().toString())
    }
}
