package com.jamonete.coquus

import com.jamonete.coquus.core.Account
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.CategoryBody
import com.jamonete.coquus.core.ImagesBody
import com.jamonete.coquus.core.Ingredient
import com.jamonete.coquus.core.IngredientList
import com.jamonete.coquus.core.MAX_NOTES
import com.jamonete.coquus.core.MAX_RATING
import com.jamonete.coquus.core.MeasureUnit
import com.jamonete.coquus.core.Problem
import com.jamonete.coquus.core.RecipeBody
import com.jamonete.coquus.core.RecipeChanges
import com.jamonete.coquus.core.RecipeDetail
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.ServerConfig
import com.jamonete.coquus.core.Source
import com.jamonete.coquus.core.SourceBody
import com.jamonete.coquus.core.Tag
import java.io.File
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Los modelos, contra el contrato de la API (Api/openapi/v1.json): si allí cambia algo que se usa aquí, falla. */
@OptIn(ExperimentalSerializationApi::class)
class ContractTest {
    private val contract = Json.parseToJsonElement(File(System.getProperty("recetas.contract")!!).readText()).jsonObject
    private val schemas = contract.getValue("components").jsonObject.getValue("schemas").jsonObject

    @Test
    fun `los modelos encajan con las respuestas`() {
        check(RecipeChanges.serializer(RecipeSummary.serializer()).descriptor, data("/sync"), "RecipeChanges")
        check(RecipeChanges.serializer(RecipeDetail.serializer()).descriptor, data("/sync"), "RecipeChanges")
        check(RecipeSummary.serializer().descriptor, data("/recipes/{recipe}"), "Recipe")
        check(RecipeDetail.serializer().descriptor, data("/recipes/{recipe}"), "Recipe")
        for ((path, method) in listOf("/recipes" to "post", "/recipes/{recipe}" to "patch", "/recipes/{recipe}/restore" to "post")) {
            check(RecipeSummary.serializer().descriptor, data(path, method), "$method $path")
            check(RecipeDetail.serializer().descriptor, data(path, method), "$method $path")
        }
        for ((path, method) in listOf("personal" to "patch", "cooked" to "post", "cooked/{date}" to "delete")) {
            check(RecipeSummary.serializer().descriptor, data("/recipes/{recipe}/$path", method), "$method $path")
        }
        for ((name, item) in mapOf(
            "categories" to Category.serializer(),
            "sources" to Source.serializer(),
            "tags" to Tag.serializer(),
            "units" to MeasureUnit.serializer(),
            "ingredients" to Ingredient.serializer()
        )) {
            check(item.descriptor, data("/$name").getValue("items").jsonObject, name)
        }
        for ((path, method) in listOf("/categories" to "post", "/categories/{category}" to "patch")) {
            check(Category.serializer().descriptor, data(path, method), "$method $path")
        }
        for ((path, method) in listOf("/tags" to "post", "/tags/{tag}" to "patch")) {
            check(Tag.serializer().descriptor, data(path, method), "$method $path")
        }
        check(Source.serializer().descriptor, data("/sources", "post"), "Source")
        check(Ingredient.serializer().descriptor, data("/ingredients", "post"), "Ingredient")
        check(IngredientList.serializer().descriptor, data("/ingredients/parse", "post"), "IngredientList")
        check(Account.serializer().descriptor, data("/me"), "Account")
        check(ServerConfig.serializer().descriptor, data("/config"), "ServerConfig")
        check(Problem.serializer().descriptor, schemas.getValue("Problem").jsonObject, "Problem")
    }

    @Test
    fun `los cambios se piden desde donde se quedó`() {
        val known = operation("/sync", "get").getValue("parameters").jsonArray.map {
            it.jsonObject.getValue("name").jsonPrimitive.content
        }
        assertTrue("cursor" in known)
    }

    @Test
    fun `lo que se manda encaja`() {
        val personal = sent("/recipes/{recipe}/personal", "patch").properties().mapValues { it.value.jsonObject }
        assertTrue("boolean" in types(personal.getValue("is_favorite")))
        assertTrue(types(personal.getValue("rating")).containsAll(listOf("integer", "null")))
        assertTrue(types(personal.getValue("notes")).containsAll(listOf("string", "null")))
        assertEquals(MAX_RATING to MAX_NOTES, limit(personal, "rating", "maximum") to limit(personal, "notes", "maxLength"))
        assertTrue("string" in types(sent("/recipes/{recipe}/cooked", "post").properties().getValue("date").jsonObject))
        assertTrue("string" in types(sent("/ingredients/parse", "post").properties().getValue("text").jsonObject))
        assertTrue("string" in types(sent("/ingredients", "post").properties().getValue("name").jsonObject))
        // «version» solo va al cambiarla y «id», al crearla
        checkSent(RecipeBody.serializer().descriptor, sent("/recipes", "post"), "crear", except = "version")
        checkSent(RecipeBody.serializer().descriptor, sent("/recipes/{recipe}", "patch"), "cambiar", except = "id")
        checkSent(ImagesBody.serializer().descriptor, sent("/recipes/{recipe}", "patch"), "fotos")
        checkSent(SourceBody.serializer().descriptor, sent("/sources", "post"), "fuente")
        checkSent(CategoryBody.serializer().descriptor, sent("/categories", "post"), "categoría")
        checkSent(CategoryBody.serializer().descriptor, sent("/categories/{category}", "patch"), "cambiar una categoría")
        for ((path, method) in listOf("/tags" to "post", "/tags/{tag}" to "patch")) {
            assertTrue("string" in types(sent(path, method).properties().getValue("name").jsonObject))
        }
        operation("/categories/{category}", "delete")
        operation("/tags/{tag}", "delete")
        val upload = sent("/images", "post", "multipart/form-data").properties()
        assertEquals(emptySet<String>(), setOf("id", "file") - upload.keys)
        operation("/recipes/{recipe}", "delete")
        operation("/me/devices/current", "delete")
    }

