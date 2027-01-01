package com.jamonete.coquus.ui.recipes

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.handwriting.handwritingHandler
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jamonete.coquus.R
import com.jamonete.coquus.core.RecipeQuery
import com.jamonete.coquus.core.Search
import com.jamonete.coquus.core.fold
import com.jamonete.coquus.data.RecipeRepository
import com.jamonete.coquus.data.SearchHistory
import com.jamonete.coquus.data.Sync
import com.jamonete.coquus.ui.common.FullMessage
import com.jamonete.coquus.ui.common.LocalSearch
import com.jamonete.coquus.ui.common.ScreenBar
import com.jamonete.coquus.ui.common.SectionTitle
import com.jamonete.coquus.ui.common.WindowWidth
import com.jamonete.coquus.ui.common.sideMargin
import com.jamonete.coquus.ui.common.windowWidth
import kotlinx.coroutines.delay

/** Todas las recetas o, con [category] o [tag], las de una categoría o las de una etiqueta. */
@Composable
fun RecipesScreen(
    recipes: RecipeRepository,
    sync: Sync,
    actions: RecipeActions,
    onSearch: () -> Unit,
    category: String? = null,
    tag: String? = null,
    title: String = stringResource(R.string.nav_recipes),
    onBack: (() -> Unit)? = null
) = ListScreen(recipes, sync, RecipeQuery(category = category, tag = tag), title, actions, onSearch, onBack, canAdd = true) {
    FullMessage(R.drawable.ic_recipes_outline, stringResource(R.string.no_recipes), it)
}

@Composable
fun FavoritesScreen(recipes: RecipeRepository, sync: Sync, actions: RecipeActions, onSearch: () -> Unit) =
    ListScreen(recipes, sync, RecipeQuery(favorite = true), stringResource(R.string.nav_favorites), actions, onSearch) {
        FullMessage(
            R.drawable.ic_favorite_outline,
            stringResource(R.string.no_favorites),
            it,
            stringResource(R.string.no_favorites_text)
        )
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListScreen(
    recipes: RecipeRepository,
    sync: Sync,
    initial: RecipeQuery,
    title: String,
    actions: RecipeActions,
    onSearch: () -> Unit,
    onBack: (() -> Unit)? = null,
    canAdd: Boolean = false,
    empty: @Composable (Modifier) -> Unit
) {
    var query by rememberSaveable(stateSaver = QuerySaver) { mutableStateOf(initial) }
    val list = viewModel { RecipeListViewModel(recipes, sync, query) }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    FilteredScaffold(
        recipes,
        query,
        onChange = {
            query = it
            list.show(it)
        },
        byCategory = initial.category == null,
        byTag = initial.tag == null,
        scroll = scroll,
        topBar = { filters ->
            ScreenBar(
                scroll,
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { onBack?.let { BackButton(it) } },
                actions = {
                    IconButton(onSearch) { Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search)) }
                    if (canAdd) AddRecipeButton(actions.add)
                },
                below = filters
            )
        }
    ) { insets ->
        // Con otros filtros es otro listado: empieza por arriba
        key(query) {
            RecipeGrid(list, actions, insets) {
                if (query.category == initial.category &&
                    query.tag == initial.tag
                ) {
                    empty(it)
                } else {
                    NoResults(query, it)
                }
            }
        }
    }
}

/**
 * Busca mientras se escribe, con una pausa para no buscar cada letra. Antes de escribir están las últimas búsquedas,
 * y al escribir, los ingredientes que empiezan así.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(recipes: RecipeRepository, sync: Sync, history: SearchHistory, actions: RecipeActions, onBack: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    // Lo que ya se ha buscado: al girar o al volver de una receta no se empieza de nuevo
    var query by rememberSaveable(stateSaver = QuerySaver) { mutableStateOf(RecipeQuery()) }
    val list = viewModel { RecipeListViewModel(recipes, sync, query) }

    fun search(next: RecipeQuery) {
        query = next
        if (next.text.isNotEmpty()) list.show(next)
    }
    LaunchedEffect(text) {
        val next = text.trim()
        if (next == query.text) return@LaunchedEffect
        if (next.isNotEmpty()) delay(TYPING_PAUSE_MS)
        search(query.copy(text = next))
    }
    // Se recuerda lo que se ha llegado a usar, no cada cosa a medio escribir
    val remembering = actions.copy(
        open = {
            history.add(query.text)
            actions.open(it)
        }
    )
    val past by history.all.collectAsStateWithLifecycle(emptyList())
    val ingredients by recipes.catalogs.ingredients.all.collectAsStateWithLifecycle(null)
    val completions = remember(text, ingredients) { complete(text, ingredients.orEmpty().map { it.name }) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (text.isEmpty()) focus.requestFocus() }

    val scroll = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    FilteredScaffold(
        recipes,
        query,
        ::search,
        byCategory = true,
        byTag = true,
        scroll = scroll,
        topBar = { filters ->
            ScreenBar(
                scroll,
                title = {
                    SearchField(
                        text,
                        { text = it },
                        onSearch = { if (text.isNotBlank()) history.add(text.trim()) },
                        Modifier.fillMaxWidth().focusRequester(focus)
                    )
                },
                navigationIcon = { BackButton(onBack) },
                below = {
                    Completions(completions) { text = it }
                    filters()
                }
            )
        }
    ) { insets ->
        if (query.text.isEmpty() && past.isNotEmpty()) {
            PastSearches(past, insets, onForget = { history.forget() }) {
                text = it
                history.add(it)
            }
        } else if (query.text.isEmpty()) {
            FullMessage(
                R.drawable.ic_search,
                stringResource(R.string.search),
                Modifier.fillMaxSize().padding(insets),
                stringResource(R.string.search_start)
            )
        } else {
            CompositionLocalProvider(LocalSearch provides remember(query.text) { Search.of(query.text) }) {
                key(query) { RecipeGrid(list, remembering, insets) { NoResults(query, it) } }
            }
        }
    }
}

/** Lo escrito con la última palabra completada: los ingredientes en los que hay alguna que empieza así. */
internal fun complete(text: String, names: List<String>): List<String> {
    val last = text.substringAfterLast(' ')
    val start = fold(last)
    if (start.length < 2) return emptyList()
    val before = fold(text.removeSuffix(last)).split(' ').filter { it.isNotEmpty() }
    return names.filter { name ->
        val words = fold(name).split(' ')
        // Detrás de otras palabras, solo si la última está a medias, y sin repetir ninguna
        fold(name) != start && words.any { it.startsWith(start) && (before.isEmpty() || it != start) } && words.none { it in before }
    }
        .take(MAX_COMPLETIONS).map { text.removeSuffix(last) + it.lowercase() }
}

