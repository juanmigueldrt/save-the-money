package com.savethemoney.android.ui.graficos

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Orbita
import com.savethemoney.android.data.OrbitaDibujo
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.seVe
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import kotlin.math.cos
import kotlin.math.sin

/** G20: 2 s. Los aros se abren, «Hoy» bota y cada pago llega girando hasta su día, 120 ms después del anterior. */
private const val DURA = 2000
private const val LLEGA = 1150f

/** De 0 a 1, lo que lleva el pago [i] en llegar a su sitio. */
private fun llegada(ms: Float, i: Int) = tramo(ms, 300f + i * 120, LLEGA, Movimiento.curvaGrafico)

/** Dónde está el pago a los [u] de su llegada: entra desde fuera del aro grande girando 2,6 radianes. */
private fun sitio(dibujo: OrbitaDibujo, pieza: OrbitaDibujo.Pieza, u: Float): Offset {
    val lejos = dibujo.r1 * 1.3
    val d = lejos + (pieza.distancia - lejos) * u
    val g = pieza.angulo - (1 - u) * 2.6
    return Offset((dibujo.cx + cos(g) * d).toFloat(), (dibujo.cy - sin(g) * d).toFloat())
}

/** El nombre y lo que sale: «Luz · −64,20 €». */
internal fun importeDe(pago: Orbita.Pago) = Money.escrito(-pago.importe, signed = true)

/**
 * Los próximos 14 días de Pagos: «Hoy» en el centro, aros a 7 y 14 días, y cada pago a la distancia de los días que faltan,
 * con el área de su importe. Un solo elemento para TalkBack, con [descripcion]; tocar un pago enseña su nombre e importe
 * debajo (G21). Un rótulo que pisaría algo va al otro lado o no va; con la letra grande, ninguno: están en la lista de debajo.
 */
