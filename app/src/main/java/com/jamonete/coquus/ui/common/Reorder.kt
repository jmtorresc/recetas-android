package com.jamonete.coquus.ui.common

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.jamonete.coquus.R

/**
 * Las filas, o las fotos, que se arrastran. La lista cambia mientras se arrastra: la fila va ocupando el sitio
 * de las que pasa, solo entre las de su lista ([siblings]). Vale para una columna y para una fila. [onDrop], al soltarla.
 */
class Reorder(
    private val list: LazyListState,
    private val siblings: (key: String?) -> Set<String>,
    private val onDrop: () -> Unit = {},
    private val move: (key: String, to: String) -> Unit
) {
    var dragged by mutableStateOf<String?>(null)
        private set

    /** Dónde estaría la fila si solo siguiera al dedo. */
    private var top by mutableFloatStateOf(0f)

    /** El sitio del que se acaba de mover: hasta que la lista se recoloca, lo que se mide es lo de antes. */
    private var movedFrom = -1

    private val item get() = list.layoutInfo.visibleItemsInfo.find { it.key == dragged }

    /** Lo que hay que correr la fila desde su sitio para que siga al dedo. */
    val offset: Float get() = item?.let { top - it.offset } ?: 0f

    fun start(key: String) {
        dragged = key
        movedFrom = -1
        top = item?.offset?.toFloat() ?: 0f
    }

    fun drag(by: Float) {
        top += by
        settle()
    }

    fun stop() {
        dragged = null
        onDrop()
    }

    /** Cambia de sitio cuando el borde que avanza pasa la mitad de otra: basta con taparla a medias. */
    private fun settle() {
        val item = item?.takeIf { it.index != movedFrom } ?: return
        val end = top + item.size
        val siblings = siblings(dragged)
        val others = list.layoutInfo.visibleItemsInfo.filter { it.key in siblings }
        val target = others.findLast { it.index > item.index && end > it.offset + it.size / 2f }
            ?: others.find { it.index < item.index && top < it.offset + it.size / 2f }
            ?: return
        // La lista se agarra a la primera fila que se ve: si es la que se mueve, se iría con ella
        val first = list.firstVisibleItemIndex
        if (first == item.index || first == target.index) list.requestScrollToItem(first, list.firstVisibleItemScrollOffset)
        movedFrom = item.index
        move(item.key as String, target.key as String)
    }

    /** Cerca de un borde, la lista se desplaza. */
    suspend fun follow() {
        while (true) {
            withFrameNanos { }
            val size = item?.size ?: continue
            val end = list.layoutInfo.run { viewportEndOffset - afterContentPadding }
            val beyond = maxOf(top + size - end, 0f) + minOf(top, 0f)
            if (beyond != 0f && list.scrollBy(beyond * SPEED) != 0f) settle()
        }
    }

    private companion object {
        const val SPEED = .15f
    }
}

/** Se arrastra o, con el foco en ella, se mueve con las flechas. TalkBack la mueve con sus acciones. */
@Composable
fun RowHandle(key: String, name: String, index: Int, total: Int, reorder: Reorder, onMove: (Int) -> Unit, number: Int? = null) {
    val interactions = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val description = stringResource(R.string.move_row, name)
    val position = stringResource(R.string.row_position, index + 1, total)
    val up = stringResource(R.string.move_up)
    val down = stringResource(R.string.move_down)
    Column(
        Modifier
            .width(44.dp)
            .heightIn(min = 48.dp)
            .focusOutline(interactions, MaterialTheme.shapes.small)
            .onKeyEvent { event -> arrowOf(event)?.also { if (event.type == KeyEventType.KeyDown) onMove(it) } != null }
            .focusable(interactionSource = interactions)
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(key, reorder) {
                detectDragGestures(
                    onDragStart = {
                        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        reorder.start(key)
                    },
                    onDragEnd = reorder::stop,
                    onDragCancel = reorder::stop
                ) { change, amount ->
                    change.consume()
                    reorder.drag(amount.y)
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = description
                stateDescription = position
                customActions = listOfNotNull(
                    CustomAccessibilityAction(up) { onMove(-1).let { true } }.takeIf { index > 0 },
                    CustomAccessibilityAction(down) { onMove(1).let { true } }.takeIf { index < total - 1 }
                )
            }
            .padding(top = 12.dp, bottom = 8.dp),
        Arrangement.spacedBy(2.dp),
        Alignment.CenterHorizontally
    ) {
        number?.let { Text("$it", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
        Icon(painterResource(R.drawable.ic_drag), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** -1 con la flecha de subir y 1 con la de bajar. */
fun arrowOf(event: KeyEvent): Int? = when (event.key) {
    Key.DirectionUp -> -1
    Key.DirectionDown -> 1
    else -> null
}
