package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/** Las filas que se abren o se cierran a la vez, como mucho. Las demás quedan fuera de la vista: salen o se van sin más. */
internal const val TOPE_FILAS = 40

/** Una fila de una lista viva: si sigue en ella o se está cerrando, y si acaba de llegar. */
internal data class Puesto<T>(val clave: Any, val valor: T, val esta: Boolean = true, val nueva: Boolean = false)

/**
 * Lo que se ve al pasar de [antes] a [ahora]: lo de ahora, en su orden, y lo que se va, cerrándose donde estaba. Si antes no había
 * nada, no hay filas nuevas que abrir: ha llegado la lista.
 */
internal fun <T> juntaFilas(antes: List<Puesto<T>>, ahora: List<Pair<Any, T>>): List<Puesto<T>> {
    val habia = antes.mapTo(HashSet()) { it.clave }
    val hay = ahora.mapTo(HashSet()) { it.first }
    var nuevas = 0
    val junta = ahora.mapTo(ArrayList()) { (clave, valor) -> Puesto(clave, valor, nueva = habia.isNotEmpty() && clave !in habia && ++nuevas <= TOPE_FILAS) }
    var fuera = 0
    antes.forEachIndexed { i, p ->
        if (p.clave in hay || ++fuera > TOPE_FILAS) return@forEachIndexed
        // Detrás de la que tenía delante, que sigue o se acaba de poner.
        val delante = antes.getOrNull(i - 1)?.let { d -> junta.indexOfFirst { it.clave == d.clave } } ?: -1
        junta.add(delante + 1, p.copy(esta = false, nueva = false))
    }
    return junta
}

/**
 * La fila que ha cambiado de puesto y pasa por encima de las demás; nula si las que siguen están en el mismo orden. Si dos se
 * cambian el sitio, la que se ha movido es la [guardada].
 */
internal fun laQueSeMueve(antes: List<Any>, ahora: List<Any>, guardada: (Any) -> Boolean = { false }): Any? {
    val siguen = ahora.toHashSet().apply { retainAll(antes.toHashSet()) }
    val a = antes.filter { it in siguen }
    val b = ahora.filter { it in siguen }
    if (a == b) return null
    val puesto = b.withIndex().associate { (i, clave) -> clave to i }
    return a.withIndex().maxBy { (i, clave) -> abs(puesto.getValue(clave) - i) * 2 + if (guardada(clave)) 1 else 0 }.value
}

/** Un cambio de orden: de dónde sale cada fila y cuánto lleva recorrido. */
private class Viaje(val desde: Map<Any, Float>, val encima: Any) {
    val avance = Animatable(0f)
}

private class EstadoFilas<T> {
    var puestos: List<Puesto<T>> = emptyList()
        private set
    var viaje: Viaje? = null
        private set
    private val alturas = HashMap<Any, Float>()

    fun pone(ahora: List<Pair<Any, T>>) {
        val encima = laQueSeMueve(puestos.filter { it.esta }.map { it.clave }, ahora.map { it.first }, Guardado::es)
        if (encima != null) viaje = Viaje(HashMap(alturas), encima)
        puestos = juntaFilas(puestos, ahora)
    }

    fun quita(clave: Any) {
        puestos = puestos.filter { it.clave != clave || it.esta }
        alturas -= clave
    }

    /** Dónde se pinta una fila que va en [y]. */
    fun altura(clave: Any, y: Int): Float {
        val v = viaje
        val a = v?.desde?.get(clave)?.let { y + (it - y) * (1f - v.avance.value) } ?: y.toFloat()
        alturas[clave] = a
        return a
    }
}

/**
 * Filas que se abren en su puesto al llegar, se cierran al irse y, si cambia el orden, van hasta su sitio nuevo por encima de las
 * demás. La que se acaba de guardar lleva la luz lima.
 *
 * Con [lista], al volver de un formulario empieza como se dejó y cambia a la vista. [id] distingue las filas; [separador] va entre
 * dos, y [hueco], entre dos tarjetas. Si todo espera al dinero ([Dinero]), la lista también.
 */
