package com.savethemoney.android.ui.movimiento

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Dónde se pone la ficha respecto a una cifra: encima, por su derecha o su izquierda; al lado, si es grande; o en el centro de un dibujo. */
enum class Lado { Derecha, Izquierda, AlLado, Centro }

/**
 * Un extremo del viaje: la [clave] de un [sitioDelDinero] y cómo se pone la ficha en él. [hueco]: esa cifra es el propio dinero, así
 * que no se ve mientras la ficha lo lleva. [debajo]: la ficha se queda un poco más abajo, porque ese dinero no vuelve a ninguna cuenta.
 */
data class Parada(val clave: String, val lado: Lado = Lado.Derecha, val hueco: Boolean = false, val debajo: Boolean = false)

/** De dónde a dónde va. [vuelta], a dónde vuelve al deshacer, si no es de donde salió. */
data class Ruta(val de: Parada, val a: Parada, val vuelta: Parada = de) {
    fun alReves() = Ruta(a, vuelta)
}

/**
 * El viaje de [importe]. El mismo guardado se puede ver en varias pantallas: vale la primera de las [rutas] que tenga sus dos sitios
 * a la vista, y si no hay ninguna no viaja nada. [neutro], si no es gasto ni ingreso. Sin [cifras], con un solo toque solo espera lo
 * que pasa por [alLlegar].
 */
data class Traslado(val importe: Long, val rutas: List<Ruta>, val neutro: Boolean = false, val cifras: Boolean = true) {
    constructor(importe: Long, ruta: Ruta, neutro: Boolean = false, cifras: Boolean = true) : this(importe, listOf(ruta), neutro, cifras)

    /** El de «Deshacer». */
    fun alReves() = copy(rutas = rutas.map(Ruta::alReves))

    internal val huecos: Set<String> get() = rutas.flatMap { listOf(it.de, it.a) }.filter { it.hueco }.mapTo(HashSet()) { it.clave }
}

/** De dónde sale lo que se escribe en un formulario. */
const val LO_ESCRITO = "escrito"

/** La esquina de una ficha de [ficha] píxeles junto a [cifra], sin salirse de [ancho]. [dp]: los píxeles de uno. */
internal fun esquinaDeFicha(cifra: Rect, ficha: IntSize, ancho: Int, lado: Lado, dp: Float): Offset {
    val x = when (lado) {
        // 12 es el relleno de la ficha: así su importe cae justo encima del otro.
        Lado.Derecha -> cifra.right - ficha.width + 12 * dp
        Lado.Izquierda -> cifra.left - 12 * dp
        Lado.AlLado -> cifra.right + 10 * dp
        Lado.Centro -> cifra.center.x - ficha.width / 2f
    }
    val margen = 4 * dp
    val tope = ancho - ficha.width - if (lado == Lado.AlLado) 12 * dp else margen
    return Offset(x.coerceAtMost(tope).coerceAtLeast(margen), cifra.center.y - ficha.height / 2f)
}

/** Una ficha en el aire. Los dos sitios se siguen mientras viaja: la fila se está abriendo y la pantalla se puede deslizar. */
internal class Ficha(val importe: Long, val neutro: Boolean, val de: Parada, val a: Parada, var sale: Rect, var llega: Rect) {
    /** 0, donde sale; 1, donde llega. */
    val camino = Animatable(0f)
    val tinta = Animatable(0f)
    val escala = Animatable(1f)
}

/** Lo que espera a que llegue el dinero: las cifras y, con [todo], también las filas y lo demás que cambie. */
private class Espera(val todo: Boolean, val huecos: Set<String>, val cifras: Boolean = true) {
    var volando = false
}

/** Dónde está ahora una cifra o un dibujo. */
internal class Sitio(private val caja: (() -> Rect?)? = null) {
    var donde: LayoutCoordinates? = null

    /** Lo que se ve de él; nulo si no está a la vista. */
    fun mide(): Rect? = if (caja != null) caja() else donde?.takeIf { it.isAttached }?.boundsInRoot()?.takeIf { !it.isEmpty }
}

/**
 * El dinero que se ve moverse: una ficha negra con el importe va de la cifra que lo pierde a la que lo recibe, y las cifras cambian
 * al llegar. Si uno de los dos sitios no está a la vista no hay viaje. Sin movimiento, la ficha sale quieta junto a la cifra que
 * recibe. No se lee: lo que ha pasado lo dice el aviso. [scope] es el de la app: el viaje sigue aunque se cierre el formulario.
 */
