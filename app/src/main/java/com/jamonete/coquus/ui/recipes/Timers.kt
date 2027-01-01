package com.jamonete.coquus.ui.recipes

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.jamonete.coquus.R
import com.jamonete.coquus.core.StepTimer
import com.jamonete.coquus.ui.common.ShortWindow
import com.jamonete.coquus.ui.common.duration
import com.jamonete.coquus.ui.common.windowHeight
import kotlinx.coroutines.delay

/**
 * Lo que se puede hacer con los temporizadores. [show] lleva al paso en el que se puso, y [notify] vuelve
 * a anunciar los que ya estaban en marcha al dar permiso para avisar.
 */
class TimerActions(
    val start: (seconds: Int) -> Unit,
    val extend: (StepTimer) -> Unit,
    val stop: (StepTimer) -> Unit,
    val show: (StepTimer) -> Unit,
    val notify: () -> Unit
)

/**
 * Los temporizadores que propone el paso a la vista ([times], en segundos) y los que están en marcha, sean
 * del paso que sean. Siempre se puede poner otro.
 */
@Composable
fun TimerBar(timers: List<StepTimer>, recipeId: String, times: List<Int>, actions: TimerActions) {
    val (silent, ask) = rememberNotifications(actions.notify)
    val start = { seconds: Int ->
        actions.start(seconds)
        ask()
    }
    var choosing by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            timers.isEmpty() -> Unit

            silent -> Warning(R.string.timer_silent, R.string.timer_allow, Context::openNotificationSettings)

            Build.VERSION.SDK_INT >= 31 && rememberLate() ->
                Warning(R.string.timer_late, R.string.timer_late_allow, Context::openAlarmSettings)
        }
        TimerFlow {
            times.forEach {
                FilledTonalButton({ start(it) }, Modifier.heightIn(min = 48.dp)) {
                    Icon(painterResource(R.drawable.ic_timer), stringResource(R.string.timer), Modifier.size(20.dp))
                    Text(seconds(it), Modifier.padding(start = 8.dp))
                }
            }
            if (times.isEmpty() && timers.isEmpty()) {
                TextButton({ choosing = true }, Modifier.heightIn(min = 48.dp)) {
                    Icon(painterResource(R.drawable.ic_timer), null, Modifier.size(20.dp))
                    Text(stringResource(R.string.timer), Modifier.padding(start = 8.dp))
                }
            } else {
                IconButton({ choosing = true }) { Icon(painterResource(R.drawable.ic_plus), stringResource(R.string.timer_other)) }
            }
            timers.forEach { RunningTimer(it, here = it.recipeId == recipeId, actions) }
        }
    }
    if (choosing) {
        TimeSheet(onClose = { choosing = false }) {
            choosing = false
            start(it)
        }
    }
}

/**
 * En las filas que hagan falta, sin pasar de un cuarto de la altura; en un móvil apaisado, en una sola que
 * se desplaza de lado. El sitio es para el paso.
 */
@Composable
private fun TimerFlow(content: @Composable () -> Unit) {
    val gap = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    val height = windowHeight()
    if (height < ShortWindow) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = gap,
            verticalAlignment = Alignment.CenterVertically
        ) { content() }
    } else {
        FlowRow(
            Modifier.heightIn(max = height * .25f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = gap,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) { content() }
    }
}

