package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/** «Puedes gastar hoy» de Presupuesto: cuándo la cifra deja fuera el ahorro. `gastar_hoy.json`, compartido con iOS. */
class GastarHoyTest {
    private operator fun JsonElement.get(key: String): JsonElement? = jsonObject[key]?.takeUnless { it is JsonNull }
    private fun JsonElement.str(key: String) = this[key]!!.jsonPrimitive.content

    private val diciembre = LocalDate.of(2026, 12, 1)..LocalDate.of(2026, 12, 31)
    private val archivo = Json.parseToJsonElement(File("../../testdata/vectors/gastar_hoy.json").readText())

    private fun informe(v: JsonElement): Pair<BudgetReport, Budget?> {
        val categorias = archivo["categories"]!!.jsonArray.map { c ->
            BudgetCategory(
                c.str("id"), "hogar", c.str("name"), CategoryKind.entries.first { it.name.equals(c.str("kind"), ignoreCase = true) },
                c["group"]?.let { g -> BudgetGroup.entries.first { it.name.equals(g.jsonPrimitive.content, ignoreCase = true) } },
            )
        }
        val movimientos = v["movements"]!!.jsonArray.map { m ->
            Movement(m.str("key"), "hogar", m.str("account"), m["category"]?.jsonPrimitive?.content, m.str("day"), m["amount"]!!.jsonPrimitive.long, m.str("key"))
        }
        val plantilla = v["template"]?.jsonArray?.map { it.jsonPrimitive.int }?.let { (n, w, s) -> BudgetTemplate(n, w, s) } ?: BudgetTemplate.FiftyThirtyTwenty
        val presupuesto = v["expectedIncome"]?.let { Budget("hogar", YearMonth.of(2026, 12), expectedIncome = it.jsonPrimitive.long, template = plantilla) }
        return BudgetReport(presupuesto, diciembre, categorias, movimientos) to presupuesto
    }

    @Test
    fun vectoresCompartidos() {
        val vectores = archivo["vectors"]!!.jsonArray
        assertFalse(vectores.isEmpty())
        for (v in vectores) {
            val nombre = v.str("name")
            val (informe, presupuesto) = informe(v)
            val cifras = PeriodInsights(informe, presupuesto, LocalDate.of(2026, 12, 10))
            assertEquals(nombre, v["left"]!!.jsonPrimitive.long, cifras.left)
            assertEquals(nombre, v["sinTocarElAhorro"]!!.jsonPrimitive.boolean, cifras.sinTocarElAhorro)
        }
    }

    @Test
    fun laFraseEsLaDelDueno() {
        // Con la cuenta de días detrás, como las otras dos frases de la tarjeta.
        val xml = File("src/main/res/values/strings.xml").readText()
        val plural = xml.substringAfter("<plurals name=\"periodos_para_gastar_sin_tocar_el_ahorro\">").substringBefore("</plurals>")
        val otro = plural.substringAfter("quantity=\"other\">").substringBefore("</item>")
        assertEquals("Para gastar te quedan 636,00 €, sin tocar el ahorro. Faltan 26 días para cobrar.", otro.format(26, "636,00 €"))
        val uno = plural.substringAfter("quantity=\"one\">").substringBefore("</item>")
        assertEquals("Para gastar te quedan ••••, sin tocar el ahorro. Falta 1 día para cobrar.", uno.format(1, Money.HIDDEN))
    }
}