@Stable
class Dinero(internal val scope: CoroutineScope) {
    /** Una fila que pasa de una lista a otra está un momento en las dos: vale la que ha llegado la última. */
    private val sitios = HashMap<String, MutableList<Sitio>>()

    /** Cambia cuando se mueve algún sitio con una ficha en el aire, para que la ficha vaya con él. */
    private var movidos by mutableIntStateOf(0)

    /** El último viaje. Uno nuevo lo corta: no se cruzan dos fichas. */
    private var vuelo: Job? = null
    internal var fichas by mutableStateOf(emptyList<Ficha>())
        private set
    private var esperas by mutableStateOf(emptyList<Espera>())

    /** Lo que ya se ha ido con la ficha: su fila se cierra sin él. */
    private var idos by mutableStateOf(emptySet<String>())

    /** Las cifras siguen como estaban: el dinero no ha llegado. */
    val esperanLasCifras: Boolean get() = esperas.any { it.cifras }

    /** También las filas, los botones y lo demás que cambia con el dinero. */
    val esperaTodo: Boolean get() = esperas.any { it.todo }

    internal fun falta(clave: String): Boolean = clave in idos || esperas.any { clave in it.huecos }

    internal fun pon(clave: String, sitio: Sitio) {
        val suyos = sitios.getOrPut(clave) { mutableListOf() }
        if (sitio !in suyos) suyos += sitio
        if (fichas.isNotEmpty()) movidos++
    }

    internal fun quita(clave: String, sitio: Sitio) {
        val suyos = sitios[clave] ?: return
        suyos -= sitio
        if (suyos.isEmpty()) sitios -= clave
    }

    internal fun donde(clave: String): Rect? = sitios[clave]?.asReversed()?.firstNotNullOfOrNull { it.mide() }

    /** Lo mismo, para la ficha que ya está en el aire: se vuelve a mirar si el sitio se mueve. */
    internal fun sigue(clave: String): Rect? = movidos.let { donde(clave) }

    /** Vuelve cuando las cifras ya pueden cambiar. */
    internal suspend fun llegada() {
        if (esperanLasCifras) snapshotFlow { esperanLasCifras }.first { !it }
    }

    internal suspend fun llegaTodo() {
        if (esperaTodo) snapshotFlow { esperaTodo }.first { !it }
    }

    /** Se ha ido a otra pantalla: lo que estaba en el aire era de la anterior. Lo que acaba de soltar un formulario, no. */
    fun cambiaLaPantalla() {
        fichas = emptyList()
        esperas = esperas.filter { !it.volando }
    }