@Composable
private fun RunningTimer(timer: StepTimer, here: Boolean, actions: TimerActions) {
    val left = secondsLeft(timer)
    val finished = left == 0
    val colors = MaterialTheme.colorScheme
    Surface(
        { actions.show(timer) },
        shape = MaterialTheme.shapes.large,
        color = if (finished) colors.primary else colors.secondaryContainer
    ) {
        Row(Modifier.heightIn(min = 56.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            val description = if (finished) {
                "${stringResource(R.string.timer_finished)} ${stringResource(R.string.timer_of, timer.step, timer.title)}"
            } else {
                // Al minuto: que TalkBack no lo lea cada segundo
                stringResource(R.string.timer_left, timer.step, LocalResources.current.duration((left + 59) / 60))
            }
            Column(
                Modifier.clearAndSetSemantics {
                    contentDescription = description
                    if (finished) liveRegion = LiveRegionMode.Assertive
                }
            ) {
                Text(
                    if (finished) stringResource(R.string.timer_finished) else DateUtils.formatElapsedTime(left.toLong()),
                    // Las cifras, todas del mismo ancho: que no baile al cambiar
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    if (here) stringResource(R.string.step_number, timer.step) else timer.title,
                    Modifier.widthIn(max = 160.dp),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // Estrecho: que en un móvil quepan dos temporizadores en la misma fila
            TextButton({ actions.extend(timer) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringResource(R.string.timer_extend), color = if (finished) colors.onPrimary else colors.onSecondaryContainer)
            }
            IconButton({ actions.stop(timer) }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.timer_stop)) }
        }
    }
}

/** Lo que falta, segundo a segundo; 0 cuando ha acabado. */
@Composable
private fun secondsLeft(timer: StepTimer): Int {
    fun left() = (timer.endsAt - System.currentTimeMillis()).coerceAtLeast(0)
    val milliseconds by produceState(left(), timer.endsAt) {
        while (true) {
            value = left()
            if (value == 0L) break
            // Hasta que cambie la cifra
            delay((value - 1) % 1000 + 1)
        }
    }
    return ((milliseconds + 999) / 1000).toInt()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeSheet(onClose: () -> Unit, onChoose: (seconds: Int) -> Unit) = ModalBottomSheet(onClose) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(stringResource(R.string.timer_choose), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CHOICES.forEach { minutes ->
                OutlinedButton({ onChoose(minutes * 60) }, Modifier.heightIn(min = 48.dp)) {
                    Text(LocalResources.current.duration(minutes))
                }
            }
        }
    }
}

@Composable
private fun Warning(@StringRes text: Int, @StringRes button: Int, open: Context.() -> Unit) {
    val context = LocalContext.current
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Hint(stringResource(text), Modifier.weight(1f, fill = false))
        TextButton({ context.open() }) { Text(stringResource(button)) }
    }
}

/** Si la aplicación no puede avisar, y cómo pedirlo. Android solo lo pregunta las primeras veces. */
@Composable
private fun rememberNotifications(onAllowed: () -> Unit): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    fun check() = NotificationManagerCompat.from(context).areNotificationsEnabled()
    var allowed by remember { mutableStateOf(check()) }
    var asking by remember { mutableStateOf(false) }

    fun update() {
        val before = allowed
        allowed = check()
        if (allowed && !before) onAllowed()
    }
    // Se puede cambiar en los ajustes y volver
    LifecycleResumeEffect(Unit) {
        update()
        onPauseOrDispose { }
    }
    val launcher = rememberLauncherForActivityResult(RequestPermission()) {
        asking = false
        update()
    }
    return Pair(!allowed && !asking) {
        if (!allowed && Build.VERSION.SDK_INT >= 33) {
            asking = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** Si Android puede retrasar los temporizadores. Al dar el permiso, TimerReceiver vuelve a poner las alarmas. */
@RequiresApi(31)
@Composable
private fun rememberLate(): Boolean {
    val context = LocalContext.current
    fun check() = context.getSystemService<AlarmManager>()?.canScheduleExactAlarms() == false
    var late by remember { mutableStateOf(check()) }
    LifecycleResumeEffect(Unit) {
        late = check()
        onPauseOrDispose { }
    }
    return late
}

@RequiresApi(31)
private fun Context.openAlarmSettings() =
    startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", packageName, null)))

private fun Context.openNotificationSettings() =
    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

@Composable
private fun seconds(value: Int): String = when {
    value < 60 -> stringResource(R.string.seconds, value)
    value % 60 == 0 -> LocalResources.current.duration(value / 60)
    else -> DateUtils.formatElapsedTime(value.toLong())
}

private val CHOICES = listOf(1, 2, 3, 5, 8, 10, 12, 15, 20, 25, 30, 40, 45, 60, 90, 120)
