package com.jamonete.coquus.ui.recipes

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Author
import com.jamonete.coquus.core.ReportBody
import com.jamonete.coquus.ui.common.FormDialog

/** Los motivos que admite la API, en su orden. */
private enum class Reason(val key: String, @StringRes val text: Int) {
    Offensive("offensive", R.string.report_offensive),
    Illegal("illegal", R.string.report_illegal),
    Copyright("copyright", R.string.report_copyright),
    Privacy("privacy", R.string.report_privacy),
    Spam("spam", R.string.report_spam),
    Other("other", R.string.report_other)
}

/** Denuncia la receta o a quien la escribió. Al enviarla lo confirma, para que se sepa que ha llegado. */
@Composable
fun ReportDialog(title: String, author: Author?, onReport: suspend (ReportBody) -> Unit, onClose: () -> Unit) {
    var person by rememberSaveable { mutableStateOf(false) }
    var reason by rememberSaveable { mutableStateOf<Reason?>(null) }
    var details by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf(false) }
    if (sent) {
        return AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.report_sent)) },
            text = { Text(stringResource(R.string.report_sent_text)) },
            confirmButton = { TextButton(onClose) { Text(stringResource(R.string.close)) } }
        )
    }
    FormDialog(
        stringResource(R.string.report),
        stringResource(R.string.report_send),
        enabled = reason != null,
        onDismiss = onClose,
        onConfirm = {
            onReport(ReportBody(if (person) "author" else "recipe", reason!!.key, details.trim().ifEmpty { null }))
        },
        onDone = { sent = true }
    ) {
        if (author != null) {
            Choices(R.string.report_what) {
                Choice(stringResource(R.string.report_recipe, title), !person) { person = false }
                Choice(stringResource(R.string.report_author, author.name), person) { person = true }
            }
        }
        Choices(R.string.report_why) {
            Reason.entries.forEach { Choice(stringResource(it.text), reason == it) { reason = it } }
        }
        OutlinedTextField(
            details,
            { details = it.take(MAX_DETAILS) },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.report_details)) },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)
        )
    }
}

@Composable
private fun Choices(@StringRes title: Int, content: @Composable () -> Unit) = Column(Modifier.selectableGroup()) {
    Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    content()
}

@Composable
private fun Choice(text: String, selected: Boolean, onSelect: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onSelect),
    verticalAlignment = Alignment.CenterVertically
) {
    RadioButton(selected, onClick = null)
    Text(text, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
}

private const val MAX_DETAILS = 1000
