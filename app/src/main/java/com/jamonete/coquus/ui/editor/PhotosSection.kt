package com.jamonete.coquus.ui.editor

import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.jamonete.coquus.R
import com.jamonete.coquus.core.MAX_PHOTOS
import com.jamonete.coquus.core.PhotoEdit
import com.jamonete.coquus.core.PhotoRow
import com.jamonete.coquus.data.Upload
import com.jamonete.coquus.data.UploadStatus
import com.jamonete.coquus.ui.common.FormDialog
import com.jamonete.coquus.ui.common.Option
import com.jamonete.coquus.ui.common.OptionsMenu
import com.jamonete.coquus.ui.common.Reorder
import com.jamonete.coquus.ui.common.focusOutline

/** De dónde ha salido una foto y qué se le ha hecho ya, para seguir recortando desde ahí. */
class Original(val source: Any, val edit: PhotoEdit = PhotoEdit())

/** Las explica EditorViewModel; [take] y [pick] abren la cámara y la galería. */
class PhotoActions(
    val take: () -> Unit,
    val pick: () -> Unit,
    val add: (List<Uri>) -> Unit,
    val original: (key: String) -> Original?,
    val crop: (key: String, PhotoEdit) -> Unit,
    val remove: (key: String) -> Unit,
    val retry: (key: String) -> Unit
)

/** El campo al que se va para añadir fotos. */
const val PHOTOS = "images"

