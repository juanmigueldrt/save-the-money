package com.savethemoney.android.ui.movimiento

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Qué filas se abren, cuáles se cierran y cuál va por encima al cambiar una lista. */
class FilasVivasTest {
    private fun pone(antes: List<Puesto<String>>, vararg ahora: String) = juntaFilas(antes, ahora.map { it to it })

    private fun lista(vararg filas: String) = pone(emptyList(), *filas)

    @Test
    fun laListaQueLlegaNoAbreSusFilas() {
        assertTrue(lista("a", "b").none { it.nueva })
    }

    @Test
    fun laNuevaSeAbreEnSuPuesto() {
        val junta = pone(lista("a", "c"), "a", "b", "c")
        assertEquals(listOf("a", "b", "c"), junta.map { it.clave })
        assertEquals(listOf("b"), junta.filter { it.nueva }.map { it.clave })
    }

    @Test
    fun laQueSeVaSeCierraDondeEstaba() {
        val junta = pone(lista("a", "b", "c"), "a", "c")
        assertEquals(listOf("a", "b", "c"), junta.map { it.clave })
        assertEquals(listOf("b"), junta.filter { !it.esta }.map { it.clave })
    }

    @Test
    fun variasQueSeVanConservanSuOrden() {
        val junta = pone(lista("a", "b", "c", "d"), "d")
        assertEquals(listOf("a", "b", "c", "d"), junta.map { it.clave })
        assertEquals(listOf("d"), junta.filter { it.esta }.map { it.clave })
    }

    @Test
    fun deshacerMientrasSeCierraLaDejaEnSuSitio() {
        val cerrando = pone(lista("a", "b", "c"), "a", "c")
        val junta = pone(cerrando, "a", "b", "c")
        assertEquals(listOf("a", "b", "c"), junta.map { it.clave })
        assertTrue(junta.all { it.esta })
        assertFalse("ya estaba a la vista: no se abre desde cero", junta.any { it.nueva })
    }

    @Test
    fun seCierranALaVezLasQueCabenComoMucho() {
        val muchas = (1..100).map { "f$it" }.toTypedArray()
        assertEquals(TOPE_FILAS, pone(lista(*muchas)).size)
    }

    @Test
    fun laQueCambiaDePuestoVaPorEncima() {
        assertEquals("a", laQueSeMueve(listOf("a", "b", "c"), listOf("b", "c", "a")))
        assertEquals("c", laQueSeMueve(listOf("a", "b", "c"), listOf("c", "a", "b")))
    }

    @Test
    fun alCambiarseElSitioDosVaPorEncimaLaMovida() {
        val antes = listOf("a", "b")
        assertEquals("a", laQueSeMueve(antes, listOf("b", "a")) { it == "a" })
        assertEquals("b", laQueSeMueve(antes, listOf("b", "a")) { it == "b" })
    }

    @Test
    fun anadirOQuitarNoEsCambiarDePuesto() {
        assertNull(laQueSeMueve(listOf("a", "b"), listOf("a", "x", "b")))
        assertNull(laQueSeMueve(listOf("a", "b", "c"), listOf("a", "c")))
    }
}
