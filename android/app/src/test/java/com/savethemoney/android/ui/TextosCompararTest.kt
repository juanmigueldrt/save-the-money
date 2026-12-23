package com.savethemoney.android.ui

import com.savethemoney.android.R
import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.Comparison
import com.savethemoney.android.data.ComparisonFilter
import com.savethemoney.android.data.ComparisonSpan
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Movement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Las frases de Comparar con los casos de `testdata/vectors/comparison.json` y los textos de `strings.xml`. Datos inventados. */
class TextosCompararTest {
    private object DeStringsXml : TextosComparar.Frases {
        private val xml = File("src/main/res/values/strings.xml").readText()
        private val nombres = R.string::class.java.fields.associate { it.getInt(null) to it.name }
        private val plurales = R.plurals::class.java.fields.associate { it.getInt(null) to it.name }

        override fun texto(id: Int, vararg datos: Any) =
            xml.substringAfter("<string name=\"${nombres.getValue(id)}\">").substringBefore("</string>").format(*datos)

        override fun plural(id: Int, cuantos: Int) =
            xml.substringAfter("<plurals name=\"${plurales.getValue(id)}\">").substringBefore("</plurals>")
                .substringAfter("quantity=\"${if (cuantos == 1) "one" else "other"}\">").substringBefore("</item>").format(cuantos)
    }

    private val archivo = Json.parseToJsonElement(File("../../testdata/vectors/comparison.json").readText()).jsonObject
    private val categorias = archivo.getValue("categories").jsonArray.map { it.jsonObject }.map {
        val id = it.texto("id")
        BudgetCategory(id, "hogar", id, CategoryKind.entries.single { kind -> kind.name.lowercase() == it.texto("kind") })
    }

    private fun JsonObject.texto(clave: String) = getValue(clave).jsonPrimitive.content

    private fun textos(caso: String, filtro: ComparisonFilter, vista: Money.Display = Money.Display.Standard): TextosComparar {
        val v = archivo.getValue("vectors").jsonArray.map { it.jsonObject }.single { it.texto("name") == caso }
        val movimientos = v.getValue("movements").jsonArray.map { it.jsonObject }.mapIndexed { i, m ->
            Movement("m$i", "hogar", "cuenta", m["category"]?.jsonPrimitive?.contentOrNull, m.texto("day"), m.getValue("minor").jsonPrimitive.long, "Movimiento")
        }
        val span = ComparisonSpan.valueOf(v.texto("span").replaceFirstChar { it.uppercase() })
        val c = Comparison(movimientos, categorias, LocalDate.parse(v.texto("today")), span, v.getValue("monthStartDay").jsonPrimitive.int)
        return TextosComparar(c, filtro, DeStringsXml, vista)
    }

    private fun comprueba(caso: String, filtro: ComparisonFilter, titular: String, linea: String) {
        val t = textos(caso, filtro)
        assertEquals("$caso, $filtro", titular, t.titular)
        assertEquals("$caso, $filtro", linea, t.linea)
    }

    private val mes = "example of the rule, month"
    private val trimestre = "example of the rule, quarter"
    private val ano = "example of the rule, year"

    @Test
    fun lasNueveVistasDelEjemplo() {
        val tresMeses = "Del 1 de octubre al 21 de diciembre y del 1 de julio al 21 de septiembre"
        val cadaAno = "Del 1 de enero al 21 de diciembre de cada año"
        comprueba(mes, ComparisonFilter.Expense, "61,50 € más que en noviembre", "Del 1 al 21 de cada mes: 1.284,60 € y 1.223,10 €.")
        comprueba(trimestre, ComparisonFilter.Expense, "183,10 € menos que en los 3 meses anteriores", "$tresMeses: 4.064,60 € y 4.247,70 €.")
        comprueba(ano, ComparisonFilter.Expense, "231,85 € más que en 2025", "$cadaAno: 17.208,15 € y 16.976,30 €.")
        comprueba(mes, ComparisonFilter.Income, "Lo mismo que en noviembre", "Del 1 al 21 de cada mes: 2.150,00 € las dos veces.")
        comprueba(trimestre, ComparisonFilter.Income, "1.075,00 € menos que en los 3 meses anteriores", "$tresMeses: 6.450,00 € y 7.525,00 €.")
        comprueba(ano, ComparisonFilter.Income, "1.250,00 € más que en 2025", "$cadaAno: 26.875,00 € y 25.625,00 €.")
        comprueba(mes, ComparisonFilter.Both, "En diciembre entra más de lo que sale", "Del 1 al 21 de diciembre.")
        comprueba(trimestre, ComparisonFilter.Both, "Cada mes entra más de lo que sale", "De octubre a diciembre. Diciembre va por el día 21.")
        comprueba(ano, ComparisonFilter.Both, "En 2026 entra más de lo que sale", "Del 1 de enero al 21 de diciembre.")
    }

    @Test
    fun nombraLosMesesEnQueSaleMas() {
        assertEquals(
            "De octubre a diciembre. En noviembre sale más de lo que entra. Diciembre va por el día 21.",
            textos("quarter, one month spends more than it earns", ComparisonFilter.Both).linea,
        )
        assertEquals(
            "Del 1 de enero al 21 de diciembre. De julio a septiembre sale más de lo que entra.",
            textos("year, a finished group spends more than it earns and today's does not count", ComparisonFilter.Both).linea,
        )
    }

