package com.savethemoney.android.ui

import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.BudgetAlert
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.HabitSettings
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.Loan
import com.savethemoney.android.data.LoanDirection
import com.savethemoney.android.data.LoanReminders
import com.savethemoney.android.data.LoanStatus
import com.savethemoney.android.data.Notifier
import com.savethemoney.android.data.PlannedReminder
import com.savethemoney.android.data.TransferDraft
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.datosPrestado
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

/** Apuntar, devolver y deshacer un préstamo, con el servidor en memoria. Datos inventados. */
class PrestamosTest {
    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var sinRed = false

        /** El alta llega, pero su respuesta se pierde. */
        var pierdeRespuesta = false
        override suspend fun loans(householdId: String) = if (sinRed) throw AppError.Network else real.loans(householdId)
        override suspend fun createLoan(loan: Loan): Loan {
            val saved = real.createLoan(loan)
            if (pierdeRespuesta) throw AppError.Network
            return saved
        }
    }

    private class Avisos : Notifier {
        override var enabled = true
        override var budgetAlertsEnabled = true
        override var habits = HabitSettings()
        var prestamos = emptyList<PlannedReminder>()
        var veces = 0
        override fun replaceReminders(reminders: List<PlannedReminder>, prefix: String) {
            if (prefix != LoanReminders.PREFIX) return
            prestamos = reminders
            veces++
        }
        override fun hideAmounts() = Unit
        override fun budgetAlerts(alerts: List<BudgetAlert>) = Unit
    }

    private val hoy = LocalDate.of(2026, 12, 21)
    private val servidor = Servidor()
    private val avisos = Avisos()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { hoy }, notifier = avisos)
    private val modelo get() = finance.loans

    private fun prestamo(id: String = "l1", direction: LoanDirection = LoanDirection.OwedToMe, due: String? = "2026-12-31", remind: Boolean = true) =
        Loan(id, "h", direction, "Marta", 8_000, "2026-11-12", due, remind)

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
    fun devolverYDeshacer() = runBlocking {
        finance.load()
        val apuntado = modelo.save(prestamo())
        assertEquals(8_000L, modelo.book(LoanDirection.OwedToMe).total)
        assertEquals(listOf("2026-12-30"), avisos.prestamos.map { it.fireOn })

        val devuelto = modelo.settle(apuntado)
        assertEquals(LoanStatus.Settled, devuelto.status(hoy))
        assertEquals(hoy, devuelto.settledDay)
        assertEquals(0L, modelo.book(LoanDirection.OwedToMe).total)
        assertTrue("lo devuelto no avisa", avisos.prestamos.isEmpty())

        modelo.reopen(devuelto)
        assertEquals(listOf("l1"), modelo.book(LoanDirection.OwedToMe).open.map { it.id })
        assertEquals(1, avisos.prestamos.size)

        modelo.delete(modelo.loan("l1")!!)
        assertTrue(servidor.real.loans("h").isEmpty())
        assertTrue(avisos.prestamos.isEmpty())
    }

    /** El alta llegó sin que se supiera y, antes de repetir, se cambió la fecha: hay un solo préstamo, con lo último. */
    @Test
    fun repetirElAltaNoDuplicaYGuardaLoUltimo() = runBlocking {
        finance.load()
        servidor.pierdeRespuesta = true
        rechaza(AppError.Network.message) { modelo.save(prestamo()) }
        servidor.pierdeRespuesta = false
        val guardado = modelo.save(prestamo(due = "2027-01-10", remind = false))
        assertEquals("2027-01-10", guardado.dueOn)
        assertEquals(listOf(guardado), servidor.real.loans("h"))
        rechaza(TransferDraft.STORED_WITH_OTHER_DATA) { modelo.save(prestamo().copy(amountMinor = 1)) }
    }

    @Test
    fun siCambioEnOtroDispositivoAvisaYSeVeLoNuevo() = runBlocking {
        finance.load()
        val leido = modelo.save(prestamo())
        servidor.real.updateLoan(leido.copy(amountMinor = 9_000))
        rechaza(AppError.MovementChanged.message) { modelo.settle(leido) }
        assertEquals(9_000L, modelo.loan("l1")?.amountMinor)
        assertNull(modelo.loan("l1")?.settledOn)
    }

    @Test
    fun unaCargaFallidaNoTocaLosAvisosNiLosDemasDatos() = runBlocking {
        servidor.real.createLoan(prestamo())
        finance.load()
        val veces = avisos.veces
        servidor.sinRed = true
        finance.load()
        assertEquals(veces, avisos.veces)
        assertEquals("se quedan los que había", 1, modelo.loans.size)
        assertEquals(AppError.Network.message, modelo.error)
        assertNull("el resto carga igual", finance.error)
        assertTrue(datosPrestado(finance) is EstadoTarjeta.Lista)
    }

    @Test
    fun laTarjetaDistingueCargarFallarYVacio() = runBlocking {
        servidor.sinRed = true
        finance.load()
        assertEquals(EstadoTarjeta.Error, datosPrestado(finance))
        servidor.sinRed = false
        finance.load()
        assertEquals(EstadoTarjeta.Vacia, datosPrestado(finance))
        modelo.settle(modelo.save(prestamo()))
        assertEquals("con todo devuelto no queda nada que enseñar", EstadoTarjeta.Vacia, datosPrestado(finance))
    }

    @Test
    fun empezarDeCeroLosBorra() = runBlocking {
        finance.load()
        modelo.save(prestamo())
        finance.resetHousehold()
        assertTrue(modelo.loans.isEmpty())
        assertTrue(avisos.prestamos.isEmpty())
    }

    @Test
    fun loQueNoValeSeDiceAntesDeMandarlo() {
        assertNull(prestamo().issue)
        assertNotNull("sin importe", prestamo().copy(amountMinor = 0).issue)
        assertNotNull("sin nombre", prestamo().copy(person = "  ").issue)
        assertNull("60 letras", prestamo().copy(person = "😀".repeat(60)).issue)
        assertNotNull("61 letras", prestamo().copy(person = "a".repeat(61)).issue)
        assertNotNull("acordado antes de prestarlo", prestamo(due = "2026-11-11").issue)
        assertNotNull("avisar sin fecha", prestamo(due = null).issue)
        assertNull(prestamo(due = null, remind = false).issue)
    }

    @Test
    fun soloAvisaElDiaAntesDeLoPendiente() {
        val avisos = LoanReminders.plan(
            listOf(
                prestamo("manana", LoanDirection.IOwe, "2026-12-22"),
                prestamo("hoy", due = "2026-12-21"),
                prestamo("sin aviso", remind = false),
                prestamo("devuelto").copy(settledOn = "2026-12-01"),
                prestamo("lejos", due = "2027-06-01"),
                prestamo("bien"),
            ),
            hoy,
        )
        assertEquals(listOf("2026-12-21", "2026-12-30"), avisos.map { it.fireOn })
        assertEquals(listOf("Mañana: devolver a Marta", "Mañana: Marta te devuelve"), avisos.map { it.title })
        assertTrue(avisos.all { it.hour == 9 && it.id.startsWith(LoanReminders.PREFIX) })
    }
}
