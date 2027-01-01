package com.jamonete.coquus.data

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/** Lo que se guarda de una sesión, siempre cifrado ([SecureStore]). */
@Serializable
data class StoredSession(val config: ServerConfig, val tokens: Tokens)

@Serializable
data class Tokens(val access: String, val refresh: String, val expiresAt: Long) {
    /** Con un minuto de margen, para que no caduque por el camino. */
    val expiresSoon: Boolean get() = System.currentTimeMillis() > expiresAt - 60_000

    /** Que no acaben en un registro. */
    override fun toString() = "Tokens(expiresAt=$expiresAt)"
}

/**
 * La sesión OAuth (Api/README.md#oauth). El token de renovación vale una sola vez y usarlo dos veces
 * cierra la sesión, así que se renueva de uno en uno y el nuevo se guarda antes de usarlo.
 */
class Session(private val vault: Vault, private val http: OkHttpClient) {
    sealed interface State {
        data object Loading : State

        /** [expired]: la ha cerrado el servidor, no la persona. */
        data class SignedOut(val expired: Boolean) : State

        data class SignedIn(val config: ServerConfig) : State
    }

    private val lock = Mutex()
    private var stored: StoredSession? = null
    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Al arrancar: la sesión guardada, si la hay. */
    suspend fun open() = lock.withLock {
        stored = withContext(Dispatchers.IO) {
            vault.read()?.let { runCatching { AppJson.decodeFromString<StoredSession>(it) }.getOrNull() }
        }
        publish(expired = false)
    }

    suspend fun signIn(session: StoredSession) = lock.withLock { replace(session, expired = false) }

    suspend fun signOut() = lock.withLock { replace(null, expired = false) }

    /** Un token que sirva. [rejected] es el que la API acaba de rechazar, para no volver a dar el mismo. */
    suspend fun accessToken(rejected: String? = null): String = lock.withLock {
        val current = stored ?: throw ApiException.SignedOut()
        if (current.tokens.access != rejected && !current.tokens.expiresSoon) return current.tokens.access
        // Aunque ya nadie espere la respuesta: el servidor ha gastado el token y hay que guardar el nuevo
        withContext(NonCancellable) { renew(current) }
    }

    /** La API no acepta ni un token recién renovado: la sesión ya no existe. */
    suspend fun expire(token: String) = lock.withLock {
        if (stored?.tokens?.access == token) replace(null, expired = true)
    }

    private suspend fun renew(current: StoredSession): String {
        val tokens = try {
            requestTokens(
                http,
                current.config,
                mapOf("grant_type" to "refresh_token", "refresh_token" to current.tokens.refresh)
            )
        } catch (e: ApiException.Http) {
            if (e.status != 400 && e.status != 401) throw e
            replace(null, expired = true)
            throw ApiException.SignedOut()
        }
        replace(current.copy(tokens = tokens), expired = false)
        return tokens.access
    }

    private suspend fun replace(session: StoredSession?, expired: Boolean) {
        withContext(NonCancellable + Dispatchers.IO) { vault.write(session?.let { AppJson.encodeToString(it) }) }
        stored = session
        publish(expired)
    }

    private fun publish(expired: Boolean) {
        _state.value = stored?.let { State.SignedIn(it.config) } ?: State.SignedOut(expired)
    }
}

@Serializable
private data class TokenResponse(
    @SerialName("access_token") val access: String,
    @SerialName("refresh_token") val refresh: String,
    @SerialName("expires_in") val seconds: Long
)

/** Pide tokens: al volver del navegador, con el código; después, con el de renovación. */
suspend fun requestTokens(http: OkHttpClient, config: ServerConfig, params: Map<String, String>): Tokens {
    val form = FormBody.Builder().add("client_id", config.oauth.clients.android)
    params.forEach { (name, value) -> form.add(name, value) }
    val request = Request.Builder().url(config.oauth.tokenUrl).header("Accept", "application/json").post(form.build())
    val response = http.fetch(request.build()).parse<TokenResponse>()
    return Tokens(response.access, response.refresh, System.currentTimeMillis() + response.seconds * 1000)
}
