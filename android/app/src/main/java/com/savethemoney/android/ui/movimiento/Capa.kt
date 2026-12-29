package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import com.savethemoney.android.ui.LocalSinGuardar
import com.savethemoney.android.ui.SinGuardar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Si al soltar una hoja se cierra: la han bajado más de un tercio, o la han lanzado hacia abajo. [velocidad], en dp por segundo. */
internal fun seCierraAlSoltar(bajada: Float, alto: Int, velocidad: Float): Boolean = bajada > alto * 0.3f || velocidad > 600f

/**
 * Una hoja o un diálogo encima de la pantalla: entra al ponerla y, al cerrarla, sale antes de avisar a quien la abrió. Si este la
 * deja puesta, vuelve a entrar. Con un formulario a medias dentro, [sinGuardar] pregunta antes de empezar a salir.
 */
@Stable
class Capa internal constructor(
    private val scope: CoroutineScope, private val alCerrar: State<() -> Unit>, private val salida: FiniteAnimationSpec<Float>, private val sinGuardar: SinGuardar? = null,
) {
    private val vista = Animatable(0f)
    private var alto by mutableIntStateOf(0)
    private var bajada by mutableFloatStateOf(0f)
    // Lo cuenta [Capas.yendose] mientras sale.
    private var saliendo = false
        set(valor) {
            if (field != valor) Capas.yendose += if (valor) 1 else -1
            field = valor
        }

    /** Lo que se ve del velo: también se aclara al bajar la hoja con el dedo. */
    val velo: Float get() = vista.value.coerceIn(0f, 1f) * if (alto > 0) 1f - 0.8f * (bajada / alto).coerceIn(0f, 1f) else 1f

    internal suspend fun entra() = vista.funde(1f, Movimiento.normal())

    fun cierra() = sal(salida)

    private fun sal(spec: FiniteAnimationSpec<Float>) = sinGuardar?.sal(this) { cierra(spec) } ?: cierra(spec)

    private fun cierra(spec: FiniteAnimationSpec<Float>) {
        if (saliendo) return
        saliendo = true
        scope.launch {
            vista.funde(0f, spec)
            alCerrar.value()
            withFrameNanos {}
            saliendo = false
            bajada = 0f
            sinGuardar?.vuelve(this@Capa)
            entra()
        }
    }

    /** Al quitarla de la pantalla a medio salir, deja de contar como que se va. */
    internal fun quitada() {
        saliendo = false
    }

    /** La hoja sube desde abajo. Sin movimiento, se funde en su sitio. */
    fun hoja(): Modifier = Modifier.onSizeChanged { alto = it.height }.graphicsLayer {
        val v = vista.value.coerceIn(0f, 1f)
        translationY = bajada + if (sinMovimiento()) 0f else (1f - v) * (size.height - bajada)
        alpha = if (sinMovimiento()) v else 1f
    }

    /** El diálogo crece un poco al salir; al cerrarse solo se funde. */
    fun dialogo(): Modifier = Modifier.graphicsLayer {
        alpha = vista.value.coerceIn(0f, 1f)
        val escala = if (saliendo || sinMovimiento()) 1f else mezcla(0.96f, 1f, alpha)
        scaleX = escala
        scaleY = escala
    }

    /** La barrita de arriba de la hoja, que se arrastra hacia abajo. */
    @Composable
    fun asa(): Modifier {
        val densidad = LocalDensity.current.density
        return Modifier.draggable(
            rememberDraggableState { bajada = (bajada + it).coerceAtLeast(0f) }, Orientation.Vertical,
            onDragStopped = { velocidad -> suelta(velocidad / densidad) },
        )
    }

    private fun suelta(velocidad: Float) {
        val fuera = seCierraAlSoltar(bajada, alto, velocidad)
        if (fuera) sal(Movimiento.reacomodo())
        // También si pregunta: la hoja espera la respuesta en su sitio.
        if (!fuera || sinGuardar?.hayCambios(this) == true) scope.launch { Animatable(bajada).recorre(0f, Movimiento.reacomodo()) { bajada = value.coerceAtLeast(0f) } }
    }
}

/** Con [alCerrar], lo que hace quien la abrió para quitarla. [salida], lo que tarda en irse. */
@Composable
internal fun recuerdaCapa(alCerrar: () -> Unit, salida: FiniteAnimationSpec<Float> = Movimiento.normal()): Capa {
    val scope = rememberCoroutineScope()
    val ultimo = rememberUpdatedState(alCerrar)
    val sinGuardar = LocalSinGuardar.current
    val capa = remember { Capa(scope, ultimo, salida, sinGuardar) }
    LaunchedEffect(capa) { capa.entra() }
    DisposableEffect(capa) {
        Capas.abiertas++
        onDispose {
            Capas.abiertas--
            capa.quitada()
        }
    }
    return capa
}

/** Cuántas hojas y diálogos hay abiertos, contando los que se están yendo. Lo mira el menú para saber si una opción abrió algo. */
internal object Capas {
    var abiertas by mutableIntStateOf(0)

    /** Cuántas se están yendo. Mientras alguna se va, Escape no hace Atrás. */
    var yendose by mutableIntStateOf(0)
}

/**
 * Si, al cerrarse un menú, el foco vuelve a su botón: solo con TalkBack o el teclado ([conFoco]) y si no queda encima nada abierto
 * desde el menú (hay tantas capas como al abrirlo). Si una opción abrió una hoja o un diálogo, se espera a que se cierre.
 */
internal fun vuelveAlBoton(conFoco: Boolean, capasAlAbrir: Int, capasAhora: Int): Boolean = conFoco && capasAhora <= capasAlAbrir

/** La hoja o el diálogo en que se está. */
internal val LocalCapa = staticCompositionLocalOf<Capa?> { null }

/** Cierra la hoja o el diálogo de encima, con su salida. Nulo si no hay ninguno. */
val LocalCierraCapa = staticCompositionLocalOf<(() -> Unit)?> { null }
