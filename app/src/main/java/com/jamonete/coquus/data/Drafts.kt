package com.jamonete.coquus.data

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.RecipeForm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/**
 * Una receta a medio escribir. [version] es la que se estaba cambiando y [id], el que tendrá si es nueva:
 * si se cerró sin saber si se había guardado, repetirlo no la duplica.
 */
@Serializable
data class Draft(val id: String, val version: Int?, val form: RecipeForm)

/**
 * Lo que se está escribiendo, por si Android cierra la aplicación. Va con la copia local y se borra al salir de
 * la cuenta: es de quien lo escribió. Se guarda en [scope], en el orden en que se pide.
 */
class Drafts(private val cache: CacheDao, private val session: Session, private val scope: CoroutineScope) {
    private val mutex = Mutex()

    /** Lo que no se entienda (lo guardó otra versión) es como no tenerlo. */
    suspend fun read(key: String): Draft? = mutex.withLock { cache.document(PREFIX + key)?.let { decode<Draft>(it.data) } }

    fun save(key: String, draft: Draft): Job = edit {
        // Puede llegar cuando ya se ha salido de la cuenta y borrado todo
        if (session.state.value is Session.State.SignedIn) {
            cache.saveDocument(DocumentRow(PREFIX + key, AppJson.encodeToString(draft), etag = null))
        }
    }

    /** Las fotos de este dispositivo que hay en ellos. */
    suspend fun photos(): Set<String> = mutex.withLock {
        cache.documents("$PREFIX%").mapNotNull { decode<Draft>(it.data) }
            .flatMap { it.form.photos.orEmpty() }.filter { it.image == null }.map { it.key }.toSet()
    }

    /** Lo que se escribía partía de una versión que se ha mandado desde aquí: ahora parte de la nueva. */
    fun renumber(change: Renumbered): Job = edit {
        val key = PREFIX + change.id
        val draft = cache.document(key)?.let { decode<Draft>(it.data) }?.takeIf { it.version == change.from } ?: return@edit
        cache.saveDocument(DocumentRow(key, AppJson.encodeToString(draft.copy(version = change.to)), etag = null))
    }

    fun forget(key: String): Job = edit { cache.deleteDocument(PREFIX + key) }

    private fun edit(work: suspend () -> Unit): Job = scope.launch { mutex.withLock { work() } }

    companion object {
        const val PREFIX = "draft."
    }
}
