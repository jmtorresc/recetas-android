package com.jamonete.coquus.ui.recipes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Photo
import com.jamonete.coquus.core.Recipe
import com.jamonete.coquus.data.PendingPhotos
import com.jamonete.coquus.ui.common.Banner
import com.jamonete.coquus.ui.common.RecipeCover
import com.jamonete.coquus.ui.common.flyingCover
import com.jamonete.coquus.ui.common.focusOutline

/** [add] lleva al editor; [retry] y [drop] son para las que no se han podido subir. */
class RecipePhotoActions(val add: () -> Unit, val retry: () -> Unit, val drop: () -> Unit)

/** La portada, de [width], y debajo todas las fotos si hay varias. Al tocar una se ve entera. */
@Composable
fun RecipePhotos(recipe: Recipe, width: Dp, modifier: Modifier, onShow: (Int) -> Unit, actions: RecipePhotoActions) {
    val photos = recipe.detail.images
    Box(modifier.clip(MaterialTheme.shapes.large)) {
        RecipeCover(recipe.summary, width, Modifier.fillMaxSize().flyingCover(MaterialTheme.shapes.large))
        if (photos.isNotEmpty()) {
            Box(Modifier.fillMaxSize().opens(photos[0], 0, MaterialTheme.shapes.large, onShow))
        } else if (recipe.detail.canEdit) {
            Button(
                actions.add,
                Modifier.align(Alignment.BottomEnd).padding(12.dp),
                // Se tiene que leer sobre cualquier portada
                colors = MaterialTheme.colorScheme.run { ButtonDefaults.buttonColors(surface, primary) },
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding
            ) {
                Icon(painterResource(R.drawable.ic_add_photo), null, Modifier.padding(end = 8.dp).size(18.dp))
                Text(stringResource(R.string.add_photos))
            }
        }
    }
    if (photos.size > 1) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Sin clave: con ella, al cambiar la portada la tira se quedaría en la que se veía y escondería la nueva.
            itemsIndexed(photos) { index, photo ->
                AsyncImage(
                    photo.urls.small,
                    null,
                    Modifier.size(72.dp).clip(MaterialTheme.shapes.small).opens(photo, index, MaterialTheme.shapes.small, onShow),
                    contentScale = ContentScale.Crop
                )
            }
        }
    }
}

@Composable
private fun Modifier.opens(photo: Photo, index: Int, shape: Shape, onShow: (Int) -> Unit): Modifier {
    val interactions = remember { MutableInteractionSource() }
    val description = photo.alt?.let { stringResource(R.string.open_photo_named, it) } ?: stringResource(R.string.open_photo, index + 1)
    return focusOutline(interactions, shape)
        .clickable(interactions, ripple(), role = Role.Button) { onShow(index) }
        .semantics { contentDescription = description }
}

/** Lo que falta de las fotos que se añadieron en este dispositivo. */
@Composable
fun PendingBanner(pending: PendingPhotos, actions: RecipePhotoActions) {
    val (waiting, failed, problem) = pending
    if (failed == 0) return Banner(pluralStringResource(R.plurals.photos_waiting, waiting, waiting))
    Banner(listOfNotNull(pluralStringResource(R.plurals.photos_failed, failed, failed), problem).joinToString(" ")) {
        TextButton(actions.drop) { Text(stringResource(R.string.remove_row)) }
        TextButton(actions.retry) { Text(stringResource(R.string.retry)) }
    }
}
