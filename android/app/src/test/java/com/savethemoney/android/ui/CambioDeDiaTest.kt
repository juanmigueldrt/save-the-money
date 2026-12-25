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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/**
 * Un pago que se repite y cambia de día no vuelve a salir si ese mes ya está pagado (ORC-491). Los cargos los pone al día el
 * servidor en el mismo guardado (ORC-497): aquí, el servidor en memoria. La app solo los vuelve a leer. La regla, caso a caso,
 * está en `day_change.json`. Datos inventados.
 */
class CambioDeDiaTest {
    private class Servidor(val real: InMemoryFinance = InMemoryFinance(today = { LocalDate.of(2026, 12, 21) })) : FinanceService by real {
        var fallanCargos = false
        var fallaCambio = false
        var pierdeCambio = false

        override suspend fun recurringCharges(householdId: String) = if (fallanCargos) throw AppError.Network else real.recurringCharges(householdId)

        override suspend fun updateRecurring(series: RecurringSeries): RecurringSeries {
            if (fallaCambio) throw AppError.Network
            return real.updateRecurring(series).also { if (pierdeCambio) throw AppError.Network }
        }
    }

    private val hoy = LocalDate.of(2026, 12, 21)
    private val servidor = Servidor()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { hoy })
    private lateinit var cuenta: Account

    /** Un pago mensual del día 5 que pide confirmar desde el 1 de diciembre: el del 5 ya ha llegado. */
    private suspend fun prepara(pagado: Boolean) {
        cuenta = servidor.real.createAccount(AccountDraft("Cuenta"), "h")
        servidor.real.createRecurring(
            RecurringSeries("luz", "h", "Luz", RecurringKind.Essential, 6420, startsOn = "2026-12-05", pendingFrom = "2026-12-01"),
        )
        finance.load()
        if (pagado) finance.markPaid(finance.planning.schedule.month(YearMonth.of(2026, 12)).all.single(), cuenta.id)
    }

    private fun delMes(model: FinanceModel = finance) =
        model.planning.schedule.month(YearMonth.of(2026, 12)).all.map { it.due.dayOfMonth to it.status }

    private suspend fun alDia20() = finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-20"))

    private suspend fun cargos() = servidor.real.recurringCharges("h").associate { it.due.dayOfMonth to it.status }

    private suspend fun intenta(block: suspend () -> Unit): AppError? = try {
        block()
        null
    } catch (e: AppError) {
        e
    }

    /** El 5, pagado; el 20 de diciembre, no; el 20 de enero, sí. También en otro dispositivo, que no sabe nada del cambio. */
    @Test
    fun pagadoEsteMesNoVuelveASalir() = runBlocking {
        prepara(pagado = true)
        alDia20()
        assertEquals(listOf(5 to PaymentStatus.Paid), delMes())
        assertEquals(mapOf(5 to ChargeStatus.Confirmed, 20 to ChargeStatus.Skipped), cargos())
        assertTrue(finance.planning.schedule.month(YearMonth.of(2027, 1)).all.any { it.due == LocalDate.of(2027, 1, 20) })

        val otro = FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).apply { load() }
        assertEquals(listOf(5 to PaymentStatus.Paid), delMes(otro))
    }

    /** Pagado el 5 y movido al 28, que aún no ha llegado: el próximo es el de enero en todas partes (ORC-513). */
    @Test
    fun pagadoYMovidoNoSaleEnProximos() = runBlocking {
        prepara(pagado = true)
        finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-28", kind = RecurringKind.Subscription))
        val enero = LocalDate.of(2027, 1, 28)
        val agenda = finance.planning.schedule
        assertEquals(enero, agenda.nextDue(finance.planning.series.single()))
        assertEquals(enero, agenda.next?.due)
        assertEquals(enero, finance.planning.subscriptions.next?.next)
        assertEquals("de enero a noviembre: el de diciembre ya está pagado", 11 * 6420L, agenda.yearlyTotal(setOf(RecurringKind.Subscription)))
        assertEquals("Total al mes no cambia por pagarlo", 6420L, agenda.monthlyTotal(RecurringKind.Subscription))
    }

    @Test
    fun sinPagarYMovidoSiSaleEnProximos() = runBlocking {
        prepara(pagado = false)
        finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-28", kind = RecurringKind.Subscription))
        val dia = LocalDate.of(2026, 12, 28)
        assertEquals(dia, finance.planning.schedule.nextDue(finance.planning.series.single()))
        assertEquals(dia, finance.planning.subscriptions.next?.next)
        assertEquals(12 * 6420L, finance.planning.schedule.yearlyTotal(setOf(RecurringKind.Subscription)))
    }

    @Test
    fun sinPagarQuedaSoloElNuevo() = runBlocking {
        prepara(pagado = false)
        assertEquals(listOf(5 to PaymentStatus.Overdue), delMes())
        alDia20()
        assertEquals(listOf(20 to PaymentStatus.Overdue), delMes())
        assertEquals(ChargeStatus.Skipped, cargos()[5])
    }

    /** Pasa al 20 y vuelve al 5: el 5, pagado, y nada más. */
    @Test
    fun irYVolverDejaSoloElPagado() = runBlocking {
        prepara(pagado = true)
        alDia20()
        finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-05"))
        assertEquals(listOf(5 to PaymentStatus.Paid), delMes())
    }

    /** Sin pagar, del 5 al 20 y vuelta al 5: solo el 5, vencido. */
    @Test
    fun sinPagarIrYVolverNoLoEsconde() = runBlocking {
        prepara(pagado = false)
        alDia20()
        assertEquals(listOf(20 to PaymentStatus.Overdue), delMes())
        finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-05"))
        assertEquals(listOf(5 to PaymentStatus.Overdue), delMes())
        assertEquals(mapOf(5 to ChargeStatus.Pending, 20 to ChargeStatus.Skipped), cargos())
    }

    /** Otro dispositivo lo pagó y aquí no se ha leído: el servidor lo sabe, y la app lo lee después de guardar. */
    @Test
    fun loPagadoEnOtroDispositivoTambienCuenta() = runBlocking {
        prepara(pagado = false)
        val otro = FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).apply { load() }
        otro.markPaid(otro.planning.schedule.month(YearMonth.of(2026, 12)).all.single(), cuenta.id)
        alDia20()
        assertEquals(listOf(5 to PaymentStatus.Paid), delMes())
        assertEquals(ChargeStatus.Skipped, cargos()[20])
    }

    /** Si no se pueden volver a leer los cargos, el cambio se guarda igual: sale uno de más hasta la siguiente carga. */
    @Test
    fun sinLeerLosCargosSeGuardaYSeVeAlCargar() = runBlocking {
        prepara(pagado = true)
        servidor.fallanCargos = true
        assertEquals(null, intenta { alDia20() })
        assertEquals("2026-12-20", servidor.real.recurringSeries("h").single().startsOn)
        assertEquals(listOf(5 to PaymentStatus.Paid, 20 to PaymentStatus.Overdue), delMes())
        servidor.fallanCargos = false
        finance.load()
        assertEquals(listOf(5 to PaymentStatus.Paid), delMes())
    }

    /** El cambio llegó y se perdió la respuesta: el servidor ya lo hizo todo, y la app lo lee. */
    @Test
    fun siSePierdeLaRespuestaSeAcaba() = runBlocking {
        prepara(pagado = true)
        servidor.pierdeCambio = true
        assertEquals(AppError.Network, intenta { alDia20() })
        servidor.pierdeCambio = false
        assertEquals(ChargeStatus.Skipped, finance.planning.charges.single { it.due == LocalDate.of(2026, 12, 20) }.status)
        finance.load()
        assertEquals(listOf(5 to PaymentStatus.Paid), delMes())
        assertEquals(ChargeStatus.Skipped, cargos()[20])
    }

    /** El cambio no llegó: no se salta nada, ni al volver a cargar. */
    @Test
    fun siElCambioNoLlegaNoSeSaltaNada() = runBlocking {
        prepara(pagado = true)
        servidor.fallaCambio = true
        if (intenta { alDia20() } == null) fail("tenía que fallar")
        servidor.fallaCambio = false
        finance.load()
        assertEquals(listOf(5 to PaymentStatus.Paid), delMes())
        assertEquals(mapOf(5 to ChargeStatus.Confirmed), cargos())
    }
}
