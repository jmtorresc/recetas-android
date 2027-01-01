package com.jamonete.coquus.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.jamonete.coquus.R
import com.jamonete.coquus.RecetasApplication
import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.StepTimer
import com.jamonete.coquus.ui.MainActivity
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Job

/**
 * Lo que un temporizador tiene fuera de la aplicación: una notificación con la cuenta atrás y una alarma
 * del sistema, que avisa a su hora aunque la aplicación esté cerrada o la pantalla, apagada.
 */
class TimerAlarms(private val context: Context) {
    private val alarms = context.getSystemService<AlarmManager>()!!
    private val notifications = NotificationManagerCompat.from(context)
    private val listeners = ConcurrentHashMap<String, AlarmManager.OnAlarmListener>()

    init {
        val sound = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        notifications.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(RUNNING, NotificationManager.IMPORTANCE_LOW)
                    .setName(context.getString(R.string.channel_running))
                    .build(),
                NotificationChannelCompat.Builder(FINISHED, NotificationManager.IMPORTANCE_HIGH)
                    .setName(context.getString(R.string.channel_finished))
                    .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), sound)
                    .setVibrationEnabled(true)
                    .build()
            )
        )
    }

    @SuppressLint("MissingPermission") // El de las alarmas se comprueba en canBeExact()
    fun set(timer: StepTimer) {
        cancel(timer)
        val fire = broadcast(timer, ACTION_FINISHED)
        if (canBeExact()) {
            // La única que no se retrasa con el dispositivo en reposo
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(timer.endsAt, open(timer)), fire)
        } else {
            // Esta puede retrasarse mucho. Con la aplicación abierta suena antes la otra, que no pide permiso
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endsAt, fire)
            val listener = AlarmManager.OnAlarmListener { ring(timer) }
            listeners[timer.id] = listener
            alarms.setExact(AlarmManager.RTC_WAKEUP, timer.endsAt, timer.id, listener, null)
        }
        val left = notification(timer, RUNNING)
            .setContentTitle(context.getString(R.string.step_number, timer.step))
            .setOngoing(true)
            // Desde Android 16, también en la barra de estado
            .setRequestPromotedOngoing(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(timer.endsAt)
            .setShowWhen(true)
            .build()
        show(timer, left)
    }

    fun cancel(timer: StepTimer) {
        alarms.cancel(broadcast(timer, ACTION_FINISHED))
        alarms.cancel(broadcast(timer, ACTION_QUIET))
        listeners.remove(timer.id)?.let(alarms::cancel)
        notifications.cancel(timer.id, NOTIFICATION)
    }

    /** Suena hasta que alguien lo atienda. Si no hay nadie, al rato se calla y el aviso se queda. */
    @SuppressLint("MissingPermission") // El de las alarmas se comprueba en canBeExact()
    fun ring(timer: StepTimer) {
        cancel(timer)
        val finished = finished(timer).build()
        finished.flags = finished.flags or Notification.FLAG_INSISTENT
        show(timer, finished)
        val at = System.currentTimeMillis() + RINGING_MS
        val quiet = broadcast(timer, ACTION_QUIET)
        // Una normal se puede retrasar muchos minutos, y mientras seguiría sonando
        if (canBeExact()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, quiet)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, quiet)
        }
    }

    fun quiet(timer: StepTimer) {
        // Si ya no está, es que se ha abierto desde ella
        if (notifications.activeNotifications.any { it.tag == timer.id }) show(timer, finished(timer).setSilent(true).build())
    }

    private fun finished(timer: StepTimer) = notification(timer, FINISHED)
        .setContentTitle(context.getString(R.string.timer_finished))
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setAutoCancel(true)
        // Quitarla es atenderla
        .setDeleteIntent(broadcast(timer, ACTION_STOP))

    private fun notification(timer: StepTimer, channel: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(context.getColor(R.color.ic_launcher_background))
        .setContentText(if (channel == RUNNING) timer.title else context.getString(R.string.timer_of, timer.step, timer.title))
        .setContentIntent(open(timer))
        // Cada uno por su lado: agrupados no se ve la cuenta atrás
        .setGroup(timer.id)
        .addAction(0, context.getString(R.string.timer_extend), broadcast(timer, ACTION_EXTEND))
        .addAction(0, context.getString(R.string.timer_stop), broadcast(timer, ACTION_STOP))

    private fun show(timer: StepTimer, notification: Notification) {
        val allowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (allowed) notifications.notify(timer.id, NOTIFICATION, notification)
    }

    /** Desde Android 14 hay que dar este permiso en los ajustes; en 12 y 13 se puede quitar, y antes no existe. */
    private fun canBeExact() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    private fun open(timer: StepTimer) = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .setData(uri(timer))
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_RECIPE, timer.recipeId)
            .putExtra(EXTRA_STEP, timer.step),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun broadcast(timer: StepTimer, action: String) = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, TimerReceiver::class.java)
            .setAction(action)
            .setData(uri(timer))
            // Que suene ya, sin esperar turno
            .setFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtra(EXTRA_TIMER, AppJson.encodeToString(timer)),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Distingue lo de un temporizador de lo de los demás. */
    private fun uri(timer: StepTimer) = Uri.fromParts("timer", timer.id, null)

    companion object {
        const val EXTRA_RECIPE = "recipe"
        const val EXTRA_STEP = "step"
        internal const val EXTRA_TIMER = "timer"
        internal const val ACTION_FINISHED = "com.jamonete.coquus.TIMER_FINISHED"
        internal const val ACTION_QUIET = "com.jamonete.coquus.TIMER_QUIET"
        internal const val ACTION_EXTEND = "com.jamonete.coquus.TIMER_EXTEND"
        internal const val ACTION_STOP = "com.jamonete.coquus.TIMER_STOP"
        internal const val RUNNING = "timers"
        internal const val FINISHED = "timers_finished"
        private const val NOTIFICATION = 1
        private const val RINGING_MS = 10 * 60_000L
    }
}

/** Recibe las alarmas y los botones de las notificaciones; solo lo puede llamar la propia aplicación. */
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph by lazy { (context.applicationContext as RecetasApplication).graph }
        if (intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) return finish(graph.kitchen.resume())
        val timer = intent.getStringExtra(TimerAlarms.EXTRA_TIMER)?.let { decode<StepTimer>(it) } ?: return
        val job = when (intent.action) {
            TimerAlarms.ACTION_FINISHED -> return graph.alarms.ring(timer)
            TimerAlarms.ACTION_QUIET -> return graph.alarms.quiet(timer)
            TimerAlarms.ACTION_EXTEND -> graph.kitchen.extend(timer)
            TimerAlarms.ACTION_STOP -> graph.kitchen.stop(timer)
            else -> return
        }
        finish(job)
    }

    /** Que Android no pare la aplicación antes de guardarlo. */
    private fun finish(job: Job) {
        val pending = goAsync()
        job.invokeOnCompletion { pending.finish() }
    }
}
