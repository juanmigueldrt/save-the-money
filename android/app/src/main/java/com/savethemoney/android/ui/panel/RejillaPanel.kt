package com.savethemoney.android.ui.panel

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateSizeAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex
import com.savethemoney.android.data.DashboardWidget
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.funde
import com.savethemoney.android.ui.movimiento.luzLima
import com.savethemoney.android.ui.movimiento.mezcla
import com.savethemoney.android.ui.movimiento.recorre
import com.savethemoney.android.ui.movimiento.recuerdaLuz
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.sinMovimiento
import com.savethemoney.android.ui.movimiento.sinToques
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val ANCHO_CELDA = 184.dp
private val ALTO_CELDA = 176.dp

/** Desde aquí, lo de una celda ya no cabe en sus 176 dp: una sola columna y alto libre. */
internal const val LETRA_GRANDE = 1.3f

/** Lo que hay que quedarse sobre un puesto para que las vecinas se aparten. */
private const val ESPERA_REACOMODO = 120L

/** A esta distancia del borde de la pantalla, arrastrar desplaza el panel. */
private val BORDE_DESPLAZA = 150.dp
private const val DP_POR_SEGUNDO = 520f

/** Lo que espera la que llega a que las demás le hagan sitio. */
private const val SALE_MS = 100

/** La tarjeta que va bajo el dedo: de dónde salió, a qué puesto iría y cuánto se ha movido. */
private class Arrastre(val id: String, val desde: Int, val origen: Rect) {
    var puesto by mutableStateOf(desde)
    var candidato by mutableStateOf(desde)
    var movido by mutableStateOf(Offset.Zero)
    val rect: Rect get() = origen.translate(movido)
}

/** Dónde se ve una tarjeta. Su sitio lo pone la rejilla; esto anima el camino desde el anterior. */
private class Posicion(private val scope: CoroutineScope) {
    private var destino by mutableStateOf(Offset.Zero)
    private var camino by mutableStateOf<Animatable<Offset, AnimationVector2D>?>(null)

    fun coloca(nuevo: Offset) {
        val anim = camino
        if (anim == null) camino = Animatable(nuevo, Offset.VectorConverter) else if (nuevo != destino) ve(anim, nuevo, Movimiento.reacomodo())
        destino = nuevo
    }

    /** Al soltarla sale de donde estaba el dedo. */
    fun suelta(desde: Offset) {
        val anim = Animatable(desde, Offset.VectorConverter)
        camino = anim
        ve(anim, destino, Movimiento.soltar())
    }

    private fun ve(anim: Animatable<Offset, AnimationVector2D>, a: Offset, spec: AnimationSpec<Offset>) {
        scope.launch { anim.animateTo(a, spec) }
    }

    /** Lo que falta desde su sitio; con [dedo], la posición de la que se arrastra. */
    fun desfase(dedo: Offset?): IntOffset = ((dedo ?: camino?.value ?: destino) - destino).round()
}

/** Una tarjeta que ya no está en el panel y se apaga donde estaba. */
private class Quitada(val widget: DashboardWidget, val sitio: Rect)

/**
 * La rejilla del panel. Con [onMove] se está editando: mantener pulsada una tarjeta la levanta, las demás se apartan mientras se
 * mueve y al soltarla se llama con su puesto nuevo. [tarjeta] pinta una; el último valor dice si es la que se arrastra.
 *
 * Al cambiar [widgets], la que llega sale con un fundido, la que se va se apaga en su sitio y las demás ocupan el hueco; con otro
 * panel hace falta otra `key`. [abierta] es la que tiene su hoja puesta: pasa por encima de las demás y se llama a [alCambiar]
 * con lo que baja desde arriba de la rejilla cada vez que se mueve o cambia de tamaño.
 */
