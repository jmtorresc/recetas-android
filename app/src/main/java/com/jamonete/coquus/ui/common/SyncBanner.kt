package com.jamonete.coquus.ui.common

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Choice
import com.jamonete.coquus.core.Reason
import com.jamonete.coquus.data.SyncStatus
import com.jamonete.coquus.data.TroubledRecipe

/** Si hay algo que contar encima de las recetas ([SyncBanner]). */
val SyncStatus.hasNews: Boolean get() = !connected || problem != null || waiting.troubles.isNotEmpty()

/** Que no se puede llegar al servidor, y lo que ha quedado sin guardar en él hasta que se decida qué hacer. */
@Composable
fun SyncBanner(status: SyncStatus, onRetry: () -> Unit, onDecide: (String) -> Unit) {
    val troubles = status.waiting.troubles
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (troubles.isNotEmpty()) {
            val text = if (troubles.size == 1) {
                stringResource(R.string.trouble, troubles[0].title)
            } else {
                pluralStringResource(R.plurals.troubles, troubles.size, troubles.size)
            }
            Banner(text) { TextButton({ onDecide(troubles[0].id) }) { Text(stringResource(R.string.decide)) } }
        }
        if (!status.connected || status.problem != null) {
            Banner(LocalResources.current.problemText(status)) {
                // Cuando vuelve la red se prueba solo
                if (status.connected) TextButton(onRetry) { Text(stringResource(R.string.retry)) }
            }
        }
    }
}

/** Por qué no se está al día y qué queda por mandar. */
fun Resources.problemText(status: SyncStatus): String {
    val problem = status.problem
    val reason = if (status.isOffline || problem == null) getString(R.string.offline) else errorText(problem)
    val changes = status.waiting.changes
    return listOfNotNull(
        reason,
        if (changes >
            0
        ) {
            getQuantityString(R.plurals.changes_waiting, changes, changes)
        } else {
            null
        }
    ).joinToString(" ")
}

/**
 * Lo que se escribió de una receta y el servidor no ha querido: se pregunta qué hacer con ello, que no se descarta
 * nunca solo (docs/sincronizacion.md#conflictos). [onEdit] es volver a escribirla, si es que algo no vale.
 */
@Composable
fun TroubleDialog(recipe: TroubledRecipe, onChoice: (Choice) -> Unit, onEdit: () -> Unit, onDismiss: () -> Unit) {
    val (reason, detail) = recipe.trouble
    val title = when (reason) {
        Reason.Changed -> R.string.changed_title
        Reason.Gone -> R.string.gone_title
        Reason.Refused -> R.string.refused_title
    }
    val text = when (reason) {
        Reason.Changed -> stringResource(R.string.changed_text, recipe.title)

        Reason.Gone -> stringResource(R.string.gone_text, recipe.title)

        Reason.Refused ->
            detail?.let { stringResource(R.string.refused_reason, recipe.title, it) } ?: stringResource(R.string.refused_text, recipe.title)
    }
    val mine = stringResource(R.string.mine_title, recipe.title)
    val answers = recipe.answers().map {
        when (it) {
            Answer.Both -> DialogAction(stringResource(R.string.keep_both)) { onChoice(Choice.Both(mine)) }
            Answer.Mine -> DialogAction(stringResource(R.string.keep_mine), destructive = true) { onChoice(Choice.Mine) }
            Answer.Theirs -> DialogAction(stringResource(R.string.keep_theirs), destructive = true) { onChoice(Choice.Theirs) }
            Answer.Edit -> DialogAction(stringResource(R.string.edit), onClick = onEdit)
            Answer.New -> DialogAction(stringResource(R.string.save_as_new)) { onChoice(Choice.Both(recipe.title)) }
            Answer.Discard -> DialogAction(stringResource(R.string.discard_changes), destructive = true) { onChoice(Choice.Theirs) }
            Answer.DiscardRecipe -> DialogAction(stringResource(R.string.discard_recipe), destructive = true) { onChoice(Choice.Theirs) }
        }
    }
    ChoiceDialog(stringResource(title), text, answers + DialogAction(stringResource(R.string.decide_later)) {}, onDismiss)
}

enum class Answer { Both, Mine, Theirs, Edit, New, Discard, DiscardRecipe }

/** Lo que se puede hacer, y primero lo que no pierde nada. */
fun TroubledRecipe.answers(): List<Answer> = when (trouble.reason) {
    Reason.Changed -> listOf(Answer.Both, Answer.Mine, Answer.Theirs)

    Reason.Gone -> listOf(Answer.New, Answer.Discard)

    // La que el servidor no ha tenido nunca no se queda en ningún sitio
    Reason.Refused -> if (isNew) listOf(Answer.Edit, Answer.DiscardRecipe) else listOf(Answer.Edit, Answer.New, Answer.Discard)
}
