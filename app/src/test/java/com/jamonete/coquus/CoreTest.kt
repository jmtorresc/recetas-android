package com.jamonete.coquus

import com.jamonete.coquus.core.Corner
import com.jamonete.coquus.core.Frame
import com.jamonete.coquus.core.Photo
import com.jamonete.coquus.core.PhotoEdit
import com.jamonete.coquus.core.PhotoUrls
import com.jamonete.coquus.core.coverRings
import com.jamonete.coquus.core.seeded
import org.junit.Assert.assertEquals
import org.junit.Test

class CoreTest {
    /** Los números son los que da Web/src/lib/rings.ts con el mismo identificador. */
    @Test
    fun `las portadas dibujadas son las mismas que en la web`() {
        val random = seeded("ñandú 🍲")
        assertEquals(0.891912467777729, random(), 1e-15)
        assertEquals(0.5669786245562136, random(), 1e-15)

        val (start, curves) = coverRings("01a2a4aa-0000-7000-8000-000000000001").first()
        assertEquals(117.86, start.x, .005)
        assertEquals(36.85, start.y, .005)
        assertEquals(113.72, curves.first().control2.x, .005)
        assertEquals(53.3, curves.first().end.y, .005)
        assertEquals(7, curves.size)
    }

    @Test
    fun `de una foto se pide el tamaño más pequeño que llena el hueco`() {
        val urls = PhotoUrls("small", "medium", "large")
        val portrait = Photo("p", null, width = 1500, height = 3000, urls)
        // En vertical, el lado de 640 es el alto: de ancho mide 320
        assertEquals("small", portrait.urlFor(320))
        assertEquals("medium", portrait.urlFor(321))
        assertEquals("large", portrait.urlFor(641))
        assertEquals("small", Photo("p", null, 400, 300, urls).urlFor(400))
    }

    @Test
    fun `un recorte no se sale de la foto ni se queda en nada`() {
        val frame = Frame(.2f, .2f, .6f, .6f)
        assertFrame(Frame(0f, 0f, .6f, .6f), frame.resized(Corner.TopLeft, -1f, -1f))
        assertFrame(Frame(.2f, .2f, .3f, 1f), frame.resized(Corner.BottomRight, -1f, 1f))
        assertFrame(Frame(.6f, 0f, 1f, .4f), frame.moved(1f, -1f))
        // Al girar a la derecha, lo que estaba arriba a la izquierda queda arriba a la derecha
        assertFrame(Frame(.5f, 0f, 1f, .25f), Frame(0f, 0f, .25f, .5f).turned())
        assertEquals(PhotoEdit(), (1..4).fold(PhotoEdit()) { edit, _ -> edit.turned() })
    }

    private fun assertFrame(expected: Frame, actual: Frame) {
        for (side in listOf(Frame::left, Frame::top, Frame::right, Frame::bottom)) assertEquals(side(expected), side(actual), .001f)
    }
}
