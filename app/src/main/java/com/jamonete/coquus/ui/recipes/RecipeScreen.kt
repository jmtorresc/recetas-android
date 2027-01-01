package com.jamonete.coquus.ui.recipes

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jamonete.coquus.AppGraph
import com.jamonete.coquus.R
import com.jamonete.coquus.core.FavoriteChange
import com.jamonete.coquus.core.PersonalChange
import com.jamonete.coquus.core.Progress
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.RecipeDetail
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.ReportBody
import com.jamonete.coquus.core.Tag
import com.jamonete.coquus.core.nextFactor
import com.jamonete.coquus.data.SyncStatus
import com.jamonete.coquus.ui.common.Banner
import com.jamonete.coquus.ui.common.ConfirmDialog
import com.jamonete.coquus.ui.common.ErrorMessage
import com.jamonete.coquus.ui.common.FavoriteButton
import com.jamonete.coquus.ui.common.FitText
import com.jamonete.coquus.ui.common.FullMessage
import com.jamonete.coquus.ui.common.Option
import com.jamonete.coquus.ui.common.OptionsMenu
import com.jamonete.coquus.ui.common.RecipeFacts
import com.jamonete.coquus.ui.common.ScreenBar
import com.jamonete.coquus.ui.common.TagChip
import com.jamonete.coquus.ui.common.WindowWidth
import com.jamonete.coquus.ui.common.paneWidth
import com.jamonete.coquus.ui.common.sideMargin
import com.jamonete.coquus.ui.common.windowHeight
import kotlinx.coroutines.launch

/** Una receta. Si está [beside] del listado, se cierra; si lo tapa, se vuelve atrás. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeScreen(graph: AppGraph, id: String, actions: RecipeActions, beside: Boolean, onClose: () -> Unit) {
    // Con su nombre: en la misma pantalla se abren varias, una detrás de otra
    val viewModel = viewModel(key = id) { RecipeViewModel(graph.recipes, graph.sync, graph.kitchen, graph.uploads, id) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    val list = rememberLazyListState()
    val headingGone = list.isPastHeading()
    val context = LocalContext.current
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            ScreenBar(
                scroll,
                title = {
                    // Al plegarse la cabecera, el nombre pasa a la barra
                    AnimatedVisibility(headingGone, enter = fadeIn(), exit = fadeOut()) {
                        Text(
                            state.recipe?.summary?.title.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    if (beside) {
                        IconButton(onClose) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close_recipe)) }
                    } else {
                        BackButton(onClose)
                    }
                },
                actions = {
                    val recipe = state.recipe ?: return@ScreenBar
                    val detail = recipe.detail
                    if (detail.canEdit) {
                        IconButton({ actions.edit(id) }) { Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.edit)) }
                    }
                    IconButton({ context.shareRecipe(recipe, state.progress.factor) }) {
                        Icon(painterResource(R.drawable.ic_share), stringResource(R.string.share))
                    }
                    FavoriteButton(recipe.summary.personal.isFavorite, { on -> actions.annotate(id, FavoriteChange(on)) })
                    MoreMenu(recipe, state.progress.factor, actions) { graph.recipes.report(id, it) }
                }
            )
        },
        floatingActionButton = {
            if (!state.recipe?.detail?.steps.isNullOrEmpty()) {
                ExtendedFloatingActionButton(
                    text = { Text(stringResource(R.string.cook)) },
                    // Este botón solo cuenta a TalkBack la descripción del icono, no el texto
                    icon = { Icon(painterResource(R.drawable.ic_cook), stringResource(R.string.cook)) },
                    onClick = { actions.cook(id) }
                )
            }
        }
    ) {
        val photos = RecipePhotoActions({ actions.addPhotos(id) }, viewModel::retryPhotos, viewModel::dropPhotos)
        RecipeContent(
            state,
            viewModel::update,
            onAnnotate = { change -> actions.annotate(id, change) },
            onRetry = { viewModel.retry() },
            onDecide = { actions.decide(id) },
            onTag = actions.openTag,
            photos,
            it,
            list
        )
    }
}

/** Exportarla y duplicarla puede cualquiera; borrarla, quien puede cambiarla, y denunciarla, los demás. */
@Composable
private fun MoreMenu(whole: Recipe, factor: Double, actions: RecipeActions, onReport: suspend (ReportBody) -> Unit) {
    val (recipe, detail) = whole
    var reporting by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    OptionsMenu(
        stringResource(R.string.recipe_options),
        listOfNotNull(
            Option(R.string.export_pdf, R.drawable.ic_pdf) { actions.export(recipe, factor) },
            Option(R.string.duplicate, R.drawable.ic_duplicate) { actions.duplicate(recipe.id) },
            Option(R.string.delete, R.drawable.ic_delete) { deleting = true }.takeIf { detail.canEdit },
            Option(R.string.report, R.drawable.ic_report) { reporting = true }.takeIf { !detail.canEdit }
        )
    )
    if (reporting) ReportDialog(recipe.title, detail.author, onReport) { reporting = false }
    if (deleting) {
        ConfirmDialog(
            stringResource(R.string.delete_title, recipe.title),
            stringResource(R.string.delete_text),
            stringResource(R.string.delete),
            onConfirm = { actions.delete(recipe) },
            onDismiss = { deleting = false }
        )
    }
}