    /**
     * Ya está guardado y el formulario se cierra: el viaje sale cuando ha llegado la pantalla de detrás, y al acabar cambian las
     * cifras. Hay que llamarla antes de cerrarlo. Con [todo], las filas y los botones también esperan; si no, la fila nueva se abre antes.
     */
    fun suelta(traslado: Traslado, todo: Boolean = false) {
        // El formulario ya no estará: se apunta de dónde sale lo escrito en él.
        val escrito = donde(LO_ESCRITO)
        val espera = Espera(todo, traslado.huecos)
        vuelo?.cancel()
        // Sin pasar por la cola: las cifras se quedan quietas desde ya.
        vuelo = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                esperas = esperas + espera
                delay(Movimiento.NORMAL_MS.toLong())
                espera.volando = true
                val ficha = withTimeoutOrNull(BUSCA_MS) {
                    var salida = prepara(traslado, escrito)
                    while (salida == null) {
                        withFrameNanos {}
                        salida = prepara(traslado, escrito)
                    }
                    salida
                }
                if (ficha != null && espera in esperas) vuela(ficha) { ficha.ve() }
            } finally {
                esperas = esperas - espera
            }
        }
    }

    /** Lo que hay en una hoja encima de la pantalla: mientras se guarda y se cierra, lo de debajo no cambia. */
    suspend fun <T> quieta(guarda: suspend () -> T): T {
        val espera = Espera(todo = true, emptySet())
        esperas = esperas + espera
        try {
            return guarda()
        } finally {
            esperas = esperas - espera
        }
    }

    /**
     * Un solo toque: la ficha sale ya y espera en el aire a que acabe [guarda]. Entonces baja y cambia todo. Si no se guarda, o no
     * va [bien], vuelve a donde salió.
     *
     * Vuelve en cuanto acaba [guarda], con lo guardado o con su error: la ficha termina por su cuenta. Hasta que llega, la pantalla
     * enseña lo de antes, así que quien la llama tiene que mirar en el modelo si lo que se toca ya está hecho.
     */
    suspend fun <T> lleva(traslado: Traslado, bien: (T) -> Boolean = { true }, guarda: suspend () -> T): T {
        vuelo?.cancel()
        val ficha = prepara(traslado, null) ?: return guarda()
        val espera = Espera(todo = true, traslado.huecos, traslado.cifras).apply { volando = true }
        val fin = CompletableDeferred<Boolean>()
        vuelo = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                esperas = esperas + espera
                vuela(ficha) { aterriza(ficha, fin) }
            } finally {
                esperas = esperas - espera
            }
        }
        try {
            return guarda().also { fin.complete(bien(it)) }
        } finally {
            // Si ya ha acabado bien, no cambia nada.
            fin.complete(false)
        }
    }

    /** Va, espera a [fin] y baja o vuelve. Con la conexión muy lenta se apaga: la pantalla no se queda parada, que puede que se mire otra cosa. */
    private suspend fun aterriza(ficha: Ficha, fin: Deferred<Boolean>) = coroutineScope {
        val ida = launch { ficha.ve() }
        val bien = withTimeoutOrNull(TOPE_MS) { fin.await() }
        if (bien == null) {
            ida.cancel()
            return@coroutineScope
        }
        ida.join()
        if (!bien) {
            if (!sinMovimiento()) ficha.camino.animateTo(0f, Movimiento.reacomodo())
        } else if (ficha.de.hueco && ficha in fichas) {
            seVa(ficha.de.clave)
        }
    }

    private fun seVa(clave: String) {
        idos = idos + clave
        scope.launch {
            delay(CIERRE_MS)
            idos = idos - clave
        }
    }

    private fun prepara(traslado: Traslado, escrito: Rect?): Ficha? = traslado.rutas.firstNotNullOfOrNull { ruta ->
        val sale = donde(ruta.de.clave) ?: escrito.takeIf { ruta.de.clave == LO_ESCRITO } ?: return@firstNotNullOfOrNull null
        donde(ruta.a.clave)?.let { Ficha(traslado.importe, traslado.neutro, ruta.de, ruta.a, sale, it) }
    }

    /** Se corte donde se corte, la ficha se apaga. No se espera a que acabe: lo demás cambia a la vez. */
    private suspend fun <T> vuela(ficha: Ficha, viaje: suspend () -> T): T {
        fichas = fichas + ficha
        try {
            return viaje()
        } finally {
            scope.launch {
                coroutineScope {
                    launch { ficha.escala.recorre(if (sinMovimiento()) 1f else 0.9f, Movimiento.rapido()) }
                    ficha.tinta.funde(0f, Movimiento.rapido())
                }
                fichas = fichas - ficha
            }
        }
    }

    private suspend fun Ficha.ve() {
        if (sinMovimiento()) {
            camino.snapTo(1f)
            tinta.funde(1f, Movimiento.rapido())
            // Sin viaje, hace falta tiempo para leerla.
            delay(LECTURA_MS)
            return
        }
        escala.snapTo(0.8f)
        coroutineScope {
            launch { escala.animateTo(1f, Movimiento.rapido()) }
            tinta.animateTo(1f, Movimiento.rapido())
        }
        camino.animateTo(1f, Movimiento.reacomodo())
    }

    private companion object {
        const val LECTURA_MS = 500L

        /** Lo que se espera a que los dos sitios estén a la vista, ya con la pantalla puesta. Es poco: si no hay viaje, las cifras están paradas para nada. */
        const val BUSCA_MS = 120L
        const val TOPE_MS = 3_000L

        /** Lo que tarda de sobra una fila en cerrarse. */
        const val CIERRE_MS = 800L
    }
}

/** Nulo donde no hay [CapaDinero]: entonces no viaja nada. */
val LocalDinero = staticCompositionLocalOf<Dinero?> { null }

