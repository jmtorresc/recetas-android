package com.jamonete.coquus

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.Change
import com.jamonete.coquus.core.CookedChange
import com.jamonete.coquus.core.Creation
import com.jamonete.coquus.core.Edition
import com.jamonete.coquus.core.Entries
import com.jamonete.coquus.core.FavoriteChange
import com.jamonete.coquus.core.GroupRow
import com.jamonete.coquus.core.ImageBody
import com.jamonete.coquus.core.IngredientLine
import com.jamonete.coquus.core.LineRow
import com.jamonete.coquus.core.MeasureUnit
import com.jamonete.coquus.core.NotesChange
import com.jamonete.coquus.core.Personal
import com.jamonete.coquus.core.PersonalChange
import com.jamonete.coquus.core.RatingChange
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.RecipeForm
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.Removal
import com.jamonete.coquus.core.Source
import com.jamonete.coquus.core.StepRow
import com.jamonete.coquus.core.Tag
import com.jamonete.coquus.core.Written
import com.jamonete.coquus.core.applyTo
import com.jamonete.coquus.core.toRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Una receta escrita sin conexión, con una línea que la API aún no ha entendido. */
fun written(title: String, version: Int? = null): Written {
    val form = RecipeForm(
        title,
        ingredients = listOf(GroupRow("Masa"), LineRow("2 tazas de harina", read = "")),
        steps = listOf(StepRow("Hornear.")),
        tags = listOf("Horno", "De la abuela"),
        categoryId = "c"
    )
    return form.toRequest().run { Written(body.copy(version = version), unread) }.withIds()
}

/** Cómo deja una receta lo que se cambia aquí, con los casos del escritorio (Desktop/core/src/changes.rs). */
class ChangeTest {
    private val entries = Entries(
        categories = listOf(Category("c", "Pan", "pan", "other")),
        tags = listOf(Tag("horno")),
        units = listOf(MeasureUnit("u", "taza", "tazas"))
    )

    @Test
    fun `una receta nueva se puede leer antes de mandarla`() {
        val written = written("Pan")
        val line = written.body.ingredients.single().copy(unitId = "u", quantity = 2.0)
        val change = Creation(written.copy(body = written.body.copy(ingredients = listOf(line))))
        val (summary, detail) = change.applyTo(null, "n", entries)!!
        assertEquals(listOf("n", "Pan", "Pan"), listOf(summary.id, summary.title, summary.category?.name))
        assertEquals(listOf("horno", "De la abuela"), detail.tags.map { it.name })
        assertEquals("Masa" to "2 tazas de harina", detail.ingredients.single().run { section to text })
        assertEquals("taza", detail.ingredients.single().unit?.name)
        // Con sus identificadores definitivos
        assertTrue(detail.ingredients.single().id.length == 36 && detail.steps.single().id.length == 36)
        assertTrue(detail.canEdit)
        // La fecha se ordena con las de la API
        assertTrue(summary.createdAt, Regex("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{6}Z").matches(summary.createdAt))
    }

    @Test
    fun `cambiarla conserva lo que no se toca`() {
        val before = whole(1, version = 3, photos = listOf(photo("f1"), photo("f2"))).run {
            copy(summary = summary.copy(source = Source("s", "Eva", "person"), personal = summary.personal.copy(isFavorite = true)))
        }
        val written = written("Después", 3)
        val body = written.body.copy(sourceId = "s", images = listOf(ImageBody("f2", "Hecho")))
        val (summary, detail) = Edition(written.copy(body = body)).applyTo(before, "recipe-1", entries)!!
        assertEquals("Después" to 4.5, summary.title to summary.averageRating)
        assertTrue(summary.personal.isFavorite)
        assertEquals(3, detail.version)
        // La fuente ya no está en el catálogo que se tiene, pero la receta la llevaba
        assertEquals("Eva", summary.source?.name)
        assertEquals(listOf(photo("f2", "Hecho")), detail.images)
        assertEquals("f2", summary.cover?.id)
    }

    private fun RecipeSummary.after(change: PersonalChange) = change.applyTo(Recipe(this, whole(1).detail), id, entries)!!.summary

    @Test
    fun `valorar una receta mueve su media`() {
        fun RecipeSummary.shown() = Triple(averageRating, ratingsCount, personal.rating)
        val others = recipe(1).copy(averageRating = 4.5, ratingsCount = 2)
        val rated = others.after(RatingChange(3))
        assertEquals(Triple(4.0, 3, 3), rated.shown())
        // Repetirlo no la mueve otra vez
        assertEquals(rated, rated.after(RatingChange(3)))
        assertEquals(Triple(4.7, 3, 5), rated.after(RatingChange(5)).shown())
        assertEquals(others, rated.after(RatingChange(null)))
        // La primera valoración, y quitarla
        val nobody = recipe(1).copy(averageRating = null, ratingsCount = 0)
        val first = nobody.after(RatingChange(2))
        assertEquals(Triple(2.0, 1, 2), first.shown())
        assertEquals(nobody, first.after(RatingChange(null)))
    }

