package com.savethemoney.android.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/**
 * Los menús de una pantalla (ORC-532). Se pintan dentro de la ventana de la app, encima de la cabecera y de la barra: así llevan
 * el mismo cristal que las hojas, y la tapa del bloqueo y la pantalla segura de recientes los tapan como a lo demás.
 */
@Stable
class Menus {
    internal var actual by mutableStateOf<MenuPuesto?>(null)
    internal var sitio: LayoutCoordinates? = null

    /** Con un menú abierto o cerrándose, lo de debajo no se lee con TalkBack ni se alcanza con el teclado. */
    val abierto: Boolean get() = actual != null

    /** Si el menú se está cerrando: ya no está abierto, pero sigue en pantalla mientras se funde. */
    val yendose: Boolean get() = actual?.let { !it.abierto() } ?: false
}

/** Un menú abierto: de dónde sale, cómo se cierra, si sigue abierto y qué pinta. [sobreCristal]: sale de una hoja, así que es macizo. */
internal class MenuPuesto(
    val ancla: () -> LayoutCoordinates?,
    val sobreCristal: Boolean,
    val alCerrar: () -> Unit,
    val abierto: () -> Boolean,
    val cuerpo: @Composable (encima: () -> Boolean) -> Unit,
)

val LocalMenus = staticCompositionLocalOf<Menus?> { null }

/**
 * Dónde cae un menú de [menu] de alto y ancho junto al botón [ancla], en un hueco de [hueco]: debajo y pegado a su derecha,
 * separado [separa]; si no cabe debajo y sí encima, encima. Nunca se sale por los lados. Devuelve el sitio y si va encima.
 */
internal fun sitioDelMenu(ancla: IntRect, hueco: IntSize, menu: IntSize, separa: Int): Pair<IntOffset, Boolean> {
    val debajo = ancla.bottom + separa
    val encima = debajo + menu.height > hueco.height && ancla.top - separa - menu.height >= 0
    val x = (ancla.right - menu.width).coerceIn(0, (hueco.width - menu.width).coerceAtLeast(0))
    val y = if (encima) ancla.top - separa - menu.height else debajo.coerceAtMost((hueco.height - menu.height).coerceAtLeast(0))
    return IntOffset(x, y) to encima
}

/**
 * Pinta el menú abierto de [menus]: un toque fuera lo cierra sin llegar a lo de debajo, Atrás lo cierra, y se queda dentro del
 * hueco, también con la letra al 200 %. [fuente] es lo que desenfoca.
 */
@Composable
internal fun BoxScope.CapaMenus(menus: Menus, fuente: FuenteCristal?) {
    val m = menus.actual
    Box(Modifier.matchParentSize().onPlaced { menus.sitio = it })
    if (m == null) return
    BackHandler(onBack = m.alCerrar)
    Box(
        Modifier.matchParentSize().zIndex(3f).clearAndSetSemantics {}
            .pointerInput(m) { detectTapGestures(onPress = { m.alCerrar() }) },
    )
    val separa = with(LocalDensity.current) { 6.dp.roundToPx() }
    val margen = with(LocalDensity.current) { 8.dp.roundToPx() }
    var encima by remember(m) { mutableStateOf(false) }
    CompositionLocalProvider(LocalFuenteCristal provides fuente.takeIf { !m.sobreCristal }) {
        // Escape lo cierra como Atrás desde StmScreen ([escapeConAlgoEncima]).
        Layout({ m.cuerpo { encima } }, Modifier.matchParentSize().zIndex(4f)) { piezas, limites ->
            val hueco = IntSize(limites.maxWidth, limites.maxHeight)
            val pieza = piezas.first().measure(
                Constraints(maxWidth = (hueco.width - margen * 2).coerceAtLeast(0), maxHeight = (hueco.height - margen * 2).coerceAtLeast(0)),
            )
            layout(hueco.width, hueco.height) {
                val donde = menus.sitio
                val boton = m.ancla()?.takeIf { it.isAttached && donde?.isAttached == true }?.let { donde!!.localBoundingBoxOf(it) } ?: Rect.Zero
                val (sitio, va) = sitioDelMenu(boton.redondea(), hueco, IntSize(pieza.width, pieza.height), separa)
                encima = va
                pieza.place(sitio)
            }
        }
    }
}

