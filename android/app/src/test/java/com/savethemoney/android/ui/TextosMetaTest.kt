package com.savethemoney.android.ui

import com.savethemoney.android.R
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.GoalContribution
import com.savethemoney.android.data.GoalKind
import com.savethemoney.android.data.GoalProgress
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.screens.saleMas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** La fecha límite de una meta, la fecha en que se consiguió (con su año) y lo que dice la escalera de otro periodo. */
class TextosMetaTest {
    private val hoy = LocalDate.of(2026, 12, 28)
    private val textos = TextosMeta(DeStringsXml, hoy, Money.Display.Standard)
    private fun euros(minor: Long) = Money.format(minor, decimals = minor % 100 != 0L, options = Money.Display.Standard)

    private fun progreso(plan: Long? = null, limite: String? = "2027-06-30", aportes: List<GoalContribution> = emptyList(), objetivo: Long = 120_000) =
        GoalProgress(Goal("m", "hogar", "Vacaciones", targetMinor = objetivo, monthlyPlanMinor = plan, targetOn = limite), aportes, hoy)

    @Test
    fun conUnRitmoQueLlega() {
        // Seis meses hasta junio: 1.200,00 € ÷ 6 = 200,00 € al mes, justo lo previsto.
        assertEquals(TextosMeta.Plazo("Para el 30 de junio de 2027", "Vas bien", false), textos.plazo(progreso(plan = 20_000)))
    }

    @Test
    fun conUnRitmoQueNoLlega() {
        assertEquals(TextosMeta.Plazo("Para el 30 de junio de 2027", "Necesitas ${euros(20_000)} al mes", true), textos.plazo(progreso(plan = 10_000)))
    }

    @Test
    fun sinRitmoDiceLoQueHaceFalta() {
        assertEquals(TextosMeta.Plazo("Para el 30 de junio de 2027", "Necesitas ${euros(20_000)} al mes", true), textos.plazo(progreso()))
        // Con céntimos, los lleva.
        assertEquals("Necesitas ${euros(16_667)} al mes", textos.plazo(progreso(objetivo = 100_000))!!.estado)
    }

    @Test
    fun conLaFechaYaPasada() {
        assertEquals(TextosMeta.Plazo("Para el 30 de noviembre", "Ya ha pasado", true), textos.plazo(progreso(plan = 50_000, limite = "2026-11-30")))
    }

    @Test
    fun sinFechaOConseguidaNoHayFila() {
        assertNull(textos.plazo(progreso(limite = null)))
        assertNull(textos.plazo(progreso(aportes = listOf(GoalContribution("a", "hogar", "m", 120_000, "2026-12-01")))))
    }

    @Test
    fun laFechaEnQueSeConsiguioLlevaElAnoSiNoEsEste() {
        assertEquals("Meta conseguida el 21 de diciembre", textos.conseguida(GoalKind.Savings, LocalDate.of(2026, 12, 21)))
        assertEquals("Meta conseguida el 21 de diciembre de 2025", textos.conseguida(GoalKind.Savings, LocalDate.of(2025, 12, 21)))
        assertEquals("Deuda pagada el 3 de marzo de 2025", textos.conseguida(GoalKind.Debt, LocalDate.of(2025, 3, 3)))
    }

    @Test
    fun laEscaleraSoloDiceEsteMesEnElPeriodoDeAhora() {
        assertEquals("Este mes sale más de lo que entra", DeStringsXml.texto(saleMas(falta = true, actual = true)))
        assertEquals("Sale más de lo que entra", DeStringsXml.texto(saleMas(falta = true, actual = false)))
        assertEquals(R.string.escalera_de_lo_que_entra, saleMas(falta = false, actual = false))
    }
}
