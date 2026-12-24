package com.savethemoney.android.ui

import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.ui.screens.leerInteres
import com.savethemoney.android.ui.screens.pagoDeTarjeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class TarjetasTest {
    /** El pago sale de la cuenta y entra en la tarjeta, con la categoría de transferencia: así no cuenta como gasto ni como devolución. */
    @Test
    fun elPagoSaleDeLaCuentaYEntraEnLaTarjeta() {
        val dia = LocalDate.of(2026, 12, 21)
        val pago = pagoDeTarjeta("p", "nomina", Account("t", "h", "Tarjeta de diario", AccountKind.CreditCard), "transferencias", dia, 28_016)
        assertNull(pago.issue)
        val (sale, entra) = pago.legs
        assertEquals("nomina" to -28_016L, sale.accountId to sale.amountMinor)
        assertEquals("t" to 28_016L, entra.accountId to entra.amountMinor)
        assertEquals("Pago de Tarjeta de diario" to "Pago de la tarjeta", sale.description to entra.description)
        assertEquals(listOf("transferencias", "transferencias"), pago.legs.map { it.categoryId })
    }

    @Test
    fun elInteresVaDe0A60() {
        assertEquals(14.5, leerInteres("14,5")!!, 0.0)
        assertEquals(0.0, leerInteres("0")!!, 0.0)
        assertEquals(60.0, leerInteres("60")!!, 0.0)
        assertNull(leerInteres("60,01"))
        assertNull(leerInteres("140"))
        assertNull(leerInteres(""))
    }
}
