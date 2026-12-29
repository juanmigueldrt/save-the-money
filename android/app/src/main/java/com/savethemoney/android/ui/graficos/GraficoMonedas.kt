package com.savethemoney.android.ui.graficos

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.savethemoney.android.data.Monedas
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.seVe
import com.savethemoney.android.ui.theme.Stm
import kotlin.math.abs
import kotlin.math.sin

/** G17: todas las monedas, 2,3 s; cada una cae en 900 ms. */
private const val DURA = 2300
private const val CAE = 900f

/** Cuándo empieza a caer la moneda [i]: por filas, con hasta 300 ms al azar (siempre el mismo). */
internal fun caidaDe(i: Int): Float = 100f + Monedas.sitio(i).second * 120 + abs(sin(i * 7.3f)) * 300

/**
 * Las cien monedas de una meta: las llenas en lima, con su canto; las que faltan, apagadas. Un cuadrado del ancho que tenga.
 * Un solo elemento para TalkBack, con [descripcion]. Entra una vez al día por cada meta ([cosa]).
 */
@Composable
fun GraficoMonedas(monedas: Monedas, descripcion: String, cosa: String, modifier: Modifier = Modifier) {
    val t = Stm.tokens
    val entrada = recuerdaEntrada("monedas", dura = DURA, curva = LinearEasing, cosa = cosa)
    Canvas(modifier.fillMaxWidth().aspectRatio(1f).seVe(entrada).clearAndSetSemantics { contentDescription = descripcion }) {
        val tinta = entrada.tinta
        if (tinta <= 0f) return@Canvas
        val ms = entrada.crece() * DURA
        val p = size.width / Monedas.POR_FILA
        val r = p * .43f
        val u = density
        fun centro(i: Int, caida: Float = 0f): Offset {
            val (columna, fila) = Monedas.sitio(i)
            val y = size.height - p * (fila + .5f)
            return Offset(p * (columna + .5f), y - caida * (y + r))
        }
        for (i in 0 until Monedas.TOTAL) drawCircle(t.contrasteRelleno, r, centro(i), alpha = tinta)
        clipRect {
            for (i in 0 until monedas.llenas) {
                val avance = (ms - caidaDe(i)) / CAE
                if (avance <= 0f) continue
                val sitio = centro(i, bote(avance))
                drawCircle(t.lima, r - .5f * u, sitio, alpha = tinta)
                drawCircle(t.sobreLima, r - .5f * u, sitio, alpha = tinta, style = Stroke(u))
                drawCircle(t.sobreLima, r * .68f, sitio, alpha = tinta * .4f, style = Stroke(u))
            }
        }
    }
}
