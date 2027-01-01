package com.jamonete.coquus.ui.account

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.jamonete.coquus.R
import com.jamonete.coquus.core.ThirdPartyLicenses
import com.jamonete.coquus.ui.common.WindowWidth
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

/**
 * Lo que lleva la aplicación hecho por otros y, al tocar uno, el texto de su licencia con sus avisos, que
 * es lo que piden. El inventario lo genera `build-aux/licenses.py`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    // null: aún se está leyendo; vacío: no se ha podido leer
    val licenses by produceState<ThirdPartyLicenses?>(null) {
        value = withContext(Dispatchers.IO) {
            try {
                ThirdPartyLicenses.parse(context.assets.open(ThirdPartyLicenses.ASSET).bufferedReader().use { it.readText() })
            } catch (_: IOException) {
                ThirdPartyLicenses()
            } catch (_: SerializationException) {
                ThirdPartyLicenses()
            }
        }
    }
    // La que está abierta, por su sitio en la lista
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    val library = open?.let { licenses?.libraries?.getOrNull(it) }
    BackHandler(enabled = library != null) { open = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(library?.name ?: stringResource(R.string.licenses), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton({ if (library != null) open = null else onBack() }) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
                    }
                }
            )
        }
    ) { insets ->
        val all = licenses ?: return@Scaffold
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            val width = Modifier.widthIn(max = WindowWidth.Reading).fillMaxSize()
            when {
                all.libraries.isEmpty() -> Text(stringResource(R.string.licenses_failed), width.padding(insets).padding(16.dp))

                library != null -> License(library, all.textsOf(library), insets, width)

                else -> LazyColumn(width, contentPadding = insets) {
                    itemsIndexed(all.libraries) { index, item ->
                        ListItem(
                            Modifier.clickable(role = Role.Button) { open = index },
                            supportingContent = { Text(item.summary()) }
                        ) { Text(item.name) }
                    }
                }
            }
        }
    }
}

@Composable
private fun License(library: ThirdPartyLicenses.Library, texts: List<ThirdPartyLicenses.Text>, insets: PaddingValues, modifier: Modifier) {
    LazyColumn(modifier.padding(horizontal = 16.dp), contentPadding = insets, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(library.summary(), style = MaterialTheme.typography.titleMedium)
            library.copyright?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (library.url.isNotBlank()) WebChip(stringResource(R.string.project_page), library.url)
            library.source?.let { WebChip(stringResource(R.string.source_code), it) }
        }
        items(texts) { text ->
            Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                    SelectionContainer { Text(text.readable(), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        if (library.artifacts.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.components),
                    Modifier.padding(top = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall
                )
            }
        }
        items(library.artifacts) {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** «2.3.1 · Apache-2.0». La versión, solo si es la misma en todos sus componentes. */
private fun ThirdPartyLicenses.Library.summary() = listOfNotNull(version, license).joinToString(" · ")

@Composable
private fun WebChip(label: String, address: String) {
    val context = LocalContext.current
    AssistChip(
        onClick = { context.open(Intent(Intent.ACTION_VIEW, address.toUri())) },
        label = { Text(label) },
        trailingIcon = { Icon(painterResource(R.drawable.ic_open), null) }
    )
}
