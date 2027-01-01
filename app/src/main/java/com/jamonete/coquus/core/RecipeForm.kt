package com.jamonete.coquus.core

import java.net.URI
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Lo que se edita de una receta, con las mismas reglas que la web (features/recipes/editor/form.ts).
 */

/** Una fila de cualquiera de las listas. [key] la distingue mientras se edita, también en el borrador. */
sealed interface EditorRow {
    val key: String

    /** Lo que se escribe en ella. */
    val content: String
}

/**
 * Los grupos de ingredientes («Para la masa») son una fila más de la lista: cada línea es del último que
 * tiene encima, y moverla la cambia de grupo.
 */
@Serializable
sealed interface IngredientRow : EditorRow

@Serializable
@SerialName("group")
data class GroupRow(val name: String = "", override val key: String = newId()) : IngredientRow {
    override val content get() = name
}

/** [read]: el texto del que han salido la cantidad, la unidad y el ingrediente. */
@Serializable
@SerialName("line")
data class LineRow(
    val text: String = "",
    val id: String? = null,
    val read: String = text,
    val quantity: Double? = null,
    val unitId: String? = null,
    val ingredientId: String? = null,
    val note: String? = null,
    override val key: String = newId()
) : IngredientRow {
    override val content get() = text

    /** Si lo que se sabe de ella es de su texto de ahora. */
    val isRead get() = text.trim() == read.trim()
}

@Serializable
data class StepRow(val text: String = "", val id: String? = null, val timerSeconds: Int? = null, override val key: String = newId()) :
    EditorRow {
    override val content get() = text
}

/**
 * Una foto; se escribe qué se ve en ella. [key] es su identificador en la API, que se elige al añadirla.
 * [image] falta en las de este dispositivo hasta que la receta las tiene.
 */
@Serializable
data class PhotoRow(val alt: String = "", val image: Photo? = null, override val key: String = newId()) : EditorRow {
    constructor(photo: Photo) : this(photo.alt.orEmpty(), photo, photo.id)

    override val content get() = alt
}

@Serializable
data class RecipeForm(
    val title: String = "",
    val description: String = "",
    val servings: Int? = null,
    val prepMinutes: Int? = null,
    val cookMinutes: Int? = null,
    val difficulty: String? = null,
    val categoryId: String? = null,
    val sourceId: String? = null,
    val tags: List<String> = emptyList(),
    /** La etiqueta a medio escribir: cuenta aunque se guarde sin haberla terminado. */
    val typedTag: String = "",
    val ingredients: List<IngredientRow> = listOf(LineRow()),
    val steps: List<StepRow> = listOf(StepRow()),
    /** null si no se saben, en un borrador de una versión que no las editaba: así no se envían y no se borran. */
    val photos: List<PhotoRow>? = null
) {
    /** Las etiquetas, con la que se está escribiendo. Una repetida, aunque cambien las mayúsculas, es la misma. */
    val allTags: List<String> get() = (tags + typedTag).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy(::fold)

    /** La lista en la que está una fila. */
    fun keysWith(key: String?): Set<String> = rowsWith(key).map { it.key }.toSet()

    fun rowsWith(key: String?): List<EditorRow> = when {
        ingredients.any { it.key == key } -> ingredients
        steps.any { it.key == key } -> steps
        else -> photos.orEmpty().takeIf { rows -> rows.any { it.key == key } }.orEmpty()
    }

    /** Lleva una fila al sitio de otra de su misma lista. */
    fun moved(key: String, to: String): RecipeForm =
        copy(ingredients = ingredients.moved(key, to), steps = steps.moved(key, to), photos = photos?.moved(key, to))

    fun movedBy(key: String, by: Int): RecipeForm {
        val rows = rowsWith(key)
        return rows.getOrNull(rows.indexOfFirst { it.key == key } + by)?.let { moved(key, it.key) } ?: this
    }

    fun without(key: String): RecipeForm = copy(
        ingredients = ingredients.filter { it.key != key },
        steps = steps.filter { it.key != key },
        photos = photos?.filter { it.key != key }
    )

    fun changePhoto(key: String, change: (PhotoRow) -> PhotoRow): RecipeForm =
        copy(photos = photos?.map { if (it.key == key) change(it) else it })

    fun changeLine(key: String, change: (LineRow) -> IngredientRow): RecipeForm =
        copy(ingredients = ingredients.map { if (it is LineRow && it.key == key) change(it) else it })

    /** La lista a la que iría una fila. */
    fun rowsLike(row: EditorRow): List<EditorRow> = when (row) {
        is IngredientRow -> ingredients
        is StepRow -> steps
        is PhotoRow -> photos.orEmpty()
    }

    /** Una fila nueva detrás de otra o, sin ella, al final. */
    fun with(row: EditorRow, after: String? = null): RecipeForm = when (row) {
        is IngredientRow -> copy(ingredients = ingredients.added(listOf(row), after) { false })
        is StepRow -> copy(steps = steps.added(listOf(row), after) { false })
        is PhotoRow -> copy(photos = photos.orEmpty().added(listOf(row), after) { false })
    }

    /**
     * Añade [rows] detrás de una fila o, sin ella, al final. Si esa está en blanco ocupan su sitio: se ha
     * pegado o soltado en ella.
     */
    fun addIngredients(rows: List<IngredientRow>, after: String? = null): RecipeForm =
        copy(ingredients = ingredients.added(rows, after) { it is LineRow && it.text.isBlank() })

    fun addSteps(rows: List<StepRow>, after: String? = null): RecipeForm = copy(steps = steps.added(rows, after) { it.text.isBlank() })
}

