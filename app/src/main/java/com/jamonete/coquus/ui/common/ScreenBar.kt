package com.jamonete.coquus.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * La barra de arriba, en línea con el contenido de su panel. [below] es lo que va fijo debajo, como los
 * filtros: cambian los dos de color a la vez al desplazarse.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenBar(
    scroll: TopAppBarScrollBehavior,
    title: @Composable () -> Unit = {},
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    below: @Composable () -> Unit = {}
) {
    val scrolled = scroll.state.overlappedFraction > 0.01f
    val color by animateColorAsState(MaterialTheme.colorScheme.run { if (scrolled) surfaceContainer else surface })
    Surface(color = color) {
        Column {
            TopAppBar(
                title,
                // La barra ya deja 16 dp. Su contentPadding no sirve: no se entera si el panel cambia de ancho
                Modifier.padding(horizontal = sideMargin() - BAR_MARGIN),
                navigationIcon,
                actions,
                colors = TopAppBarDefaults.topAppBarColors(Color.Transparent, Color.Transparent),
                scrollBehavior = scroll
            )
            below()
        }
    }
}

private val BAR_MARGIN = 16.dp
