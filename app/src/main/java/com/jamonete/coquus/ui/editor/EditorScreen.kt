package com.jamonete.coquus.ui.editor

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jamonete.coquus.AppGraph
import com.jamonete.coquus.R
import com.jamonete.coquus.core.MAX_PHOTOS
import com.jamonete.coquus.core.newId
import com.jamonete.coquus.data.Catalogs
import com.jamonete.coquus.ui.EditorRoute
import com.jamonete.coquus.ui.Shortcut
import com.jamonete.coquus.ui.common.ConfirmDialog
import com.jamonete.coquus.ui.common.FullMessage
import com.jamonete.coquus.ui.common.ScreenBar
import com.jamonete.coquus.ui.common.errorText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(graph: AppGraph, route: EditorRoute, shortcuts: Flow<Shortcut>, onSaved: (EditorEvent.Saved) -> Unit, onBack: () -> Unit) {
    val (id, copy, toPhotos) = route
    val resources = LocalResources.current
    // Si Android ha cerrado la aplicación con esto abierto, se vuelve a crear con lo que había
    var opened by rememberSaveable { mutableStateOf(false) }
    val editor = viewModel {
        val title = { original: String -> resources.getString(R.string.copy_of, original) }
        EditorViewModel(graph.recipes, graph.sync, graph.drafts, graph.uploads, id, title.takeIf { copy }, toPhotos, restored = opened)
    }
    val lists by remember(graph) { graph.recipes.catalogs.lists() }.collectAsStateWithLifecycle(EditorLists())
    val uploads by graph.uploads.photos.collectAsStateWithLifecycle(emptyMap())
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val saved by rememberUpdatedState(onSaved)
    LaunchedEffect(editor) {
        opened = true
        editor.events.collect {
            when (it) {
                is EditorEvent.Saved -> saved(it)
                is EditorEvent.Failed -> scope.launch { messages.showSnackbar(resources.errorText(it.error)) }
                is EditorEvent.Notice -> scope.launch { messages.showSnackbar(resources.getString(it.text, it.number)) }
            }
        }
    }
    LaunchedEffect(shortcuts, editor) {
        shortcuts.filter { it == Shortcut.Save }.collect {
            // Con el atajo no se deja el campo: lo último que se ha escrito llega antes del fotograma siguiente
            withFrameNanos { }
            editor.save()
        }
    }
    LifecycleStartEffect(editor) { onStopOrDispose { editor.keepDraft() } }

    var leaving by rememberSaveable { mutableStateOf(false) }
    val leave = {
        editor.leave()
        onBack()
    }
    BackHandler(editor.dirty) { leaving = true }
    if (leaving) {
        ConfirmDialog(
            stringResource(R.string.leave_title),
            stringResource(R.string.leave_text),
            stringResource(R.string.leave_confirm),
            onConfirm = leave,
            onDismiss = { leaving = false }
        )
    }
    if (editor.conflict) {
        ConfirmDialog(
            stringResource(R.string.conflict_title),
            stringResource(R.string.conflict_text),
            stringResource(R.string.conflict_confirm),
            onConfirm = { editor.save(overwrite = true) },
            onDismiss = editor::cancelConflict
        )
    }

    val noApp: () -> Unit = { scope.launch { messages.showSnackbar(resources.getString(R.string.no_photo_app)) } }
    val takePhoto = cameraLauncher({ graph.uploads.files.forCamera(newId()) }, { editor.addPhotos(listOf(it)) }, noApp)
    val pickPhotos = galleryLauncher({ editor.room }, editor::addPhotos, noApp)
    val actions = remember(editor) { editor.actions(graph.recipes.catalogs, takePhoto, pickPhotos) }
    val title = when {
        id == null -> R.string.new_recipe
        copy -> R.string.copy_recipe
        else -> R.string.edit_recipe
    }
    Scaffold(
        // Con el teclado abierto, todo queda por encima de él
        Modifier.imePadding(),
        topBar = {
            ScreenBar(
                TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState()),
                title = { Text(stringResource(title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton({ if (editor.dirty) leaving = true else leave() }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.back))
                    }
                },
                actions = { SaveButton(editor.saving, editor.form != null) { editor.save() } }
            )
        },
        snackbarHost = { SnackbarHost(messages) }
    ) { insets ->
        val fill = Modifier.fillMaxSize().padding(insets)
        val form = editor.form
        when {
            form != null -> {
                val untitled = TITLE to stringResource(R.string.title_required)
                val errors = if (editor.untitled && form.title.isBlank()) editor.errors + untitled else editor.errors
                EditorContent(EditorState(form, lists, errors, editor.focus, editor.recovered, editor.saving, uploads), actions, insets)
            }

            editor.missing -> FullMessage(R.drawable.ic_recipes_outline, stringResource(R.string.recipe_gone), fill)

            else -> Box(fill, Alignment.Center) { CircularProgressIndicator() }
        }
    }
}

