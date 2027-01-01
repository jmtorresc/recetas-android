package com.jamonete.coquus.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.jamonete.coquus.R

/** El icono de una categoría y el degradado de sus portadas, como en la web (categories.ts). */
data class CategoryStyle(@param:DrawableRes val icon: Int, val start: Color, val end: Color)

/** Las claves que conocen todas las aplicaciones. Sin ninguna, el icono general. */
val CATEGORY_ICONS = listOf("appetizer", "first-course", "meat", "fish", "dessert", "drink", "sauce", "side-dish")

/** La API manda una clave (docs/modelo-datos.md); la que no se conozca lleva el estilo general. */
fun categoryStyle(icon: String?): CategoryStyle = when (icon) {
    "appetizer" -> CategoryStyle(R.drawable.ic_category_appetizer, Color(0xFF6F7FA8), Color(0xFFA9B4D3))
    "first-course" -> CategoryStyle(R.drawable.ic_category_first_course, Color(0xFF414D77), Color(0xFF7786AD))
    "meat" -> CategoryStyle(R.drawable.ic_category_meat, Color(0xFF7C5F7D), Color(0xFFB795AB))
    "fish" -> CategoryStyle(R.drawable.ic_category_fish, Color(0xFF3F6485), Color(0xFF86AAC6))
    "dessert" -> CategoryStyle(R.drawable.ic_category_dessert, Color(0xFFA06B88), Color(0xFFD1B9C6))
    "drink" -> CategoryStyle(R.drawable.ic_category_drink, Color(0xFF4C6F86), Color(0xFF9FC0CB))
    "sauce" -> CategoryStyle(R.drawable.ic_category_sauce, Color(0xFF8A5A63), Color(0xFFC79A9D))
    "side-dish" -> CategoryStyle(R.drawable.ic_category_side_dish, Color(0xFF5B7A72), Color(0xFFA3BFB2))
    else -> CategoryStyle(R.drawable.ic_category_other, Color(0xFF59617F), Color(0xFFA3ABC6))
}
