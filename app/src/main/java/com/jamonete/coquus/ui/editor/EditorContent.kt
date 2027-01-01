package com.jamonete.coquus.ui.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.EditorRow
import com.jamonete.coquus.core.GroupRow
import com.jamonete.coquus.core.Ingredient
import com.jamonete.coquus.core.LineRow
import com.jamonete.coquus.core.MeasureUnit
import com.jamonete.coquus.core.RecipeForm
import com.jamonete.coquus.core.Source
import com.jamonete.coquus.core.SourceBody
import com.jamonete.coquus.core.StepRow
import com.jamonete.coquus.data.Upload
import com.jamonete.coquus.ui.common.FitText
import com.jamonete.coquus.ui.common.FormDialog
import com.jamonete.coquus.ui.common.Reorder
import com.jamonete.coquus.ui.common.SectionTitle
import com.jamonete.coquus.ui.common.WindowWidth
import com.jamonete.coquus.ui.common.paneWidth

/** Los catálogos con los que se escribe una receta. */
data class EditorLists(
    val categories: List<Category> = emptyList(),
    val sources: List<Source> = emptyList(),
    val tags: List<String> = emptyList(),
    val units: List<MeasureUnit> = emptyList(),
    val ingredients: List<Ingredient> = emptyList()
)

/** [errors], por campo (con el nombre de la API) o por fila; [focus], el campo o la fila a la que hay que ir. */
data class EditorState(
    val form: RecipeForm,
    val lists: EditorLists = EditorLists(),
    val errors: Map<String, String> = emptyMap(),
    val focus: String? = null,
    val recovered: Boolean = false,
    val saving: Boolean = false,
    /** Las fotos de este dispositivo. */
    val uploads: Map<String, Upload> = emptyMap()
)

/** Las explica EditorViewModel. */
class EditorActions(
    val change: ((RecipeForm) -> RecipeForm) -> Unit,
    val finish: (key: String) -> Unit,
    val next: (key: String) -> Unit,
    val add: (EditorRow) -> Unit,
    val removeBlank: (key: String) -> Unit,
    val dropList: (text: String, after: String?) -> Unit,
    val addSteps: (text: String, after: String?) -> Unit,
    val pasteList: suspend (String) -> Unit,
    val addIngredient: suspend (name: String) -> Ingredient,
    val addSource: suspend (SourceBody) -> Source,
    val focused: () -> Unit,
    val discardDraft: () -> Unit,
    val photos: PhotoActions
)

private enum class Section(@param:StringRes val label: Int) {
    General(R.string.general),
    Ingredients(R.string.ingredients),
    Steps(R.string.steps)
}

private fun RecipeForm.sectionOf(field: String): Section = when {
    field == "ingredients" || ingredients.any { it.key == field } -> Section.Ingredients
    field == "steps" || steps.any { it.key == field } -> Section.Steps
    else -> Section.General
}

