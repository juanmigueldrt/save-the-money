package com.savethemoney.android.ui.panel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savethemoney.android.data.DashboardGrid
import com.savethemoney.android.data.DashboardWidget
import com.savethemoney.android.data.GridCell
import com.savethemoney.android.data.WidgetKind
import com.savethemoney.android.ui.theme.Stm

/** Un panel en pequeño: sus tres primeras filas a dos columnas. Es un dibujo, TalkBack no lo lee. */
@Composable
fun Miniatura(widgets: List<DashboardWidget>, lado: Dp, modifier: Modifier = Modifier, activa: Boolean = false) {
    val t = Stm.tokens
    val visibles = widgets.filter { it.known != null }
    val piezas = DashboardGrid.place(visibles.map { it.size }, 2).mapIndexed { i, celda ->
        celda to when (visibles[i].known) {
            WidgetKind.TotalBalance -> t.texto
            WidgetKind.Payments, WidgetKind.Budget -> t.acento
            else -> t.bordeControl
        }
    }
    Dibujo(piezas, lado, modifier, activa)
}

/** El dibujo de «Este panel está vacío». */
@Composable
fun MiniaturaVacia(modifier: Modifier = Modifier) {
    val gris = Stm.tokens.bordeControl
    Dibujo(listOf(GridCell(0, 0, 2, 1) to gris, GridCell(0, 1, 1, 1) to gris, GridCell(1, 1, 1, 1) to gris), 88.dp, modifier, activa = false)
}

@Composable
private fun Dibujo(piezas: List<Pair<GridCell, Color>>, lado: Dp, modifier: Modifier, activa: Boolean) {
    val t = Stm.tokens
    val forma = RoundedCornerShape(10.dp)
    val filas = piezas.maxOfOrNull { it.first.row + it.first.rows }?.coerceAtMost(3) ?: 1
    Canvas(modifier.size(lado).clip(forma).background(t.relleno).border(if (activa) 2.dp else 1.dp, if (activa) t.texto else t.borde, forma)) {
        val margen = 6.dp.toPx()
        val hueco = 3.dp.toPx()
        val ancho = (size.width - 2 * margen - hueco) / 2
        val alto = (size.height - 2 * margen - hueco * (filas - 1)) / filas
        piezas.filter { it.first.row < filas }.forEach { (celda, color) ->
            val rows = minOf(celda.rows, filas - celda.row)
            drawRoundRect(
                color, Offset(margen + celda.column * (ancho + hueco), margen + celda.row * (alto + hueco)),
                Size(celda.columns * ancho + (celda.columns - 1) * hueco, rows * alto + (rows - 1) * hueco), CornerRadius(3.dp.toPx()),
            )
        }
    }
}
