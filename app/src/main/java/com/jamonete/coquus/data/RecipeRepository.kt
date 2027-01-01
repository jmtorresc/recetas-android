package com.jamonete.coquus.data

import androidx.room.withTransaction
import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.Change
import com.jamonete.coquus.core.Choice
import com.jamonete.coquus.core.Content
import com.jamonete.coquus.core.Creation
import com.jamonete.coquus.core.Edition
import com.jamonete.coquus.core.Entries
import com.jamonete.coquus.core.ImagesBody
import com.jamonete.coquus.core.IngredientList
import com.jamonete.coquus.core.PersonalChange
import com.jamonete.coquus.core.Photo
import com.jamonete.coquus.core.Reason
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.RecipeDetail
import com.jamonete.coquus.core.RecipeQuery
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.Removal
import com.jamonete.coquus.core.ReportBody
import com.jamonete.coquus.core.Search
import com.jamonete.coquus.core.Tag
import com.jamonete.coquus.core.Trouble
import com.jamonete.coquus.core.Written
import com.jamonete.coquus.core.applyTo
import com.jamonete.coquus.core.fold
import com.jamonete.coquus.core.newId
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/** Hasta dónde se han recibido los cambios. */
@Serializable
data class Received(
    /** Desde dónde seguir; null para pedirlas todas. */
    val cursor: String? = null,
    /** Si alguna vez se han llegado a recibir todas. */
    val complete: Boolean = false,
    /** Cuándo fue la última vez que se recibió todo lo que había. */
    val at: Long? = null
)

/** Dónde ha quedado una receta al guardarla. */
enum class Saved {
    Sent,

    /** En la cola, detrás de algo que aún no se había mandado: sale a continuación. */
    Next,

    /** En la cola, hasta que haya conexión. */
    Waiting
}

/** Un cambio que el servidor no ha aceptado y se ha deshecho. */
data class Refused(val title: String, val error: ApiException)

/** Lo que ha salido de la cola. [stopped]: por qué se ha quedado algo sin mandar. */
data class Pushed(val sent: Int, val refused: List<Refused>, val stopped: ApiException?)

/** Una receta en la que se ha escrito algo que el servidor no ha querido. [isNew]: nunca ha llegado a tenerla. */
data class TroubledRecipe(val id: String, val title: String, val isNew: Boolean, val trouble: Trouble)

/** Lo que el servidor todavía no tiene: los cambios que se mandarán solos y las recetas por las que hay que preguntar. */
data class Waiting(val changes: Int = 0, val recipes: Set<String> = emptySet(), val troubles: List<TroubledRecipe> = emptyList())

/** A una receta que se ha mandado desde la cola le ha cambiado la versión, y no es que la haya cambiado otra persona. */
data class Renumbered(val id: String, val from: Int, val to: Int)

/**
 * Las recetas. Las pantallas leen la copia local, que las tiene todas, y lo que cambia lo cambia ahí: se ve al
 * momento y, si no hay conexión, espera en la cola hasta que la haya (docs/sincronizacion.md). Cuándo se manda y se
 * recibe lo decide [Sync].
 */
