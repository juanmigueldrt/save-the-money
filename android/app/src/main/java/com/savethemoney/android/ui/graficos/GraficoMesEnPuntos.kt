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
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.MesEnPuntos
import com.savethemoney.android.data.MesEnPuntosDibujo
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.seVe
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import kotlin.math.max

/** G19: 1,9 s. Los días salen en diagonal, 55 ms por paso; cada punto crece con el muelle «soltar»; el aro de hoy, al final. */
private const val DURA = 1900
private const val PASO = 55f

/** Cuándo empieza un día en la diagonal: su columna más su fila. */
private fun inicio(pieza: MesEnPuntosDibujo.Pieza) = (pieza.columna + pieza.fila) * PASO

/**
 * El mes en puntos de Informes: un círculo por día, de lunes a domingo, y dentro un punto cuya área es lo gastado. Los días
 * que faltan van más claros y hoy lleva un aro. Un solo elemento para TalkBack, con [descripcion]; tocar un día enseña su
 * gasto debajo (G21). Con la letra grande, el número va encima del círculo.
 */
@Composable
fun GraficoMesEnPuntos(puntos: MesEnPuntos, descripcion: String, modifier: Modifier = Modifier) {
    val t = Stm.tokens
    val grande = letraGrande()
    val toque = recuerdaToque(puntos.dias.size, puntos.dias)
    val entrada = recuerdaEntrada("mesEnPuntos", dura = DURA, curva = LinearEasing)
    val iniciales = stringResource(R.string.puntos_iniciales)
    // Lo alto que sale un número con la letra de quien lo usa: con la grande, cada fila le deja ese sitio encima del círculo.
    val medidor = rememberTextMeasurer()
    val densidad = LocalDensity.current
    val numero = remember(densidad) { with(densidad) { medidor.measure("30", StmType.micro.numeros, maxLines = 1).size.height.toDp().value.toDouble() } }
    Column(modifier) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val ancho = maxWidth.value.toDouble()
            val alto = MesEnPuntosDibujo.altoDe(ancho, puntos.filas, grande, numero)
            val dibujo = remember(puntos.dias, ancho, grande, numero) { MesEnPuntosDibujo(puntos, ancho, alto, grande, numero) }
            Box(Modifier.fillMaxWidth().height(alto.dp).seVe(entrada).clearAndSetSemantics { contentDescription = descripcion }) {
                Canvas(
                    Modifier.matchParentSize().pointerInput(dibujo, toque) {
                        detectTapGestures { toque.toca(dibujo.tocado(it.x / density.toDouble(), it.y / density.toDouble())) }
                    },
                ) {
                    cuadro(dibujo, entrada.crece() * DURA, entrada.tinta, toque, t.relleno, t.rellenoFuerte, t.acento, t.texto)
                }
                val columna = dibujo.columna.toFloat()
                iniciales.forEachIndexed { i, letra ->
                    Box(Modifier.width(columna.dp).offset((columna * i).dp, 0.dp).graphicsLayer { alpha = entrada.tinta }, contentAlignment = Alignment.TopCenter) {
                        Text(letra.toString(), style = StmType.micro, color = t.texto2)
                    }
                }
                dibujo.piezas.forEachIndexed { i, pieza ->
                    val y = dibujo.arribaDelNumero(pieza)
                    val color = when {
                        pieza.numeroDentro && !grande -> t.sobreAcento
                        pieza.dia.futuro -> t.texto2
                        else -> t.texto
                    }
                    val aparece = 450f + inicio(pieza) * 1.3f
                    Box(
                        Modifier.width(columna.dp).offset((pieza.x - columna / 2).dp, y.dp)
                            .graphicsLayer { alpha = tramoRapido(entrada.crece() * DURA, aparece) * entrada.tinta * toque.tinta(i) },
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Text(pieza.dia.fecha.dayOfMonth.toString(), style = StmType.micro.numeros, color = color, textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        val elegido = puntos.dias.getOrNull(toque.parte)
        fun importe(d: MesEnPuntos.Dia) = d.takeUnless { it.futuro }?.let { Money.escrito(-it.importe, signed = it.importe != 0L) }
        PieDeToque(
            elegido?.let { Fechas.diaSemana(it.fecha) },
            elegido?.let { importe(it) },
            // Un mes sin gasto no tiene nada que enseñar al tocar: sin la pista.
            stringResource(R.string.puntos_toca_un_dia).takeUnless { puntos.vacio }, t.texto, t.texto2,
            puntos.dias.map { Fechas.diaSemana(it.fecha) to importe(it) },
        )
    }
}

/** El cuadro a los [ms] de empezar, como `MesPuntos.cuadro(t)` de G19. */
private fun DrawScope.cuadro(dibujo: MesEnPuntosDibujo, ms: Float, tinta: Float, toque: Toque, relleno: Color, rellenoFuerte: Color, acento: Color, texto: Color) {
    if (tinta <= 0f) return
    val u = density
    val curva = Movimiento.curvaGrafico
    val fondo = dibujo.fondo.toFloat()
    dibujo.piezas.forEachIndexed { i, pieza ->
        val parte = tinta * toque.tinta(i)
        val ini = inicio(pieza)
        val centro = Offset(pieza.x.toFloat() * u, pieza.y.toFloat() * u)
        val circulo = fondo * tramo(ms, 50 + ini * .7f, 400f, curva)
        if (circulo > 0f) drawCircle(if (pieza.dia.futuro) relleno else rellenoFuerte, circulo * u, centro, alpha = parte)
        if (pieza.radio > 0) {
            val m = if (ms >= DURA) 1f else muelle(ms - (350 + ini * 1.3f))
            drawCircle(acento, max(0f, pieza.radio.toFloat() * m) * u, Offset(pieza.x.toFloat() * u, pieza.yPunto.toFloat() * u), alpha = parte)
        }
        if (pieza.dia.hoy) {
            val aro = (fondo + .5f) * tramo(ms, 1100f, 400f, curva)
            if (aro > 0f) drawCircle(texto, aro * u, centro, alpha = tinta, style = Stroke(2 * u))
        }
    }
}
