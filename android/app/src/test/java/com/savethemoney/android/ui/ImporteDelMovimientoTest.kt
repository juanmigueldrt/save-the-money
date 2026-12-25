package com.savethemoney.android.ui

import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.PaymentStatus
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Un recibo que llega por otro importe sale en Pagos por lo que salió de la cuenta (ORC-465). Datos inventados. */
class ImporteDelMovimientoTest {
    private val hoy = LocalDate.of(2026, 12, 21)
    private val servidor = InMemoryFinance()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { hoy })

    private fun delMes() = finance.planning.schedule.month(YearMonth.of(2026, 12))

    @Test
    fun pagadoSumaLoQueSalioDeLaCuenta() = runBlocking {
        val cuenta = servidor.createAccount(AccountDraft("Cuenta"), "h")
        servidor.createRecurring(
            RecurringSeries(
                "seguro", "h", "Seguro del hogar", RecurringKind.Essential, 4500, accountId = cuenta.id,
                startsOn = "2026-12-15", pendingFrom = "2026-12-01",
            ),
        )
        val recibo = servidor.addMovement(MovementDraft(cuenta.id, null, LocalDate.of(2026, 12, 16), -4600, "SEGURO HOGAR"), "h")
        finance.load()

        val pago = delMes().all.single()
        assertEquals("se empareja con el recibo", PaymentStatus.Paid, pago.status)
        assertEquals("y sale por lo que se cobró", -4600L, pago.amount)
        assertEquals("«Pagado» suma lo que salió de la cuenta", finance.balance(cuenta), delMes().paidTotal)

        // Si después cambia el importe del recibo, el pago cambia con él.
        servidor.updateMovement(servidor.movements("h", null, 10).single { it.id == recibo.id }.copy(amountMinor = -4700))
        finance.load()
        assertEquals(-4700L, delMes().all.single().amount)
        assertEquals(finance.balance(cuenta), delMes().paidTotal)
    }
}
