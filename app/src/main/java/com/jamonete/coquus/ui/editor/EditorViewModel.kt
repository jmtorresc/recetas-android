package com.jamonete.coquus.ui.editor

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Creation
import com.jamonete.coquus.core.Edition
import com.jamonete.coquus.core.EditorRow
import com.jamonete.coquus.core.GroupRow
import com.jamonete.coquus.core.LineRow
import com.jamonete.coquus.core.MAX_PHOTOS
import com.jamonete.coquus.core.Outgoing
import com.jamonete.coquus.core.PhotoEdit
import com.jamonete.coquus.core.PhotoRow
import com.jamonete.coquus.core.ReadLine
import com.jamonete.coquus.core.RecipeBody
import com.jamonete.coquus.core.RecipeForm
import com.jamonete.coquus.core.StepRow
import com.jamonete.coquus.core.Written
import com.jamonete.coquus.core.asCopy
import com.jamonete.coquus.core.groupName
import com.jamonete.coquus.core.mergedWith
import com.jamonete.coquus.core.newId
import com.jamonete.coquus.core.splitSteps
import com.jamonete.coquus.core.toForm
import com.jamonete.coquus.core.toRequest
import com.jamonete.coquus.core.toRows
import com.jamonete.coquus.data.ApiException
import com.jamonete.coquus.data.Draft
import com.jamonete.coquus.data.Drafts
import com.jamonete.coquus.data.RecipeRepository
import com.jamonete.coquus.data.Saved
import com.jamonete.coquus.data.Sync
import com.jamonete.coquus.data.UploadStatus
import com.jamonete.coquus.data.Uploads
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Lo que pasa una vez y la pantalla tiene que atender. */
sealed interface EditorEvent {
    /** [waiting]: está guardada aquí, a la espera de que haya conexión. */
    data class Saved(val id: String, val waiting: Boolean) : EditorEvent

    data class Failed(val error: ApiException) : EditorEvent

    /** Un aviso; [number], si lleva alguno. */
    data class Notice(@param:StringRes val text: Int, val number: Int = 0) : EditorEvent
}

/**
 * Escribir una receta: nueva, la que se cambia ([id]) o una copia suya ([copyTitle] le pone el nombre).
 * [toPhotos] es para empezar por las fotos. [restored] es que esta pantalla ya estaba abierta y Android cerró
 * la aplicación: se sigue sin más por donde se iba.
 */
