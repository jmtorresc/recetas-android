package com.jamonete.coquus.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Corner
import com.jamonete.coquus.core.Frame
import com.jamonete.coquus.core.PhotoEdit
import com.jamonete.coquus.ui.common.PhotoDialog
import com.jamonete.coquus.ui.common.PhotoDialogBar
import com.jamonete.coquus.ui.common.focusOutline

/** Recortar y girar la foto que hay en [source]; [initial] es lo que ya se le había hecho. */
@Composable
fun CropDialog(source: Any, initial: PhotoEdit, onDone: (PhotoEdit) -> Unit, onDismiss: () -> Unit) = PhotoDialog(onDismiss) {
    var edit by rememberSaveable(stateSaver = EditSaver) { mutableStateOf(initial) }
    val painter = rememberAsyncImagePainter(
        ImageRequest.Builder(LocalContext.current).data(source).size(SHOWN_SIDE).build()
    )
    val shown by painter.state.collectAsState()
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        PhotoDialogBar(stringResource(R.string.crop), onDismiss) {
            Button({ onDone(edit) }, Modifier.padding(end = 8.dp), enabled = shown is AsyncImagePainter.State.Success) {
                Text(stringResource(R.string.done))
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(HANDLE / 2), Alignment.Center) {
            when (val state = shown) {
                is AsyncImagePainter.State.Success -> CropArea(state.painter, edit) { change ->
                    edit = edit.copy(frame = change(edit.frame))
                }

                is AsyncImagePainter.State.Error -> Text(stringResource(R.string.photo_unreadable))

                else -> CircularProgressIndicator()
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            TextButton({ edit = edit.turned() }) {
                Icon(painterResource(R.drawable.ic_rotate), null, Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.rotate))
            }
            TextButton({
                edit = edit.copy(frame = Frame())
            }, enabled = edit.frame != Frame()) { Text(stringResource(R.string.whole_photo)) }
        }
    }
}

/** La foto entera, con lo que se quita más oscuro. El recorte se mueve por dentro y se cambia por las esquinas. */
@Composable
private fun CropArea(photo: Painter, edit: PhotoEdit, onChange: ((Frame) -> Frame) -> Unit) =
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val (turns, frame) = edit
        val natural = photo.intrinsicSize.let { if (turns % 2 == 0) it else Size(it.height, it.width) }
        val ratio = natural.width / natural.height
        val size = if (ratio > maxWidth / maxHeight) DpSize(maxWidth, maxWidth / ratio) else DpSize(maxHeight * ratio, maxHeight)
        val change by rememberUpdatedState(onChange)
        Box(Modifier.size(size)) {
            Canvas(Modifier.fillMaxSize()) {
                drawPhoto(photo, turns)
                drawFrame(
                    Rect(
                        frame.left * this.size.width,
                        frame.top * this.size.height,
                        frame.right * this.size.width,
                        frame.bottom * this.size.height
                    )
                )
            }
            Box(
                Modifier
                    .offset(size.width * frame.left, size.height * frame.top)
                    .size(size.width * frame.width, size.height * frame.height)
                    .pointerInput(size) {
                        detectDragGestures { _, amount -> change { it.moved(amount.x / size.width.toPx(), amount.y / size.height.toPx()) } }
                    }
            )
            Corner.entries.forEach { CornerHandle(it, frame, size, onChange) }
        }
    }

/** Se arrastra o, con el foco en ella, se mueve con las flechas. TalkBack la mueve con sus acciones. */
@Composable
private fun CornerHandle(corner: Corner, frame: Frame, size: DpSize, onChange: ((Frame) -> Frame) -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val change by rememberUpdatedState(onChange)

    fun move(x: Float, y: Float) = change { it.resized(corner, x, y) }
    // Hacia el centro de la foto
    val inwards = Offset(if (corner.left) STEP else -STEP, if (corner.top) STEP else -STEP)
    val description = stringResource(CORNERS.getValue(corner))
    val less = stringResource(R.string.crop_less)
    val more = stringResource(R.string.crop_more)
    Box(
        Modifier
            .offset(
                size.width * (if (corner.left) frame.left else frame.right) - HANDLE / 2,
                size.height * (if (corner.top) frame.top else frame.bottom) - HANDLE / 2
            )
            .size(HANDLE)
            // En los lados, el sistema entendería que se quiere volver atrás
            .systemGestureExclusion()
            .focusOutline(interactions, CircleShape)
            .onKeyEvent { event ->
                val (x, y) = when (event.key) {
                    Key.DirectionLeft -> -STEP to 0f
                    Key.DirectionRight -> STEP to 0f
                    Key.DirectionUp -> 0f to -STEP
                    Key.DirectionDown -> 0f to STEP
                    else -> return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) move(x, y)
                true
            }
            .focusable(interactionSource = interactions)
            .pointerInput(size) {
                detectDragGestures { _, amount -> move(amount.x / size.width.toPx(), amount.y / size.height.toPx()) }
            }
            .semantics {
                contentDescription = description
                customActions = listOf(
                    CustomAccessibilityAction(more) { move(inwards.x, inwards.y).let { true } },
                    CustomAccessibilityAction(less) { move(-inwards.x, -inwards.y).let { true } }
                )
            }
    )
}

private fun DrawScope.drawPhoto(photo: Painter, turns: Int) = rotate(90f * turns) {
    val drawn = if (turns % 2 == 0) size else Size(size.height, size.width)
    translate((size.width - drawn.width) / 2, (size.height - drawn.height) / 2) { with(photo) { draw(drawn) } }
}

private fun DrawScope.drawFrame(frame: Rect) {
    clipRect(frame.left, frame.top, frame.right, frame.bottom, ClipOp.Difference) { drawRect(Color.Black.copy(alpha = .65f)) }
    val thin = Color.White.copy(alpha = .5f)
    for (part in 1..2) {
        val x = frame.left + frame.width * part / 3
        val y = frame.top + frame.height * part / 3
        drawLine(thin, Offset(x, frame.top), Offset(x, frame.bottom))
        drawLine(thin, Offset(frame.left, y), Offset(frame.right, y))
    }
    drawRect(Color.White, frame.topLeft, frame.size, style = Stroke(1.5.dp.toPx()))
    val arm = minOf(20.dp.toPx(), frame.width / 2, frame.height / 2)
    Corner.entries.forEach {
        val at = Offset(if (it.left) frame.left else frame.right, if (it.top) frame.top else frame.bottom)
        drawLine(Color.White, at, at + Offset(if (it.left) arm else -arm, 0f), 4.dp.toPx(), StrokeCap.Round)
        drawLine(Color.White, at, at + Offset(0f, if (it.top) arm else -arm), 4.dp.toPx(), StrokeCap.Round)
    }
}

private val EditSaver = listSaver<PhotoEdit, Float>(
    { (turns, frame) -> listOf(turns.toFloat(), frame.left, frame.top, frame.right, frame.bottom) },
    { PhotoEdit(it[0].toInt(), Frame(it[1], it[2], it[3], it[4])) }
)

private val CORNERS = mapOf(
    Corner.TopLeft to R.string.corner_top_left,
    Corner.TopRight to R.string.corner_top_right,
    Corner.BottomLeft to R.string.corner_bottom_left,
    Corner.BottomRight to R.string.corner_bottom_right
)
private val HANDLE = 48.dp

/** Lo que se mueve con cada pulsación, en tanto por uno de la foto. */
private const val STEP = .02f

/** Para verla basta con esto; al terminar se recorta la original. */
private const val SHOWN_SIDE = 2048
