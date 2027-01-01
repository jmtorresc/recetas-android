package com.jamonete.coquus.core

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Lo que se cambia aquí y el servidor todavía no tiene, y cómo deja una receta: así se ve hecho antes de
 * mandarlo (docs/sincronizacion.md). Son las reglas del escritorio (Desktop/core/src/changes.rs).
 *
 * Esto se guarda y no se puede volver a pedir: lo que apuntó una versión anterior se tiene que seguir leyendo.
 */

/** Un cambio en una receta. De cada cosa solo cuenta el último: uno nuevo ocupa el [slot] del anterior. */
@Serializable
sealed interface Change {
    val slot: String
}

/** Lo que apunta la cuenta: no choca con lo que haga nadie más. */
@Serializable
sealed interface PersonalChange : Change

@Serializable
@SerialName("favorite")
data class FavoriteChange(val on: Boolean) : PersonalChange {
    override val slot get() = "favorite"
}

/** [stars] es null para quitar la valoración. */
@Serializable
@SerialName("rating")
data class RatingChange(val stars: Int? = null) : PersonalChange {
    override val slot get() = "rating"
}

/** [text] es null para quitar las notas. */
@Serializable
@SerialName("notes")
data class NotesChange(val text: String? = null) : PersonalChange {
    override val slot get() = "notes"
}

/** Que un [day] (`AAAA-MM-DD`, en la hora local de quien cocina) se cocinó, o que no. */
@Serializable
@SerialName("cooked")
data class CookedChange(val day: String, val cooked: Boolean) : PersonalChange {
    override val slot get() = "cooked/$day"
}

/** Lo que se ha escrito de una receta, sea nueva o no. */
@Serializable
sealed interface Content : Change {
    val written: Written
    override val slot get() = SLOT

    companion object {
        const val SLOT = "content"
    }
}

@Serializable
@SerialName("create")
data class Creation(override val written: Written) : Content

@Serializable
@SerialName("update")
data class Edition(override val written: Written) : Content

/** [recipe] y [replaced], lo que estaba por mandar de ella, son para deshacerlo mientras no se haya mandado. */
@Serializable
@SerialName("delete")
data class Removal(val recipe: Recipe, val replaced: List<Change> = emptyList()) : Change {
    override val slot get() = SLOT

    companion object {
        const val SLOT = "delete"
    }
}

/** Los catálogos: lo que se envía de una receta solo lleva sus identificadores. */
data class Entries(
    val categories: List<Category> = emptyList(),
    val sources: List<Source> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val units: List<MeasureUnit> = emptyList()
)

/** Cómo queda una receta con este cambio; null si deja de estar. */
fun Change.applyTo(recipe: Recipe?, id: String, entries: Entries): Recipe? = when (this) {
    is PersonalChange -> recipe?.run { copy(summary = writeOn(summary)) }
    is Content -> written.writeOn(recipe ?: blank(id), entries)
    is Removal -> null
}

fun Iterable<Change>.applyTo(recipe: Recipe?, id: String, entries: Entries): Recipe? =
    fold(recipe) { current, change -> change.applyTo(current, id, entries) }

private fun PersonalChange.writeOn(recipe: RecipeSummary): RecipeSummary {
    val personal = recipe.personal
    return when (this) {
        is FavoriteChange -> recipe.copy(personal = personal.copy(isFavorite = on))
        is RatingChange -> recipe.rated(stars)
        is NotesChange -> recipe.copy(personal = personal.copy(notes = text))
        is CookedChange -> recipe.copy(personal = personal.cooked(day, cooked))
    }
}

/** Con otra valoración de la cuenta, y la media como la dejará la API: de todas las cuentas y con un decimal. */
private fun RecipeSummary.rated(stars: Int?): RecipeSummary {
    val had = personal.rating
    if (stars == had) return this
    val count = maxOf(0, ratingsCount + (if (stars == null) 0 else 1) - (if (had == null) 0 else 1))
    val sum = (averageRating ?: 0.0) * ratingsCount + (stars ?: 0) - (had ?: 0)
    val average = if (count == 0) null else ((sum / count * 10).roundToInt() / 10.0).coerceIn(1.0, MAX_RATING.toDouble())
    return copy(personal = personal.copy(rating = stars), averageRating = average, ratingsCount = count)
}

