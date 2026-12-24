package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Las reglas de la rejilla, con los casos de `testdata/vectors/dashboard_grid.json`. */
class DashboardGridTest {
    // Gradle corre las pruebas desde `android/app`.
    private val vectors = Json.parseToJsonElement(File("../../testdata/vectors/dashboard_grid.json").readText()).jsonObject

    private fun cases(key: String) = vectors.getValue(key).jsonArray.map { it.jsonObject }
    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.texts(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }
    private fun size(code: String): WidgetSize = Json.decodeFromString("\"$code\"")

    private fun widget(id: String) = DashboardWidget(id, if (id.startsWith("?")) "de_otra_version" else "cards", WidgetSize.Small)

    @Test
    fun colocaPorOrden() = cases("place").forEach { case ->
        val cells = case.getValue("cells").jsonArray.map { c -> (c as JsonArray).map { it.jsonPrimitive.int }.let { GridCell(it[0], it[1], it[2], it[3]) } }
        assertEquals(case.text("name"), cells, DashboardGrid.place(case.texts("sizes").map(::size), case.getValue("columns").jsonPrimitive.int))
    }

    @Test
    fun mueveEntreLasQueSeVen() = cases("move").forEach { case ->
        val moved = DashboardGrid.move(case.texts("order").map(::widget), case.text("id"), case.getValue("to").jsonPrimitive.int)
        assertEquals(case.text("name"), case.texts("result"), moved.map { it.id })
    }

    /** Ninguna combinación pisa otra tarjeta ni se adelanta a la anterior. */
    @Test
    fun nuncaSeSolapanNiSeAdelantan() {
        val sizes = WidgetSize.entries
        for (n in 0 until 243) {
            val list = generateSequence(n) { it / 3 }.take(5).map { sizes[it % 3] }.toList()
            for (columns in 1..4) {
                val cells = DashboardGrid.place(list, columns)
                val taken = cells.flatMap { c -> (0 until c.rows).flatMap { r -> (0 until c.columns).map { (c.row + r) to (c.column + it) } } }
                assertEquals("$list en $columns", taken.size, taken.toSet().size)
                val starts = cells.map { it.row * columns + it.column }
                assertEquals("$list en $columns", starts.sorted(), starts)
            }
        }
    }

    @Test
    fun cambiarDeTamanoYQuitarNoTocanLasDemas() {
        val list = listOf(widget("a"), widget("?x"), widget("b"))
        assertEquals(listOf(WidgetSize.Small, WidgetSize.Small, WidgetSize.Large), DashboardGrid.resize(list, "b", WidgetSize.Large).map { it.size })
        assertEquals(listOf("?x", "b"), DashboardGrid.remove(list, "a").map { it.id })
    }

    @Test
    fun elNombreVaDeUnaA24Letras() {
        assertNotNull(Dashboard.nameIssue("   "))
        assertNull(Dashboard.nameIssue("  " + "ñ".repeat(24) + " "))
        assertNotNull(Dashboard.nameIssue("a".repeat(25)))
        // Un emoji son dos unidades UTF-16 y una letra para el servidor.
        assertNull(Dashboard.nameIssue("🏠".repeat(24)))
    }
}
