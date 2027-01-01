package com.jamonete.coquus

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Intent
import androidx.core.content.getSystemService
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jamonete.coquus.core.StepTimer
import com.jamonete.coquus.data.CacheDatabase
import com.jamonete.coquus.data.Kitchen
import com.jamonete.coquus.data.TimerAlarms
import com.jamonete.coquus.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** Los temporizadores con las alarmas y las notificaciones de Android, y lo que se recuerda al cocinar. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es", application = Application::class)
class KitchenTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val database = Room.inMemoryDatabaseBuilder(context, CacheDatabase::class.java).build()
    private val alarms = TimerAlarms(context)
    private val kitchen = Kitchen(database.dao(), alarms, CoroutineScope(Dispatchers.IO))
    private val scheduled get() = shadowOf(context.getSystemService<AlarmManager>()).scheduledAlarms
    private val notifications get() = shadowOf(context.getSystemService<NotificationManager>()).allNotifications

    @Before
    fun allow() {
        shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @After
    fun close() = database.close()

    private fun timer(step: Int = 1, left: Long = 600_000) =
        StepTimer("recipe-1", "Arroz", "s$step", step, 600, System.currentTimeMillis() + left)

    private fun timers() = runBlocking { kitchen.timers.first() }

    @Test
    fun `un temporizador pone una alarma y enseña la cuenta atrás`() = runBlocking {
        val timer = timer(step = 2)
        kitchen.start(timer).join()
        assertEquals(listOf(timer), timers())
        assertEquals(timer.endsAt, scheduled.single().triggerAtMs)
        val shown = notifications.single()
        assertEquals("Paso 2", shown.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(shown.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(timer.endsAt, shown.`when`)
    }

    @Test
    fun `sin permiso para alarmas exactas hay otra que suena con la aplicación abierta, y al darlo vuelve la exacta`() = runBlocking {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val timer = timer()
        kitchen.start(timer).join()
        assertEquals(listOf(timer.endsAt, timer.endsAt), scheduled.map { it.triggerAtMs })
        assertTrue(scheduled.all { it.alarmClockInfo == null })
        // Suena la primera que llegue, y la otra se quita
        scheduled.single { it.onAlarmListener != null }.onAlarmListener!!.onAlarm()
        assertEquals("¡Tiempo!", notifications.single().extras.getString(Notification.EXTRA_TITLE))
        assertTrue(scheduled.none { it.triggerAtMs == timer.endsAt })

        kitchen.start(timer).join()
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        kitchen.resume().join()
        assertEquals(timer.endsAt, scheduled.single().alarmClockInfo?.triggerTime)
    }

    @Test
    fun `al acabar suena hasta que alguien lo atiende y lleva a su paso`() = runBlocking {
        val timer = timer(step = 2, left = -1)
        kitchen.start(timer).join()
        alarms.ring(timer)
        val ringing = notifications.single()
        assertEquals("¡Tiempo!", ringing.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Paso 2 · Arroz", ringing.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(ringing.flags and Notification.FLAG_INSISTENT != 0)
        // Si no hay nadie, a los diez minutos se calla, pero se queda a la vista
        assertEquals(600_000.0, (scheduled.single().triggerAtMs - System.currentTimeMillis()).toDouble(), 5_000.0)
        alarms.quiet(timer)
        assertEquals(0, notifications.single().flags and Notification.FLAG_INSISTENT)
        val open = shadowOf(ringing.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, open.component?.className)
        assertEquals("recipe-1", open.getStringExtra(TimerAlarms.EXTRA_RECIPE))
        assertEquals(2, open.getIntExtra(TimerAlarms.EXTRA_STEP, 0))
        kitchen.stop(timer).join()
        assertTrue(notifications.isEmpty())
        assertTrue(scheduled.isEmpty())
        assertTrue(timers().isEmpty())
        // Ya atendido, no vuelve a salir
        alarms.quiet(timer)
        assertTrue(notifications.isEmpty())
    }

    @Test
    fun `un minuto más cuenta desde ahora si ya había acabado`() = runBlocking {
        val running = timer(step = 1)
        val finished = timer(step = 2, left = -30_000)
        kitchen.start(running).join()
        kitchen.start(finished).join()
        kitchen.extend(running).join()
        kitchen.extend(finished).join()
        val (first, second) = timers()
        assertEquals("s2", first.stepId)
        assertEquals(60_000.0, (first.endsAt - System.currentTimeMillis()).toDouble(), 5_000.0)
        assertEquals(running.endsAt + 60_000, second.endsAt)
        // Cada uno con su alarma, y no una más por cada cambio
        assertEquals(listOf(first.endsAt, second.endsAt), scheduled.map { it.triggerAtMs }.sorted())
        assertEquals(2, notifications.size)
    }

    @Test
    fun `al abrir la aplicación se rehacen las alarmas y se olvidan los que nadie atendió`() = runBlocking {
        val running = timer(step = 1)
        val finished = timer(step = 2, left = -60_000)
        kitchen.start(running).join()
        kitchen.start(finished).join()
        kitchen.start(timer(step = 3, left = -2 * 3_600_000)).join()
        // Lo que hace un reinicio
        scheduled.toList().forEach { context.getSystemService<AlarmManager>()!!.cancel(it.operation!!) }
        kitchen.resume().join()
        assertEquals(listOf(finished, running), timers())
        // El que ya sonó no vuelve a sonar
        assertEquals(listOf(running.endsAt), scheduled.map { it.triggerAtMs })
    }

    @Test
    fun `al borrar la copia local no queda nada pendiente de sonar`() = runBlocking {
        kitchen.start(timer()).join()
        kitchen.update("recipe-1", 1) { it.toggle("i1") }.join()
        kitchen.clear()
        assertTrue(timers().isEmpty())
        assertNull(kitchen.progress("recipe-1").first())
        assertTrue(scheduled.isEmpty())
        assertTrue(notifications.isEmpty())
    }

    @Test
    fun `lo marcado vale para una versión de la receta`() = runBlocking {
        kitchen.update("recipe-1", 1) { it.copy(factor = 2.0) }.join()
        kitchen.update("recipe-1", 1) { it.toggle("i1") }.join()
        kitchen.update("recipe-2", 1) { it.toggle("otro") }.join()
        val saved = kitchen.progress("recipe-1").first()!!
        assertEquals(2.0, saved.factor, 0.0)
        assertEquals(setOf("i1"), saved.done)
        // La receta ha cambiado: se empieza de cero
        kitchen.update("recipe-1", 2) { it.toggle("i2") }.join()
        assertEquals(setOf("i2"), kitchen.progress("recipe-1").first()!!.done)
        kitchen.update("recipe-1", 2) { it.toggle("i2") }.join()
        assertNull(kitchen.progress("recipe-1").first())
        assertEquals(setOf("otro"), kitchen.progress("recipe-2").first()!!.done)
    }

    @Test
    fun `un aviso que no se entiende no cierra nada`() {
        val receiver = Class.forName("com.jamonete.coquus.data.TimerReceiver").getDeclaredConstructor().newInstance() as BroadcastReceiver
        receiver.onReceive(context, Intent(TimerAlarms.ACTION_FINISHED))
        receiver.onReceive(context, Intent(TimerAlarms.ACTION_FINISHED).putExtra(TimerAlarms.EXTRA_TIMER, "{}"))
    }
}
