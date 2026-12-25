package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Un hueco que se abre cuando hay [valor] y se cierra cuando deja de haberlo; lo de abajo se aparta a la vez. Mientras se cierra
 * sigue pintando lo último que había, que ya no se lee. Lo que ya estaba al entrar en la pantalla sale abierto, salvo con
 * [alEntrar]: para una fila recién apuntada. Con [deGolpe] solo se cierra: para una lista que llega. Sin movimiento solo se funde.
 * [alCerrarse], cuando ya no se ve.
 */
@Composable
fun <T : Any> SeAbre(
    valor: T?,
    modifier: Modifier = Modifier,
    alEntrar: Boolean = false,
    deGolpe: Boolean = false,
    alCerrarse: () -> Unit = {},
    contenido: @Composable (T) -> Unit,
) {
    val abierto = valor != null
    val alto = remember { Animatable(if (abierto && !alEntrar) 1f else 0f) }
    val tinta = remember { Animatable(if (abierto && !alEntrar) 1f else 0f) }
    // No es estado: solo se lee cuando deja de haber valor, y eso ya vuelve a componer.
    val ultimo = remember { Ultimo<T>() }
    var cerrado by remember { mutableStateOf(!abierto) }
    val avisa by rememberUpdatedState(alCerrarse)
    if (valor != null) ultimo.valor = valor
    LaunchedEffect(abierto) {
        if (abierto) {
            cerrado = false
            if (deGolpe) {
                tinta.snapTo(1f)
                alto.snapTo(1f)
                return@LaunchedEffect
            }
            launch { tinta.funde(1f, Movimiento.normal()) }
            alto.recorre(1f, Movimiento.reacomodo())
            return@LaunchedEffect
        }
        if (cerrado) return@LaunchedEffect
        if (sinMovimiento()) {
            tinta.funde(0f, Movimiento.rapido())
            alto.snapTo(0f)
        } else {
            launch { tinta.funde(0f, Movimiento.rapido()) }
            alto.recorre(0f, Movimiento.reacomodo())
        }
        ultimo.valor = null
        cerrado = true
        avisa()
    }
    val pinta = valor ?: ultimo.valor.takeIf { !cerrado } ?: return
    Column(
        modifier
            .graphicsLayer {
                alpha = tinta.value
                // Abierto del todo no se recorta: hay sombras y anillos de foco que sobresalen.
                clip = alto.value < 1f
            }
            .layout { medible, limites ->
                val pieza = medible.measure(limites.copy(minHeight = 0))
                layout(pieza.width, (pieza.height * alto.value).roundToInt().coerceAtLeast(0)) { pieza.place(0, 0) }
            }
            .then(if (abierto) Modifier else Modifier.clearAndSetSemantics {}.sinToques()),
    ) { contenido(pinta) }
}

/** Lo que se está cerrando ya no se toca: un segundo toque repetiría lo que lo ha cerrado. */
internal fun Modifier.sinToques() = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
}

private class Ultimo<T> {
    var valor: T? = null
}

/** Lo mismo para algo que está o no está. */
@Composable
fun SeAbreSi(visible: Boolean, modifier: Modifier = Modifier, alEntrar: Boolean = false, contenido: @Composable () -> Unit) =
    SeAbre(if (visible) Unit else null, modifier, alEntrar) { contenido() }
