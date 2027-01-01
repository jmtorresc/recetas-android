package com.jamonete.coquus.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.RecipeDetail
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.fold
import com.jamonete.coquus.core.words
import kotlinx.coroutines.flow.Flow

/** Una receta entera, en dos partes, como JSON. Lo demás sale de ellas, para filtrar, ordenar y buscar. */
@Entity(tableName = "recipes")
data class RecipeRow(
    @PrimaryKey val id: String,
    val summary: String,
    val detail: String,
    /** Sin tildes ni mayúsculas, para ordenar. */
    val title: String,
    val createdAt: String,
    val average: Double?,
    val ratings: Int,
    val favorite: Boolean,
    val category: String?,
    /** Los nombres de sus etiquetas, uno por línea. */
    @ColumnInfo(defaultValue = "") val tags: String,
    val words: String,
    /** Al recibirlas todas de nuevo, las que aún no han llegado. */
    val stale: Boolean
) {
    constructor(recipe: Recipe) : this(
        id = recipe.summary.id,
        summary = AppJson.encodeToString(recipe.summary),
        detail = AppJson.encodeToString(recipe.detail),
        title = fold(recipe.summary.title),
        createdAt = recipe.summary.createdAt,
        average = recipe.summary.averageRating,
        ratings = recipe.summary.ratingsCount,
        favorite = recipe.summary.personal.isFavorite,
        category = recipe.summary.category?.slug,
        tags = recipe.detail.tagNames(),
        words = recipe.words(),
        stale = false
    )

    /** Lo que no se entienda (lo guardó otra versión) es como no tenerlo. */
    fun read(): Recipe? = decode<RecipeSummary>(summary)?.let { summary ->
        decode<RecipeDetail>(detail)?.let { Recipe(summary, it) }
    }
}

/** La parte de [RecipeRow] que hace falta en un listado. */
data class ListRow(
    val id: String,
    val summary: String,
    val title: String,
    val createdAt: String,
    val average: Double?,
    val ratings: Int,
    val tags: String,
    val words: String
)

private fun RecipeDetail.tagNames() = tags.joinToString("\n") { it.name }

data class CategoryCount(val category: String, val recipes: Int)

/**
 * Un cambio que el servidor todavía no tiene. [position] es el orden en que se mandan; [owner], de qué cuenta es:
 * lo de una no se manda nunca con la sesión de otra. [revision] sube cada vez que se sustituye: mientras se manda
 * uno, puede llegar otro de lo mismo. [trouble] es por qué no lo quiere el servidor, si hay que preguntar qué hacer.
 */
@Entity(tableName = "changes", indices = [Index("owner", "recipeId", "slot", unique = true)])
data class ChangeRow(
    @PrimaryKey(autoGenerate = true) val position: Long,
    val owner: String,
    val recipeId: String,
    val slot: String,
    val change: String,
    val revision: Int,
    val trouble: String?
)

/** Lo demás, por nombre: los catálogos, la cuenta, los borradores, lo que se está cocinando… */
@Entity(tableName = "documents")
data class DocumentRow(@PrimaryKey val name: String, val data: String, val etag: String?)

@Dao
abstract class CacheDao {
    // --- Las recetas ---

    @Query(
        """
        SELECT id, summary, title, createdAt, average, ratings, tags, words FROM recipes
        WHERE (:category IS NULL OR category = :category) AND (favorite OR NOT :favorite)
        """
    )
    abstract fun list(category: String?, favorite: Boolean): Flow<List<ListRow>>

    @Query("SELECT category, COUNT(*) AS recipes FROM recipes WHERE category IS NOT NULL GROUP BY category")
    abstract fun counts(): Flow<List<CategoryCount>>

    /** Las etiquetas de cada receta que tenga alguna, como en [RecipeRow.tags]. */
    @Query("SELECT tags FROM recipes WHERE tags != ''")
    abstract fun tags(): Flow<List<String>>

    @Query("SELECT * FROM recipes WHERE id = :id")
    abstract fun watchRecipe(id: String): Flow<RecipeRow?>

    @Query("SELECT * FROM recipes WHERE id = :id")
    abstract suspend fun recipe(id: String): RecipeRow?

    @Query("SELECT detail FROM recipes")
    abstract suspend fun details(): List<String>

    @Upsert
    abstract suspend fun saveRecipe(row: RecipeRow)

    @Query("DELETE FROM recipes WHERE id = :id")
    abstract suspend fun deleteRecipe(id: String)

    @Query("UPDATE recipes SET stale = 1")
    abstract suspend fun doubtAll()

    /** Las que no han vuelto a llegar ya no existen. Las que solo están escritas aquí no tenían que venir. */
    @Query("DELETE FROM recipes WHERE stale AND id NOT IN (SELECT recipeId FROM changes WHERE owner = :owner AND slot = 'content')")
    abstract suspend fun deleteDoubtful(owner: String)

    // --- Lo que falta por mandar ---

    @Query("SELECT * FROM changes ORDER BY position")
    abstract fun watchChanges(): Flow<List<ChangeRow>>

    @Query("SELECT * FROM changes WHERE owner = :owner ORDER BY position")
    abstract suspend fun changes(owner: String): List<ChangeRow>

    @Query("SELECT * FROM changes WHERE owner = :owner AND recipeId = :recipeId AND slot = :slot")
    abstract suspend fun change(owner: String, recipeId: String, slot: String): ChangeRow?