    @Test
    fun `un día solo se cuenta una vez`() {
        fun cooked(last: String?, times: Int) = recipe(1).copy(personal = Personal(false, lastCookedOn = last, timesCooked = times))
        val before = cooked("2026-12-03", 2)
        val today = before.after(CookedChange("2026-12-25", true))
        assertEquals(cooked("2026-12-25", 3), today)
        assertEquals(today, today.after(CookedChange("2026-12-25", true)))
        // Un día anterior que llega después no pasa a ser el último
        assertEquals(cooked("2026-12-25", 4), today.after(CookedChange("2026-12-24", true)))
        // Al quitarlo no se sabe aquí cuál era el anterior. Y si no estaba, no hay nada que quitar
        assertEquals(cooked(null, 2), today.after(CookedChange("2026-12-25", false)))
        assertEquals(before, before.after(CookedChange("2026-12-25", false)))
    }

    @Test
    fun `se guarda encima de lo que ha cambiado otra persona`() {
        val base = written("Mía", 3)
        val line = base.body.ingredients.single()
        val body = base.body.copy(
            ingredients = listOf(line.copy(id = "sigue"), line.copy(id = "quitada")),
            images = listOf("f1", "f2", "nueva").map { ImageBody(it, null) }
        )
        val mine = base.copy(body = body, knownPhotos = listOf("f1", "f2"))
        val latest = whole(1, version = 7, photos = listOf(photo("f2"))).run {
            copy(detail = detail.copy(ingredients = listOf(IngredientLine("sigue", text = "x"))))
        }
        val over = mine.over(latest).body
        assertEquals(7, over.version)
        assertEquals("sigue", over.ingredients[0].id)
        assertTrue(over.ingredients[1].id.let { it != "quitada" && it?.length == 36 })
        assertEquals(listOf("f2", "nueva"), over.images?.map { it.id })
        // Como otra receta no comparte nada con la primera
        val new = mine.asNew("Mía (2)").body
        assertEquals("Mía (2)" to null, new.title to new.version)
        assertNull(new.images)
        assertTrue(new.ingredients.all { it.id?.length == 36 })
    }

    @Test
    fun `volver a escribirla parte de donde se empezó`() {
        val first = written("Uno", 3).copy(knownPhotos = listOf("f1"))
        assertEquals(listOf(0), first.unread)
        // Al volver a abrirla, la línea ya no parece nueva, y la foto añadida antes parece de la receta
        val other = written("Dos").body.ingredients.single()
        val second = Written(
            first.body.copy(version = 9, ingredients = listOf(other) + first.body.ingredients),
            knownPhotos = listOf("f1", "f2")
        ).following(first)
        assertEquals(3 to listOf(1), second.body.version to second.unread)
        assertEquals(listOf("f1"), second.knownPhotos)
        // Si se ha cambiado, ya dirá el editor si hay que leerla
        val changed = first.body.run { copy(ingredients = ingredients.map { it.copy(text = "otra cosa") }) }
        assertEquals(emptyList<Int>(), Written(changed).following(first).unread)
    }

    @Test
    fun `se sabe cuándo ya estaba guardada`() {
        val written = written("Pan", 3)
        val saved = Creation(written).applyTo(null, "a", entries)!!
        // La API ordena las etiquetas a su manera
        assertTrue(written.isIn(saved.copy(detail = saved.detail.run { copy(tags = tags.reversed()) })))
        assertFalse(written.isIn(saved.copy(summary = saved.summary.copy(title = "Otra"))))
        assertFalse(written.isIn(saved.copy(summary = saved.summary.copy(servings = 4))))
        assertFalse(written.isIn(saved.copy(detail = saved.detail.copy(steps = emptyList()))))
        assertFalse(written.isIn(saved.copy(detail = saved.detail.copy(tags = emptyList()))))
        // De las fotos nuevas no se sabe si llegaron; las que ya tenía sí cuentan
        val body = written.body.copy(images = listOf("f1", "nueva").map { ImageBody(it, null) })
        val photos = written.copy(body = body, knownPhotos = listOf("f1", "f2"))
        fun with(vararg ids: String) = saved.copy(detail = saved.detail.copy(images = ids.map { photo(it) }))
        assertTrue(photos.isIn(with("f1")) && photos.isIn(with("f1", "nueva")))
        assertFalse(photos.isIn(with("f1", "f2")))
    }

    @Test
    fun `solo cuenta el último cambio de cada cosa, y se pueden guardar`() {
        assertEquals(Creation(written("a")).slot, Edition(written("b", 1)).slot)
        assertNotEquals(FavoriteChange(true).slot, Creation(written("a")).slot)
        assertEquals(CookedChange("2026-12-24", true).slot, CookedChange("2026-12-24", false).slot)
        assertNotEquals(CookedChange("2026-12-24", true).slot, CookedChange("2026-12-25", true).slot)
        val personal = listOf(FavoriteChange(false), RatingChange(4), RatingChange(null), NotesChange("Ya."), NotesChange(null))
        assertEquals(3, personal.map { it.slot }.toSet().size)
        val removal = Removal(whole(1), listOf(FavoriteChange(true)))
        for (change in personal + CookedChange("2026-12-24", true) + Creation(written("a")) + Edition(written("b", 1)) + removal) {
            val text = AppJson.encodeToString(Change.serializer(), change)
            assertEquals(change, AppJson.decodeFromString(Change.serializer(), text))
        }
    }
}
