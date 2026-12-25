package com.savethemoney.android.ui.movimiento

import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.alturas
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Las formas de barras y líneas, y de dónde salen al volver a una pantalla. */
class MedidaTest {
    @After
    fun limpia() {
        UltimoVisto.olvida()
        UltimoVisto.volviendo = false
    }

    @Test
    fun laLineaVaDeAbajoArriba() {
        assertEquals(listOf(0f, 1f, 0.5f), alturas(listOf(100, 300, 200)))
        assertEquals(listOf(1f, 0f), alturas(listOf(-100, -300)))
        assertEquals("sin cambios, a media altura", listOf(0.5f, 0.5f), alturas(listOf(700, 700)))
    }

    @Test
    fun entreDosPuntosVaRecta() {
        val linea = listOf(0f, 1f, 0.5f)
        assertEquals(0f, alturaEn(linea, 0f), 0f)
        assertEquals(0.5f, alturaEn(linea, 0.25f), 0.0001f)
        assertEquals(1f, alturaEn(linea, 0.5f), 0f)
        assertEquals(0.5f, alturaEn(linea, 1f), 0f)
        assertEquals("fuera, los extremos", 0.5f, alturaEn(linea, 1.2f), 0f)
        assertEquals(0.3f, alturaEn(listOf(0.3f), 0.7f), 0f)
    }

    @Test
    fun conMasPuntosEsLaMismaLinea() {
        assertEquals(listOf(0f, 0.5f, 1f, 0.75f, 0.5f), muestras(listOf(0f, 1f, 0.5f), 5))
    }

    @Test
    fun unaBarraVaDeNadaAEntera() {
        assertEquals(0.4f, aParte(0.4f), 0f)
        assertEquals(1f, aParte(1.3f), 0f)
        assertEquals(0f, aParte(-0.2f), 0f)
        assertEquals("cero entre cero", 0f, aParte(Float.NaN), 0f)
    }

    @Test
    fun soloAlVolverSeSaleDeLoUltimoQueSeVio() {
        val nav = Nav(Route.Inicio)
        UltimoVisto.apunta("barra", listOf(0.4f))
        UltimoVisto.apunta("cifra", "12,00 €")
        nav.go(Route.Presupuesto)
        assertNull("al abrir, todo sale puesto", UltimoVisto.antes("barra"))
        nav.back()
        assertEquals(listOf(0.4f), UltimoVisto.antes("barra"))
        assertEquals("12,00 €", UltimoVisto.textoAntes("cifra"))
        assertNull(UltimoVisto.antes("otra"))
        assertNull(UltimoVisto.antes(null))
        nav.reset(Route.Inicio)
        assertNull(UltimoVisto.antes("barra"))
    }

    /** En Prestado, el total y la lista que lo lleva dentro se llaman igual. Se vuelve con el dinero en camino. */
    @Test
    fun unaCifraYSuListaSePuedenLlamarIgual() {
        val importe = "120,00 €"
        val apuntaCifra = { UltimoVisto.apunta("prestado:IOwe", importe) }
        val apuntaLista = { UltimoVisto.apuntaVista("prestado:IOwe", "lista") }
        for (orden in listOf(listOf(apuntaCifra, apuntaLista), listOf(apuntaLista, apuntaCifra))) {
            UltimoVisto.olvida()
            orden.forEach { it() }
            UltimoVisto.volviendo = true
            val antes = cifraAlEntrar("60,00 €", "prestado:IOwe")
            assertEquals("la cifra espera con el importe de antes", importe, cifraPuesta("60,00 €", antes, espera = true))
            assertEquals("la lista no se funde", "lista", alEntrar("lista", "prestado:IOwe"))
            assertEquals("si ha cambiado, sí", "lista", alEntrar("vacia", "prestado:IOwe"))
        }
        UltimoVisto.olvida()
        assertEquals("se olvida con lo demás", "vacia", alEntrar("vacia", "prestado:IOwe"))
    }
}
