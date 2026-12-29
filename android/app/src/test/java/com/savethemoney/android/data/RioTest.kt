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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** El río de Flujo de caja: `testdata/vectors/rio.json`, compartido con iOS, y su dibujo. */
class RioTest {
    private operator fun JsonElement.get(key: String): JsonElement? = jsonObject[key]?.takeUnless { it is JsonNull }
    private fun JsonElement.str(key: String) = this[key]!!.jsonPrimitive.content
    private fun JsonElement.long(key: String) = this[key]!!.jsonPrimitive.long

    private val archivo = Json.parseToJsonElement(File("../../testdata/vectors/rio.json").readText())
    private val categorias = archivo["categories"]!!.jsonArray.map { c ->
        BudgetCategory(
            c.str("id"), "hogar", c.str("name"), CategoryKind.entries.first { it.name.equals(c.str("kind"), ignoreCase = true) },
            c["group"]?.let { g -> BudgetGroup.entries.first { it.name.equals(g.jsonPrimitive.content, ignoreCase = true) } },
        )
    }
    private val diciembre = LocalDate.of(2026, 12, 1)..LocalDate.of(2026, 12, 31)

    private fun informe(v: JsonElement): BudgetReport {
        val movimientos = v["movements"]!!.jsonArray.map { m ->
            Movement(
                m.str("key"), "hogar", m.str("account"), m["category"]?.jsonPrimitive?.content, m.str("day"), m.long("amount"), m.str("key"),
                excluded = m["excluded"]?.jsonPrimitive?.boolean ?: false, transferId = m["transfer"]?.jsonPrimitive?.content,
            )
        }
        return BudgetReport(null, diciembre, categorias, movimientos)
    }

    @Test
    fun vectoresCompartidos() {
        val vectores = archivo["vectors"]!!.jsonArray
        assertFalse(vectores.isEmpty())
        for (v in vectores) {
            val nombre = v.str("name")
            val informe = informe(v)
            val rio = Rio.de(informe)
            assertEquals(nombre, v.long("entrado"), rio.entrado)
            assertEquals(nombre, v.long("salido"), rio.salido)
            assertEquals(nombre, v.long("teQueda"), rio.teQueda)
            assertEquals(nombre, v.long("teFaltan"), rio.teFaltan)
            // Siempre cuadra con el informe del periodo, que es de donde sale «Te queda» con movimientos reales.
            assertEquals(nombre, v.long("ingresos"), informe.income)
            assertEquals(nombre, v.long("gastado"), informe.totalSpent)
            assertEquals(nombre, informe.income - informe.totalSpent, rio.entrado - rio.salido)
            assertEquals(
                nombre,
                v["entradas"]!!.jsonArray.map { Triple(it.jsonArray[0].jsonPrimitive.content, it.jsonArray[1].jsonPrimitive.long, it.jsonArray[2].jsonPrimitive.content) },
                rio.entradas.map { Triple(it.nombre, it.importe, if (it.devuelto) "reembolso" else "ingreso") },
            )
            assertEquals(
                nombre,
                v["gastos"]!!.jsonArray.map { listOf(it.jsonArray[0].jsonPrimitive.content, it.jsonArray[1].jsonPrimitive.long, it.jsonArray[2].jsonPrimitive.int, it.jsonArray[3].jsonPrimitive.content) },
                rio.gastos.map { listOf(it.nombre, it.importe, rio.porcentaje(it.importe), if (it.devuelto) "devolucion" else "gasto") },
            )
            assertEquals(
                nombre,
                v["cauces"]!!.jsonArray.map { Triple(it.jsonArray[0].jsonPrimitive.content, it.jsonArray[1].jsonPrimitive.long, it.jsonArray[2].jsonPrimitive.content) },
                rio.cauces.map { Triple(it.nombre, it.importe, TIPOS.getValue(it.tipo)) },
            )
        }
    }

