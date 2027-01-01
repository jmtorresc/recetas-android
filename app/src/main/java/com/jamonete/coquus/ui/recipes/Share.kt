package com.jamonete.coquus.ui.recipes

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import androidx.core.content.FileProvider
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.formatQuantity
import com.jamonete.coquus.core.people
import com.jamonete.coquus.core.scaleLine
import com.jamonete.coquus.data.RecipeRepository
import com.jamonete.coquus.data.sheetsFolder
import com.jamonete.coquus.ui.common.duration
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Manda la receta entera como texto: quien la recibe no necesita ni cuenta ni aplicación. */
fun Context.shareRecipe(recipe: Recipe, factor: Double) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, recipe.summary.title)
        .putExtra(Intent.EXTRA_TITLE, recipe.summary.title)
        .putExtra(Intent.EXTRA_TEXT, resources.recipeText(recipe, factor))
    startActivity(Intent.createChooser(send, null))
}

/** El nombre del fichero de una ficha: el de la receta, sin lo que no admite un sistema de ficheros. */
fun sheetName(title: String): String =
    title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}\s]+"""), " ").trim().take(100).ifEmpty { "receta" } + ".pdf"

/**
 * Pide al servidor la ficha de la receta en PDF, con las cantidades por [factor], y la ofrece a las demás
 * aplicaciones: para guardarla, imprimirla o mandarla. Solo se guarda la última: lleva las notas de la cuenta.
 */
suspend fun Context.shareSheet(recipes: RecipeRepository, recipe: RecipeSummary, factor: Double) {
    val file = withContext(Dispatchers.IO) {
        val folder = sheetsFolder()
        folder.deleteRecursively()
        folder.mkdirs()
        File(folder, sheetName(recipe.title))
    }
    recipes.sheet(recipe.id, factor, file)
    val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/pdf")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TITLE, recipe.title)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Para que el selector pueda enseñar qué se manda
    send.clipData = ClipData.newRawUri(recipe.title, uri)
    startActivity(Intent.createChooser(send, null))
}

/** La receta para leerla en cualquier sitio, con las cantidades por [factor]. */
fun Resources.recipeText(recipe: Recipe, factor: Double): String = buildString {
    val (summary, detail) = recipe
    val locale = configuration.locales[0]
    val times = getString(R.string.times, formatQuantity(factor, locale))
    appendLine(summary.title)
    val servings = people(summary.servings, factor)?.let { getQuantityString(R.plurals.servings, it, it) } ?: times.takeIf { factor != 1.0 }
    listOfNotNull(servings, summary.totalMinutes?.let(::duration)).takeIf { it.isNotEmpty() }?.let { appendLine(it.joinToString(" · ")) }
    summary.description?.let { append("\n$it\n") }

    if (detail.ingredients.isNotEmpty()) append("\n${getString(R.string.ingredients).uppercase(locale)}\n")
    var section: String? = null
    detail.ingredients.forEach {
        if (it.section != section) it.section?.let { name -> append("\n$name\n") }
        section = it.section
        val (text, multiply) = scaleLine(it, factor, locale)
        appendLine(if (multiply) "- $text ($times)" else "- $text")
    }
    if (detail.steps.isNotEmpty()) append("\n${getString(R.string.steps).uppercase(locale)}\n")
    detail.steps.forEachIndexed { index, step -> appendLine("${index + 1}. ${step.text}") }
}.trimEnd()
