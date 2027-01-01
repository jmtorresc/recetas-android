package com.jamonete.coquus.ui.theme

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.jamonete.coquus.data.Appearance
import com.jamonete.coquus.data.ThemeMode

/*
 * Material 3 con la paleta Blueberry, la misma que la web (Web/src/plugins/vuetify.ts): noche, ciruela,
 * arándano, flor y niebla. ThemeTest comprueba que los textos llegan al contraste AA.
 */
internal val LightColors = lightColorScheme(
    primary = Color(0xFF414D77),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD9DEF2),
    onPrimaryContainer = Color(0xFF262D47),
    inversePrimary = Color(0xFFC2C7DD),
    secondary = Color(0xFF705471),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6DAE8),
    onSecondaryContainer = Color(0xFF3E2C40),
    tertiary = Color(0xFF8A5A00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE3B3),
    onTertiaryContainer = Color(0xFF4A3000),
    background = Color(0xFFEEF0F7),
    onBackground = Color(0xFF262D47),
    surface = Color(0xFFEEF0F7),
    onSurface = Color(0xFF262D47),
    surfaceVariant = Color(0xFFDFE2F0),
    onSurfaceVariant = Color(0xFF4A5478),
    surfaceTint = Color(0xFF414D77),
    inverseSurface = Color(0xFF262D47),
    inverseOnSurface = Color(0xFFEEF0F7),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF601410),
    outline = Color(0xFF6B7494),
    outlineVariant = Color(0xFFC9CEE0),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD5D9E8),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFE4E7F2),
    surfaceContainerHigh = Color(0xFFDFE2F0),
    surfaceContainerHighest = Color(0xFFD8DCEC)
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFC2C7DD),
    onPrimary = Color(0xFF262D47),
    primaryContainer = Color(0xFF414D77),
    onPrimaryContainer = Color(0xFFE4E7F5),
    inversePrimary = Color(0xFF414D77),
    secondary = Color(0xFFD1B9C6),
    onSecondary = Color(0xFF3D2C3E),
    secondaryContainer = Color(0xFF574259),
    onSecondaryContainer = Color(0xFFF1E3EE),
    tertiary = Color(0xFFE9C46A),
    onTertiary = Color(0xFF3F2E00),
    tertiaryContainer = Color(0xFF5B4300),
    onTertiaryContainer = Color(0xFFFFE3B3),
    background = Color(0xFF161A2B),
    onBackground = Color(0xFFECEEF6),
    surface = Color(0xFF161A2B),
    onSurface = Color(0xFFECEEF6),
    surfaceVariant = Color(0xFF343C5C),
    onSurfaceVariant = Color(0xFFC2C7DD),
    surfaceTint = Color(0xFFC2C7DD),
    inverseSurface = Color(0xFFECEEF6),
    inverseOnSurface = Color(0xFF262D47),
    error = Color(0xFFFF9A93),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    outline = Color(0xFF8E97B8),
    outlineVariant = Color(0xFF3B4364),
    surfaceBright = Color(0xFF343C5C),
    surfaceDim = Color(0xFF101423),
    surfaceContainerLowest = Color(0xFF101423),
    surfaceContainerLow = Color(0xFF1F2540),
    surfaceContainer = Color(0xFF1B2036),
    surfaceContainerHigh = Color(0xFF272E4C),
    surfaceContainerHighest = Color(0xFF303858)
)

private val RecetasShapes = Shapes(medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(24.dp))

@Composable
fun RecetasTheme(appearance: Appearance = Appearance(), content: @Composable () -> Unit) {
    val dark = when (appearance.mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val colors = when {
        appearance.dynamicColor && Build.VERSION.SDK_INT >= 31 -> {
            val context = LocalContext.current
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        dark -> DarkColors

        else -> LightColors
    }
    // Los iconos de las barras del sistema van con el tema elegido, que puede no ser el del sistema
    val window = LocalActivity.current?.window
    val view = LocalView.current
    SideEffect {
        window?.let {
            WindowCompat.getInsetsController(it, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = colors, shapes = RecetasShapes, content = content)
}
