package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.LocalStmTokens
import com.savethemoney.android.ui.theme.StmShapes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val OSCURO = 0.08f
private const val ENCOGE = 0.02f

/** Cuánto está pulsado algo, de 0 a 1. Un toque corto llega abajo antes de volver: si no, no se vería. */
private class Pulso {
    val valor = Animatable(0f)
    private var dedos = 0
    private var baja: Job? = null

    fun sigue(scope: CoroutineScope, i: Interaction) {
        when (i) {
            is PressInteraction.Press -> {
                dedos++
                baja = scope.launch { valor.funde(1f, Movimiento.toque()) }
            }
            is PressInteraction.Release, is PressInteraction.Cancel -> {
                dedos--
                val antes = baja
                scope.launch {
                    antes?.join()
                    if (dedos <= 0) valor.funde(0f, Movimiento.toque())
                }
            }
        }
    }
}

/**
 * Lo que contesta todo lo que se toca: se oscurece al pulsarlo y con el puntero encima, y con el teclado lleva dentro el anillo de
 * foco, con su [forma]. [tinta] es el color del texto de encima, que es el que oscurece; sin él, el del tema.
 */
data class Oscurece(private val forma: Shape = StmShapes.interior, private val tinta: Color = Color.Unspecified) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = NodoQueOscurece(interactionSource, forma, tinta)
}

private class NodoQueOscurece(private val fuente: InteractionSource, private val forma: Shape, private val tinta: Color) :
    Modifier.Node(),
    DrawModifierNode,
    CompositionLocalConsumerModifierNode {
    private val pulso = Pulso()
    private val encima = Animatable(0f)
    private val foco = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            fuente.interactions.collect { i ->
                pulso.sigue(coroutineScope, i)
                when (i) {
                    is HoverInteraction.Enter -> coroutineScope.launch { encima.funde(1f, Movimiento.rapido()) }
                    is HoverInteraction.Exit -> coroutineScope.launch { encima.funde(0f, Movimiento.rapido()) }
                    is FocusInteraction.Focus -> coroutineScope.launch { foco.funde(1f, Movimiento.rapido()) }
                    is FocusInteraction.Unfocus -> coroutineScope.launch { foco.funde(0f, Movimiento.rapido()) }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val oscuro = OSCURO * (pulso.valor.value + encima.value)
        if (oscuro <= 0f && foco.value <= 0f) return
        val colores = currentValueOf(LocalStmTokens)
        if (oscuro > 0f) drawRect(tinta.takeOrElse { colores.texto }, alpha = oscuro)
        if (foco.value > 0f) {
            val grosor = Dimens.focoAnillo.toPx()
            val dentro = Size((size.width - grosor).coerceAtLeast(0f), (size.height - grosor).coerceAtLeast(0f))
            translate(grosor / 2, grosor / 2) {
                drawOutline(forma.createOutline(dentro, layoutDirection, this), colores.foco, alpha = foco.value, style = Stroke(grosor))
            }
        }
    }
}

/**
 * Un botón o una tarjeta: encoge al 98 % mientras se pulsa, y sin movimiento solo se oscurece. Va antes que el fondo y con la misma
 * [fuente] que el toque. Las filas de una lista no lo llevan.
 */
@Composable
fun Modifier.encoge(fuente: InteractionSource): Modifier {
    val pulso = remember(fuente) { Pulso() }
    LaunchedEffect(pulso) { fuente.interactions.collect { pulso.sigue(this, it) } }
    return graphicsLayer {
        val escala = if (sinMovimiento()) 1f else 1f - ENCOGE * pulso.valor.value
        scaleX = escala
        scaleY = escala
    }
}
