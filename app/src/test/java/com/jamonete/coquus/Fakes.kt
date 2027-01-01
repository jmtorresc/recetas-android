package com.jamonete.coquus

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Author
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.Envelope
import com.jamonete.coquus.core.IngredientLine
import com.jamonete.coquus.core.MeasureUnit
import com.jamonete.coquus.core.OAuthClients
import com.jamonete.coquus.core.OAuthConfig
import com.jamonete.coquus.core.Personal
import com.jamonete.coquus.core.Photo
import com.jamonete.coquus.core.PhotoUrls
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.RecipeDetail
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.ServerConfig
import com.jamonete.coquus.core.Step
import com.jamonete.coquus.core.Tag
import com.jamonete.coquus.data.StoredSession
import com.jamonete.coquus.data.Tokens
import com.jamonete.coquus.data.Vault
import java.time.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf

/** Una caja fuerte sin Keystore, que en las pruebas de la JVM no existe. */
class MemoryVault(@Volatile var saved: String? = null) : Vault {
    override fun read() = saved

    override fun write(value: String?) {
        saved = value
    }

    val tokens: Tokens? get() = saved?.let { AppJson.decodeFromString<StoredSession>(it).tokens }
}

fun MockWebServer.address() = url("/").toString().trimEnd('/')

fun MockWebServer.config() = ServerConfig(
    OAuthConfig("${address()}/oauth/authorize", "${address()}/oauth/token", listOf("recipes:read"), OAuthClients("android-id")),
    "${address()}/cuenta"
)

/** [seconds]: lo que le queda al token de acceso. */
fun MockWebServer.stored(seconds: Long = 900) =
    StoredSession(config(), Tokens("access-1", "refresh-1", System.currentTimeMillis() + seconds * 1000))

fun json(body: String, code: Int = 200, etag: String? = null) = MockResponse(
    code,
    etag?.let { headersOf("Content-Type", "application/json", "ETag", it) } ?: headersOf("Content-Type", "application/json"),
    body
)

fun tokens(number: Int) =
    json("""{"token_type":"Bearer","expires_in":900,"access_token":"access-$number","refresh_token":"refresh-$number"}""")

/** Lo que contesta la API al guardar algo que no vale. */
fun invalid(vararg errors: Pair<String, String>) = json(
    """{"status":422,"code":"validation_failed","detail":"Hay que corregir algo.","errors":{""" +
        errors.joinToString(",") { (path, text) -> """"$path":["$text"]""" } + "}}",
    422
)

fun problem(status: Int, code: String, detail: String) =
    json("""{"type":"about:blank","title":"Error","status":$status,"code":"$code","detail":"$detail"}""", status)

/** Las dos primeras son postres y las demás, carnes. La última es la que hace menos que se añadió. */
fun recipe(number: Int, favorite: Boolean = false) = RecipeSummary(
    id = "recipe-$number",
    title = "Receta $number",
    category = if (number <= 2) Category("c1", "Postres", "postres", "dessert") else Category("c2", "Carnes", "carnes", "meat"),
    prepMinutes = 30,
    cookMinutes = 60,
    servings = 4,
    averageRating = 4.5,
    personal = Personal(favorite),
    createdAt = "2026-12-01T10:00:0$number.000000Z"
)

/** Lo que contesta la API al sincronizar: esas recetas, enteras. */
fun changes(recipes: List<Recipe>, deleted: List<String> = emptyList(), cursor: String = "uno", more: Boolean = false): MockResponse {
    val ids = deleted.joinToString(",") { "\"$it\"" }
    return json(
        """{"data":{"recipes":[${recipes.joinToString(",", transform = ::jsonOf)}],"deleted":[$ids],"cursor":"$cursor","has_more":$more}}"""
    )
}

fun changes(numbers: Iterable<Int>) = changes(numbers.map { whole(it) })

/** Lo que contesta la API al marcar una favorita: el resumen de la receta. */
fun favoriteAnswer(number: Int, favorite: Boolean) = json(AppJson.encodeToString(Envelope(recipe(number, favorite))))

/** Lo que contesta al apuntar que se ha cocinado hoy, o que no. */
fun cookedAnswer(cooked: Boolean) = recipe(1).run {
    val personal = if (cooked) personal.copy(lastCookedOn = LocalDate.now().toString(), timesCooked = 1) else personal
    json(AppJson.encodeToString(Envelope(copy(personal = personal))))
}

fun photo(id: String, alt: String? = null) =
    Photo(id, alt, 1600, 1200, PhotoUrls("http://localhost/$id-s.webp", "http://localhost/$id-m.webp", "http://localhost/$id-l.webp"))

/** La receta entera. */
fun whole(number: Int, version: Int = 1, photos: List<Photo> = emptyList(), canEdit: Boolean = true, author: Author? = null) = Recipe(
    recipe(number),
    RecipeDetail(
        version,
        listOf(
            IngredientLine("i1", "Para la masa", "200 g de harina", 200.0, MeasureUnit("gramo", "gramo", "gramos", "g", 1.0)),
            IngredientLine("i2", null, "3 huevos", 3.0),
            IngredientLine("i3", null, "1 cebolla grande", 1.0)
        ),
        listOf(Step("s1", "Mezclar todo."), Step("s2", "Hornear media hora.")),
        listOf(Tag("Horno")),
        photos,
        canEdit = canEdit,
        author = author
    )
)

/** La API lo manda todo junto. */
fun jsonOf(recipe: Recipe): String {
    val summary = AppJson.encodeToJsonElement(RecipeSummary.serializer(), recipe.summary).jsonObject
    val detail = AppJson.encodeToJsonElement(RecipeDetail.serializer(), recipe.detail).jsonObject
    return JsonObject(summary + detail).toString()
}

fun recipeAnswer(recipe: Recipe, status: Int = 200) = json("""{"data":${jsonOf(recipe)}}""", status)

fun recipeAnswer(number: Int, version: Int = 1, status: Int = 200, photos: List<Photo> = emptyList()) =
    recipeAnswer(whole(number, version, photos), status)

const val ME = """{"data":{"id":"u1","name":"Ana","email":"ana@example.com"}}"""
