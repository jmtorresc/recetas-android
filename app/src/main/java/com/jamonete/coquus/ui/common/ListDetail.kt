package com.jamonete.coquus.ui.common

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** La receta abierta al lado del listado, para marcarla en él. Null si no se ven los dos a la vez. */
val LocalOpenRecipe = compositionLocalOf<String?> { null }

/**
 * Un listado y la receta abierta. En una ventana ancha, uno al lado de otra; en una estrecha, la receta
 * tapa el listado. Sin nada abierto, el listado ocupa todo el ancho.
 *
 * Lo que hay abierto lo guarda quien llama: al girar o partir la pantalla solo cambia la disposición.
 * A [detail] le llega si hay dos paneles.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ListDetail(
    open: String?,
    onClose: () -> Unit,
    list: @Composable () -> Unit,
    detail: @Composable (id: String, beside: Boolean) -> Unit
) {
    val beside = windowWidth() >= WindowWidth.Expanded
    val listWidth = if (windowWidth() >= WindowWidth.Large) 400.dp else 360.dp
    var back by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(open != null) { gesture ->
        try {
            gesture.collect { back = it.progress }
            onClose()
        } finally {
            back = 0f
        }
    }
    val transition = updateTransition(open, "receta abierta")
    val saved = rememberSaveableStateHolder()
    val source = rememberSaveable { mutableLongStateOf(0) }
    SharedTransitionLayout(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            fun flight(visible: Boolean) = if (beside) null else CoverFlight(this@SharedTransitionLayout, source, visible)
            val shared = beside && open != null
            // Debajo de la receta solo hace falta mientras se abre o se cierra
            if (beside || open == null || transition.isRunning || back > 0f) {
                val width = if (shared) listWidth else maxWidth
                Row(Modifier.fillMaxHeight().width(width)) {
                    Box(Modifier.weight(1f).then(if (shared) Modifier.consume(WindowInsetsSides.End) else Modifier)) {
                        CompositionLocalProvider(
                            LocalPaneWidth provides width,
                            LocalOpenRecipe provides open.takeIf { beside },
                            LocalCoverFlight provides flight(open == null)
                        ) {
                            saved.SaveableStateProvider("list", list)
                        }
                    }
                    if (shared) VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                }
            }
            val detailStart = if (beside) listWidth else 0.dp
            val detailWidth = maxWidth - detailStart
            transition.AnimatedContent(
                Modifier.padding(start = detailStart).fillMaxSize().graphicsLayer {
                    // El gesto de volver atrás enseña lo que hay debajo antes de soltar
                    val scale = 1f - back * .1f
                    scaleX = scale
                    scaleY = scale
                    alpha = 1f - back * .3f
                },
                transitionSpec = { fadeIn(tween(PANE_MS)) togetherWith fadeOut(tween(PANE_MS)) }
            ) { id ->
                // Con el mismo tamaño que la receta: si no, al cerrarla encogería
                if (id == null) {
                    Spacer(Modifier.fillMaxSize())
                } else {
                    Surface(
                        Modifier.fillMaxSize().then(if (beside) Modifier.consume(WindowInsetsSides.Start) else Modifier),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        CompositionLocalProvider(
                            LocalPaneWidth provides detailWidth,
                            LocalCoverFlight provides flight(this@AnimatedContent.transition.targetState == EnterExitState.Visible)
                        ) { detail(id, beside) }
                    }
                }
            }
        }
    }
}

/** Ese borde de la ventana es del otro panel: aquí no hay que apartarse de él. */
@Composable
private fun Modifier.consume(side: WindowInsetsSides) = consumeWindowInsets(WindowInsets.safeDrawing.only(side))

private const val PANE_MS = 300
