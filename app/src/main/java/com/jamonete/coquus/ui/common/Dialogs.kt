package com.jamonete.coquus.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.jamonete.coquus.R
import com.jamonete.coquus.data.ApiException
import kotlinx.coroutines.launch

/** Antes de algo que se lleva por delante lo que hay. */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = {
        TextButton(
            {
                onDismiss()
                onConfirm()
            },
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
        ) { Text(confirm) }
    },
    dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } }
)

/** Una de las salidas de un [ChoiceDialog]. */
class DialogAction(val text: String, val destructive: Boolean = false, val onClick: () -> Unit)

/** Varias salidas, una debajo de otra: puestas en fila no caben. */
@Composable
fun ChoiceDialog(title: String, text: String, actions: List<DialogAction>, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
    confirmButton = {
        Column(horizontalAlignment = Alignment.End) {
            for (action in actions) {
                val color = MaterialTheme.colorScheme.run { if (action.destructive) error else primary }
                TextButton(
                    {
                        onDismiss()
                        action.onClick()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = color)
                ) { Text(action.text) }
            }
        }
    }
)

/**
 * Unos campos y algo que hacer con ellos. Si falla, se dice aquí y lo escrito no se pierde; si va bien, [onDone].
 */
@Composable
fun FormDialog(
    title: String,
    confirm: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: suspend () -> Unit,
    onDone: () -> Unit = onDismiss,
    content: @Composable ColumnScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ApiException?>(null) }

    fun work() {
        busy = true
        error = null
        scope.launch {
            try {
                onConfirm()
                onDone()
            } catch (e: ApiException) {
                error = e
            } finally {
                busy = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = 24.dp),
        // El ancho normal de los diálogos es estrecho para escribir, y en las pruebas nunca acaba de decidirse
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content()
                error?.let {
                    Text(
                        // Lo que pasa con lo que se ha escrito dice más que el aviso general
                        (it as? ApiException.Http)?.errors?.values?.firstOrNull()?.firstOrNull() ?: LocalResources.current.errorText(it),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = { TextButton(::work, enabled = enabled && !busy) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}
