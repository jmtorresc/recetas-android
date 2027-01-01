package com.jamonete.coquus.ui.recipes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jamonete.coquus.core.RecipeQuery
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.data.RecipeRepository
import com.jamonete.coquus.data.Sync
import com.jamonete.coquus.data.SyncStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Lo que se ve de un listado: null hasta que se sabe. [pulled]: se está poniendo al día porque se ha tirado hacia abajo. */
data class RecipeListState(val recipes: List<RecipeSummary>? = null, val status: SyncStatus = SyncStatus(), val pulled: Boolean = false)

/** Un listado de recetas cualquiera: todas, las favoritas, las de una categoría o las de una búsqueda. */
class RecipeListViewModel(recipes: RecipeRepository, private val sync: Sync, initial: RecipeQuery) : ViewModel() {
    private val query = MutableStateFlow(initial)
    private val pulled = MutableStateFlow(false)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<RecipeListState> =
        combine(query.flatMapLatest(recipes::list), sync.status, pulled) { list, status, pulled ->
            // Mientras llegan la primera vez, que aún no haya ninguna no quiere decir nada
            RecipeListState(list.takeIf { it.isNotEmpty() || status.complete }, status, pulled)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecipeListState())

    /** Cambia lo que se busca. */
    fun show(next: RecipeQuery) {
        query.value = next
    }

    fun refresh() = viewModelScope.launch {
        pulled.value = true
        sync.run()
        pulled.value = false
    }
}
