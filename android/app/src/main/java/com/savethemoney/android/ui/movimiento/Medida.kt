package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.AnnotatedString
import com.savethemoney.android.ui.theme.Stm
import androidx.compose.animation.Animatable as ColorAnimado

/**
 * Lo último que se vio de cada barra y cada línea. Al volver de un formulario la pantalla se crea otra vez, y con esto lo que ha
 * cambiado se mueve desde donde estaba. Solo en memoria: al entrar de nuevo, todo sale ya puesto.
 */
object UltimoVisto {
    private val valores = HashMap<String, List<Float>>()
    /** Con sus pesos, si los tiene (los de un importe suelto, ORC-530). */
    private val textos = HashMap<String, AnnotatedString>()
    private val listas = HashMap<String, List<Any>>()

    /** Aparte de [textos]: una cifra y lo que la rodea se pueden llamar igual, y la cifra enseña lo suyo tal cual. */
    private val vistas = HashMap<String, String>()

    /** Si a la pantalla de ahora se ha llegado con «Atrás». */
    var volviendo = false

    fun antes(clave: String?): List<Float>? = if (volviendo && clave != null) valores[clave] else null

    fun apunta(clave: String?, valor: List<Float>) {
        if (clave != null) valores[clave] = valor
    }

    fun textoAntes(clave: String?): String? = anotadoAntes(clave)?.text

    fun anotadoAntes(clave: String?): AnnotatedString? = if (volviendo && clave != null) textos[clave] else null

    fun apunta(clave: String?, texto: String) = apunta(clave, AnnotatedString(texto))

    fun apunta(clave: String?, texto: AnnotatedString) {
        if (clave != null) textos[clave] = texto
    }

    /** Qué enseñaba [seFunde]. */
    fun vistaAntes(vista: String?): String? = if (volviendo && vista != null) vistas[vista] else null

    fun apuntaVista(vista: String?, clave: String) {
        if (vista != null) vistas[vista] = clave
    }

    /** Las filas que tenía una lista. La clave es de una sola lista, así que son siempre del mismo tipo. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> lista(clave: String?): List<T>? = if (volviendo && clave != null) listas[clave] as List<T>? else null

    fun <T : Any> apuntaLista(clave: String?, filas: List<T>) {
        if (clave != null) listas[clave] = filas
    }

    fun olvidaLista(clave: String?) {
        listas -= clave ?: return
    }

    fun olvida() {
        valores.clear()
        textos.clear()
        listas.clear()
        vistas.clear()
    }
}

/** El tamaño de una barra, de 0 a 1. Si cambia mientras se ve, va del que tenía al nuevo. Se lee al pintar. */
@Stable
class Medida internal constructor(valor: Float) {
    private val parte = Animatable(valor)
    private val opacidad = Animatable(1f)
    val valor: Float get() = parte.value

    /** Sin movimiento, el tamaño cambia de golpe y solo se funde. */
    val tinta: Float get() = opacidad.value

