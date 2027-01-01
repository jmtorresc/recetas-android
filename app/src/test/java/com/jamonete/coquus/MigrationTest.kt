package com.jamonete.coquus

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.data.CacheDatabase
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Actualizar la aplicación no puede perder lo que solo está en el dispositivo. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Una base como la dejaba la versión [version], según su esquema. */
    private fun create(name: String, version: Int, fill: (SQLiteDatabase) -> Unit) {
        val file = File("schemas/${CacheDatabase::class.java.name}/$version.json")
        val schema = AppJson.parseToJsonElement(file.readText()).jsonObject.getValue("database").jsonObject
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            for (entity in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                val table = entity.getValue("tableName").jsonPrimitive.content
                val indices = entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
                for (part in listOf(entity) + indices) {
                    db.execSQL(part.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.version = version
            fill(db)
        }
    }

    @Test
    fun `al actualizar desde la 0·4·0 siguen los borradores y se vuelven a pedir las recetas`() = runBlocking {
        create("antigua.db", 1) {
            it.execSQL("INSERT INTO recipes VALUES ('a', '{}', NULL, NULL)")
            it.execSQL("INSERT INTO documents VALUES ('draft.new', '{\"id\":\"x\"}', NULL)")
        }
        val database = CacheDatabase.open(context, "antigua.db")
        // Al abrirla, Room comprueba que las tablas son las que espera
        assertEquals("{\"id\":\"x\"}", database.dao().document("draft.new")?.data)
        assertNull(database.dao().recipe("a"))
        database.close()
    }

    @Test
    fun `al actualizar desde la 0·6·0 siguen las recetas y los cambios, y se sabe qué etiquetas lleva cada una`() = runBlocking {
        create("con-copia.db", 2) {
            val detail = """{"version":1,"ingredients":[],"steps":[],"tags":[{"name":"Rápida"},{"name":"Horno"}]}"""
            it.execSQL("INSERT INTO recipes VALUES ('a', '{}', ?, 'a', '', NULL, 0, 0, NULL, '', 0)", arrayOf(detail))
            it.execSQL("INSERT INTO recipes VALUES ('b', '{}', 'otra cosa', 'b', '', NULL, 0, 0, NULL, '', 0)")
            it.execSQL("INSERT INTO changes VALUES (1, 'u1', 'a', 'content', '{}', 0, NULL)")
        }
        val database = CacheDatabase.open(context, "con-copia.db")
        assertEquals("Rápida\nHorno", database.dao().recipe("a")?.tags)
        assertEquals("", database.dao().recipe("b")?.tags)
        assertEquals(1, database.dao().changes("u1").size)
        database.close()
    }
}
