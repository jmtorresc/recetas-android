package com.jamonete.coquus.ui.editor

import android.content.ClipData
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Admite texto arrastrado desde otra aplicación, también encima de un campo. */
@Composable
fun Modifier.textDropTarget(onDrop: (String) -> Unit): Modifier = dropTarget(outlined = true) { clip ->
    clip.text().takeIf { it.isNotBlank() }?.let(onDrop) != null
}

/** Admite fotos arrastradas desde otra aplicación. */
@Composable
fun Modifier.photoDropTarget(outlined: Boolean = true, onDrop: (List<Uri>) -> Unit): Modifier {
    val resolver = LocalContext.current.contentResolver
    return dropTarget(outlined) { clip ->
        val photos = clip.uris().filter { resolver.getType(it)?.startsWith("image/") == true }
        if (photos.isNotEmpty()) onDrop(photos)
        photos.isNotEmpty()
    }
}

/**
 * Lo que [onDrop] no quiera (devuelve false) le llega al que haya por fuera. [outlined]: se rodea con un borde
 * mientras se está encima.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.dropTarget(outlined: Boolean, onDrop: (ClipData) -> Boolean): Modifier {
    var over by remember { mutableStateOf(false) }
    val drop by rememberUpdatedState(onDrop)
    val listener = remember {
        object : ReceiveContentListener {
            override fun onDragEnter() {
                over = true
            }

            override fun onDragExit() {
                over = false
            }

            override fun onDragEnd() {
                over = false
            }

            override fun onReceive(transferableContent: TransferableContent): TransferableContent? {
                over = false
                // Lo que se pega sigue su camino hasta el campo
                val dropped = transferableContent.source == TransferableContent.Source.DragAndDrop
                return if (dropped && drop(transferableContent.clipEntry.clipData)) null else transferableContent
            }
        }
    }
    val color = MaterialTheme.colorScheme.primary
    return contentReceiver(listener).then(if (over && outlined) Modifier.border(2.dp, color, MaterialTheme.shapes.medium) else Modifier)
}

/** Solo el texto que trae: una dirección no se abre. */
private fun ClipData.text(): String = (0 until itemCount).mapNotNull { getItemAt(it).text }.joinToString("\n")

/** Solo lo que da otra aplicación, no ficheros por su ruta. */
private fun ClipData.uris(): List<Uri> = (0 until itemCount).mapNotNull { getItemAt(it).uri }.filter { it.scheme == "content" }
