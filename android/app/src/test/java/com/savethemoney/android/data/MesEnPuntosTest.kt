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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/** El gasto por día de Informes: `testdata/vectors/mes_en_puntos.json`, compartido con iOS, y dónde va cada punto. */
class MesEnPuntosTest {
    private operator fun JsonElement.get(key: String): JsonElement? = jsonObject[key]?.takeUnless { it is JsonNull }
    private fun JsonElement.str(key: String) = this[key]!!.jsonPrimitive.content
    private fun JsonElement.long(key: String) = this[key]!!.jsonPrimitive.long
    private fun JsonElement.int(key: String) = this[key]!!.jsonPrimitive.int

    private val archivo = Json.parseToJsonElement(File("../../testdata/vectors/mes_en_puntos.json").readText())
    private val categorias = archivo["categories"]!!.jsonArray.map { c ->
        BudgetCategory(
            c.str("id"), "hogar", c.str("name"), CategoryKind.entries.first { it.name.equals(c.str("kind"), ignoreCase = true) },
            c["group"]?.let { g -> BudgetGroup.entries.first { it.name.equals(g.jsonPrimitive.content, ignoreCase = true) } },
        )
    }

    private fun puntos(v: JsonElement): MesEnPuntos {
        val movimientos = v["movements"]!!.jsonArray.map { m ->
            Movement(
                m.str("key"), "hogar", m.str("account"), m["category"]?.jsonPrimitive?.content, m.str("day"), m.long("amount"), m.str("key"),
                excluded = m["excluded"]?.jsonPrimitive?.boolean ?: false,
            )
        }
        return MesEnPuntos(movimientos, categorias, YearMonth.parse(v.str("month")), LocalDate.parse(v.str("today")), v["notCounted"]?.jsonPrimitive?.content, v.int("startDay"))
    }

    @Test
    fun vectoresCompartidos() {
        val vectores = archivo["vectors"]!!.jsonArray
        assertFalse(vectores.isEmpty())
        for (v in vectores) {
            val nombre = v.str("name")
            val p = puntos(v)
            assertEquals(nombre, v.int("days"), p.dias.size)
            assertEquals(nombre, v.int("first"), p.primero)
            assertEquals(nombre, v.int("rows"), p.filas)
            assertEquals(nombre, v.long("total"), p.total)
            assertEquals(nombre, v.long("top"), p.tope)
            assertEquals(nombre, v["empty"]!!.jsonPrimitive.boolean, p.vacio)
            assertEquals(nombre, v["emptyWhy"]?.jsonPrimitive?.content?.let(VACIOS::getValue), p.porQueVacio)
            assertEquals(nombre, v.int("future"), p.dias.count { it.futuro })
            assertEquals(
                nombre,
                v["spent"]!!.jsonObject.mapValues { it.value.jsonPrimitive.long }.mapKeys { LocalDate.parse(it.key) },
                p.dias.filter { it.importe != 0L }.associate { it.fecha to it.importe },
            )
            assertEquals(
                nombre,
                v["highest"]!!.jsonArray.map { Triple(LocalDate.parse(it.jsonArray[0].jsonPrimitive.content), it.jsonArray[1].jsonPrimitive.long, it.jsonArray[2].jsonPrimitive.content) },
                p.altos.map { Triple(it.fecha, it.importe, it.categoria) },
            )
            // Los días van seguidos, sin saltarse ninguno, y hoy solo es uno si cae en el mes.
            p.dias.zipWithNext { a, b -> assertEquals(nombre, a.fecha.plusDays(1), b.fecha) }
            assertTrue(nombre, p.dias.count { it.hoy } <= 1)
            // El día de más gasto llena su círculo; los demás, menos o nada.
            p.dias.forEach { assertTrue(nombre, p.radio(it) in 0.0..1.0) }
            if (!p.vacio) assertEquals(nombre, 1.0, p.dias.maxOf { p.radio(it) }, 1e-9)
        }
    }

    private companion object {
        val VACIOS = mapOf("nothing" to MesEnPuntos.Vacio.Nada, "notCounted" to MesEnPuntos.Vacio.SinContar, "refunds" to MesEnPuntos.Vacio.Devuelto)
    }

    private fun diciembre(vararg gastos: Pair<Int, Long>): MesEnPuntos {
        val sup = BudgetCategory("sup", "hogar", "Supermercado")
        val movimientos = gastos.mapIndexed { i, (dia, importe) -> Movement("m$i", "hogar", "A", "sup", "2026-12-%02d".format(dia), -importe, "m$i") }
        return MesEnPuntos(movimientos, listOf(sup), YearMonth.of(2026, 12), LocalDate.of(2026, 12, 21))
    }