/**
 * Desde [WindowWidth.Columns], los ingredientes a un lado y los pasos al otro. Con menos ancho van en dos
 * pestañas, que se quedan a la vista al desplazarse.
 */
@Composable
fun RecipeContent(
    state: RecipeState,
    onUpdate: ((Progress) -> Progress) -> Unit,
    onAnnotate: (PersonalChange) -> Unit,
    onRetry: () -> Unit,
    onDecide: () -> Unit,
    onTag: (String) -> Unit,
    photoActions: RecipePhotoActions,
    insets: PaddingValues,
    list: LazyListState = rememberLazyListState()
) {
    val (recipe, progress, pending, status) = state
    if (recipe == null) return MissingRecipe(state, onRetry, Modifier.fillMaxSize().padding(insets))
    val columns = paneWidth() >= WindowWidth.Columns
    val spacing = if (columns) 24.dp else 16.dp
    val detail = recipe.detail
    // La foto que se está viendo a toda pantalla
    var shown by rememberSaveable { mutableStateOf<Int?>(null) }
    var tab by rememberSaveable { mutableStateOf(RecipeTab.Ingredients) }
    val stuck = list.isPastHeading()
    val scope = rememberCoroutineScope()
    LazyColumn(
        Modifier.fillMaxSize().padding(top = insets.calculateTopPadding()),
        list,
        // Abajo, sitio para que «Cocinar» no tape el último paso
        PaddingValues(bottom = insets.calculateBottomPadding() + 96.dp)
    ) {
        item {
            Page(columns) {
                Column(Modifier.padding(bottom = spacing), verticalArrangement = Arrangement.spacedBy(spacing)) {
                    if (columns) {
                        WideHeading(recipe, { shown = it }, photoActions, onTag)
                    } else {
                        NarrowHeading(recipe, { shown = it }, photoActions)
                    }
                    PersonalPanel(recipe.summary, onAnnotate)
                    pending?.let { PendingBanner(it, photoActions) }
                    UnsentBanner(recipe.summary.id, status, onDecide)
                }
            }
        }
        if (columns) {
            item {
                Page(columns) {
                    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                        Column(Modifier.weight(2f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Section(stringResource(R.string.ingredients))
                            Ingredients(recipe.summary.servings, detail, progress, onUpdate)
                        }
                        Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Section(stringResource(R.string.steps))
                            Steps(detail, progress, onUpdate)
                        }
                    }
                }
            }
        } else {
            stickyHeader {
                Tabs(tab, stuck) {
                    tab = it
                    // Con la cabecera plegada, cada pestaña se empieza a leer por el principio
                    if (stuck) scope.launch { list.scrollToItem(1) }
                }
            }
            item {
                Page(columns) {
                    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        when (tab) {
                            RecipeTab.Ingredients -> Ingredients(recipe.summary.servings, detail, progress, onUpdate)
                            RecipeTab.Steps -> Steps(detail, progress, onUpdate)
                        }
                        // Al final: arriba, en un móvil, dejarían los ingredientes fuera de la pantalla
                        Tags(detail.tags, onTag)
                    }
                }
            }
        }
    }
    val photos = detail.images
    shown?.takeIf { it in photos.indices }?.let { PhotoViewer(photos, it, { page -> shown = page }, { shown = null }) }
}

/** No está en el dispositivo: ya no existe, o todavía no ha llegado. */
@Composable
fun MissingRecipe(state: RecipeState, onRetry: () -> Unit, modifier: Modifier) {
    val problem = state.status.problem
    when {
        state.isGone -> FullMessage(R.drawable.ic_recipes_outline, stringResource(R.string.recipe_gone), modifier)
        problem != null -> ErrorMessage(problem, onRetry, modifier)
        else -> Box(modifier, Alignment.Center) { CircularProgressIndicator() }
    }
}

/** Lo que se ha cambiado en esta receta y el servidor aún no tiene. Si se va a mandar enseguida, no se dice nada. */
@Composable
private fun UnsentBanner(id: String, status: SyncStatus, onDecide: () -> Unit) {
    if (status.troubleOf(id) != null) {
        Banner(stringResource(R.string.recipe_trouble)) { TextButton(onDecide) { Text(stringResource(R.string.decide)) } }
    } else if (id in status.waiting.recipes && (!status.connected || status.problem != null)) {
        Banner(stringResource(R.string.recipe_waiting))
    }
}

/** Si la cabecera ya ha quedado por encima de lo que se ve. */
@Composable
private fun LazyListState.isPastHeading(): Boolean = remember(this) { derivedStateOf { firstVisibleItemIndex > 0 } }.value

private enum class RecipeTab(@param:StringRes val label: Int) {
    Ingredients(R.string.ingredients),
    Steps(R.string.steps)
}

