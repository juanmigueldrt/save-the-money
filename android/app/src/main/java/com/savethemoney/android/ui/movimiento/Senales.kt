package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.theme.Stm
import kotlinx.coroutines.delay

private const val LUZ = 0.4f
private const val LUZ_MS = 700L

/**
 * La luz lima detrás de una fila nueva o cambiada, para encontrarla: se ve 700 ms y se apaga sola. Se enciende cada vez que
 * cambia [senal]; nula, no hay nada que señalar. No es movimiento, así que se queda con las animaciones quitadas. [encima], para
 * una tarjeta, que por detrás la taparía.
 */
@Composable
fun Modifier.luzLima(senal: Any?, encima: Boolean = false): Modifier {
    val lima = Stm.tokens.lima
    val luz = remember { Animatable(0f) }
    LaunchedEffect(senal) {
        if (senal == null) {
            luz.snapTo(0f)
        } else {
            luz.snapTo(LUZ)
            delay(LUZ_MS)
            aunSinMovimiento { luz.animateTo(0f, Movimiento.grafico()) }
        }
    }
    return drawWithContent {
        if (encima) drawContent()
        if (luz.value > 0f) {
            val lado = if (encima) 0f else 6.dp.toPx()
            val alto = if (encima) 0f else 2.dp.toPx()
            val esquina = CornerRadius((if (encima) 24.dp else 16.dp).toPx())
            drawRoundRect(lima, Offset(lado, alto), Size(size.width - lado * 2, size.height - alto * 2), esquina, alpha = luz.value)
        }
        if (!encima) drawContent()
    }
}

/**
 * El ✓ del diseño, que se dibuja de izquierda a derecha al pasar [hecho] a verdadero, [retraso] ms después, y se apaga al dejar
 * de serlo. Si ya estaba hecho al entrar, sale entero, salvo con [estrena]. No se lee: el estado lo dice quien lo lleva.
 */
@Composable
fun TicQueSeDibuja(hecho: Boolean, color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp, retraso: Long = 0, estrena: Boolean = false) {
    val trazo = remember { Animatable(if (hecho && !estrena) 1f else 0f) }
    val tinta = remember { Animatable(if (hecho && !estrena) 1f else 0f) }
    LaunchedEffect(hecho) {
        when {
            !hecho -> tinta.funde(0f, Movimiento.toque())
            sinMovimiento() -> {
                trazo.snapTo(1f)
                tinta.funde(1f, Movimiento.rapido())
            }
            else -> {
                // Si no había terminado de apagarse, sigue desde donde está.
                if (tinta.value == 0f) {
                    trazo.snapTo(0f)
                    delay(retraso)
                }
                tinta.snapTo(1f)
                trazo.animateTo(1f, Movimiento.rapido())
            }
        }
    }
    StmIcon(
        Iconos.check, color,
        modifier.graphicsLayer { alpha = tinta.value }.drawWithContent { clipRect(right = this.size.width * trazo.value) { this@drawWithContent.drawContent() } },
        size = size,
    )
}

/** Cuándo vibra el móvil: al elegir, al guardar y al fallar. Un botón no vibra solo por tocarlo, y lo que llega de fuera tampoco. */
enum class Vibra(internal val constante: Int) {
    /** Pasar de una opción a otra. */
    Seleccion(HapticFeedbackConstantsCompat.SEGMENT_TICK),

    /** Levantar una tarjeta. */
    Toque(HapticFeedbackConstantsCompat.LONG_PRESS),

    /** Marcar, archivar y deshacer. */
    Leve(HapticFeedbackConstantsCompat.CONTEXT_CLICK),

    /** Ya está guardado. */
    Exito(HapticFeedbackConstantsCompat.CONFIRM),
    Error(HapticFeedbackConstantsCompat.REJECT),
}

/** Vibra según el ajuste del sistema. En los Android que no conocen una vibración se usa la más parecida. */
@Composable
fun recuerdaVibracion(): (Vibra) -> Unit {
    val vista = LocalView.current
    return remember<(Vibra) -> Unit>(vista) { { ViewCompat.performHapticFeedback(vista, it.constante) } }
}
