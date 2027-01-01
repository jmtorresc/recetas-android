package com.jamonete.coquus.data

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Cómo va la sincronización, para contarlo. */
data class SyncStatus(
    /** Si el dispositivo tiene red. */
    val connected: Boolean = true,
    /** Por qué no se pudo la última vez. */
    val problem: ApiException? = null,
    val running: Boolean = false,
    /** Si se han llegado a recibir todas las recetas alguna vez. */
    val complete: Boolean = false,
    /** Cuándo se recibió todo por última vez. */
    val at: Long? = null,
    val waiting: Waiting = Waiting()
) {
    val isOffline get() = !connected || problem?.isOffline == true

    /** Lo escrito en una receta que el servidor no ha querido. */
    fun troubleOf(id: String): TroubledRecipe? = waiting.troubles.find { it.id == id }
}

/**
 * Cuándo se mandan los cambios y se reciben los de los demás; cómo, lo sabe [RecipeRepository]. Lo que se hace va en
 * [scope]: sigue aunque se cierre la pantalla. [schedule] lo deja encargado para cuando haya red, también con la
 * aplicación cerrada, y [onReceived] es lo que se hace al tenerlo todo al día.
 */
class Sync(
    private val recipes: RecipeRepository,
    private val uploads: Uploads,
    private val network: DeviceNetwork,
    private val scope: CoroutineScope,
    private val schedule: () -> Unit,
    private val onReceived: () -> Unit
) {
    private val turn = Mutex()
    private val problem = MutableStateFlow<ApiException?>(null)
    private val running = MutableStateFlow(false)

    /** Cuántas veces seguidas ha fallado. */
    private var failures = 0

    /** Cuándo se acabó por última vez, por el reloj que no se puede cambiar. */
    private var last: Long? = null

    private val _refused = Channel<Refused>(Channel.UNLIMITED)

    /** Los cambios que el servidor no ha aceptado, para avisar de que se han deshecho. */
    val refused: Flow<Refused> = _refused.receiveAsFlow()

    val status: Flow<SyncStatus> =
        combine(network.connected, problem, running, recipes.received, recipes.waiting) { connected, problem, running, received, waiting ->
            SyncStatus(connected, problem, running, received.complete, received.at, waiting)
        }.distinctUntilChanged()

    /** Para no esperar en vano, no para decidir si se puede hacer algo: se hace, y ya se enviará. */
    val isOnline: Boolean get() = network.connected.value && problem.value?.isOffline != true

    /** Lo que se cambia sale en cuanto se puede. */
    fun start(): Job = scope.launch {
        recipes.queued.collect {
            // Por si Android cierra la aplicación antes de que llegue
            schedule()
            run(whole = false)
        }
    }

    /** Mientras se ve la aplicación: al llegar, si hace rato de la última vez; cuando vuelve la red, y cada poco. */
    suspend fun keepUp(): Unit = coroutineScope {
        launch { network.connected.drop(1).filter { it }.collect { run() } }
        if (problem.value != null || last?.let { SystemClock.elapsedRealtime() - it < RECENT_MS } != true) run()
        while (true) {
            delay(if (failures == 0) EVERY_MS else minOf(RETRY_MS shl minOf(failures - 1, MAX_DOUBLINGS), EVERY_MS))
            run()
        }
    }

    /** Entra alguien: lo que se sabía era de la sesión de antes, y puede que de otra cuenta. */
    fun forget() {
        last = null
        failures = 0
        problem.value = null
    }

    /**
     * Manda lo pendiente y, si [whole], recibe lo que haya cambiado. De una en una. Devuelve por qué no se ha podido,
     * si no se ha podido.
     */
    suspend fun run(whole: Boolean = true): ApiException? = scope.async { turn.withLock { exchange(whole) } }.await()

    private suspend fun exchange(whole: Boolean): ApiException? {
        running.value = whole
        val failure = try {
            talk(whole)
        } catch (e: ApiException) {
            e
        } finally {
            running.value = false
        }
        when {
            // De eso se encarga la sesión
            failure is ApiException.SignedOut -> Unit

            failure != null -> {
                failures++
                problem.value = failure
                if (recipes.hasWaiting()) schedule()
            }

            whole -> {
                failures = 0
                problem.value = null
                last = SystemClock.elapsedRealtime()
                onReceived()
            }
        }
        return failure
    }

    private suspend fun talk(whole: Boolean): ApiException? {
        val pushed = recipes.push()
        pushed.refused.forEach { _refused.send(it) }
        if (pushed.sent > 0) {
            // Se ha llegado al servidor. Y una receta recién creada ya puede recibir sus fotos
            problem.value = null
            failures = 0
            uploads.start()
        }
        // Que el servidor falle con un cambio no impide recibir lo demás; sin conexión no hay más que hacer
        val stopped = pushed.stopped
        if (whole && stopped?.isOffline != true && stopped !is ApiException.SignedOut) {
            recipes.catalogs.refresh()
            do {
                val more = recipes.pull()
            } while (more)
        }
        return stopped
    }

    private companion object {
        const val RECENT_MS = 60_000L
        const val EVERY_MS = 5 * 60_000L

        /** Lo que se espera para volver a probar cuando falla. Se dobla cada vez, hasta [EVERY_MS]. */
        const val RETRY_MS = 30_000L
        const val MAX_DOUBLINGS = 4
    }
}
