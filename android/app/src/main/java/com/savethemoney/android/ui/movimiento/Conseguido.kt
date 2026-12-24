package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val RAYITAS = 6

/** Cuánto se ven las rayitas sin movimiento, antes de irse. */
private const val RAYITAS_MS = 600L

/**
 * Una meta que se consigue: al pasar [hecho] a verdadero, el dibujo crece un poco y vuelve, le salen unas rayitas a mano y el
 * móvil vibra. Una sola vez; si ya estaba conseguida al entrar, no hace nada.
 */
@Composable
fun Celebra(hecho: Boolean, modifier: Modifier = Modifier, dibujo: @Composable () -> Unit) {
    val color = Stm.tokens.texto
    val vibra = recuerdaVibracion()
    val anterior = remember { arrayOf(hecho) }
    val escala = remember { Animatable(1f) }
    // Cada rayita se ve de [cola] a [punta]: sale del dibujo y se borra por el mismo lado.
    val punta = remember { Animatable(0f) }
    val cola = remember { Animatable(0f) }
    val tinta = remember { Animatable(0f) }
    LaunchedEffect(hecho) {
        val antes = anterior[0]
        anterior[0] = hecho
        if (antes || !hecho) {
            escala.snapTo(1f)
            tinta.snapTo(0f)
            return@LaunchedEffect
        }
        vibra(Vibra.Exito)
        cola.snapTo(0f)
        if (sinMovimiento()) {
            punta.snapTo(1f)
            tinta.funde(1f, Movimiento.rapido())
            delay(RAYITAS_MS)
            tinta.funde(0f, Movimiento.rapido())
            return@LaunchedEffect
        }
        punta.snapTo(0f)
        tinta.snapTo(1f)
        launch {
            escala.animateTo(1.12f, Movimiento.levantar())
            escala.animateTo(1f, Movimiento.soltar())
        }
        punta.animateTo(1f, Movimiento.normal())
        cola.animateTo(1f, Movimiento.normal())
        tinta.snapTo(0f)
    }
    Box(
        modifier.drawWithContent {
            drawContent()
            if (tinta.value <= 0f || cola.value >= punta.value) return@drawWithContent
            // El dibujo puede ser mayor o menor: las rayitas empiezan siempre 3 por fuera.
            val dentro = size.minDimension / 2 + 3.dp.toPx()
            repeat(RAYITAS) { i ->
                val angulo = (-195 + 135f / (RAYITAS - 1) * i) * PI / 180 + if (i % 2 == 1) 0.06 else -0.05
                val rumbo = Offset(cos(angulo).toFloat(), sin(angulo).toFloat())
                val largo = 6.dp.toPx() * (1 + i % 3 * 0.4f)
                drawLine(
                    color, center + rumbo * (dentro + largo * cola.value), center + rumbo * (dentro + largo * punta.value),
                    2.6.dp.toPx(), StrokeCap.Round, alpha = tinta.value,
                )
            }
        }.graphicsLayer {
            scaleX = escala.value
            scaleY = escala.value
        },
    ) { dibujo() }
}

/** El ✓ que sustituye al porcentaje de una meta conseguida. [lee]: lo que dice TalkBack, porque el ✓ no se lee. */
@Composable
fun SelloConseguido(lee: String, estrena: Boolean, modifier: Modifier = Modifier) {
    val t = Stm.tokens
    val escala = remember { Animatable(if (estrena && !sinMovimiento()) 0.6f else 1f) }
    LaunchedEffect(Unit) { escala.recorre(1f, Movimiento.soltar()) }
    Box(
        modifier.graphicsLayer {
            scaleX = escala.value
            scaleY = escala.value
        }.size(32.dp).clip(StmShapes.completo).background(t.lima).border(1.5.dp, t.texto, StmShapes.completo).clearAndSetSemantics { contentDescription = lee },
        contentAlignment = Alignment.Center,
    ) { TicQueSeDibuja(true, t.sobreLima, retraso = 80, estrena = estrena) }
}
