package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/** «Te queda» de Presupuesto y la Escalera: `te_queda.json` y `escalera.json`, compartidos con iOS, y su dibujo. */
class EscaleraTest {
    private operator fun JsonElement.get(key: String): JsonElement? = jsonObject[key]?.takeUnless { it is JsonNull }
    private fun JsonElement.str(key: String) = this[key]!!.jsonPrimitive.content
    private fun JsonElement.long(key: String) = this[key]!!.jsonPrimitive.long

    private val diciembre = LocalDate.of(2026, 12, 1)..LocalDate.of(2026, 12, 31)

    private fun archivo(nombre: String) = Json.parseToJsonElement(File("../../testdata/vectors/$nombre").readText())

    private fun informe(archivo: JsonElement, v: JsonElement): BudgetReport {
        val categorias = archivo["categories"]!!.jsonArray.map { c ->
            BudgetCategory(
                c.str("id"), "hogar", c.str("name"), CategoryKind.entries.first { it.name.equals(c.str("kind"), ignoreCase = true) },
                c["group"]?.let { g -> BudgetGroup.entries.first { it.name.equals(g.jsonPrimitive.content, ignoreCase = true) } },
            )
        }
        val movimientos = v["movements"]!!.jsonArray.map { m ->
            Movement(
                m.str("key"), "hogar", m.str("account"), m["category"]?.jsonPrimitive?.content, m.str("day"), m.long("amount"), m.str("key"),
                excluded = m["excluded"]?.jsonPrimitive?.boolean ?: false, transferId = m["transfer"]?.jsonPrimitive?.content,
            )
        }
        val presupuesto = v["expectedIncome"]?.let { Budget("hogar", YearMonth.of(2026, 12), expectedIncome = it.jsonPrimitive.long) }
        return BudgetReport(presupuesto, diciembre, categorias, movimientos)
    }

    @Test
    fun teQuedaEsLoPrevistoMenosLoGastado() {
        val archivo = archivo("te_queda.json")
        val vectores = archivo["vectors"]!!.jsonArray
        assertFalse(vectores.isEmpty())
        for (v in vectores) {
            val nombre = v.str("name")
            val informe = informe(archivo, v)
            assertEquals(nombre, v.long("base"), informe.base)
            assertEquals(nombre, v.long("gastado"), informe.totalSpent)
            assertEquals(nombre, v.long("teQueda"), Escalera.de(informe).teQueda)
        }
    }

    @Test
    fun vectoresDeLaEscalera() {
        val archivo = archivo("escalera.json")
        val vectores = archivo["vectors"]!!.jsonArray
        assertFalse(vectores.isEmpty())
        for (v in vectores) {
            val nombre = v.str("name")
            val informe = informe(archivo, v)
            val escalera = Escalera.de(informe)
            assertEquals(nombre, v.long("ingresos"), escalera.ingresos)
            assertEquals(nombre, v.long("gastado"), escalera.gastado)
            assertEquals(nombre, v["vacia"]!!.jsonPrimitive.boolean, escalera.vacia)
            assertEquals(
                nombre,
                v["barras"]!!.jsonArray.map { Triple(it.jsonArray[0].jsonPrimitive.content, it.jsonArray[1].jsonPrimitive.long, it.jsonArray[2].jsonPrimitive.content) },
                escalera.barras.map { Triple(it.nombre, it.importe, TIPOS.getValue(it.tipo)) },
            )
            // La primera barra es la de «Tus cifras» y los escalones acaban justo en su «Te queda».
            assertEquals(nombre, informe.base, escalera.barras.first().importe)
            assertEquals(nombre, informe.base - informe.totalSpent, escalera.barras.last().importe)
            val nivel = escalera.barras.dropLast(1).fold(0L) { n, b -> if (b.tipo == Escalera.Tipo.Ingresos) b.importe else n - b.importe }
            assertEquals(nombre, escalera.barras.last().importe, nivel)
        }
    }

    private fun diseno(ingresos: Long = 215_000) = Escalera(
        ingresos,
        listOf(Rio.Gasto("v", "Vivienda", 69_500), Rio.Gasto("s", "Súper", 31_240), Rio.Gasto("r", "Regalos", 14_200), Rio.Gasto("o", "Ocio", 13_520)),
        128_460,
    )

    @Test
    fun elDibujoDelDiseno() {
        val dibujo = EscaleraDibujo(diseno(), 348.0, 252.0, grande = false)
        assertNull(dibujo.cero)
        assertEquals(58.0, dibujo.paso, 1e-9)
        // Cada gasto empieza donde acabó el anterior, y «Te queda» llega justo al último nivel.
        dibujo.piezas.zipWithNext().forEach { (a, b) -> if (b.barra.tipo == Escalera.Tipo.Gasto || b.barra.tipo == Escalera.Tipo.Otros) assertEquals(a.fin, b.arriba, 1e-9) }
        val ultima = dibujo.piezas.last()
        assertEquals(dibujo.piezas[dibujo.piezas.size - 2].fin, ultima.arriba, 1e-9)
        assertEquals(dibujo.base, ultima.arriba + ultima.altura, 1e-9)
        // Con barras estrechas las cifras vecinas no se pisan.
        dibujo.piezas.zipWithNext().forEach { (a, b) -> assertTrue(Math.abs(a.cifra - b.cifra) >= 16 - 1e-9 || a.cifra < b.cifra) }
    }

