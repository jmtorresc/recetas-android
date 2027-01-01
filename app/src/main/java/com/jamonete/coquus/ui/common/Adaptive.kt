package com.jamonete.coquus.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Los anchos en los que cambia la disposición. Los de la ventana son los de Material 3: manda el ancho
 * y no el aparato, así que vale igual al girar, en pantalla partida, en DeX y en un plegable.
 *
 * | | en vertical | en apaisado |
 * |---|---|---|
 * | móvil | menos de [Medium] | |
 * | Galaxy Tab S8 | [Medium] | [Large] |
 * | Galaxy Tab S8+ y S8 Ultra | [Expanded] | [Large] |
 */
object WindowWidth {
    /** Desde aquí, la navegación va a un lado, las tarjetas son más anchas y los filtros están a la vista. */
    val Medium = 600.dp

    /** Desde aquí, la receta se abre al lado del listado y no encima. */
    val Expanded = 840.dp

    /** Una tableta en apaisado: el panel del listado es más ancho. */
    val Large = 1200.dp

    /** Desde este ancho, una receta pone los ingredientes a un lado y los pasos al otro. */
    val Columns = 640.dp

    /** Más ancho que esto, un texto se lee mal. */
    val Reading = 720.dp
}

/** El ancho que tiene ahora la ventana de la aplicación. */
@Composable
fun windowWidth(): Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }

/** Por debajo de esta altura, un móvil apaisado, solo hay sitio para lo principal. */
val ShortWindow = 480.dp

@Composable
fun windowHeight(): Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }

/** El ancho del panel en el que se está pintando. */
val LocalPaneWidth = compositionLocalOf<Dp?> { null }

/** Lo que tiene para ella una pantalla, que puede compartir la ventana con otra ([ListDetail]). */
@Composable
fun paneWidth(): Dp = LocalPaneWidth.current ?: windowWidth()

/** El margen a los lados de lo que hay en un panel. */
@Composable
fun sideMargin(): Dp = if (paneWidth() < WindowWidth.Medium) 16.dp else 24.dp
