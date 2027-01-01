package com.jamonete.coquus.data

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Change
import com.jamonete.coquus.core.Content
import com.jamonete.coquus.core.Creation
import com.jamonete.coquus.core.Edition
import com.jamonete.coquus.core.Removal
import com.jamonete.coquus.core.Trouble

/** Un cambio de la cola. */
data class Pending(val position: Long, val revision: Int, val recipeId: String, val change: Change, val trouble: Trouble?)

/** Lo que no se entienda (lo escribió una versión posterior) se queda guardado, sin tocarlo. */
fun ChangeRow.read(): Pending? = decode<Change>(change)?.let {
    Pending(position, revision, recipeId, it, trouble?.let { text -> decode<Trouble>(text) })
}

/**
 * La cola de lo que se ha cambiado y el servidor todavía no tiene (docs/sincronizacion.md). De cada receta hay como
 * mucho un cambio de cada clase, y se mandan en su orden. Lo que guarda no se puede volver a pedir.
 */
class Outbox(private val cache: CacheDao) {
    /** El que se está mandando ahora. */
    @Volatile
    private var sending: Long? = null

    /** Apunta un cambio. Si ya había otro de lo mismo, ocupa su sitio en la cola. */
    suspend fun add(owner: String, recipeId: String, change: Change) {
        val row = cache.change(owner, recipeId, change.slot)
        val had = row?.read()?.change
        val next = when {
            // Lo que aún no se ha creado se sigue creando, y lo ya cambiado parte de la misma versión
            had is Creation && change is Edition -> Creation(change.written.following(had.written))

            had is Edition && change is Edition -> Edition(change.written.following(had.written))

            else -> change
        }
        cache.saveChange(ChangeRow(row?.position ?: 0, owner, recipeId, change.slot, encode(next), (row?.revision ?: 0) + 1, null))
    }

    /** Todo lo pendiente de una cuenta, en su orden. */
    suspend fun all(owner: String): List<Pending> = cache.changes(owner).mapNotNull { it.read() }

    suspend fun of(owner: String, recipeId: String): List<Pending> = all(owner).filter { it.recipeId == recipeId }

    /** Lo que se ha escrito de una receta, si aún no lo tiene el servidor. */
    suspend fun content(owner: String, recipeId: String): Pending? = cache.change(owner, recipeId, Content.SLOT)?.read()

    /** Su borrado, si aún no se ha mandado ni va de camino. */
    suspend fun removal(owner: String, recipeId: String): Pending? =
        cache.change(owner, recipeId, Removal.SLOT)?.takeIf { it.position != sending }?.read()

    /**
     * El siguiente que se puede mandar. Lo que espera una respuesta de la persona se queda, y con una receta que no se
     * ha llegado a crear, también lo demás que se haya hecho con ella.
     */
    suspend fun next(owner: String): Pending? {
        val all = all(owner)
        val stuck = all.filter { it.trouble != null && it.change is Creation }.map { it.recipeId }.toSet()
        return all.find { it.trouble == null && it.recipeId !in stuck }.also { sending = it?.position }
    }

    /** Ya no se está mandando nada. */
    fun rest() {
        sending = null
    }

    /**
     * El servidor ya tiene un cambio: sale de la cola. Si mientras tanto se ha escrito otra cosa de lo mismo, lo que
     * queda es cambiar lo que se acaba de guardar, con su [version].
     */
    suspend fun settle(sent: Pending, version: Int? = null) {
        if (cache.deleteChange(sent.position, sent.revision) > 0) return
        val left = cache.change(sent.position) ?: return
        val content = left.read()?.change as? Content ?: return
        val next = content.written.run { copy(body = body.copy(version = version)) }
        cache.saveChange(left.copy(change = encode(Edition(next))))
    }

    /** El servidor no lo quiere y hay que preguntar. Si mientras tanto se ha escrito otra cosa, se probará con ella. */
    suspend fun setTrouble(sent: Pending, trouble: Trouble) =
        cache.setTrouble(sent.position, sent.revision, AppJson.encodeToString(trouble))

    suspend fun remove(pending: Pending) = cache.deleteChange(pending.position)

    /** Todo lo de una receta. */
    suspend fun forget(owner: String, recipeId: String) = cache.deleteChanges(owner, recipeId)

    private fun encode(change: Change) = AppJson.encodeToString(Change.serializer(), change)
}