@Composable
fun <T : Any> FilasVivas(
    items: List<T>,
    id: (T) -> Any,
    modifier: Modifier = Modifier,
    lista: String? = null,
    separador: (@Composable () -> Unit)? = null,
    hueco: Dp = 0.dp,
    fila: @Composable (T) -> Unit,
) {
    // Sin movimiento, la lista sale ya cambiada.
    val partida = remember(lista) { if (sinMovimiento()) null else UltimoVisto.lista<T>(lista)?.takeIf { antes -> antes.map(id) != items.map(id) } }
    var alDia by remember(lista) { mutableStateOf(partida == null) }
    val dinero = LocalDinero.current
    val espera = dinero?.esperaTodo == true
    LaunchedEffect(lista) {
        if (!alDia) {
            // Primero se ve la lista de antes, quieta; el cambio, cuando la pantalla ya ha llegado.
            delay(Movimiento.NORMAL_MS.toLong())
            dinero?.llegaTodo()
            alDia = true
        }
    }
    val ahora = items.map { id(it) to it }
    val pide = if (alDia || partida == null) {
        ahora
    } else {
        val hoy = ahora.toMap()
        partida.map { antes -> id(antes).let { it to (hoy[it] ?: antes) } }
    }
    SideEffect { if (alDia && !espera) UltimoVisto.apuntaLista(lista, items) }
    val paso = LocalPaso.current
    // Si la lista se va y la pantalla no, es que se ha quedado vacía: al volver a tener algo no hay un antes que enseñar.
    DisposableEffect(lista) { onDispose { if (paso != null && !paso.seVa) UltimoVisto.olvidaLista(lista) } }

    var cerradas by remember { mutableStateOf(0) }
    val estado = remember(lista) { EstadoFilas<T>() }
    if (!espera || estado.puestos.isEmpty()) estado.pone(pide)
    val viaje = estado.viaje
    LaunchedEffect(viaje) { viaje?.avance?.recorre(1f, Movimiento.reacomodo()) }
    // Al terminar de cerrarse una fila se vuelve a componer sin ella.
    val puestos = key(cerradas) { estado.puestos }
    val primera = puestos.firstOrNull { it.esta }?.clave
    Layout(
        {
            puestos.forEach { p ->
                key(p.clave) {
                    Box {
                        SeAbre(p.valor.takeIf { p.esta }, alEntrar = p.nueva, alCerrarse = {
                            estado.quita(p.clave)
                            cerradas++
                        }) { valor ->
                            // La que se cierra se va como estaba, con su línea o sin ella.
                            val separada = remember { booleanArrayOf(false) }
                            if (p.esta) separada[0] = p.clave != primera
                            Column {
                                if (hueco > 0.dp) SeAbreSi(separada[0]) { Spacer(Modifier.height(hueco)) }
                                if (separador != null && separada[0]) separador()
                                Box(Modifier.luzLima(recuerdaLuz(p.clave), encima = hueco > 0.dp)) { fila(valor) }
                            }
                        }
                    }
                }
            }
        },
        modifier,
    ) { medibles, limites ->
        val piezas = medibles.map { it.measure(limites.copy(minHeight = 0)) }
        layout(piezas.maxOfOrNull { it.width } ?: limites.minWidth, piezas.sumOf { it.height }) {
            var y = 0
            piezas.forEachIndexed { i, pieza ->
                val clave = puestos[i].clave
                pieza.place(0, estado.altura(clave, y).roundToInt(), if (clave == viaje?.encima && viaje.avance.value < 1f) 1f else 0f)
                y += pieza.height
            }
        }
    }
}

/**
 * Lo último que se ha guardado en este móvil, para señalarlo en su lista. Dura hasta que se enseña o se va a otra pantalla que no
 * sea volver.
 */
object Guardado {
    private var ids by mutableStateOf(emptySet<Any>())

    fun apunta(vararg cual: Any) {
        ids = cual.toSet()
    }

    fun es(id: Any): Boolean = id in ids

    fun visto(id: Any) {
        ids = ids - id
    }

    fun olvida() {
        if (ids.isNotEmpty()) ids = emptySet()
    }
}

/** La señal de [luzLima] para la fila o la tarjeta [id]: cambia cada vez que se guarda. */
@Composable
internal fun recuerdaLuz(id: Any): Any? {
    var luz by remember { mutableStateOf<Any?>(null) }
    val es = Guardado.es(id)
    LaunchedEffect(es) {
        if (es) {
            luz = Any()
            Guardado.visto(id)
        }
    }
    return luz
}