/** El ancho de lectura, centrado, con el margen de la pantalla. */
@Composable
private fun Page(columns: Boolean, content: @Composable () -> Unit) = Box(Modifier.fillMaxWidth(), Alignment.TopCenter) {
    Box(
        Modifier
            .widthIn(max = if (columns) WindowWidth.Large else WindowWidth.Reading)
            .fillMaxWidth()
            .padding(horizontal = sideMargin())
    ) { content() }
}

/** [stuck]: pegadas a la barra de arriba, y con su color. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Tabs(selected: RecipeTab, stuck: Boolean, onSelect: (RecipeTab) -> Unit) {
    val color by animateColorAsState(MaterialTheme.colorScheme.run { if (stuck) surfaceContainer else surface })
    PrimaryTabRow(selected.ordinal, containerColor = color) {
        RecipeTab.entries.forEach {
            Tab(
                it == selected,
                onClick = { onSelect(it) },
                text = { FitText(stringResource(it.label)) },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NarrowHeading(recipe: Recipe, onShow: (Int) -> Unit, actions: RecipePhotoActions) {
    val width = minOf(paneWidth(), WindowWidth.Reading)
    // En un móvil apaisado, que no ocupe toda la pantalla
    val height = minOf(width / COVER_RATIO, windowHeight() * .35f)
    RecipePhotos(recipe, width, Modifier.fillMaxWidth().height(height), onShow, actions)
    About(recipe.summary)
}

@Composable
private fun WideHeading(recipe: Recipe, onShow: (Int) -> Unit, actions: RecipePhotoActions, onTag: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(2f), Arrangement.spacedBy(12.dp)) {
            RecipePhotos(recipe, paneWidth() * .4f, Modifier.fillMaxWidth().aspectRatio(COVER_RATIO), onShow, actions)
        }
        Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            About(recipe.summary)
            Tags(recipe.detail.tags, onTag)
        }
    }
}

@Composable
private fun About(recipe: RecipeSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            recipe.title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold
        )
        listOfNotNull(recipe.category?.name, recipe.source?.let { sourceText(it.type, it.name) }, difficultyText(recipe.difficulty))
            .takeIf { it.isNotEmpty() }
            ?.let {
                Text(
                    it.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        RecipeFacts(recipe)
    }
    recipe.description?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodyLarge) } }
}

@Composable
private fun Tags(tags: List<Tag>, onTag: (String) -> Unit) {
    if (tags.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { tags.forEach { TagChip(it.name) { onTag(it.name) } } }
}

@Composable
private fun Ingredients(servings: Int?, detail: RecipeDetail, progress: Progress, onUpdate: ((Progress) -> Progress) -> Unit) {
    if (detail.ingredients.isEmpty()) return Hint(stringResource(R.string.no_ingredients))
    ServingsStepper(servings, progress.factor, { up -> onUpdate { it.copy(factor = nextFactor(servings, it.factor, up) ?: it.factor) } })
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium) {
        Box(Modifier.padding(vertical = 8.dp)) {
            IngredientLines(detail.ingredients, progress, { id -> onUpdate { it.toggle(id) } })
        }
    }
}

@Composable
private fun Steps(detail: RecipeDetail, progress: Progress, onUpdate: ((Progress) -> Progress) -> Unit) {
    if (detail.steps.isEmpty()) return Hint(stringResource(R.string.no_steps))
    if (progress.factor != 1.0) Hint(stringResource(R.string.steps_not_scaled))
    detail.steps.forEachIndexed { index, step ->
        val done = step.id in progress.done
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepNumber(index + 1, done) { onUpdate { it.toggle(step.id) } }
            SelectionContainer(Modifier.weight(1f).padding(top = 12.dp)) {
                Text(
                    step.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
    if (progress.done.isNotEmpty()) {
        TextButton({ onUpdate { it.copy(done = emptySet()) } }) { Text(stringResource(R.string.uncheck_all)) }
    }
}

/** El número de un paso. Al pulsarlo se marca como hecho. */
@Composable
private fun StepNumber(number: Int, done: Boolean, onToggle: () -> Unit) {
    val description = stringResource(R.string.step_number, number)
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .toggleable(done, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics { contentDescription = description },
        Alignment.Center
    ) {
        val colors = MaterialTheme.colorScheme
        Surface(Modifier.size(32.dp).clearAndSetSemantics {}, CircleShape, if (done) colors.primary else colors.primaryContainer) {
            Box(contentAlignment = Alignment.Center) {
                if (done) {
                    Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp))
                } else {
                    Text("$number", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) = Text(
    title,
    Modifier.semantics { heading() },
    style = MaterialTheme.typography.titleLarge,
    fontWeight = FontWeight.SemiBold
)

@Composable
private fun sourceText(type: String, name: String): String = when (type) {
    "person" -> stringResource(R.string.source_person, name)
    "book" -> stringResource(R.string.source_book, name)
    "web" -> stringResource(R.string.source_web, name)
    else -> name
}

/** Un nivel que la aplicación no conozca no se enseña. */
@Composable
private fun difficultyText(level: String?): String? = when (level) {
    "easy" -> stringResource(R.string.difficulty_easy)
    "medium" -> stringResource(R.string.difficulty_medium)
    "hard" -> stringResource(R.string.difficulty_hard)
    else -> null
}

private const val COVER_RATIO = 1.6f
