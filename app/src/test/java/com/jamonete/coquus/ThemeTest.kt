package com.jamonete.coquus

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.jamonete.coquus.ui.common.categoryStyle
import com.jamonete.coquus.ui.theme.DarkColors
import com.jamonete.coquus.ui.theme.LightColors
import org.junit.Assert.assertTrue
import org.junit.Test

/** Contraste AA de la paleta: 4,5 en los textos y 3 en los iconos y los textos grandes. */
class ThemeTest {
    private fun contrast(one: Color, other: Color): Float {
        val (light, dark) = listOf(one.luminance(), other.luminance()).sortedDescending()
        return (light + .05f) / (dark + .05f)
    }

    private fun check(name: String, text: Color, background: Color, minimum: Float = 4.5f) {
        val value = contrast(text, background)
        assertTrue("$name: $value", value >= minimum)
    }

    @Test fun `el tema claro se lee`() = check("claro", LightColors)

    @Test fun `el tema oscuro se lee`() = check("oscuro", DarkColors)

    private fun check(name: String, colors: ColorScheme) = with(colors) {
        val surfaces = listOf(
            surface,
            surfaceContainerLowest,
            surfaceContainerLow,
            surfaceContainer,
            surfaceContainerHigh,
            surfaceContainerHighest
        )
        surfaces.forEachIndexed { index, background ->
            check("$name, texto en la superficie $index", onSurface, background)
            check("$name, texto secundario en la superficie $index", onSurfaceVariant, background)
        }
        listOf(surface, surfaceContainerLow).forEach { background ->
            listOf(primary, secondary, tertiary, error).forEach { check("$name, $it", it, background) }
        }
        check("$name, primario", onPrimary, primary)
        check("$name, contenedor primario", onPrimaryContainer, primaryContainer)
        check("$name, secundario", onSecondary, secondary)
        check("$name, contenedor secundario", onSecondaryContainer, secondaryContainer)
        check("$name, terciario", onTertiary, tertiary)
        check("$name, contenedor terciario", onTertiaryContainer, tertiaryContainer)
        check("$name, error", onError, error)
        check("$name, contenedor de error", onErrorContainer, errorContainer)
        check("$name, aviso", inverseOnSurface, inverseSurface)
        check("$name, botón en un aviso", inversePrimary, inverseSurface)
        check("$name, borde", outline, surface, minimum = 3f)
    }

    @Test
    fun `el nombre de cada categoría se lee sobre su color`() {
        val icons = listOf("appetizer", "first-course", "meat", "fish", "dessert", "drink", "sauce", "side-dish", null)
        icons.forEach { check("categoría $it", Color.White, categoryStyle(it).start, minimum = 3f) }
    }
}
