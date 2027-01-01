package com.jamonete.coquus.ui.common

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jamonete.coquus.R
import com.jamonete.coquus.data.ApiException

/** Un aviso que ocupa la pantalla: no hay nada que enseñar, o no se ha podido traer. */
@Composable
fun FullMessage(
    @DrawableRes icon: Int,
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    action: @Composable () -> Unit = {}
) {
    Column(
        // Con la letra muy grande o la pantalla baja también tiene que caber
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
    ) {
        Icon(painterResource(icon), null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.secondary)
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        text?.let {
            Text(
                it,
                Modifier.widthIn(max = 420.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        action()
    }
}

@Composable
fun ErrorMessage(error: ApiException, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val offline = error.isOffline
    FullMessage(
        icon = R.drawable.ic_cloud_off,
        title = stringResource(if (offline) R.string.error_offline else R.string.error_generic),
        modifier = modifier,
        text = LocalResources.current.errorText(error)
    ) {
        Button(onRetry) { Text(stringResource(R.string.retry)) }
    }
}

/** Con la letra grande, los botones van debajo del texto. */
@Composable
fun Banner(text: String, buttons: @Composable RowScope.() -> Unit = {}) {
    val least = 160.dp * LocalDensity.current.fontScale
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            horizontalArrangement = Arrangement.End,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(text, Modifier.weight(1f).widthIn(min = least).padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
            Row(content = buttons)
        }
    }
}

/** Qué ha pasado, para la persona: lo que diga la API o, si no dice nada, un texto propio. */
fun Resources.errorText(error: ApiException): String = when (error) {
    is ApiException.Network -> getString(R.string.error_offline_text)

    is ApiException.Http -> error.detail ?: getString(R.string.error_generic_text)

    // Contesta otro: la página de una wifi con registro, por ejemplo
    is ApiException.Unreadable -> getString(R.string.error_offline_text)

    is ApiException.SignedOut -> getString(R.string.session_expired)
}
