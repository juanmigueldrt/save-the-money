package com.savethemoney.android.ui

import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ChargeStatus
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.PaymentStatus
import com.savethemoney.android.data.RecurringCharge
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
 * Un pago que se repite y cambia de día no vuelve a salir si ese mes ya está pagado (ORC-491), con el servidor en memoria y
 * cortado en cada paso. La regla, caso a caso, está en `day_change.json`. Datos inventados.
 */
class CambioDeDiaTest {
    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var fallanCargos = false
        var fallaCrearCargo = false
        var fallaSaltar = false
        var fallaCambio = false
        var pierdeCambio = false

        override suspend fun recurringCharges(householdId: String) = if (fallanCargos) throw AppError.Network else real.recurringCharges(householdId)
        override suspend fun createCharges(charges: List<RecurringCharge>) = if (fallaCrearCargo) throw AppError.Network else real.createCharges(charges)
        override suspend fun updateCharge(charge: RecurringCharge, status: ChargeStatus, transactionId: String?) =
            if (fallaSaltar && status == ChargeStatus.Skipped) throw AppError.Network else real.updateCharge(charge, status, transactionId)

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

    /**
     * Sin pagar, del 5 al 20 y vuelta al 5: solo el 5, vencido. Cortado al saltar el 20, sale uno de más, nunca uno de menos,
     * y se acaba al volver a cargar.
     */
    @Test
    fun sinPagarIrYVolverNoLoEsconde() = runBlocking {
        prepara(pagado = false)
        alDia20()
        assertEquals(listOf(20 to PaymentStatus.Overdue), delMes())
        servidor.fallaSaltar = true
        finance.planning.save(finance.planning.series.single().copy(startsOn = "2026-12-05"))
        assertEquals(listOf(5 to PaymentStatus.Overdue, 20 to PaymentStatus.Overdue), delMes())
        servidor.fallaSaltar = false
        finance.load()
        assertEquals(listOf(5 to PaymentStatus.Overdue), delMes())
        assertEquals(mapOf(5 to ChargeStatus.Pending, 20 to ChargeStatus.Skipped), cargos())
    }

    /** Otro dispositivo lo pagó y aquí no se ha leído: antes de guardar se vuelven a leer los cargos. */
    @Test
    fun loPagadoEnOtroDispositivoTambienCuenta() = runBlocking {
        prepara(pagado = false)
        val otro = FinanceModel(Household("h", "Casa"), servidor, today = { hoy }).apply { load() }
        otro.markPaid(otro.planning.schedule.month(YearMonth.of(2026, 12)).all.single(), cuenta.id)
        alDia20()
        assertEquals(listOf(5 to PaymentStatus.Paid), delMes())
        assertEquals(ChargeStatus.Skipped, cargos()[20])
    }

    /** Sin poder leer los cargos no se cambia: no se sabe si ya está pagado. */
    @Test
    fun sinLeerLosCargosNoSeCambia() = runBlocking {
        prepara(pagado = true)
        servidor.fallanCargos = true
        assertEquals(AppError.Network, intenta { alDia20() })
        servidor.fallanCargos = false
        assertEquals("2026-12-05", servidor.real.recurringSeries("h").single().startsOn)
    }

    /** Cortado al crear el cargo del día nuevo o al saltarlo: sale por pagar, y se acaba al volver a cargar. */
    @Test
    fun cortadoAlCrearOAlSaltarSeAcabaAlCargar() = runBlocking {
        for ((nombre, corta) in listOf<Pair<String, (Servidor, Boolean) -> Unit>>(
            "al crear el cargo" to { s, falla -> s.fallaCrearCargo = falla },
            "al saltarlo" to { s, falla -> s.fallaSaltar = falla },
        )) {
            val s = Servidor()
            val model = FinanceModel(Household("h", "Casa"), s, today = { hoy })
            val c = s.real.createAccount(AccountDraft("Cuenta"), "h")
            s.real.createRecurring(RecurringSeries("luz", "h", "Luz", RecurringKind.Essential, 6420, startsOn = "2026-12-05", pendingFrom = "2026-12-01"))
            model.load()
            model.markPaid(model.planning.schedule.month(YearMonth.of(2026, 12)).all.single(), c.id)
            corta(s, true)
            model.planning.save(model.planning.series.single().copy(startsOn = "2026-12-20"))
            assertEquals(nombre, listOf(5 to PaymentStatus.Paid, 20 to PaymentStatus.Overdue), delMes(model))
            corta(s, false)
            model.load()
            assertEquals(nombre, listOf(5 to PaymentStatus.Paid), delMes(model))
        }
    }

    /** El cambio llegó y se perdió la respuesta: se acaba igual. */
    @Test
    fun siSePierdeLaRespuestaSeAcaba() = runBlocking {
        prepara(pagado = true)
        servidor.pierdeCambio = true
        assertEquals(AppError.Network, intenta { alDia20() })
        servidor.pierdeCambio = false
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
