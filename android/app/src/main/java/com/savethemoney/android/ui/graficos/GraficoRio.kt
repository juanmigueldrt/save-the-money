package com.savethemoney.android.ui.graficos

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Rio
import com.savethemoney.android.data.RioDibujo
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.seVe
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import kotlin.math.sin

/** Lo que dura la entrada (G18): el agua corre 5 segundos y en el último se para poco a poco. */
private const val DURA = 5000
private const val ALTO = 356.0
private const val ROTULOS = 112.0

/** El nombre que se enseña de un cauce: «Otros» y «Te queda» son de la app; los demás, de su categoría. */
@Composable
internal fun nombreDe(cauce: Rio.Cauce): String = when (cauce.tipo) {
    Rio.Tipo.Gasto -> cauce.nombre
    Rio.Tipo.Otros -> stringResource(R.string.flujo_otros)
    Rio.Tipo.TeQueda -> stringResource(R.string.flujo_te_queda)
}

/** Los gastos salen con su menos; lo que queda, sin signo. */
internal fun importeDe(cauce: Rio.Cauce): ImporteEscrito = Money.escrito(if (cauce.tipo == Rio.Tipo.TeQueda) cauce.importe else -cauce.importe)

/**
 * El río de Flujo de caja, sobre la tarjeta de contraste: a la izquierda, lo que ha entrado; cada cauce es una categoría, tan
 * ancho como su importe, y «Te queda» va al final, en lima. Si falta dinero, la barra de la izquierda deja hueca la parte que
 * falta. Es un solo elemento para TalkBack, con [descripcion]; tocar un cauce enseña su nombre e importe debajo (G21).
 */
