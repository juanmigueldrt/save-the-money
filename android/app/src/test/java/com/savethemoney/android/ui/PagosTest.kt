package com.savethemoney.android.ui

import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ChargeStatus
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.PaymentStatus
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.ScheduledPayment
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.datosPagos
import com.savethemoney.android.ui.panel.semanasDe
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Marcar un pago como pagado, deshacerlo y los pagos de una vez, con el servidor en memoria. Datos inventados. */
class PagosTest {
    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var fallaBorrar = false
        var fallanCargos = false
        override suspend fun deleteMovement(movementId: String) = if (fallaBorrar) throw AppError.Network else real.deleteMovement(movementId)
        override suspend fun recurringCharges(householdId: String) = if (fallanCargos) throw AppError.Network else real.recurringCharges(householdId)
    }

    private val hoy = LocalDate.of(2026, 12, 21)
    private val servidor = Servidor()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { hoy })
    private lateinit var cuenta: Account

    private suspend fun prepara(vararg series: RecurringSeries) {
        cuenta = servidor.real.createAccount(AccountDraft("Cuenta"), "h")
        series.forEach { servidor.real.createRecurring(it) }
        finance.load()
    }

    private fun serie(nombre: String, empieza: String, termina: String? = null, desde: String = "2026-12-01") =
        RecurringSeries("", "h", nombre, RecurringKind.Essential, 6420, startsOn = empieza, endsOn = termina, pendingFrom = desde)

    private fun delMes(): List<ScheduledPayment> = finance.planning.schedule.month(YearMonth.of(2026, 12)).all
    private suspend fun cargos() = servidor.real.recurringCharges("h")

    @Test
    fun marcarAntesDeSuDiaApuntaElMovimientoHoyYSeDeshace() = runBlocking {
        prepara(serie("Luz", "2026-12-23"))
        assertEquals(PaymentStatus.Due, delMes().single().status)

        val paid = finance.markPaid(delMes().single(), cuenta.id)
        assertEquals("lleva la fecha de hoy, no la de un día que no ha llegado", hoy, paid.movement.day)
        assertEquals(-6420L, finance.balance(cuenta))
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertTrue("ya no está entre los próximos", finance.planning.upcoming.none { it.due == LocalDate.of(2026, 12, 23) })

        finance.undoPaid(paid)
        assertEquals(0L, finance.balance(cuenta))
        assertEquals(PaymentStatus.Due, delMes().single().status)
        assertTrue("un cargo que no ha llegado no pide confirmación", finance.planning.pending.isEmpty())

        finance.markPaid(delMes().single(), cuenta.id)
        assertEquals("repetir no crea otro cargo", 1, cargos().size)
        assertEquals(-6420L, finance.balance(cuenta))
    }

    @Test
    fun loVencidoSeApuntaConSuFecha() = runBlocking {
        prepara(serie("Comunidad", "2026-12-18"))
        val vencido = delMes().single()
        assertEquals(PaymentStatus.Overdue, vencido.status)
        assertEquals(LocalDate.of(2026, 12, 18), finance.markPaid(vencido, cuenta.id).movement.day)
        assertTrue(finance.planning.pending.isEmpty())
    }

    /** Otro dispositivo lo pagó mientras este lo tenía delante: no se paga dos veces y se ve lo que hay. */
    @Test
    fun siYaLoPagoOtroDispositivoNoSeDuplica() = runBlocking {
        prepara(serie("Luz", "2026-12-23"))
        val visto = delMes().single()
        FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).apply { load() }.markPaid(visto, cuenta.id)
        try {
            finance.markPaid(visto, cuenta.id)
            fail("tenía que fallar")
        } catch (e: AppError) {
            assertEquals(AppError.MovementChanged, e)
        }
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertEquals(-6420L, servidor.real.balances("h")[cuenta.id])
    }

    @Test
    fun siDeshacerNoBorraElMovimientoSigueComoPagado() = runBlocking {
        prepara(serie("Luz", "2026-12-21"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)
        servidor.fallaBorrar = true
        try {
            finance.undoPaid(paid)
            fail("tenía que fallar")
        } catch (e: AppError) {
            assertEquals(AppError.Network, e)
        }
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertEquals(paid.movement.id, cargos().single().transactionId)
    }

    @Test
    fun unPagoDeUnaVezSoloSaleUnDiaYAlMoverloNoSeRepite() = runBlocking {
        prepara(serie("Matrícula", "2026-12-18", "2026-12-18"))
        val serie = finance.planning.series.single()
        assertTrue(serie.isOneOff)
        assertEquals(1, delMes().size)
        assertNull(serie.nextDue(hoy))

        finance.planning.save(serie.copy(startsOn = "2026-12-30", endsOn = "2026-12-30"))
        assertEquals(listOf(LocalDate.of(2026, 12, 30)), delMes().map { it.due })
        assertTrue(finance.planning.pending.isEmpty())
        assertEquals(listOf(ChargeStatus.Skipped), cargos().map { it.status })
    }

    @Test
    fun laTarjetaDistingueVaciaErrorYLista() = runBlocking {
        prepara()
        assertEquals(EstadoTarjeta.Vacia, datosPagos(finance))
        finance.planning.save(serie("Luz", "2026-12-23").copy(id = "s1"))
        val datos = (datosPagos(finance) as EstadoTarjeta.Lista).datos
        assertEquals(-6420L, datos.month.openTotal)
        assertEquals(-6420L, datos.week.openTotal)
        assertEquals("Luz", datos.next?.series?.name)
        assertEquals(0, datos.overdue)
    }

    /** Sin los cargos, lo ya pagado parecería vencido: es mejor decir que no llegan. */
    @Test
    fun sinLosCargosEsError() = runBlocking {
        servidor.fallanCargos = true
        prepara(serie("Luz", "2026-12-18"))
        assertEquals(EstadoTarjeta.Error, datosPagos(finance))
    }

    @Test
    fun lasSemanasVanDeLunesADomingo() {
        val diciembre = semanasDe(YearMonth.of(2026, 12))
        assertEquals(5, diciembre.size)
        assertNull(diciembre[0][0])
        assertEquals(LocalDate.of(2026, 12, 1), diciembre[0][1])
        assertTrue(diciembre.all { it.size == 7 })
        assertEquals("seis filas", 6, semanasDe(YearMonth.of(2026, 8)).size)
        assertEquals("21 a 27 dic", Fechas.semana(LocalDate.of(2026, 12, 21)))
        assertEquals("28 dic a 3 ene", Fechas.semana(LocalDate.of(2026, 12, 28)))
    }
}