/**
 * Si el menú no deja salir el foco: solo mientras está abierto. Cerrándose sigue en pantalla mientras se funde, con el foco dentro, y
 * el foco tiene que poder volver a su botón; si no, se pierde al quitarlo y Android lo pone en lo primero de la pantalla.
 */
internal fun menuRetieneElFoco(abierto: Boolean): Boolean = abierto

/**
 * Las pantallas que atienden Escape, la de encima la última. La ventana de la actividad les pasa la tecla antes que a nadie
 * ([recoge]): con una hoja abierta con el dedo no hay nada enfocado, y Compose no la haría llegar a la pantalla.
 */
object TeclaEscape {
    private val pantallas = mutableListOf<(android.view.KeyEvent) -> Boolean>()

    fun pon(pantalla: (android.view.KeyEvent) -> Boolean) {
        pantallas += pantalla
    }

    fun quita(pantalla: (android.view.KeyEvent) -> Boolean) {
        pantallas -= pantalla
    }

    /** Que [actividad] pase Escape aquí antes que a su ventana. */
    fun recoge(actividad: android.app.Activity) {
        actividad.window.callback = VentanaConEscape(actividad.window.callback, ::atiende)
    }

    /** Si la pantalla de encima se ha quedado la tecla. */
    fun atiende(evento: android.view.KeyEvent): Boolean =
        evento.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE && pantallas.lastOrNull()?.invoke(evento) == true
}

/**
 * El `Window.Callback` de la actividad con Escape antes: [atiende] se queda la tecla o sigue a [original]. Kotlin no delega con `by`
 * los métodos `default` de una interfaz de Java: sin pasarlos a mano, se quedarían en el suyo vacío y no llegarían a la actividad.
 */
internal class VentanaConEscape(
    private val original: android.view.Window.Callback,
    private val atiende: (android.view.KeyEvent) -> Boolean,
) : android.view.Window.Callback by original {
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean = atiende(event) || original.dispatchKeyEvent(event)

    override fun onProvideKeyboardShortcuts(data: MutableList<android.view.KeyboardShortcutGroup>?, menu: android.view.Menu?, deviceId: Int) =
        original.onProvideKeyboardShortcuts(data, menu, deviceId)

    override fun onPointerCaptureChanged(hasCapture: Boolean) = original.onPointerCaptureChanged(hasCapture)
}

/** Qué hace la pantalla con una tecla Escape. */
internal enum class Escape { Pasa, Traga, Atras }

/**
 * Escape con un menú ([menu]) o una hoja o un diálogo ([capa]) encima: se consume entero, al pulsar y al soltar, y al soltar hace
 * lo mismo que Atrás. Si algo se está yendo ([yendose]), solo se consume: un segundo Escape seguido no tiene nada que cerrar y no
 * debe llegar, como Atrás, a la pantalla de debajo. Así no llega a Compose, que lo toma por salir del grupo del foco y lo puede dejar en lo primero de la pantalla, y lo
 * de encima se cierra y devuelve el foco como con Atrás. Sin nada encima, Escape sigue su camino.
 */
internal fun escapeConAlgoEncima(esEscape: Boolean, alSoltar: Boolean, menu: Boolean, capa: Boolean, yendose: Boolean = false): Escape = when {
    !esEscape || !(menu || capa) -> Escape.Pasa
    alSoltar && !yendose -> Escape.Atras
    else -> Escape.Traga
}

private fun Rect.redondea() = IntRect(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())