@Composable
private fun Completions(completions: List<String>, onChoose: (String) -> Unit) {
    if (completions.isEmpty()) return
    val margin = sideMargin()
    LazyRow(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentPadding = PaddingValues(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(completions, key = { it }) { SuggestionChip({ onChoose(it) }, { Text(it) }) }
    }
}

@Composable
private fun PastSearches(past: List<String>, insets: PaddingValues, onForget: () -> Unit, onChoose: (String) -> Unit) {
    val margin = sideMargin()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = insets) {
        item("title") {
            Box(Modifier.padding(horizontal = margin)) {
                SectionTitle(stringResource(R.string.recent_searches)) {
                    TextButton(onForget) { Text(stringResource(R.string.forget_searches)) }
                }
            }
        }
        items(past, key = { it }) { text ->
            ListItem(
                headlineContent = { Text(text) },
                leadingContent = { Icon(painterResource(R.drawable.ic_history), null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { onChoose(text) }.animateItem()
            )
        }
    }
}

/** Dictar lo que se busca, con la aplicación de voz del dispositivo; null si no tiene ninguna. */
@Composable
private fun rememberDictation(onText: (String) -> Unit): (() -> Unit)? {
    val packages = LocalContext.current.packageManager
    val prompt = stringResource(R.string.search_hint)
    val language = LocalConfiguration.current.locales[0].toLanguageTag()
    val intent = remember(prompt, language) {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onText)
    }
    val available = remember(packages) { packages.resolveActivity(intent, 0) != null }
    return if (available) ({ launcher.launch(intent) }) else null
}

/** Los filtros, siempre a la vista en una tableta y, en un móvil, en una hoja con su botón. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilteredScaffold(
    recipes: RecipeRepository,
    query: RecipeQuery,
    onChange: (RecipeQuery) -> Unit,
    byCategory: Boolean,
    byTag: Boolean,
    scroll: TopAppBarScrollBehavior,
    topBar: @Composable (filters: @Composable () -> Unit) -> Unit,
    content: @Composable (PaddingValues) -> Unit
) {
    val known by recipes.categories.collectAsStateWithLifecycle(null)
    val tags by recipes.tags.collectAsStateWithLifecycle(emptyList())
    val lists = FilterLists(known.orEmpty().takeIf { byCategory }.orEmpty(), tags.takeIf { byTag }.orEmpty())
    val wide = windowWidth() >= WindowWidth.Medium
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            topBar {
                val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                if (wide) FilterRow(query, lists, onChange, Modifier.windowInsetsPadding(sides))
            }
        },
        floatingActionButton = { if (!wide) FilterButton(query, lists, onChange) },
        content = content
    )
}

@Composable
private fun NoResults(query: RecipeQuery, modifier: Modifier) = FullMessage(
    R.drawable.ic_search,
    stringResource(R.string.no_results),
    modifier,
    stringResource(
        when {
            query.tag != null -> R.string.no_results_filters
            query.category != null -> R.string.no_results_category
            else -> R.string.no_results_text
        }
    )
)

@Composable
private fun SearchField(text: String, onChange: (String) -> Unit, onSearch: () -> Unit, modifier: Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    val dictate = rememberDictation(onChange)
    TextField(
        value = text,
        onValueChange = onChange,
        // Lo que se empiece a escribir con el lápiz sobre el buscador del inicio acaba aquí
        modifier = modifier.handwritingHandler(),
        placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = {
            if (text.isNotEmpty()) {
                IconButton({ onChange("") }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search)) }
            } else if (dictate != null) {
                IconButton(dictate) { Icon(painterResource(R.drawable.ic_mic), stringResource(R.string.dictate)) }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(
            onSearch = {
                keyboard?.hide()
                onSearch()
            }
        ),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        )
    )
}

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
}

private const val MAX_COMPLETIONS = 6
private const val TYPING_PAUSE_MS = 150L