/** Lo mismo sin [CapaDinero], donde solo se guarda. */
suspend fun <T> Dinero?.oLleva(traslado: Traslado, bien: (T) -> Boolean = { true }, guarda: suspend () -> T): T =
    if (this == null) guarda() else lleva(traslado, bien, guarda)

suspend fun <T> Dinero?.oQuieta(guarda: suspend () -> T): T = if (this == null) guarda() else quieta(guarda)

/** Una cifra, o un dibujo, de donde puede salir o a donde puede llegar dinero. */
@Composable
fun Modifier.sitioDelDinero(clave: String): Modifier {
    val dinero = LocalDinero.current ?: return this
    val sitio = remember(dinero, clave) { Sitio() }
    DisposableEffect(sitio) { onDispose { dinero.quita(clave, sitio) } }
    return onGloballyPositioned {
        sitio.donde = it
        dinero.pon(clave, sitio)
    }.conSuDinero(clave)
}

/** No se ve mientras la ficha lleva el dinero de [clave], y sale con un fundido cuando llega. */
@Composable
fun Modifier.conSuDinero(clave: String): Modifier {
    val falta = LocalDinero.current?.falta(clave) == true
    val tinta by animateFloatAsState(if (falta) 0f else 1f, if (falta) snap() else Movimiento.rapido(), label = "dinero")
    return if (tinta == 1f) this else graphicsLayer { alpha = tinta }
}

/**
 * [valor] cuando ha llegado el dinero; mientras viaja, el que había. Es de una sola cosa: si cambia de cuál, necesita su `key`. Con
 * [clave], al volver de un formulario empieza por lo último que se vio.
 */
@Composable
fun <T : Any> alLlegar(valor: T, clave: String? = null): T {
    val espera = LocalDinero.current?.esperaTodo == true
    val visto = remember { arrayOf<Any>(UltimoVisto.lista<T>(clave)?.firstOrNull()?.takeIf { espera } ?: valor) }
    if (!espera) visto[0] = valor
    @Suppress("UNCHECKED_CAST")
    val puesto = visto[0] as T
    SideEffect { UltimoVisto.apuntaLista(clave, listOf(puesto)) }
    return puesto
}

/** Las fichas en el aire, por encima de toda la app. No recoge toques. */
@Composable
fun CapaDinero(dinero: Dinero) {
    var capa by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { capa = it }.clearAndSetSemantics {}) {
        dinero.fichas.forEach { ficha ->
            key(ficha) {
                Box(
                    Modifier.layout { medible, limites ->
                        val pieza = medible.measure(Constraints())
                        val dp = density
                        layout(limites.maxWidth, limites.maxHeight) {
                            val origen = capa?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
                            val medida = IntSize(pieza.width, pieza.height)
                            val camino = ficha.camino.value
                            // Si un sitio deja de verse a mitad de viaje, cuenta el último en el que estaba.
                            dinero.sigue(ficha.de.clave)?.let { ficha.sale = it }
                            dinero.sigue(ficha.a.clave)?.let { ficha.llega = it }
                            fun esquina(sitio: Rect, parada: Parada) =
                                esquinaDeFicha(sitio.translate(-origen), medida, limites.maxWidth, parada.lado, dp) + if (parada.debajo) Offset(0f, 48 * dp) else Offset.Zero
                            pieza.place(lerp(esquina(ficha.sale, ficha.de), esquina(ficha.llega, ficha.a), camino).round())
                        }
                    },
                ) { PintaFicha(ficha) }
            }
        }
    }
}

@Composable
private fun PintaFicha(ficha: Ficha) {
    val t = Stm.tokens
    Box(
        Modifier.graphicsLayer {
            alpha = ficha.tinta.value
            scaleX = ficha.escala.value
            scaleY = ficha.escala.value
        }
            .shadow(8.dp, StmShapes.completo, ambientColor = t.sombraFuerte, spotColor = t.sombraFuerte).background(t.contraste, StmShapes.completo)
            .heightIn(min = 36.dp).padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Con los importes ocultos, los dos salen con puntos.
        if (ficha.neutro) ImporteSuelto(Money.escrito(ficha.importe), StmType.cuerpoFuerte, t.sobreContraste) else Importe(ficha.importe, contraste = true)
    }
}
