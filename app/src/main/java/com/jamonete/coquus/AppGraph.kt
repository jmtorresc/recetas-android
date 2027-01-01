package com.jamonete.coquus

import android.content.Context
import com.jamonete.coquus.core.Choice
import com.jamonete.coquus.data.AccountRepository
import com.jamonete.coquus.data.Api
import com.jamonete.coquus.data.Appearance
import com.jamonete.coquus.data.Auth
import com.jamonete.coquus.data.CacheDatabase
import com.jamonete.coquus.data.DeviceNetwork
import com.jamonete.coquus.data.Drafts
import com.jamonete.coquus.data.Kitchen
import com.jamonete.coquus.data.PhotoCache
import com.jamonete.coquus.data.PhotoFiles
import com.jamonete.coquus.data.RecipeRepository
import com.jamonete.coquus.data.SearchHistory
import com.jamonete.coquus.data.SecureStore
import com.jamonete.coquus.data.Session
import com.jamonete.coquus.data.Settings
import com.jamonete.coquus.data.StoredSession
import com.jamonete.coquus.data.Sync
import com.jamonete.coquus.data.SyncWorker
import com.jamonete.coquus.data.TimerAlarms
import com.jamonete.coquus.data.UploadWorker
import com.jamonete.coquus.data.Uploads
import com.jamonete.coquus.data.Vault
import com.jamonete.coquus.data.httpClient
import com.jamonete.coquus.data.sheetsFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Las piezas de la aplicación y cómo se unen, a mano: son pocas y hay una sola de cada. Lo que se
 * lanza en [scope] sigue aunque se cierre la pantalla.
 */
class AppGraph(
    private val context: Context,
    server: String = BuildConfig.SERVER,
    vault: Vault = SecureStore(context),
    database: CacheDatabase = CacheDatabase.open(context),
    enqueueUploads: (AppGraph) -> Unit = { UploadWorker.enqueue(context) },
    enqueueSync: () -> Unit = { SyncWorker.enqueue(context) }
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http = httpClient()
    val settings = Settings(context)

    /** null hasta que se lee, para no empezar con otro tema del elegido. */
    val appearance = settings.appearance.stateIn<Appearance?>(scope, SharingStarted.Eagerly, null)
    val auth = Auth(context, http)
    val session = Session(vault, http)
    val api = Api(http, server, session, ::language)
    private val cache = database.dao()
    val account = AccountRepository(api, cache)
    val recipes = RecipeRepository(api, database, account)
    val alarms = TimerAlarms(context)
    val kitchen = Kitchen(cache, alarms, scope)
    val drafts = Drafts(cache, session, scope)
    val searches = SearchHistory(cache, scope)
    val uploads = Uploads(api, recipes, cache, PhotoFiles(context), scope) { enqueueUploads(this) }
    private val network = DeviceNetwork(context)
    val photoCache = PhotoCache(context, recipes, network)
    val sync = Sync(recipes, uploads, network, scope, enqueueSync) { scope.launch { photoCache.fetchMissing() } }

    /** Si hay algo que se perdería al salir de la cuenta: cambios o fotos que el servidor aún no tiene. */
    val unsent: Flow<Boolean> = combine(recipes.waiting, uploads.unsent) { waiting, photos ->
        photos || waiting.changes > 0 || waiting.troubles.isNotEmpty()
    }

    fun start(): Job = scope.launch {
        // Otra versión puede guardar algo más de cada receta
        if (settings.cacheVersion() != BuildConfig.VERSION_NAME) {
            recipes.startOver()
            settings.setCacheVersion(BuildConfig.VERSION_NAME)
        }
        kitchen.resume()
        session.open()
        listen()
        if (session.state.value is Session.State.SignedIn) uploads.resume(drafts.photos())
        // Si la sesión la cierra el servidor, lo que falta por mandar espera a que vuelva a entrar la misma cuenta
        session.state.collect { if (it is Session.State.SignedOut) kitchen.clear(keepDrafts = true) }
    }

    /** Lo que unas piezas hacen al pasar algo en otras. */
    fun listen() {
        sync.start()
        scope.launch {
            recipes.renumbered.collect {
                kitchen.renumber(it)
                drafts.renumber(it)
            }
        }
    }

    /**
     * Lo que se decide de una receta que el servidor no ha querido, y de las fotos que iban con ella. Si se guarda
     * como otra, devuelve cuál es.
     */
    suspend fun resolve(id: String, choice: Choice): String? {
        val copy = recipes.resolve(id, choice)
        when {
            copy != null -> uploads.move(id, copy)
            choice is Choice.Theirs -> uploads.drop(id)
            else -> uploads.start()
        }
        return copy
    }

    suspend fun signIn(session: StoredSession) {
        settings.setAskWho(false)
        val entering = api.accountOf(session)
        // Lo que quede aquí de otra cuenta no es suyo. Lo que no se llegó a mandar de aquella está a su nombre
        val before = account.last()
        if (before != null && before != entering.id) clear()
        account.save(entering)
        sync.forget()
        this.session.signIn(session)
        uploads.resume(drafts.photos())
    }

    /** Sin conexión también se sale; la sesión del servidor caduca sola si no se le ha podido avisar. */
    fun signOut(): Job = scope.launch {
        settings.setAskWho(true)
        withTimeoutOrNull(5_000) { runCatching { api.signOut() } }
        session.signOut()
        recipes.discardWaiting()
        clear()
        photoCache.clear()
    }

    private suspend fun clear() {
        uploads.clear()
        kitchen.clear()
        // La última ficha en PDF lleva las notas de la cuenta
        withContext(Dispatchers.IO) { context.sheetsFolder().deleteRecursively() }
    }

    /** El idioma en el que se ve la aplicación, de los dos que hay. */
    fun language(): String = if (context.resources.configuration.locales[0].language == "es") "es" else "en"
}
