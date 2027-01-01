package com.jamonete.coquus.ui.organize

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconToggleButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jamonete.coquus.AppGraph
import com.jamonete.coquus.R
import com.jamonete.coquus.data.SyncStatus
import com.jamonete.coquus.ui.common.CATEGORY_ICONS
import com.jamonete.coquus.ui.common.ConfirmDialog
import com.jamonete.coquus.ui.common.ErrorMessage
import com.jamonete.coquus.ui.common.FitText
import com.jamonete.coquus.ui.common.FormDialog
import com.jamonete.coquus.ui.common.Option
import com.jamonete.coquus.ui.common.OptionsMenu
import com.jamonete.coquus.ui.common.Reorder
import com.jamonete.coquus.ui.common.RowHandle
import com.jamonete.coquus.ui.common.ScreenBar
import com.jamonete.coquus.ui.common.WindowWidth
import com.jamonete.coquus.ui.common.categoryStyle
import com.jamonete.coquus.ui.common.errorText
import com.jamonete.coquus.ui.common.sideMargin
import com.jamonete.coquus.ui.recipes.BackButton
import kotlinx.coroutines.launch

/** Las explica [OrganizeViewModel]. */
class OrganizeActions(
    val save: suspend (Kind, id: String?, name: String, icon: String?) -> Unit,
    val delete: (Kind, id: String) -> Unit,
    val move: (id: String, to: String) -> Unit,
    val moveBy: (id: String, by: Int) -> Unit,
    val saveOrder: () -> Unit,
    val retry: () -> Unit
)

@Composable
fun OrganizeScreen(graph: AppGraph, snackbar: SnackbarHostState, onBack: () -> Unit) {
    val organize = viewModel { OrganizeViewModel(graph) }
    val state by organize.state.collectAsStateWithLifecycle()
    val status by graph.sync.status.collectAsStateWithLifecycle(SyncStatus())
    val resources = LocalResources.current
    LaunchedEffect(organize, resources) { organize.failures.collect { snackbar.showSnackbar(resources.errorText(it)) } }
    val actions = remember(organize) {
        organize.run { OrganizeActions(::save, ::delete, ::move, ::moveBy, ::saveOrder) { graph.scope.launch { graph.sync.run() } } }
    }
    OrganizeContent(state, status, actions, onBack)
}

