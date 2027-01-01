package com.jamonete.coquus.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.Ingredient
import com.jamonete.coquus.core.IngredientLine
import com.jamonete.coquus.core.Personal
import com.jamonete.coquus.core.Progress
import com.jamonete.coquus.core.Reason
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.core.RecipeDetail
import com.jamonete.coquus.core.RecipeQuery
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.Source
import com.jamonete.coquus.core.Step
import com.jamonete.coquus.core.StepTimer
import com.jamonete.coquus.core.Tag
import com.jamonete.coquus.core.Trouble
import com.jamonete.coquus.core.toForm
import com.jamonete.coquus.data.SyncStatus
import com.jamonete.coquus.data.TroubledRecipe
import com.jamonete.coquus.data.Waiting
import com.jamonete.coquus.ui.common.ListDetail
import com.jamonete.coquus.ui.editor.EditorActions
import com.jamonete.coquus.ui.editor.EditorContent
import com.jamonete.coquus.ui.editor.EditorLists
import com.jamonete.coquus.ui.editor.EditorState
import com.jamonete.coquus.ui.editor.PhotoActions
import com.jamonete.coquus.ui.home.HomeContent
import com.jamonete.coquus.ui.home.HomeState
import com.jamonete.coquus.ui.organize.Entry
import com.jamonete.coquus.ui.organize.OrganizeActions
import com.jamonete.coquus.ui.organize.OrganizeContent
import com.jamonete.coquus.ui.organize.OrganizeState
import com.jamonete.coquus.ui.recipes.CookActions
import com.jamonete.coquus.ui.recipes.CookContent
import com.jamonete.coquus.ui.recipes.FilterLists
import com.jamonete.coquus.ui.recipes.FilterRow
import com.jamonete.coquus.ui.recipes.RecipeActions
import com.jamonete.coquus.ui.recipes.RecipeContent
import com.jamonete.coquus.ui.recipes.RecipeGridContent
import com.jamonete.coquus.ui.recipes.RecipeListState
import com.jamonete.coquus.ui.recipes.RecipePhotoActions
import com.jamonete.coquus.ui.recipes.RecipeState
import com.jamonete.coquus.ui.theme.RecetasTheme

/** Un móvil y las tres tabletas para las que se ha pensado la aplicación, de pie y tumbadas. */
@Preview(name = "Móvil", device = "spec:width=411dp,height=891dp")
@Preview(name = "Móvil apaisado", device = "spec:width=891dp,height=411dp")
@Preview(name = "Tab S8", device = "spec:width=800dp,height=1280dp")
@Preview(name = "Tab S8 apaisada", device = "spec:width=1280dp,height=800dp")
@Preview(name = "Tab S8+", device = "spec:width=876dp,height=1400dp")
@Preview(name = "Tab S8+ apaisada", device = "spec:width=1400dp,height=876dp")
@Preview(name = "Tab S8 Ultra", device = "spec:width=924dp,height=1480dp")
@Preview(name = "Tab S8 Ultra apaisada", device = "spec:width=1480dp,height=924dp")
private annotation class DevicePreviews

@DevicePreviews
@Composable
private fun HomePreview() = Sample {
    HomeContent(
        HomeState(CATEGORIES, RECIPES, tags = TAGS, favorites = RECIPES.take(3)),
        ACTIONS,
        onCategory = {},
        onAll = {},
        onFavorites = {},
        onRetry = {},
        onRefresh = {},
        PaddingValues()
    )
}

@DevicePreviews
@Composable
private fun ListPreview() = Sample { SampleList() }

@DevicePreviews
@Composable
private fun ListAndRecipePreview() = Sample {
    ListDetail(RECIPES[1].id, onClose = {}, list = { SampleList() }) { _, _ ->
        val state = RecipeState(Recipe(RECIPES[1], DETAIL), PROGRESS)
        RecipeContent(state, onUpdate = {}, onAnnotate = {}, onRetry = {}, onDecide = {}, onTag = {}, PHOTO_ACTIONS, PaddingValues())
    }
}

@DevicePreviews
@Composable
private fun CookPreview() = Sample {
    val timer = StepTimer(RECIPES[1].id, RECIPES[1].title, "2", 2, 600, System.currentTimeMillis() + 600_000)
    CookContent(RECIPES[1], DETAIL, PROGRESS, listOf(timer), first = 3, CookActions({}, {}, {}, {}, {}, {}, {}, {}))
}