    @Test
    fun elAreaEsLoGastado() {
        val p = diciembre(12 to 40_000, 15 to 10_000)
        val dibujo = MesEnPuntosDibujo(p, 350.0, 300.0, grande = false)
        val doce = dibujo.piezas[11]
        val quince = dibujo.piezas[14]
        assertEquals(dibujo.fondo, doce.radio, 1e-9)
        // La cuarta parte del gasto es la mitad del radio: la cuarta parte del área.
        assertEquals(dibujo.fondo / 2, quince.radio, 1e-9)
    }

    @Test
    fun loDiminutoSeVeYBajaParaDejarElNumero() {
        val p = diciembre(1 to 1, 2 to 99_999_999_999)
        val dibujo = MesEnPuntosDibujo(p, 350.0, 300.0, grande = false)
        val uno = dibujo.piezas[0]
        assertEquals(MesEnPuntosDibujo.MINIMO, uno.radio, 1e-9)
        assertTrue(uno.chico)
        assertFalse(uno.numeroDentro)
        assertTrue(uno.yPunto > uno.y)
        assertTrue(dibujo.piezas[1].numeroDentro)
        assertEquals(dibujo.piezas[1].y, dibujo.piezas[1].yPunto, 1e-9)
        // Sin gasto no hay punto.
        assertEquals(0.0, dibujo.piezas[2].radio, 1e-9)
    }

    @Test
    fun conLaLetraGrandeElNumeroVaEncimaYElPuntoNoBaja() {
        val p = diciembre(1 to 1, 2 to 99_999_999_999)
        val dibujo = MesEnPuntosDibujo(p, 350.0, 342.0, grande = true)
        assertEquals(dibujo.piezas[0].y, dibujo.piezas[0].yPunto, 1e-9)
        assertTrue(dibujo.fondo > 0)
    }

    @Test
    fun conLaLetraGrandeElNumeroNoMontaSobreNingunCirculo() {
        // Al 200 % el número mide 32 de alto. Antes iba a 23 encima del círculo y montaba sobre él (y las iniciales, sobre el 1).
        for (ancho in listOf(296.0, 348.0)) for (numero in listOf(16.0, 24.0, 32.0, 38.0)) {
            val p = diciembre(1 to 1, 2 to 99_999_999_999)
            val dibujo = MesEnPuntosDibujo(p, ancho, MesEnPuntosDibujo.altoDe(ancho, p.filas, grande = true, numero = numero), grande = true, numero = numero)
            assertTrue(dibujo.fondo > 8)
            dibujo.piezas.forEach { pieza ->
                val arriba = dibujo.arribaDelNumero(pieza)
                val caso = "$ancho, número de $numero, día ${pieza.dia.fecha.dayOfMonth}"
                assertTrue("$caso: monta sobre su círculo", arriba + numero <= pieza.y - dibujo.fondo - 1.5 + 1e-9)
                assertTrue("$caso: monta sobre las iniciales", arriba >= numero)
                dibujo.piezas.filter { it.columna == pieza.columna && it.fila == pieza.fila - 1 }.forEach { encima ->
                    assertTrue("$caso: monta sobre el círculo de encima", arriba >= encima.y + dibujo.fondo + 1.5 - 1e-9)
                }
            }
            val ultimo = dibujo.piezas.last()
            assertTrue("el dibujo tiene el alto de todo", ultimo.y + dibujo.fondo <= dibujo.alto)
        }
    }

    @Test
    fun cadaDiaEnSuColumnaDeLunesADomingo() {
        val dibujo = MesEnPuntosDibujo(diciembre(), 350.0, 300.0, grande = false)
        // El 1 de diciembre de 2026 es martes; el 7, lunes.
        assertEquals(1 to 0, dibujo.piezas[0].columna to dibujo.piezas[0].fila)
        assertEquals(0 to 1, dibujo.piezas[6].columna to dibujo.piezas[6].fila)
        assertEquals(3 to 4, dibujo.piezas[30].columna to dibujo.piezas[30].fila)
        // Tocar un día da ese día; el hueco antes del 1 o la cabecera, nada.
        val doce = dibujo.piezas[11]
        assertEquals(11, dibujo.tocado(doce.x, doce.y))
        assertNull(dibujo.tocado(dibujo.columna * .5, MesEnPuntosDibujo.CABECERA + 1))
        assertNull(dibujo.tocado(doce.x, 10.0))
        assertTrue(dibujo.piezas.all { it.y + dibujo.fondo <= 300.0 })
    }
}