    @Query("SELECT * FROM changes WHERE position = :position")
    abstract suspend fun change(position: Long): ChangeRow?

    @Upsert
    abstract suspend fun saveChange(row: ChangeRow)

    @Query("DELETE FROM changes WHERE position = :position")
    abstract suspend fun deleteChange(position: Long)

    /** Devuelve cuántos ha quitado: ninguno si mientras tanto se ha sustituido. */
    @Query("DELETE FROM changes WHERE position = :position AND revision = :revision")
    abstract suspend fun deleteChange(position: Long, revision: Int): Int

    @Query("UPDATE changes SET trouble = :trouble WHERE position = :position AND revision = :revision")
    abstract suspend fun setTrouble(position: Long, revision: Int, trouble: String)

    @Query("DELETE FROM changes WHERE owner = :owner AND recipeId = :recipeId")
    abstract suspend fun deleteChanges(owner: String, recipeId: String)

    @Query("DELETE FROM changes WHERE owner = :owner")
    abstract suspend fun deleteChanges(owner: String)

    // --- Lo demás ---

    @Query("SELECT * FROM documents WHERE name = :name")
    abstract fun watchDocument(name: String): Flow<DocumentRow?>

    @Query("SELECT * FROM documents WHERE name = :name")
    abstract suspend fun document(name: String): DocumentRow?

    @Query("SELECT * FROM documents WHERE name LIKE :pattern")
    abstract suspend fun documents(pattern: String): List<DocumentRow>

    @Upsert
    abstract suspend fun saveDocument(row: DocumentRow)

    @Query("DELETE FROM documents WHERE name = :name")
    abstract suspend fun deleteDocument(name: String)

    @Query("DELETE FROM documents WHERE name LIKE '${Drafts.PREFIX}%'")
    abstract suspend fun deleteDrafts()

    /** La próxima vez se piden enteros, aunque no hayan cambiado. */
    @Query("UPDATE documents SET etag = NULL")
    abstract suspend fun forgetEtags()

    /**
     * Vacía la copia. [keepDrafts]: lo que alguien tiene a medio escribir no se puede volver a pedir. Lo que falta
     * por mandar tampoco, y se quita aparte ([deleteChanges]).
     */
    @Transaction
    open suspend fun clear(keepDrafts: Boolean = false) {
        clearRecipes()
        if (keepDrafts) clearAllButDrafts() else clearDocuments()
    }

    @Query("DELETE FROM recipes")
    protected abstract suspend fun clearRecipes()

    @Query("DELETE FROM documents")
    protected abstract suspend fun clearDocuments()

    @Query("DELETE FROM documents WHERE name NOT LIKE '${Drafts.PREFIX}%'")
    protected abstract suspend fun clearAllButDrafts()
}

/**
 * La copia de todas las recetas, de donde leen las pantallas con conexión y sin ella, y lo que falta por mandar.
 * Van juntas para que apuntar un cambio y verlo hecho sea todo uno.
 *
 * Hay cosas que no se pueden volver a pedir (los cambios y los borradores): si cambian las tablas hace falta una
 * migración que las conserve. Las recetas sí se pueden vaciar.
 */
@Database(entities = [RecipeRow::class, ChangeRow::class, DocumentRow::class], version = 3)
abstract class CacheDatabase : RoomDatabase() {
    abstract fun dao(): CacheDao

    companion object {
        fun open(context: Context, name: String = "cache.db"): CacheDatabase =
            Room.databaseBuilder(context, CacheDatabase::class.java, name).addMigrations(WHOLE_COPY, TAGS).build()

        /** Hasta la 0.4.0 solo se guardaba lo que se iba viendo, por páginas. */
        private val WHOLE_COPY = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("recipes", "entries", "pages")) db.execSQL("DROP TABLE `$table`")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recipes` (`id` TEXT NOT NULL, `summary` TEXT NOT NULL, `detail` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, `createdAt` TEXT NOT NULL, `average` REAL, `ratings` INTEGER NOT NULL, " +
                        "`favorite` INTEGER NOT NULL, `category` TEXT, `words` TEXT NOT NULL, `stale` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `changes` (`position` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `owner` TEXT NOT NULL, " +
                        "`recipeId` TEXT NOT NULL, `slot` TEXT NOT NULL, `change` TEXT NOT NULL, `revision` INTEGER NOT NULL, `trouble` TEXT)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_changes_owner_recipeId_slot` ON `changes` (`owner`, `recipeId`, `slot`)"
                )
            }
        }

        /** Hasta la 0.6.0 no se podían ver las recetas de una etiqueta. Salen de lo guardado, sin esperar a recibirlas otra vez. */
        private val TAGS = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `recipes` ADD COLUMN `tags` TEXT NOT NULL DEFAULT ''")
                db.query("SELECT id, detail FROM recipes").use { rows ->
                    while (rows.moveToNext()) {
                        val tags = decode<RecipeDetail>(rows.getString(1))?.tagNames().orEmpty()
                        if (tags.isNotEmpty()) db.execSQL("UPDATE recipes SET tags = ? WHERE id = ?", arrayOf(tags, rows.getString(0)))
                    }
                }
            }
        }
    }
}

/** Lo que no se entienda (lo guardó otra versión) es como no tenerlo: se vuelve a pedir. */
internal inline fun <reified T> decode(json: String): T? = runCatching { AppJson.decodeFromString<T>(json) }.getOrNull()
