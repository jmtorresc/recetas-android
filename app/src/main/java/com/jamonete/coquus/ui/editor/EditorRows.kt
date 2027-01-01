package com.jamonete.coquus.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.jamonete.coquus.R
import com.jamonete.coquus.core.EditorRow
import com.jamonete.coquus.core.GroupRow
import com.jamonete.coquus.core.LineRow
import com.jamonete.coquus.core.PhotoRow
import com.jamonete.coquus.core.RecipeForm
import com.jamonete.coquus.core.StepRow
import com.jamonete.coquus.core.formatQuantity
import com.jamonete.coquus.core.inserted
import com.jamonete.coquus.core.readQuantity
import com.jamonete.coquus.core.splitSteps
import com.jamonete.coquus.ui.common.FormDialog
import com.jamonete.coquus.ui.common.Option
import com.jamonete.coquus.ui.common.OptionsMenu
import com.jamonete.coquus.ui.common.Reorder
import com.jamonete.coquus.ui.common.RowHandle
import com.jamonete.coquus.ui.common.arrowOf
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach

/** Una fila de cualquiera de las dos listas: el asa, lo que se escribe y sus opciones. [index] empieza en 0. */
@Composable
fun LazyItemScope.EditorRowItem(row: EditorRow, index: Int, total: Int, state: EditorState, actions: EditorActions, reorder: Reorder) {
    val name = row.content.trim().ifEmpty {
        stringResource(if (row is StepRow) R.string.step_number else R.string.row_line, index + 1)
    }
    val lifted = reorder.dragged == row.key
    var correcting by rememberSaveable(row.key) { mutableStateOf(false) }
    val move = { by: Int -> actions.change { it.movedBy(row.key, by) } }
    val understood = if (row is LineRow) understood(row, state.lists, LocalConfiguration.current.locales[0]) else ""
    val failure = state.errors[row.key]
    val alone = understood.isEmpty() && failure == null
    val drop = { text: String -> if (row is StepRow) actions.addSteps(text, row.key) else actions.dropList(text, row.key) }
    Surface(
        Modifier
            .then(if (lifted) Modifier.zIndex(1f).graphicsLayer { translationY = reorder.offset } else Modifier.animateItem())
            .textDropTarget(drop),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.run {
            when {
                lifted -> surfaceContainerHighest
                row is GroupRow -> Color.Transparent
                else -> surfaceContainerLow
            }
        },
        shadowElevation = if (lifted) 6.dp else 0.dp
    ) {
        Row {
            RowHandle(row.key, name, index, total, reorder, move, number = if (row is StepRow) index + 1 else null)
            Column(Modifier.weight(1f).padding(bottom = if (alone) 0.dp else 12.dp)) {
                // El margen va dentro del campo: así se puede tocar, y con el teclado abierto se ve la fila entera
                RowField(row, state, actions, move, PaddingValues(top = 12.dp, bottom = if (alone) 12.dp else 2.dp))
                if (understood.isNotEmpty()) Understood(understood) { correcting = true }
                failure?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
            RowMenu(name, index, total, move, {
                actions.change { it.without(row.key) }
            }, onCorrect = { correcting = true }.takeIf { row is LineRow })
        }
    }
    if (correcting && row is LineRow) LineDialog(row, state.lists, actions) { correcting = false }
}

/**
 * Se escribe como en un papel: Intro pasa a la fila siguiente y Retroceso en una vacía la quita. Al pegar
 * varias líneas, cada una va a su fila.
 */
@Composable
private fun RowField(row: EditorRow, state: EditorState, actions: EditorActions, onMove: (Int) -> Unit, margin: PaddingValues) {
    val text = rememberRowText(row, actions)
    val field = text.field
    val current by rememberUpdatedState(row)
    // Lo que se teclea o se pega y no es texto de esta fila. El filtro no puede cambiar nada fuera del campo
    val entered = remember { Channel<String>(Channel.UNLIMITED) }
    val filter = remember { InputTransformation { splitLines(current)?.let(entered::trySend) } }
    fun next() {
        text.send()
        actions.next(row.key)
    }

    fun finish() {
        text.send()
        actions.finish(row.key)
    }

    LaunchedEffect(row.key) {
        entered.consumeEach {
            when {
                it.isBlank() -> next()
                current is StepRow -> actions.addSteps(it, row.key)
                else -> actions.dropList(it, row.key)
            }
        }
    }

    fun onKey(event: KeyEvent): Boolean {
        val pressed = event.type == KeyEventType.KeyDown
        return when (event.key) {
            Key.Enter, Key.NumPadEnter -> {
                when {
                    !pressed -> Unit

                    // Con Mayúsculas sí es un salto de línea, en un paso
                    event.isShiftPressed && row is StepRow -> field.edit { replace(selection.min, selection.max, "\n") }

                    else -> next()
                }
                true
            }

            Key.Backspace -> field.text.isEmpty().also { if (it && pressed) actions.removeBlank(row.key) }

            else -> arrowOf(event)?.takeIf { event.isAltPressed }?.also { if (pressed) onMove(it) } != null
        }
    }
    val failure = state.errors[row.key]
    val typography = MaterialTheme.typography
    val style: TextStyle = if (row is GroupRow) typography.titleMedium.copy(fontWeight = FontWeight.SemiBold) else typography.bodyLarge
    var focused by remember { mutableStateOf(false) }
    // Al ir a otra sección, el campo desaparece sin perder el foco
    DisposableEffect(text) { onDispose { if (focused) finish() } }
    BasicTextField(
        field,
        Modifier
            .fillMaxWidth()
            .focusWhen(state.focus == row.key) {
                // Al llegar desde otra fila se sigue por el final
                field.edit { placeCursorAtEnd() }
                actions.focused()
            }
            .onFocusChanged {
                if (focused && !it.isFocused) finish()
                focused = it.isFocused
            }
            .onPreviewKeyEvent(::onKey)
            // Con lo que hay de ejemplo, para que TalkBack lo diga mientras está vacío
            .semantics(mergeDescendants = true) { failure?.let { error(it) } },
        // Mientras se guarda, el formulario no admite cambios
        readOnly = state.saving,
        inputTransformation = filter,
        textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        onKeyboardAction = { next() },
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorator = { input ->
            Box(Modifier.padding(margin)) {
                if (field.text.isEmpty()) {
                    Text(
                        stringResource(hintOf(row)),
                        style = style,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f)
                    )
                }
                input()
            }
        }
    )
}

