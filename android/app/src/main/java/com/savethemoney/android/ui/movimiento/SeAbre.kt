package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Un hueco que se abre cuando hay [valor] y se cierra cuando deja de haberlo; lo de abajo se aparta a la vez. Mientras se cierra
 * sigue pintando lo último que había, que ya no se lee. Lo que ya estaba al entrar en la pantalla sale abierto, salvo con
 * [alEntrar]: para una fila recién apuntada. Sin movimiento solo se funde.
 */
@Composable
fun <T : Any> SeAbre(valor: T?, modifier: Modifier = Modifier, alEntrar: Boolean = false, contenido: @Composable (T) -> Unit) {
    val abierto = valor != null
    val alto = remember { Animatable(if (abierto && !alEntrar) 1f else 0f) }
    val tinta = remember { Animatable(if (abierto && !alEntrar) 1f else 0f) }
    var ultimo by remember { mutableStateOf(valor) }
    LaunchedEffect(abierto) {
        when {
            abierto -> {
                launch { tinta.funde(1f, Movimiento.normal()) }
                alto.recorre(1f, Movimiento.reacomodo())
            }
            sinMovimiento() -> {
                tinta.funde(0f, Movimiento.rapido())
                alto.snapTo(0f)
                ultimo = null
            }
            else -> {
                launch { tinta.funde(0f, Movimiento.rapido()) }
                alto.recorre(0f, Movimiento.reacomodo())
                ultimo = null
            }
        }
    }
    if (valor != null && valor != ultimo) ultimo = valor
    val pinta = valor ?: ultimo ?: return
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
            .then(if (abierto) Modifier else Modifier.clearAndSetSemantics {}),
    ) { contenido(pinta) }
}

/** Lo mismo para algo que está o no está. */
@Composable
fun SeAbreSi(visible: Boolean, modifier: Modifier = Modifier, alEntrar: Boolean = false, contenido: @Composable () -> Unit) =
    SeAbre(if (visible) Unit else null, modifier, alEntrar) { contenido() }
