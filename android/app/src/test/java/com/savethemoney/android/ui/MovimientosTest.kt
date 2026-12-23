package com.savethemoney.android.ui

import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.Movement
import com.savethemoney.android.ui.screens.sePuedeAplazar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MovimientosTest {
    /** «Pagar a plazos» solo sale en un gasto de una tarjeta en uso: ni ingresos, ni transferencias, ni otras cuentas. */
    @Test
    fun soloSeAplazaUnGastoDeTarjeta() {
        val tarjeta = Account("t", "h", "Tarjeta", AccountKind.CreditCard)
        val gasto = Movement("m", "h", "t", null, "2026-12-19", -24_000, "Compra")
        assertTrue(sePuedeAplazar(gasto, tarjeta))
        assertFalse(sePuedeAplazar(gasto.copy(amountMinor = 24_000), tarjeta))
        assertFalse(sePuedeAplazar(gasto.copy(transferId = "x"), tarjeta))
        assertFalse(sePuedeAplazar(gasto, tarjeta.copy(kind = AccountKind.Checking)))
        assertFalse(sePuedeAplazar(gasto, tarjeta.copy(archivedAt = "2026-11-01T10:00:00Z")))
        assertFalse(sePuedeAplazar(gasto, null))
    }

    @Test
    fun laCabeceraDeUnDiaLlevaSuDiaDeLaSemana() {
        val hoy = LocalDate.of(2026, 12, 21)
        assertEquals("Hoy", Fechas.diaLargo(hoy, hoy))
        assertEquals("Ayer", Fechas.diaLargo(hoy.minusDays(1), hoy))
        assertEquals("Sábado, 19 de diciembre", Fechas.diaLargo(LocalDate.of(2026, 12, 19), hoy))
    }
}