@Composable
private fun SaveButton(saving: Boolean, enabled: Boolean, onSave: () -> Unit) =
    Button(onSave, Modifier.padding(end = 8.dp), enabled = enabled && !saving) {
        // El botón no cambia de ancho mientras guarda
        Box(contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.save), color = LocalContentColor.current.copy(alpha = if (saving) 0f else 1f))
            if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }

/** Hace una foto con la aplicación de la cámara, que la deja en el fichero que da [target]. */
@Composable
private fun cameraLauncher(target: () -> Uri, onPhoto: (Uri) -> Unit, onMissing: () -> Unit): () -> Unit {
    // Mientras tanto, Android puede cerrar la aplicación
    var taking by rememberSaveable { mutableStateOf<Uri?>(null) }
    val launcher = rememberLauncherForActivityResult(TakePicture()) { done ->
        taking?.takeIf { done }?.let(onPhoto)
        taking = null
    }
    return {
        val uri = target()
        taking = uri
        launching(onMissing) { launcher.launch(uri) }
    }
}

/** El selector de fotos de Android: da solo las que se eligen, y así no hay que pedir permiso para verlas todas. */
@Composable
private fun galleryLauncher(room: () -> Int, onPhotos: (List<Uri>) -> Unit, onMissing: () -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(PickMultipleVisualMedia(MAX_PHOTOS)) { if (it.isNotEmpty()) onPhotos(it) }
    return {
        // De varias en varias no admite pedir solo una
        val request = PickVisualMediaRequest(PickVisualMedia.ImageOnly, maxItems = maxOf(room(), 2), isOrderedSelection = true)
        launching(onMissing) { launcher.launch(request) }
    }
}

private fun launching(onMissing: () -> Unit, launch: () -> Unit) = try {
    launch()
} catch (_: ActivityNotFoundException) {
    onMissing()
}

private fun EditorViewModel.actions(catalogs: Catalogs, takePhoto: () -> Unit, pickPhotos: () -> Unit) = EditorActions(
    change = ::change,
    finish = ::finish,
    next = ::next,
    add = { add(it) },
    removeBlank = ::removeBlank,
    dropList = ::dropList,
    addSteps = ::addSteps,
    pasteList = { addList(it) },
    addIngredient = catalogs::addIngredient,
    addSource = catalogs::addSource,
    focused = ::focused,
    discardDraft = ::discardDraft,
    photos = PhotoActions(takePhoto, pickPhotos, ::addPhotos, ::original, ::cropPhoto, ::removePhoto, ::retryPhoto)
)

private fun Catalogs.lists(): Flow<EditorLists> =
    combine(categories.all, sources.all, tags.all, units.all, ingredients.all) { categories, sources, tags, units, ingredients ->
        EditorLists(categories.orEmpty(), sources.orEmpty(), tags.orEmpty().map { it.name }, units.orEmpty(), ingredients.orEmpty())
    }
