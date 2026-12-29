package com.savethemoney.android.ui.graficos

import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Rio
import com.savethemoney.android.ui.DeStringsXml
import com.savethemoney.android.ui.movimiento.Movimiento
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lo que dice TalkBack del río y cómo se para el agua. */
class GraficoRioTest {
    private val diseno = Rio(
        listOf(Rio.Entrada("Nómina", 215_000)),
        listOf(
            Rio.Gasto("v", "Vivienda", 69_500), Rio.Gasto("s", "Supermercado", 31_240), Rio.Gasto("r", "Regalos", 14_200),
            Rio.Gasto("t", "Transporte", 11_820), Rio.Gasto("x", "Suscripciones", 1_700),
        ),
    )

    @Test
    fun laFraseDelDiseno() {
        assertEquals(
            "Flujo de caja de diciembre. Han entrado 2.150,00 €, han salido 1.284,60 € y te quedan 865,40 €. El mayor gasto es Vivienda.",
            FrasesGraficos(DeStringsXml, Money.Display.Standard).rio(diseno, "diciembre"),
        )
    }

    @Test
    fun siFaltaDiceLoQueFalta() {
        val rio = Rio(listOf(Rio.Entrada("Nómina", 110_000)), diseno.gastos)
        assertEquals(
            "Flujo de caja de diciembre. Han entrado 1.100,00 €, han salido 1.284,60 € y te faltan 184,60 €. El mayor gasto es Vivienda.",
            FrasesGraficos(DeStringsXml, Money.Display.Standard).rio(rio, "diciembre"),
        )
    }

    @Test
    fun sinGastosNoHayMayorGasto() {
        val rio = Rio(listOf(Rio.Entrada("Nómina", 100_000)), emptyList())
        assertEquals(
            "Flujo de caja de este periodo. Han entrado 1.000,00 €, han salido 0,00 € y te quedan 1.000,00 €.",
            FrasesGraficos(DeStringsXml, Money.Display.Standard).rio(rio, "este periodo"),
        )
    }

    @Test
    fun conLosImportesOcultosDiceImporteOculto() {
        val frase = FrasesGraficos(DeStringsXml, Money.Display(hidesAmounts = true)).rio(diseno, "diciembre")
        assertEquals("Flujo de caja de diciembre. Han entrado importe oculto, han salido importe oculto y te quedan importe oculto. El mayor gasto es Vivienda.", frase)
        assertTrue(Money.HIDDEN !in frase)
    }

    @Test
    fun elAguaSeParaAlFinalYNoVuelveAtras() {
        val pasos = (0..5000 step 50).map { avanceDelAgua(it.toFloat()) }
        pasos.zipWithNext().forEach { (a, b) -> assertTrue(b >= a) }
        // En el último segundo frena hasta pararse: al final ya no cambia.
        assertEquals(avanceDelAgua(5000f), avanceDelAgua(4999.9f), 1e-4f)
        assertEquals(avanceDelAgua(5000f), avanceDelAgua(9000f), 0f)
    }

    @Test
    fun losTramosVanDe0A1() {
        assertEquals(0f, tramo(-10f, 0f, 400f, Movimiento.curvaGrafico), 0f)
        assertEquals(1f, tramo(400f, 0f, 400f, Movimiento.curvaGrafico), 1e-6f)
        assertEquals(1f, tramoRapido(10_000f, 0f), 1e-6f)
        assertEquals(0f, muelle(0f), 0f)
        assertEquals(1f, muelle(2000f), 1e-3f)
        assertEquals(1f, bote(0f), 0f)
        assertEquals(0f, bote(1f), 1e-6f)
    }
}
