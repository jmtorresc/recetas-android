package com.jamonete.coquus.core

/** Qué recetas se quieren ver. [category], por su `slug`; [tag], por su nombre, que es lo que tienen las escritas sin conexión. */
data class RecipeQuery(
    val text: String = "",
    val category: String? = null,
    val favorite: Boolean = false,
    val sort: String? = null,
    val tag: String? = null
) {
    companion object {
        const val NEWEST = "-created_at"
        const val BEST_RATED = "-average_rating"

        /** Los órdenes que se ofrecen. Sin ninguno: por título o, al buscar, lo que más se parece. */
        val SORTS = listOf(null, NEWEST, BEST_RATED)
    }
}