    internal suspend fun lleva(a: Float, spec: FiniteAnimationSpec<Float>) {
        if (parte.value == a && opacidad.value == 1f) return
        if (sinMovimiento()) {
            opacidad.snapTo(0f)
            parte.snapTo(a)
            opacidad.funde(1f, Movimiento.rapido())
        } else {
            opacidad.snapTo(1f)
            parte.animateTo(a, spec)
        }
    }
}

/** Si la barra ya ha llegado a [limite]: lo que dice cuánto te has pasado sale en ese momento, no antes. */
@Composable
fun Medida.haLlegadoA(limite: Float = 1f): Boolean {
    // El muelle se pasa un poco y vuelve: con ese margen no parpadea.
    val ya by remember(this, limite) { derivedStateOf { valor >= limite - 0.005f } }
    return ya
}

/** Lo que no llega a nada, y una división entre cero, es una barra vacía. */
internal fun aParte(fraccion: Float): Float = if (fraccion > 0f) fraccion.coerceAtMost(1f) else 0f

/**
 * La [Medida] que sigue a [fraccion]. Con [clave], al volver a la pantalla sale de lo último que se vio. [esDinero]: espera a que
 * llegue la ficha ([Dinero]).
 */
@Composable
fun recuerdaMedida(fraccion: Float, clave: String? = null, spec: FiniteAnimationSpec<Float> = Movimiento.reacomodo(), esDinero: Boolean = true): Medida {
    val parte = aParte(fraccion)
    val medida = remember(clave) { Medida(UltimoVisto.antes(clave)?.firstOrNull() ?: parte) }
    val dinero = LocalDinero.current.takeIf { esDinero }
    LaunchedEffect(medida, parte) {
        dinero?.llegada()
        UltimoVisto.apunta(clave, listOf(parte))
        medida.lleva(parte, spec)
    }
    return medida
}

/** Un color que se funde al cambiar, cuando deja de [esperar]. Cambiar entre claro y oscuro no se anima. */
@Composable
internal fun recuerdaColor(color: Color, esperar: suspend () -> Unit = {}): State<Color> {
    val tema = Stm.tokens
    val tinte = remember(tema) { ColorAnimado(color) }
    LaunchedEffect(tinte, color) {
        if (tinte.value == color) return@LaunchedEffect
        esperar()
        tinte.funde(color, Movimiento.rapido())
    }
    return tinte.asState()
}

/** De qué sale [seFunde] al crearse: si es otra cosa que [clave], se funde. */
internal fun alEntrar(clave: Any?, vista: String?): Any? = UltimoVisto.vistaAntes(vista) ?: clave

/**
 * Lo que se cambia entero por otra cosa: al cambiar [clave], lo nuevo sale con un fundido. Al entrar ya está, salvo que se vuelva a
 * la pantalla y lo último que se vio en [vista] fuera otra cosa.
 */
@Composable
fun Modifier.seFunde(clave: Any?, spec: FiniteAnimationSpec<Float> = Movimiento.rapido(), vista: String? = null): Modifier {
    val anterior = remember { arrayOf(alEntrar(clave, vista)) }
    // Empieza en cero ya al componer: si no, lo nuevo se vería entero un fotograma antes de fundirse.
    val tinta = remember(clave) { Animatable(if (anterior[0] == clave) 1f else 0f) }
    SideEffect {
        anterior[0] = clave
        UltimoVisto.apuntaVista(vista, clave.toString())
    }
    LaunchedEffect(tinta) { if (tinta.value < 1f) tinta.funde(1f, spec) }
    return graphicsLayer { alpha = tinta.value }
}

/** Lo que sale después de esperar: entra con un fundido. */
@Composable
fun Modifier.asoma(): Modifier {
    val tinta = remember { Animatable(0f) }
    LaunchedEffect(Unit) { tinta.funde(1f, Movimiento.rapido()) }
    return graphicsLayer { alpha = tinta.value }
}

/** La altura de una línea en [x], de 0 a 1 a lo ancho. */
internal fun alturaEn(alturas: List<Float>, x: Float): Float {
    val sitio = x.coerceIn(0f, 1f) * (alturas.size - 1)
    val i = sitio.toInt().coerceAtMost((alturas.size - 2).coerceAtLeast(0))
    val a = alturas[i]
    return a + (alturas[(i + 1).coerceAtMost(alturas.lastIndex)] - a) * (sitio - i)
}

/** La misma línea con [cuantos] puntos: así se pueden mezclar dos que no tienen los mismos. */
internal fun muestras(alturas: List<Float>, cuantos: Int): List<Float> = List(cuantos) { alturaEn(alturas, it / (cuantos - 1f)) }

/** Las alturas de una línea, de 0 a 1. Si cambian mientras se ve, se dobla hasta tomar la forma nueva. */
@Stable
class Linea internal constructor(alturas: List<Float>) {
    private var de by mutableStateOf<List<Float>?>(null)
    private var a by mutableStateOf(alturas)
    private val avance = Animatable(1f)
    private val opacidad = Animatable(1f)
    val tinta: Float get() = opacidad.value

    fun ahora(): List<Float> {
        val antes = de ?: return a
        val nueva = muestras(a, antes.size)
        val p = avance.value
        return antes.mapIndexed { i, y -> y + (nueva[i] - y) * p }
    }

    internal suspend fun lleva(alturas: List<Float>) {
        if (de == null && a == alturas && opacidad.value == 1f) return
        val vista = muestras(ahora(), MUESTRAS)
        if (sinMovimiento()) {
            opacidad.snapTo(0f)
            de = null
            a = alturas
            opacidad.funde(1f, Movimiento.rapido())
        } else {
            avance.snapTo(0f)
            de = vista
            a = alturas
            avance.animateTo(1f, Movimiento.reacomodo())
            de = null
        }
    }

    private companion object {
        const val MUESTRAS = 49
    }
}

@Composable
internal fun recuerdaLinea(alturas: List<Float>, clave: String? = null): Linea {
    val linea = remember(clave) { Linea(UltimoVisto.antes(clave) ?: alturas) }
    val dinero = LocalDinero.current
    LaunchedEffect(linea, alturas) {
        dinero?.llegada()
        UltimoVisto.apunta(clave, alturas)
        linea.lleva(alturas)
    }
    return linea
}
