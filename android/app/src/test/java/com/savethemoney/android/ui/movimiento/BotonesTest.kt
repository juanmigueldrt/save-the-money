package com.savethemoney.android.ui.movimiento

import com.savethemoney.android.data.AppError
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.sitiosDeDestinos
import com.savethemoney.android.ui.fallosDeCampo
import com.savethemoney.android.ui.noVale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lo que los botones, las hojas y la barra deciden sin pantalla. */
class BotonesTest {
    @Test
    fun loQueFaltaVaEnSuCampo() = runBlocking {
        val action = Action(this)
        action.run { noVale("Escribe un importe", "importe") }
        yield()
        assertEquals("importe", action.campo)
        assertEquals("Escribe un importe", action.error)
        assertNull("no se repite encima del botón", action.fallo)
        assertFalse("repetir lo mismo no lo arregla", action.repetible)
        assertFalse(action.busy)
    }

    @Test
    fun elMismoCampoMalVuelveALlevarHastaEl() = runBlocking {
        val action = Action(this)
        val antes = fallosDeCampo
        repeat(2) {
            action.run { noVale("Escribe un importe", "importe") }
            yield()
        }
        assertEquals("una vez por intento", antes + 2, fallosDeCampo)
        action.run { throw AppError.Network }
        yield()
        assertEquals("sin campo no hay adónde ir", antes + 2, fallosDeCampo)
    }

    @Test
    fun guardarConLaTeclaLoEnsenaElBoton() = runBlocking {
        val sigue = CompletableDeferred<Unit>()
        var veces = 0
        val action = Action(this)
        val guarda = {
            action.run {
                veces++
                sigue.await()
            }
        }
        action.conTecla(guarda)
        assertTrue(action.busy)
        assertTrue("el botón lo recoge", action.porTecla)
        action.porTecla = false
        action.conTecla(guarda)
        assertFalse("otra vez mientras guarda no hace nada", action.porTecla)
        sigue.complete(Unit)
        yield()
        yield()
        assertEquals(1, veces)
        // Si lo escrito no deja ni intentarlo, tampoco hay nada que enseñar.
        action.conTecla { }
        assertFalse(action.porTecla)
    }

    @Test
    fun sinRedSePuedeRepetir() = runBlocking {
        var veces = 0
        val action = Action(this)
        action.run { if (++veces == 1) throw AppError.Network }
        yield()
        assertEquals(AppError.Network.message, action.fallo)
        assertTrue(action.repetible)
        action.repite()
        yield()
        assertEquals(2, veces)
        assertNull(action.error)
    }

    @Test
    fun elBotonEnsenaQueEstaGuardadoAntesDeVolver() = runBlocking {
        val nav = Nav(listOf(Route.Inicio, Route.Presupuesto))
        val sigue = CompletableDeferred<Unit>()
        lateinit var action: Action
        coroutineScope {
            action = Action(this)
            action.run {
                sigue.await()
                action.cierra(nav)
            }
            yield()
            assertFalse(action.hecho)
            sigue.complete(Unit)
            yield()
            yield()
            assertTrue(action.hecho)
            assertEquals("aún se ve el ✓", Route.Presupuesto, nav.current)
        }
        assertEquals(Route.Inicio, nav.current)
        assertTrue("se va con él puesto", action.hecho)
    }

    @Test
    fun siYaSeHaSalidoNoVuelveOtraVezAtras() = runBlocking {
        val nav = Nav(listOf(Route.Inicio, Route.Movimientos, Route.Presupuesto))
        coroutineScope {
            val action = Action(this)
            action.run { action.cierra(nav) }
            yield()
            nav.back()
        }
        assertEquals(Route.Movimientos, nav.current)
    }

    @Test
    fun laHojaSeCierraAlBajarlaBastanteOAlLanzarla() {
        assertFalse(seCierraAlSoltar(bajada = 100f, alto = 1000, velocidad = 0f))
        assertTrue(seCierraAlSoltar(bajada = 301f, alto = 1000, velocidad = 0f))
        assertTrue(seCierraAlSoltar(bajada = 20f, alto = 1000, velocidad = 700f))
        assertFalse("hacia arriba, no", seCierraAlSoltar(bajada = 20f, alto = 1000, velocidad = -700f))
    }

    @Test
    fun elDestinoAbiertoSeLlevaSuAnchoYLosDemasSeReparten() {
        val abiertos = List(4) { 120f }
        assertEquals(
            listOf(0f to 120f, 132f to 48f, 192f to 48f, 252f to 48f),
            sitiosDeDestinos(300f, 48f, abiertos, listOf(1f, 0f, 0f, 0f)),
        )
        // A mitad de camino no se sale ni se pisan.
        val aMedias = sitiosDeDestinos(300f, 48f, abiertos, listOf(0.5f, 0.5f, 0f, 0f))
        assertEquals(300f, aMedias.last().let { it.first + it.second }, 0.01f)
        assertTrue(aMedias.zipWithNext().all { (a, b) -> a.first + a.second <= b.first })
    }

    @Test
    fun laPastillaSaleDelDestinoDeAntes() {
        val nav = Nav(Route.Inicio)
        nav.tab(Tab.Pagos)
        assertEquals(Tab.entries.first { it.route == Route.Inicio }, nav.tabAnterior)
        assertEquals(Tab.Pagos, nav.tab)
        nav.go(Route.Presupuesto)
        assertEquals(Tab.Pagos, nav.tabAnterior)
        assertNull(nav.tab)
    }
}
