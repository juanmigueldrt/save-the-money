package com.savethemoney.android.ui.panel

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.savethemoney.android.data.WidgetSize.Large
import com.savethemoney.android.data.WidgetSize.Small
import com.savethemoney.android.data.WidgetSize.Wide
import org.junit.Assert.assertEquals
import org.junit.Test

/** Dónde se pinta cada tarjeta y a qué puesto va la que se arrastra. */
class RejillaTest {
    /** 412 dp de pantalla menos los márgenes: celdas de 184 × 176, como el diseño. */
    private val rejilla = Rejilla(380f, 12f, 2, 176f)

    @Test
    fun lasMedidasSonLasDelDiseno() {
        assertEquals(listOf(Rect(0f, 0f, 184f, 176f), Rect(196f, 0f, 380f, 176f), Rect(0f, 188f, 380f, 552f)), rejilla.rects(listOf(Small, Small, Large)))
        assertEquals(158f, Rejilla(328f, 12f, 2, 176f).rects(listOf(Small)).single().width)
    }

    @Test
    fun conLetraGrandeCadaUnaMideLoSuyo() {
        val rects = rejilla.rects(listOf(Small, Large), listOf(300f, 500f))
        assertEquals(listOf(Rect(0f, 0f, 380f, 300f), Rect(0f, 312f, 380f, 812f)), rects)
    }

    @Test
    fun cambiaDePuestoAlPasarDeLaMitad() {
        val sizes = listOf(Wide, Wide, Wide)
        val home = rejilla.rects(sizes)[0].center
        fun to(dy: Float, now: Int = 0) = rejilla.target(sizes, null, 0, now, home + Offset(0f, dy))
        assertEquals(0, to(0f))
        assertEquals(0, to(90f))
        assertEquals(1, to(100f))
        assertEquals(2, to(400f))
        assertEquals("de vuelta", 0, to(80f, now = 1))
    }

    @Test
    fun dos1x1SeCruzanEnLaMismaFila() {
        val sizes = listOf(Small, Small, Wide)
        val from = rejilla.rects(sizes)[0].center
        assertEquals(1, rejilla.target(sizes, null, 0, 0, from + Offset(150f, 0f)))
        assertEquals(0, rejilla.target(sizes, null, 0, 0, from + Offset(60f, 0f)))
    }

    /** Una ancha entre dos 1x1 cae en la misma fila en dos puestos: gana el que no deja huecos, y quieta no se mueve sola. */
    @Test
    fun conDosPuestosIgualesNoDejaHuecos() {
        val sizes = listOf(Wide, Small, Small)
        val segunda = Offset(190f, 188f + 88f)
        assertEquals(2, rejilla.target(sizes, null, 0, 0, segunda))
        assertEquals(1, rejilla.target(listOf(Small, Wide, Small), null, 1, 1, segunda))
    }

    @Test
    fun enUnaColumnaCuentanLasAlturasDeCadaUna() {
        val sizes = listOf(Wide, Wide, Wide)
        val heights = listOf(100f, 600f, 200f)
        assertEquals(1, rejilla.target(sizes, heights, 0, 0, Offset(190f, 700f)))
        assertEquals(0, rejilla.target(sizes, heights, 0, 0, Offset(190f, 200f)))
    }
}