    private fun limit(fields: Map<String, JsonObject>, name: String, limit: String) =
        fields.getValue(name).getValue(limit).jsonPrimitive.int

    private fun sent(path: String, method: String, type: String = "application/json"): JsonObject = resolve(
        listOf("requestBody", "content", type, "schema").fold(operation(path, method)) { at, key ->
            at.getValue(key).jsonObject
        }
    )

    /** Lo que se manda existe y, si puede ir en blanco, la API lo admite. Lo que aquí es opcional no se manda en blanco. */
    private fun checkSent(model: SerialDescriptor, schema: JsonObject, where: String, except: String? = null) {
        val properties = schema.properties()
        val names = (0 until model.elementsCount).map(model::getElementName)
        val required = schema["required"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }
        assertEquals("$where: falta algo obligatorio", emptySet<String>(), required.toSet() - names.toSet())
        repeat(model.elementsCount) { index ->
            val at = "$where.${names[index]}"
            if (names[index] == except) return@repeat
            val property = checkNotNull(properties[names[index]]) { "$at no está en el contrato" }.jsonObject
            val field = model.getElementDescriptor(index)
            assertTrue("$at no puede ser null", !field.isNullable || model.isElementOptional(index) || "null" in types(property))
            val target = resolve(property)
            assertTrue("$at es ${types(target)}", typeOf(field, at) in types(target))
            if (field.kind == StructureKind.LIST && field.getElementDescriptor(0).kind == StructureKind.CLASS) {
                checkSent(field.getElementDescriptor(0), resolve(target.getValue("items").jsonObject), at)
            }
        }
    }

    private fun typeOf(field: SerialDescriptor, at: String) = when (field.kind) {
        PrimitiveKind.STRING -> "string"
        PrimitiveKind.INT, PrimitiveKind.LONG -> "integer"
        PrimitiveKind.DOUBLE -> "number"
        PrimitiveKind.BOOLEAN -> "boolean"
        StructureKind.LIST -> "array"
        StructureKind.CLASS, StructureKind.MAP -> "object"
        else -> error("$at no se comprueba")
    }

    private fun operation(path: String, method: String): JsonObject {
        val paths = contract.getValue("paths").jsonObject
        // Da igual cómo se llame el parámetro
        val found = paths.keys.find { it.replace(PARAMETER, "{}") == path.replace(PARAMETER, "{}") }
        return checkNotNull(paths[found]?.jsonObject?.get(method)) { "No existe $method $path" }.jsonObject
    }

    /** Lo que contesta cuando va bien: 200 o, al crear algo, 201. */
    private fun answer(path: String, method: String = "get"): JsonObject {
        val responses = operation(path, method).getValue("responses").jsonObject
        val success = responses.getValue(if ("201" in responses) "201" else "200").jsonObject
        return listOf("content", "application/json", "schema").fold(success) { at, key -> at.getValue(key).jsonObject }
    }

    private fun data(path: String, method: String = "get"): JsonObject =
        resolve(answer(path, method).properties().getValue("data").jsonObject)

    private fun JsonObject.properties() = getValue("properties").jsonObject

    /** El esquema al que apunta una referencia; de «esto o null», esto. */
    private fun resolve(schema: JsonObject): JsonObject {
        schema["\$ref"]?.let { return resolve(schemas.getValue(it.jsonPrimitive.content.substringAfterLast('/')).jsonObject) }
        val options = (schema["anyOf"] ?: schema["oneOf"] ?: schema["allOf"])?.jsonArray?.map { it.jsonObject } ?: return schema
        return resolve(options.first { "null" !in types(it) })
    }

    private fun types(schema: JsonObject): Set<String> {
        val own = when (val type = schema["type"]) {
            null -> emptySet()
            is JsonArray -> type.map { it.jsonPrimitive.content }.toSet()
            else -> setOf(type.jsonPrimitive.content)
        }
        return own + (schema["anyOf"] ?: schema["oneOf"])?.jsonArray.orEmpty().flatMap { types(it.jsonObject) }
    }

    private fun check(model: SerialDescriptor, schema: JsonObject, where: String) {
        val properties = resolve(schema).properties()
        val required = resolve(schema)["required"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }
        repeat(model.elementsCount) { index ->
            val name = model.getElementName(index)
            val field = model.getElementDescriptor(index)
            val at = "$where.$name"
            val property = checkNotNull(properties[name]) { "$at no está en el contrato" }.jsonObject
            assertTrue("$at puede faltar", name in required || model.isElementOptional(index))
            assertTrue("$at puede ser null", "null" !in types(property) || field.isNullable)

            val target = resolve(property)
            val expected = typeOf(field, at)
            assertTrue("$at es ${types(target)}, no $expected", expected in types(target))
            if (field.kind == StructureKind.CLASS) check(field, target, at)
            if (field.kind == StructureKind.LIST && field.getElementDescriptor(0).kind == StructureKind.CLASS) {
                check(field.getElementDescriptor(0), target.getValue("items").jsonObject, at)
            }
        }
    }

    private companion object {
        val PARAMETER = Regex("\\{\\w+\\}")
    }
}
