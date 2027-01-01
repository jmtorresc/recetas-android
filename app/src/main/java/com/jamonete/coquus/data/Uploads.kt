package com.jamonete.coquus.data

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.ImagesBody
import com.jamonete.coquus.core.MAX_PHOTOS
import com.jamonete.coquus.core.PhotoEdit
import com.jamonete.coquus.core.PhotoRow
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.mergedWith
import com.jamonete.coquus.core.toBody
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Por dónde va una foto: se prepara, espera su turno o la conexión, y al final está en el servidor o no ha podido ser. */
enum class UploadStatus { Preparing, Waiting, Sent, Failed }

/** [problem]: lo que ha dicho la API, si ha dicho algo. */
@Serializable
data class LocalPhoto(val status: UploadStatus, val problem: String? = null)

/** [albums]: las recetas ya guardadas que esperan alguna foto, con todas las suyas en su orden. */
@Serializable
data class UploadQueue(val photos: Map<String, LocalPhoto> = emptyMap(), val albums: Map<String, List<PhotoRow>> = emptyMap())

/** Una foto de este dispositivo, para verla. [progress], de 0 a 1, mientras se envía. */
data class Upload(val file: File, val status: UploadStatus, val problem: String? = null, val progress: Float? = null)

/** Lo que le falta a una receta: fotos por subir y fotos que no se han podido subir. */
data class PendingPhotos(val waiting: Int, val failed: Int, val problem: String?)

/**
 * Las fotos que se añaden en este dispositivo. Se suben desde que se eligen, de una en una; si la receta se
 * guarda antes de que acaben, se ponen después en ella. La cola se guarda con los borradores, y la termina
 * [UploadWorker] aunque Android cierre la aplicación. Todo va en el hilo de [scope], que es uno solo.
 *
 * [enqueue] pide que se llame a [run] en cuanto haya conexión.
 */