    @Test
    fun siFaltaLaUltimaBajaDeCero() {
        val dibujo = EscaleraDibujo(diseno(110_000), 348.0, 252.0, grande = false)
        assertNotNull(dibujo.cero)
        val cero = dibujo.cero!!
        val ultima = dibujo.piezas.last()
        assertEquals(cero, ultima.arriba, 1e-9)
        assertEquals(dibujo.base, ultima.arriba + ultima.altura, 1e-9)
    }

    @Test
    fun loMuyPequenoTieneUnMinimo() {
        val e = Escalera(10_000_000_000_000, listOf(Rio.Gasto("v", "Vivienda", 9_999_999_999_999), Rio.Gasto("s", "Súper", 1)), 10_000_000_000_000)
        val pieza = EscaleraDibujo(e, 348.0, 252.0, grande = false).piezas.first { it.barra.nombre == "Súper" }
        assertTrue(pieza.altura < EscaleraDibujo.MINIMO)
        assertEquals(EscaleraDibujo.MINIMO, pieza.pintada, 0.0)
    }

    @Test
    fun otrosEnNegativoSubeSinSalirseDelDibujo() {
        val e = Escalera(1_000, listOf(Rio.Gasto("v", "Vivienda", 300)), -500)
        val dibujo = EscaleraDibujo(e, 348.0, 252.0, grande = false)
        dibujo.piezas.forEach { assertTrue(it.arriba >= -1e-9 && it.arriba + it.altura <= dibujo.base + 1e-9) }
        assertEquals(1_500L, e.barras.last().importe)
    }

    @Test
    fun conLaLetraGrandeSinSitioParaCifras() {
        assertEquals(248.0, EscaleraDibujo(diseno(), 348.0, 252.0, grande = true).base, 0.0)
        assertEquals(228.0, EscaleraDibujo(diseno(), 348.0, 252.0, grande = false).base, 0.0)
    }

    @Test
    fun cadaBarraTieneSuFranja() {
        val dibujo = EscaleraDibujo(diseno(), 348.0, 252.0, grande = false)
        assertEquals(0, dibujo.tocada(1.0))
        assertEquals(5, dibujo.tocada(347.0))
        assertNull(dibujo.tocada(-1.0))
    }

    @Test
    fun losNombresNoPisanAlDeAlLadoYEncogenHastaEl90() {
        // A 360 de ancho, la tarjeta deja 296 para seis barras: franjas de 49,3, nombres de 47,3 y 2 entre ellos.
        val estrecho = EscaleraDibujo(diseno(), 296.0, 252.0, grande = false)
        assertTrue(estrecho.corto)
        assertEquals(296.0 / 6 - 2, estrecho.anchoNombre, 1e-9)
        assertEquals(80.0, EscaleraDibujo(diseno(), 800.0, 252.0, grande = false).anchoNombre, 1e-9)
        // Entero si cabe, lo justo si basta con encoger un poco, y el 90 % (con «…») si ni así.
        assertEquals(1.0, EscaleraDibujo.escalaDelNombre(40.0, 47.3), 0.0)
        assertEquals(47.3 / 49.8, EscaleraDibujo.escalaDelNombre(49.8, 47.3), 1e-9)
        assertEquals(.9, EscaleraDibujo.escalaDelNombre(79.7, 47.3), 0.0)
    }

    @Test
    fun ningunaCifraSeSaleDelDibujo() {
        // A 360 de ancho (296 de dibujo), «2.400,00 €» mide unos 62: centrada en la primera barra, a 24,7, empezaría en −6.
        val dibujo = EscaleraDibujo(diseno(), 296.0, 252.0, grande = false)
        val primera = dibujo.piezas.first().x
        assertTrue("sin el arreglo se salía", primera - 31 < 0)
        for (anchoCifra in listOf(20.0, 62.0, 90.0)) {
            dibujo.piezas.forEach { p ->
                val x = dibujo.xDeCifra(p.x, anchoCifra)
                assertTrue(x - anchoCifra / 2 >= 0 && x + anchoCifra / 2 <= dibujo.ancho)
                // Si cabe sobre su barra, no se mueve.
                if (p.x - anchoCifra / 2 >= 0 && p.x + anchoCifra / 2 <= dibujo.ancho) assertEquals(p.x, x, 0.0)
            }
        }
        // Más ancha que el dibujo, centrada.
        assertEquals(148.0, dibujo.xDeCifra(primera, 400.0), 0.0)
    }

    private companion object {
        val TIPOS = mapOf(Escalera.Tipo.Ingresos to "ingresos", Escalera.Tipo.Gasto to "gasto", Escalera.Tipo.Otros to "otros", Escalera.Tipo.TeQueda to "teQueda")
    }
}
