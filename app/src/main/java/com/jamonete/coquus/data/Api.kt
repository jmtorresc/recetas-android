package com.jamonete.coquus.data

import com.jamonete.coquus.core.Account
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.CategoryBody
import com.jamonete.coquus.core.CookedChange
import com.jamonete.coquus.core.Envelope
import com.jamonete.coquus.core.FavoriteChange
import com.jamonete.coquus.core.ImagesBody
import com.jamonete.coquus.core.Ingredient
import com.jamonete.coquus.core.IngredientList
import com.jamonete.coquus.core.NotesChange
import com.jamonete.coquus.core.PersonalChange
import com.jamonete.coquus.core.RatingChange
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.RecipeBody
import com.jamonete.coquus.core.RecipeChanges
import com.jamonete.coquus.core.RecipeDetail
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.ReportBody
import com.jamonete.coquus.core.ServerConfig
import com.jamonete.coquus.core.Source
import com.jamonete.coquus.core.SourceBody
import com.jamonete.coquus.core.Tag
import java.io.File
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source

/** Lo que trae una lectura y su huella, para preguntar después si ha cambiado. */
class Fresh<T>(val value: T, val etag: String?)

/**
 * Cliente de la API v1 (Api/openapi/v1.json, docs/api.md). Los catálogos se piden con la huella de la
 * copia que ya se tiene: null es que no han cambiado.
 */
class Api(private val http: OkHttpClient, server: String, private val session: Session, private val language: () -> String) {
    private val root = "$server/api/v1/".toHttpUrl()

    /** Lo único que se puede pedir sin sesión. */
    suspend fun config(): ServerConfig = http.fetch(request("GET", listOf("config")).build()).parse<Envelope<ServerConfig>>().data

    /** Las recetas que han cambiado desde [cursor] o, sin él, todas. Pueden venir en varias veces. */
    suspend fun changes(cursor: String?): RecipeChanges<Recipe> {
        val answer = send("GET", listOf("sync"), cursor?.let { mapOf("cursor" to it) }.orEmpty())
        val summaries = answer.parse<Envelope<RecipeChanges<RecipeSummary>>>().data
        val details = answer.parse<Envelope<RecipeChanges<RecipeDetail>>>().data
        return RecipeChanges(summaries.recipes.zip(details.recipes, ::Recipe), summaries.deleted, summaries.cursor, summaries.hasMore)
    }

    suspend fun recipe(id: String): Recipe = send("GET", listOf("recipes", id)).recipe()

    suspend fun createRecipe(body: RecipeBody): Recipe = send("POST", listOf("recipes"), body = json(body)).recipe()

    suspend fun updateRecipe(id: String, body: RecipeBody): Recipe = send("PATCH", listOf("recipes", id), body = json(body)).recipe()

    suspend fun setImages(recipeId: String, body: ImagesBody): Recipe =
        send("PATCH", listOf("recipes", recipeId), body = json(body)).recipe()