/**
 * El texto de un campo, al día con el formulario en los dos sentidos. [last] es lo último que han tenido
 * igual: solo lo que se aparta de ello es un cambio de fuera, y no una letra que aún no ha llegado.
 */
private class RowText(private val key: String, private var last: String, private val change: ((RecipeForm) -> RecipeForm) -> Unit) {
    val field = TextFieldState(last)

    /** Lleva al formulario lo que falte. Hace falta antes de usarlo: por sí solo llega un momento después. */
    fun send() {
        val written = field.text.toString()
        if (written == last) return
        last = written
        change { it.write(key, written) }
    }

    fun receive(content: String) {
        if (content == last) return
        last = content
        field.setTextAndPlaceCursorAtEnd(content)
    }
}

@Composable
private fun rememberRowText(row: EditorRow, actions: EditorActions): RowText {
    val text = remember(row.key, actions) { RowText(row.key, row.content, actions.change) }
    LaunchedEffect(text) { snapshotFlow { text.field.text.toString() }.collect { text.send() } }
    SideEffect { text.receive(row.content) }
    return text
}

private fun RecipeForm.write(key: String, text: String) = copy(
    ingredients = ingredients.map {
        when {
            it.key != key -> it
            it is LineRow -> it.copy(text = text)
            else -> GroupRow(text, key)
        }
    },
    steps = steps.map { if (it.key == key) it.copy(text = text) else it }
)

/**
 * Deja en la fila lo que es suyo. Un Intro, o varias líneas pegadas, no lo son: se quitan y se devuelven
 * para hacer con ellos lo que toque.
 */
private fun TextFieldBuffer.splitLines(row: EditorRow): String? {
    val new = asCharSequence().toString()
    val added = if ('\n' in new) inserted(originalText.toString(), new) else ""
    val apart = when {
        added == "\n" -> true
        row is LineRow -> added.lines().count(String::isNotBlank) > 1
        row is StepRow -> originalText.isBlank() && splitSteps(added).size > 1
        else -> false
    }
    if (apart) {
        revertAllChanges()
    } else if (row !is StepRow && '\n' in new) {
        replace(0, length, new.replace(LINE_BREAK, " "))
    }
    return added.takeIf { apart }
}