class EditorViewModel(
    private val recipes: RecipeRepository,
    private val sync: Sync,
    private val drafts: Drafts,
    private val uploads: Uploads,
    private val id: String?,
    private val copyTitle: ((String) -> String)?,
    toPhotos: Boolean,
    private val restored: Boolean
) : ViewModel() {
    private val editing = id != null && copyTitle == null
    private val draftKey = if (copyTitle != null) "copy-$id" else id ?: "new"

    /** null hasta que se sabe qué hay que enseñar. Es estado de Compose: lo escrito tiene que verse en el mismo instante. */
    var form by mutableStateOf<RecipeForm?>(null)
        private set

    /** La receta que se quería cambiar no está. */
    var missing by mutableStateOf(false)
        private set

    /** Se ha recuperado un borrador. */
    var recovered by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set

    /** Alguien ha cambiado la receta mientras se editaba. */
    var conflict by mutableStateOf(false)
        private set

    /** Qué hay que corregir en cada campo o en cada fila. */
    var errors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** Se ha intentado guardar sin título. */
    var untitled by mutableStateOf(false)
        private set

    /** El campo o la fila a la que hay que ir. */
    var focus by mutableStateOf<String?>(null)
        private set

    private val _events = Channel<EditorEvent>(Channel.UNLIMITED)
    val events: Flow<EditorEvent> = _events.receiveAsFlow()

    /** Lo que se enviaría sin cambiar nada; null si no se sabe, porque se viene de un borrador. */
    private var original by mutableStateOf<RecipeBody?>(null)
    private var version: Int? = null

    /** Las fotos que ya eran de la receta al empezar. */
    private var knownPhotos = emptyList<String>()
    private var createdId = newId()
    private var finished = false
    private var draftJob: Job? = null

    /** Si hay algo que se perdería al salir. */
    val dirty by derivedStateOf { form?.let { it.toRequest().body != original } ?: false }

    init {
        if (toPhotos && !restored) focus = PHOTOS
        viewModelScope.launch {
            val draft = drafts.read(draftKey)
            if (draft == null) return@launch start()
            version = draft.version
            createdId = draft.id
            recovered = !restored
            val images = id?.takeIf { editing }?.let { recipes.recipe(it).first()?.detail?.images }.orEmpty()
            knownPhotos = (images.map { it.id } + draft.form.photos.orEmpty().filter { it.image != null }.map { it.key }).distinct()
            form = draft.form.copy(photos = recoveredPhotos(draft.form.photos))
        }
        // Se ha mandado lo que se guardó antes de esta: ahora se parte de ello
        viewModelScope.launch { recipes.renumbered.collect { if (it.id == id && it.from == version) version = it.to } }
    }

    private suspend fun start() {
        val first = if (id == null) RecipeForm(photos = emptyList()) else read(id) ?: return
        original = first.toRequest().body
        form = first
        if (id == null && !restored) focus = TITLE
    }

    private suspend fun read(id: String): RecipeForm? {
        // Puede que se guardara con fotos que aún están por subir
        val waiting = if (editing) uploads.hold(id) else null
        val recipe = recipes.recipe(id).first()
        if (recipe == null) {
            missing = true
            return null
        }
        val saved = recipe.toForm()
        copyTitle?.let { return saved.asCopy(it(recipe.summary.title)) }
        version = recipe.detail.version
        knownPhotos = recipe.detail.images.map { it.id }
        return saved.copy(photos = waiting?.mergedWith(recipe.detail.images) ?: saved.photos)
    }

    /** Las fotos de un borrador: alguna puede haber llegado ya a la receta, y de otra puede no quedar nada. */
    private suspend fun recoveredPhotos(photos: List<PhotoRow>?): List<PhotoRow>? {
        if (editing) uploads.hold(checkNotNull(id))
        if (photos == null) return if (editing) null else emptyList()
        val missing = uploads.missing(photos)
        if (missing.isEmpty()) return photos
        val images = id?.let { recipes.recipe(it).first()?.detail?.images }.orEmpty().associateBy { it.id }
        return photos.mapNotNull { row -> if (row.key in missing) images[row.key]?.let { row.copy(image = it) } else row }
    }

    // --- Escribir ---

    /** Un error deja de verse en cuanto se corrige lo que señala. */
    fun change(transform: (RecipeForm) -> RecipeForm) {
        // Lo que se cambiara mientras se guarda se perdería
        if (!saving) edit(transform)
    }

    private fun edit(transform: (RecipeForm) -> RecipeForm) {
        val before = form ?: return
        val after = transform(before)
        if (after == before) return
        form = after
        if (errors.isNotEmpty()) errors = errors.filterKeys { after.valueOf(it) == before.valueOf(it) }
        draftJob?.cancel()
        draftJob = viewModelScope.launch {
            delay(DRAFT_PAUSE_MS)
            keepDraft()
        }
    }

    fun focused() {
        focus = null
    }

    /** Al terminar una línea: «Para la masa:» es un grupo, y lo demás se intenta entender. */
    fun finish(key: String) {
        val line = form?.line(key) ?: return
        val group = groupName(line.text)
        if (group != null) change { it.changeLine(key) { GroupRow(group, key) } } else viewModelScope.launch { understand(line) }
    }

    /** Lo que se está preguntando de cada línea: al pasar a otra se termina dos veces, con Intro y al irse. */
    private val asking = mutableMapOf<Pair<String, String>, Job>()

    /**
     * Pone al día la cantidad, la unidad y el ingrediente de una línea si su texto ha cambiado. Los que
     * tenía se quitan antes de preguntar: ya no son los suyos. Si falla, se vuelve a intentar al guardar.
     */
    private suspend fun understand(line: LineRow) {
        if (line.isRead) return
        val text = line.text.trim()
        val question = line.key to text
        asking[question]?.let { return it.join() }
        edit { it.changeLine(line.key) { row -> row.copy(quantity = null, unitId = null, ingredientId = null) } }
        if (text.isEmpty()) return
        val job = viewModelScope.launch {
            val found = try {
                recipes.parse(text).ingredients.firstOrNull()
            } catch (_: ApiException) {
                null
            } finally {
                asking -= question
            }
            if (found != null) edit { it.changeLine(line.key) { row -> row.understood(text, found) } }
        }
        if (job.isActive) asking[question] = job
        job.join()
    }

    /** Si se ha seguido escribiendo, o se ha corregido a mano, lo que llega ya no vale. */
    private fun LineRow.understood(asked: String, found: ReadLine) = if (text.trim() != asked || read.trim() == asked) {
        this
    } else {
        copy(read = asked, quantity = found.quantity, unitId = found.unitId, ingredientId = found.ingredientId)
    }

    /** Intro: a la fila siguiente, que se crea si no hay ya una en blanco. */
    fun next(key: String) {
        val rows = form?.rowsWith(key).orEmpty()
        val at = rows.indexOfFirst { it.key == key }
        val after = rows.getOrNull(at + 1)
        finish(key)
        when {
            at < 0 || rows[at].content.isBlank() -> return
            after?.content?.isBlank() == true -> focus = after.key
            else -> add(if (rows[at] is StepRow) StepRow() else LineRow(), key)
        }
    }

    /** Una fila nueva detrás de otra o, sin [after], al final. Si allí ya hay una igual en blanco, vale esa. */
    fun add(row: EditorRow, after: String? = null) {
        val last = form?.rowsLike(row)?.lastOrNull()?.takeIf { after == null && it.content.isBlank() && it::class == row::class }
        if (last == null) change { it.with(row, after) }
        focus = (last ?: row).key
    }

    /** Retroceso en una fila en blanco: se quita y se sigue por la de antes. */
    fun removeBlank(key: String) {
        val rows = form?.rowsWith(key).orEmpty()
        if (rows.size < 2) return
        val at = rows.indexOfFirst { it.key == key }
        change { it.without(key) }
        focus = (rows.getOrNull(at - 1) ?: rows[1]).key
    }

    /** Una lista de ingredientes pegada o soltada: cada uno va a su línea, detrás de [after] o al final. */
    suspend fun addList(text: String, after: String? = null) {
        val list = recipes.parse(text)
        val rows = list.toRows()
        change {
            it.addIngredients(rows, after).copy(
                servings = it.servings ?: list.servings,
                description = (listOf(it.description.trim()) + list.notes).filter(String::isNotEmpty).joinToString("\n")
            )
        }
    }

    /** Lo mismo desde una fila, donde no hay quien espere: si falla, el texto se queda en ella. */
    fun dropList(text: String, after: String?) {
        viewModelScope.launch {
            try {
                addList(text, after)
            } catch (e: ApiException) {
                _events.send(EditorEvent.Failed(e))
                change { it.addIngredients(text.lines().filter(String::isNotBlank).map { line -> LineRow(line.trim(), read = "") }, after) }
            }
        }
    }

    fun addSteps(text: String, after: String? = null) = change { it.addSteps(splitSteps(text).map { step -> StepRow(step) }, after) }

    // --- Las fotos ---

    /** De dónde han salido las que se han añadido desde que se abrió. */
    private val originals = mutableMapOf<String, Original>()

    /** Cuántas caben todavía. */
    val room get() = MAX_PHOTOS - form?.photos.orEmpty().size

    fun addPhotos(sources: List<Uri>) {
        viewModelScope.launch {
            // Mientras se hacía la foto, Android puede haber cerrado la aplicación: se espera al borrador
            snapshotFlow { form }.filterNotNull().first()
            if (saving || form?.photos == null) return@launch
            if (sources.size > room) _events.send(EditorEvent.Notice(R.string.photos_full, MAX_PHOTOS))
            val added = sources.take(room).map { PhotoRow() to Original(it) }
            change { form -> added.fold(form) { all, (row, _) -> all.with(row, null) } }
            focus = added.lastOrNull()?.first?.key ?: PHOTOS
            added.forEach { (row, original) -> launch { readPhoto(row, original) } }
        }
    }

    /** Si no se puede leer, vuelve la que hubiera [before]. */
    private suspend fun readPhoto(row: PhotoRow, original: Original, before: PhotoRow? = null) {
        originals[row.key] = original
        try {
            uploads.add(row.key, original.source, original.edit)
            if (before != null) forgetPhoto(before)
        } catch (_: IOException) {
            edit { if (before != null) it.changePhoto(row.key) { before } else it.without(row.key) }
            _events.send(EditorEvent.Notice(R.string.photo_unreadable))
        }
    }

    private suspend fun forgetPhoto(row: PhotoRow) {
        if (row.image == null) uploads.forget(listOf(row.key))
    }

    /** Desde dónde se recorta: la que se eligió, el fichero que queda de ella o la del servidor. */
    fun original(key: String): Original? {
        val row = photo(key) ?: return null
        return originals[key] ?: Original(row.image?.urls?.large ?: uploads.files.of(key))
    }

    /** La recortada es otra foto, que ocupa el sitio de la que había. */
    fun cropPhoto(key: String, edit: PhotoEdit) {
        val before = photo(key)
        val original = original(key)
        if (saving || before == null || original == null || edit == original.edit) return
        val row = PhotoRow(before.alt)
        change { it.changePhoto(key) { row } }
        viewModelScope.launch { readPhoto(row, Original(original.source, edit), before) }
    }

    fun removePhoto(key: String) {
        val row = photo(key)
        if (saving || row == null) return
        change { it.without(key) }
        viewModelScope.launch { forgetPhoto(row) }
    }

    fun retryPhoto(key: String) {
        uploads.retry(key)
    }

    private fun photo(key: String) = form?.photos?.find { it.key == key }

    // --- Guardar ---

    /** [overwrite]: encima de lo que otra persona haya cambiado mientras tanto. */
    fun save(overwrite: Boolean = false) {
        val current = form
        if (saving || current == null) return
        conflict = false
        if (current.title.isBlank()) {
            untitled = true
            focus = TITLE
            return
        }
        // Las que aún se están subiendo no hacen esperar: se ponen después en la receta
        val unsent = current.photos.orEmpty().find { it.image == null && uploads.status(it.key) == UploadStatus.Failed }
        if (unsent != null) {
            focus = unsent.key
            _events.trySend(EditorEvent.Notice(R.string.photos_unsent))
            return
        }
        saving = true
        viewModelScope.launch {
            var sent: Outgoing? = null
            try {
                val online = understandAll(current)
                val form = checkNotNull(form)
                sent = form.toRequest { it.image != null || uploads.status(it.key) == UploadStatus.Sent }
                val saved = send(sent, overwrite, online)
                val target = if (editing) checkNotNull(id) else createdId
                form.photos?.let { photos -> recipes.recipe(target).first()?.let { uploads.saved(it, photos) } }
                close()
                _events.send(EditorEvent.Saved(target, saved == Saved.Waiting))
            } catch (e: ApiException) {
                failed(e, sent)
            } finally {
                saving = false
            }
        }
    }

    /**
     * Las líneas que falten por entender, sin esperar demasiado: las que no lleguen se leen al mandar la receta.
     * Devuelve si merece la pena esperar después al servidor.
     */
    private suspend fun understandAll(form: RecipeForm): Boolean {
        val lines = form.ingredients.filterIsInstance<LineRow>().filterNot { it.isRead }
        if (!sync.isOnline || lines.isEmpty()) return sync.isOnline
        return withTimeoutOrNull(PATIENCE_MS) { coroutineScope { lines.map { async { understand(it) } }.awaitAll() } } != null
    }

    private suspend fun send(sent: Outgoing, overwrite: Boolean, online: Boolean): Saved {
        val written = Written(if (editing) sent.body.copy(version = version) else sent.body, sent.unread, knownPhotos)
        if (!editing) return recipes.save(createdId, Creation(written), online)
        val id = checkNotNull(id)
        if (!overwrite) return recipes.save(id, Edition(written), online)
        recipes.saveOver(id, written)
        return Saved.Sent
    }

    private suspend fun failed(error: ApiException, sent: Outgoing?) {
        if (error is ApiException.Http && error.isConflict && editing) {
            conflict = true
        } else if (error is ApiException.Http && error.errors.isNotEmpty() && sent != null) {
            errors =
                error.errors.entries.groupBy({ sent.fieldOf(it.key) }, { it.value }).mapValues { it.value.flatten().joinToString("\n") }
            focus = errors.keys.first()
        } else {
            _events.send(EditorEvent.Failed(error))
        }
    }

    fun cancelConflict() {
        conflict = false
    }

    // --- El borrador ---

    /** También al dejar de verse la aplicación: después, Android puede cerrarla sin avisar. */
    fun keepDraft() {
        val current = form
        if (finished || current == null) return
        if (dirty) drafts.save(draftKey, Draft(createdId, version, current)) else drafts.forget(draftKey)
    }

    /** Se sale sin guardar, porque así se ha elegido. */
    fun leave() {
        close()
        discardPhotos()
    }

    private fun close() {
        finished = true
        draftJob?.cancel()
        drafts.forget(draftKey)
    }

    private fun discardPhotos() {
        form?.photos?.let(uploads::discard)
        originals.clear()
    }

    override fun onCleared() {
        if (editing) uploads.release(checkNotNull(id))
    }

    fun discardDraft() {
        draftJob?.cancel()
        drafts.forget(draftKey)
        discardPhotos()
        recovered = false
        errors = emptyMap()
        untitled = false
        form = null
        viewModelScope.launch { start() }
    }

    private companion object {
        const val DRAFT_PAUSE_MS = 500L
        const val PATIENCE_MS = 10_000L
    }
}

const val TITLE = "title"

private fun RecipeForm.line(key: String) = ingredients.find { it.key == key } as? LineRow

/** Lo que hay en un campo, con el nombre que le da la API, o en una fila. */
private fun RecipeForm.valueOf(field: String): Any? = when (field) {
    TITLE -> title
    "description" -> description
    "servings" -> servings
    "prep_minutes" -> prepMinutes
    "cook_minutes" -> cookMinutes
    "difficulty" -> difficulty
    "category_id" -> categoryId
    "source_id" -> sourceId
    "tags" -> allTags
    "ingredients" -> ingredients
    "steps" -> steps
    PHOTOS -> photos
    else -> rowsWith(field).find { it.key == field }
}
