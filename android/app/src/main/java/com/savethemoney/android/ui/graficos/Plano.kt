package com.savethemoney.android.ui.graficos

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.ui.components.anotado
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.funde
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.panel.LETRA_GRANDE
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

// Lo que comparten los gráficos nuevos (GRAFICOS.md y G16 a G21 de animaciones.html): el reloj de su entrada, tocar una parte
// y la letra grande. Cada uno dibuja su cuadro a partir de los milisegundos que lleva; sin movimiento, del último.

/** De 0 a 1, lo que lleva un tramo que empieza a los [inicio] ms y dura [ms], con su [curva]. */
internal fun tramo(t: Float, inicio: Float, ms: Float, curva: Easing): Float = curva.transform(((t - inicio) / ms).coerceIn(0f, 1f))

/** «rapido»: 160 ms con salida suave. Lo usan los rótulos que aparecen. */
internal fun tramoRapido(t: Float, inicio: Float): Float = tramo(t, inicio, 160f, EaseOut)

/** «soltar»: el muelle de rigidez 380 y freno 27, a los [ms] de empezar. Pasa un poco de 1 y vuelve. */
internal fun muelle(ms: Float, rigidez: Float = 380f, freno: Float = 27f): Float {
    if (ms <= 0f) return 0f
    val s = ms / 1000f
    val w = sqrt(rigidez)
    val z = freno / (2 * w)
    val d = w * sqrt(1 - z * z)
    return 1 - exp(-z * w * s) * (cos(d * s) + z * w / d * sin(d * s))
}

/** Lo que una moneda está por encima de su sitio, de 1 (arriba) a 0, con un bote y otro más pequeño. */
internal fun bote(x: Float): Float {
    val v = x.coerceIn(0f, 1f)
    if (v < .55f) return 1 - (v / .55f) * (v / .55f)
    if (v < .82f) {
        val u = (v - .685f) / .135f
        return .07f * (1 - u * u)
    }
    val u = (v - .91f) / .09f
    return .015f * (1 - u * u)
}

/** Con la letra al 200 %, el dibujo va sin rótulos y sus datos salen debajo, en filas. */
@Composable
internal fun letraGrande(): Boolean = LocalDensity.current.fontScale > LETRA_GRANDE

/** Lo que queda de lo que no se ha tocado: el 32 %. */
internal const val APAGADO = .32f

/**
 * Qué parte se ha tocado (G21): sale su nombre e importe y lo demás baja al [APAGADO]. Tocarla otra vez, o fuera, lo
 * deshace. Vibra al elegir. [tinta] es la opacidad de cada parte, con un fundido «rapido» (100 ms sin movimiento).
 */
class Toque internal constructor(private val vibra: (Vibra) -> Unit, private val partes: Int) {
    private var elegida by mutableIntStateOf(-1)
    internal val tintas = List(partes) { Animatable(1f) }

    val parte: Int get() = elegida

    fun toca(i: Int?) {
        elegida = if (i == null || i == elegida || i !in 0 until partes) -1 else i
        if (elegida >= 0) vibra(Vibra.Seleccion)
    }

    fun tinta(i: Int): Float = tintas.getOrNull(i)?.value ?: 1f
}

/** Un [Toque] para [partes] partes; se olvida si cambian los datos ([clave]). */
@Composable
fun recuerdaToque(partes: Int, clave: Any?): Toque {
    val vibra = recuerdaVibracion()
    val toque = remember(partes, clave) { Toque(vibra, partes) }
    LaunchedEffect(toque, toque.parte) {
        toque.tintas.forEachIndexed { i, tinta ->
            launch { tinta.funde(if (toque.parte < 0 || toque.parte == i) 1f else APAGADO, Movimiento.rapido()) }
        }
    }
    return toque
}

/**
 * Lo de debajo del dibujo: el nombre y el importe de lo tocado o, si no hay nada, [pista]. Sin [pista] (un dibujo vacío, sin
 * nada que tocar) se queda en blanco. Sale entero, en las líneas que haga falta. Ocupa siempre lo que ocuparía lo más alto de
 * [pista] y de [todos] (lo que se puede tocar, con su importe), así que al tocar nada da un salto. No la lee TalkBack: lo mismo
 * está en las filas de debajo.
 */
@Composable
internal fun PieDeToque(
    nombre: String?,
    importe: ImporteEscrito?,
    pista: String?,
    color: Color,
    color2: Color,
    todos: List<Pair<String, ImporteEscrito?>> = emptyList(),
) {
    Box(Modifier.fillMaxWidth().heightIn(min = 20.dp).clearAndSetSemantics {}) {
        // Ocupan sitio sin dibujarse: solo para que la caja tenga ya el alto de lo más largo.
        val sinDibujar = Modifier.drawWithContent {}
        if (pista != null) Text(pista, sinDibujar, style = StmType.detalle)
        todos.forEach { (n, i) -> Text(tocado(n, i), sinDibujar, style = StmType.detalle) }
        if (nombre == null) {
            if (pista != null) Text(pista, style = StmType.detalle, color = color2)
        } else {
            Text(tocado(nombre, importe), style = StmType.detalle, color = color)
        }
    }
}

/** «Luz · −64,20 €», con el nombre en seminegrita. La frase se parte donde haga falta, pero el importe no. */
private fun tocado(nombre: String, importe: ImporteEscrito?) = buildAnnotatedString {
    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(nombre) }
    if (importe != null) {
        append(" · ")
        append(importe.anotado(sinCortes = true))
    }
}
