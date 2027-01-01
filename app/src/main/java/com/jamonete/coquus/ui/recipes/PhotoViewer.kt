package com.jamonete.coquus.ui.recipes

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateZoomBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Photo
import com.jamonete.coquus.data.SizedPhoto
import com.jamonete.coquus.ui.common.PhotoDialog
import com.jamonete.coquus.ui.common.PhotoDialogBar
import kotlinx.coroutines.launch

/**
 * Las fotos de una receta a pantalla completa, empezando por [first] (desde 0). Se amplían con dos dedos, con
 * dos toques, con Ctrl y la rueda o con + y −, y se pasan con el dedo, con las flechas o con los botones.
 */
@Composable
fun PhotoViewer(photos: List<Photo>, first: Int, onShow: (Int) -> Unit, onDismiss: () -> Unit) = PhotoDialog(onDismiss) {
    val pager = rememberPagerState(first) { photos.size }
    val scope = rememberCoroutineScope()
    val zooms = remember(photos) { photos.map { Zoom() } }
    val zoom = zooms[pager.settledPage]
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // La que se deja vuelve a su tamaño
    LaunchedEffect(pager.settledPage) {
        onShow(pager.settledPage)
        zooms.forEachIndexed { index, other -> if (index != pager.settledPage) other.reset() }
    }

    fun go(by: Int) {
        val target = pager.targetPage + by
        if (target in photos.indices) scope.launch { pager.animateScrollToPage(target) }
    }
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .onKeyEvent { event ->
                val action: () -> Unit = when (event.key) {
                    Key.DirectionLeft -> ({ go(-1) })
                    Key.DirectionRight -> ({ go(1) })
                    Key.Plus, Key.Equals, Key.NumPadAdd -> ({ zoom.by(KEY_ZOOM) })
                    Key.Minus, Key.NumPadSubtract -> ({ zoom.by(1 / KEY_ZOOM) })
                    else -> return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) action()
                true
            }
            .focusRequester(focus)
            .focusable()
    ) {
        PhotoDialogBar(stringResource(R.string.photo_of, pager.currentPage + 1, photos.size), onDismiss)
        // Ampliada, el dedo mueve la foto en lugar de pasar a otra
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { photos[it].id }, userScrollEnabled = !zoom.active) {
            ZoomablePhoto(photos[it], stringResource(R.string.photo_name, it + 1), zooms[it])
        }
        Footer(photos, pager, ::go)
    }
}

@Composable
private fun Footer(photos: List<Photo>, pager: PagerState, onGo: (Int) -> Unit) {
    val alt = photos[pager.currentPage].alt
    if (photos.size == 1 && alt == null) return
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically
    ) {
        if (photos.size > 1) {
            FilledTonalIconButton({ onGo(-1) }, enabled = pager.currentPage > 0) {
                Icon(painterResource(R.drawable.ic_previous), stringResource(R.string.previous_photo))
            }
        }
        Text(alt.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, maxLines = 3)
        if (photos.size > 1) {
            FilledTonalIconButton({ onGo(1) }, enabled = pager.currentPage < photos.lastIndex) {
                Icon(painterResource(R.drawable.ic_next), stringResource(R.string.next_photo))
            }
        }
    }
}

@Composable
private fun ZoomablePhoto(photo: Photo, name: String, zoom: Zoom) = BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
    val box = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    zoom.measure(box, photo.width.toFloat() / photo.height)
    val center = Offset(box.width / 2, box.height / 2)
    val state = rememberTransformableState { centroid, change, pan, _ -> zoom.by(change, centroid - center, pan) }
    val scope = rememberCoroutineScope()
    AsyncImage(
        // Mientras llega la grande se ve la que ya se tenía de la ficha
        ImageRequest.Builder(LocalContext.current).data(SizedPhoto(photo, Int.MAX_VALUE))
            .placeholderMemoryCacheKey(photo.urls.medium).build(),
        photo.alt ?: name,
        Modifier
            .fillMaxSize()
            .transformable(state, canPan = { zoom.active })
            .pointerInput(zoom) {
                detectTapGestures(onDoubleTap = {
                    scope.launch { state.animateZoomBy(if (zoom.active) 1 / zoom.scale else TAP_ZOOM, centroid = it) }
                })
            }
            .graphicsLayer {
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.offset.x
                translationY = zoom.offset.y
            },
        contentScale = ContentScale.Fit
    )
}

/** Cuánto se ha ampliado una foto y hacia dónde se ha movido desde el centro. */
@Stable
class Zoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    val active get() = scale > 1f

    private var box = Size.Zero
    private var fitted = Size.Zero

    /** El hueco y la proporción de la foto, que lo llena a lo ancho o a lo alto. */
    fun measure(box: Size, ratio: Float) {
        this.box = box
        fitted = if (ratio > box.width / box.height) Size(box.width, box.width / ratio) else Size(box.height * ratio, box.height)
    }

    /** Lo que hay en [around], medido desde el centro, se queda donde está. */
    fun by(change: Float, around: Offset = Offset.Zero, pan: Offset = Offset.Zero) {
        val next = (scale * change).coerceIn(1f, MAX_ZOOM)
        val moved = around + (offset - around) * (next / scale) + pan
        // Sin enseñar más fondo del que ya se vea
        val x = maxOf(fitted.width * next - box.width, 0f) / 2
        val y = maxOf(fitted.height * next - box.height, 0f) / 2
        scale = next
        offset = Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }
}

private const val MAX_ZOOM = 6f
private const val TAP_ZOOM = 2.5f
private const val KEY_ZOOM = 1.4f
