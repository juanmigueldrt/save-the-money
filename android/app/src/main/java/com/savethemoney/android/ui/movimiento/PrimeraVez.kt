package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.savethemoney.android.ui.Bloqueo
import com.savethemoney.android.ui.LocalSession
import java.time.LocalDate

/**
 * Qué gráficos han entrado ya hoy: cada uno se dibuja la primera vez del día y las demás ya está ahí. Se guarda en este
 * dispositivo, en un solo texto que caduca al cambiar de día. Los que son de una cosa (una cuenta, una meta) entran una vez por cada
 * una, y eso solo está en memoria: su id no se guarda.
 */
class PrimeraVez(private val lee: () -> String?, private val guarda: (String) -> Unit) {
    private var dia: LocalDate? = null
    private val cosas = HashSet<Pair<String, String>>()

    fun falta(clave: String, hoy: LocalDate, cosa: String? = null): Boolean = if (cosa == null) clave !in vistos(hoy) else dia != hoy || clave to cosa !in cosas

    fun apunta(clave: String, hoy: LocalDate, cosa: String? = null) {
        if (!falta(clave, hoy, cosa)) return
        if (cosa == null) return guarda((listOf(hoy.toString()) + vistos(hoy) + clave).joinToString(SEPARA))
        if (dia != hoy) cosas.clear()
        dia = hoy
        cosas += clave to cosa
    }

    /** Al cerrar sesión, también lo que solo está en memoria. */
    fun olvida() {
        cosas.clear()
        guarda("")
    }

    private fun vistos(hoy: LocalDate): List<String> = lee().orEmpty().split(SEPARA).let { if (it.first() == hoy.toString()) it.drop(1) else emptyList() }

    companion object {
        const val CLAVE = "animaciones_de_hoy"
        private const val SEPARA = "|"

        /** La de la app. Nula en las capturas y en las pruebas: todo sale ya dibujado. */
        var app: PrimeraVez? = null
    }
}

/** Cuánto lleva la pieza [i] a los [ms] de empezar: salen una detrás de otra. */
internal fun avanceDePieza(i: Int, ms: Float, dura: Int, curva: Easing): Float = curva.transform(((ms - i * Movimiento.ESCALON_MS) / dura).coerceIn(0f, 1f))

/** La entrada de un gráfico de varias piezas. Se lee al pintar. */
class Entrada internal constructor(internal val falta: Boolean, private val dura: Int, private val curva: Easing, private val cola: Boolean = false) {
    internal val reloj = Animatable(if (falta) 0f else FIN)
    internal val opacidad = Animatable(1f)
    private var pendiente by mutableStateOf(falta)
    internal var aLaVista by mutableStateOf(false)

    /** De 0 a 1, cuánto ha crecido la pieza [i]. */
    fun crece(i: Int = 0): Float = avanceDePieza(i, reloj.value, dura, curva)

    /** De 0 a 1, lo que sale cuando ha terminado lo demás: la previsión de una línea. */
    fun creceLaCola(): Float = Movimiento.curvaNormal.transform(((reloj.value - dura) / Movimiento.NORMAL_MS).coerceIn(0f, 1f))

    /** Sin movimiento, la pieza sale entera y solo se funde. */
    val tinta: Float get() = if (pendiente) 0f else opacidad.value

    /** Si el bloqueo la corta a medias, al volver sigue desde donde estaba. */
    internal suspend fun entra(piezas: Int) {
        if (reloj.value == FIN && opacidad.value == 1f) return
        val quieta = sinMovimiento()
        // Con el reloj ya al final, solo le quedaba terminar de fundirse.
        if (quieta && reloj.value != FIN) opacidad.snapTo(0f)
        pendiente = false
        if (!quieta && reloj.value != FIN) {
            val total = dura + (piezas - 1).coerceAtLeast(0) * Movimiento.ESCALON_MS + if (cola) Movimiento.NORMAL_MS else 0
            reloj.animateTo(total.toFloat(), tween((total - reloj.value).toInt().coerceAtLeast(0), easing = LinearEasing))
        }
        reloj.snapTo(FIN)
        opacidad.funde(1f, Movimiento.rapido())
    }

    private companion object {
        /** Más de lo que tarda cualquier gráfico: todas las piezas han llegado. */
        const val FIN = 1_000_000f
    }
}

/**
 * La entrada del gráfico [clave], de [piezas] que salen una detrás de otra. Solo se mueve la primera vez del día; hay que poner
 * [seVe] en lo que se dibuja, porque espera a estar en pantalla. [clave], sin nombres ni datos: se guarda. [cosa], el id de lo que
 * dibuja si hay varias iguales: entra una vez por cada una, y no se guarda. [cola], si al final sale algo más.
 */
@Composable
fun recuerdaEntrada(
    clave: String,
    piezas: Int = 1,
    dura: Int = Movimiento.GRAFICO_MS,
    curva: Easing = Movimiento.curvaGrafico,
    cola: Boolean = false,
    cosa: String? = null,
): Entrada {
    val hoy = LocalSession.current.finance?.today() ?: LocalDate.now()
    val entrada = remember(clave, cosa) { Entrada(PrimeraVez.app?.falta(clave, hoy, cosa) == true, dura, curva, cola) }
    // Tapada por el bloqueo no la ve nadie: espera.
    val empieza = entrada.falta && entrada.aLaVista && !Bloqueo.app.bloqueada
    LaunchedEffect(entrada, empieza) {
        if (empieza) {
            PrimeraVez.app?.apunta(clave, hoy, cosa)
            entrada.entra(piezas)
        }
    }
    return entrada
}

/** Avisa a [entrada] cuando se ve al menos la mitad. */
fun Modifier.seVe(entrada: Entrada?): Modifier = if (entrada == null) this else onGloballyPositioned {
    if (!entrada.aLaVista && it.size.height > 0) entrada.aLaVista = it.boundsInRoot().height >= it.size.height / 2f
}
