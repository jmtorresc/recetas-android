package com.jamonete.coquus.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.RecipeQuery
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.Tag
import com.jamonete.coquus.data.RecipeRepository
import com.jamonete.coquus.data.Sync
import com.jamonete.coquus.data.SyncStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** null, lo que todavía no se ha recibido nunca. */
data class HomeState(
    val categories: List<Category>? = null,
    val newest: List<RecipeSummary>? = null,
    val status: SyncStatus = SyncStatus(),
    val tags: List<Tag> = emptyList(),
    val favorites: List<RecipeSummary> = emptyList(),
    val pulled: Boolean = false
)

class HomeViewModel(recipes: RecipeRepository, private val sync: Sync) : ViewModel() {
    private val pulled = MutableStateFlow(false)

    private val shelves = combine(recipes.list(NEWEST), recipes.list(FAVORITES), ::Pair)

    val state: StateFlow<HomeState> = combine(recipes.categories, shelves, sync.status, recipes.tags, pulled) {
            categories,
            (newest, favorites),
            status,
            tags,
            pulled
        ->
        HomeState(
            categories?.filter { it.recipesCount != 0 },
            newest.take(SHOWN).takeIf { it.isNotEmpty() || status.complete },
            status,
            tags,
            favorites.take(SHOWN),
            pulled
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun retry() = viewModelScope.launch { sync.run() }

    /** Se ha tirado hacia abajo. */
    fun refresh() = viewModelScope.launch {
        pulled.value = true
        sync.run()
        pulled.value = false
    }

    private companion object {
        val NEWEST = RecipeQuery(sort = RecipeQuery.NEWEST)
        val FAVORITES = RecipeQuery(favorite = true, sort = RecipeQuery.NEWEST)
        const val SHOWN = 12
    }
}
