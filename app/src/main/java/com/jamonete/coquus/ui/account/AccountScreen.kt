package com.jamonete.coquus.ui.account

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings.ACTION_APP_LOCALE_SETTINGS
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.jamonete.coquus.AppGraph
import com.jamonete.coquus.BuildConfig
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Account
import com.jamonete.coquus.data.ApiException
import com.jamonete.coquus.data.Appearance
import com.jamonete.coquus.data.SyncStatus
import com.jamonete.coquus.data.ThemeMode
import com.jamonete.coquus.ui.common.ConfirmDialog
import com.jamonete.coquus.ui.common.FitText
import com.jamonete.coquus.ui.common.WindowWidth
import com.jamonete.coquus.ui.common.problemText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun AccountScreen(graph: AppGraph, accountUrl: String, onOrganize: () -> Unit, onLicenses: () -> Unit) {
    val account by graph.account.account.collectAsStateWithLifecycle(null)
    val appearance by graph.appearance.collectAsStateWithLifecycle()
    val keepScreenOn by graph.settings.keepScreenOn.collectAsStateWithLifecycle(true)
    val status by graph.sync.status.collectAsStateWithLifecycle(SyncStatus())
    var leaving by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(graph) {
        // Si no se puede poner al día, se queda lo que ya se sabía
        runCatching { graph.account.refresh() }.onFailure { if (it !is ApiException) throw it }
    }
    AccountContent(
        account,
        appearance ?: Appearance(),
        keepScreenOn,
        status,
        onMode = { graph.scope.launch { graph.settings.setMode(it) } },
        onDynamicColor = { graph.scope.launch { graph.settings.setDynamicColor(it) } },
        onKeepScreenOn = { graph.scope.launch { graph.settings.setKeepScreenOn(it) } },
        onLanguage = { context.openLanguage() },
        onManage = { context.open(Intent(Intent.ACTION_VIEW, accountUrl.toUri())) },
        onErase = {
            // Se borran en la página de la cuenta, con la contraseña. Al volver hay que mirar qué ha quedado
            graph.sync.forget()
            context.open(Intent(Intent.ACTION_VIEW, "$accountUrl/datos".toUri()))
        },
        onDelete = { context.open(Intent(Intent.ACTION_VIEW, "$accountUrl#borrar".toUri())) },
        onPrivacy = { context.open(Intent(Intent.ACTION_VIEW, accountUrl.toUri().buildUpon().path("/privacidad").build())) },
        onTerms = { context.open(Intent(Intent.ACTION_VIEW, accountUrl.toUri().buildUpon().path("/condiciones").build())) },
        onOrganize = onOrganize,
        onUsers = { context.open(Intent(Intent.ACTION_VIEW, "$accountUrl/usuarios".toUri())) },
        onSync = { graph.scope.launch { graph.sync.run() } },
        onSignOut = { graph.scope.launch { if (graph.unsent.first()) leaving = true else graph.signOut() } },
        onLicenses = onLicenses
    )
    if (leaving) {
        ConfirmDialog(
            stringResource(R.string.sign_out_title),
            stringResource(R.string.sign_out_text),
            stringResource(R.string.sign_out),
            onConfirm = { graph.signOut() },
            onDismiss = { leaving = false }
        )
    }
}

/** El idioma de una aplicación se elige en los ajustes de Android, desde la versión 13. */
private fun Context.openLanguage() {
    if (Build.VERSION.SDK_INT >= 33) open(Intent(ACTION_APP_LOCALE_SETTINGS, "package:$packageName".toUri()))
}

