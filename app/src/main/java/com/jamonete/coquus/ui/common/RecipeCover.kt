package com.jamonete.coquus.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.Ring
import com.jamonete.coquus.core.coverRings
import com.jamonete.coquus.data.SizedPhoto

/**
 * La portada de una receta: la dibujada y, encima, su foto si la tiene. Así se ve algo mientras la
 * foto llega y también si no llega. [width] es lo que va a ocupar, para pedir el tamaño justo.
 */
@Composable
fun RecipeCover(recipe: RecipeSummary, width: Dp, modifier: Modifier = Modifier) {
    Box(modifier.clipToBounds()) {
        DrawnCover(recipe.id, recipe.category?.icon, Modifier.fillMaxSize())
        recipe.cover?.let { photo ->
            AsyncImage(
                model = SizedPhoto(photo, with(LocalDensity.current) { width.roundToPx() }),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** El color y el icono de la categoría y unos aros que salen del identificador de la receta. */
@Composable
private fun DrawnCover(recipeId: String, categoryIcon: String?, modifier: Modifier) {
    val style = categoryStyle(categoryIcon)
    val icon = painterResource(style.icon)
    val rings = remember(recipeId) { coverRings(recipeId) }
    Box(
        modifier.drawWithCache {
            // El dibujo es de 160 × 100 y llena el hueco recortando lo que sobre, como una foto
            val scale = maxOf(size.width / CANVAS.width, size.height / CANVAS.height)
            val origin = Offset((size.width - CANVAS.width * scale) / 2, (size.height - CANVAS.height * scale) / 2)
            val background = Brush.linearGradient(listOf(style.start, style.end), Offset.Zero, Offset(size.width, size.height))
            val paths = rings.map { it.toPath(scale, origin) }
            val stroke = Stroke(1.4f * scale)
            val iconSize = Size(ICON * scale, ICON * scale)
            onDrawBehind {
                drawRect(background)
                paths.forEach {
                    drawPath(it, Color.White, alpha = .05f)
                    drawPath(it, Color.White, alpha = .28f, style = stroke)
                }
                translate(center.x - iconSize.width / 2, center.y - iconSize.height / 2) {
                    with(icon) { draw(iconSize, alpha = .95f, colorFilter = ColorFilter.tint(Color.White)) }
                }
            }
        }
    )
}

private val CANVAS = Size(160f, 100f)
private const val ICON = 36f

private fun Ring.toPath(scale: Float, origin: Offset): Path {
    fun x(value: Double) = value.toFloat() * scale + origin.x

    fun y(value: Double) = value.toFloat() * scale + origin.y
    return Path().apply {
        moveTo(x(start.x), y(start.y))
        curves.forEach { (control1, control2, end) ->
            cubicTo(x(control1.x), y(control1.y), x(control2.x), y(control2.y), x(end.x), y(end.y))
        }
        close()
    }
}
