package com.jamonete.coquus.ui

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.jamonete.coquus.AppGraph
import com.jamonete.coquus.R
import com.jamonete.coquus.core.CookedChange
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.ServerConfig
import com.jamonete.coquus.data.ApiException
import com.jamonete.coquus.data.SyncStatus
import com.jamonete.coquus.ui.account.AccountScreen
import com.jamonete.coquus.ui.account.LicensesScreen
import com.jamonete.coquus.ui.common.FitText
import com.jamonete.coquus.ui.common.ListDetail
import com.jamonete.coquus.ui.common.TroubleDialog
import com.jamonete.coquus.ui.common.WindowWidth
import com.jamonete.coquus.ui.common.errorText
import com.jamonete.coquus.ui.common.windowWidth
import com.jamonete.coquus.ui.editor.EditorScreen
import com.jamonete.coquus.ui.home.HomeScreen
import com.jamonete.coquus.ui.organize.OrganizeScreen
import com.jamonete.coquus.ui.recipes.CookScreen
import com.jamonete.coquus.ui.recipes.FavoritesScreen
import com.jamonete.coquus.ui.recipes.RecipeActions
import com.jamonete.coquus.ui.recipes.RecipeScreen
import com.jamonete.coquus.ui.recipes.RecipesScreen
import com.jamonete.coquus.ui.recipes.SearchScreen
import com.jamonete.coquus.ui.recipes.shareSheet
import com.jamonete.coquus.ui.recipes.today
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object RecipesRoute

@Serializable
data object FavoritesRoute

@Serializable
data object AccountRoute

@Serializable
data object SearchRoute

@Serializable
data class CategoryRoute(val slug: String, val name: String)

@Serializable
data class TagRoute(val name: String)

/** Las categorías y las etiquetas, para quien administra. */
@Serializable
data object OrganizeRoute

@Serializable
data object LicensesRoute

/** [step]: el paso por el que se empieza, desde 1; 0, por donde se iba. */
@Serializable
data class CookRoute(val id: String, val step: Int = 0)

/** Escribir una receta: nueva, la que se cambia ([id]) o una copia suya. [photos]: empezando por las fotos. */
@Serializable
data class EditorRoute(val id: String? = null, val copy: Boolean = false, val photos: Boolean = false)

/** Las secciones de la barra. Cada una conserva lo que tuviera abierto al ir a otra y volver. */
private enum class Tab(
    val route: Any,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    @param:DrawableRes val selectedIcon: Int
) {
    Home(HomeRoute, R.string.nav_home, R.drawable.ic_home_outline, R.drawable.ic_home),
    Recipes(RecipesRoute, R.string.nav_recipes, R.drawable.ic_recipes_outline, R.drawable.ic_recipes),
    Favorites(FavoritesRoute, R.string.nav_favorites, R.drawable.ic_favorite_outline, R.drawable.ic_favorite),
    Account(AccountRoute, R.string.nav_account, R.drawable.ic_person_outline, R.drawable.ic_person)
}

/** Los atajos de un teclado físico, que recoge MainActivity esté donde esté el foco. */
enum class Shortcut { Search, New, Save, Home, Recipes, Favorites, Account }

/**
 * El armazón con la sesión abierta: la barra, abajo en un móvil y a un lado desde 600 dp, y la pantalla.
 * [cooking] es lo que pide abrir la notificación de un temporizador.
 */
