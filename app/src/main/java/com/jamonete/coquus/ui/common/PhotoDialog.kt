package com.jamonete.coquus.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.jamonete.coquus.R
import com.jamonete.coquus.ui.theme.DarkColors

/** Una foto a toda la pantalla. Siempre sobre oscuro, que es como mejor se ve. */
@Composable
fun PhotoDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) = Dialog(
    onDismiss,
    DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
) {
    // El diálogo es otra ventana: los iconos de las barras del sistema, claros
    val view = LocalView.current
    SideEffect {
        (view.parent as? DialogWindowProvider)?.window?.let {
            WindowCompat.getInsetsController(it, view).run {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }
    MaterialTheme(DarkColors, shapes = MaterialTheme.shapes) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceDim, content = content)
    }
}

@Composable
fun PhotoDialogBar(title: String, onClose: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClose) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close)) }
        Text(title, Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        actions()
    }
