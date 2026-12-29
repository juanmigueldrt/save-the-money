package com.savethemoney.android.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** Escape con algo encima (ORC-532): se consume entero y al soltar hace lo de Atrás. */
class EscapeConAlgoEncimaTest {
    @Test
    fun conUnMenuSeConsumeEnteroYAlSoltarCierra() {
        assertEquals(Escape.Traga, escapeConAlgoEncima(esEscape = true, alSoltar = false, menu = true, capa = false))
        assertEquals(Escape.Atras, escapeConAlgoEncima(esEscape = true, alSoltar = true, menu = true, capa = false))
    }

    @Test
    fun conUnaHojaOUnDialogoTambien() {
        assertEquals(Escape.Traga, escapeConAlgoEncima(esEscape = true, alSoltar = false, menu = false, capa = true))
        assertEquals(Escape.Atras, escapeConAlgoEncima(esEscape = true, alSoltar = true, menu = false, capa = true))
    }

    @Test
    fun sinNadaEncimaOConOtraTeclaSigueSuCamino() {
        assertEquals(Escape.Pasa, escapeConAlgoEncima(esEscape = true, alSoltar = false, menu = false, capa = false))
        assertEquals(Escape.Pasa, escapeConAlgoEncima(esEscape = true, alSoltar = true, menu = false, capa = false))
        assertEquals(Escape.Pasa, escapeConAlgoEncima(esEscape = false, alSoltar = true, menu = true, capa = true))
    }
}
