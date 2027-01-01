package com.jamonete.coquus.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Lo que la aplicación usa de cada respuesta de la API (Api/openapi/v1.json). ContractTest comprueba
 * que estos campos existen en el contrato y que son opcionales aquí los que allí pueden faltar.
 */

/** Los campos y los valores que la aplicación no conoce se pasan por alto: la API puede crecer. */
val AppJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

@Serializable
data class RecipeSummary(
    val id: String,
    val title: String,
    val description: String? = null,
    val servings: Int? = null,
    @SerialName("prep_minutes") val prepMinutes: Int? = null,
    @SerialName("cook_minutes") val cookMinutes: Int? = null,
    /** `easy`, `medium`, `hard` o algo nuevo. */
    val difficulty: String? = null,
    val category: Category? = null,
    val source: Source? = null,
    val cover: Photo? = null,
    @SerialName("average_rating") val averageRating: Double? = null,
    @SerialName("ratings_count") val ratingsCount: Int = 0,
    val personal: Personal,
    @SerialName("created_at") val createdAt: String = ""
) {
    /** Lo que se tarda en total, si se sabe. */
    val totalMinutes: Int? get() = ((prepMinutes ?: 0) + (cookMinutes ?: 0)).takeIf { it > 0 }
}

/** Lo que la receta entera añade al resumen. */
@Serializable
data class RecipeDetail(
    val version: Int,
    val ingredients: List<IngredientLine>,
    val steps: List<Step>,
    val tags: List<Tag> = emptyList(),
    /** La primera es la portada. */
    val images: List<Photo> = emptyList(),
    /** La cambian quien la creó y quien administra. */
    @SerialName("can_edit") val canEdit: Boolean = false,
    /** Quien la escribió. Falta si ya no tiene cuenta. */
    val author: Author? = null
)

@Serializable
data class Author(val id: String, val name: String)

/** Lo que se envía al denunciar una receta (`recipe`) o a quien la escribió (`author`). */
@Serializable
data class ReportBody(val subject: String, val reason: String, val details: String?)

/** Una receta entera, en dos partes: los listados solo leen la primera. */
@Serializable
data class Recipe(val summary: RecipeSummary, val detail: RecipeDetail)

@Serializable
data class Category(
    val id: String,
    val name: String,
    val slug: String,
    /** Clave que cada aplicación traduce a un icono y un color (docs/modelo-datos.md). */
    val icon: String? = null,
    /** El orden en que salen. */
    val position: Int = 0,
    @SerialName("recipes_count") val recipesCount: Int? = null
)

/** Lo que se envía de una categoría. [position] solo va al crearla. */
@Serializable
data class CategoryBody(val name: String, val icon: String?, val position: Int? = null)

/** [type]: `person`, `book`, `web`, `other` o algo nuevo. */
@Serializable
data class Source(val id: String, val name: String, val type: String)

@Serializable
data class Tag(
    val name: String,
    /** Falta en las que se han escrito aquí y el servidor aún no conoce. */
    val id: String? = null,
    @SerialName("recipes_count") val recipesCount: Int? = null
)

/** Lo que se compra: «Harina». Las líneas de las recetas lo mencionan de muchas formas. */
@Serializable
data class Ingredient(val id: String, val name: String)

@Serializable
data class Photo(val id: String, val alt: String? = null, val width: Int, val height: Int, val urls: PhotoUrls) {
    /** La dirección del tamaño más pequeño que llena [pixels] de ancho. */
    fun urlFor(pixels: Int): String {
        val longest = maxOf(width, height)
        fun widthAt(side: Int) = if (longest <= side) width else width * side / longest
        return when {
            widthAt(SMALL_SIDE) >= pixels -> urls.small
            widthAt(MEDIUM_SIDE) >= pixels -> urls.medium
            else -> urls.large
        }
    }
}

/** Lo que mide como mucho el lado más largo de cada tamaño (docs/api.md). */
private const val SMALL_SIDE = 640
private const val MEDIUM_SIDE = 1280

@Serializable
data class PhotoUrls(val small: String, val medium: String, val large: String)

/** Lo que la cuenta tiene apuntado de una receta. */
@Serializable
data class Personal(
    @SerialName("is_favorite") val isFavorite: Boolean,
    /** De 1 a [MAX_RATING]. */
    val rating: Int? = null,
    val notes: String? = null,
    /** El último día que se cocinó (`AAAA-MM-DD`), en la hora local de quien cocinaba. */
    @SerialName("last_cooked_on") val lastCookedOn: String? = null,
    /** Cuántos días se ha cocinado. */
    @SerialName("times_cooked") val timesCooked: Int = 0
)

const val MAX_RATING = 5

/** Lo más largas que admite la API las notas. */
const val MAX_NOTES = 2000

/** [text] es la línea tal como se escribió; [quantity] y [unit], lo que la API ha entendido de ella. */
@Serializable
data class IngredientLine(
    val id: String,
    val section: String? = null,
    val text: String,
    val quantity: Double? = null,
    val unit: MeasureUnit? = null,
    @SerialName("unit_id") val unitId: String? = null,
    @SerialName("ingredient_id") val ingredientId: String? = null,
    val note: String? = null
)

/** Lo que la API entiende de una lista de ingredientes escrita a mano (`POST /ingredients/parse`). */
@Serializable
data class IngredientList(val servings: Int? = null, val notes: List<String>, val ingredients: List<ReadLine>)

@Serializable
data class ReadLine(
    val section: String? = null,
    val text: String,
    val quantity: Double? = null,
    @SerialName("unit_id") val unitId: String? = null,
    @SerialName("ingredient_id") val ingredientId: String? = null
)

/** [symbol] y [baseFactor] los tiene lo que se pesa o se mide, no lo que se cuenta. */
@Serializable
data class MeasureUnit(
    val id: String,
    val name: String,
    val plural: String? = null,
    val symbol: String? = null,
    @SerialName("base_factor") val baseFactor: Double? = null
)

@Serializable
data class Step(val id: String, val text: String, @SerialName("timer_seconds") val timerSeconds: Int? = null)

@Serializable
data class Account(
    val id: String,
    val name: String,
    val email: String,
    /** Su foto, si se ha puesto alguna. */
    @SerialName("avatar_url") val avatarUrl: String? = null,
    /** Quien administra organiza las categorías y las etiquetas, que son de todas las cuentas. */
    @SerialName("is_admin") val isAdmin: Boolean = false
)

/** `GET /sync`: las recetas que han cambiado y las que se han borrado ([deleted]). Se sigue desde [cursor]. */
@Serializable
data class RecipeChanges<T>(
    val recipes: List<T>,
    val deleted: List<String>,
    val cursor: String,
    @SerialName("has_more") val hasMore: Boolean
)

/** Cualquier respuesta con el contenido en `data`. */
@Serializable
data class Envelope<T>(val data: T)

/** `GET /config`: cómo se entra en este servidor. */
@Serializable
data class ServerConfig(val oauth: OAuthConfig, @SerialName("account_url") val accountUrl: String)

@Serializable
data class OAuthConfig(
    @SerialName("authorize_url") val authorizeUrl: String,
    @SerialName("token_url") val tokenUrl: String,
    val scopes: List<String>,
    val clients: OAuthClients
)

@Serializable
data class OAuthClients(val android: String)

/** Un error de la API (RFC 9457). [errors]: qué le pasa a cada campo, por su ruta: `ingredients.0.text`. */
@Serializable
data class Problem(val code: String? = null, val detail: String? = null, val errors: Map<String, List<String>> = emptyMap())