@Composable
fun MainScreen(
    graph: AppGraph,
    config: ServerConfig,
    shortcuts: Flow<Shortcut> = emptyFlow(),
    cooking: MutableStateFlow<CookRoute?> = MutableStateFlow(null)
) {
    val nav = rememberNavController()
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    // Al ir hacia atrás se puede volver al inicio sin tocar la barra
    val entry by nav.currentBackStackEntryAsState()
    LaunchedEffect(entry) {
        Tab.entries.find { entry?.destination?.hasRoute(it.route::class) == true }?.let { tab = it }
    }

    fun choose(next: Tab) {
        if (next == tab) {
            // Otra vez la misma: a su principio, sin nada abierto
            nav.popBackStack(next.route, inclusive = false)
            nav.currentBackStackEntry?.savedStateHandle?.set(OPEN, null)
        } else {
            tab = next
            nav.navigate(next.route) {
                popUpTo(HomeRoute) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    // Al escribir una receta no se va a otro sitio sin guardarla o descartarla
    val editing = entry?.destination?.hasRoute<EditorRoute>() == true
    val onShortcut by rememberUpdatedState<(Shortcut) -> Unit> {
        when (it) {
            Shortcut.Search -> nav.navigate(SearchRoute) { launchSingleTop = true }

            Shortcut.New -> {
                // La receta se abre después en el listado desde el que se ha escrito, y la cuenta no lo es
                if (tab == Tab.Account) choose(Tab.Recipes)
                nav.navigate(EditorRoute())
            }

            // La atiende el editor
            Shortcut.Save -> Unit

            Shortcut.Home -> choose(Tab.Home)

            Shortcut.Recipes -> choose(Tab.Recipes)

            Shortcut.Favorites -> choose(Tab.Favorites)

            Shortcut.Account -> choose(Tab.Account)
        }
    }
    val listening by rememberUpdatedState(!editing)
    LaunchedEffect(shortcuts) { shortcuts.collect { if (listening) onShortcut(it) } }
    LaunchedEffect(cooking) {
        cooking.filterNotNull().collect {
            nav.cook(it)
            cooking.value = null
        }
    }

    LifecycleStartEffect(graph) {
        val job = graph.scope.launch { graph.sync.keepUp() }
        onStopOrDispose { job.cancel() }
    }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(graph, resources) {
        graph.sync.refused.collect { snackbar.showSnackbar(resources.getString(R.string.undone, it.title, resources.errorText(it.error))) }
    }
    NavigationSuiteScaffold(
        navigationSuiteItems = {
            Tab.entries.forEach {
                item(
                    selected = it == tab,
                    onClick = { choose(it) },
                    icon = { Icon(painterResource(if (it == tab) it.selectedIcon else it.icon), null) },
                    label = { FitText(stringResource(it.label)) }
                )
            }
        },
        layoutType = when {
            // El modo cocina y el editor ocupan toda la pantalla
            editing || entry?.destination?.hasRoute<CookRoute>() == true -> NavigationSuiteType.None

            windowWidth() < WindowWidth.Medium -> NavigationSuiteType.NavigationBar

            else -> NavigationSuiteType.NavigationRail
        }
    ) {
        Box {
            Screens(graph, config, nav, snackbar, shortcuts, onAll = { choose(Tab.Recipes) }, onFavorites = { choose(Tab.Favorites) })
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun Screens(
    graph: AppGraph,
    config: ServerConfig,
    nav: NavHostController,
    snackbar: SnackbarHostState,
    shortcuts: Flow<Shortcut>,
    onAll: () -> Unit,
    onFavorites: () -> Unit
) {
    val messages = rememberCoroutineScope()
    val resources = LocalResources.current
    // La receta por la que se está preguntando
    var deciding by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val actions = remember(graph, nav, resources, context) {
        RecipeActions(
            open = { nav.currentBackStackEntry?.savedStateHandle?.set(OPEN, it) },
            cook = { nav.cook(CookRoute(it)) },
            annotate = { id, change ->
                // Aunque se salga de la pantalla antes de que conteste
                graph.attempt({ messages.launch { snackbar.showSnackbar(resources.errorText(it)) } }) {
                    graph.recipes.annotate(id, change)
                }
            },
            add = { nav.navigate(EditorRoute()) { launchSingleTop = true } },
            edit = { nav.navigate(EditorRoute(it)) { launchSingleTop = true } },
            addPhotos = { nav.navigate(EditorRoute(it, photos = true)) { launchSingleTop = true } },
            duplicate = { nav.navigate(EditorRoute(it, copy = true)) { launchSingleTop = true } },
            export = { recipe, factor ->
                graph.attempt({ messages.launch { snackbar.showSnackbar(resources.errorText(it)) } }) {
                    context.shareSheet(graph.recipes, recipe, factor)
                }
            },
            delete = { recipe -> nav.currentBackStackEntry?.let { Deletion(graph, it, snackbar, messages, resources).delete(recipe) } },
            decide = { deciding = it },
            openTag = { name ->
                val entry = nav.currentBackStackEntry
                val here = entry?.takeIf { it.destination.hasRoute<TagRoute>() }?.toRoute<TagRoute>()?.name
                // Desde una receta del listado de esa etiqueta, se vuelve a él
                if (here == name) entry.savedStateHandle[OPEN] = null else nav.navigate(TagRoute(name))
            }
        )
    }
    val status by graph.sync.status.collectAsStateWithLifecycle(SyncStatus())
    deciding?.let(status::troubleOf)?.let { recipe ->
        TroubleDialog(
            recipe,
            onChoice = { choice ->
                val entry = nav.currentBackStackEntry
                graph.attempt({ messages.launch { snackbar.showSnackbar(resources.errorText(it)) } }) {
                    // La que se guarda como otra se abre: es la que se ha escrito
                    graph.resolve(recipe.id, choice)?.let { copy -> entry?.savedStateHandle?.set(OPEN, copy) }
                }
            },
            onEdit = { actions.edit(recipe.id) },
            onDismiss = { deciding = null }
        )
    }
    val onSearch = { nav.navigate(SearchRoute) { launchSingleTop = true } }
    val onBack: () -> Unit = { nav.popBackStack() }
    NavHost(
        nav,
        startDestination = HomeRoute,
        modifier = Modifier.fillMaxSize(),
        enterTransition = { fadeIn(tween(TRANSITION_MS)) + slideInHorizontally(tween(TRANSITION_MS)) { shift(it) } },
        exitTransition = { fadeOut(tween(TRANSITION_MS)) + slideOutHorizontally(tween(TRANSITION_MS)) { -shift(it) } },
        popEnterTransition = { fadeIn(tween(TRANSITION_MS)) + slideInHorizontally(tween(TRANSITION_MS)) { -shift(it) } },
        popExitTransition = { fadeOut(tween(TRANSITION_MS)) + slideOutHorizontally(tween(TRANSITION_MS)) { shift(it) } }
    ) {
        composable<HomeRoute> {
            WithRecipe(it, graph, actions) {
                HomeScreen(
                    graph.recipes,
                    graph.sync,
                    actions,
                    onSearch,
                    onCategory = { category ->
                        nav.navigate(CategoryRoute(category.slug, category.name)) { launchSingleTop = true }
                    },
                    onAll,
                    onFavorites
                )
            }
        }
        composable<RecipesRoute> { WithRecipe(it, graph, actions) { RecipesScreen(graph.recipes, graph.sync, actions, onSearch) } }
        composable<FavoritesRoute> { WithRecipe(it, graph, actions) { FavoritesScreen(graph.recipes, graph.sync, actions, onSearch) } }
        composable<AccountRoute> {
            AccountScreen(
                graph,
                config.accountUrl,
                onOrganize = { nav.navigate(OrganizeRoute) { launchSingleTop = true } },
                onLicenses = { nav.navigate(LicensesRoute) { launchSingleTop = true } }
            )
        }
        composable<LicensesRoute> { LicensesScreen(onBack) }
        composable<OrganizeRoute> { OrganizeScreen(graph, snackbar, onBack) }
        composable<SearchRoute> {
            WithRecipe(it, graph, actions) { SearchScreen(graph.recipes, graph.sync, graph.searches, actions, onBack) }
        }
        composable<CategoryRoute> {
            val category = it.toRoute<CategoryRoute>()
            WithRecipe(it, graph, actions) {
                RecipesScreen(graph.recipes, graph.sync, actions, onSearch, category.slug, title = category.name, onBack = onBack)
            }
        }
        composable<TagRoute> {
            val tag = it.toRoute<TagRoute>().name
            WithRecipe(it, graph, actions) {
                RecipesScreen(graph.recipes, graph.sync, actions, onSearch, tag = tag, title = tag, onBack = onBack)
            }
        }
        composable<CookRoute> {
            val (id, step) = it.toRoute<CookRoute>()
            CookScreen(
                graph,
                id,
                step,
                onShow = { timer -> nav.cook(CookRoute(timer.recipeId, timer.step)) },
                onFinish = { recipe ->
                    onBack()
                    // Al acabar de cocinarla es cuando se acuerda uno de apuntarlo
                    if (recipe.personal.lastCookedOn != today()) {
                        messages.launch {
                            val (text, action) = listOf(R.string.enjoy, R.string.mark_cooked).map(resources::getString)
                            val result = snackbar.showSnackbar(text, action, duration = SnackbarDuration.Long)
                            if (result == SnackbarResult.ActionPerformed) actions.annotate(id, CookedChange(today(), true))
                        }
                    }
                },
                onBack
            )
        }
        composable<EditorRoute> {
            val route = it.toRoute<EditorRoute>()
            val message = stringResource(if (route.id == null || route.copy) R.string.created else R.string.saved)
            val later = stringResource(R.string.saved_waiting)
            EditorScreen(
                graph,
                route,
                shortcuts,
                onSaved = { saved ->
                    nav.popBackStack()
                    nav.currentBackStackEntry?.savedStateHandle?.set(OPEN, saved.id)
                    messages.launch { snackbar.showSnackbar(if (saved.waiting) later else message) }
                },
                onBack
            )
        }
    }
}

/**
 * Un listado con la receta que tenga abierta. Se apunta en su sitio de la navegación, así que se
 * conserva al girar, al ir a otra sección y al entrar en el modo cocina.
 */
@Composable
private fun WithRecipe(entry: NavBackStackEntry, graph: AppGraph, actions: RecipeActions, list: @Composable () -> Unit) {
    val open by entry.savedStateHandle.getStateFlow<String?>(OPEN, null).collectAsStateWithLifecycle()
    val close = { entry.savedStateHandle[OPEN] = null }
    ListDetail(open, close, list) { id, beside -> RecipeScreen(graph, id, actions, beside, close) }
}

/** Borrar una receta y, si se pide, deshacerlo. [entry] es el listado en el que está abierta. */
private class Deletion(
    private val graph: AppGraph,
    private val entry: NavBackStackEntry,
    private val snackbar: SnackbarHostState,
    private val messages: CoroutineScope,
    private val resources: Resources
) {
    fun delete(recipe: RecipeSummary) = attempt({ snackbar.showSnackbar(it) }) {
        graph.recipes.delete(recipe.id)
        graph.drafts.forget(recipe.id)
        if (entry.savedStateHandle.get<String>(OPEN) == recipe.id) entry.savedStateHandle[OPEN] = null
        messages.launch {
            val text = resources.getString(R.string.deleted, recipe.title)
            val result = snackbar.showSnackbar(text, resources.getString(R.string.undo), duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) restore(recipe.id)
        }
    }

    private fun restore(id: String) {
        // Ya no está en ningún listado: sin poder repetirlo no habría otra forma de recuperarla
        val again: suspend (String) -> Unit = {
            val result = snackbar.showSnackbar(it, resources.getString(R.string.retry), duration = SnackbarDuration.Indefinite)
            if (result == SnackbarResult.ActionPerformed) restore(id)
        }
        attempt(again) {
            graph.recipes.restore(id)
            entry.savedStateHandle[OPEN] = id
        }
    }

    private fun attempt(onError: suspend (String) -> Unit, work: suspend () -> Unit) =
        graph.attempt({ messages.launch { onError(resources.errorText(it)) } }, work)
}

/** Sigue aunque se salga de la pantalla antes de que acabe. */
private fun AppGraph.attempt(onError: (ApiException) -> Unit, work: suspend () -> Unit) {
    scope.launch {
        try {
            work()
        } catch (e: ApiException) {
            onError(e)
        }
    }
}

/** El modo cocina no se apila: otra receta, u otro paso, ocupa el sitio de la que hubiera. */
private fun NavHostController.cook(route: CookRoute) = navigate(route) { popUpTo<CookRoute> { inclusive = true } }

private const val TRANSITION_MS = 250

/**
 * Lo que se desplaza una pantalla de [width] al entrar o al salir: al avanzar viene de la derecha y al volver se va
 * por ella. Entre las secciones de la barra no hay delante ni detrás, así que solo se funden.
 */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.shift(width: Int): Int {
    fun NavBackStackEntry.isTab() = Tab.entries.any { destination.hasRoute(it.route::class) }
    return if (initialState.isTab() && targetState.isTab()) 0 else width / 10
}

/** La receta abierta en cada listado. */
private const val OPEN = "open"
