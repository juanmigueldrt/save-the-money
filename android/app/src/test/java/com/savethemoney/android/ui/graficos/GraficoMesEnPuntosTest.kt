package com.savethemoney.android.ui.graficos

import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.BudgetGroup
import com.savethemoney.android.data.MesEnPuntos
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Movement
import com.savethemoney.android.ui.DeStringsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Lo que dice TalkBack del mes en puntos y qué no cuenta al abrirlo. */
class GraficoMesEnPuntosTest {
    private val vivienda = BudgetCategory("viv", "hogar", "Vivienda", budgetGroup = BudgetGroup.Needs)
    private val juguetes = BudgetCategory("jug", "hogar", "Juguetes y libros", budgetGroup = BudgetGroup.Wants)
    private val movimientos = listOf(
        Movement("a", "hogar", "A", "viv", "2026-12-01", -64_000, "a"),
        Movement("b", "hogar", "A", "jug", "2026-12-12", -11_710, "b"),
        Movement("c", "hogar", "A", "jug", "2026-12-15", -9_230, "c"),
    )
    private val hoy = LocalDate.of(2026, 12, 21)
    private fun puntos(sinContar: String?, movs: List<Movement> = movimientos) = MesEnPuntos(movs, listOf(vivienda, juguetes), YearMonth.of(2026, 12), hoy, sinContar)

    @Test
    fun laFraseDelDiseno() {
        assertEquals(
            "Gasto por día de diciembre, sin contar Vivienda: 209,40 €. El día de más gasto es el sábado 12, con 117,10 €.",
            FrasesGraficos(DeStringsXml, Money.Display.Standard).mesEnPuntos(puntos("viv"), "Vivienda"),
        )
    }

    @Test
    fun contandoloTodo() {
        assertEquals(
            "Gasto por día de diciembre: 849,40 €. El día de más gasto es el martes 1, con 640,00 €.",
            FrasesGraficos(DeStringsXml, Money.Display.Standard).mesEnPuntos(puntos(null), null),
        )
    }

    private val frases = FrasesGraficos(DeStringsXml, Money.Display.Standard)
    private fun mes(sinContar: String?, movs: List<Movement>, dia: LocalDate = hoy) = MesEnPuntos(movs, listOf(vivienda, juguetes), YearMonth.of(2026, 12), dia, sinContar)
    private fun enero(sinContar: String?, movs: List<Movement>) = mes(sinContar, movs, LocalDate.of(2027, 1, 10))

    @Test
    fun sinGastosLoDiceComoEnElDiseno() {
        val vacio = puntos(null, emptyList())
        assertEquals("Diciembre no tiene gastos todavía. Aquí saldrán por día.", frases.vacioMesEnPuntos(vacio, null))
        assertEquals("Gasto por día de diciembre. Diciembre no tiene gastos todavía. Aquí saldrán por día.", frases.mesEnPuntos(vacio, null))
        assertEquals("Diciembre no tuvo gastos.", frases.vacioMesEnPuntos(enero(null, emptyList()), null))
        // Con «No cuenta» puesto y nada de ella, tampoco hay nada que contar.
        assertEquals("Diciembre no tiene gastos todavía. Aquí saldrán por día.", frases.vacioMesEnPuntos(mes("viv", emptyList()), "Vivienda"))
    }

    @Test
    fun soloLoQueNoCuentaNoEsQueNoHayaGastos() {
        val alquiler = listOf(Movement("a", "hogar", "A", "viv", "2026-12-01", -64_000, "a"))
        assertEquals("Sin contar Vivienda, diciembre no tiene gastos todavía.", frases.vacioMesEnPuntos(mes("viv", alquiler), "Vivienda"))
        assertEquals("Gasto por día de diciembre. Sin contar Vivienda, diciembre no tiene gastos todavía.", frases.mesEnPuntos(mes("viv", alquiler), "Vivienda"))
        assertEquals("Sin contar Vivienda, diciembre no tuvo gastos.", frases.vacioMesEnPuntos(enero("viv", alquiler), "Vivienda"))
    }

    @Test
    fun siLoDevueltoCompensaLoGastadoLoDice() {
        val compensa = listOf(Movement("a", "hogar", "A", "jug", "2026-12-04", -2_000, "a"), Movement("b", "hogar", "A", "jug", "2026-12-04", 2_000, "b"))
        assertEquals("En diciembre, lo devuelto compensa lo gastado.", frases.vacioMesEnPuntos(mes(null, compensa), null))
        assertEquals("En diciembre, lo devuelto compensó lo gastado.", frases.vacioMesEnPuntos(enero(null, compensa), null))
        // A favor, y con el alquiler quitado: tampoco es que no haya gastos.
        val aFavor = listOf(Movement("v", "hogar", "A", "viv", "2026-12-01", -64_000, "v"), Movement("b", "hogar", "A", "jug", "2026-12-04", 1_500, "b"))
        assertEquals("Gasto por día de diciembre. En diciembre, lo devuelto compensa lo gastado.", frases.mesEnPuntos(mes("viv", aFavor), "Vivienda"))
    }

    @Test
    fun conPuntosNoHayFraseDeVacio() {
        assertNull(frases.vacioMesEnPuntos(puntos("viv"), "Vivienda"))
    }

    @Test
    fun conLosImportesOcultos() {
        assertEquals(
            "Gasto por día de diciembre, sin contar Vivienda: importe oculto. El día de más gasto es el sábado 12, con importe oculto.",
            FrasesGraficos(DeStringsXml, Money.Display(hidesAmounts = true)).mesEnPuntos(puntos("viv"), "Vivienda"),
        )
    }

    @Test
    fun alAbrirNoCuentaVivienda() {
        assertEquals("viv", MesEnPuntos.sinContarAlAbrir(listOf(juguetes, vivienda.copy(name = " vivienda "))))
        assertNull(MesEnPuntos.sinContarAlAbrir(listOf(juguetes)))
    }
}
