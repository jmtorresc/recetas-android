package com.jamonete.coquus.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.handwriting.handwritingDetector
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.FavoriteChange
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.data.RecipeRepository
import com.jamonete.coquus.data.Sync
import com.jamonete.coquus.ui.common.ErrorMessage
import com.jamonete.coquus.ui.common.FullMessage
import com.jamonete.coquus.ui.common.RecipeCard
import com.jamonete.coquus.ui.common.ScreenBar
import com.jamonete.coquus.ui.common.SectionTitle
import com.jamonete.coquus.ui.common.SyncBanner
import com.jamonete.coquus.ui.common.TagChip
import com.jamonete.coquus.ui.common.categoryStyle
import com.jamonete.coquus.ui.common.focusOutline
import com.jamonete.coquus.ui.common.hasNews
import com.jamonete.coquus.ui.common.sideMargin
import com.jamonete.coquus.ui.recipes.AddRecipeButton
import com.jamonete.coquus.ui.recipes.GAP
import com.jamonete.coquus.ui.recipes.KeepOpenInView
import com.jamonete.coquus.ui.recipes.PullToRefresh
import com.jamonete.coquus.ui.recipes.RecipeActions
import com.jamonete.coquus.ui.recipes.fullWidth
import com.jamonete.coquus.ui.recipes.gridPadding
import com.jamonete.coquus.ui.recipes.recipeCards
import com.jamonete.coquus.ui.recipes.recipeColumns