class Uploads(
    private val api: Api,
    private val recipes: RecipeRepository,
    private val cache: CacheDao,
    val files: PhotoFiles,
    private val scope: CoroutineScope,
    private val enqueue: () -> Unit
) {
    private val queue = MutableStateFlow(UploadQueue())
    private val progress = MutableStateFlow<Pair<String, Float>?>(null)
    private val saving = Mutex()
    private val running = Mutex()
    private val preparing = Mutex()
    private val attaching = Mutex()

    /** Las recetas que se están editando: sus fotos las pone el editor al guardar. */
    private val held = mutableSetOf<String>()

    /** Da las fotos que había. */
    private val loaded = scope.async(start = CoroutineStart.LAZY) {
        val saved = cache.document(NAME)?.let { decode<UploadQueue>(it.data) } ?: UploadQueue()
        // La que se estaba preparando no tiene fichero, y su original ya no se puede leer
        val photos = withContext(Dispatchers.IO) { saved.photos.filter { files.of(it.key).exists() } }
        val albums = saved.albums
            .mapValues { (_, rows) -> rows.filter { it.image != null || it.key in photos } }
            .filterValues { rows -> rows.any { it.image == null } }
        queue.value = UploadQueue(photos, albums)
        photos.keys
    }

    val photos: Flow<Map<String, Upload>> = combine(queue, progress) { queue, progress ->
        queue.photos.mapValues { (id, photo) ->
            Upload(files.of(id), photo.status, photo.problem, progress?.second?.takeIf { progress.first == id })
        }
    }

    fun pending(recipeId: String): Flow<PendingPhotos?> = queue.map { all ->
        val rows = all.albums[recipeId].orEmpty().filter { it.image == null }
        val failed = rows.mapNotNull { all.photos[it.key] }.filter { it.status == UploadStatus.Failed }
        if (rows.isEmpty()) null else PendingPhotos(rows.size - failed.size, failed.size, failed.firstNotNullOfOrNull { it.problem })
    }.distinctUntilChanged()

    fun status(id: String): UploadStatus? = queue.value.photos[id]?.status

    /** Las que ya no hacen falta: se han puesto en su receta, o no eran de nadie. */
    suspend fun missing(rows: List<PhotoRow>): Set<String> {
        loaded.await()
        return rows.filter { it.image == null && status(it.key) == null }.map { it.key }.toSet()
    }

    /** Al arrancar. [drafts] son las fotos de lo que se dejó a medio escribir; las demás ya no son de nadie. */
    suspend fun resume(drafts: Set<String>) {
        // Solo de las que había: mientras tanto se puede haber añadido otra
        forget(loaded.await() - drafts)
        files.keepOnly(queue.value.photos.keys)
        start()
    }

    /**
     * Una foto nueva, de donde diga [source]. Lanza [IOException] si no se puede leer. Sigue aunque se cierre la
     * pantalla: la receta puede haberse guardado ya.
     */
    suspend fun add(id: String, source: Any, edit: PhotoEdit = PhotoEdit()) {
        scope.async { prepare(id, source, edit) }.await()?.let { throw it }
    }

    private suspend fun prepare(id: String, source: Any, edit: PhotoEdit): IOException? {
        loaded.await()
        set(id, LocalPhoto(UploadStatus.Preparing))
        try {
            // De una en una: cada una ocupa mucha memoria
            preparing.withLock { files.write(id, source, edit) }
        } catch (e: IOException) {
            // Si su receta ya se ha guardado, allí se verá que falta
            if (id in awaited()) set(id, LocalPhoto(UploadStatus.Failed)) else forget(listOf(id))
            return e
        }
        if (status(id) == null) {
            // La han quitado mientras tanto
            files.delete(listOf(id))
        } else {
            set(id, LocalPhoto(UploadStatus.Waiting))
            start()
        }
        return null
    }

    fun retry(id: String) = scope.launch {
        if (status(id) != UploadStatus.Failed) return@launch
        set(id, LocalPhoto(UploadStatus.Waiting))
        start()
    }

    /** Las que no se han podido subir de una receta ya guardada: otra vez, o se quedan fuera. */
    fun retryFailed(recipeId: String) = failedOf(recipeId).forEach(::retry)

    fun dropFailed(recipeId: String) = scope.launch {
        val failed = failedOf(recipeId).toSet()
        change { all -> all.withAlbum(recipeId, all.albums[recipeId].orEmpty().filter { it.key !in failed }) }
        forget(failed)
        start()
    }

    private fun failedOf(recipeId: String) =
        queue.value.albums[recipeId].orEmpty().map { it.key }.filter { status(it) == UploadStatus.Failed }

    /** Se olvida de fotos de este dispositivo, menos las que espera una receta ya guardada. */
    suspend fun forget(ids: Collection<String>) {
        val gone = ids.toSet() - awaited()
        change { it.copy(photos = it.photos - gone) }
        files.delete(gone)
    }

    /** Las que tiene que recibir alguna receta ya guardada. */
    private fun awaited() = queue.value.albums.values.flatten().filter { it.image == null }.map { it.key }.toSet()

    // --- Con el editor ---

    /** Se empieza a editar una receta: lo que aún esperaba, si esperaba algo, para seguir con ello. */
    suspend fun hold(recipeId: String): List<PhotoRow>? {
        loaded.await()
        return attaching.withLock {
            held += recipeId
            queue.value.albums[recipeId]
        }
    }

    /** Se ha guardado con estas fotos: de las que aún no tiene se encarga la cola. */
    suspend fun saved(recipe: Recipe, photos: List<PhotoRow>) {
        val id = recipe.summary.id
        val before = queue.value.albums[id].orEmpty()
        change { it.withAlbum(id, photos.mergedWith(recipe.detail.images)) }
        forget((before + photos).map { it.key })
        release(id)
    }

    /** Lo escrito en una receta se ha guardado como otra: las fotos que aún no tenía se van con ella. */
    suspend fun move(recipeId: String, to: String) {
        loaded.await()
        val rows = queue.value.albums[recipeId].orEmpty().filter { it.image == null }
        change { it.withAlbum(recipeId, emptyList()).withAlbum(to, rows) }
        start()
    }

    /** Lo escrito en una receta se ha descartado, y sus fotos nuevas con ello. */
    suspend fun drop(recipeId: String) {
        loaded.await()
        val rows = queue.value.albums[recipeId].orEmpty()
        change { it.withAlbum(recipeId, emptyList()) }
        forget(rows.map { it.key })
    }

    /** Si hay alguna que su receta aún no tiene. */
    val unsent: Flow<Boolean> = queue.map { it.albums.isNotEmpty() }.distinctUntilChanged()

    /** Se deja sin guardar: sus fotos nuevas no son de nadie. */
    fun discard(photos: List<PhotoRow>) = scope.launch { forget(photos.filter { it.image == null }.map { it.key }) }

    /** Se deja de editar. */
    fun release(recipeId: String) {
        held -= recipeId
        start()
    }

    // --- Subir ---

    /** Si ya está en marcha no hace falta avisar: mira la cola hasta que no queda nada. */
    fun start() {
        val next = queue.value.nextPhoto() != null || queue.value.nextAlbum() != null
        if (next && !running.isLocked) enqueue()
    }

    private fun UploadQueue.nextPhoto() = photos.entries.firstOrNull { it.value.status == UploadStatus.Waiting }?.key

    /**
     * Una receta a la que ya no le falta ninguna por subir y tiene alguna que poner. Las de [unsent] esperan: primero
     * tiene que llegar lo que se ha escrito en ellas.
     */
    private fun UploadQueue.nextAlbum(unsent: Set<String> = emptySet()) = albums.entries.firstOrNull { (id, rows) ->
        val local = rows.filter { it.image == null }.map { photos[it.key]?.status }
        id !in held && id !in unsent && UploadStatus.Sent in local && UploadStatus.Waiting !in local && UploadStatus.Preparing !in local
    }?.key

    /** Sube lo que haya en la cola. Devuelve false si hay que volver a intentarlo más tarde. */
    suspend fun run(): Boolean = withContext(scope.coroutineContext.minusKey(Job)) {
        loaded.await()
        running.withLock {
            try {
                while (true) {
                    val photo = queue.value.nextPhoto()
                    if (photo != null) send(photo) else attach(queue.value.nextAlbum(recipes.unsent()) ?: break)
                }
                true
            } catch (e: ApiException) {
                // Sin sesión no hay nada que reintentar: se sigue al volver a entrar
                e is ApiException.SignedOut
            } finally {
                progress.value = null
            }
        }
    }

    private suspend fun send(id: String) {
        if (!files.of(id).exists()) return set(id, LocalPhoto(UploadStatus.Failed))
        val outcome = try {
            progress.value = id to 0f
            api.uploadImage(id, files.of(id)) { progress.value = id to it }
            LocalPhoto(UploadStatus.Sent)
        } catch (e: ApiException.Http) {
            when {
                // Ya había llegado, pero la respuesta no
                e.isConflict -> LocalPhoto(UploadStatus.Sent)

                // Lo segundo, sin código, no lo dice la API. Un 413 puede decirlo quien está delante de ella
                e.isPassing || (e.code == null && e.status != 413) -> throw e

                else -> LocalPhoto(UploadStatus.Failed, e.errors["file"]?.firstOrNull() ?: e.detail)
            }
        }
        // Puede que la hayan quitado mientras se subía: la API borra las que no se usan
        if (status(id) != null) set(id, outcome)
    }

    /** Pone en una receta sus fotos nuevas, sin tocar lo que haya cambiado mientras se subían. */
    private suspend fun attach(recipeId: String) = attaching.withLock {
        val rows = queue.value.albums[recipeId]?.takeIf { recipeId !in held } ?: return@withLock
        val images = try {
            recipes.setImages(recipeId) { detail ->
                val all = rows.mergedWith(detail.images).filter { it.image != null || status(it.key) == UploadStatus.Sent }
                ImagesBody(all.take(MAX_PHOTOS).map { it.toBody() }, detail.version)
            }
        } catch (e: ApiException.Http) {
            // Alguien la ha cambiado en este momento, el servidor no puede ahora o ha contestado otro
            if (e.isConflict || !e.isRefusal) throw e
            if (e.status != 422) {
                // La receta ya no está, o ya no se puede cambiar
                change { it.withAlbum(recipeId, emptyList()) }
                return@withLock forget(rows.map { it.key })
            }
            // Se subieron hace tanto que la API las ha borrado
            rows.filter { it.image == null }.forEach { set(it.key, LocalPhoto(UploadStatus.Failed, e.detail)) }
            return@withLock
        }
        change { it.withAlbum(recipeId, rows.mergedWith(images)) }
        forget(rows.map { it.key })
    }

    // --- La cola ---

    /** Sin fotos por poner, deja de esperar. */
    private fun UploadQueue.withAlbum(recipeId: String, rows: List<PhotoRow>) =
        copy(albums = if (rows.any { it.image == null }) albums + (recipeId to rows) else albums - recipeId)

    private suspend fun set(id: String, photo: LocalPhoto) = change { it.copy(photos = it.photos + (id to photo)) }

    /** Se ve al momento y no se sigue hasta que está guardado. */
    private suspend fun change(transform: (UploadQueue) -> UploadQueue) {
        val next = transform(queue.value)
        if (next == queue.value) return
        queue.value = next
        saving.withLock { cache.saveDocument(DocumentRow(NAME, AppJson.encodeToString(queue.value), etag = null)) }
    }

    /** Al cerrar la sesión: son de quien las hizo. */
    suspend fun clear() {
        loaded.await()
        change { UploadQueue() }
        files.keepOnly(emptySet())
    }

    private companion object {
        /** Con el prefijo de los borradores: tampoco se puede volver a pedir. */
        const val NAME = Drafts.PREFIX + "photos"
    }
}
