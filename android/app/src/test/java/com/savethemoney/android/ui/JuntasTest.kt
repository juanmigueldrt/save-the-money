package com.savethemoney.android.ui

import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CircleKind
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.SavingsCircle
import com.savethemoney.android.data.TransferDraft
import com.savethemoney.android.ui.components.turnosQueCaben
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.datosAhorro
import com.savethemoney.android.ui.panel.datosJunta
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

/** Crear una junta, aportar, cobrar y archivar, con el servidor en memoria. Datos inventados. */
class JuntasTest {
    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var sinRed = false

        /** El alta llega, pero su respuesta se pierde. */
        var pierdeRespuesta = false
        override suspend fun circleContributions(householdId: String) = if (sinRed) throw AppError.Network else real.circleContributions(householdId)
        override suspend fun createSavingsCircle(circle: SavingsCircle): SavingsCircle {
            val saved = real.createSavingsCircle(circle)
            if (pierdeRespuesta) throw AppError.Network
            return saved
        }
    }

    private val hoy = LocalDate.of(2026, 12, 21)
    private val servidor = Servidor()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { hoy })
    private val modelo get() = finance.circles

    private val bote = SavingsCircle("j1", "h", "Viaje", CircleKind.Pot, startsOn = "2026-10-01", myTargetMinor = 20_000)
    private val turnos = SavingsCircle("j2", "h", "Oficina", CircleKind.Rotating, startsOn = "2026-12-05", contributionMinor = 5_000, turns = listOf("Tú", "Nora"), myTurn = 1)

    private suspend fun rechaza(esperado: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: AppError) {
            assertEquals(esperado, e.message)
            return
        }
        fail("tenía que fallar: $esperado")
    }

    @Test
    fun aportarYBorrar() = runBlocking {
        finance.load()
        val junta = modelo.save(bote)
        modelo.contribute("k1", junta, 5_000, hoy)
        modelo.contribute("k1", junta, 5_000, hoy)
        assertEquals("repetir el mismo aporte no lo duplica", 5_000L, modelo.progress(junta).put)
        rechaza(TransferDraft.STORED_WITH_OTHER_DATA) { modelo.contribute("k1", junta, 6_000, hoy) }

        val aporte = modelo.contributions.single()
        modelo.delete(aporte)
        assertEquals(0L, modelo.progress(junta).put)
        modelo.restore(aporte)
        modelo.restore(aporte)
        assertEquals("«Deshacer» lo devuelve una sola vez", listOf(aporte), servidor.real.circleContributions("h"))
        assertEquals(5_000L, modelo.progress(junta).put)
        modelo.delete(aporte)

        modelo.contribute("k2", junta, 1_000, hoy)
        modelo.delete(junta)
        assertTrue(servidor.real.savingsCircles("h").isEmpty())
        assertTrue("sus aportes se van con ella", servidor.real.circleContributions("h").isEmpty())
        assertTrue(modelo.contributions.isEmpty())
    }

    @Test
    fun cobrarYDeshacer() = runBlocking {
        finance.load()
        val junta = modelo.save(turnos)
        assertTrue(modelo.progress(junta).awaitsPayout)
        val cobrada = modelo.setReceived(junta, true)
        assertEquals(hoy, cobrada.receivedDay)
        assertTrue(!modelo.progress(cobrada).awaitsPayout)
        assertNull(modelo.setReceived(cobrada, false).receivedDay)
    }

    /** El alta llegó sin que se supiera y, antes de repetir, se cambió algo: hay una sola junta, con lo último. */
    @Test
    fun repetirElAltaNoDuplicaYGuardaLoUltimo() = runBlocking {
        finance.load()
        servidor.pierdeRespuesta = true
        rechaza(AppError.Network.message) { modelo.save(bote) }
        servidor.pierdeRespuesta = false
        val guardada = modelo.save(bote.copy(myTargetMinor = 30_000, people = 4))
        assertEquals(30_000L, guardada.myTargetMinor)
        assertEquals(listOf(guardada), servidor.real.savingsCircles("h"))
    }

    @Test
    fun siCambioEnOtroDispositivoAvisaYSeVeLoNuevo() = runBlocking {
        finance.load()
        val leida = modelo.save(bote)
        servidor.real.updateSavingsCircle(leida.copy(name = "Viaje largo"))
        rechaza(AppError.MovementChanged.message) { modelo.setArchived(leida, true) }
        assertEquals("Viaje largo", modelo.circle("j1")?.name)
    }

    /** Sin los aportes, una junta diría que no se ha puesto nada: no se enseña a medias. */
    @Test
    fun unaCargaAMediasNoSeEnsena() = runBlocking {
        servidor.real.createSavingsCircle(bote)
        servidor.sinRed = true
        finance.load()
        assertTrue(!modelo.isLoaded && modelo.circles.isEmpty())
        assertEquals(EstadoTarjeta.Error, datosJunta(finance, CircleKind.Pot))
        assertNull("el resto carga igual", finance.error)
        servidor.sinRed = false
        finance.load()
        assertTrue(datosJunta(finance, CircleKind.Pot) is EstadoTarjeta.Lista)
        assertEquals(EstadoTarjeta.Vacia, datosJunta(finance, CircleKind.Rotating))
    }

    @Test
    fun lasReglasSeDicenAntesDeGuardar() {
        assertNull(bote.issue)
        assertNull(turnos.issue)
        assertEquals("Ponle un nombre a la junta.", bote.copy(name = " ").issue)
        assertEquals("Indica cuánto pones tú en total.", bote.copy(myTargetMinor = null).issue)
        assertEquals("Una junta es de 2 a 50 personas.", bote.copy(people = 1).issue)
        assertEquals("Una junta es de 2 a 50 personas.", turnos.copy(turns = listOf("Tú")).issue)
        assertEquals("Falta el nombre de alguna persona.", turnos.copy(turns = listOf("Tú", " ")).issue)
        assertEquals("Indica cuál es tu turno.", turnos.copy(myTurn = 3).issue)
    }

    @Test
    fun lasArchivadasVanAparteYLasCompletasAlFinal() = runBlocking {
        finance.load()
        val completa = modelo.save(bote.copy(id = "a", name = "Abril", myTargetMinor = 100))
        modelo.contribute("k", completa, 100, hoy)
        modelo.save(bote)
        modelo.setArchived(modelo.save(turnos), true)
        assertEquals(listOf("Viaje", "Abril"), modelo.active.map { it.circle.name })
        assertEquals(listOf("Oficina"), modelo.archived.map { it.circle.name })
        assertEquals("Viaje", (datosJunta(finance, CircleKind.Pot) as EstadoTarjeta.Lista).datos.circle.name)
    }

    @Test
    fun laTarjetaAhorroPideUnaMeta() = runBlocking {
        finance.load()
        modelo.save(bote)
        assertEquals("sin metas, aunque haya juntas", EstadoTarjeta.Vacia, datosAhorro(finance))
        finance.planning.save(Goal("m1", "h", "Vacaciones", targetMinor = 120_000, startingMinor = 68_400))
        val datos = (datosAhorro(finance) as EstadoTarjeta.Lista).datos
        assertEquals(57, datos.goals.single().percent)
        assertEquals("j1", datos.pot?.circle?.id)
    }

    @Test
    fun elTurnoEnCursoSiempreSeVe() {
        assertEquals(1..4, turnosQueCaben(4, 0, 5))
        assertEquals(1..5, turnosQueCaben(12, 0, 5))
        assertEquals(5..9, turnosQueCaben(12, 7, 5))
        assertEquals(8..12, turnosQueCaben(12, 12, 5))
    }
}
