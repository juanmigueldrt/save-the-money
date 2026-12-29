package com.savethemoney.android.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** El menú no deja salir el foco mientras está abierto; cerrándose sí, para que vuelva a su botón (ORC-532). */
class MenuRetieneElFocoTest {
    @Test
    fun abiertoNoDejaSalirElFoco() = assertTrue(menuRetieneElFoco(abierto = true))

    /** Con Atrás o Escape: el menú se funde con el foco dentro, y el botón tiene que poder quedárselo. */
    @Test
    fun cerrandoseDejaQueVuelvaAlBoton() = assertFalse(menuRetieneElFoco(abierto = false))
}