    /** Sube una foto, en JPEG, con el [id] que tendrá. [onProgress] recibe, de 0 a 1, lo que se ha enviado. */
    suspend fun uploadImage(id: String, file: File, onProgress: (Float) -> Unit) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("id", id)
            .addFormDataPart("file", "$id.jpg", FileBody(file, onProgress))
            .build()
        send("POST", listOf("images"), body = body)
    }

    suspend fun deleteRecipe(id: String) {
        send("DELETE", listOf("recipes", id))
    }

    suspend fun restoreRecipe(id: String): Recipe = send("POST", listOf("recipes", id, "restore"), body = EMPTY).recipe()

    /** Una receta es su resumen y su detalle en el mismo objeto. */
    private suspend fun Answer.recipe() = Recipe(parse<Envelope<RecipeSummary>>().data, parse<Envelope<RecipeDetail>>().data)

    /** Lo que se entiende de unos ingredientes escritos a mano. No guarda nada. */
    suspend fun parseIngredients(text: String): IngredientList =
        send("POST", listOf("ingredients", "parse"), body = json(mapOf("text" to text))).parse<Envelope<IngredientList>>().data

    suspend fun addIngredient(name: String): Ingredient =
        send("POST", listOf("ingredients"), body = json(mapOf("name" to name))).parse<Envelope<Ingredient>>().data

    suspend fun addSource(body: SourceBody): Source = send("POST", listOf("sources"), body = json(body)).parse<Envelope<Source>>().data

    suspend fun addCategory(body: CategoryBody): Category =
        send("POST", listOf("categories"), body = json(body)).parse<Envelope<Category>>().data

    suspend fun updateCategory(id: String, body: CategoryBody): Category =
        send("PATCH", listOf("categories", id), body = json(body)).parse<Envelope<Category>>().data

    suspend fun moveCategory(id: String, position: Int): Category =
        send("PATCH", listOf("categories", id), body = json(mapOf("position" to position))).parse<Envelope<Category>>().data

    suspend fun addTag(name: String): Tag = send("POST", listOf("tags"), body = json(mapOf("name" to name))).parse<Envelope<Tag>>().data

    suspend fun renameTag(id: String, name: String): Tag =
        send("PATCH", listOf("tags", id), body = json(mapOf("name" to name))).parse<Envelope<Tag>>().data

    /** Borra algo de un catálogo: de `categories` o de `tags`. */
    suspend fun deleteEntry(catalog: String, id: String) {
        send("DELETE", listOf(catalog, id))
    }

    /** Un catálogo entero: `categories`, `units`… Son pequeños y no van por páginas. */
    suspend fun <T> catalog(name: String, item: KSerializer<T>, etag: String?): Fresh<List<T>>? {
        val answer = send("GET", listOf(name), etag = etag)
        if (answer.status == 304) return null
        return Fresh(answer.parse(Envelope.serializer(ListSerializer(item))).data, answer.etag)
    }

    suspend fun account(): Account = send("GET", listOf("me")).parse<Envelope<Account>>().data

    /** De quién es una sesión que todavía no se ha abierto aquí. */
    suspend fun accountOf(session: StoredSession): Account {
        val request = request("GET", listOf("me")).header("Authorization", "Bearer ${session.tokens.access}")
        return http.fetch(request.build()).parse<Envelope<Account>>().data
    }

    /** Apunta algo de la cuenta en una receta. Devuelve su resumen como ha quedado. */
    suspend fun annotate(recipeId: String, change: PersonalChange): RecipeSummary {
        val recipe = listOf("recipes", recipeId)
        val answer = when (change) {
            is FavoriteChange -> send("PATCH", recipe + "personal", body = json(mapOf("is_favorite" to change.on)))
            is RatingChange -> send("PATCH", recipe + "personal", body = json(mapOf("rating" to change.stars)))
            is NotesChange -> send("PATCH", recipe + "personal", body = json(mapOf("notes" to change.text)))
            is CookedChange if change.cooked -> send("POST", recipe + "cooked", body = json(mapOf("date" to change.day)))
            is CookedChange -> send("DELETE", recipe + "cooked" + change.day)
        }
        return answer.parse<Envelope<RecipeSummary>>().data
    }

    suspend fun report(recipeId: String, body: ReportBody) {
        send("POST", listOf("recipes", recipeId, "reports"), body = json(body))
    }

    /** Deja en [into] la ficha de la receta en PDF, con las cantidades por [factor]. La compone el servidor. */
    suspend fun sheet(recipeId: String, factor: Double, into: File) {
        val params = if (factor == 1.0) emptyMap() else mapOf("factor" to factor.toString())
        authorized(request("GET", listOf("recipes", recipeId, "pdf"), params)) { http.download(it, into) }
    }

    /** Cierra en el servidor la sesión de este dispositivo. */
    suspend fun signOut() {
        send("DELETE", listOf("me", "devices", "current"))
    }

    /** Con el token de la sesión. Si la API lo rechaza, una vez más con uno recién renovado. */
    private suspend fun send(
        method: String,
        path: List<String>,
        params: Map<String, String> = emptyMap(),
        body: RequestBody? = null,
        etag: String? = null
    ): Answer {
        val request = request(method, path, params, body)
        etag?.let { request.header("If-None-Match", it) }
        return authorized(request) { http.fetch(it) }
    }

    private suspend fun <T> authorized(request: Request.Builder, call: suspend (Request) -> T): T {
        val token = session.accessToken()
        try {
            return call(request.header("Authorization", "Bearer $token").build())
        } catch (e: ApiException.Http) {
            if (e.status != 401) throw e
        }
        val renewed = session.accessToken(rejected = token)
        try {
            return call(request.header("Authorization", "Bearer $renewed").build())
        } catch (e: ApiException.Http) {
            if (e.status != 401) throw e
            session.expire(renewed)
            throw ApiException.SignedOut()
        }
    }

    private fun request(
        method: String,
        path: List<String>,
        params: Map<String, String> = emptyMap(),
        body: RequestBody? = null
    ): Request.Builder = Request.Builder()
        .url(url(path, params))
        .method(method, body)
        .header("Accept", "application/json")
        .header("Accept-Language", language())

    /** Cada tramo se codifica: un identificador raro no puede llevar la petición a otra ruta. */
    private fun url(path: List<String>, params: Map<String, String>): HttpUrl = root.newBuilder().apply {
        path.forEach {
            require(it.isNotEmpty() && it != "." && it != "..") { "Ruta no válida" }
            addPathSegment(it)
        }
        params.forEach { (name, value) -> addQueryParameter(name, value) }
    }.build()

    companion object {
        private val JSON = "application/json".toMediaType()
        private val EMPTY = "".toRequestBody()

        /** Con los null: en lo que se envía, un campo en blanco no es lo mismo que uno que falta. */
        private inline fun <reified T> json(value: T) = Json.encodeToString(value).toRequestBody(JSON)
    }
}

private class FileBody(private val file: File, private val onProgress: (Float) -> Unit) : RequestBody() {
    override fun contentType() = "image/jpeg".toMediaType()

    override fun contentLength() = file.length()

    override fun writeTo(sink: BufferedSink) = file.source().use { source ->
        val total = contentLength()
        var sent = 0L
        while (true) {
            val read = source.read(sink.buffer, CHUNK)
            if (read == -1L) break
            sink.emitCompleteSegments()
            sent += read
            onProgress(sent.toFloat() / total)
        }
    }

    private companion object {
        const val CHUNK = 32 * 1024L
    }
}
