package com.jamonete.coquus.ui.common

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.jamonete.coquus.R
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.Search
import java.text.NumberFormat
import kotlin.random.Random

/** Lo que se está buscando, para resaltarlo en los títulos. */
val LocalSearch = compositionLocalOf<Search?> { null }

/**
 * Una receta en un listado. Con una pulsación larga o el botón derecho sale su menú. Si es la que está
 * abierta al lado ([LocalOpenRecipe]), va marcada.
 */
@Composable
fun RecipeCard(
    recipe: RecipeSummary,
    onOpen: () -> Unit,
    onCook: () -> Unit,
    onFavorite: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var menuAt by remember { mutableStateOf<Offset?>(null) }
    Box(modifier) {
        CardBody(recipe, onOpen, onFavorite) { menuAt = it }
        // En el punto donde se ha pulsado
        Box(Modifier.offset { (menuAt ?: Offset.Zero).round() }) {
            DropdownMenu(menuAt != null, { menuAt = null }) {
                @Composable
                fun Entry(text: String, @DrawableRes icon: Int, action: () -> Unit) = DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        menuAt = null
                        action()
                    },
                    leadingIcon = { Icon(painterResource(icon), null) }
                )
                Entry(stringResource(R.string.open_recipe), R.drawable.ic_recipes_outline, onOpen)
                Entry(stringResource(R.string.cook), R.drawable.ic_cook, onCook)
                val favorite = recipe.personal.isFavorite
                Entry(
                    stringResource(if (favorite) R.string.remove_favorite else R.string.add_favorite),
                    if (favorite) R.drawable.ic_favorite else R.drawable.ic_favorite_outline
                ) { onFavorite(!favorite) }
            }
        }
    }
}

@Composable
private fun CardBody(recipe: RecipeSummary, onOpen: () -> Unit, onFavorite: (Boolean) -> Unit, onMenu: (Offset) -> Unit) {
    val beside = LocalOpenRecipe.current
    val open = beside == recipe.id
    val shape = CardDefaults.shape
    val flight = LocalCoverFlight.current
    val card = rememberSaveable { Random.nextLong() }
    val interactions = remember { MutableInteractionSource() }
    var pressedAt by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(interactions) {
        interactions.interactions.collect { if (it is PressInteraction.Press) pressedAt = it.pressPosition }
    }
    Card(
        modifier = Modifier
            .onRightClick(onMenu)
            .focusOutline(interactions, shape)
            .clip(shape)
            .combinedClickable(
                interactions,
                LocalIndication.current,
                onLongClickLabel = stringResource(R.string.recipe_options),
                onLongClick = { onMenu(pressedAt) },
                onClick = {
                    flight?.source?.longValue = card
                    onOpen()
                }
            )
            // Solo cuando hay algo abierto al lado: si no, TalkBack diría «no seleccionada» en todas
            .then(if (beside != null) Modifier.semantics { selected = open } else Modifier),
        shape = shape,
        border = if (open) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.run { if (open) primaryContainer else surfaceContainerLow }
        )
    ) {
        Box {
            RecipeCover(recipe, width = 300.dp, Modifier.fillMaxWidth().aspectRatio(1.6f).flyingCover(shape, card))
            FavoriteButton(recipe.personal.isFavorite, onFavorite, Modifier.align(Alignment.TopEnd).padding(4.dp), onPhoto = true)
        }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                highlighted(recipe.title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                // Siempre dos líneas, para que las tarjetas de una fila midan lo mismo
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            // Categoría y datos dejan su hueco aunque no se sepan: las tarjetas de una fila miden lo mismo
            Text(
                recipe.category?.name.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            RecipeFacts(recipe, Modifier.heightIn(min = 18.dp))
        }
    }
}

@Composable
private fun highlighted(title: String): AnnotatedString {
    val search = LocalSearch.current ?: return AnnotatedString(title)
    val style = SpanStyle(background = MaterialTheme.colorScheme.secondaryContainer, color = MaterialTheme.colorScheme.onSecondaryContainer)
    return remember(title, search, style) {
        AnnotatedString(title, search.found(title).map { AnnotatedString.Range(style, it.first, it.last + 1) })
    }
}

@Composable
fun FavoriteButton(favorite: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, onPhoto: Boolean = false) {
    val label = stringResource(R.string.favorite)
    // Encima de una foto lleva fondo propio, para que se vea sea cual sea
    val background = if (onPhoto) MaterialTheme.colorScheme.surface.copy(alpha = .85f) else Color.Transparent
    IconToggleButton(
        checked = favorite,
        onCheckedChange = onChange,
        modifier = modifier,
        colors = IconButtonDefaults.iconToggleButtonColors(
            containerColor = background,
            contentColor = MaterialTheme.colorScheme.onSurface,
            checkedContainerColor = background,
            checkedContentColor = MaterialTheme.colorScheme.secondary
        )
    ) {
        Icon(painterResource(if (favorite) R.drawable.ic_favorite else R.drawable.ic_favorite_outline), label)
    }
}

/** Tiempo, raciones y valoración, lo que se sepa de cada una. */
@Composable
fun RecipeFacts(recipe: RecipeSummary, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        recipe.totalMinutes?.let { Fact(R.drawable.ic_clock, LocalResources.current.duration(it)) }
        recipe.servings?.let { Fact(R.drawable.ic_people, pluralStringResource(R.plurals.servings, it, it)) }
        recipe.averageRating?.let {
            val rating = ratingText(it)
            Fact(R.drawable.ic_star, rating, description = stringResource(R.string.rating, rating))
        }
    }
}

/** 4.3 → «4,3». */
@Composable
fun ratingText(average: Double): String =
    NumberFormat.getInstance(LocalConfiguration.current.locales[0]).apply { maximumFractionDigits = 1 }.format(average)

@Composable
private fun Fact(@DrawableRes icon: Int, text: String, description: String = text) {
    Row(
        Modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Icon(painterResource(icon), null, Modifier.size(16.dp), tint = color)
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

/** 90 → «1 h 30 min». */
fun Resources.duration(minutes: Int): String = when {
    minutes < 60 -> getString(R.string.minutes, minutes)
    minutes % 60 == 0 -> getString(R.string.hours, minutes / 60)
    else -> getString(R.string.hours_minutes, minutes / 60, minutes % 60)
}
