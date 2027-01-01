package com.jamonete.coquus.core

/** Las esquinas de un recorte, por los lados que mueve cada una. */
enum class Corner(val left: Boolean, val top: Boolean) {
    TopLeft(true, true),
    TopRight(false, true),
    BottomLeft(true, false),
    BottomRight(false, false)
}

/** El trozo de una foto que se queda, en tanto por uno de su ancho y de su alto. */
data class Frame(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    val width get() = right - left
    val height get() = bottom - top

    /** Mueve una esquina, sin salirse de la foto y sin que el trozo se quede en nada. */
    fun resized(corner: Corner, x: Float, y: Float) = Frame(
        left = if (corner.left) (left + x).within(0f, right - MIN) else left,
        top = if (corner.top) (top + y).within(0f, bottom - MIN) else top,
        right = if (corner.left) right else (right + x).within(left + MIN, 1f),
        bottom = if (corner.top) bottom else (bottom + y).within(top + MIN, 1f)
    )

    fun moved(x: Float, y: Float): Frame {
        val dx = x.within(-left, 1 - right)
        val dy = y.within(-top, 1 - bottom)
        return Frame(left + dx, top + dy, right + dx, bottom + dy)
    }

    /** El mismo trozo cuando la foto da un cuarto de vuelta a la derecha. */
    fun turned() = Frame(1 - bottom, left, 1 - top, right)

    private fun Float.within(min: Float, max: Float) = minOf(maxOf(this, min), maxOf(min, max))

    private companion object {
        const val MIN = .1f
    }
}

/** Lo que se le hace a una foto: [turns] cuartos de vuelta a la derecha y, ya girada, el recorte. */
data class PhotoEdit(val turns: Int = 0, val frame: Frame = Frame()) {
    fun turned() = PhotoEdit((turns + 1) % 4, frame.turned())
}
