package com.savethemoney.android.ui

import com.savethemoney.android.R
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.MovementDraft
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Archivar y borrar con «Deshacer», según docs/decisiones/deshacer.md, con el servidor en memoria. Datos inventados. */
class DeshacerTest {
    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var sinRed = false

        /** Lo que se guarda llega, pero su respuesta se pierde. */
        var pierdeRespuesta = false

        /** Se guarda, pero no se puede volver a leer. */
        var sinLeer = false

        private fun <T> responde(valor: T): T = if (pierdeRespuesta) throw AppError.Network else valor
        override suspend fun accounts(householdId: String): List<Account> = if (sinRed) throw AppError.Network else real.accounts(householdId)
        override suspend fun goals(householdId: String): List<Goal> = if (sinRed || sinLeer) throw AppError.Network else real.goals(householdId)
        override suspend fun updateGoal(goal: Goal): Goal = if (sinRed) throw AppError.Network else responde(real.updateGoal(goal))
        override suspend fun addMovement(draft: MovementDraft, householdId: String) = responde(real.addMovement(draft, householdId))
    }

    private val hoy = LocalDate.of(2026, 12, 21)
    private val servidor = Servidor()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { hoy })
    private val deshacer get() = finance.deshacer
    private val meta get() = finance.planning.goals.single()

    private suspend fun conMeta() {
        finance.load()
        finance.planning.save(Goal("g1", "h", "Viaje", targetMinor = 100_000))
    }

    private suspend fun cuenta(): Account = finance.createAccount(AccountDraft("Corriente", openingMinor = 100_000))

    @Test
    fun archivarUnaCuentaYDeshacer() = runBlocking {
        finance.load()
        val cuenta = cuenta()
        finance.cambiaArchivado(cuenta)
        assertEquals(listOf(cuenta.id), finance.archivedAccounts.map { it.id })
        assertEquals(R.string.deshacer_cuenta_archivada, deshacer.texto)

        assertTrue(deshacer.deshace())
        assertTrue(finance.archivedAccounts.isEmpty())
        assertFalse(deshacer.hayAviso)
        assertFalse("repetirlo no hace nada", deshacer.deshace())
    }

    /** El aviso se lee una vez; uno nuevo, o que «Deshacer» falle, se vuelve a leer (ORC-513). */
    @Test
    fun cadaAvisoSeLeeUnaVez() = runBlocking {
        conMeta()
        finance.cambiaArchivado(meta)
        assertFalse(deshacer.leido)
        deshacer.leido = true
        servidor.sinRed = true
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.SinConexion, deshacer.fallo)
        assertFalse("el fallo es otro aviso", deshacer.leido)
        deshacer.leido = true
        deshacer.avisa(R.string.deshacer_cuenta_archivada)
        assertFalse(deshacer.leido)
    }

    /** Al archivar no llega la recarga: lo cargado no puede seguir diciendo que está sin archivar. */
    @Test
    fun deshacerAunqueFalleLaRecarga() = runBlocking {
        finance.load()
        val cuenta = cuenta()
        servidor.sinRed = true
        finance.cambiaArchivado(cuenta)
        assertEquals(listOf(cuenta.id), finance.archivedAccounts.map { it.id })
        assertTrue(deshacer.deshace())
        assertFalse(servidor.real.accounts("h").single().isArchived)
    }

    /** La fecha de archivo decide en qué meses cuenta: al deshacer vuelve la que tenía. */
    @Test
    fun deshacerUnaRecuperacionDejaLaFechaDeAntes() = runBlocking {
        finance.load()
        val hace = "2026-03-01T10:00:00Z"
        finance.updateAccount(cuenta().copy(archivedAt = hace))
        finance.cambiaArchivado(finance.archivedAccounts.single())
        assertTrue(finance.archivedAccounts.isEmpty())
        assertTrue(deshacer.deshace())
        assertEquals(hace, finance.archivedAccounts.single().archivedAt)
    }

    @Test
    fun recuperarTambienSeDeshace() = runBlocking {
        conMeta()
        finance.cambiaArchivado(meta)
        finance.cambiaArchivado(meta)
        assertFalse(meta.isArchived)
        assertEquals(R.string.deshacer_meta_recuperada, deshacer.texto)
        assertTrue(deshacer.deshace())
        assertTrue(meta.isArchived)
    }

    @Test
    fun siLoCambioOtroDispositivoNoSeToca() = runBlocking {
        conMeta()
        finance.cambiaArchivado(meta)
        servidor.real.updateGoal(meta.copy(name = "Viaje largo"))

        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
        assertNull("ya no se puede repetir", deshacer.texto)
        val guardada = servidor.real.goals("h").single()
        assertEquals("Viaje largo", guardada.name)
        assertTrue(guardada.isArchived)
    }

    @Test
    fun sinConexionSePuedeRepetir() = runBlocking {
        conMeta()
        finance.cambiaArchivado(meta)
        servidor.sinRed = true
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.SinConexion, deshacer.fallo)
        assertTrue(meta.isArchived)

        servidor.sinRed = false
        assertTrue(deshacer.deshace())
        assertFalse(meta.isArchived)
        assertFalse(deshacer.hayAviso)
    }

    @Test
    fun siSePierdeLaRespuestaNoLoDaPorCambiado() = runBlocking {
        conMeta()
        finance.cambiaArchivado(meta)
        servidor.pierdeRespuesta = true
        assertTrue("al volver a leer ya está deshecho", deshacer.deshace())
        assertFalse(meta.isArchived)
    }

    /** El servidor rechaza la versión porque ya está deshecho, y no se puede leer: no es que lo haya cambiado otro. */
    @Test
    fun sinPoderLeerNoDiceQueHaCambiado() = runBlocking {
        conMeta()
        finance.cambiaArchivado(meta)
        servidor.pierdeRespuesta = true
        servidor.sinLeer = true
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.SinConexion, deshacer.fallo)

        servidor.pierdeRespuesta = false
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.SinConexion, deshacer.fallo)
        assertNotNull("se puede repetir", deshacer.texto)

        servidor.sinLeer = false
        assertTrue(deshacer.deshace())
        assertFalse(meta.isArchived)
        assertFalse(deshacer.hayAviso)
    }

    @Test
    fun soloSeDeshaceLoUltimo() = runBlocking {
        conMeta()
        finance.cambiaArchivado(meta)
        val cuenta = cuenta()
        finance.cambiaArchivado(cuenta)
        assertTrue(deshacer.deshace())
        assertTrue(finance.archivedAccounts.isEmpty())
        assertTrue("lo anterior se queda", meta.isArchived)
    }

    @Test
    fun deshacerUnBorradoNoLoApuntaDosVeces() = runBlocking {
        finance.load()
        val cuenta = cuenta()
        finance.add(MovementDraft(cuenta.id, null, hoy, -450, "Café"))
        finance.delete(finance.recent.single())
        assertTrue(finance.recent.isEmpty())
        assertNotNull(deshacer.texto)

        servidor.pierdeRespuesta = true
        deshacer.deshace()
        servidor.pierdeRespuesta = false
        deshacer.deshace()
        assertEquals(listOf("Café"), servidor.real.movements("h", hoy, hoy).map { it.description })
    }
}
