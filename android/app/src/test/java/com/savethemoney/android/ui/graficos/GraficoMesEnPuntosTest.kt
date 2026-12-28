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

    @Test
    fun sinGastosNoHayDiaMayor() {
        assertEquals("Gasto por día de diciembre: 0,00 €.", FrasesGraficos(DeStringsXml, Money.Display.Standard).mesEnPuntos(puntos(null, emptyList()), null))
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
