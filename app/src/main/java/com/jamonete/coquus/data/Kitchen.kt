package com.jamonete.coquus.data

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Progress
import com.jamonete.coquus.core.StepTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Lo que se está cocinando: por dónde va cada receta y los temporizadores. No sale del dispositivo y va
 * con la copia local, así que se borra con ella. Se guarda en [scope], aunque se cierre la pantalla.
 */
class Kitchen(private val cache: CacheDao, private val alarms: TimerAlarms, private val scope: CoroutineScope) {
    private val mutex = Mutex()

    /** Pasado un rato sin tocarla, la próxima vez se empieza de cero. */
    fun progress(recipeId: String): Flow<Progress?> =
        watch<Map<String, Progress>>(PROGRESS).map { all -> all?.get(recipeId)?.takeIf(::recent) }.distinctUntilChanged()

    fun update(recipeId: String, version: Int, change: (Progress) -> Progress): Job = edit<Map<String, Progress>>(PROGRESS) { saved ->
        val all = saved.orEmpty().filterValues(::recent)
        val current = all[recipeId]?.takeIf { it.version == version } ?: Progress(version)
        val next = change(current).copy(at = System.currentTimeMillis())
        if (next.done.isEmpty() && next.factor == 1.0) all - recipeId else all + (recipeId to next)
    }

    /** En el orden en que acaban. */
    val timers: Flow<List<StepTimer>> = watch<List<StepTimer>>(TIMERS).map { all -> all.orEmpty().sortedBy { it.endsAt } }

    fun start(timer: StepTimer): Job = editTimers { all ->
        alarms.set(timer)
        all.filter { it.id != timer.id } + timer
    }

    /** Un minuto más, desde ahora si ya había acabado. */
    fun extend(timer: StepTimer): Job = editTimers { all ->
        val current = all.find { it.id == timer.id } ?: timer
        val next = current.copy(endsAt = maxOf(current.endsAt, System.currentTimeMillis()) + MINUTE_MS)
        alarms.set(next)
        all.filter { it.id != timer.id } + next
    }

    fun stop(timer: StepTimer): Job = editTimers { all ->
        alarms.cancel(timer)
        all.filter { it.id != timer.id }
    }

    /**
     * Vuelve a poner las alarmas y las notificaciones: un reinicio se las lleva, y sin permiso para avisar no
     * se llegaron a enseñar. Los que nadie atendió hace mucho se olvidan.
     */
    fun resume(): Job = editTimers { all ->
        val now = System.currentTimeMillis()
        all.filter { it.endsAt > now - FORGOTTEN_MS }.onEach { if (it.endsAt > now) alarms.set(it) }
    }

    /** Lo que se cocina ha cambiado de versión porque se ha mandado lo que ya se veía: se sigue por donde se iba. */
    fun renumber(change: Renumbered): Job = edit<Map<String, Progress>>(PROGRESS) { all ->
        all.orEmpty().mapValues { (id, progress) ->
            if (id == change.id && progress.version == change.from) progress.copy(version = change.to) else progress
        }
    }

    suspend fun clear(keepDrafts: Boolean = false) = mutex.withLock {
        read<List<StepTimer>>(TIMERS)?.forEach(alarms::cancel)
        cache.clear(keepDrafts)
    }

    private fun recent(progress: Progress) = System.currentTimeMillis() - progress.at < EXPIRES_MS

    private fun editTimers(change: (List<StepTimer>) -> List<StepTimer>) = edit<List<StepTimer>>(TIMERS) { change(it.orEmpty()) }

    private inline fun <reified T> watch(name: String): Flow<T?> =
        cache.watchDocument(name).map { row -> row?.let { decode<T>(it.data) } }.distinctUntilChanged()

    private suspend inline fun <reified T> read(name: String): T? = cache.document(name)?.let { decode<T>(it.data) }

    private inline fun <reified T> edit(name: String, crossinline change: (T?) -> T): Job = scope.launch {
        mutex.withLock { cache.saveDocument(DocumentRow(name, AppJson.encodeToString(change(read<T>(name))), null)) }
    }

    private companion object {
        const val PROGRESS = "progress"
        const val TIMERS = "timers"
        const val MINUTE_MS = 60_000L
        const val FORGOTTEN_MS = 60 * MINUTE_MS
        const val EXPIRES_MS = 12 * 60 * MINUTE_MS
    }
}
