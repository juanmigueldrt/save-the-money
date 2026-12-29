package com.savethemoney.android.ui.graficos

import com.savethemoney.android.data.Escalera
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Rio
import com.savethemoney.android.ui.DeStringsXml
import org.junit.Assert.assertEquals
import org.junit.Test

/** Lo que dice TalkBack de la escalera y las cifras de sus rótulos. */
class GraficoEscaleraTest {
    private val gastos = listOf(
        Rio.Gasto("v", "Vivienda", 69_500), Rio.Gasto("s", "Supermercado", 31_240), Rio.Gasto("r", "Regalos", 14_200), Rio.Gasto("o", "Ocio", 13_520),
    )
    private val frases = FrasesGraficos(DeStringsXml, Money.Display.Standard)

    @Test
    fun laFraseDelDiseno() {
        assertEquals(
            "Lo que queda del mes. De 2.150,00 € de ingresos te quedan 865,40 €. Los mayores gastos son Vivienda, Supermercado y Regalos.",
            frases.escalera(Escalera(215_000, gastos, 128_460)),
        )
    }

    @Test
    fun siFaltaDiceLoQueFalta() {
        assertEquals(
            "Lo que falta del mes. De 1.100,00 € de ingresos te faltan 184,60 €. Los mayores gastos son Vivienda, Supermercado y Regalos.",
            frases.escalera(Escalera(110_000, gastos, 128_460)),
        )
    }

    @Test
    fun conUnoODosGastos() {
        assertEquals(
            "Lo que queda del mes. De 1.000,00 € de ingresos te quedan 900,00 €. El mayor gasto es Vivienda.",
            frases.escalera(Escalera(100_000, listOf(Rio.Gasto("v", "Vivienda", 10_000)), 10_000)),
        )
        assertEquals(
            "Lo que queda del mes. De 1.000,00 € de ingresos te quedan 850,00 €. Los mayores gastos son Vivienda y Ocio.",
            frases.escalera(Escalera(100_000, listOf(Rio.Gasto("v", "Vivienda", 10_000), Rio.Gasto("o", "Ocio", 5_000)), 15_000)),
        )
        assertEquals("Lo que queda del mes. De 1.000,00 € de ingresos te quedan 1.000,00 €.", frases.escalera(Escalera(100_000, emptyList(), 0)))
    }

    @Test
    fun conLosImportesOcultos() {
        assertEquals(
            "Lo que queda del mes. De importe oculto de ingresos te quedan importe oculto. Los mayores gastos son Vivienda, Supermercado y Regalos.",
            FrasesGraficos(DeStringsXml, Money.Display(hidesAmounts = true)).escalera(Escalera(215_000, gastos, 128_460)),
        )
    }

    @Test
    fun lasCifrasDeLosRotulos() {
        val barras = Escalera(215_000, gastos, 106_480).barras
        assertEquals("2.150,00 €", importeDe(barras.first()).texto)
        assertEquals("${Money.MINUS}695,00 €", importeDe(barras[1]).texto)
        // «Otros» en negativo sube: va con su más.
        assertEquals("+84,60 €", importeDe(barras.first { it.tipo == Escalera.Tipo.Otros }).texto)
        assertEquals("184,60 €", importeDe(Escalera(110_000, gastos, 128_460).barras.last()).texto)
    }
}
