package com.savethemoney.android.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class CaducidadInvitacionTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    @Test
    fun laCaducidadSaleEnLaHoraDelDispositivo() {
        assertEquals(LocalDateTime.of(2026, 11, 26, 11, 0, 0, 123_456_000), caducidad("2026-11-26T10:00:00.123456+00:00", madrid))
        assertEquals(LocalDateTime.of(2026, 11, 26, 11, 0), caducidad("2026-11-26T11:00:00+01:00", madrid))
        // Pasada la medianoche, ya es otro día.
        assertEquals(LocalDateTime.of(2026, 11, 27, 0, 30), caducidad("2026-11-26T23:30:00Z", madrid))
    }

    @Test
    fun sinCaducidadSiLaFechaNoSeEntiende() {
        assertNull(caducidad("", madrid))
        assertNull(caducidad("mañana a las diez", madrid))
        assertNull(caducidad("2026-11-26T10:00:00.123456", madrid))
    }

    @Test
    fun laHoraYElCodigoSeLeenBien() {
        assertEquals("15:20", hora(LocalDateTime.of(2026, 12, 23, 15, 20)))
        assertEquals("9:05", hora(LocalDateTime.of(2026, 12, 23, 9, 5)))
        assertEquals("4K9 Q2X", codigoLegible("4K9Q2X"))
    }
}
