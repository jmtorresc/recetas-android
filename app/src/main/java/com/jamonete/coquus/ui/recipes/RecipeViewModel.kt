package com.jamonete.coquus.ui.recipes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jamonete.coquus.core.Progress
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.data.Kitchen
import com.jamonete.coquus.data.PendingPhotos
import com.jamonete.coquus.data.RecipeRepository
import com.jamonete.coquus.data.Sync
import com.jamonete.coquus.data.SyncStatus
import com.jamonete.coquus.data.Uploads
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * [recipe] es null hasta que se sabe, o si no está. [photos]: las que le faltan de las que se añadieron en este
 * dispositivo.
 */
data class RecipeState(
    val recipe: Recipe? = null,
    val progress: Progress = Progress(),
    val photos: PendingPhotos? = null,
    val status: SyncStatus = SyncStatus()
) {
    /** Ya no existe, o es de antes de borrarla otra persona. */
    val isGone get() = recipe == null && status.complete
}

/** Una receta y cómo va. */
class RecipeViewModel(
    recipes: RecipeRepository,
    private val sync: Sync,
    private val kitchen: Kitchen,
    private val uploads: Uploads,
    private val id: String
) : ViewModel() {
    val state: StateFlow<RecipeState> = combine(
        recipes.recipe(id),
        kitchen.progress(id),
        uploads.pending(id),
        sync.status
    ) { recipe, progress, photos, status ->
        RecipeState(recipe, progress?.takeIf { it.version == recipe?.detail?.version } ?: Progress(), photos, status)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecipeState())

    fun retry() = viewModelScope.launch { sync.run() }

    fun retryPhotos() = uploads.retryFailed(id)

    fun dropPhotos() {
        uploads.dropFailed(id)
    }

    fun update(change: (Progress) -> Progress) {
        state.value.recipe?.run { kitchen.update(id, detail.version, change) }
    }
}
