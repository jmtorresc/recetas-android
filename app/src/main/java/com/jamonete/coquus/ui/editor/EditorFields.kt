package com.jamonete.coquus.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jamonete.coquus.R
import com.jamonete.coquus.core.fold
import com.jamonete.coquus.core.newSource
import com.jamonete.coquus.ui.common.FormDialog
import com.jamonete.coquus.ui.common.duration
import com.jamonete.coquus.ui.recipes.ChoiceChip

/** Todo lo de la receta menos sus ingredientes y sus pasos. */
@Composable
fun GeneralFields(state: EditorState, actions: EditorActions) {
    val (form, lists, errors) = state

    @Composable
    fun field(name: String) = Modifier.focusFor(name, state, actions)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            form.title,
            // Un título largo se ve entero, pero es una sola línea
            { text -> actions.change { it.copy(title = text.replace('\n', ' ')) } },
            field(TITLE).fillMaxWidth(),
            label = { Text(stringResource(R.string.recipe_title)) },
            isError = TITLE in errors,
            supportingText = support(errors[TITLE]),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            maxLines = 3
        )
        OutlinedTextField(
            form.description,
            { text -> actions.change { it.copy(description = text) } },
            field("description").fillMaxWidth().textDropTarget { text ->
                actions.change { it.copy(description = "${it.description}\n$text".trim()) }
            },
            label = { Text(stringResource(R.string.description)) },
            isError = "description" in errors,
            supportingText = support(errors["description"]),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
            minLines = 2
        )
        CatalogField(
            stringResource(R.string.category),
            lists.categories.map { Choice(it.id, it.name) },
            form.categoryId,
            { id -> actions.change { it.copy(categoryId = id) } },
            error = errors["category_id"],
            field = field("category_id")
        )
        SourceField(state, actions, field("source_id"))
        TagsField(state, actions, field("tags"))
        Numbers(state, actions)
        Column {
            SectionLabel(stringResource(R.string.difficulty))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DIFFICULTIES.forEach { (level, label) ->
                    val chosen = form.difficulty == level
                    // Pulsar la que ya está elegida la quita
                    ChoiceChip(stringResource(label), chosen) { actions.change { it.copy(difficulty = level.takeUnless { chosen }) } }
                }
            }
        }
    }
}

/** Raciones y tiempos, en una fila mientras quepan: con la letra grande, uno debajo de otro. */
@Composable
private fun Numbers(state: EditorState, actions: EditorActions) = BoxWithConstraints {
    val (form, _, errors) = state

    @Composable
    fun field(name: String) = Modifier.focusFor(name, state, actions)

    @Composable
    fun Fields(modifier: Modifier) {
        NumberField(R.string.servings_label, form.servings, errors["servings"], modifier, field("servings")) { value ->
            actions.change { it.copy(servings = value) }
        }
        NumberField(R.string.prep_time, form.prepMinutes, errors["prep_minutes"], modifier, field("prep_minutes"), true) { value ->
            actions.change { it.copy(prepMinutes = value) }
        }
        NumberField(R.string.cook_time, form.cookMinutes, errors["cook_minutes"], modifier, field("cook_minutes"), true) { value ->
            actions.change { it.copy(cookMinutes = value) }
        }
    }
    val gap = Arrangement.spacedBy(12.dp)
    if (maxWidth / LocalDensity.current.fontScale >= 300.dp) {
        Row(horizontalArrangement = gap) { Fields(Modifier.weight(1f)) }
    } else {
        Column(verticalArrangement = gap) { Fields(Modifier.fillMaxWidth()) }
    }
}

@Composable
fun SectionLabel(text: String) = Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

private val DIFFICULTIES = listOf(
    "easy" to R.string.difficulty_easy,
    "medium" to R.string.difficulty_medium,
    "hard" to R.string.difficulty_hard
)

/** Toma el foco cuando se le pide, una sola vez. */
@Composable
fun Modifier.focusWhen(asked: Boolean, onFocused: () -> Unit): Modifier {
    val requester = remember { FocusRequester() }
    val done by rememberUpdatedState(onFocused)
    LaunchedEffect(asked) {
        if (!asked) return@LaunchedEffect
        requester.requestFocus()
        done()
    }
    return focusRequester(requester)
}