@Composable
fun GraficoOrbita(orbita: Orbita, descripcion: String, modifier: Modifier = Modifier) {
    val t = Stm.tokens
    val grande = letraGrande()
    val pagos = orbita.dibujados
    val toque = recuerdaToque(pagos.size, pagos)
    val entrada = recuerdaEntrada("orbita", dura = DURA, curva = LinearEasing)
    val ms = { entrada.crece() * DURA }
    val textoDias = OrbitaDibujo.AROS.map { stringResource(R.string.orbita_dias, it) }
    // Lo que mide el rótulo de un aro con la letra de quien lo usa, para que salga entero y el dibujo sepa dónde cabe.
    val medidor = rememberTextMeasurer()
    val densidad = LocalDensity.current
    val (anchoAro, altoAro) = remember(textoDias, densidad) {
        with(densidad) {
            val medidas = textoDias.map { medidor.measure(it, StmType.micro, maxLines = 1, softWrap = false).size }
            (medidas.maxOf { it.width }.toDp().value + 8.0) to (medidas.maxOf { it.height }.toDp().value + 2.0)
        }
    }
    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).seVe(entrada).clearAndSetSemantics { contentDescription = descripcion }) {
            val ancho = maxWidth.value.toDouble()
            val alto = maxHeight.value.toDouble()
            val dibujo = remember(pagos, ancho, alto, grande, anchoAro, altoAro) { OrbitaDibujo(orbita, ancho, alto, grande, anchoAro, altoAro) }
            // El rótulo de un aro, entero y con el fondo de la tarjeta, donde ha dicho el dibujo.
            val rotuloDeAro: @Composable (Int) -> Unit = { i ->
                val c = dibujo.aros[i].caja
                Box(
                    Modifier.width((c[2] - c[0]).dp).height((c[3] - c[1]).dp).offset(c[0].dp, c[1].dp)
                        .graphicsLayer { alpha = tramoRapido(ms(), 500f + i * 100) * entrada.tinta }.background(t.superficie, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(textoDias[i], style = StmType.micro, color = t.texto2, maxLines = 1, softWrap = false)
                }
            }
            val centro = Offset(dibujo.cx.toFloat(), dibujo.cy.toFloat())
            // Debajo: los aros y «Hoy».
            Canvas(Modifier.matchParentSize()) {
                val tinta = entrada.tinta
                if (tinta <= 0f) return@Canvas
                val u = density
                OrbitaDibujo.AROS.forEachIndexed { i, dias ->
                    val r = dibujo.aro(dias).toFloat() * tramo(ms(), i * 100f, 700f, Movimiento.curvaGrafico)
                    if (r > 0f) drawCircle(t.bordeControl, (r - .5f) * u, centro * u, alpha = tinta, style = Stroke(u))
                }
                val hoy = dibujo.centro.toFloat() * if (ms() >= DURA) 1f else muelle(ms())
                if (hoy > 0f) drawCircle(t.contraste, hoy * u, centro * u, alpha = tinta)
            }
            dibujo.aros.forEachIndexed { i, aro -> if (!aro.encima) rotuloDeAro(i) }
            Box(
                Modifier.width((dibujo.centro * 2).dp).height((dibujo.centro * 2).dp).offset((dibujo.cx - dibujo.centro).dp, (dibujo.cy - dibujo.centro).dp)
                    .graphicsLayer { alpha = tramoRapido(ms(), 100f) * entrada.tinta },
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.orbita_hoy), style = StmType.micro, color = t.sobreContraste, maxLines = 1)
            }
            if (!grande) {
                // Solo los que caben sin pisar nada; los demás se ven al tocarlos y en la lista.
                dibujo.rotulos.forEach { (i, encima) ->
                    val pieza = dibujo.piezas[i]
                    val y = dibujo.rotulo(pieza, OrbitaDibujo.ROTULO_ANCHO, encima)[1]
                    Box(
                        Modifier.width(OrbitaDibujo.ROTULO_ANCHO.dp).offset((pieza.x - OrbitaDibujo.ROTULO_ANCHO / 2).dp, y.dp)
                            .graphicsLayer { alpha = ((llegada(ms(), i) - .96f) / .04f).coerceIn(0f, 1f) * entrada.tinta * toque.tinta(i) },
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Column(Modifier.background(t.superficie, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(pieza.pago.nombre, style = StmType.micro, color = t.texto, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            ImporteSuelto(importeDe(pieza.pago), StmType.micro, t.texto, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            // Encima de todo: los pagos, que no tapa ningún rótulo.
            Canvas(Modifier.matchParentSize().pointerInput(dibujo, toque) { detectTapGestures { toque.toca(dibujo.tocado(it.x / density.toDouble(), it.y / density.toDouble())) } }) {
                val tinta = entrada.tinta
                if (tinta <= 0f) return@Canvas
                val u = density
                dibujo.piezas.forEachIndexed { i, pieza ->
                    val llega = if (ms() >= DURA) 1f else llegada(ms(), i)
                    val r = pieza.radio.toFloat() * (llega * 4).coerceIn(0f, 1f)
                    if (r > 0f) drawCircle(t.acento, r * u, sitio(dibujo, pieza, llega) * u, alpha = tinta * toque.tinta(i))
                }
            }
            // Si no había sitio sin pagos, encima de ellos: el rótulo de un aro siempre se lee.
            dibujo.aros.forEachIndexed { i, aro -> if (aro.encima) rotuloDeAro(i) }
        }
        Spacer(Modifier.height(6.dp))
        val elegido = pagos.getOrNull(toque.parte)
        // Sin pagos no hay nada que tocar: ni la pista.
        PieDeToque(
            elegido?.nombre, elegido?.let { importeDe(it) }, stringResource(R.string.orbita_toca_un_pago).takeUnless { orbita.vacia }, t.texto, t.texto2,
            pagos.map { it.nombre to importeDe(it) },
        )
    }
}
