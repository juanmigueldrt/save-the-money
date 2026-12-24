package com.savethemoney.android.ui.panel

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.savethemoney.android.data.DashboardGrid
import com.savethemoney.android.data.WidgetSize

/**
 * Pasa el orden de las tarjetas a rectángulos en píxeles. Con [heights] nulo es la rejilla del diseño, con celdas iguales; con
 * alturas es la columna única de la letra grande, donde cada tarjeta mide lo que necesita.
 */
class Rejilla(private val width: Float, private val gap: Float, private val columns: Int, private val cellHeight: Float) {
    private val cellWidth = (width - gap * (columns - 1)) / columns

    fun rects(sizes: List<WidgetSize>, heights: List<Float>? = null): List<Rect> {
        if (heights != null) {
            var top = 0f
            return heights.map { h -> Rect(Offset(0f, top), Size(width, h)).also { top = it.bottom + gap } }
        }
        return DashboardGrid.place(sizes, columns).map {
            Rect(
                Offset(it.column * (cellWidth + gap), it.row * (cellHeight + gap)),
                Size(it.columns * cellWidth + (it.columns - 1) * gap, it.rows * cellHeight + (it.rows - 1) * gap),
            )
        }
    }

    /**
     * A qué puesto va la tarjeta [from] si se suelta con su centro en [center]: aquel cuyo hueco queda más cerca. Con el hueco de
     * [now] igual de cerca no se mueve, para que no baile; entre dos puestos con el mismo hueco gana el que deja el panel más corto.
     */
    fun target(sizes: List<WidgetSize>, heights: List<Float>?, from: Int, now: Int, center: Offset): Int {
        fun <T> List<T>.moved(to: Int) = toMutableList().apply { add(to, removeAt(from)) }
        val options = sizes.indices.map { to ->
            val rects = rects(sizes.moved(to), heights?.moved(to))
            Triple(to, (rects[to].center - center).getDistance(), rects.maxOf { it.bottom })
        }
        val best = options.minWith(compareBy({ it.second }, { it.third }))
        return if (options[now].second - best.second < 1f) now else best.first
    }
}
