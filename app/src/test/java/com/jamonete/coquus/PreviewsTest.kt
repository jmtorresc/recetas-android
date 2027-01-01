package com.jamonete.coquus

import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.lang.reflect.Method
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Las vistas previas solo las llama Android Studio: aquí se ve si alguna ha dejado de dibujarse. */
@RunWith(AndroidJUnit4::class)
class PreviewsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "es-w411dp-h891dp")
    fun `se dibujan en un móvil`() = drawAll()

    @Test
    @Config(qualifiers = "es-w1480dp-h924dp")
    fun `se dibujan en una tableta`() = drawAll()

    private fun drawAll() {
        val previews = Class.forName("com.jamonete.coquus.ui.PreviewsKt").declaredMethods
            .filter { it.name.endsWith("Preview") }
            .onEach { it.isAccessible = true }
        assertEquals(6, previews.size)
        var shown: Method by mutableStateOf(previews.first())
        compose.setContent {
            val composer: Composer = currentComposer
            key(shown.name) { shown.invoke(null, composer, 0) }
        }
        previews.forEach {
            shown = it
            compose.waitForIdle()
            compose.onAllNodesWithText("arroz", substring = true, ignoreCase = true).onFirst().assertExists()
        }
    }
}
