package com.savethemoney.android.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Un importe suelto nunca se corta ni se sale: si no cabe al lado de su nombre, baja; si no cabe en una línea, se parte o encoge (ORC-530). */
class AlLadoODebajoTest {
    @Test
    fun cabeSiOcupaComoMuchoSuParte() {
        assertTrue(cabeAlLado(anchoValor = 120, ancho = 328, parte = 0.6f))
        assertTrue("justo en el límite", cabeAlLado(anchoValor = 196, ancho = 328, parte = 0.6f))
    }

    @Test
    fun siNoCabeBaja() {
        assertFalse("«−1.234.567,89 €» al 200 % en una fila de 360", cabeAlLado(anchoValor = 260, ancho = 328, parte = 0.6f))
        assertFalse("una fila sin ancho", cabeAlLado(anchoValor = 1, ancho = 0, parte = 0.6f))
    }

    /** «Suministros» al 130 % en una fila de 236 junto a «1.234,56 €»: el importe cabe en su parte, pero la palabra no a su lado. */
    @Test
    fun siLaPalabraMasLargaDelNombreNoCabeAlLadoBaja() {
        assertFalse(cabeAlLado(anchoValor = 120, ancho = 236, parte = 0.6f, palabra = 130, hueco = 12))
        assertFalse("justo un punto de más", cabeAlLado(anchoValor = 120, ancho = 236, parte = 0.6f, palabra = 105, hueco = 12))
    }

    @Test
    fun siLaPalabraCabeSeQuedaAlLado() {
        assertTrue(cabeAlLado(anchoValor = 120, ancho = 236, parte = 0.6f, palabra = 70, hueco = 12))
        assertTrue("justo en el límite", cabeAlLado(anchoValor = 120, ancho = 236, parte = 0.6f, palabra = 104, hueco = 12))
    }

    @Test
    fun enUnaLineaSiCabe() = assertEquals(FormaDelImporte(1, 1f), formaDelImporte(una = 250, dos = 180, ancho = 256))

    /** «1.234,56 € de 1.500,00 €» al 200 % en una fila de 320: unos 438 dp, que en dos renglones son unos 237. */
    @Test
    fun xDeYQueNoCabePasaADosRenglones() = assertEquals(FormaDelImporte(2, 1f), formaDelImporte(una = 438, dos = 237, ancho = 256))

    /** «−1.234.567,89 €» en cifra enorme al 200 %: unos 523 dp en 256. Encoge lo justo, en una línea. */
    @Test
    fun unImporteSoloQueNoCabeEncoge() = assertEquals(FormaDelImporte(1, 256f / 523), formaDelImporte(una = 523, dos = null, ancho = 256))

    @Test
    fun dosRenglonesQueTampocoCabenEncogen() = assertEquals(FormaDelImporte(2, 256f / 367), formaDelImporte(una = 677, dos = 367, ancho = 256))
}