internal fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Un aparato sin navegador o sin esa pantalla de ajustes: no hay adónde ir
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountContent(
    account: Account?,
    appearance: Appearance,
    keepScreenOn: Boolean,
    status: SyncStatus,
    onMode: (ThemeMode) -> Unit,
    onDynamicColor: (Boolean) -> Unit,
    onKeepScreenOn: (Boolean) -> Unit,
    onLanguage: () -> Unit,
    onManage: () -> Unit,
    onErase: () -> Unit,
    onDelete: () -> Unit,
    onPrivacy: () -> Unit,
    onTerms: () -> Unit,
    onOrganize: () -> Unit,
    onUsers: () -> Unit,
    onSync: () -> Unit,
    onSignOut: () -> Unit,
    onLicenses: () -> Unit
) {
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_account)) }) }) { insets ->
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(insets), Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = WindowWidth.Reading).fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Group {
                    account?.let {
                        ListItem(
                            supportingContent = { Text(it.email) },
                            leadingContent = { Avatar(it.avatarUrl) },
                            colors = transparent()
                        ) { Text(it.name, style = MaterialTheme.typography.titleMedium) }
                    }
                    Action(
                        stringResource(R.string.manage_account),
                        R.drawable.ic_open,
                        onManage,
                        stringResource(R.string.manage_account_text)
                    )
                    Action(stringResource(R.string.erase_data), R.drawable.ic_open, onErase, stringResource(R.string.erase_data_text))
                    Action(
                        stringResource(R.string.delete_account),
                        R.drawable.ic_open,
                        onDelete,
                        stringResource(R.string.delete_account_text)
                    )
                }
                // Lo que es de todas las cuentas
                if (account?.isAdmin == true) {
                    Group {
                        Action(stringResource(R.string.organize), R.drawable.ic_next, onOrganize, stringResource(R.string.organize_text))
                        Action(stringResource(R.string.users), R.drawable.ic_open, onUsers, stringResource(R.string.users_text))
                    }
                }
                Group { Action(stringResource(R.string.sync), R.drawable.ic_sync, onSync, syncText(status)) }
                Heading(R.string.appearance)
                Group {
                    ThemeChoice(appearance.mode, onMode)
                    if (Build.VERSION.SDK_INT >= 31) {
                        SwitchRow(R.string.dynamic_color, R.string.dynamic_color_text, appearance.dynamicColor, onDynamicColor)
                    }
                    // Antes de Android 13 las aplicaciones van en el idioma del sistema
                    if (Build.VERSION.SDK_INT >= 33) Action(stringResource(R.string.language), R.drawable.ic_open, onLanguage)
                }
                Heading(R.string.cooking)
                Group { SwitchRow(R.string.keep_screen_on, R.string.keep_screen_on_text, keepScreenOn, onKeepScreenOn) }
                Heading(R.string.about)
                Group {
                    ListItem(
                        supportingContent = { Text(stringResource(R.string.version, BuildConfig.VERSION_NAME)) },
                        colors = transparent()
                    ) { Text(stringResource(R.string.app_name)) }
                    Action(stringResource(R.string.terms), R.drawable.ic_open, onTerms)
                    Action(stringResource(R.string.privacy), R.drawable.ic_open, onPrivacy)
                    Action(stringResource(R.string.licenses), R.drawable.ic_next, onLicenses, stringResource(R.string.licenses_text))
                }
                Group { Action(stringResource(R.string.sign_out), R.drawable.ic_logout, onSignOut) }
            }
        }
    }
}

@Composable
private fun syncText(status: SyncStatus): String {
    val at = status.at
    return when {
        status.running -> stringResource(R.string.sync_running)
        !status.connected || status.problem != null -> LocalResources.current.problemText(status)
        at == null -> stringResource(R.string.sync_never)
        System.currentTimeMillis() - at < DateUtils.MINUTE_IN_MILLIS -> stringResource(R.string.sync_now)
        else -> stringResource(R.string.sync_last, DateUtils.getRelativeTimeSpanString(at))
    }
}

/** La foto de la cuenta. Debajo está el icono de siempre, que es lo que se ve si no tiene o no se puede traer. */
@Composable
private fun Avatar(url: String?) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), Alignment.Center) {
        Icon(painterResource(R.drawable.ic_person), null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        url?.let { AsyncImage(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

@Composable
private fun Heading(@StringRes text: Int) {
    Text(
        stringResource(text),
        Modifier.padding(start = 16.dp, top = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.secondary
    )
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium) {
        Column { content() }
    }
}

@Composable
private fun Action(title: String, @DrawableRes icon: Int, onClick: () -> Unit, text: String? = null) {
    ListItem(
        Modifier.clickable(role = Role.Button, onClick = onClick),
        supportingContent = text?.let { { Text(it) } },
        trailingContent = { Icon(painterResource(icon), null) },
        colors = transparent()
    ) { Text(title) }
}

@Composable
private fun ThemeChoice(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    val options = listOf(
        ThemeMode.System to R.string.theme_system,
        ThemeMode.Light to R.string.theme_light,
        ThemeMode.Dark to R.string.theme_dark
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
        options.forEachIndexed { index, (mode, label) ->
            SegmentedButton(
                selected = mode == selected,
                onClick = { onSelect(mode) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                label = { FitText(stringResource(label)) }
            )
        }
    }
}

@Composable
private fun SwitchRow(@StringRes title: Int, @StringRes text: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange),
        supportingContent = { Text(stringResource(text)) },
        trailingContent = { Switch(checked, onCheckedChange = null) },
        colors = transparent()
    ) { Text(stringResource(title)) }
}

@Composable
private fun transparent() = ListItemDefaults.colors(containerColor = Color.Transparent)
