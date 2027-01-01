package com.jamonete.coquus.core

/*
 * El buscador, que mira en la copia local y por eso sirve igual sin conexión. Casa lo mismo que el de la API
 * (docs/modelo-datos.md#búsqueda): todas las palabras, sin mirar tildes ni mayúsculas, y también en plural o
 * en singular. El título y los ingredientes, además, casan mientras se escribe la palabra. Las reglas son las
 * del escritorio (Desktop/core/src/search.rs) y de la web (search.ts): un cambio va a los tres.
 */

/** Lo que cuenta encontrar una palabra en el título, en los ingredientes o en lo demás. */
private val WEIGHTS = listOf(16, 4, 1)

/** Palabras que casi todas las recetas llevan: no se buscan, salvo que no se haya escrito otra cosa. */
private val COMMON = setOf(
    "a", "al", "con", "de", "del", "e", "el", "en", "la", "las", "lo", "los", "o", "para", "por", "que", "se", "sin", "su", "un", "una", "y"
)

private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
private val WORD = Regex("[\\p{L}\\p{N}\\p{M}]+")

private fun words(text: String) = fold(text).split(SEPARATORS).filter { it.isNotEmpty() }

/**
 * Lo que queda de una palabra sin el plural ni la última vocal: «tomates» y «tomate» son «tomat»; «arroces» y
 * «arroz», «arroc».
 */
private fun root(word: String): String {
    val singular = word.removeSuffix("s").takeIf { it.length > 3 } ?: word
    val stem = singular.dropLast(1).takeIf { singular.last() in "aeo" && it.length > 2 } ?: singular
    return if (stem.endsWith('z')) stem.dropLast(1) + "c" else stem
}

/**
 * Lo que se guarda de una receta para buscarla: una línea por cada parte, con sus palabras y, en mayúsculas,
 * sus raíces.
 */
fun Recipe.words(): String {
    val ingredients = detail.ingredients.joinToString(" ") { it.text }
    val rest = summary.description.orEmpty() + " " + detail.steps.joinToString(" ") { it.text }
    return searchable(summary.title, ingredients, rest)
}

internal fun searchable(vararg parts: String): String = parts.joinToString("\n") { part ->
    words(part).joinToString("", prefix = " ") { "$it ${root(it).uppercase()} " }
}

/** Lo que se busca, preparado para compararlo con muchas recetas. */
class Search private constructor(private val terms: List<Pair<String, String>>) {
    /** Cuánto se parece una receta, con sus [words], a lo que se busca; null si le falta alguna palabra. */
    fun score(words: String): Int? {
        val parts = words.split('\n').zip(WEIGHTS)
        return terms.sumOf { (start, root) ->
            val found = parts.sumOf { (part, weight) ->
                when {
                    root in part -> weight * 2

                    // Entera vale más que a medias, para que «sal» no dé antes la salsa que la sal
                    weight > 1 && start in part -> weight

                    else -> 0
                }
            }
            if (found == 0) return null else found
        }
    }

    /** Las palabras de un texto que casan con lo que se busca, para resaltarlas. */
    fun found(text: String): List<IntRange> = WORD.findAll(text).filter { match ->
        val word = searchable(match.value)
        terms.any { (start, root) -> start in word || root in word }
    }.map { it.range }.toList()

    companion object {
        /** null si no hay nada que buscar: solo signos. */
        fun of(text: String): Search? {
            val all = words(text)
            val wanted = all.filter { it !in COMMON }.ifEmpty { all }
            return Search(wanted.map { " $it" to " ${root(it).uppercase()} " }).takeIf { wanted.isNotEmpty() }
        }
    }
}
