package com.savethemoney.android.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.util.UUID

// Paneles de inicio de cada persona (docs/decisiones/paneles.md). Se guarda el orden de las tarjetas, no coordenadas.

/** Tamaño de una tarjeta, en columnas por filas de la rejilla. */
@Serializable
enum class WidgetSize(val columns: Int, val rows: Int) {
    @SerialName("1x1") Small(1, 1),
    @SerialName("2x1") Wide(2, 1),
    @SerialName("2x2") Large(2, 2),
}

/**
 * Las tarjetas que esta versión sabe pintar. Para añadir una: su entrada aquí, su contenido en `ui/panel/Tarjetas.kt` y su
 * ficha en `ui/panel/Catalogo.kt`. El servidor admite cualquier nombre corto: no hace falta una migración.
 */
enum class WidgetKind(val wire: String) {
    TotalBalance("total_balance"),
    Payments("payments"),
    Budget("budget"),
    Cards("cards"),
    Loans("loans"),
    Subscriptions("subscriptions"),
    Savings("savings"),
    SavingsPot("savings_pot"),
    SavingsTurns("savings_turns"),
    Compare("compare");

    companion object {
        fun of(wire: String): WidgetKind? = entries.firstOrNull { it.wire == wire }
    }
}

/** Una tarjeta de un panel. [kind] es el texto del servidor: uno que esta versión no conoce no se pinta, pero se conserva. */
@Serializable
data class DashboardWidget(
    val id: String = UUID.randomUUID().toString(),
    val kind: String,
    val size: WidgetSize,
    val settings: JsonObject = JsonObject(emptyMap()),
) {
    constructor(kind: WidgetKind, size: WidgetSize) : this(kind = kind.wire, size = size)

    val known: WidgetKind? get() = WidgetKind.of(kind)
}

/** Un panel propio con sus tarjetas en orden. Sin versión ([updatedAt]) aún no está en el servidor. */
data class Dashboard(
    val id: String,
    val householdId: String,
    val name: String,
    val position: Int = 0,
    val widgets: List<DashboardWidget> = emptyList(),
    /** El `updated_at` del servidor tal cual llegó: se devuelve igual al cambiar el panel. */
    val updatedAt: String? = null,
) {
    val trimmedName: String get() = name.trim()

    /** Las que se ven, en orden. */
    val visible: List<DashboardWidget> get() = widgets.filter { it.known != null }

    val issue: String? get() = nameIssue(name) ?: if (widgets.size > MAX_WIDGETS) TOO_MANY_WIDGETS else null

    companion object {
        const val MAX_NAME = 24
        const val MAX_WIDGETS = 50
        const val TOO_MANY_WIDGETS = "Un panel tiene como mucho 50 tarjetas."

        fun nameIssue(name: String): String? {
            val clean = name.trim()
            return when {
                clean.isEmpty() -> "Ponle un nombre al panel."
                // Como `length` en el servidor: cuenta letras, no unidades UTF-16.
                clean.codePointCount(0, clean.length) > MAX_NAME -> "El nombre puede tener como mucho $MAX_NAME letras."
                else -> null
            }
        }
    }
}

/** El servidor aún no tiene las tablas o las funciones de los paneles (su migración está sin aplicar). */
val AppError.isMissingDashboards: Boolean get() = this is AppError.Unknown && code in setOf("PGRST205", "PGRST202", "42P01", "42883")

/** Dónde cae una tarjeta en la rejilla. */
data class GridCell(val column: Int, val row: Int, val columns: Int, val rows: Int)

/** Las reglas de la rejilla, sin pantalla: colocar, mover, cambiar de tamaño, añadir y quitar. */
object DashboardGrid {
    /**
     * Coloca las tarjetas por orden en [columns] columnas: cada una, en el primer hueco libre que no quede antes que la
     * anterior (de izquierda a derecha y de arriba abajo). Así lo que se ve sigue siempre el orden guardado, que es el que lee
     * TalkBack, aunque quede un hueco. Una más ancha que la rejilla ocupa todo el ancho.
     */
    fun place(sizes: List<WidgetSize>, columns: Int): List<GridCell> {
        require(columns > 0)
        val taken = mutableSetOf<Pair<Int, Int>>()
        var from = 0
        return sizes.map { size ->
            val width = minOf(size.columns, columns)
            val start = generateSequence(from) { it + 1 }.first { slot ->
                val row = slot / columns
                val column = slot % columns
                column + width <= columns && (row until row + size.rows).all { r -> (column until column + width).none { c -> r to c in taken } }
            }
            from = start
            val cell = GridCell(start % columns, start / columns, width, size.rows)
            for (r in cell.row until cell.row + cell.rows) for (c in cell.column until cell.column + cell.columns) taken += r to c
            cell
        }
    }

    /** Cambia el orden de lo que se ve; lo que esta versión no conoce se queda en su sitio de la lista. */
    private fun reorder(widgets: List<DashboardWidget>, visible: List<DashboardWidget>): List<DashboardWidget> {
        val next = visible.iterator()
        return widgets.map { if (it.known != null) next.next() else it }
    }

    /** Lleva la tarjeta [id] al puesto [to] (desde 0) entre las que se ven. */
    fun move(widgets: List<DashboardWidget>, id: String, to: Int): List<DashboardWidget> {
        val visible = widgets.filter { it.known != null }.toMutableList()
        val from = visible.indexOfFirst { it.id == id }
        if (from < 0) return widgets
        visible.add(to.coerceIn(0, visible.size - 1), visible.removeAt(from))
        return reorder(widgets, visible)
    }

    fun resize(widgets: List<DashboardWidget>, id: String, size: WidgetSize): List<DashboardWidget> =
        widgets.map { if (it.id == id) it.copy(size = size) else it }

    fun remove(widgets: List<DashboardWidget>, id: String): List<DashboardWidget> = widgets.filter { it.id != id }
}
