package com.savethemoney.android.ui.movimiento

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/** Las siete duraciones de la tabla de animaciones (ORC-486), y el fundido que queda con «Quitar animaciones». */
object Movimiento {
    const val GRAFICO_MS = 600
    const val NORMAL_MS = 240

    /** Entre una barra y la siguiente. */
    const val ESCALON_MS = 40
    val curvaGrafico: Easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    val curvaNormal: Easing = EaseInOut

    /** Pulsar y soltar. */
    fun <T> toque(): FiniteAnimationSpec<T> = tween(100, easing = EaseOut)

    /** Cursor, foco y chips. */
    fun <T> rapido(): FiniteAnimationSpec<T> = tween(160, easing = EaseOut)

    /** Hojas, avisos y cambio de pestaña. */
    fun <T> normal(): FiniteAnimationSpec<T> = tween(NORMAL_MS, easing = curvaNormal)

    /** Entrada de gráficos. */
    fun <T> grafico(): FiniteAnimationSpec<T> = tween(GRAFICO_MS, easing = curvaGrafico)

    /** Una tarjeta al soltarla. */
    fun <T> soltar(): FiniteAnimationSpec<T> = muelle(rigidez = 380f, freno = 27f)

    /** Lo que se aparta. */
    fun <T> reacomodo(): FiniteAnimationSpec<T> = muelle(rigidez = 300f, freno = 30f)

    /** Una tarjeta al levantarla. */
    fun <T> levantar(): FiniteAnimationSpec<T> = muelle(rigidez = 500f, freno = 32f)

    /** Lo único que queda sin movimiento. */
    fun <T> fundido(): FiniteAnimationSpec<T> = tween(100, easing = LinearEasing)

    /** La tabla da el freno; Compose pide la proporción con el que ya no deja rebotar. */
    private fun <T> muelle(rigidez: Float, freno: Float): FiniteAnimationSpec<T> = spring(freno / (2 * sqrt(rigidez)), rigidez)
}

/** «Quitar animaciones» del sistema. Las piezas de este paquete ya lo miran: quien las usa no tiene que hacerlo. */
fun sinMovimiento(): Boolean = !ValueAnimator.areAnimatorsEnabled()

private object ConSuTiempo : MotionDurationScale {
    override val scaleFactor = 1f
}

/**
 * Lo que tiene que verse aunque se hayan quitado las animaciones: los fundidos cortos y la luz lima. Sin esto, Compose las
 * termina en el primer fotograma.
 */
internal suspend fun aunSinMovimiento(block: suspend CoroutineScope.() -> Unit) =
    if (sinMovimiento()) withContext(ConSuTiempo, block) else coroutineScope(block)

/** Un cambio de opacidad: con [spec] o, sin movimiento, en 100 ms. */
internal suspend fun <T, V : AnimationVector> Animatable<T, V>.funde(a: T, spec: FiniteAnimationSpec<T>) {
    val elegido = if (sinMovimiento()) Movimiento.fundido() else spec
    aunSinMovimiento { animateTo(a, elegido) }
}

/** Un recorrido, una escala o un giro: con [spec] o, sin movimiento, directo al final. [enCada], en cada paso. */
internal suspend fun <T, V : AnimationVector> Animatable<T, V>.recorre(a: T, spec: FiniteAnimationSpec<T>, enCada: (Animatable<T, V>.() -> Unit)? = null) {
    if (sinMovimiento()) {
        snapTo(a)
        enCada?.invoke(this)
    } else {
        animateTo(a, spec, block = enCada)
    }
}
