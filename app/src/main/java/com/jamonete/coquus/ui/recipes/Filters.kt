package com.jamonete.coquus.ui.recipes

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Category
import com.jamonete.coquus.core.RecipeQuery
import com.jamonete.coquus.core.Tag
import com.jamonete.coquus.core.fold
import com.jamonete.coquus.ui.common.WindowWidth
import com.jamonete.coquus.ui.common.paneWidth
import com.jamonete.coquus.ui.common.sideMargin

/** Para que los filtros sobrevivan a girar la pantalla y a que Android cierre la aplicación de fondo. */
val QuerySaver = listSaver<RecipeQuery, Any?>(
    save = { listOf(it.text, it.category, it.favorite, it.sort, it.tag) },
    restore = { RecipeQuery(it[0] as String, it[1] as String?, it[2] as Boolean, it[3] as String?, it[4] as String?) }
)

/** Por qué se puede filtrar. Dentro de una categoría o de una etiqueta no se ofrecen las demás. */
data class FilterLists(val categories: List<Category> = emptyList(), val tags: List<Tag> = emptyList())

/** Los filtros a la vista, encima del listado. */
@Composable
fun FilterRow(query: RecipeQuery, lists: FilterLists, onChange: (RecipeQuery) -> Unit, modifier: Modifier = Modifier) {
    val margin = sideMargin()
    val chips = rememberLazyListState()
    Row(modifier.fillMaxWidth().padding(end = margin, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            Modifier.weight(1f).fadeEnd { chips.canScrollForward },
            chips,
            contentPadding = PaddingValues(start = margin, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (lists.tags.isNotEmpty()) item("tags") { TagMenu(query, lists.tags, onChange) }
            items(lists.categories, key = { it.id }) { CategoryChip(it, query, onChange) }
        }
        SortMenu(query, onChange)
    }
}

/** Si queda algo por ver a la derecha, se desvanece en lugar de cortarse. */
private fun Modifier.fadeEnd(more: () -> Boolean) = graphicsLayer {
    compositingStrategy = if (more()) CompositingStrategy.Offscreen else CompositingStrategy.Auto
}.drawWithContent {
    drawContent()
    if (more()) {
        val fade = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - 32.dp.toPx(), size.width)
        drawRect(fade, blendMode = BlendMode.DstIn)
    }
}

/** Las etiquetas pueden ser muchas: van en un menú, que se queda con el nombre de la elegida. */
@Composable
private fun TagMenu(query: RecipeQuery, tags: List<Tag>, onChange: (RecipeQuery) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            query.tag != null,
            onClick = { open = true },
            label = { Text(query.tag ?: stringResource(R.string.tags)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_tag), null, Modifier.size(FilterChipDefaults.IconSize)) }
        )
        DropdownMenu(open, { open = false }) {
            tags.forEach { tag ->
                val selected = query.hasTag(tag)
                DropdownMenuItem(
                    text = { Text(tag.name) },
                    onClick = {
                        open = false
                        onChange(query.copy(tag = if (selected) null else tag.name))
                    },
                    trailingIcon = { if (selected) Icon(painterResource(R.drawable.ic_check), stringResource(R.string.chosen)) }
                )
            }
        }
    }
}

private fun RecipeQuery.hasTag(other: Tag) = tag?.let(::fold) == fold(other.name)

@Composable
private fun SortMenu(query: RecipeQuery, onChange: (RecipeQuery) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = stringResource(sortLabel(query))
    val description = stringResource(R.string.sort_current, current)
    Box {
        // Con la receta al lado, el listado es estrecho: el sitio es para las categorías
        if (paneWidth() < WindowWidth.Medium) {
            IconButton({ open = true }) { Icon(painterResource(R.drawable.ic_sort), description) }
        } else {
            AssistChip(
                onClick = { open = true },
                label = { Text(current) },
                modifier = Modifier.semantics { contentDescription = description },
                leadingIcon = { Icon(painterResource(R.drawable.ic_sort), null, Modifier.size(FilterChipDefaults.IconSize)) }
            )
        }
        DropdownMenu(open, { open = false }) {
            RecipeQuery.SORTS.forEach { sort ->
                DropdownMenuItem(
                    text = { Text(stringResource(sortLabel(query.copy(sort = sort)))) },
                    onClick = {
                        open = false
                        onChange(query.copy(sort = sort))
                    },
                    trailingIcon = { if (sort == query.sort) Icon(painterResource(R.drawable.ic_check), stringResource(R.string.chosen)) }
                )
            }
        }
    }
}

/** En un móvil, los filtros van en una hoja que se abre desde abajo, donde llega el pulgar. */
@Composable
fun FilterButton(query: RecipeQuery, lists: FilterLists, onChange: (RecipeQuery) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val active = lists.run {
        listOfNotNull(query.category.takeIf { categories.isNotEmpty() }, query.tag.takeIf { tags.isNotEmpty() }, query.sort).size
    }
    BadgedBox({ if (active > 0) Badge { Text("$active") } }) {
        FloatingActionButton({ open = true }) { Icon(painterResource(R.drawable.ic_filter), stringResource(R.string.filter)) }
    }
    if (open) FilterSheet(query, lists, onChange) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSheet(query: RecipeQuery, lists: FilterLists, onChange: (RecipeQuery) -> Unit, onDismiss: () -> Unit) {
    val (categories, tags) = lists
    ModalBottomSheet(onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (categories.isNotEmpty()) {
                SheetTitle(R.string.categories)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.forEach { CategoryChip(it, query, onChange) }
                }
            }
            if (tags.isNotEmpty()) {
                SheetTitle(R.string.tags)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tags.forEach { tag ->
                        val selected = query.hasTag(tag)
                        ChoiceChip(tag.name, selected) { onChange(query.copy(tag = if (selected) null else tag.name)) }
                    }
                }
            }
            SheetTitle(R.string.sort)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RecipeQuery.SORTS.forEach { sort ->
                    ChoiceChip(stringResource(sortLabel(query.copy(sort = sort))), sort == query.sort) { onChange(query.copy(sort = sort)) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                val clean = query.copy(
                    category = if (categories.isEmpty()) query.category else null,
                    tag = if (tags.isEmpty()) query.tag else null,
                    sort = null
                )
                TextButton({ onChange(clean) }, enabled = query != clean) { Text(stringResource(R.string.clear_filters)) }
                TextButton(onDismiss) { Text(stringResource(R.string.done)) }
            }
        }
    }
}

/** Pulsar la que ya está elegida la quita. */
@Composable
private fun CategoryChip(category: Category, query: RecipeQuery, onChange: (RecipeQuery) -> Unit) {
    val selected = query.category == category.slug
    ChoiceChip(category.name, selected) { onChange(query.copy(category = if (selected) null else category.slug)) }
}

@Composable
fun ChoiceChip(text: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected,
    onClick,
    label = { Text(text) },
    leadingIcon = if (selected) {
        { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(FilterChipDefaults.IconSize)) }
    } else {
        null
    }
)

@Composable
private fun SheetTitle(@StringRes text: Int) =
    Text(stringResource(text), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@StringRes
fun sortLabel(query: RecipeQuery): Int = when (query.sort) {
    RecipeQuery.NEWEST -> R.string.sort_newest
    RecipeQuery.BEST_RATED -> R.string.sort_rated
    else -> if (query.text.isBlank()) R.string.sort_title else R.string.sort_relevance
}