private val LINE_BREAK = Regex("\\s*\\n\\s*")

private fun hintOf(row: EditorRow) = when (row) {
    is GroupRow -> R.string.group_hint

    is LineRow -> R.string.line_hint

    is StepRow -> R.string.step_hint

    // Se escribe aparte, en su diálogo
    is PhotoRow -> R.string.photo_alt
}

/** Lo que se ha entendido de una línea: «200 g · Harina». Al pulsarlo se corrige. */
@Composable
private fun Understood(summary: String, onCorrect: () -> Unit) {
    Row(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = stringResource(R.string.fix_line), onClick = onCorrect)
            .padding(vertical = 2.dp),
        Arrangement.spacedBy(6.dp),
        Alignment.CenterVertically
    ) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Icon(painterResource(R.drawable.ic_scale), null, Modifier.size(16.dp), color)
        Text(summary, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

private fun understood(row: LineRow, lists: EditorLists, locale: Locale): String {
    val unit = lists.units.find { it.id == row.unitId }
    val quantity = row.quantity
    val amount = quantity?.let { formatQuantity(it, locale, unit) }
    val measure = unit?.run { symbol ?: plural.takeIf { quantity != null && quantity > 1 } ?: name }
    val ingredient = lists.ingredients.find { it.id == row.ingredientId }?.name
    return listOfNotNull(listOfNotNull(amount, measure).joinToString(" ").ifEmpty { null }, ingredient).joinToString(" · ")
}

@Composable
private fun RowMenu(name: String, index: Int, total: Int, onMove: (Int) -> Unit, onRemove: () -> Unit, onCorrect: (() -> Unit)?) =
    OptionsMenu(
        stringResource(R.string.row_options, name),
        listOfNotNull(
            onCorrect?.let { Option(R.string.details, R.drawable.ic_scale, action = it) },
            Option(R.string.move_up, R.drawable.ic_up, index > 0) { onMove(-1) },
            Option(R.string.move_down, R.drawable.ic_down, index < total - 1) { onMove(1) },
            Option(R.string.remove_row, R.drawable.ic_close, action = onRemove)
        )
    )

/** Corregir la cantidad, la unidad y el ingrediente de una línea. El texto se queda como está. */
@Composable
private fun LineDialog(row: LineRow, lists: EditorLists, actions: EditorActions, onDismiss: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    var quantity by rememberSaveable { mutableStateOf(row.quantity?.let { decimal(it, locale) }.orEmpty()) }
    var unit by rememberSaveable { mutableStateOf(row.unitId) }
    var ingredient by rememberSaveable { mutableStateOf(row.ingredientId) }
    // El que no está en el catálogo se crea al aceptar
    var created by rememberSaveable { mutableStateOf<String?>(null) }
    val valid = quantity.isBlank() || readQuantity(quantity) != null
    FormDialog(
        row.text.trim().ifEmpty { stringResource(R.string.details) },
        stringResource(R.string.done),
        valid,
        onDismiss,
        {
            val id = created?.let { actions.addIngredient(it).id } ?: ingredient
            actions.change { form ->
                form.changeLine(row.key) { it.copy(read = it.text, quantity = readQuantity(quantity), unitId = unit, ingredientId = id) }
            }
        }
    ) {
        Text(stringResource(R.string.details_hint))
        OutlinedTextField(
            quantity,
            { quantity = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.quantity)) },
            isError = !valid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
            singleLine = true
        )
        CatalogField(stringResource(R.string.unit), lists.units.map { Choice(it.id, it.name, it.symbol) }, unit, { unit = it })
        val choices = lists.ingredients.map { Choice(it.id, it.name) } + listOfNotNull(created?.let { Choice(NEW, it) })
        CatalogField(
            stringResource(R.string.ingredient),
            choices,
            if (created != null) NEW else ingredient,
            {
                if (it != NEW) {
                    ingredient = it
                    created = null
                }
            },
            onAdd = { created = it.replaceFirstChar(Char::uppercaseChar) }
        )
    }
}

private const val NEW = "new"

private fun decimal(value: Double, locale: Locale): String = NumberFormat.getInstance(locale).run {
    maximumFractionDigits = 3
    isGroupingUsed = false
    format(value)
}
