package com.savethemoney.android.ui

import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ChargeStatus
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.PaymentStatus
import com.savethemoney.android.data.RecurringCharge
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
        var pierdeConfirmacion = false
        var fallaSaltar = false
        override suspend fun updateCharge(charge: RecurringCharge, status: ChargeStatus, transactionId: String?) =
            if (fallaSaltar && status == ChargeStatus.Skipped) throw AppError.Network else real.updateCharge(charge, status, transactionId)

        override suspend fun deleteMovement(movementId: String) = if (fallaBorrar) throw AppError.Network else real.deleteMovement(movementId)
        override suspend fun recurringCharges(householdId: String) = if (fallanCargos) throw AppError.Network else real.recurringCharges(householdId)

        override suspend fun confirmCharge(chargeId: String, draft: MovementDraft) =
            real.confirmCharge(chargeId, draft).also { if (pierdeConfirmacion) throw AppError.Network }

        suspend fun deEsteMes() = real.movements("h", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))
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

        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        assertEquals("lleva la fecha de hoy, no la de un día que no ha llegado", hoy, servidor.deEsteMes().single { it.id == paid.movementId }.day)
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
        finance.markPaid(vencido, cuenta.id)
        assertEquals(LocalDate.of(2026, 12, 18), servidor.deEsteMes().single().day)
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

    /** Otro dispositivo lo emparejó con un movimiento importado, igual en todo: está pagado, pero no se ofrece borrarlo. */
    @Test
    fun siYaLoEmparejoUnoImportadoNoSePuedeDeshacer() = runBlocking {
        prepara(serie("Luz", "2026-12-18"))
        val visto = delMes().single()
        servidor.real.importMovements(listOf(MovementDraft(cuenta.id, null, LocalDate.of(2026, 12, 18), -6420, "Luz", importHash = "huella")), "h")
        FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).load()
        assertEquals("lo empareja el otro dispositivo", ChargeStatus.Confirmed, cargos().single().status)

        assertNull(finance.markPaid(visto, cuenta.id))
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertEquals("huella", servidor.deEsteMes().single().importHash)
        assertEquals(-6420L, finance.balance(cuenta))
    }

    /** Lo mismo con uno apuntado a mano en otro día y con otro concepto. */
    @Test
    fun siYaLoEmparejoOtroMovimientoNoSePuedeDeshacer() = runBlocking {
        prepara(serie("Luz", "2026-12-18"))
        val visto = delMes().single()
        servidor.real.addMovement(MovementDraft(cuenta.id, null, LocalDate.of(2026, 12, 19), -6420, "Recibo"), "h")
        FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).load()

        assertNull(finance.markPaid(visto, cuenta.id))
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertEquals("Recibo", servidor.deEsteMes().single().description)
    }

    @Test
    fun siDeshacerNoBorraElMovimientoSigueComoPagado() = runBlocking {
        prepara(serie("Luz", "2026-12-21"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        servidor.fallaBorrar = true
        try {
            finance.undoPaid(paid)
            fail("tenía que fallar")
        } catch (e: AppError) {
            assertEquals(AppError.Network, e)
        }
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertEquals(paid.movementId, cargos().single().transactionId)
    }

    /** Sin conexión a mitad de «Deshacer», con el pago adelantado (no se empareja solo): volver a pagarlo no lo apunta dos veces. */
    @Test
    fun deshacerAMediasYVolverAPagarNoDuplica() = runBlocking {
        prepara(serie("Luz", "2026-12-30"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        servidor.fallaBorrar = true
        val errores = mutableListOf<AppError>()
        suspend fun intenta(block: suspend () -> Unit) = try {
            block()
        } catch (e: AppError) {
            errores += e
        }
        intenta { finance.undoPaid(paid) }
        assertEquals(PaymentStatus.Scheduled, delMes().single().status)
        intenta { finance.markPaid(delMes().single(), cuenta.id) }
        assertEquals("no se paga otra vez si el movimiento sigue ahí", listOf<AppError>(AppError.Network, AppError.Network), errores)
        assertEquals(1, servidor.deEsteMes().size)

        servidor.fallaBorrar = false
        finance.markPaid(delMes().single(), cuenta.id)
        assertEquals(1, servidor.deEsteMes().size)
        assertEquals(-6420L, finance.balance(cuenta))
    }

    /** El pago llegó y se perdió la respuesta: repetirlo lo da por pagado, sin error y sin otro movimiento. */
    @Test
    fun repetirUnPagoQueYaLlegoLoDaPorPagado() = runBlocking {
        prepara(serie("Luz", "2026-12-23"))
        servidor.pierdeConfirmacion = true
        servidor.fallanCargos = true
        try {
            finance.markPaid(delMes().single(), cuenta.id)
            fail("tenía que fallar")
        } catch (e: AppError) {
            assertEquals(AppError.Network, e)
        }
        servidor.pierdeConfirmacion = false
        servidor.fallanCargos = false
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        assertEquals(PaymentStatus.Paid, delMes().single().status)
        assertEquals(paid.movementId, servidor.deEsteMes().single().id)
    }

    @Test
    fun unPagoDeUnaVezYaPagadoSigueEstandoloAlCambiarDeDia() = runBlocking {
        prepara(serie("Matrícula", "2026-12-22", "2026-12-22"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-28", endsOn = "2026-12-28"))
        val pago = delMes().single()
        assertEquals(LocalDate.of(2026, 12, 28), pago.due)
        assertEquals(PaymentStatus.Paid, pago.status)
        assertEquals(paid.movementId, pago.charge?.transactionId)
        assertEquals(1, servidor.deEsteMes().size)
    }

    /** Se corta al cambiarlo de día, con el cargo nuevo ya pagado y el anterior sin saltar: al volver a cargar queda uno. */
    @Test
    fun siSeCortaAlCambiarDeDiaUnPagoYaPagadoSeReparaAlCargar() = runBlocking {
        prepara(serie("Matrícula", "2026-12-22", "2026-12-22"))
        val paid = finance.markPaid(delMes().single(), cuenta.id)!!
        servidor.fallaSaltar = true
        finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-28", endsOn = "2026-12-28"))
        assertEquals("los dos con el mismo movimiento", listOf(paid.movementId, paid.movementId), cargos().map { it.transactionId })

        servidor.fallaSaltar = false
        finance.load()
        val pago = delMes().single()
        assertEquals(LocalDate.of(2026, 12, 28), pago.due)
        assertEquals(PaymentStatus.Paid, pago.status)
        assertEquals(paid.movementId, pago.charge?.transactionId)
        assertEquals(1, servidor.deEsteMes().size)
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
