package com.savethemoney.android.ui.graficos

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Escalera
import com.savethemoney.android.data.EscaleraDibujo
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.anotado
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.seVe
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType

/** G16: cada barra empieza 170 ms después de la anterior y crece en 600 ms; la raya, en 240 ms. */
private const val ESCALON = 170
private const val CRECE = 600

private fun dura(barras: Int) = 100 + (barras - 1) * ESCALON + CRECE + 200

/**
 * El nombre que se enseña de una barra: «Ingresos», «Otros» y «Te queda» (o «Te faltan») son de la app. Con las barras
 * estrechas ([corto]), «Entra», «Queda» y «Faltan»; al tocar y en TalkBack, siempre el entero.
 */
@Composable
internal fun nombreDe(barra: Escalera.Barra, corto: Boolean = false): String = when (barra.tipo) {
    Escalera.Tipo.Ingresos -> stringResource(if (corto) R.string.flujo_entra else R.string.escalera_ingresos)
    Escalera.Tipo.Gasto -> barra.nombre
    Escalera.Tipo.Otros -> stringResource(R.string.flujo_otros)
    Escalera.Tipo.TeQueda -> stringResource(
        when {
            barra.importe < 0 -> if (corto) R.string.escalera_faltan else R.string.flujo_te_faltan
            else -> if (corto) R.string.escalera_queda else R.string.flujo_te_queda
        },
    )
}

/** El nombre bajo una barra, en [ancho]: entero si cabe; si no, con la letra hasta el 90 % y, si aun así no cabe, con «…». */
@Composable
private fun NombreDeBarra(texto: String, ancho: Double, color: Color, modifier: Modifier = Modifier) {
    val medidor = rememberTextMeasurer()
    val densidad = LocalDensity.current
    val estilo = StmType.micro
    val escala = remember(texto, ancho, densidad) {
        val mide = medidor.measure(texto, estilo, maxLines = 1, softWrap = false).size.width.toDouble()
        EscaleraDibujo.escalaDelNombre(mide, with(densidad) { ancho.dp.toPx().toDouble() })
    }
    Text(
        texto, modifier.width(ancho.dp), color = color, style = estilo.copy(fontSize = estilo.fontSize * escala.toFloat()),
        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
    )
}

/** Los gastos con su menos; lo que entra y lo que queda, sin signo; «Otros» que sube, con su más. */
internal fun importeDe(barra: Escalera.Barra): ImporteEscrito = when (barra.tipo) {
    Escalera.Tipo.Gasto, Escalera.Tipo.Otros -> Money.escrito(-barra.importe, signed = true)
    else -> Money.escrito(Math.abs(barra.importe))
}

/** Barras que suben desde abajo: lo que entra, lo que queda y «Otros» en negativo. Lo que falta baja desde el cero. */
private fun sube(barra: Escalera.Barra) = when (barra.tipo) {
    Escalera.Tipo.Ingresos -> true
    Escalera.Tipo.TeQueda -> barra.importe >= 0
    else -> barra.importe < 0
}

/**
 * La escalera de Presupuesto: de lo que entra a lo que queda, a la misma escala. Los ingresos y lo que queda van en lima;
 * cada gasto, en el acento; lo que falta, en rojo y bajo la línea de cero. Un solo elemento para TalkBack, con
 * [descripcion]; tocar una barra enseña su nombre e importe debajo (G21). Con la letra grande, sin rótulos: los datos van en
 * las filas que pone quien la usa.
 */
