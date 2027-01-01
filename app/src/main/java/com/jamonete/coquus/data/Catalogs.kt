package com.jamonete.coquus.data

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.CategoryBody
import com.jamonete.coquus.core.Ingredient
import com.jamonete.coquus.core.MeasureUnit
import com.jamonete.coquus.core.Source
import com.jamonete.coquus.core.SourceBody
import com.jamonete.coquus.core.Tag
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer

/** Un catálogo entero, en la copia local. [all] es null si no se ha pedido nunca. */
class Catalog<T>(private val name: String, private val item: KSerializer<T>, private val api: Api, private val cache: CacheDao) {
    private val items = ListSerializer(item)
    private val mutex = Mutex()

    val all: Flow<List<T>?> = cache.watchDocument(name).map { row -> row?.let(::read) }.distinctUntilChanged()

    /** Lo que se tiene ahora. */
    suspend fun known(): List<T> = cache.document(name)?.let(::read).orEmpty()

    suspend fun refresh() = mutex.withLock {
        val fresh = api.catalog(name, item, cache.document(name)?.etag) ?: return@withLock
        save(fresh.value, fresh.etag)
    }

    /** Lo que se acaba de crear, sin esperar a pedirlo todo otra vez. */
    suspend fun add(created: T) = change { it + created }

    /** Deja la copia como ha quedado en el servidor. */
    suspend fun change(edit: (List<T>) -> List<T>) = mutex.withLock {
        // Sin huella: la próxima vez se pide entero
        save(edit(known()), etag = null)
    }

    private suspend fun save(all: List<T>, etag: String?) = cache.saveDocument(DocumentRow(name, AppJson.encodeToString(items, all), etag))

    private fun read(row: DocumentRow): List<T>? = runCatching { AppJson.decodeFromString(items, row.data) }.getOrNull()
}

/** Lo que casi no cambia y sirve para clasificar y escribir las recetas. */
class Catalogs(private val api: Api, private val cache: CacheDao) {
    val categories = catalog("categories", Category.serializer())
    val sources = catalog("sources", Source.serializer())
    val tags = catalog("tags", Tag.serializer())
    val units = catalog("units", MeasureUnit.serializer())
    val ingredients = catalog("ingredients", Ingredient.serializer())

    suspend fun refresh() = coroutineScope {
        listOf(categories, sources, tags, units, ingredients).map { async { it.refresh() } }.awaitAll()
    }

    suspend fun addIngredient(name: String): Ingredient = api.addIngredient(name).also { ingredients.add(it) }

    suspend fun addSource(body: SourceBody): Source = api.addSource(body).also { sources.add(it) }

    // --- Organizar: solo lo puede hacer quien administra, y con conexión ---

    /** Una categoría nueva va detrás de las demás. */
    suspend fun addCategory(name: String, icon: String?): Category {
        val last = categories.known().maxOfOrNull { it.position } ?: 0
        return api.addCategory(CategoryBody(name, icon, last + 1)).also { categories.add(it) }
    }

    suspend fun updateCategory(id: String, name: String, icon: String?) = replace(api.updateCategory(id, CategoryBody(name, icon)))

    /** Pone las categorías en ese orden. Solo se envían las que cambian de número. */
    suspend fun sortCategories(ids: List<String>) {
        val known = categories.known().associateBy { it.id }
        ids.mapNotNull(known::get).forEachIndexed { index, category ->
            if (category.position != index + 1) replace(api.moveCategory(category.id, index + 1))
        }
    }

    private suspend fun replace(category: Category) = categories.change { all -> all.map { if (it.id == category.id) category else it } }

    suspend fun deleteCategory(id: String) {
        delete("categories", id)
        categories.change { all -> all.filter { it.id != id } }
    }

    suspend fun addTag(name: String): Tag = api.addTag(name).also { tags.add(it) }

    suspend fun renameTag(id: String, name: String) {
        val renamed = api.renameTag(id, name)
        tags.change { all -> all.map { if (it.id == id) renamed else it } }
    }

    suspend fun deleteTag(id: String) {
        delete("tags", id)
        tags.change { all -> all.filter { it.id != id } }
    }

    private suspend fun delete(catalog: String, id: String) {
        try {
            api.deleteEntry(catalog, id)
        } catch (e: ApiException) {
            // Si ya la había borrado otra persona, está hecho
            if (!e.isGone) throw e
        }
    }

    private fun <T> catalog(name: String, item: KSerializer<T>) = Catalog(name, item, api, cache)
}