/** Repetirlo no cuenta dos veces: puede que el servidor ya lo tuviera. */
private fun Personal.cooked(day: String, cooked: Boolean): Personal = when {
    cooked == (lastCookedOn == day) -> this

    cooked -> copy(lastCookedOn = maxOf(day, lastCookedOn.orEmpty()), timesCooked = timesCooked + 1)

    // De qué día era la anterior no se sabe aquí: lo dirá la API
    else -> copy(lastCookedOn = null, timesCooked = maxOf(0, timesCooked - 1))
}

/** Una receta como se ha escrito. Al cambiar una, [body] lleva la `version` que se empezó a editar. */
@Serializable
data class Written(
    val body: RecipeBody,
    /** Las líneas de ingredientes que la API aún no ha entendido, por su sitio. */
    val unread: List<Int> = emptyList(),
    /** Las fotos que ya eran de la receta: si dejan de estar, las ha quitado otra persona. */
    val knownPhotos: List<String> = emptyList()
) {
    /**
     * Las líneas y los pasos nuevos, con su identificador puesto: la receta ya tiene los definitivos, y repetir
     * el envío no los duplica.
     */
    fun withIds() = copy(
        body = body.copy(
            ingredients = body.ingredients.map { it.copy(id = it.id ?: newId()) },
            steps = body.steps.map { it.copy(id = it.id ?: newId()) }
        )
    )

    /** Para la cola: las fotos nuevas las pone después quien las sube, que sabe si han llegado. */
    fun withoutNewPhotos() = copy(body = body.copy(images = body.images?.filter { it.id in knownPhotos }))

    /** Escrito encima de otro que aún no se ha mandado: parte de la misma versión que él. */
    fun following(had: Written): Written {
        // Las líneas que siguen igual siguen también sin leer
        val still = had.unread.mapNotNull(had.body.ingredients::getOrNull).map { line ->
            body.ingredients.indexOfFirst { it.id == line.id && it.text == line.text && it.quantity == null }
        }
        return Written(
            body.copy(version = had.body.version),
            (unread + still.filter { it >= 0 }).distinct().sorted(),
            had.knownPhotos
        )
    }

    /**
     * Para guardarlo encima de lo que tenga ahora el servidor. Las líneas, los pasos y las fotos que otra persona
     * haya quitado ya no existen: los dos primeros se crean de nuevo y las fotos se quedan fuera.
     */
    fun over(latest: Recipe): Written {
        val detail = latest.detail
        val lines = detail.ingredients.map { it.id }
        val steps = detail.steps.map { it.id }
        val photos = detail.images.map { it.id }
        val kept = body.copy(
            ingredients = body.ingredients.map { it.copy(id = it.id?.takeIf(lines::contains)) },
            steps = body.steps.map { it.copy(id = it.id?.takeIf(steps::contains)) },
            images = body.images?.filter { it.id in photos || it.id !in knownPhotos },
            version = detail.version
        )
        return copy(body = kept).withIds()
    }

    /** Para guardarlo como otra receta. Las fotos de la primera siguen siendo suyas: una foto no puede estar en dos. */
    fun asNew(title: String): Written = Written(
        body.copy(
            title = title.take(MAX_TITLE),
            ingredients = body.ingredients.map { it.copy(id = null) },
            steps = body.steps.map { it.copy(id = null) },
            images = null,
            version = null
        ),
        unread
    ).withIds()

    /**
     * Si la receta del servidor ya dice lo que se quería guardar. Pasa cuando llegó a guardarla y se perdió su
     * respuesta: al repetirlo contesta con un conflicto que no lo es.
     */
    fun isIn(recipe: Recipe): Boolean {
        val (summary, detail) = recipe
        val same = body.run { listOf(title, description, servings, prepMinutes, cookMinutes, difficulty, categoryId, sourceId) } ==
            summary.run { listOf(title, description, servings, prepMinutes, cookMinutes, difficulty, category?.id, source?.id) }
        return same &&
            body.tags.map(::fold).toSet() == detail.tags.map { fold(it.name) }.toSet() &&
            body.ingredients.map { Triple(it.section, it.text, it.note) } ==
            detail.ingredients.map { Triple(it.section, it.text, it.note) } &&
            body.steps.map { it.text to it.timerSeconds } == detail.steps.map { it.text to it.timerSeconds } &&
            hasPhotosOf(detail)
    }

    /** De las fotos nuevas no se sabe si llegaron con aquel envío: solo cuentan las que ya tenía. */
    private fun hasPhotosOf(detail: RecipeDetail): Boolean {
        val wanted = body.images?.filter { it.id in knownPhotos } ?: return true
        return wanted == detail.images.filter { it.id in knownPhotos }.map { ImageBody(it.id, it.alt) }
    }

    /** La receta como quedará al guardarla. */
    internal fun writeOn(recipe: Recipe, entries: Entries): Recipe {
        val (summary, detail) = recipe
        val had = detail.images.associateBy { it.id }
        // Las que se acaban de subir aún no se pueden enseñar
        val images = body.images?.mapNotNull { had[it.id]?.copy(alt = it.alt) } ?: detail.images
        val units = entries.units.associateBy { it.id } + detail.ingredients.mapNotNull { it.unit }.associateBy { it.id }
        return Recipe(
            summary.copy(
                title = body.title,
                description = body.description,
                servings = body.servings,
                prepMinutes = body.prepMinutes,
                cookMinutes = body.cookMinutes,
                difficulty = body.difficulty,
                // Si el catálogo aún no la trae, la que ya tenía
                category = (entries.categories + listOfNotNull(summary.category)).find { it.id == body.categoryId },
                source = (entries.sources + listOfNotNull(summary.source)).find { it.id == body.sourceId },
                cover = images.firstOrNull()
            ),
            detail.copy(
                ingredients = body.ingredients.map {
                    IngredientLine(it.id.orEmpty(), it.section, it.text, it.quantity, units[it.unitId], it.unitId, it.ingredientId, it.note)
                },
                steps = body.steps.map { Step(it.id.orEmpty(), it.text, it.timerSeconds) },
                tags = body.tags.map { name -> entries.tags.find { fold(it.name) == fold(name) } ?: Tag(name) },
                images = images
            )
        )
    }
}