/** El buscador, las categorías, las etiquetas, las favoritas y lo último que se ha añadido. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    recipes: RecipeRepository,
    sync: Sync,
    actions: RecipeActions,
    onSearch: () -> Unit,
    onCategory: (Category) -> Unit,
    onAll: () -> Unit,
    onFavorites: () -> Unit
) {
    val home = viewModel { HomeViewModel(recipes, sync) }
    val state by home.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            ScreenBar(
                scroll,
                title = { SearchButton(onSearch, Modifier.padding(end = 8.dp)) },
                actions = { AddRecipeButton(actions.add) }
            )
        }
    ) { insets ->
        HomeContent(state, actions, onCategory, onAll, onFavorites, onRetry = { home.retry() }, onRefresh = { home.refresh() }, insets)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeContent(
    state: HomeState,
    actions: RecipeActions,
    onCategory: (Category) -> Unit,
    onAll: () -> Unit,
    onFavorites: () -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    insets: PaddingValues
) {
    val fill = Modifier.fillMaxSize().padding(insets)
    if (state.newest == null) {
        val problem = state.status.problem
        if (problem != null) {
            ErrorMessage(problem, onRetry, fill)
        } else {
            Box(fill, Alignment.Center) { CircularProgressIndicator() }
        }
        return
    }
    if (state.newest.isEmpty()) return FullMessage(R.drawable.ic_recipes_outline, stringResource(R.string.no_recipes), fill)
    val grid = rememberLazyGridState()
    // Delante de las recetas van el aviso, si lo hay, las categorías con su título, las etiquetas, las favoritas con
    // su título y el título de las recetas
    val before = (if (state.status.hasNews) 1 else 0) + (if (state.categories.isNullOrEmpty()) 0 else 2) +
        (if (state.tags.isEmpty()) 0 else 1) + (if (state.favorites.isEmpty()) 0 else 2) + 1
    KeepOpenInView(grid, state.newest, before)
    PullToRefresh(state.pulled, onRefresh, insets) {
        LazyVerticalGrid(
            columns = recipeColumns(),
            state = grid,
            contentPadding = gridPadding(insets),
            horizontalArrangement = Arrangement.spacedBy(GAP),
            verticalArrangement = Arrangement.spacedBy(GAP),
            modifier = Modifier.fillMaxSize()
        ) {
            if (state.status.hasNews) fullWidth("status") { SyncBanner(state.status, onRetry, actions.decide) }
            if (!state.categories.isNullOrEmpty()) {
                fullWidth("categories-title") { SectionTitle(stringResource(R.string.categories)) }
                fullWidth("categories") {
                    // De borde a borde, para que al deslizar no se corten en el margen
                    val margin = sideMargin()
                    LazyRow(
                        Modifier.bleed(margin),
                        contentPadding = PaddingValues(horizontal = margin),
                        horizontalArrangement = Arrangement.spacedBy(GAP)
                    ) {
                        items(state.categories, key = { it.id }) { CategoryTile(it) { onCategory(it) } }
                    }
                }
            }
            if (state.tags.isNotEmpty()) {
                fullWidth("tags") {
                    val margin = sideMargin()
                    LazyRow(
                        Modifier.bleed(margin),
                        contentPadding = PaddingValues(horizontal = margin),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.tags, key = { it.name }) { TagChip(it.name) { actions.openTag(it.name) } }
                    }
                }
            }
            if (state.favorites.isNotEmpty()) {
                fullWidth("favorites-title") {
                    SectionTitle(stringResource(R.string.nav_favorites)) {
                        TextButton(onFavorites) { Text(stringResource(R.string.see_all)) }
                    }
                }
                fullWidth("favorites") { FavoritesRow(state.favorites, actions) }
            }
            fullWidth("newest-title") {
                SectionTitle(stringResource(R.string.newest)) { TextButton(onAll) { Text(stringResource(R.string.see_all)) } }
            }
            recipeCards(state.newest, actions)
        }
    }
}

/** Una fila de favoritas, que se desliza de lado. Con la letra muy grande, más anchas. */
@Composable
private fun FavoritesRow(favorites: List<RecipeSummary>, actions: RecipeActions) {
    val margin = sideMargin()
    val width = if (LocalDensity.current.fontScale < 1.5f) 170.dp else 255.dp
    LazyRow(
        Modifier.bleed(margin),
        contentPadding = PaddingValues(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(GAP)
    ) {
        items(favorites, key = { it.id }) { recipe ->
            RecipeCard(
                recipe,
                onOpen = { actions.open(recipe.id) },
                onCook = { actions.cook(recipe.id) },
                onFavorite = { actions.annotate(recipe.id, FavoriteChange(it)) },
                Modifier.width(width).animateItem()
            )
        }
    }
}

/** Se sale del margen por los dos lados. */
private fun Modifier.bleed(margin: Dp) = layout { measurable, constraints ->
    val extra = margin.roundToPx() * 2
    val content = measurable.measure(constraints.offset(horizontal = extra))
    layout(content.width - extra, content.height) { content.place(-extra / 2, 0) }
}

/** Parece un campo, pero abre la pantalla de búsqueda. */
@Composable
private fun SearchButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick,
        // Con el lápiz se puede escribir encima: se abre la búsqueda y recoge lo escrito
        modifier.widthIn(max = 560.dp).fillMaxWidth().height(48.dp).handwritingDetector(onClick).semantics { role = Role.Button },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(painterResource(R.drawable.ic_search), null)
            Text(stringResource(R.string.search), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun CategoryTile(category: Category, onClick: () -> Unit) {
    val style = categoryStyle(category.icon)
    val interactions = remember { MutableInteractionSource() }
    Surface(
        onClick,
        Modifier
            .focusOutline(interactions, MaterialTheme.shapes.medium)
            .height(96.dp)
            .widthIn(min = 124.dp, max = 220.dp)
            .semantics { role = Role.Button },
        shape = MaterialTheme.shapes.medium,
        contentColor = Color.White,
        interactionSource = interactions
    ) {
        Column(
            // El texto va donde el degradado todavía es oscuro
            Modifier.background(Brush.linearGradient(listOf(style.start, style.start, style.end))).padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(painterResource(style.icon), null, Modifier.size(32.dp))
            Text(
                category.name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
