package com.jamonete.coquus.ui.recipes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jamonete.coquus.R
import com.jamonete.coquus.core.FavoriteChange
import com.jamonete.coquus.core.PersonalChange
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.ui.common.ErrorMessage
import com.jamonete.coquus.ui.common.LocalOpenRecipe
import com.jamonete.coquus.ui.common.RecipeCard
import com.jamonete.coquus.ui.common.SyncBanner
import com.jamonete.coquus.ui.common.WindowWidth
import com.jamonete.coquus.ui.common.hasNews
import com.jamonete.coquus.ui.common.paneWidth
import com.jamonete.coquus.ui.common.sideMargin

/** Lo que se puede hacer con las recetas desde cualquier listado. */
data class RecipeActions(
    val open: (id: String) -> Unit,
    val cook: (id: String) -> Unit,
    /** Lo que la cuenta apunta de una receta. */
    val annotate: (id: String, PersonalChange) -> Unit,
    val add: () -> Unit,
    val edit: (id: String) -> Unit,
    val addPhotos: (id: String) -> Unit,
    val duplicate: (id: String) -> Unit,
    /** La ficha en PDF, con las cantidades por ese factor. */
    val export: (RecipeSummary, factor: Double) -> Unit,
    val delete: (RecipeSummary) -> Unit,
    /** Qué hacer con lo que se escribió en una y el servidor no ha querido. */
    val decide: (id: String) -> Unit,
    /** Las recetas que llevan una etiqueta. */
    val openTag: (name: String) -> Unit
)

/** Con su nombre donde cabe. */
@Composable
fun AddRecipeButton(onAdd: () -> Unit) {
    val text = stringResource(R.string.add_recipe)
    if (paneWidth() < WindowWidth.Medium) {
        IconButton(onAdd) { Icon(painterResource(R.drawable.ic_plus), text) }
    } else {
        FilledTonalButton(onAdd, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
            Icon(
                painterResource(R.drawable.ic_plus),
                null,
                Modifier.padding(end = ButtonDefaults.IconSpacing).size(ButtonDefaults.IconSize)
            )
            Text(text)
        }
    }
}

/** El listado de un [RecipeListViewModel]. */
@Composable
fun RecipeGrid(viewModel: RecipeListViewModel, actions: RecipeActions, insets: PaddingValues, empty: @Composable (Modifier) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RecipeGridContent(state, actions, insets, { viewModel.refresh() }, empty)
}

@Composable
fun RecipeGridContent(
    state: RecipeListState,
    actions: RecipeActions,
    insets: PaddingValues,
    onRefresh: () -> Unit,
    empty: @Composable (Modifier) -> Unit
) {
    val (recipes, status, pulled) = state
    val fill = Modifier.fillMaxSize().padding(insets)
    when {
        recipes == null ->
            return status.problem?.let { ErrorMessage(it, onRefresh, fill) } ?: Box(fill, Alignment.Center) { CircularProgressIndicator() }

        recipes.isEmpty() -> return empty(fill)
    }

    val grid = rememberLazyGridState()
    // Delante de las recetas van el aviso, si lo hay, y el recuento
    KeepOpenInView(grid, recipes, before = if (status.hasNews) 2 else 1)
    PullToRefresh(pulled, onRefresh, insets) {
        LazyVerticalGrid(
            columns = recipeColumns(),
            state = grid,
            contentPadding = gridPadding(insets),
            horizontalArrangement = Arrangement.spacedBy(GAP),
            verticalArrangement = Arrangement.spacedBy(GAP),
            modifier = Modifier.fillMaxSize()
        ) {
            if (status.hasNews) fullWidth("status") { SyncBanner(status, onRefresh, actions.decide) }
            fullWidth("count") {
                Text(
                    if (status.complete) pluralStringResource(R.plurals.recipes, recipes.size, recipes.size) else "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            recipeCards(recipes, actions)
            // La primera vez llegan por partes
            if (!status.complete && status.problem == null) {
                fullWidth("more") { Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { CircularProgressIndicator() } }
            }
        }
    }
}

/** Tirar hacia abajo para ponerse al día. El indicador sale por debajo de la barra de arriba. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PullToRefresh(pulled: Boolean, onRefresh: () -> Unit, insets: PaddingValues, content: @Composable () -> Unit) {
    val pull = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = pulled,
        onRefresh = onRefresh,
        state = pull,
        indicator = {
            PullToRefreshDefaults.Indicator(
                pull,
                pulled,
                Modifier.align(Alignment.TopCenter).padding(top = insets.calculateTopPadding())
            )
        }
    ) { content() }
}

/** Al abrir una receta el listado se estrecha y se recoloca: que la abierta no se quede fuera. */
@Composable
fun KeepOpenInView(grid: LazyGridState, recipes: List<RecipeSummary>, before: Int) {
    val open = LocalOpenRecipe.current
    LaunchedEffect(open) {
        val index = recipes.indexOfFirst { it.id == open }
        if (index < 0) return@LaunchedEffect
        // Cuando ya se ha recolocado
        withFrameNanos { }
        val inView = grid.layoutInfo.run {
            visibleItemsInfo.any {
                it.key == open && it.offset.y >= viewportStartOffset && it.offset.y + it.size.height <= viewportEndOffset
            }
        }
        if (!inView) grid.scrollToItem(before + index)
    }
}

fun LazyGridScope.recipeCards(recipes: List<RecipeSummary>, actions: RecipeActions) {
    items(recipes, key = { it.id }, contentType = { "recipe" }) { recipe ->
        RecipeCard(
            recipe,
            onOpen = { actions.open(recipe.id) },
            onCook = { actions.cook(recipe.id) },
            onFavorite = { actions.annotate(recipe.id, FavoriteChange(it)) },
            Modifier.animateItem()
        )
    }
}

fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
    item(key, span = { GridItemSpan(maxLineSpan) }, contentType = key) { content() }
}

/**
 * Dos tarjetas por fila en un móvil; en lo más ancho, las que quepan sin quedarse pequeñas. Con la letra muy
 * grande van menos y más anchas, para que quepan los títulos.
 */
@Composable
fun recipeColumns(): GridCells {
    val width = if (paneWidth() < WindowWidth.Medium) 150.dp else 210.dp
    return GridCells.Adaptive(if (LocalDensity.current.fontScale < 1.5f) width else width * 1.5f)
}

/** El margen de una rejilla que pasa por debajo de las barras. */
@Composable
fun gridPadding(insets: PaddingValues): PaddingValues {
    val direction = LocalLayoutDirection.current
    val side = sideMargin()
    return PaddingValues(
        start = insets.calculateStartPadding(direction) + side,
        top = insets.calculateTopPadding() + 8.dp,
        end = insets.calculateEndPadding(direction) + side,
        // Que el botón flotante no tape la última fila
        bottom = insets.calculateBottomPadding() + 88.dp
    )
}

val GAP = 12.dp
