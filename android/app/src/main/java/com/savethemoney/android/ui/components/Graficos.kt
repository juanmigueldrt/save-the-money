package com.savethemoney.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savethemoney.android.ui.theme.Stm

/**
 * «Gráfico de línea» del rediseño: trazo de `texto`, área de `relleno` y el último punto en `acento`. Los [previstos] del
 * final van con trazos y sin área. [descripcion] es lo que lee TalkBack: de dónde a dónde va. Con menos de dos puntos no se pinta.
 */
@Composable
fun GraficoLinea(valores: List<Long>, descripcion: String, alto: Dp, previstos: Int = 0) {
    if (valores.size < 2) return
    val t = Stm.tokens
    Canvas(Modifier.fillMaxWidth().height(alto).semantics { contentDescription = descripcion }) {
        val margen = 6.dp.toPx()
        val min = valores.min()
        val rango = (valores.max() - min).toFloat()
        val puntos = valores.mapIndexed { i, v ->
            Offset(
                margen + (size.width - 2 * margen) * i / (valores.size - 1),
                margen + (size.height - 2 * margen) * (if (rango == 0f) 0.5f else 1f - (v - min) / rango),
            )
        }
        val corte = (valores.size - previstos).coerceAtLeast(1)
        fun trazo(tramo: List<Offset>) = Path().apply {
            moveTo(tramo.first().x, tramo.first().y)
            tramo.drop(1).forEach { lineTo(it.x, it.y) }
        }
        val reales = puntos.take(corte)
        if (reales.size > 1) {
            val area = trazo(reales).apply {
                lineTo(reales.last().x, size.height)
                lineTo(reales.first().x, size.height)
                close()
            }
            drawPath(area, t.relleno)
            drawPath(trazo(reales), t.texto, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (previstos > 0) {
            val trazos = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
            drawPath(trazo(puntos.drop(corte - 1)), t.texto, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = trazos))
        }
        drawCircle(t.superficie, 6.dp.toPx(), puntos.last())
        drawCircle(t.texto, 5.dp.toPx(), puntos.last())
        drawCircle(t.acento, 3.5.dp.toPx(), puntos.last())
    }
}
