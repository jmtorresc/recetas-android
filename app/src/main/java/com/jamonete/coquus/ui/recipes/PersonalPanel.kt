package com.jamonete.coquus.ui.recipes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.jamonete.coquus.R
import com.jamonete.coquus.core.CookedChange
import com.jamonete.coquus.core.MAX_NOTES
import com.jamonete.coquus.core.MAX_RATING
import com.jamonete.coquus.core.NotesChange
import com.jamonete.coquus.core.Personal
import com.jamonete.coquus.core.PersonalChange
import com.jamonete.coquus.core.RatingChange
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.ui.common.ConfirmDialog
import com.jamonete.coquus.ui.common.FormDialog
import com.jamonete.coquus.ui.common.ratingText
import com.jamonete.coquus.ui.editor.focusWhen
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

/** Hoy, en la hora local de quien cocina: el servidor puede estar aún en ayer. */
fun today(): String = LocalDate.now().toString()

/** Lo que la cuenta tiene apuntado de una receta: su valoración, cuándo la ha cocinado y sus notas. */
@Composable
fun PersonalPanel(recipe: RecipeSummary, onChange: (PersonalChange) -> Unit) {
    val personal = recipe.personal
    val notes = personal.notes?.trim().orEmpty()
    var writing by rememberSaveable { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 8.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.Bottom
            ) {
                Rating(recipe, onChange)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    val today = rememberToday(personal)
                    // El día se mira al pulsar: la ficha puede llevar abierta desde ayer
                    CookedChip(personal.lastCookedOn == today) { today().let { onChange(CookedChange(it, personal.lastCookedOn != it)) } }
                    if (notes.isEmpty()) {
                        AssistChip(
                            { writing = true },
                            label = { Text(stringResource(R.string.add_notes)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_note), null, Modifier.size(AssistChipDefaults.IconSize)) }
                        )
                    }
                    Detail(cookedText(personal, today))
                }
            }
            if (notes.isNotEmpty()) Notes(notes) { writing = true }
        }
    }
    if (writing) NotesDialog(notes, { onChange(NotesChange(it)) }, { writing = false })
}

@Composable
private fun Rating(recipe: RecipeSummary, onChange: (PersonalChange) -> Unit) {
    val rating = recipe.personal.rating
    // Con sitio para el botón de quitarla aunque no esté: que lo de al lado no se mueva al valorar
    Column(Modifier.widthIn(min = STAR * (MAX_RATING + 1))) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Label(stringResource(R.string.your_rating))
            // La media solo dice algo si ha opinado alguien más
            val count = recipe.ratingsCount
            recipe.averageRating?.takeIf { count > if (rating == null) 0 else 1 }?.let {
                Detail(pluralStringResource(R.plurals.average, count, count, ratingText(it)))
            }
        }
        // El dibujo de la primera, a la altura del texto
        FlowRow(Modifier.offset(x = -(STAR - STAR_ICON) / 2)) {
            Row(Modifier.selectableGroup()) {
                for (stars in 1..MAX_RATING) {
                    Star(stars, on = stars <= (rating ?: 0), chosen = stars == rating) { onChange(RatingChange(stars)) }
                }
            }
            if (rating != null) {
                IconButton({ onChange(RatingChange(null)) }) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        stringResource(R.string.clear_rating),
                        Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun Star(stars: Int, on: Boolean, chosen: Boolean, onChoose: () -> Unit) {
    val description = pluralStringResource(R.plurals.stars, stars, stars)
    Box(
        Modifier
            .size(STAR)
            .clip(CircleShape)
            .selectable(chosen, role = Role.RadioButton) { if (!chosen) onChoose() }
            .semantics { contentDescription = description },
        Alignment.Center
    ) {
        Icon(
            painterResource(if (on) R.drawable.ic_star else R.drawable.ic_star_outline),
            null,
            Modifier.size(STAR_ICON),
            tint = MaterialTheme.colorScheme.secondary
        )
    }
}

@Composable
private fun CookedChip(cooked: Boolean, onToggle: () -> Unit) = FilterChip(
    cooked,
    onToggle,
    label = { Text(stringResource(R.string.cooked_today)) },
    leadingIcon = {
        Icon(painterResource(if (cooked) R.drawable.ic_check else R.drawable.ic_cooked), null, Modifier.size(FilterChipDefaults.IconSize))
    }
)

@Composable
private fun Notes(text: String, onEdit: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    SelectionContainer(Modifier.weight(1f, fill = false)) {
        Text(text, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)
    }
    IconButton(onEdit) { Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.edit_notes), Modifier.size(20.dp)) }
}

/** Salir con algo escrito pregunta antes. Ctrl + Intro guarda: Intro a secas es una línea más. */
@Composable
private fun NotesDialog(notes: String, onSave: (String?) -> Unit, onClose: () -> Unit) {
    val field = rememberTextFieldState(notes)
    val written = field.text.trim().toString()
    val changed = written != notes
    var leaving by rememberSaveable { mutableStateOf(false) }
    val save = { onSave(written.ifEmpty { null }) }
    FormDialog(
        stringResource(R.string.notes),
        stringResource(R.string.save),
        enabled = changed,
        onDismiss = { if (changed) leaving = true else onClose() },
        onConfirm = { save() },
        onDone = onClose
    ) {
        OutlinedTextField(
            field,
            Modifier.fillMaxWidth().focusWhen(true) {}.onPreviewKeyEvent {
                if (!it.isCtrlPressed || it.key !in listOf(Key.Enter, Key.NumPadEnter)) return@onPreviewKeyEvent false
                if (it.type == KeyEventType.KeyDown) {
                    if (changed) save()
                    onClose()
                }
                true
            },
            label = { Text(stringResource(R.string.notes)) },
            placeholder = { Text(stringResource(R.string.notes_hint)) },
            supportingText = { Text(stringResource(R.string.notes_private)) },
            inputTransformation = InputTransformation.byValue { _, text -> text.take(MAX_NOTES) },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 4, maxHeightInLines = 12)
        )
    }
    if (leaving) {
        ConfirmDialog(
            stringResource(R.string.leave_title),
            stringResource(R.string.leave_text),
            stringResource(R.string.leave_confirm),
            onConfirm = onClose,
            onDismiss = { leaving = false }
        )
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.labelLarge)

/** Sin nada que decir no ocupa sitio. */
@Composable
private fun Detail(text: String) {
    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Hoy, que puede ser otro día al volver a la aplicación. */
@Composable
private fun rememberToday(personal: Personal): String {
    var returns by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        returns++
        onPauseOrDispose { }
    }
    return remember(personal, returns) { today() }
}

/** Cuándo se cocinó por última vez, si no fue hoy, y cuántas: «La última vez, el 3 dic 2026 · 3 veces». */
@Composable
private fun cookedText(personal: Personal, today: String): String {
    val day = personal.lastCookedOn?.takeIf { it != today }?.let(::dayOf)
    val times = personal.timesCooked
    val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0])
    return listOfNotNull(
        day?.let { stringResource(R.string.last_cooked, format.format(it)) },
        if (times > 0) pluralStringResource(R.plurals.times_cooked, times, times) else null
    ).joinToString(" · ")
}

private fun dayOf(text: String): LocalDate? = try {
    LocalDate.parse(text)
} catch (_: DateTimeParseException) {
    null
}

private val STAR = 48.dp
private val STAR_ICON = 30.dp