private fun <T : EditorRow> List<T>.moved(key: String, to: String): List<T> {
    val target = indexOfFirst { it.key == to }
    val row = find { it.key == key }
    if (row == null || target < 0) return this
    return filter { it.key != key }.toMutableList().apply { add(target, row) }
}

private fun <T : EditorRow> List<T>.added(rows: List<T>, after: String?, isBlank: (T) -> Boolean): List<T> {
    val at = indexOfFirst { it.key == after }.takeIf { it >= 0 } ?: lastIndex
    val before = take(at + 1)
    return (if (before.isNotEmpty() && isBlank(before.last())) before.dropLast(1) else before) + rows + drop(at + 1)
}

/** Un UUIDv7, como los que elige la web al crear algo (docs/modelo-datos.md). */
@OptIn(ExperimentalUuidApi::class)
fun newId(): String = Uuid.generateV7().toString()

/** Las filas de unas líneas con su grupo: una cabecera cada vez que cambia. */
private fun <T> List<T>.withGroups(section: (T) -> String?, line: (T) -> LineRow): List<IngredientRow> {
    var current: String? = null
    return flatMap {
        val name = section(it)
        listOfNotNull(GroupRow(name.orEmpty()).takeIf { name != current }, line(it)).also { current = name }
    }
}

fun IngredientList.toRows(): List<IngredientRow> = ingredients.withGroups({ it.section }) {
    LineRow(it.text, quantity = it.quantity, unitId = it.unitId, ingredientId = it.ingredientId)
}

/** Lo que se edita de una receta. */
fun Recipe.toForm(): RecipeForm = RecipeForm(
    title = summary.title,
    description = summary.description.orEmpty(),
    servings = summary.servings,
    prepMinutes = summary.prepMinutes,
    cookMinutes = summary.cookMinutes,
    difficulty = summary.difficulty,
    categoryId = summary.category?.id,
    sourceId = summary.source?.id,
    tags = detail.tags.map { it.name },
    ingredients = detail.ingredients.withGroups({ it.section }) {
        LineRow(it.text, it.id, quantity = it.quantity, unitId = it.unitId, ingredientId = it.ingredientId, note = it.note)
    }.ifEmpty { listOf(LineRow()) },
    steps = detail.steps.map { StepRow(it.text, it.id, it.timerSeconds) }.ifEmpty { listOf(StepRow()) },
    photos = detail.images.map(::PhotoRow)
)

/** Otra receta con lo mismo: sus líneas y sus pasos serán nuevos, y las fotos no se copian. */
fun RecipeForm.asCopy(title: String): RecipeForm = copy(
    title = title.take(MAX_TITLE),
    ingredients = ingredients.map { if (it is LineRow) it.copy(id = null) else it },
    steps = steps.map { it.copy(id = null) },
    photos = photos?.filter { it.image == null }
)

/**
 * Las fotos de una receta que ha cambiado mientras se subían las suyas, cada una en su sitio: ni vuelve la que
 * otra persona ha quitado, ni se pierde la que ha añadido.
 */
fun List<PhotoRow>.mergedWith(current: List<Photo>): List<PhotoRow> {
    val now = current.associateBy { it.id }
    val mine = mapNotNull { row -> now[row.key]?.let { row.copy(image = it) } ?: row.takeIf { it.image == null } }
    val known = map { it.key }.toSet()
    return mine + current.filter { it.id !in known }.map(::PhotoRow)
}

/**
 * Lo que se envía. Lo que no lleva valor por omisión va siempre, aunque sea null: es lo que se ha dejado
 * en blanco.
 */
@Serializable
data class RecipeBody(
    val title: String,
    val description: String?,
    val servings: Int?,
    @SerialName("prep_minutes") val prepMinutes: Int?,
    @SerialName("cook_minutes") val cookMinutes: Int?,
    val difficulty: String?,
    @SerialName("category_id") val categoryId: String?,
    @SerialName("source_id") val sourceId: String?,
    val tags: List<String>,
    val ingredients: List<LineBody>,
    val steps: List<StepBody>,
    /** La API borra las que no vengan; si falta la lista entera, las deja como están. */
    val images: List<ImageBody>? = null,
    /** Al crearla. Lo elige la aplicación: si se corta al guardar, repetirlo no la duplica. */
    val id: String? = null,
    /** Al cambiarla: la API no guarda si alguien la ha cambiado después de esa. */
    val version: Int? = null
)