/**
 * En un móvil, una sección en cada pestaña. Desde [WindowWidth.Columns], los ingredientes y los pasos se
 * escriben a la vez, y desde [WindowWidth.Large] se ve todo. Cada columna se desplaza por su lado.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorContent(state: EditorState, actions: EditorActions, insets: PaddingValues) {
    var tab by rememberSaveable { mutableStateOf(Section.General) }
    val width = paneWidth()
    val panes = when {
        width >= WindowWidth.Large -> Section.entries.map(::listOf)
        width >= WindowWidth.Columns -> listOf(listOf(Section.General, Section.Ingredients), listOf(Section.Steps))
        else -> listOf(listOf(tab))
    }
    // Lo que haya que corregir puede estar en otra pestaña
    LaunchedEffect(state.focus) { state.focus?.let { tab = state.form.sectionOf(it) } }
    val direction = LocalLayoutDirection.current
    Column(
        // Las fotos se pueden soltar en cualquier parte
        Modifier.fillMaxSize().photoDropTarget(outlined = false, actions.photos.add).padding(
            start = insets.calculateStartPadding(direction),
            top = insets.calculateTopPadding(),
            end = insets.calculateEndPadding(direction)
        )
    ) {
        if (panes.size == 1) {
            val wrong = state.errors.keys.map(state.form::sectionOf).toSet()
            PrimaryTabRow(tab.ordinal) {
                Section.entries.forEach {
                    Tab(
                        it == tab,
                        onClick = { tab = it },
                        text = { TabLabel(stringResource(it.label), it in wrong) },
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (state.recovered) Recovered(actions.discardDraft)
        // En una columna, 16 dp a cada lado; en varias, 24 en los bordes de la pantalla y 32 entre ellas
        Row(Modifier.weight(1f).padding(horizontal = if (panes.size == 1) 0.dp else 8.dp)) {
            panes.forEach { sections ->
                key(sections) {
                    Pane(
                        sections,
                        headings = panes.size > 1,
                        state,
                        actions,
                        insets.calculateBottomPadding(),
                        Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun TabLabel(text: String, wrong: Boolean) {
    val description = stringResource(R.string.to_correct)
    BadgedBox({ if (wrong) Badge(Modifier.semantics { contentDescription = description }) }) { FitText(text) }
}

@Composable
private fun Recovered(onDiscard: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.recovered),
                Modifier.weight(1f).padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium
            )
            TextButton(onDiscard) { Text(stringResource(R.string.discard_draft)) }
        }
    }
}

@Composable
private fun Pane(sections: List<Section>, headings: Boolean, state: EditorState, actions: EditorActions, bottom: Dp, modifier: Modifier) {
    val list = rememberLazyListState()
    val form by rememberUpdatedState(state.form)
    val reorder = remember(list, actions) { Reorder(list, { form.keysWith(it) }) { key, to -> actions.change { it.moved(key, to) } } }
    LaunchedEffect(reorder.dragged) { if (reorder.dragged != null) reorder.follow() }
    LaunchedEffect(state.focus) {
        val index = state.focus?.let { form.indexOf(it, sections, headings) } ?: return@LaunchedEffect
        // Cuando la fila nueva ya tiene su sitio
        withFrameNanos { }
        list.reveal(index)
        // Las fotos no toman el foco: con que se vean, basta
        if (form.isPhotos(state.focus)) actions.focused()
    }
    LazyColumn(
        modifier,
        list,
        PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = bottom + 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        sections.forEach { section ->
            if (headings) item(section.name) { SectionTitle(stringResource(section.label)) }
            when (section) {
                Section.General -> {
                    item("fields") { GeneralFields(state, actions) }
                    item("photos") { PhotosSection(state, actions, Modifier.padding(top = 4.dp)) }
                }

                Section.Ingredients -> {
                    rows(state.form.ingredients, state, actions, reorder)
                    item("add-ingredients") { AddIngredients(state.errors["ingredients"], actions, Modifier.animateItem()) }
                }

                Section.Steps -> {
                    rows(state.form.steps, state, actions, reorder)
                    item("add-steps") { AddSteps(state.errors["steps"], actions, Modifier.animateItem()) }
                }
            }
        }
    }
}

private fun LazyListScope.rows(rows: List<EditorRow>, state: EditorState, actions: EditorActions, reorder: Reorder) =
    itemsIndexed(rows, key = { _, row -> row.key }, contentType = { _, row -> row::class }) { index, row ->
        EditorRowItem(row, index, rows.size, state, actions, reorder)
    }

/** Qué elemento de la columna es una fila o un campo; null si no está en ella. */
private fun RecipeForm.indexOf(field: String, sections: List<Section>, headings: Boolean): Int? {
    var before = 0
    for (section in sections) {
        if (headings) before++
        // Detrás de las filas van los botones de añadir; en los datos generales, detrás de los campos, las fotos
        val (at, last) = when (section) {
            Section.General -> (if (isPhotos(field)) 1 else 0) to 1
            Section.Ingredients -> ingredients.placeOf(field) to ingredients.size
            Section.Steps -> steps.placeOf(field) to steps.size
        }
        if (sectionOf(field) == section) return before + at
        before += last + 1
    }
    return null
}

private fun List<EditorRow>.placeOf(key: String) = indexOfFirst { it.key == key }.takeIf { it >= 0 } ?: size

private fun RecipeForm.isPhotos(field: String?) = field == PHOTOS || photos.orEmpty().any { it.key == field }

/** Que se vea entera, moviendo lo menos posible: la fila nueva suele ir justo detrás de la última que se ve. */
private suspend fun LazyListState.reveal(index: Int) {
    fun item() = layoutInfo.visibleItemsInfo.find { it.index == index }

    fun hidden(item: LazyListItemInfo): Int = layoutInfo.run {
        maxOf(item.offset + item.size - (viewportEndOffset - afterContentPadding), 0) + minOf(item.offset, 0)
    }
    if (item() == null) {
        val last = layoutInfo.visibleItemsInfo.lastOrNull()?.takeIf { it.index == index - 1 }
        if (last == null) scrollToItem(index) else scrollBy((hidden(last) + last.size).toFloat())
    }
    item()?.let { scrollBy(hidden(it).toFloat()) }
}

@Composable
private fun AddIngredients(error: String?, actions: EditorActions, modifier: Modifier) {
    var pasting by rememberSaveable { mutableStateOf(false) }
    Adding(error, modifier.textDropTarget { actions.dropList(it, null) }) {
        AddButton(R.string.add_line, R.drawable.ic_plus) { actions.add(LineRow()) }
        AddButton(R.string.add_group, R.drawable.ic_group) { actions.add(GroupRow()) }
        AddButton(R.string.paste_list, R.drawable.ic_paste) { pasting = true }
    }
    if (pasting) PasteDialog(actions.pasteList) { pasting = false }
}

@Composable
private fun AddSteps(error: String?, actions: EditorActions, modifier: Modifier) =
    Adding(error, modifier.textDropTarget { actions.addSteps(it, null) }) {
        AddButton(R.string.add_step, R.drawable.ic_plus) { actions.add(StepRow()) }
    }

@Composable
private fun Adding(error: String?, modifier: Modifier, buttons: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth()) {
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        FlowRow { buttons() }
    }
}

@Composable
fun AddButton(@StringRes text: Int, icon: Int, enabled: Boolean = true, onClick: () -> Unit) = TextButton(onClick, enabled = enabled) {
    Icon(painterResource(icon), null, Modifier.padding(end = 8.dp))
    Text(stringResource(text))
}

@Composable
private fun PasteDialog(onPaste: suspend (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    FormDialog(stringResource(R.string.paste_list), stringResource(R.string.add), text.isNotBlank(), onDismiss, { onPaste(text) }) {
        Text(stringResource(R.string.paste_hint))
        OutlinedTextField(
            text,
            { text = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.paste_label)) },
            minLines = 5,
            maxLines = 12
        )
    }
}