    @Test
    fun losCaucesSumanLaBarraDeLaIzquierda() {
        val rio = Rio(listOf(Rio.Entrada("Nómina", 215_000)), listOf(Rio.Gasto("v", "Vivienda", 69_500), Rio.Gasto("s", "Súper", 31_240), Rio.Gasto("x", "Suscripciones", 1_700)))
        val dibujo = RioDibujo(rio, 300.0, 356.0, 112.0)
        assertEquals(dibujo.bocaAlto, dibujo.trazos.sumOf { it.grosor }, 1e-9)
        assertEquals(dibujo.bocaAlto, dibujo.lleno, 1e-9)
        assertFalse(dibujo.falta)
        // Cada cauce, en su hueco de la derecha, sin pisar el siguiente.
        dibujo.trazos.zipWithNext().forEach { (a, b) -> assertTrue(b.y1 - a.y1 >= RioDibujo.SITIO / 2 + RioDibujo.HUECO) }
        assertTrue(dibujo.trazos.last().y1 + maxOf(dibujo.trazos.last().grosor, RioDibujo.SITIO) / 2 <= 356.0 + 0.5)
    }

    @Test
    fun loMuyPequenoTieneUnMinimoYDejaDeIrAEscala() {
        val rio = Rio(emptyList(), listOf(Rio.Gasto("v", "Vivienda", 9_999_999_999_999), Rio.Gasto("s", "Súper", 1)))
        val dibujo = RioDibujo(rio, 300.0, 356.0, 112.0)
        val diminuto = dibujo.trazos.last()
        assertTrue(diminuto.grosor < RioDibujo.MINIMO_CAUCE)
        assertEquals(RioDibujo.MINIMO_CAUCE, diminuto.pintado, 0.0)
        assertEquals(4.0, diminuto.tapa, 0.0)
        assertEquals(2, diminuto.gotas)
    }

    @Test
    fun siFaltaLaBarraSeLlenaHastaLoQueHaEntrado() {
        val rio = Rio(listOf(Rio.Entrada("Nómina", 110_000)), listOf(Rio.Gasto("v", "Vivienda", 128_460)))
        val dibujo = RioDibujo(rio, 300.0, 356.0, 112.0)
        assertTrue(dibujo.falta)
        assertEquals(dibujo.bocaAlto * 110_000 / 128_460, dibujo.lleno, 1e-9)
    }

    @Test
    fun conLaLetraGrandeNoSeDejaSitioALosRotulos() {
        val rio = Rio(listOf(Rio.Entrada("Nómina", 100)), listOf(Rio.Gasto("v", "Vivienda", 50)))
        assertEquals(294.0, RioDibujo(rio, 300.0, 356.0, -8.0).xFin, 0.0)
        assertEquals(174.0, RioDibujo(rio, 300.0, 356.0, 112.0).xFin, 0.0)
    }

    @Test
    fun sinNadaNoHayCauces() {
        val dibujo = RioDibujo(Rio(emptyList(), emptyList()), 300.0, 356.0, 112.0)
        assertTrue(dibujo.trazos.isEmpty())
        assertEquals(null, dibujo.tocado(10.0, 10.0))
    }

    @Test
    fun alTocarSeEligeElCauceQuePasaPorAhi() {
        val rio = Rio(listOf(Rio.Entrada("Nómina", 300)), listOf(Rio.Gasto("a", "A", 100), Rio.Gasto("b", "B", 100)))
        val dibujo = RioDibujo(rio, 300.0, 356.0, 112.0)
        dibujo.trazos.forEachIndexed { i, t ->
            assertEquals(i, dibujo.tocado(dibujo.xa, t.y0))
            assertEquals(i, dibujo.tocado(dibujo.xb, t.y1))
        }
    }

    @Test
    fun elPorcentajeNoLlegaA100SiFaltaAlgo() {
        assertEquals(99, porcentajeEntero(999, 1000))
        assertEquals(100, porcentajeEntero(1000, 1000))
        assertEquals(100, porcentajeEntero(1500, 1000))
        assertEquals(0, porcentajeEntero(1, Long.MAX_VALUE))
        assertEquals(99, porcentajeEntero(Long.MAX_VALUE - 1, Long.MAX_VALUE))
        assertEquals(0, porcentajeEntero(5, 0))
        assertEquals(0, porcentajeEntero(-5, 10))
    }

    private companion object {
        val TIPOS = mapOf(Rio.Tipo.Gasto to "gasto", Rio.Tipo.Otros to "otros", Rio.Tipo.TeQueda to "teQueda")
    }
}
