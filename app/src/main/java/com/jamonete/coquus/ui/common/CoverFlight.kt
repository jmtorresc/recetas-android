package com.jamonete.coquus.ui.common

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape

/**
 * La portada pasa de la tarjeta que se pulsa a la ficha, y vuelve a ella al cerrarla. [source] es esa tarjeta:
 * en Inicio, una misma receta puede estar dos veces. [visible]: si se va hacia el lado en el que está.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
class CoverFlight(val scope: SharedTransitionScope, val source: MutableLongState, val visible: Boolean)

/** Null si el listado y la ficha se ven a la vez: no hay de dónde a dónde ir. */
val LocalCoverFlight = compositionLocalOf<CoverFlight?> { null }

/** Una portada que pasa de una pantalla a la otra. [card] es su tarjeta, o null en la ficha. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.flyingCover(shape: Shape, card: Long? = null): Modifier {
    val flight = LocalCoverFlight.current ?: return this
    if (card != null && card != flight.source.longValue) return this
    return with(flight.scope) {
        this@flyingCover.sharedElementWithCallerManagedVisibility(
            rememberSharedContentState("cover"),
            flight.visible,
            clipInOverlayDuringTransition = OverlayClip(shape)
        )
    }
}