@Composable
fun GraficoEscalera(escalera: Escalera, descripcion: String, modifier: Modifier = Modifier) {
    val t = Stm.tokens
    val grande = letraGrande()
    val barras = escalera.barras
    val toque = recuerdaToque(barras.size, barras)
    val total = dura(barras.size)
    val entrada = recuerdaEntrada("escalera", dura = total, curva = LinearEasing)
    val alto = if (grande) 160.0 else 252.0
    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(alto.dp).seVe(entrada).clearAndSetSemantics { contentDescription = descripcion }) {
            val ancho = maxWidth.value.toDouble()
            // Lo que mide cada cifra, para que ninguna se salga del dibujo ni pise una barra u otra cifra; la caja es la de la
            // cifra, así que tampoco la recorta la capa que la aclara cuando hay otra barra elegida.
            val medidor = rememberTextMeasurer()
            val densidad = LocalDensity.current
            val medidas = remember(barras, densidad) {
                barras.map { b -> with(densidad) { medidor.measure(importeDe(b).anotado(), StmType.micro, maxLines = 1, softWrap = false).size.let { it.width.toDp().value + 1.0 to it.height.toDp().value.toDouble() } } }
            }
            val anchos = medidas.map { it.first }
            val altoCifra = medidas.maxOfOrNull { it.second } ?: EscaleraDibujo.ALTO_CIFRA
            val dibujo = remember(barras, ancho, grande, medidas) { EscaleraDibujo(escalera, ancho, alto, grande, anchos, altoCifra) }
            Canvas(Modifier.matchParentSize().pointerInput(dibujo, toque) { detectTapGestures { toque.toca(dibujo.tocada(it.x / density.toDouble())) } }) {
                cuadro(dibujo, entrada.crece() * total, entrada.tinta, toque, t.bordeControl, t.acento, t.lima, t.sobreLima, t.error)
            }
            if (!grande) {
                val nombres = barras.map { nombreDe(it, dibujo.corto) }
                dibujo.piezas.forEachIndexed { i, pieza ->
                    val inicio = 100f + i * ESCALON
                    val anchoCifra = anchos[i]
                    val x = pieza.cifraX
                    val caja = Modifier.width(anchoCifra.dp).graphicsLayer { alpha = tramoRapido(entrada.crece() * total, inicio + 300) * entrada.tinta * toque.tinta(i) }
                    Box(caja.offset((x - anchoCifra / 2).dp, pieza.cifra.dp), contentAlignment = Alignment.TopCenter) {
                        val falta = pieza.barra.tipo == Escalera.Tipo.TeQueda && pieza.barra.importe < 0
                        ImporteSuelto(importeDe(pieza.barra), StmType.micro, if (falta) t.error else t.texto, textAlign = TextAlign.Center)
                    }
                    // Nunca más ancho que su franja: si no cabe, encoge y después se corta, en vez de pisar al de al lado.
                    val nombre = dibujo.anchoNombre
                    NombreDeBarra(nombres[i], nombre, t.texto2, Modifier.offset((pieza.x - nombre / 2).dp, (dibujo.base + 7).dp).graphicsLayer { alpha = entrada.tinta * toque.tinta(i) })
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        val elegida = barras.getOrNull(toque.parte)
        val todas = barras.map { nombreDe(it) to importeDe(it) }
        PieDeToque(elegida?.let { nombreDe(it) }, elegida?.let { importeDe(it) }, stringResource(R.string.escalera_toca_una_barra), t.texto, t.texto2, todas)
    }
}

/** El cuadro a los [ms] de empezar, como `Escalera.cuadro(t)` de G16. */
private fun DrawScope.cuadro(dibujo: EscaleraDibujo, ms: Float, tinta: Float, toque: Toque, borde: Color, acento: Color, lima: Color, sobreLima: Color, error: Color) {
    if (tinta <= 0f) return
    val u = density
    val curva = Movimiento.curvaGrafico
    val b = dibujo.anchoBarra.toFloat()
    dibujo.cero?.let { cero -> drawRect(borde, Offset(0f, cero.toFloat() * u), Size(size.width, u), alpha = tinta) }
    dibujo.piezas.forEachIndexed { i, pieza ->
        val parte = tinta * toque.tinta(i)
        val inicio = 100f + i * ESCALON
        val alto = pieza.pintada.toFloat()
        val crecido = tramo(ms, inicio, CRECE.toFloat(), curva) * alto
        val x = pieza.x.toFloat()
        val arriba = pieza.arriba.toFloat()
        val top = if (sube(pieza.barra)) arriba + alto - crecido else arriba
        val enLima = pieza.barra.tipo == Escalera.Tipo.Ingresos || (pieza.barra.tipo == Escalera.Tipo.TeQueda && pieza.barra.importe >= 0)
        val color = when {
            pieza.barra.tipo == Escalera.Tipo.TeQueda && pieza.barra.importe < 0 -> error
            enLima -> lima
            else -> acento
        }
        if (crecido > 0f) {
            val radio = CornerRadius(minOf(8f, crecido / 2) * u)
            drawRoundRect(color, Offset((x - b / 2) * u, top * u), Size(b * u, crecido * u), radio, alpha = parte)
            if (enLima) {
                drawRoundRect(sobreLima, Offset((x - b / 2 + .5f) * u, (top + .5f) * u), Size((b - 1) * u, (crecido - 1).coerceAtLeast(0f) * u), radio, alpha = parte, style = Stroke(u))
            }
        }
        val raya = tramo(ms, inicio + 400, Movimiento.NORMAL_MS.toFloat(), curva) * pieza.enlace.toFloat()
        if (raya > 0f) {
            drawRect(borde, Offset((x + b / 2 + 2) * u, (pieza.fin.toFloat() - .75f) * u), Size(raya * u, 1.5f * u), alpha = parte)
        }
    }
}