    @Test
    fun rotulosYDetalleDeCadaGrupo() {
        val m = textos(mes, ComparisonFilter.Expense)
        assertEquals(listOf("1–7", "8–14", "15–21", "22–31"), (0..3).map(m::rotulo))
        assertEquals("Del 8 al 14: 214,75 € en diciembre y 286,40 € en noviembre", m.leido(1))
        assertEquals("Del 22 al 31: aún no ha llegado; 188,90 € en noviembre", m.leido(3))
        assertEquals(listOf(-21475L to "en diciembre", -28640L to "en noviembre"), m.cifras(1))

        val t = textos(trimestre, ComparisonFilter.Expense)
        assertEquals(listOf("Jul · Oct", "Ago · Nov", "Sep · Dic"), (0..2).map(t::rotulo))
        assertEquals("Tercer mes, hasta el día 21", t.nombre(2))
        val dos = textos(trimestre, ComparisonFilter.Both)
        assertEquals(listOf("Oct", "Nov", "Dic"), (0..2).map(dos::rotulo))
        assertEquals("Diciembre, hasta el día 21", dos.nombre(2))

        val a = textos(ano, ComparisonFilter.Expense)
        assertEquals(listOf("Ene–mar", "Abr–jun", "Jul–sep", "Oct–dic"), (0..3).map(a::rotulo))
        assertEquals("De enero a marzo", a.nombre(0))
        assertEquals("Del 1 de octubre al 21 de diciembre", a.nombre(3))
    }

    @Test
    fun siElMesDelHogarNoEmpiezaElDiaUno() {
        val t = textos("the household month starts on the 25th", ComparisonFilter.Expense)
        assertEquals("Del 25 de octubre al 10 de noviembre y del 25 de septiembre al 11 de octubre", t.tramos)
        assertEquals(listOf("25–31", "1–7", "8–14", "15–24"), (0..3).map(t::rotulo))
        assertEquals("Del 25 al 31 de octubre", t.nombre(0))
        assertEquals(listOf("este mes", "el mes anterior"), t.cifras(0).map { it.second })
    }

    @Test
    fun siLosDatosEmpiezanDespues() {
        assertEquals("Tus datos empiezan el 3 de noviembre.", textos("data starts inside the first group", ComparisonFilter.Expense).linea.takeLast(37))
        val t = textos("data starts after the first group", ComparisonFilter.Expense)
        assertEquals("Tus datos empiezan el 10 de noviembre: aún no se puede comparar.", t.linea)
        assertEquals(false, t.comparado)
        assertEquals("en diciembre", t.corto().second)
    }

    @Test
    fun lasFechasDeOtroAnoLoDicen() {
        fun tramos(caso: String) = textos(caso, ComparisonFilter.Expense).tramos
        assertEquals(
            "Del 1 de noviembre de 2026 al 21 de enero y del 1 de agosto al 21 de octubre de 2026",
            tramos("quarter across two years"),
        )
        assertEquals("todo de este año", "Del 25 de agosto al 10 de noviembre y del 25 de mayo al 10 de agosto", tramos("quarter, the household month starts on the 25th"))
        assertEquals("Del 1 de enero al 29 de febrero de 2028 y del 1 de enero al 28 de febrero de 2027", tramos("february 29 against february 28, year"))
        assertEquals("El 1 de enero de cada año", tramos("january 1, year"))
        assertEquals("El día 1 de cada mes", tramos("january 1, month"))
    }

    /** El 1x1 y la fila de «Más» dicen lo mismo que la pantalla. */
    @Test
    fun sinNadaEnNingunTramo() {
        val gastos = textos("no data", ComparisonFilter.Expense)
        assertEquals("Aún no hay gastos en diciembre", gastos.titular)
        assertEquals("Aún no hay gastos" to "en diciembre", gastos.corto())
        assertEquals("Aún no hay ingresos en diciembre", textos("no data", ComparisonFilter.Income).titular)
        assertEquals("Aún no hay movimientos en diciembre", textos("no data", ComparisonFilter.Both).titular)
    }

    @Test
    fun ocultosSinCentimosYCorto() {
        val oculto = textos(mes, ComparisonFilter.Expense, Money.Display(hidesAmounts = true))
        assertEquals("•••• € más que en noviembre", oculto.titular)
        assertEquals("Del 1 al 21 de cada mes: •••• € y •••• €.", oculto.linea)
        assertEquals("el porcentaje sigue a la vista", "5 % más" to "que en noviembre", oculto.corto())
        assertEquals("62 € más que en noviembre", textos(mes, ComparisonFilter.Expense, Money.Display(roundsToUnits = true)).titular)
    }

    @Test
    fun compartir() {
        assertEquals(
            """
            Comparar · Gastos
            61,50 € más que en noviembre
            Del 1 al 21 de cada mes: 1.284,60 € y 1.223,10 €.

            gifts: 142,00 € (96,00 € más)
            food: 312,40 € (18,30 € más)
            transport: 118,20 € (52,80 € menos)
            """.trimIndent(),
            textos(mes, ComparisonFilter.Expense).compartir(),
        )
        val dos = textos(trimestre, ComparisonFilter.Both).compartir().lines()
        assertEquals("Octubre: ingresos 2.150,00 €, gastos 1.368,00 €", dos[4])
        assertEquals("Diferencia: 2.385,40 €", dos.last())
    }
}
