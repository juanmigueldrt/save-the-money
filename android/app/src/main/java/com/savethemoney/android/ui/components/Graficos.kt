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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.alturaEn
import com.savethemoney.android.ui.movimiento.recuerdaLinea
import com.savethemoney.android.ui.movimiento.seVe
import com.savethemoney.android.ui.theme.Stm

/** De 0 a 1, de abajo arriba. Si no cambia nada, a media altura. */
internal fun alturas(valores: List<Long>): List<Float> {
    val min = valores.min()
    val rango = (valores.max() - min).toFloat()
    return valores.map { if (rango == 0f) 0.5f else (it - min) / rango }
}

/**
 * «Gráfico de línea» del rediseño: trazo de `texto`, área de `relleno` y el último punto en `acento`. Los [previstos] del
 * final van con trazos y sin área. [descripcion] es lo que lee TalkBack: de dónde a dónde va. Con menos de dos puntos no se pinta.
 *
 * Con [entrada] se dibuja de izquierda a derecha, con el punto en la punta, y después salen los previstos. Si cambian los
 * [valores] se dobla hasta la forma nueva; con [clave], también al volver de otra pantalla.
 */
@Composable
fun GraficoLinea(valores: List<Long>, descripcion: String, alto: Dp, previstos: Int = 0, entrada: Entrada? = null, clave: String? = null) {
    if (valores.size < 2) return
    val t = Stm.tokens
    val linea = recuerdaLinea(alturas(valores), clave)
    Canvas(Modifier.fillMaxWidth().height(alto).seVe(entrada).semantics { contentDescription = descripcion }) {
        val margen = 6.dp.toPx()
        val ahora = linea.ahora()
        val tinta = linea.tinta * (entrada?.tinta ?: 1f)
        fun punto(x: Float) = Offset(margen + (size.width - 2 * margen) * x, margen + (size.height - 2 * margen) * (1f - alturaEn(ahora, x)))
        // Dónde acaba lo que ha pasado y empieza lo previsto.
        val corte = if (previstos == 0) 1f else (valores.size - previstos - 1).coerceAtLeast(0) / (valores.size - 1f)
        val real = corte * (entrada?.crece() ?: 1f)
        val previsto = corte + (1f - corte) * (entrada?.creceLaCola() ?: 1f)
        val puntos = List(ahora.size) { punto(it / (ahora.size - 1f)) }
        val trazo = Path().apply {
            moveTo(puntos.first().x, puntos.first().y)
            puntos.drop(1).forEach { lineTo(it.x, it.y) }
        }
        val grosor = 2.5.dp.toPx()
        val punta = punto(real)
        if (real > 0f) {
            val area = Path().apply {
                addPath(trazo)
                lineTo(puntos.last().x, size.height)
                lineTo(puntos.first().x, size.height)
                close()
            }
            clipRect(right = if (real >= 1f) size.width else punta.x) {
                drawPath(area, t.relleno, alpha = tinta)
                drawPath(trazo, t.texto, alpha = tinta, style = Stroke(grosor, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        if (corte < 1f && previsto > corte) {
            val desde = punto(corte)
            val resto = Path().apply {
                moveTo(desde.x, desde.y)
                puntos.filter { it.x > desde.x }.forEach { lineTo(it.x, it.y) }
            }
            val trazos = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
            clipRect(left = desde.x, right = if (previsto >= 1f) size.width else punto(previsto).x) {
                drawPath(resto, t.texto, alpha = tinta, style = Stroke(grosor, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = trazos))
            }
        }
        val ultimo = if (previsto > corte) punto(previsto) else punta
        drawCircle(t.superficie, 6.dp.toPx(), ultimo, alpha = tinta)
        drawCircle(t.texto, 5.dp.toPx(), ultimo, alpha = tinta)
        drawCircle(t.acento, 3.5.dp.toPx(), ultimo, alpha = tinta)
    }
}