@Composable
fun GraficoRio(rio: Rio, descripcion: String, modifier: Modifier = Modifier) {
    val t = Stm.tokens
    val grande = letraGrande()
    val toque = recuerdaToque(rio.cauces.size, rio.cauces)
    val entrada = recuerdaEntrada("rio", dura = DURA, curva = LinearEasing)
    val nombres = rio.cauces.map { nombreDe(it) }
    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(ALTO.dp).seVe(entrada).clearAndSetSemantics { contentDescription = descripcion }) {
            val ancho = maxWidth.value.toDouble()
            val dibujo = remember(rio.cauces, rio.entrado, ancho, grande) { RioDibujo(rio, ancho, ALTO, if (grande) -8.0 else ROTULOS) }
            val gotas = remember(dibujo) { gotasDe(dibujo) }
            Canvas(
                Modifier.matchParentSize().pointerInput(dibujo, toque) {
                    detectTapGestures { toque.toca(dibujo.tocado(it.x / density.toDouble(), it.y / density.toDouble())) }
                },
            ) {
                cuadro(dibujo, gotas, entrada.crece() * DURA, entrada.tinta, toque, t.sobreContraste, t.acento, t.lima)
            }
            if (!grande) {
                dibujo.trazos.forEachIndexed { i, trazo ->
                    Column(
                        Modifier.offset((dibujo.xFin + 14).dp, (trazo.y1 - 18).dp).width((ancho - dibujo.xFin - 14).dp.coerceAtLeast(0.dp))
                            .graphicsLayer { alpha = tramoRapido(entrada.crece() * DURA, 750f + i * 70) * entrada.tinta * toque.tinta(i) },
                    ) {
                        Text(nombres[i], style = StmType.detalle, color = t.sobreContraste, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        ImporteSuelto(importeDe(trazo.cauce), StmType.detalleFuerte, t.sobreContraste)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        val elegido = rio.cauces.getOrNull(toque.parte)
        PieDeToque(
            elegido?.let { nombres[toque.parte] }, elegido?.let { importeDe(it) }, stringResource(R.string.flujo_toca_un_cauce), t.sobreContraste, t.sobreContraste2,
            rio.cauces.mapIndexed { i, c -> nombres[i] to importeDe(c) },
        )
    }
}

/** Un punto que baja por un cauce: dónde empieza (de 0 a 1) y cuánto se aparta del centro. */
private class Gota(val cauce: Int, val inicio: Float, val lado: Float)

private fun gotasDe(dibujo: RioDibujo): List<Gota> = dibujo.trazos.flatMapIndexed { i, t ->
    val aparte = .5 * maxOf(0.0, t.grosor - 2 * t.radioGota - 4)
    List(t.gotas) { j -> Gota(i, ((j + .5 * (sin(j * 12.9 + i) + 1)) / t.gotas).toFloat(), (sin(j * 78.2 + i * 3) * aparte).toFloat()) }
}

/** El cuadro a los [ms] de empezar, como `Rio.cuadro(t)` de G18. Al final, el agua queda quieta con los puntos repartidos. */
private fun DrawScope.cuadro(dibujo: RioDibujo, gotas: List<Gota>, ms: Float, tinta: Float, toque: Toque, borde: Color, acento: Color, lima: Color) {
    if (tinta <= 0f) return
    val u = density
    val curva = Movimiento.curvaGrafico
    val avance = avanceDelAgua(ms)
    val an = (dibujo.xb - dibujo.xa).toFloat()
    val xa = dibujo.xa.toFloat()
    val cx = xa + an / 2
    fun color(i: Int) = if (dibujo.trazos[i].cauce.tipo == Rio.Tipo.TeQueda) lima else acento

    // La barra de lo que ha entrado se abre desde el centro.
    val abre = tramo(ms, 0f, 400f, curva) * dibujo.bocaAlto.toFloat()
    val centro = (dibujo.boca + dibujo.bocaAlto / 2).toFloat()
    clipRect(top = (centro - abre / 2) * u, bottom = (centro + abre / 2) * u) {
        val boca = dibujo.boca.toFloat()
        val lleno = (dibujo.lleno - if (dibujo.falta) 2 else 0).toFloat()
        drawRoundRect(borde, Offset(0f, boca * u), Size(6 * u, lleno.coerceAtLeast(0f) * u), CornerRadius(3 * u), alpha = tinta)
        if (dibujo.falta) {
            val hueco = (dibujo.bocaAlto - dibujo.lleno).toFloat()
            drawRoundRect(
                borde, Offset(.5f * u, (boca + dibujo.lleno.toFloat()) * u + .5f * u), Size(5 * u, (hueco * u - u).coerceAtLeast(0f)),
                CornerRadius(3 * u), alpha = tinta, style = Stroke(u),
            )
        }
    }

    dibujo.trazos.forEachIndexed { i, trazo ->
        val parte = tinta * toque.tinta(i)
        val a = tramo(ms, 150f + i * 70, 900f, curva)
        val y0 = trazo.y0.toFloat()
        val y1 = trazo.y1.toFloat()
        val m = (trazo.pintado / 2).toFloat()
        val cauce = Path().apply {
            moveTo(xa * u, (y0 - m) * u)
            cubicTo(cx * u, (y0 - m) * u, cx * u, (y1 - m) * u, (xa + an) * u, (y1 - m) * u)
            lineTo((xa + an) * u, (y1 + m) * u)
            cubicTo(cx * u, (y1 + m) * u, cx * u, (y0 + m) * u, xa * u, (y0 + m) * u)
            close()
        }
        clipRect(left = xa * u, right = (xa + an * a) * u) { drawPath(cauce, color(i), alpha = .28f * parte) }
        val tapa = tramo(ms, 850f + i * 70, 300f, curva) * trazo.tapa.toFloat()
        if (tapa > 0f) {
            drawRoundRect(color(i), Offset(dibujo.xFin.toFloat() * u, (y1 - tapa / 2) * u), Size(6 * u, tapa * u), CornerRadius(minOf(3f, tapa / 2) * u), alpha = parte)
        }
    }

    for (g in gotas) {
        val trazo = dibujo.trazos[g.cauce]
        val a = tramo(ms, 150f + g.cauce * 70, 900f, curva)
        val p = (g.inicio + avance) % 1f
        val q = 1 - p
        val x = 1.5f * q * q * p + 1.5f * q * p * p + p * p * p
        if (!(x < a - .02f || a >= 1f)) continue
        val r = trazo.radioGota.toFloat() * (p * 14).coerceIn(0f, 1f) * (q * 14).coerceIn(0f, 1f)
        if (r <= 0f) continue
        val y0 = trazo.y0.toFloat()
        val y = y0 + (trazo.y1.toFloat() - y0) * (3 * q * p * p + p * p * p) + g.lado
        drawCircle(color(g.cauce), r * u, Offset((xa + an * x) * u, y * u), alpha = tinta * toque.tinta(g.cauce))
    }
}

/** Lo que ha corrido el agua a los [ms]: a su paso y, en el último segundo, frenando hasta pararse. */
internal fun avanceDelAgua(ms: Float): Float {
    val s = ms.coerceIn(0f, DURA.toFloat()) / 1000f
    val fin = DURA / 1000f
    return (if (s < fin - 1) s else fin - .5f - (fin - s) * (fin - s) / 2) * .085f
}
