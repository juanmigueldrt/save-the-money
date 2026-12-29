package com.savethemoney.android.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** Un título de cabecera nunca se parte dentro de una palabra: si su palabra más larga no cabe, encoge lo justo (ORC-530). */
class TituloSinPartirTest {
    @Test
    fun siLaPalabraCabeNoEncoge() {
        assertEquals(1f, escalaDelTitulo(ancho = 200, palabra = 150), 0f)
        assertEquals("justo", 1f, escalaDelTitulo(ancho = 150, palabra = 150), 0f)
    }

    /** «Presupuesto» al 200 % en la cabecera de 320 dp: unos 150 dp en un hueco de 90. Encoge al 60 %, no se queda en el 70 % y se parte. */
    @Test
    fun siNoCabeEncogeLoJustoSinTope() = assertEquals(0.6f, escalaDelTitulo(ancho = 90, palabra = 150), 0.0001f)

    @Test
    fun sinHuecoNoDaUnaEscalaNegativa() = assertEquals(0f, escalaDelTitulo(ancho = 0, palabra = 150), 0f)
}