/** Con el formato de las fechas de la API, para que se ordenen juntas. */
private val TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'").withZone(ZoneOffset.UTC)

/** Una receta que el servidor todavía no ha visto. */
private fun blank(id: String) = Recipe(
    RecipeSummary(id, title = "", personal = Personal(isFavorite = false), createdAt = TIMESTAMP.format(Instant.now())),
    RecipeDetail(version = 0, ingredients = emptyList(), steps = emptyList(), canEdit = true)
)

/** Por qué se ha quedado sin guardar en el servidor lo que se escribió de una receta. */
@Serializable
enum class Reason {
    /** Alguien la ha cambiado mientras tanto. */
    @SerialName("changed")
    Changed,

    /** Alguien la ha borrado. */
    @SerialName("gone")
    Gone,

    /** El servidor no la acepta: ya no se puede cambiar o algo no vale. */
    @SerialName("refused")
    Refused
}

/** [detail]: lo que ha dicho el servidor, para la persona. */
@Serializable
data class Trouble(val reason: Reason, val detail: String? = null)

/** Qué se hace con lo que se escribió de una receta y el servidor no ha querido. */
sealed interface Choice {
    /** Se guarda encima de lo que haya cambiado otra persona. */
    data object Mine : Choice

    /** Se descarta: queda como está en el servidor. */
    data object Theirs : Choice

    /** Se guarda como otra receta, con este título, y la primera queda como está en el servidor. */
    data class Both(val title: String) : Choice
}