@DevicePreviews
@Composable
private fun EditorPreview() = Sample {
    val form = Recipe(RECIPES[1], DETAIL).toForm()
    EditorContent(EditorState(form, EditorLists(CATEGORIES)), EDITOR_ACTIONS, PaddingValues())
}

@DevicePreviews
@Composable
private fun OrganizePreview() = Sample {
    val state = OrganizeState(CATEGORIES.map { Entry(it.id, it.name, 12, it.icon) } + Entry("rice", "Platos de arroz", 0))
    OrganizeContent(state, SyncStatus(), OrganizeActions({ _, _, _, _ -> }, { _, _ -> }, { _, _ -> }, { _, _ -> }, {}, {}), onBack = {})
}

@Composable
private fun Sample(content: @Composable () -> Unit) = RecetasTheme { Surface(content = content) }

@Composable
private fun SampleList() = Column {
    FilterRow(RecipeQuery(category = CATEGORIES[0].slug), FilterLists(CATEGORIES, TAGS), onChange = {})
    RecipeGridContent(
        RecipeListState(RECIPES, OFFLINE),
        ACTIONS,
        PaddingValues(),
        onRefresh = {},
        empty = {}
    )
}

private val ACTIONS =
    RecipeActions({
    }, cook = {
    }, annotate = { _, _ ->
    }, add = {}, edit = {}, addPhotos = {}, duplicate = {}, export = { _, _ -> }, delete = {}, decide = {}, openTag = {})

/** Sin conexión, con algo por enviar y una receta por la que hay que preguntar. */
private val OFFLINE = SyncStatus(
    connected = false,
    complete = true,
    waiting = Waiting(2, troubles = listOf(TroubledRecipe("preview-0", "Ajo blanco", isNew = false, Trouble(Reason.Changed))))
)

private val EDITOR_ACTIONS = EditorActions(
    change = {},
    finish = {},
    next = {},
    add = {},
    removeBlank = {},
    dropList = { _, _ -> },
    addSteps = { _, _ -> },
    pasteList = {},
    addIngredient = { Ingredient(it, it) },
    addSource = { Source(it.name, it.name, it.type) },
    focused = {},
    discardDraft = {},
    photos = PhotoActions({}, {}, {}, { null }, { _, _ -> }, {}, {})
)

private val PHOTO_ACTIONS = RecipePhotoActions({}, {}, {})

private val CATEGORIES = listOf(
    "Primeros platos" to "first-course",
    "Carnes" to "meat",
    "Pescados" to "fish",
    "Salsas" to "sauce",
    "Postres" to "dessert",
    "Bebidas" to "drink"
).map { (name, icon) -> Category(icon, name, icon, icon) }

private val TAGS = listOf("Navidad", "Rápida", "Sin gluten").map { Tag(it) }

private val RECIPES = listOf(
    "Ajo blanco",
    "Arroz caldoso con verduras de temporada",
    "Bizcocho de limón",
    "Croquetas",
    "Gazpacho",
    "Tortilla"
)
    .mapIndexed { index, title ->
        RecipeSummary(
            id = "preview-$index",
            title = title,
            description = "Una receta de las de siempre.",
            servings = 4,
            prepMinutes = 20,
            cookMinutes = index * 15,
            difficulty = "easy",
            category = CATEGORIES[index % CATEGORIES.size],
            source = Source("s1", "Cocina de casa", "book"),
            averageRating = 4.5,
            ratingsCount = 2,
            personal = Personal(index % 3 == 0, rating = 4, "La próxima vez, con menos sal.", lastCookedOn = "2026-12-03", timesCooked = 3)
        )
    }

/** Para el doble de raciones y con el primer ingrediente ya echado. */
private val PROGRESS = Progress(version = 1, factor = 2.0, done = setOf("1"))

private val DETAIL = RecipeDetail(
    version = 1,
    listOf(
        IngredientLine("1", "Para el sofrito", "2 dientes de ajo", 2.0),
        IngredientLine("2", "Para el sofrito", "1 cebolla", 1.0),
        IngredientLine("3", "Para el arroz", "300 g de arroz"),
        IngredientLine("4", "Para el arroz", "1,5 l de caldo de verduras")
    ),
    listOf(
        Step("1", "Picar el ajo y la cebolla muy finos y sofreírlos a fuego lento hasta que estén dorados."),
        Step("2", "Añadir el arroz, darle un par de vueltas y cubrirlo con el caldo caliente."),
        Step("3", "Dejarlo cocer 16 minutos y servirlo enseguida.")
    ),
    TAGS
)
