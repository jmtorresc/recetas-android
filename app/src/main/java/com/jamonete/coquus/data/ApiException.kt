package com.jamonete.coquus.data

import java.io.IOException

/** Por qué no ha salido bien una petición. */
sealed class ApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** No se ha podido llegar al servidor. Lo que contesta otro, como la página de una wifi con registro, es lo mismo. */
    val isOffline get() = this is Network || this is Unreadable

    /**
     * La API ha entendido lo que se le manda y no lo quiere: repetirlo no serviría de nada. Lo demás es que no ha
     * llegado, que no puede ahora o que quien contesta es otro.
     */
    val isRefusal get() = this is Http && code != null && !isPassing && status != 401

    /** Ya no existe en el servidor. */
    val isGone get() = this is Http && (status == 404 || status == 410)

    /** No se ha podido llegar al servidor, o tarda demasiado. */
    class Network(cause: IOException) : ApiException(cause.message ?: "network", cause)

    /**
     * Ha contestado con un error. [detail] viene en el idioma de la aplicación, si es de la API; [errors],
     * qué hay que corregir en cada campo de lo que se ha enviado.
     */
    class Http(val status: Int, val code: String? = null, val detail: String? = null, val errors: Map<String, List<String>> = emptyMap()) :
        ApiException("HTTP $status $code") {
        /** Alguien lo ha cambiado antes, o ya existe. */
        val isConflict get() = code == "conflict"

        /** No es culpa de lo que se ha enviado: más tarde puede salir bien. */
        val isPassing get() = status >= 500 || status == 429 || status == 408
    }

    /** Ha contestado algo que no se entiende: una página de una wifi con registro, por ejemplo. */
    class Unreadable(cause: IllegalArgumentException) : ApiException("unreadable", cause)

    /** Ya no hay sesión: hay que volver a entrar. */
    class SignedOut : ApiException("signed out")
}
