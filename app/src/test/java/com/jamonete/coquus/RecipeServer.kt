package com.jamonete.coquus

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Change
import com.jamonete.coquus.core.Edition
import com.jamonete.coquus.core.Entries
import com.jamonete.coquus.core.FavoriteChange
import com.jamonete.coquus.core.ImagesBody
import com.jamonete.coquus.core.MeasureUnit
import com.jamonete.coquus.core.NotesChange
import com.jamonete.coquus.core.RatingChange
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.RecipeBody
import com.jamonete.coquus.core.Written
import com.jamonete.coquus.core.applyTo
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect

/** Una API de mentira que se acuerda de lo que se le manda, con sus versiones y sus conflictos. */
class RecipeServer : Dispatcher() {
    val web = MockWebServer().also { it.dispatcher = this }
    val recipes = linkedMapOf<String, Recipe>()
    private val deleted = linkedMapOf<String, Recipe>()

    /** Los días que se ha cocinado cada una. */
    val cooked = mutableMapOf<String, MutableSet<String>>()

    /** Lo que ha cambiado, en su orden: el cursor es por dónde se va. */
    private val log = mutableListOf<String>()
    val requests = CopyOnWriteArrayList<String>()
    val bodies = CopyOnWriteArrayList<String>()

    /** No se puede llegar. */
    @Volatile
    var isDown = false

    /** Hace lo que se le pide, pero la respuesta no llega. */
    @Volatile
    var losesAnswers = false

    /** Lo que contesta en lugar de lo habitual. */
    @Volatile
    var instead: (RecordedRequest) -> MockResponse? = { null }

    val writes get() = requests.filterNot { it.startsWith("GET") }

    /** Alguien guarda una receta desde otro sitio. */
    fun put(recipe: Recipe) = synchronized(this) {
        recipes[recipe.summary.id] = recipe
        log += recipe.summary.id
    }

    fun remove(id: String) = synchronized(this) {
        recipes.remove(id)?.let { deleted[id] = it }
        log += id
    }

    override fun dispatch(request: RecordedRequest): MockResponse = synchronized(this) {
        val gone = MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
        if (isDown) return gone
        requests += "${request.method} ${request.url.encodedPath.removePrefix("/api/v1/")}"
        bodies += request.body?.utf8().orEmpty()
        val answer = instead(request) ?: answer(request)
        if (losesAnswers) gone else answer
    }

    private fun answer(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath.removePrefix("/api/v1/").split('/')
        val body = request.body?.utf8().orEmpty()
        val id = path.getOrNull(1).orEmpty()
        val missing = problem(404, "not_found", "No existe.")
        return when ("${request.method} ${path[0]}${path.getOrNull(2)?.let { "/$it" }.orEmpty()}") {
            "GET me" -> json(ME)

            "GET sync" -> sync(request.url.queryParameter("cursor")?.toInt() ?: 0)

            "GET units" -> json("""{"data":[${AppJson.encodeToString(CUP)}]}""")

            "GET recipes" -> recipes[id]?.let { recipeAnswer(it) } ?: missing

            "GET recipes/pdf" -> if (id in
                recipes
            ) {
                MockResponse.Builder().addHeader(
                    "Content-Type",
                    "application/pdf"
                ).body("%PDF-1.7 ${request.url.queryParameter("factor")}").build()
            } else {
                missing
            }

            "POST ingredients" -> json(
                """{"data":{"servings":null,"notes":[],"ingredients":[{"section":null,"text":"x","quantity":2,"unit_id":"u","ingredient_id":null}]}}"""
            )

            "POST recipes" -> {
                val new = AppJson.decodeFromString<RecipeBody>(body)
                val newId = checkNotNull(new.id)
                if (newId in recipes) return problem(409, "conflict", "Ya existe.")
                recipeAnswer(save(newId, new, null), 201)
            }

            "PATCH recipes/personal" -> {
                val recipe = recipes[id] ?: return missing
                val (field, value) = AppJson.parseToJsonElement(body).jsonObject.entries.single()
                val change = when (field) {
                    "is_favorite" -> FavoriteChange(value.jsonPrimitive.boolean)
                    "rating" -> RatingChange(value.jsonPrimitive.intOrNull)
                    "notes" -> NotesChange(value.jsonPrimitive.contentOrNull)
                    else -> error("No se puede apuntar «$field»")
                }
                put(checkNotNull(change.applyTo(recipe, id, Entries())))
                recipeAnswer(recipes.getValue(id))
            }

            "POST recipes/cooked" -> cook(id) { it += AppJson.parseToJsonElement(body).jsonObject.getValue("date").jsonPrimitive.content }

            "DELETE recipes/cooked" -> cook(id) { it -= path[3] }

            "PATCH recipes" -> {
                val recipe = recipes[id] ?: return missing
                val fields = AppJson.parseToJsonElement(body).jsonObject
                if (fields["version"]?.jsonPrimitive?.content != "${recipe.detail.version}") return problem(409, "conflict", "Ha cambiado.")
                if ("title" !in fields) {
                    val images = AppJson.decodeFromString<ImagesBody>(body).images.map { photo(it.id, it.alt) }
                    put(recipe.copy(detail = recipe.detail.copy(images = images, version = recipe.detail.version + 1)))
                    return recipeAnswer(recipes.getValue(id))
                }
                recipeAnswer(save(id, AppJson.decodeFromString(body), recipe))
            }

            "DELETE recipes" -> if (id in recipes) MockResponse(204).also { remove(id) } else missing

            "POST recipes/restore" -> deleted[id]?.let {
                put(it)
                recipeAnswer(it)
            } ?: missing

            else -> if (request.method == "GET") json("""{"data":[]}""") else missing
        }
    }

    private fun cook(id: String, change: (MutableSet<String>) -> Unit): MockResponse {
        val recipe = recipes[id] ?: return problem(404, "not_found", "No existe.")
        val days = cooked.getOrPut(id) { sortedSetOf() }.also(change)
        val personal = recipe.summary.personal.copy(lastCookedOn = days.maxOrNull(), timesCooked = days.size)
        put(recipe.copy(summary = recipe.summary.copy(personal = personal)))
        return recipeAnswer(recipes.getValue(id))
    }

    private fun save(id: String, body: RecipeBody, before: Recipe?): Recipe {
        val change: Change = Edition(Written(body).withIds())
        val saved = checkNotNull(change.applyTo(before, id, Entries(units = listOf(CUP))))
        val next = saved.copy(detail = saved.detail.copy(version = (before?.detail?.version ?: 0) + 1, canEdit = true))
        put(next)
        return next
    }

    /** De dos en dos. */
    private fun sync(from: Int): MockResponse {
        val part = log.drop(from).take(2)
        val ids = part.distinct()
        val more = from + part.size < log.size
        return changes(ids.mapNotNull(recipes::get), ids.filter { it !in recipes }, "${from + part.size}", more)
    }

    private companion object {
        val CUP = MeasureUnit("u", "taza", "tazas", null, 250.0)
    }
}
