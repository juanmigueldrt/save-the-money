package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savethemoney.android.ui.theme.Stm
import kotlinx.coroutines.delay

/** Lo que espera un botón o una casilla antes de decir que está guardando: si va rápido, no hay giro. */
const val TARDA_MS = 300L

/**
 * De 0 a 1 según [si], desde donde esté; al entrar ya está en su sitio. Sin movimiento llega de golpe, salvo que sea [soloTinta]: un
 * color o una opacidad, que se funden.
 */
@Composable
internal fun recuerdaPaso(si: Boolean, spec: FiniteAnimationSpec<Float> = Movimiento.rapido(), soloTinta: Boolean = false): Animatable<Float, AnimationVector1D> {
    val paso = remember { Animatable(if (si) 1f else 0f) }
    LaunchedEffect(si) {
        val a = if (si) 1f else 0f
        if (soloTinta) paso.funde(a, spec) else paso.recorre(a, spec)
    }
    return paso
}

/** De [a] a [b], con [p] de 0 a 1. */
internal fun mezcla(a: Float, b: Float, p: Float): Float = a + (b - a) * p

/** Lo que se desliza o gira al cambiar [clave]: sin movimiento sale ya en su sitio, con un fundido. */
@Composable
internal fun Modifier.fundeSinMovimiento(clave: Any?): Modifier = if (sinMovimiento()) seFunde(clave) else this

/** Si algo [enMarcha] ya tarda: verdadero cuando lleva [TARDA_MS]. */
@Composable
fun recuerdaSiTarda(enMarcha: Boolean): Boolean {
    var tarda by remember { mutableStateOf(false) }
    LaunchedEffect(enMarcha) {
        if (enMarcha) delay(TARDA_MS)
        tarda = enMarcha
    }
    return tarda && enMarcha
}

/** El giro de lo que está trabajando. Sigue girando con las animaciones quitadas, porque es lo que lo dice. */
@Composable
fun Giro(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    val vuelta = remember { Animatable(0f) }
    LaunchedEffect(Unit) { aunSinMovimiento { vuelta.animateTo(360f, infiniteRepeatable(tween(900, easing = LinearEasing))) } }
    Canvas(modifier.size(size)) {
        val grosor = 2.5.dp.toPx()
        rotate(vuelta.value) {
            drawArc(
                color, -90f, 270f, useCenter = false, topLeft = Offset(grosor / 2, grosor / 2),
                size = Size(this.size.width - grosor, this.size.height - grosor), style = Stroke(grosor, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * Casilla redonda: se llena desde el centro con [relleno] y se dibuja el ✓. Con [gira] se está guardando y tarda. No se lee ni se
 * toca: eso es de quien la lleva.
 */
@Composable
fun CasillaRedonda(marcada: Boolean, relleno: Color, tinta: Color, modifier: Modifier = Modifier, lado: Dp = 32.dp, gira: Boolean = false) {
    val t = Stm.tokens
    val lleno = recuerdaPaso(marcada, if (marcada) Movimiento.normal() else Movimiento.rapido(), soloTinta = true)
    val borde = recuerdaPaso(marcada, soloTinta = true)
    Box(modifier.size(lado), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val radio = size.minDimension / 2
            drawCircle(t.superficie, radio)
            // Sin movimiento no crece: sale entera, con un fundido.
            val parte = lleno.value.coerceIn(0f, 1f)
            if (parte > 0f) drawCircle(relleno, if (sinMovimiento()) radio else radio * parte, alpha = if (sinMovimiento()) parte else 1f)
            val grosor = 1.5.dp.toPx()
            drawCircle(lerp(t.bordeControl, t.texto, borde.value), radio - grosor / 2, style = Stroke(grosor))
        }
        if (gira) Giro(if (marcada) tinta else t.texto, size = lado / 2)
        TicQueSeDibuja(marcada && !gira, tinta, size = if (lado < 32.dp) 16.dp else 18.dp, retraso = 100)
    }
}

/** El punto de una opción: crece en la elegida y se encoge en la otra. No se lee: lo dice la fila. */
@Composable
fun PuntoDeOpcion(elegida: Boolean, modifier: Modifier = Modifier) {
    val t = Stm.tokens
    val tamano = recuerdaPaso(elegida, soloTinta = true)
    Canvas(modifier.size(24.dp)) {
        val p = tamano.value.coerceIn(0f, 1f)
        val grosor = 2.dp.toPx()
        drawCircle(lerp(t.bordeControl, t.texto, p), size.minDimension / 2 - grosor / 2, style = Stroke(grosor))
        if (p > 0f) drawCircle(t.texto, 5.dp.toPx() * if (sinMovimiento()) 1f else p, alpha = p)
    }
}

/** El borde de una opción con esquinas de [radio]: fino, y negro y doble en la elegida. Pasa de una a otra con un fundido. */
@Composable
fun Modifier.bordeDeOpcion(elegida: Boolean, radio: Dp = 16.dp): Modifier {
    val t = Stm.tokens
    val paso = recuerdaPaso(elegida, soloTinta = true)
    return drawWithContent {
        drawContent()
        val pinta = { grosor: Float, color: Color, alfa: Float ->
            drawRoundRect(
                color, Offset(grosor / 2, grosor / 2), Size(size.width - grosor, size.height - grosor), CornerRadius(radio.toPx() - grosor / 2),
                alpha = alfa, style = Stroke(grosor),
            )
        }
        pinta(1.dp.toPx(), t.borde, 1f)
        if (paso.value > 0f) pinta(2.dp.toPx(), t.texto, paso.value)
    }
}

/**
 * Lo que hay debajo de un selector: al cambiar [puesto], lo de antes se apaga hacia un lado y lo nuevo entra 24 por el otro. El
 * [contenido] tiene que salir del puesto que recibe, porque los dos se ven a la vez.
 */
@Composable
fun CambiaDeLado(puesto: Int, modifier: Modifier = Modifier, contenido: @Composable (Int) -> Unit) {
    if (sinMovimiento()) return Box(modifier.fillMaxWidth().seFunde(puesto)) { contenido(puesto) }
    val salto = with(LocalDensity.current) { 24.dp.roundToPx() }
    AnimatedContent(
        puesto, modifier.fillMaxWidth(),
        transitionSpec = {
            val lado = if (targetState > initialState) salto else -salto
            val entra = fadeIn(tween(Movimiento.NORMAL_MS, 40, Movimiento.curvaNormal)) + slideInHorizontally(tween(Movimiento.NORMAL_MS, 40, Movimiento.curvaNormal)) { lado }
            entra togetherWith fadeOut(Movimiento.toque()) + slideOutHorizontally(Movimiento.toque()) { -lado } using null
        },
        label = "lado",
    ) { contenido(it) }
}
