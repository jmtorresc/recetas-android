package com.jamonete.coquus.ui.organize

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jamonete.coquus.AppGraph
import com.jamonete.coquus.core.fold
import com.jamonete.coquus.data.ApiException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class Kind { Categories, Tags }

/** Una categoría o una etiqueta. [recipes]: en cuántas recetas está. */
data class Entry(val id: String, val name: String, val recipes: Int, val icon: String? = null)

/** null, lo que todavía no se ha recibido nunca. */
data class OrganizeState(val categories: List<Entry>? = null, val tags: List<Entry>? = null) {
    fun of(kind: Kind): List<Entry>? = if (kind == Kind.Categories) categories else tags
}

/**
 * Las categorías y las etiquetas, que son de todas las cuentas. A diferencia de las recetas, se cambian en el servidor
 * o no se cambian: no pasan por la cola. Lo que se manda va en el ámbito de la aplicación, para que salir de la
 * pantalla no lo deje a medias.
 */
class OrganizeViewModel(private val graph: AppGraph) : ViewModel() {
    private val catalogs = graph.recipes.catalogs

    /** El orden que se ha elegido, por delante del que haya guardado: se ve al momento. */
    private val order = MutableStateFlow<List<String>?>(null)
    private val sorting = Mutex()

    private val _failures = Channel<ApiException>(Channel.UNLIMITED)
    val failures: Flow<ApiException> = _failures.receiveAsFlow()

    val state: StateFlow<OrganizeState> =
        combine(graph.recipes.categories, order, catalogs.tags.all, graph.recipes.tags) { categories, order, tags, used ->
            val counts = used.associate { fold(it.name) to (it.recipesCount ?: 0) }
            OrganizeState(
                categories?.map { Entry(it.id, it.name, it.recipesCount ?: 0, it.icon) }?.inOrder(order),
                tags?.mapNotNull { tag -> tag.id?.let { Entry(it, tag.name, counts[fold(tag.name)] ?: 0) } }?.sortedBy { fold(it.name) }
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OrganizeState())

    init {
        // Lo puede haber cambiado alguien desde la última vez
        graph.scope.launch { graph.sync.run() }
    }

    /** Las que no estaban al ordenar van al final. */
    private fun List<Entry>.inOrder(order: List<String>?) =
        if (order == null) this else sortedBy { entry -> order.indexOf(entry.id).let { if (it < 0) order.size else it } }

    /** Añade una o, con [id], la cambia. Si no se puede, lanza por qué. */
    suspend fun save(kind: Kind, id: String?, name: String, icon: String?) {
        when (kind) {
            Kind.Categories -> if (id == null) catalogs.addCategory(name, icon) else catalogs.updateCategory(id, name, icon)
            Kind.Tags -> if (id == null) catalogs.addTag(name) else catalogs.renameTag(id, name)
        }
        updateRecipes()
    }

    fun delete(kind: Kind, id: String) = attempt {
        if (kind == Kind.Categories) catalogs.deleteCategory(id) else catalogs.deleteTag(id)
        updateRecipes()
    }

    /** Las categorías en su orden de ahora. Lo que se ve puede ir un paso por detrás de [order]. */
    private fun ids(): List<String> {
        val shown = state.value.categories.orEmpty().map { it.id }
        val chosen = order.value ?: return shown
        return chosen.filter { it in shown } + (shown - chosen.toSet())
    }

    /** Pone una categoría en el sitio de otra. No se guarda hasta [saveOrder]. */
    fun move(id: String, to: String) {
        val ids = ids()
        val target = ids.indexOf(to)
        if (target >= 0 && id in ids) order.value = (ids - id).toMutableList().apply { add(target, id) }
    }

    fun moveBy(id: String, by: Int) {
        val ids = ids()
        val to = ids.getOrNull(ids.indexOf(id) + by) ?: return
        move(id, to)
        saveOrder()
    }

    /** De uno en uno: con el teclado se hacen varios seguidos. */
    fun saveOrder() {
        if (order.value == null) return
        attempt {
            sorting.withLock {
                try {
                    order.value?.let { catalogs.sortCategories(it) }
                } catch (e: ApiException) {
                    // Se ve lo que sí se ha guardado
                    order.value = null
                    throw e
                }
            }
        }
    }

    /** Las recetas que lo llevan han cambiado en el servidor. */
    private fun updateRecipes() = graph.scope.launch { graph.sync.run() }

    private fun attempt(work: suspend () -> Unit) {
        graph.scope.launch {
            try {
                work()
            } catch (e: ApiException) {
                _failures.send(e)
            }
        }
    }
}