@Composable
fun RejillaPanel(
    widgets: List<DashboardWidget>,
    scroll: ScrollState,
    onMove: ((String, Int) -> Unit)?,
    onDragging: (Boolean) -> Unit = {},
    abierta: String? = null,
    alCambiar: suspend (Float) -> Unit = {},
    tarjeta: @Composable (DashboardWidget, grande: Boolean, arrastrando: Boolean, Modifier) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val density = LocalDensity.current
    val vibra = recuerdaVibracion()
    val scope = rememberCoroutineScope()
    val ancho = constraints.maxWidth.toFloat()
    val hueco = with(density) { Dimens.separacion.toPx() }
    val grande = density.fontScale > LETRA_GRANDE
    // Dos columnas en un móvil, aunque a 360 dp la celda baje a 158; en pantallas anchas, las que quepan.
    val columnas = if (grande) 1 else ((maxWidth + Dimens.separacion) / (ANCHO_CELDA + Dimens.separacion)).toInt().coerceIn(2, 6)
    val rejilla = remember(ancho, hueco, columnas, density) { Rejilla(ancho, hueco, columnas, with(density) { ALTO_CELDA.toPx() }) }

    val altos = remember { mutableStateMapOf<String, Float>() }
    val posiciones = remember { HashMap<String, Posicion>() }
    var arrastre by remember { mutableStateOf<Arrastre?>(null) }
    var caja by remember { mutableStateOf<LayoutCoordinates?>(null) }

    fun alturas(lista: List<DashboardWidget>) = if (grande) lista.map { altos[it.id] ?: 0f } else null
    fun rects(lista: List<DashboardWidget>) = rejilla.rects(lista.map { it.size }, alturas(lista))
    val mueve by rememberUpdatedState(onMove)
    val avisa by rememberUpdatedState(onDragging)
    val actuales by rememberUpdatedState(widgets)

    val activo = arrastre
    val orden = if (activo == null) widgets else widgets.toMutableList().apply { if (activo.desde in indices) add(activo.puesto.coerceIn(0, size - 1), removeAt(activo.desde)) }

    // Lo que se ha ido desde la última vez, donde estaba. Lo que había al entrar ya está puesto: no sale.
    val quitadas = remember { mutableStateListOf<Quitada>() }
    val antes = remember { arrayOf(widgets) }
    val yaEstaban = remember { widgets.mapTo(HashSet()) { it.id } }
    remember(widgets) {
        val hay = widgets.mapTo(HashSet()) { it.id }
        quitadas.removeAll { it.widget.id in hay }
        val sitios = rects(antes[0])
        antes[0].forEachIndexed { i, w -> if (w.id !in hay) quitadas += Quitada(w, sitios[i]) }
        antes[0] = widgets
        widgets
    }
    val seVan = quitadas.toList()

    // Al quitar la última, el panel no se acorta de golpe: subiría de un salto.
    val meta = if (grande) 0f else rects(orden).maxOfOrNull { it.bottom } ?: 0f
    val suelo = remember { Animatable(meta) }
    LaunchedEffect(meta) { if (meta > suelo.value) suelo.snapTo(meta) else suelo.recorre(meta, Movimiento.reacomodo()) }

    val cambia by rememberUpdatedState(alCambiar)
    LaunchedEffect(abierta, widgets) {
        val i = widgets.indexOfFirst { it.id == abierta }
        // Con alto libre, lo que mide cada una se sabe al colocarlas.
        withFrameNanos {}
        if (i >= 0) cambia(rects(widgets)[i].top)
    }

    fun actualiza(a: Arrastre) {
        a.candidato = rejilla.target(actuales.map { it.size }, alturas(actuales), a.desde, a.puesto, a.rect.center)
    }

    fun termina(guarda: Boolean) {
        val a = arrastre ?: return
        posiciones[a.id]?.suelta(a.rect.topLeft)
        arrastre = null
        avisa(false)
        if (guarda && a.puesto != a.desde) mueve?.invoke(a.id, a.puesto)
    }

    // Si se deja de editar o el panel cambia a mitad de un arrastre, se olvida.
    LaunchedEffect(onMove != null, widgets) { if (activo != null) termina(guarda = false) }

    LaunchedEffect(activo, activo?.candidato) {
        if (activo != null && activo.candidato != activo.puesto) {
            delay(ESPERA_REACOMODO)
            activo.puesto = activo.candidato
        }
    }

    // Cerca de un borde, el panel se desplaza y la tarjeta sigue bajo el dedo.
    LaunchedEffect(activo) {
        if (activo == null) return@LaunchedEffect
        val zona = with(density) { BORDE_DESPLAZA.toPx() }
        val velocidad = with(density) { DP_POR_SEGUNDO.dp.toPx() }
        var antes = withFrameNanos { it }
        while (true) {
            val ahora = withFrameNanos { it }
            val dt = (ahora - antes) / 1e9f
            antes = ahora
            val coords = caja?.takeIf { it.isAttached } ?: continue
            val y = coords.positionInRoot().y + activo.rect.center.y
            val alto = coords.findRootCoordinates().size.height
            val fuerza = when {
                y < zona -> -(1 - y / zona).coerceIn(0f, 1f)
                y > alto - zona -> (1 - (alto - y) / zona).coerceIn(0f, 1f)
                else -> 0f
            }
            if (fuerza == 0f) continue
            val hecho = scroll.dispatchRawDelta(fuerza * velocidad * dt)
            if (hecho != 0f) {
                activo.movido += Offset(0f, hecho)
                actualiza(activo)
            }
        }
    }

    val gesto = if (onMove == null) Modifier else {
        Modifier.pointerInput(rejilla, grande) {
            detectDragGesturesAfterLongPress(
                onDragStart = { dedo ->
                    val sitios = rects(actuales)
                    val i = sitios.indexOfFirst { it.contains(dedo) }
                    if (i >= 0) {
                        vibra(Vibra.Toque)
                        arrastre = Arrastre(actuales[i].id, i, sitios[i])
                        avisa(true)
                    }
                },
                onDragEnd = { termina(guarda = true) },
                onDragCancel = { termina(guarda = false) },
            ) { change, cuanto ->
                arrastre?.let {
                    change.consume()
                    it.movido += cuanto
                    actualiza(it)
                }
            }
        }
    }

    Layout(
        modifier = Modifier.fillMaxWidth().onGloballyPositioned { caja = it }.then(gesto),
        content = {
            // Primero el hueco, para que las tarjetas pasen por encima.
            if (activo != null) orden.firstOrNull { it.id == activo.id }?.let { Hueco(it.size) }
            val sitios = if (grande) null else rects(orden)
            // Todas en la misma lista: la que se quita sigue siendo la misma mientras se apaga.
            (orden.map { it to null } + seVan.map { it.widget to it }).forEachIndexed { i, (widget, quitada) ->
                key(widget.id) {
                    val posicion = remember { Posicion(scope).also { posiciones[widget.id] = it } }
                    val tinta = remember { Animatable(if (widget.id in yaEstaban) 1f else 0f) }
                    LaunchedEffect(quitada) {
                        if (quitada == null) {
                            yaEstaban -= widget.id
                            if (tinta.value < 1f) tinta.funde(1f, tween(Movimiento.NORMAL_MS, SALE_MS, Movimiento.curvaNormal))
                        } else {
                            tinta.funde(0f, Movimiento.rapido())
                            quitadas -= quitada
                        }
                    }
                    val levantada = activo?.id == widget.id
                    val altura by animateFloatAsState(if (levantada) 1f else 0f, Movimiento.levantar(), label = "levantar")
                    // Con alto libre, la medida la pone el contenido.
                    val medida = (quitada?.sitio ?: sitios?.get(i))?.let { animateSizeAsState(it.size, Movimiento.reacomodo(), label = "tamaño").value }
                    val color = Stm.tokens.sombraFuerte
                    tarjeta(
                        widget, grande, levantada,
                        Modifier.zIndex(if (quitada != null) -1f else if (levantada) 2f else if (widget.id == abierta) 1f else altura)
                            .onPlaced { posicion.coloca(it.positionInParent()) }
                            .offset { posicion.desfase(if (levantada) activo?.rect?.topLeft else null) }
                            .graphicsLayer {
                                alpha = tinta.value
                                if (sinMovimiento()) return@graphicsLayer
                                scaleX = mezcla(0.96f, 1f, tinta.value) + 0.03f * altura
                                scaleY = scaleX
                                rotationZ = 2f * altura
                            }
                            .let { if (altura > 0f) it.shadow(12.dp * altura, StmShapes.tarjeta, ambientColor = color, spotColor = color) else it }
                            .let { if (quitada == null) it.luzLima(recuerdaLuz(widget.id), encima = true) else it.clearAndSetSemantics {}.sinToques() }
                            .onSizeChanged { if (grande && quitada == null) altos[widget.id] = it.height.toFloat() }
                            .medida(medida),
                    )
                }
            }
        },
    ) { medibles, limites ->
        val conHueco = medibles.size > orden.size + seVan.size
        val tarjetas = if (conHueco) medibles.drop(1) else medibles
        val todas = tarjetas.map { it.measure(Constraints(maxWidth = limites.maxWidth)) }
        val puestas = todas.take(orden.size)
        val sitios = if (grande) rejilla.rects(orden.map { it.size }, puestas.map { it.height.toFloat() }) else rects(orden)
        val fin = maxOf(sitios.maxOfOrNull { it.bottom } ?: 0f, if (grande) 0f else suelo.value)
        val fondo = if (!conHueco) null else orden.indexOfFirst { it.id == activo?.id }.takeIf { it >= 0 }?.let { i ->
            medibles.first().measure(Constraints.fixed(sitios[i].width.roundToInt(), sitios[i].height.roundToInt())) to sitios[i].topLeft.round()
        }
        layout(limites.maxWidth, fin.roundToInt()) {
            fondo?.let { (pieza, donde) -> pieza.place(donde) }
            puestas.forEachIndexed { i, pieza -> pieza.place(sitios[i].topLeft.round()) }
            todas.drop(orden.size).forEachIndexed { i, pieza -> pieza.place(seVan[i].sitio.topLeft.round()) }
        }
    }
}

/** El tamaño de una tarjeta: el de su sitio, o todo el ancho y el alto que pida. */
private fun Modifier.medida(tamano: Size?): Modifier = layout { medible, limites ->
    val pieza = medible.measure(
        if (tamano == null) Constraints(limites.maxWidth, limites.maxWidth) else Constraints.fixed(tamano.width.roundToInt().coerceAtLeast(0), tamano.height.roundToInt().coerceAtLeast(0)),
    )
    layout(pieza.width, pieza.height) { pieza.place(0, 0) }
}
