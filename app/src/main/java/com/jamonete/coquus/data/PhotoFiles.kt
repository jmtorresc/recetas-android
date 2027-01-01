package com.jamonete.coquus.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import com.jamonete.coquus.core.PhotoEdit
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Los ficheros de las fotos que aún no están en el servidor. */
class PhotoFiles(private val context: Context) {
    private val folder = File(context.filesDir, "photos")
    private val camera = File(context.cacheDir, "camera")

    fun of(id: String) = File(folder, "$id.jpg")

    /** Dónde tiene que dejar la cámara la foto que se haga. */
    fun forCamera(id: String): Uri {
        camera.mkdirs()
        return FileProvider.getUriForFile(context, "${context.packageName}.files", File(camera, "$id.jpg"))
    }

    /**
     * Prepara para subir la foto que hay en [source]: un fichero, una dirección o lo que da otra aplicación. Se
     * gira, se recorta y se reduce a lo que la API guarda, y así ocupa mucho menos. Al volver a escribirla se
     * queda sin los datos de la cámara, que dicen dónde se hizo.
     */
    suspend fun write(id: String, source: Any, edit: PhotoEdit) {
        val original = read(source, (MAX_SIDE / maxOf(edit.frame.width, edit.frame.height)).roundToInt().coerceAtMost(MAX_READ))
        withContext(Dispatchers.IO) {
            folder.mkdirs()
            // Con otro nombre hasta que está entera
            val partial = File(folder, "$id.part")
            try {
                partial.outputStream().use {
                    if (!original.edited(edit, MAX_SIDE).compress(Bitmap.CompressFormat.JPEG, QUALITY, it)) throw IOException("compress")
                }
                if (!partial.renameTo(of(id))) throw IOException("rename")
            } finally {
                partial.delete()
            }
        }
    }

    /** Coil entiende todos los formatos del dispositivo y endereza las fotos. [side]: como mucho, el lado más largo. */
    private suspend fun read(source: Any, side: Int): Bitmap {
        val request = ImageRequest.Builder(context)
            .data(source)
            .size(side)
            .scale(Scale.FIT)
            .precision(Precision.INEXACT)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        return when (val result = context.imageLoader.execute(request)) {
            is SuccessResult -> result.image.toBitmap()
            is ErrorResult -> throw IOException(result.throwable)
        }
    }

    suspend fun delete(ids: Collection<String>) = withContext(Dispatchers.IO) { ids.forEach { of(it).delete() } }

    /** Borra todas menos [ids], y las de la cámara de otros días: la de hoy puede estar recién hecha. */
    suspend fun keepOnly(ids: Set<String>) = withContext(Dispatchers.IO) {
        folder.listFiles()?.filter { it.nameWithoutExtension !in ids }?.forEach { it.delete() }
        camera.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - DAY_MS }?.forEach { it.delete() }
    }

    private companion object {
        /** Lo que mide como mucho la mayor de las copias que guarda la API (docs/api.md). */
        const val MAX_SIDE = 2048

        /** Más que esto no se lee aunque el recorte sea pequeño: no cabría en la memoria de algunos móviles. */
        const val MAX_READ = 4096
        const val QUALITY = 90
        const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}

/** Girada, recortada y con [side] píxeles como mucho. Lo transparente queda blanco: un JPEG no lo admite. */
private fun Bitmap.edited(edit: PhotoEdit, side: Int): Bitmap {
    val (turns, frame) = edit
    val (fullWidth, fullHeight) = if (turns % 2 == 0) width to height else height to width
    val left = frame.left * fullWidth
    val top = frame.top * fullHeight
    val scale = minOf(1f, side / maxOf(frame.width * fullWidth, frame.height * fullHeight))
    val matrix = Matrix().apply {
        postRotate(90f * turns)
        // Al girar alrededor de la esquina se sale del lienzo: se vuelve a llevar a él
        postTranslate(if (turns == 1 || turns == 2) fullWidth.toFloat() else 0f, if (turns >= 2) fullHeight.toFloat() else 0f)
        postTranslate(-left, -top)
        postScale(scale, scale)
    }
    val result = createBitmap(
        (frame.width * fullWidth * scale).roundToInt().coerceAtLeast(1),
        (frame.height * fullHeight * scale).roundToInt().coerceAtLeast(1)
    )
    Canvas(result).apply {
        drawColor(Color.WHITE)
        drawBitmap(this@edited, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    return result
}
