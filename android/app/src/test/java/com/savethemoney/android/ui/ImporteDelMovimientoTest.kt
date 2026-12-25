package com.savethemoney.android.ui

import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.ChargeStatus
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.PaymentStatus
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.TransferDraft
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Un recibo que llega por otro importe sale en Pagos por lo que salió de la cuenta (ORC-465). Datos inventados. */
class ImporteDelMovimientoTest {
    private val hoy = LocalDate.of(2026, 12, 21)
    private val servidor = InMemoryFinance()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { hoy })

    private fun delMes() = finance.planning.schedule.month(YearMonth.of(2026, 12))

    /** Un seguro previsto en 45 € el día 15 y su cuenta. */
    private suspend fun seguro(): String {
        val cuenta = servidor.createAccount(AccountDraft("Cuenta"), "h")
        servidor.createRecurring(
            RecurringSeries(
                "seguro", "h", "Seguro del hogar", RecurringKind.Essential, 4500, accountId = cuenta.id,
                startsOn = "2026-12-15", pendingFrom = "2026-12-01",
            ),
        )
        return cuenta.id
    }

    /** El recibo de 46 € ya emparejado con el cargo. */
    private suspend fun reciboEmparejado(): Movement {
        val cuenta = seguro()
        val recibo = servidor.addMovement(MovementDraft(cuenta, null, LocalDate.of(2026, 12, 16), -4600, "SEGURO HOGAR"), "h")
        finance.load()
        assertEquals(-4600L, delMes().all.single().amount)
        return finance.recent.single { it.id == recibo.id }
    }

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

    @Test
    fun cambiarElReciboEnLaAppCambiaElPagoSinRecargar() = runBlocking {
        val recibo = reciboEmparejado()
        val cargo = finance.planning.charges.single()

        finance.update(recibo.copy(amountMinor = -4700))
        assertEquals("Pagos lee el cargo que ha cambiado el servidor", -4700L, delMes().all.single().amount)
        assertEquals(servidor.recurringCharges("h"), finance.planning.charges)

        // Con la versión al día, «Deshacer» no dice que ha cambiado en otro dispositivo, y vuelve al previsto.
        finance.undoPaid(PaidCharge(cargo.id, recibo.id, finance.movement(recibo.id)?.updatedAt))
        val pago = delMes().all.single()
        assertNotEquals(PaymentStatus.Paid, pago.status)
        assertEquals(-4500L, pago.amount)
    }

    @Test
    fun borrarElReciboEnLaAppLeeElCargo() = runBlocking {
        val recibo = reciboEmparejado()

        finance.delete(recibo)
        assertEquals("el cargo, con la versión que ha dejado el servidor", servidor.recurringCharges("h"), finance.planning.charges)
    }

    /** «Deshacer» de un gasto que se emparejó solo: el cargo vuelve a su importe previsto y la app tiene la versión del servidor. */
    @Test
    fun deshacerUnGastoEmparejadoPorOtroImporteVuelveAlPrevisto() = runBlocking {
        val cuenta = seguro()
        finance.load()
        finance.add(MovementDraft(cuenta, null, LocalDate.of(2026, 12, 16), -4600, "SEGURO HOGAR", id = "recibo"))
        assertEquals("pagado por lo que salió de la cuenta", PaymentStatus.Paid to -4600L, delMes().all.single().let { it.status to it.amount })

        assertTrue(finance.deshacer.deshace())
        val pago = delMes().all.single()
        assertNotEquals(PaymentStatus.Paid, pago.status)
        assertEquals("vuelve al previsto", -4500L, pago.amount)
        assertEquals(servidor.recurringCharges("h"), finance.planning.charges)
    }

    @Test
    fun deshacerUnPagoAManoPorOtroImporteVuelveAlPrevisto() = runBlocking {
        val cuenta = seguro()
        finance.load()
        val item = finance.planning.pending.single()

        val movimiento = finance.planning.confirm(item, MovementDraft(cuenta, null, LocalDate.of(2026, 12, 16), -4600, "Seguro del hogar"))
        assertEquals("pagado por lo que salió de la cuenta", -4600L, delMes().all.single().amount)

        finance.undoPaid(PaidCharge(item.id, requireNotNull(movimiento).id, movimiento.updatedAt))
        val pago = delMes().all.single()
        assertNotEquals(PaymentStatus.Paid, pago.status)
        assertEquals("vuelve al previsto", -4500L, pago.amount)
    }

    @Test
    fun cambiarLaOtraPataDeUnaTransferenciaCambiaElPago() = runBlocking {
        val cuenta = seguro()
        val ahorro = servidor.createAccount(AccountDraft("Ahorro"), "h")
        finance.load()
        val patas = servidor.addTransfer(
            TransferDraft(
                id = "traspaso", fromAccountId = cuenta, toAccountId = ahorro.id, bookedOn = LocalDate.of(2026, 12, 16),
                amountMinor = 4600, fromDescription = "Seguro", toDescription = "Seguro",
            ),
            "h",
        )
        // El seguro se paga con la pata que sale de la cuenta.
        servidor.updateCharge(servidor.recurringCharges("h").single(), ChargeStatus.Confirmed, patas.single { it.accountId == cuenta }.id)
        finance.load()
        assertEquals(-4600L, delMes().all.single().amount)

        // Se cambia la otra pata, la que entra en el ahorro: la que paga cambia con ella, y el pago también.
        finance.update(finance.recent.single { it.accountId == ahorro.id }.copy(amountMinor = 4700))
        assertEquals(-4700L, delMes().all.single().amount)
        assertEquals(servidor.recurringCharges("h"), finance.planning.charges)
    }

    @Test
    fun borrarLaCuentaDelReciboLeeElCargo() = runBlocking {
        reciboEmparejado()

        finance.deleteAccount(finance.accounts.single())
        assertNull("el cargo se queda sin movimiento, como en la base", servidor.recurringCharges("h").single().transactionId)
        assertEquals("y la app lo lee con su versión nueva", servidor.recurringCharges("h"), finance.planning.charges)
    }
}
