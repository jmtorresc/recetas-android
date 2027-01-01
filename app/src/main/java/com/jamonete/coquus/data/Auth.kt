package com.jamonete.coquus.data

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.ServerConfig
import kotlinx.serialization.Serializable
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import okhttp3.OkHttpClient

/**
 * Entrada con OAuth 2 (Authorization Code + PKCE S256, Api/README.md#oauth). La contraseña se escribe
 * en la página de la API, abierta en una pestaña del navegador; la aplicación solo recibe un código,
 * por su propio esquema, y lo canjea.
 */
class Auth(private val context: Context, private val http: OkHttpClient) {
    /** Lo que hay que recordar mientras la persona está en el navegador, aunque Android cierre la aplicación. */
    @Serializable
    data class Pending(val config: ServerConfig, val request: String) {
        fun save(): String = AppJson.encodeToString(this)

        companion object {
            fun restore(saved: String): Pending = AppJson.decodeFromString(saved)
        }
    }

    sealed interface Outcome {
        data class Code(val value: String) : Outcome

        /** Ha vuelto sin entrar: ha cerrado la pestaña o ha dicho que no. */
        data object Cancelled : Outcome

        data class Failed(val reason: String?) : Outcome
    }

    /** [askWho]: que pida identificarse aunque el navegador recuerde una sesión. */
    fun prepare(config: ServerConfig, language: String, askWho: Boolean): Pending {
        val endpoints = AuthorizationServiceConfiguration(config.oauth.authorizeUrl.toUri(), config.oauth.tokenUrl.toUri())
        val request = AuthorizationRequest
            .Builder(endpoints, config.oauth.clients.android, ResponseTypeValues.CODE, REDIRECT_URI.toUri())
            .setScopes(config.oauth.scopes)
            .setUiLocales(language)
            .setPrompt(if (askWho) AuthorizationRequest.Prompt.LOGIN else null)
            .build()
        return Pending(config, request.jsonSerializeString())
    }

    /** Lo que abre el navegador. Lanza ActivityNotFoundException si no hay ninguno. */
    fun intent(pending: Pending): Intent {
        val service = AuthorizationService(context)
        try {
            return service.getAuthorizationRequestIntent(AuthorizationRequest.jsonDeserialize(pending.request))
        } finally {
            service.dispose()
        }
    }

    /** Lo que trae la vuelta. AppAuth ya ha comprobado que el `state` es el que se mandó. */
    fun outcome(data: Intent?): Outcome {
        val code = data?.let { AuthorizationResponse.fromIntent(it) }?.authorizationCode
        if (code != null) return Outcome.Code(code)
        val error = data?.let { AuthorizationException.fromIntent(it) }
        return when {
            error == null || error == AuthorizationException.GeneralErrors.USER_CANCELED_AUTH_FLOW -> Outcome.Cancelled
            error.error == "access_denied" -> Outcome.Cancelled
            else -> Outcome.Failed(error.errorDescription ?: error.error)
        }
    }

    suspend fun exchange(pending: Pending, code: String): StoredSession {
        val request = AuthorizationRequest.jsonDeserialize(pending.request)
        val params = mapOf(
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to REDIRECT_URI,
            "code_verifier" to request.codeVerifier.orEmpty(),
            // Con este nombre sale en las sesiones abiertas de la cuenta
            "device_name" to "${Build.MANUFACTURER} ${Build.MODEL}".replaceFirstChar(Char::uppercase)
        )
        return StoredSession(pending.config, requestTokens(http, pending.config, params))
    }

    private companion object {
        const val REDIRECT_URI = "com.jamonete.coquus:/oauth/callback"
    }
}