class RecipeRepository(
    private val api: Api,
    private val database: CacheDatabase,
    private val accounts: AccountRepository,
    /** Lo que se espera a que conteste el servidor al guardar. Si llegó a guardarse, al repetir el envío se nota. */
    private val patience: Duration = 10.seconds
) {
    private val cache = database.dao()
    private val outbox = Outbox(cache)
    val catalogs = Catalogs(api, cache)

    /**
     * Lo que lee o cambia recetas en el servidor va de uno en uno: si no, una respuesta que se retrasa podría pisar en
     * la copia a otra posterior.
     */
    private val turn = Mutex()

    /** De cada receta y versión enviadas desde la cola, la que tiene ahora: quien la editaba partía de la anterior. */
    private val versions = ConcurrentHashMap<Pair<String, Int>, Int>()
    private val _renumbered = MutableSharedFlow<Renumbered>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val renumbered: SharedFlow<Renumbered> = _renumbered

    private val _queued = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Se ha apuntado algo en la cola: hay que mandarlo. */
    val queued: SharedFlow<Unit> = _queued

    // --- Leer ---

    val received: Flow<Received> =
        cache.watchDocument(RECEIVED).map { row -> row?.let { decode<Received>(it.data) } ?: Received() }.distinctUntilChanged()

    private val complete = received.map { it.complete }.distinctUntilChanged()

    fun list(query: RecipeQuery): Flow<List<RecipeSummary>> = cache.list(query.category, query.favorite)
        .map { rows -> find(rows, query).mapNotNull { decode<RecipeSummary>(it.summary) } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    private fun find(rows: List<ListRow>, query: RecipeQuery): List<ListRow> {
        val byTitle = compareBy<ListRow>({ it.title }, { it.id })
        val order = when (query.sort) {
            RecipeQuery.NEWEST -> compareByDescending<ListRow> { it.createdAt }.thenBy { it.id }

            // Las que nadie ha valorado, al final
            RecipeQuery.BEST_RATED -> compareByDescending<ListRow> { it.average ?: -1.0 }.thenByDescending { it.ratings }.then(byTitle)

            else -> byTitle
        }
        val tag = query.tag?.let(::fold)
        val sorted = rows.filter { row -> tag == null || row.tags.lines().any { fold(it) == tag } }.sortedWith(order)
        if (query.text.isBlank()) return sorted
        val search = Search.of(query.text) ?: return emptyList()
        val found = sorted.mapNotNull { row -> search.score(row.words)?.let { row to it } }
        // Lo que más se parece, primero; a igualdad, siguen por título
        return (if (query.sort == null) found.sortedByDescending { it.second } else found).map { it.first }
    }

    fun recipe(id: String): Flow<Recipe?> = cache.watchRecipe(id).map { it?.read() }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** Las categorías, con las recetas que hay ahora de cada una: el recuento del servidor es de cuando se pidieron. */
    val categories: Flow<List<Category>?> = combine(catalogs.categories.all, cache.counts(), complete) { categories, counts, complete ->
        val recipes = counts.associate { it.category to it.recipes }
        val sorted = categories?.sortedBy { it.position }
        if (complete) sorted?.map { it.copy(recipesCount = recipes[it.slug] ?: 0) } else sorted
    }.distinctUntilChanged()

    /** Las etiquetas que lleva alguna receta, por orden alfabético y con cuántas hay. También las que aún no se han enviado. */
    val tags: Flow<List<Tag>> = cache.tags().map { rows ->
        rows.flatMap { it.lines() }.groupBy(::fold).toSortedMap().map { (_, names) -> Tag(names.first(), recipesCount = names.size) }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** Las fotos de todas las recetas. */
    suspend fun photos(): List<Photo> = cache.details().mapNotNull { decode<RecipeDetail>(it) }.flatMap { it.images }

    /** Lo que aún no tiene el servidor, de la cuenta que ha entrado o de la última que entró. */
    val waiting: Flow<Waiting> = combine(cache.watchChanges(), accounts.account) { rows, account ->
        val owner = account?.id ?: accounts.last()
        waiting(rows.filter { it.owner == owner }.mapNotNull { it.read() })
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    private fun waiting(all: List<Pending>): Waiting {
        val (stuck, ready) = all.partition { it.trouble != null }
        val troubles = stuck.mapNotNull { (_, _, id, change, trouble) ->
            (change as? Content)?.let { TroubledRecipe(id, it.written.body.title, it is Creation, checkNotNull(trouble)) }
        }
        return Waiting(ready.size, ready.map { it.recipeId }.toSet(), troubles)
    }

    /** Las recetas que el servidor no tiene como aquí: se han escrito o se han borrado y falta mandarlo. */
    suspend fun unsent(): Set<String> =
        outbox.all(accounts.id()).filter { it.change is Content || it.change is Removal }.map { it.recipeId }.toSet()

    /** Si hay algo que se pueda mandar. */
    suspend fun hasWaiting(): Boolean = accounts.last()?.let { outbox.all(it) }.orEmpty().any { it.trouble == null }

    // --- Cambiar ---

    /** Lo que la cuenta apunta de una receta: si es favorita, su valoración, sus notas o que la ha cocinado. */
    suspend fun annotate(id: String, change: PersonalChange) = keepForLater(accounts.id(), id, change)

    /**
     * Guarda una receta escrita aquí: en el servidor si [online] y contesta y, si no, en la cola. Si lo que el servidor
     * contesta es que no, no se guarda en ningún sitio y se lanza por qué: quien la escribe aún la tiene delante. Un
     * conflicto es que alguien la ha cambiado; para guardarla encima, [saveOver].
     */
    suspend fun save(id: String, content: Content, online: Boolean): Saved {
        // Antes de nada: si se cierra la sesión a mitad, lo escrito sigue siendo de quien es
        val owner = accounts.id()
        var current = content.with(content.written.withIds())
        if (online && outbox.content(owner, id) != null) {
            // Lo nuevo ocupa el sitio de lo que había
            keepForLater(owner, id, current)
            return Saved.Next
        }
        current = renumber(id, current)
        if (online) {
            try {
                val sent = withTimeoutOrNull(patience) {
                    turn.withLock {
                        // Puede haber cambiado mientras se esperaba el turno
                        current = renumber(id, current)
                        keep(sendContent(id, current))
                    }
                }
                if (sent != null) return Saved.Sent
            } catch (e: ApiException) {
                if (e.isRefusal) throw e
            }
        }
        keepForLater(owner, id, current)
        return Saved.Waiting
    }

    /** Le pone la versión que tiene ahora lo que se empezó a editar, si entre tanto se ha enviado desde aquí. */
    private fun renumber(id: String, content: Content): Content {
        var version = content.written.body.version ?: return content
        while (true) version = versions[id to version] ?: break
        return content.with(content.written.run { copy(body = body.copy(version = version)) })
    }

    private fun Content.with(written: Written): Content = when (this) {
        is Creation -> copy(written = written)
        is Edition -> copy(written = written)
    }

    /** Guarda una receta encima de lo que haya cambiado otra persona. */
    suspend fun saveOver(id: String, written: Written) = turn.withLock { keep(sendOver(id, written)) }

    /** Borra una receta. Se puede recuperar con [restore]. */
    suspend fun delete(id: String) {
        val owner = accounts.id()
        database.withTransaction {
            val recipe = cache.recipe(id)?.read() ?: return@withTransaction
            // Lo que estuviera por mandar ya no hace falta, salvo que se arrepienta
            val replaced = outbox.of(owner, id).map { it.change }
            outbox.forget(owner, id)
            outbox.add(owner, id, Removal(recipe, replaced))
            cache.deleteRecipe(id)
        }
        _queued.tryEmit(Unit)
    }

    /** Recupera una receta borrada, aquí si aún no se había mandado y, si no, en el servidor. */
    suspend fun restore(id: String) {
        if (undoRemoval(id)) return
        // Puede ir de camino: se espera a que llegue
        turn.withLock { if (!undoRemoval(id)) keep(api.restoreRecipe(id)) }
    }

    private suspend fun undoRemoval(id: String): Boolean {
        val owner = accounts.id()
        return database.withTransaction {
            val pending = outbox.removal(owner, id)
            val removal = pending?.change as? Removal ?: return@withTransaction false
            outbox.remove(pending)
            removal.replaced.forEach { outbox.add(owner, id, it) }
            cache.saveRecipe(RecipeRow(removal.recipe))
            true
        }.also { if (it) _queued.tryEmit(Unit) }
    }

    /**
     * Decide qué se hace con lo que el servidor no quiso ([Waiting.troubles]). Hace falta conexión. Si se guarda como
     * otra receta, devuelve su identificador.
     */
    suspend fun resolve(id: String, choice: Choice): String? = turn.withLock {
        val owner = accounts.id()
        val pending = outbox.content(owner, id) ?: return@withLock null
        val written = (pending.change as Content).written
        if (choice is Choice.Mine) {
            val saved = sendOver(id, written)
            database.withTransaction {
                outbox.settle(pending, saved.detail.version)
                keep(saved)
            }
            return@withLock null
        }
        val latest = latest(id)
        val copy = (choice as? Choice.Both)?.let { newId() to Creation(written.asNew(it.title)) }
        copy?.let { (copyId, creation) -> keepForLater(owner, copyId, creation) }
        database.withTransaction {
            outbox.remove(pending)
            keepLatest(owner, id, latest)
        }
        copy?.first
    }

    /** Apunta un cambio en la cola y lo deja hecho en la copia. */
    private suspend fun keepForLater(owner: String, id: String, change: Change) {
        val later = when (change) {
            is Creation -> Creation(change.written.run { copy(body = body.copy(images = null)) })
            is Edition -> Edition(change.written.withoutNewPhotos())
            else -> change
        }
        database.withTransaction {
            outbox.add(owner, id, later)
            later.applyTo(cache.recipe(id)?.read(), id, entries())?.let { cache.saveRecipe(RecipeRow(it)) }
        }
        _queued.tryEmit(Unit)
    }

    /** Guarda una receta del servidor, con lo que haya pendiente de ella encima. */
    private suspend fun keep(recipe: Recipe) {
        val owner = accounts.id()
        database.withTransaction { keep(owner, recipe, outbox.of(owner, recipe.summary.id), entries()) }
    }

    private suspend fun keep(owner: String, recipe: Recipe, pending: List<Pending>, entries: Entries) {
        val id = recipe.summary.id
        val changes = pending.map { it.change }
        val removal = changes.firstNotNullOfOrNull { it as? Removal }
        if (removal != null) {
            // Se apunta cómo está ahora: es lo que volvería al deshacerlo
            removal.replaced.applyTo(recipe, id, entries)?.let { outbox.add(owner, id, removal.copy(recipe = it)) }
            cache.deleteRecipe(id)
        } else {
            changes.applyTo(recipe, id, entries)?.let { cache.saveRecipe(RecipeRow(it)) }
        }
    }

    /**
     * Deja una receta como está en el servidor. Si ya no está, tampoco queda nada por mandar de ella, salvo lo que se
     * haya escrito: por eso se pregunta.
     */
    private suspend fun keepLatest(owner: String, id: String, latest: Recipe?) = database.withTransaction {
        if (latest != null) keep(owner, latest, outbox.of(owner, id), entries()) else forget(owner, id)
    }

    private suspend fun forget(owner: String, id: String) {
        if (outbox.content(owner, id) != null) return
        outbox.forget(owner, id)
        cache.deleteRecipe(id)
    }

    private suspend fun entries() = catalogs.run {
        Entries(categories.known(), sources.known(), tags.known(), units.known())
    }

    // --- Poner de acuerdo la copia y el servidor ---

    /** Manda lo que haya en la cola, en su orden, hasta que se acabe o falle la conexión. */
    suspend fun push(): Pushed = turn.withLock {
        val owner = accounts.id()
        val refused = mutableListOf<Refused>()
        var sent = 0
        var stopped: ApiException? = null
        try {
            while (true) {
                val pending = outbox.next(owner) ?: break
                pushOne(owner, pending)?.let(refused::add)
                sent++
            }
        } catch (e: ApiException) {
            stopped = e
        } finally {
            outbox.rest()
        }
        Pushed(sent, refused, stopped)
    }

    /**
     * Manda un cambio y deja la copia como diga el servidor. Una excepción es que no ha llegado: se queda en la cola. Lo
     * que no acepta sale de ella, menos lo escrito de una receta, que espera una respuesta.
     */
    private suspend fun pushOne(owner: String, pending: Pending): Refused? {
        val id = pending.recipeId
        val refusal = try {
            when (val change = pending.change) {
                is PersonalChange -> {
                    val answer = api.annotate(id, change)
                    database.withTransaction {
                        outbox.settle(pending)
                        savePersonal(owner, id, answer)
                    }
                }

                is Content -> {
                    val saved = sendContent(id, change)
                    val before = change.written.body.version ?: 0
                    val now = saved.detail.version
                    if (now > before) {
                        versions[id to before] = now
                        _renumbered.tryEmit(Renumbered(id, before, now))
                    }
                    database.withTransaction {
                        outbox.settle(pending, now)
                        keep(saved)
                    }
                }

                is Removal -> {
                    api.deleteRecipe(id)
                    outbox.settle(pending)
                }
            }
            return null
        } catch (e: ApiException) {
            if (!e.isRefusal) throw e
            e
        }
        if (pending.change is Content) {
            val reason = when {
                refusal is ApiException.Http && refusal.isConflict -> Reason.Changed
                refusal.isGone -> Reason.Gone
                else -> Reason.Refused
            }
            outbox.setTrouble(pending, Trouble(reason, (refusal as? ApiException.Http)?.reason()))
            return null
        }
        if (pending.change is Removal && refusal.isGone) {
            // Ya la había borrado otra persona, o no se llegó a crear
            outbox.settle(pending)
            return null
        }
        // La copia vuelve a como está en el servidor
        val latest = latest(id)
        database.withTransaction {
            outbox.settle(pending)
            keepLatest(owner, id, latest)
        }
        // Si ya no existe no hay nada que contar: se ve que no está
        return latest?.let { Refused(it.summary.title, refusal) }
    }

    /** Lo que ha dicho de lo primero que no vale o, si no señala nada, en general. */
    private fun ApiException.Http.reason() = errors.values.firstOrNull()?.firstOrNull() ?: detail

    /** Manda lo que se ha escrito de una receta y devuelve cómo queda en el servidor. */
    private suspend fun sendContent(id: String, content: Content): Recipe {
        val written = understood(content.written)
        var body = written.body.copy(id = null)
        if (content is Creation) {
            try {
                return api.createRecipe(body.copy(id = id, version = null))
            } catch (e: ApiException.Http) {
                // Ya se había creado y la respuesta no llegó: es un cambio en lo que se creó
                if (!e.isConflict) throw e
                body = body.copy(version = 1)
            }
        }
        return try {
            api.updateRecipe(id, body)
        } catch (e: ApiException.Http) {
            if (!e.isConflict) throw e
            // Puede que ya se hubiera guardado y la respuesta no llegara
            api.recipe(id).takeIf(written::isIn) ?: throw e
        }
    }

    private suspend fun sendOver(id: String, written: Written): Recipe {
        val ready = understood(written)
        return api.updateRecipe(id, ready.over(api.recipe(id)).body)
    }

    /** Entiende las líneas de ingredientes que se escribieron sin conexión. Las que la API no quiera leer se mandan tal cual. */
    private suspend fun understood(written: Written): Written {
        val lines = written.body.ingredients.toMutableList()
        for (index in written.unread) {
            val line = lines.getOrNull(index) ?: continue
            val read = try {
                api.parseIngredients(line.text).ingredients.firstOrNull()
            } catch (e: ApiException) {
                if (!e.isRefusal) throw e
                null
            } ?: continue
            lines[index] = line.copy(quantity = read.quantity, unitId = read.unitId, ingredientId = read.ingredientId)
        }
        return Written(written.body.copy(ingredients = lines), knownPhotos = written.knownPhotos)
    }

    /** Una receta como está ahora en el servidor, o null si no está. */
    private suspend fun latest(id: String): Recipe? = try {
        api.recipe(id)
    } catch (e: ApiException) {
        if (!e.isGone) throw e
        null
    }

    /**
     * Guarda lo que la API contesta al apuntar algo de la cuenta: solo eso y la media, que es lo que puede haber cambiado.
     * Lo demás de la receta puede estar a medio mandar.
     */
    private suspend fun savePersonal(owner: String, id: String, answer: RecipeSummary) {
        val recipe = cache.recipe(id)?.read() ?: return
        val summary = answer.run {
            recipe.summary.copy(personal = personal, averageRating = averageRating, ratingsCount = ratingsCount)
        }
        val pending = outbox.of(owner, id).map { it.change }.filterIsInstance<PersonalChange>()
        pending.applyTo(recipe.copy(summary = summary), id, Entries())?.let { cache.saveRecipe(RecipeRow(it)) }
    }

    /** Recibe lo que haya cambiado en el servidor, o una parte: hay que repetirlo mientras devuelva true. */
    suspend fun pull(): Boolean = turn.withLock {
        val owner = accounts.id()
        val before = received.first()
        val changes = try {
            api.changes(before.cursor)
        } catch (e: ApiException.Http) {
            if (e.status != 410 || before.cursor == null) throw e
            // Lo recibido ya no sirve para seguir desde ahí. Mientras llegan otra vez, se sigue viendo lo que había
            saveReceived(before.copy(cursor = null))
            return@withLock true
        }
        database.withTransaction {
            // Llegan todas: las que falten al terminar ya no existen
            if (before.cursor == null) cache.doubtAll()
            val pending = outbox.all(owner).groupBy { it.recipeId }
            val entries = entries()
            for (recipe in changes.recipes) keep(owner, recipe, pending[recipe.summary.id].orEmpty(), entries)
            // Lo que se ha escrito de una borrada no se pierde: al mandarlo se preguntará qué hacer
            for (id in changes.deleted) forget(owner, id)
            if (!changes.hasMore) {
                cache.deleteDoubtful(owner)
                showWaiting(pending, entries)
            }
            val now = System.currentTimeMillis()
            saveReceived(Received(changes.cursor, before.complete || !changes.hasMore, if (changes.hasMore) before.at else now))
        }
        changes.hasMore
    }

    /** Las recetas que están en la cola y no en la copia, a la vista. Pasa si la copia se ha vaciado. */
    private suspend fun showWaiting(pending: Map<String, List<Pending>>, entries: Entries) {
        for ((id, changes) in pending) {
            if (changes.none { it.change is Content } || cache.recipe(id) != null) continue
            changes.map { it.change }.applyTo(null, id, entries)?.let { cache.saveRecipe(RecipeRow(it)) }
        }
    }

    private suspend fun saveReceived(received: Received) =
        cache.saveDocument(DocumentRow(RECEIVED, AppJson.encodeToString(received), etag = null))

    /** Con otra versión de la aplicación se vuelve a pedir todo, por si guarda algo más. Lo que había se sigue viendo. */
    suspend fun startOver() = database.withTransaction {
        saveReceived(received.first().copy(cursor = null))
        cache.forgetEtags()
    }

    /** Se olvida de lo que no se ha mandado. */
    suspend fun discardWaiting() {
        accounts.last()?.let { cache.deleteChanges(it) }
    }

    // --- Lo que hace falta al escribir ---

    /** Lo que se entiende de unos ingredientes escritos a mano. No guarda nada. */
    suspend fun parse(text: String): IngredientList = api.parseIngredients(text)

    /** Hace falta conexión: quien denuncia tiene que saber que ha llegado. */
    suspend fun report(id: String, body: ReportBody) = api.report(id, body)

    /** La ficha en PDF, en [into]. Hace falta conexión: la compone el servidor. */
    suspend fun sheet(id: String, factor: Double, into: File) = api.sheet(id, factor, into)

    /** Cambia las fotos de una receta por las que diga [choose], que recibe cómo está ahora. Devuelve cómo quedan. */
    suspend fun setImages(id: String, choose: (RecipeDetail) -> ImagesBody): List<Photo> = turn.withLock {
        val saved = api.setImages(id, choose(api.recipe(id).detail))
        keep(saved)
        saved.detail.images
    }

    private companion object {
        const val RECEIVED = "received"
    }
}
