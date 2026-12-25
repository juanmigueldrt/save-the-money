package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Lo que tarda en salir lo nuevo, para que lo de antes ya se esté apagando. */
private const val RETRASO_MS = 40

/**
 * El paso de una pantalla a otra. [lado] es 1 al abrir, −1 al volver y 0 si no hay a dónde volver. [conBarra] guarda si la
 * pantalla que se ve lleva la barra de abajo, que no se mueve de una a otra.
 */
class PasoDePantalla(val visible: AnimatedVisibilityScope, val lado: () -> Int, val conBarra: BooleanArray) {
    internal val seVa: Boolean get() = visible.transition.targetState == EnterExitState.PostExit
}

/** Nulo fuera de la app, donde una pantalla se pinta sola. */
val LocalPaso = compositionLocalOf<PasoDePantalla?> { null }

/** Si esta pantalla ya se está yendo: lo que enseña no debe cambiar mientras se apaga. */
@Composable
fun seVa(): Boolean = LocalPaso.current?.seVa == true

/**
 * La pantalla nueva entra por la derecha y la de antes se apaga hacia la izquierda; al volver, al revés. Sin movimiento, la nueva
 * solo se funde. [quieta]: no se desplaza. [yaEstaba]: al entrar no se funde, porque la de antes tenía lo mismo en el mismo sitio.
 */
@Composable
fun Modifier.entraYSale(quieta: Boolean = false, yaEstaba: Boolean = false): Modifier {
    val paso = LocalPaso.current ?: return this
    val transicion = paso.visible.transition
    if (sinMovimiento()) {
        val tinta = remember { Animatable(if (transicion.currentState == EnterExitState.PreEnter && !yaEstaba) 0f else 1f) }
        LaunchedEffect(tinta) { tinta.funde(1f, Movimiento.normal()) }
        return graphicsLayer { alpha = tinta.value }
    }
    val vista by transicion.animateFloat(
        transitionSpec = { if (targetState == EnterExitState.PostExit) Movimiento.toque() else tween(Movimiento.NORMAL_MS, RETRASO_MS, Movimiento.curvaNormal) },
        label = "pantalla",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    return graphicsLayer {
        val sale = transicion.targetState == EnterExitState.PostExit
        alpha = if (yaEstaba && !sale) 1f else vista
        // Así no se recorta la sombra mientras se funde.
        if (quieta) compositingStrategy = CompositingStrategy.ModulateAlpha
        if (!quieta) translationX = (1f - vista) * 24.dp.toPx() * if (sale) -paso.lado() else paso.lado()
    }
}