@Composable
private fun Modifier.focusFor(field: String, state: EditorState, actions: EditorActions) = focusWhen(state.focus == field, actions.focused)

/** Lo que va debajo de un campo; sin nada que decir no ocupa sitio. */
private fun support(text: String?): (@Composable () -> Unit)? = text?.takeIf { it.isNotEmpty() }?.let { { Text(it) } }

@Composable
private fun NumberField(
    label: Int,
    value: Int?,
    error: String?,
    modifier: Modifier,
    field: Modifier,
    minutes: Boolean = false,
    onChange: (Int?) -> Unit
) = OutlinedTextField(
    value?.toString().orEmpty(),
    { text -> onChange(text.filter(Char::isDigit).take(5).toIntOrNull()) },
    modifier.then(field),
    label = { Text(stringResource(label), maxLines = 1) },
    suffix = if (minutes) ({ Text(stringResource(R.string.minutes_unit)) }) else null,
    isError = error != null,
    // «90» son «1 h 30 min»: se dice cuando pasa de una hora
    supportingText = support(error ?: value?.takeIf { minutes && it >= 60 }?.let { LocalResources.current.duration(it) }),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
    singleLine = true
)

/** Una entrada de un catálogo. */
data class Choice(val id: String, val name: String, val hint: String? = null)

/**
 * Se elige escribiendo parte del nombre, sin tildes ni mayúsculas. Lo que no está se puede añadir, si hay
 * [onAdd]. Vaciarlo es no elegir nada.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogField(
    label: String,
    choices: List<Choice>,
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    field: Modifier = Modifier,
    onAdd: ((String) -> Unit)? = null
) {
    // null mientras no se busca nada: se ve lo que hay elegido
    var typed by rememberSaveable { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf(false) }
    val text = typed ?: choices.find { it.id == selected }?.name.orEmpty()

    fun select(id: String?) {
        typed = null
        open = false
        onSelect(id)
    }
    ExposedDropdownMenuBox(open, { open = it }, modifier) {
        OutlinedTextField(
            text,
            {
                typed = it
                open = true
            },
            field
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
                .fillMaxWidth()
                .onFocusChanged { focus ->
                    val written = typed
                    // Escrito entero, no hace falta elegirlo de la lista
                    if (!focus.isFocused && written != null) {
                        select(if (written.isBlank()) null else choices.find { fold(it.name) == fold(written) }?.id ?: selected)
                    }
                },
            label = { Text(label) },
            trailingIcon = {
                if (text.isEmpty()) {
                    ExposedDropdownMenuDefaults.TrailingIcon(open)
                } else {
                    IconButton({ select(null) }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_field)) }
                }
            },
            isError = error != null,
            supportingText = support(error),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            singleLine = true
        )
        val query = typed?.trim().orEmpty()
        val found = remember(choices, query) { choices.filter { fold(query) in fold(it.name) } }
        ExposedDropdownMenu(open, { open = false }) {
            found.take(MAX_SHOWN).forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.name) },
                    onClick = { select(choice.id) },
                    trailingIcon = choice.hint?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } }
                )
            }
            if (onAdd != null && query.isNotEmpty() && choices.none { fold(it.name) == fold(query) }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.add_named, query)) },
                    onClick = {
                        typed = null
                        open = false
                        onAdd(query)
                    },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_plus), null) }
                )
            } else if (found.isEmpty()) {
                DropdownMenuItem(text = { Text(stringResource(R.string.none_found)) }, onClick = {}, enabled = false)
            }
        }
    }
}

/** La lista no se desmonta al desplazarse: con cientos de ingredientes iría a tirones. Escribiendo se llega a los demás. */
private const val MAX_SHOWN = 40