/** Las fotos de la receta, en una fila: la primera es la portada. */
@Composable
fun PhotosSection(state: EditorState, actions: EditorActions, modifier: Modifier = Modifier) {
    val photos = state.form.photos ?: return
    val list = rememberLazyListState()
    val form by rememberUpdatedState(state.form)
    val reorder = remember(list, actions) { Reorder(list, { form.keysWith(it) }) { key, to -> actions.change { it.moved(key, to) } } }
    LaunchedEffect(reorder.dragged) { if (reorder.dragged != null) reorder.follow() }
    LaunchedEffect(state.focus) {
        photos.indexOfFirst { it.key == state.focus }.takeIf { it >= 0 }?.let { list.scrollToItem(it) }
    }
    Column(modifier.fillMaxWidth().photoDropTarget(onDrop = actions.photos.add), Arrangement.spacedBy(8.dp)) {
        SectionLabel(stringResource(R.string.photos))
        if (photos.isNotEmpty()) {
            LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(photos, key = { _, row -> row.key }) { index, row ->
                    PhotoItem(row, index, photos.size, state, actions, reorder)
                }
            }
        }
        state.errors[PHOTOS]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        val full = photos.size >= MAX_PHOTOS
        val packages = LocalContext.current.packageManager
        val camera = remember(packages) { packages.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
        FlowRow {
            if (camera) AddButton(R.string.take_photo, R.drawable.ic_camera, !full, actions.photos.take)
            AddButton(R.string.pick_photos, R.drawable.ic_add_photo, !full, actions.photos.pick)
        }
        val hint = when {
            full -> stringResource(R.string.photos_full, MAX_PHOTOS)
            photos.size > 1 -> stringResource(R.string.photos_hint)
            else -> null
        }
        hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Al tocarla se recorta; con una pulsación larga se arrastra, y con Alt y las flechas se mueve. */
@Composable
private fun LazyItemScope.PhotoItem(row: PhotoRow, index: Int, total: Int, state: EditorState, actions: EditorActions, reorder: Reorder) {
    val upload = state.uploads[row.key]
    val name = row.alt.trim().ifEmpty { stringResource(R.string.photo_name, index + 1) }
    val lifted = reorder.dragged == row.key
    var cropping by rememberSaveable(row.key) { mutableStateOf(false) }
    var describing by rememberSaveable(row.key) { mutableStateOf(false) }
    val move = { by: Int -> actions.change { it.movedBy(row.key, by) } }
    // Mientras se prepara todavía no hay de dónde recortarla
    val ready = upload?.status != UploadStatus.Preparing
    val interactions = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val before = stringResource(R.string.move_before)
    val after = stringResource(R.string.move_after)
    val description = stringResource(R.string.crop_named, name)
    val position = stringResource(R.string.row_position, index + 1, total)
    Column(
        Modifier
            .width(PHOTO_WIDTH)
            .then(if (lifted) Modifier.zIndex(1f).graphicsLayer { translationX = reorder.offset } else Modifier.animateItem())
    ) {
        Box(Modifier.aspectRatio(4 / 3f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            AsyncImage(
                row.image?.urls?.small ?: upload?.file?.takeIf { ready },
                null,
                Modifier
                    .fillMaxSize()
                    .focusOutline(interactions, MaterialTheme.shapes.medium)
                    .onKeyEvent { event ->
                        val by = when (event.key) {
                            Key.DirectionLeft -> -1
                            Key.DirectionRight -> 1
                            else -> 0
                        }
                        val moves = by != 0 && event.isAltPressed
                        if (moves && event.type == KeyEventType.KeyDown) move(by)
                        moves
                    }
                    .clickable(interactions, ripple(), enabled = ready) { cropping = true }
                    .pointerInput(row.key, reorder) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                reorder.start(row.key)
                            },
                            onDragEnd = reorder::stop,
                            onDragCancel = reorder::stop
                        ) { change, amount ->
                            change.consume()
                            reorder.drag(amount.x)
                        }
                    }
                    .semantics {
                        contentDescription = description
                        stateDescription = position
                        customActions = listOfNotNull(
                            CustomAccessibilityAction(before) { move(-1).let { true } }.takeIf { index > 0 },
                            CustomAccessibilityAction(after) { move(1).let { true } }.takeIf { index < total - 1 }
                        )
                    },
                contentScale = ContentScale.Crop
            )
            if (index == 0) Pill(stringResource(R.string.cover), Modifier.align(Alignment.TopStart))
            Box(Modifier.align(Alignment.TopEnd), Alignment.Center) {
                // Más pequeño que lo que se puede tocar, para tapar menos foto
                Surface(Modifier.size(32.dp), CircleShape, MaterialTheme.colorScheme.surface.copy(alpha = .85f)) {}
                OptionsMenu(
                    stringResource(R.string.row_options, name),
                    listOf(
                        Option(R.string.make_cover, R.drawable.ic_star, index > 0) { move(-index) },
                        Option(R.string.move_before, R.drawable.ic_back, index > 0) { move(-1) },
                        Option(R.string.move_after, R.drawable.ic_forward, index < total - 1) { move(1) },
                        Option(R.string.crop, R.drawable.ic_crop, ready) { cropping = true },
                        Option(R.string.describe_photo, R.drawable.ic_edit) { describing = true },
                        Option(R.string.remove_row, R.drawable.ic_close) { actions.photos.remove(row.key) }
                    )
                )
            }
            if (upload != null) UploadState(upload) { actions.photos.retry(row.key) }
        }
        TextButton({ describing = true }) {
            Text(
                row.alt.trim().ifEmpty { stringResource(R.string.describe_photo) },
                color = if (row.alt.isBlank()) LocalContentColor.current else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        state.errors[row.key]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
    if (cropping) {
        val original = remember(row.key) { actions.photos.original(row.key) }
        if (original == null) {
            cropping = false
        } else {
            CropDialog(
                original.source,
                original.edit,
                onDone = {
                    cropping = false
                    actions.photos.crop(row.key, it)
                },
                onDismiss = { cropping = false }
            )
        }
    }
    if (describing) DescribeDialog(row, actions) { describing = false }
}

/** Lo que falta para que esté en el servidor, encima de la foto. */
@Composable
private fun BoxScope.UploadState(upload: Upload, onRetry: () -> Unit) {
    val part = upload.progress
    when {
        upload.status == UploadStatus.Failed -> Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                Text(
                    upload.problem ?: stringResource(R.string.photo_failed),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                TextButton(onRetry) { Text(stringResource(R.string.retry)) }
            }
        }

        upload.status == UploadStatus.Waiting && part == null ->
            Pill(stringResource(R.string.photo_waiting), Modifier.align(Alignment.BottomStart))

        upload.status != UploadStatus.Sent -> {
            val uploading = stringResource(R.string.photo_uploading)
            val bar = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp).semantics { contentDescription = uploading }
            // Cuando ha llegado entera, la API todavía la está preparando
            if (part == null || part >= 1f) LinearProgressIndicator(bar) else LinearProgressIndicator({ part }, bar)
        }
    }
}

@Composable
private fun Pill(text: String, modifier: Modifier) = Surface(modifier.padding(8.dp), CircleShape, MaterialTheme.colorScheme.surface) {
    Text(text, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun DescribeDialog(row: PhotoRow, actions: EditorActions, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(row.alt) }
    FormDialog(
        stringResource(R.string.describe_photo),
        stringResource(R.string.done),
        true,
        onDismiss,
        { actions.change { form -> form.changePhoto(row.key) { it.copy(alt = text.trim()) } } }
    ) {
        OutlinedTextField(
            text,
            { text = it.replace('\n', ' ').take(MAX_ALT) },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.photo_alt)) },
            supportingText = { Text(stringResource(R.string.photo_alt_hint)) },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)
        )
    }
}

private val PHOTO_WIDTH = 176.dp
private const val MAX_ALT = 200