/** Cada lista en su pestaña: añadir, cambiar, eliminar y, las categorías, ordenar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizeContent(state: OrganizeState, status: SyncStatus, actions: OrganizeActions, onBack: () -> Unit, first: Kind = Kind.Categories) {
    var kind by rememberSaveable { mutableStateOf(first) }
    // Lo que se está cambiando y lo que se va a eliminar, por su identificador. En blanco es una nueva
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val entries = state.of(kind)
    val scroll = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            ScreenBar(
                scroll,
                title = { Text(stringResource(R.string.organize), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(onBack) }
            ) {
                PrimaryTabRow(kind.ordinal, containerColor = Color.Transparent) {
                    Kind.entries.forEach {
                        Tab(
                            it == kind,
                            onClick = { kind = it },
                            text = { FitText(stringResource(if (it == Kind.Categories) R.string.categories else R.string.tags)) },
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (entries != null) {
                val text = stringResource(if (kind == Kind.Categories) R.string.new_category else R.string.new_tag)
                ExtendedFloatingActionButton(
                    text = { Text(text) },
                    icon = { Icon(painterResource(R.drawable.ic_plus), text) },
                    onClick = { editing = "" }
                )
            }
        }
    ) { insets ->
        val problem = status.problem
        when {
            entries != null -> key(kind) { Entries(kind, entries, actions, insets, { editing = it }, { deleting = it }) }
            problem != null -> ErrorMessage(problem, actions.retry, Modifier.padding(insets))
            else -> Box(Modifier.fillMaxSize().padding(insets), Alignment.Center) { CircularProgressIndicator() }
        }
    }
    editing?.let { id ->
        // Si entre tanto la ha borrado otra persona, no hay nada que cambiar
        val entry = entries?.find { it.id == id }
        if (id.isEmpty() || entry != null) EntryDialog(kind, entry, actions) { editing = null }
    }
    entries?.find { it.id == deleting }?.let { entry ->
        ConfirmDialog(
            stringResource(R.string.delete_title, entry.name),
            deletionText(kind, entry.recipes),
            stringResource(R.string.delete),
            onConfirm = { actions.delete(kind, entry.id) },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun deletionText(kind: Kind, recipes: Int): String = when {
    recipes == 0 -> stringResource(R.string.delete_unused)
    kind == Kind.Categories -> pluralStringResource(R.plurals.delete_category, recipes, recipes)
    else -> pluralStringResource(R.plurals.delete_tag, recipes, recipes)
}

@Composable
private fun Entries(
    kind: Kind,
    entries: List<Entry>,
    actions: OrganizeActions,
    insets: PaddingValues,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    val list = rememberLazyListState()
    val current by rememberUpdatedState(entries)
    val reorder = remember(list, actions) { Reorder(list, { current.map(Entry::id).toSet() }, actions.saveOrder, actions.move) }
    LaunchedEffect(reorder.dragged) { if (reorder.dragged != null) reorder.follow() }
    val direction = LocalLayoutDirection.current
    LazyColumn(
        // Arriba no va dentro: al arrastrar, la lista cuenta desde donde empieza a verse
        Modifier.fillMaxSize().padding(top = insets.calculateTopPadding()),
        list,
        PaddingValues(
            start = insets.calculateStartPadding(direction) + sideMargin(),
            end = insets.calculateEndPadding(direction) + sideMargin(),
            // Sitio para que el botón no tape la última
            bottom = insets.calculateBottomPadding() + 96.dp
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item("hint") {
            val hint = if (kind == Kind.Categories) R.string.organize_categories_hint else R.string.organize_tags_hint
            Text(
                stringResource(if (entries.isEmpty()) R.string.organize_empty else hint),
                Modifier.widthIn(max = WindowWidth.Reading).fillMaxWidth().padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
            EntryRow(kind, entry, index, entries.size, reorder, actions, { onEdit(entry.id) }, { onDelete(entry.id) })
        }
    }
}

@Composable
private fun LazyItemScope.EntryRow(
    kind: Kind,
    entry: Entry,
    index: Int,
    total: Int,
    reorder: Reorder,
    actions: OrganizeActions,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val lifted = reorder.dragged == entry.id
    val sortable = kind == Kind.Categories
    val move = { by: Int -> actions.moveBy(entry.id, by) }
    Surface(
        Modifier
            .then(if (lifted) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.offset } else Modifier.animateItem())
            .widthIn(max = WindowWidth.Reading),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.run { if (lifted) surfaceContainerHighest else surfaceContainerLow },
        shadowElevation = if (lifted) 6.dp else 0.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (sortable) RowHandle(entry.id, entry.name, index, total, reorder, move)
            Row(
                Modifier
                    .weight(1f)
                    .clickable(onClickLabel = stringResource(R.string.change), role = Role.Button, onClick = onEdit)
                    .heightIn(min = 64.dp)
                    .padding(start = if (sortable) 4.dp else 16.dp, top = 8.dp, bottom = 8.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterVertically
            ) {
                val icon = if (sortable) categoryStyle(entry.icon).icon else R.drawable.ic_tag
                Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.secondary)
                Column {
                    Text(entry.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        pluralStringResource(R.plurals.recipes, entry.recipes, entry.recipes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            OptionsMenu(
                stringResource(R.string.row_options, entry.name),
                listOfNotNull(
                    Option(R.string.change, R.drawable.ic_edit, action = onEdit),
                    Option(R.string.move_up, R.drawable.ic_up, index > 0) { move(-1) }.takeIf { sortable },
                    Option(R.string.move_down, R.drawable.ic_down, index < total - 1) { move(1) }.takeIf { sortable },
                    Option(R.string.delete, R.drawable.ic_delete, action = onDelete)
                )
            )
        }
    }
}

/** Añadir una o, con [entry], cambiarla. */
@Composable
private fun EntryDialog(kind: Kind, entry: Entry?, actions: OrganizeActions, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(entry?.name.orEmpty()) }
    var icon by rememberSaveable { mutableStateOf(entry?.icon) }
    val isCategory = kind == Kind.Categories
    val title = when {
        entry == null -> if (isCategory) R.string.new_category else R.string.new_tag
        isCategory -> R.string.edit_category
        else -> R.string.edit_tag
    }
    FormDialog(
        stringResource(title),
        stringResource(if (entry == null) R.string.add else R.string.save),
        name.isNotBlank(),
        onDismiss,
        { actions.save(kind, entry?.id, name.trim(), icon) }
    ) {
        OutlinedTextField(
            name,
            { name = it.take(if (isCategory) MAX_CATEGORY else MAX_TAG) },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.entry_name)) },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
            singleLine = true
        )
        if (isCategory) IconField(icon) { icon = it }
    }
}

@Composable
private fun IconField(selected: String?, onSelect: (String?) -> Unit) {
    Text(stringResource(R.string.icon), style = MaterialTheme.typography.titleSmall)
    // Con los colores de fábrica, el elegido solo pierde el borde
    val colors = MaterialTheme.colorScheme.run {
        IconButtonDefaults.outlinedIconToggleButtonColors(checkedContainerColor = primary, checkedContentColor = onPrimary)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (icon in CATEGORY_ICONS + null) {
            // Una clave que esta versión no conoce se ve con el icono general
            OutlinedIconToggleButton(icon == selected?.takeIf { it in CATEGORY_ICONS }, { onSelect(icon) }, colors = colors) {
                Icon(painterResource(categoryStyle(icon).icon), stringResource(iconName(icon)))
            }
        }
    }
}

private fun iconName(icon: String?) = when (icon) {
    "appetizer" -> R.string.icon_appetizer
    "first-course" -> R.string.icon_first_course
    "meat" -> R.string.icon_meat
    "fish" -> R.string.icon_fish
    "dessert" -> R.string.icon_dessert
    "drink" -> R.string.icon_drink
    "sauce" -> R.string.icon_sauce
    "side-dish" -> R.string.icon_side_dish
    else -> R.string.icon_other
}

/** Lo que cabe en un nombre (docs/modelo-datos.md). */
private const val MAX_CATEGORY = 60
private const val MAX_TAG = 40
