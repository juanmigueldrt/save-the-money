package com.savethemoney.android.ui.movimiento

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Al cerrarse un menú, cuándo vuelve el foco a su botón (ORC-532). */
class MenuVuelveAlBotonTest {
    @Test
    fun sinAbrirNadaVuelveAlBoton() {
        assertTrue(vuelveAlBoton(conFoco = true, capasAlAbrir = 0, capasAhora = 0))
        // El menú de dentro de una hoja: la hoja ya estaba al abrirlo.
        assertTrue(vuelveAlBoton(conFoco = true, capasAlAbrir = 1, capasAhora = 1))
    }

    /** «Cambiar nombre», «Archivar», «Borrar» o «Importar CSV» abren algo encima: no se le quita el foco. */
    @Test
    fun siLaOpcionAbrioUnaHojaODialogoEspera() {
        assertFalse(vuelveAlBoton(conFoco = true, capasAlAbrir = 0, capasAhora = 1))
        assertFalse(vuelveAlBoton(conFoco = true, capasAlAbrir = 1, capasAhora = 2))
    }

    /** Al tocar, sin TalkBack ni teclado, no hay foco que mover. */
    @Test
    fun alTocarNoSeMueveElFoco() = assertFalse(vuelveAlBoton(conFoco = false, capasAlAbrir = 0, capasAhora = 0))
}