@Serializable
data class LineBody(
    val section: String?,
    val text: String,
    val quantity: Double?,
    @SerialName("unit_id") val unitId: String?,
    @SerialName("ingredient_id") val ingredientId: String?,
    val note: String?,
    val id: String? = null
)

@Serializable
data class StepBody(val text: String, @SerialName("timer_seconds") val timerSeconds: Int?, val id: String? = null)

@Serializable
data class ImageBody(val id: String, val alt: String?)

/** Para cambiar solo las fotos de una receta. */
@Serializable
data class ImagesBody(val images: List<ImageBody>, val version: Int)

@Serializable
data class SourceBody(val type: String, val name: String, val url: String?)

/**
 * [lines], [steps] y [images] son las filas de las que ha salido cada cosa, para llevar allí sus errores. [unread], las
 * líneas que la API aún no ha entendido, por su sitio.
 */
data class Outgoing(
    val body: RecipeBody,
    val lines: List<String>,
    val steps: List<String>,
    val images: List<String>,
    val unread: List<Int>
) {
    /** La fila o el campo del formulario al que se refiere un error: de `ingredients.0.text`, su fila. */
    fun fieldOf(path: String): String {
        val parts = path.split('.')
        val rows = when (parts[0]) {
            "ingredients" -> lines
            "steps" -> steps
            "images" -> images
            else -> return parts[0]
        }
        return parts.getOrNull(1)?.toIntOrNull()?.let(rows::getOrNull) ?: parts[0]
    }
}

fun PhotoRow.toBody() = ImageBody(key, alt.trim().ifEmpty { null })

/** Las filas sin texto no cuentan, ni las fotos que todavía no están en el servidor ([uploaded]). */
fun RecipeForm.toRequest(uploaded: (PhotoRow) -> Boolean = { true }): Outgoing {
    var section: String? = null
    val lines = ingredients.mapNotNull { row ->
        when (row) {
            is GroupRow -> null.also { section = row.name.trim().ifEmpty { null } }

            // El campo crece con el texto, pero una línea es una sola
            is LineRow -> row.text.trim().replace(LINE_BREAK, " ").ifEmpty { null }?.let {
                row.key to LineBody(section, it, row.quantity, row.unitId, row.ingredientId, row.note, row.id)
            }
        }
    }
    val steps = steps.filter { it.text.isNotBlank() }
    val images = photos?.filter(uploaded)
    val body = RecipeBody(
        title = title.trim(),
        description = description.trim().ifEmpty { null },
        servings = servings,
        prepMinutes = prepMinutes,
        cookMinutes = cookMinutes,
        difficulty = difficulty,
        categoryId = categoryId,
        sourceId = sourceId,
        tags = allTags,
        ingredients = lines.map { it.second },
        steps = steps.map { StepBody(it.text.trim(), it.timerSeconds, it.id) },
        images = images?.map { it.toBody() }
    )
    val rows = ingredients.filterIsInstance<LineRow>().associateBy { it.key }
    val unread = lines.indices.filter { rows[lines[it].first]?.isRead == false }
    return Outgoing(body, lines.map { it.first }, steps.map { it.key }, images.orEmpty().map { it.key }, unread)
}

/** Lo que se ha metido en un campo, al escribir o al pegar. */
fun inserted(before: String, after: String): String {
    val start = before.commonPrefixWith(after).length
    val end = before.drop(start).commonSuffixWith(after.drop(start)).length
    return after.substring(start, after.length - end)
}

/** De lo que se ha escrito para buscar una fuente: una dirección pegada es una web, y lo demás, una persona. */
fun newSource(text: String): SourceBody {
    if (!URL.containsMatchIn(text)) return SourceBody("person", text.trim(), null)
    val host = runCatching { URI(text.trim()).host }.getOrNull().orEmpty()
    return SourceBody("web", host.removePrefix("www."), text.trim())
}

/** «Para la masa:» no es un ingrediente, sino el nombre de un grupo. */
fun groupName(line: String): String? = GROUP.find(line)?.groupValues?.get(1)

/** Una preparación copiada de otro sitio: un paso por línea, sin viñetas ni números. */
fun splitSteps(text: String): List<String> = text.lines().map { it.replace(BULLET, "").trim() }.filter { it.isNotEmpty() }

/** Las que caben en una receta. */
const val MAX_PHOTOS = 20
internal const val MAX_TITLE = 150
private val LINE_BREAK = Regex("\\s*\\n\\s*")
private val URL = Regex("^\\s*https?://", RegexOption.IGNORE_CASE)
private val GROUP = Regex("^\\s*(\\S.*?)\\s*:\\s*$")
private val BULLET = Regex("^\\s*(?:[-*•·–—▢□☐✓]|(?:paso\\s+)?\\d{1,2}\\s*[.):-](?!\\d))\\s*", RegexOption.IGNORE_CASE)
