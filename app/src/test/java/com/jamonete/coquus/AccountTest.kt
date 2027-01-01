package com.jamonete.coquus

import android.app.Application
import android.content.Intent
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.jamonete.coquus.core.ThirdPartyLicenses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Los ajustes de este dispositivo y las licencias, en la sección Cuenta. */
class AccountTest : AppHarness() {
    private fun openAccount() {
        open()
        waitFor("Receta 1")
        tab("Cuenta").performClick()
        waitFor("ana@example.com")
    }

    private fun cook() {
        tab("Recetas").performClick()
        waitFor("4 recetas")
        compose.onNodeWithText("Receta 2").performClick()
        waitFor("200 g de harina")
        compose.onNodeWithContentDescription("Cocinar").performClick()
        compose.waitUntil(WAIT_MS) {
            runCatching { compose.onNodeWithContentDescription("Salir del modo cocina").assertExists() }.isSuccess
        }
    }

    @Test
    fun `al cocinar la pantalla no se apaga, salvo que se elija lo contrario`() {
        openAccount()
        cook()
        compose.waitForIdle()
        assertTrue(view.keepScreenOn)
        compose.onNodeWithContentDescription("Salir del modo cocina").performClick()
        waitFor("200 g de harina")
        assertFalse(view.keepScreenOn)
        compose.onNodeWithContentDescription("Volver").performClick()

        tab("Cuenta").performClick()
        val switch = compose.onNode(hasText("Pantalla encendida") and isToggleable())
        switch.performScrollTo().assertIsOn().performClick()
        waitForNode { switch.assertIsOff() }
        cook()
        waitForNode { assertFalse(view.keepScreenOn) }
    }

    @Test
    fun `borrar mis datos abre esa parte de la página de la cuenta`() {
        openAccount()
        compose.onNodeWithText("Borrar mis datos").performScrollTo().performClick()
        val intent = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("${server.config().accountUrl}/datos", intent.dataString)
    }

    @Test
    fun `las condiciones de uso se abren desde Cuenta`() {
        openAccount()
        compose.onNodeWithText("Condiciones de uso").performScrollTo().performClick()
        val intent = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals("/condiciones", intent.data?.path)
    }

    @Test
    fun `la cuenta se elimina desde Cuenta, en su página`() {
        openAccount()
        compose.onNodeWithText("Eliminar mi cuenta").performScrollTo().performClick()
        val intent = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals("borrar", intent.data?.fragment)
        assertEquals(true, intent.data?.path?.endsWith("/cuenta"))
    }

    @Test
    fun `la política de privacidad se abre desde Cuenta`() {
        openAccount()
        compose.onNodeWithText("Política de privacidad").performScrollTo().performClick()
        val intent = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals("/privacidad", intent.data?.path)
    }

    @Test
    fun `las licencias se leen, y atrás vuelve primero a la lista`() = licenses()

    @Test
    @Config(qualifiers = "es-w1280dp-h800dp")
    fun `las licencias también se leen en una tableta`() = licenses()

    private fun licenses() {
        openAccount()
        compose.onNodeWithText("Licencias de terceros").performScrollTo().performClick()
        waitFor("AndroidX (Jetpack)")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("OkHttp"))
        compose.onNode(hasText("OkHttp") and hasClickAction()).performClick()
        waitFor("Apache License 2.0")
        compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("Licencias de terceros")
        compose.onNodeWithContentDescription("Volver").performClick()
        waitFor("ana@example.com")
    }

    @Test
    fun `los párrafos de una licencia no se quedan cortados a 80 columnas`() {
        val text = ThirdPartyLicenses.Text("MIT", "\n  Permission is\n  granted\n\n   THE SOFTWARE\n")
        assertEquals("Permission is granted\n\nTHE SOFTWARE", text.readable())
    }
}
