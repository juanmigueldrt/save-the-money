package com.savethemoney.android.ui.panel

import android.animation.ValueAnimator
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/** Las curvas de TOKENS.md, apartado «Movimiento». */
object Movimiento {
    fun <T> toque(): FiniteAnimationSpec<T> = tween(100, easing = LinearOutSlowInEasing)
    fun <T> soltar(): FiniteAnimationSpec<T> = spring(0.69f, 380f)
    fun <T> reacomodo(): FiniteAnimationSpec<T> = spring(0.87f, 300f)
    fun <T> levantar(): FiniteAnimationSpec<T> = spring(0.72f, 500f)
}

/**
 * «Quitar animaciones» del sistema. Compose ya deja sin recorrido las animaciones; con esto se quitan además la escala y el giro.
 */
fun sinMovimiento(): Boolean = !ValueAnimator.areAnimatorsEnabled()