/** De dónde viene la receta: una persona, un libro, una web… Las que faltan se añaden aquí mismo. */
@Composable
private fun SourceField(state: EditorState, actions: EditorActions, modifier: Modifier) {
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    CatalogField(
        stringResource(R.string.source),
        state.lists.sources.map { source -> Choice(source.id, source.name, SOURCE_TYPES[source.type]?.let { stringResource(it) }) },
        state.form.sourceId,
        { id -> actions.change { it.copy(sourceId = id) } },
        error = state.errors["source_id"],
        field = modifier,
        onAdd = { adding = it }
    )
    adding?.let { SourceDialog(it, actions) { adding = null } }
}

@Composable
private fun SourceDialog(written: String, actions: EditorActions, onDismiss: () -> Unit) {
    val first = remember(written) { newSource(written) }
    var type by rememberSaveable { mutableStateOf(first.type) }
    var name by rememberSaveable { mutableStateOf(first.name) }
    var url by rememberSaveable { mutableStateOf(first.url.orEmpty()) }
    val withUrl = type != "person"
    FormDialog(
        stringResource(R.string.new_source),
        stringResource(R.string.add),
        name.isNotBlank(),
        onDismiss,
        {
            val source = actions.addSource(
                first.copy(
                    type = type,
                    name = name.trim(),
                    url = url.trim().takeIf {
                        withUrl && it.isNotEmpty()
                    }
                )
            )
            actions.change { it.copy(sourceId = source.id) }
        }
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SOURCE_TYPES.forEach { (key, label) -> ChoiceChip(stringResource(label), key == type) { type = key } }
        }
        OutlinedTextField(
            name,
            { name = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.source_name)) },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words),
            singleLine = true
        )
        if (withUrl) {
            OutlinedTextField(
                url,
                { url = it },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.source_url)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true
            )
        }
    }
}

private val SOURCE_TYPES = mapOf(
    "person" to R.string.type_person,
    "book" to R.string.type_book,
    "web" to R.string.type_web,
    "other" to R.string.type_other
)

/** Las etiquetas puestas y un campo para otra, que propone las que ya existen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagsField(state: EditorState, actions: EditorActions, modifier: Modifier) {
    val form = state.form

    fun add(tag: String) = actions.change { form -> form.copy(tags = form.copy(typedTag = tag).allTags, typedTag = "") }
    Column {
        if (form.tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                form.tags.forEach { tag ->
                    val description = stringResource(R.string.remove_tag, tag)
                    InputChip(
                        selected = false,
                        onClick = { actions.change { it.copy(tags = it.tags - tag) } },
                        label = { Text(tag) },
                        trailingIcon = {
                            Icon(painterResource(R.drawable.ic_close), description, Modifier.size(InputChipDefaults.IconSize))
                        }
                    )
                }
            }
        }
        val query = fold(form.typedTag)
        val found = remember(state.lists.tags, form.tags, query) {
            val used = form.tags.map(::fold)
            if (query.isEmpty()) emptyList() else state.lists.tags.filter { query in fold(it) && fold(it) !in used }.take(MAX_TAGS)
        }
        var open by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(open && found.isNotEmpty(), { open = it }) {
            OutlinedTextField(
                form.typedTag,
                { text ->
                    open = true
                    // La coma y el salto de línea también la terminan
                    if (text.lastOrNull() in listOf(',', '\n')) add(text.dropLast(1)) else actions.change { it.copy(typedTag = text) }
                },
                modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
                    .fillMaxWidth()
                    .onFocusChanged { if (!it.isFocused && form.typedTag.isNotBlank()) add(form.typedTag) },
                label = { Text(stringResource(R.string.tags)) },
                isError = "tags" in state.errors,
                supportingText = support(state.errors["tags"] ?: stringResource(R.string.tags_hint)),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions {
                    if (form.typedTag.isBlank()) defaultKeyboardAction(ImeAction.Next) else add(form.typedTag)
                },
                singleLine = true
            )
            ExposedDropdownMenu(open && found.isNotEmpty(), { open = false }) {
                found.forEach { DropdownMenuItem(text = { Text(it) }, onClick = { add(it) }) }
            }
        }
    }
}

private const val MAX_TAGS = 8
