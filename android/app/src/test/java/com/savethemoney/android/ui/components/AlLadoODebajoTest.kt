package com.savethemoney.android.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Un importe suelto no se parte ni encoge: si no cabe al lado de su nombre, baja debajo (ORC-530). */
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
}
