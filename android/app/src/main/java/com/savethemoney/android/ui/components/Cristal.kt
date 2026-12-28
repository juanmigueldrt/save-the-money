package com.savethemoney.android.ui.components

import androidx.compose.ui.input.pointer.pointerInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import com.savethemoney.android.ui.theme.ConRellenoFuerte
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmTokens
import java.util.function.Consumer

// ───────────────────────── Cristal esmerilado (ORC-532, CRISTAL.md) ─────────────────────────

/** Dónde va el cristal. Cada una tiene su tinte y su versión maciza (CRISTAL.md). */
enum class TipoCristal {
    /** Barra de abajo y barra de acciones al seleccionar. */
    Barra,

    /** Cabecera fija del móvil, cuando pasa algo por debajo. */
    Cabecera,

    /** Menús, hojas y diálogos. */
    Hoja,

    /** Zona del botón fijo de abajo. */
    Fondo,
}

/**
 * La única decisión de cristal o macizo de la app. Macizo antes de Android 12 (no hay desenfoque), con el ahorro de batería
 * y con el texto de alto contraste.
 */
fun hayCristal(sdk: Int, ahorro: Boolean, altoContraste: Boolean): Boolean = sdk >= Build.VERSION_CODES.S && !ahorro && !altoContraste

/** En otra ventana (el calendario de fecha) el desenfoque lo pone el sistema, y el fabricante lo puede apagar: si está apagado, macizo. */
fun hayCristalEnOtraVentana(hayCristal: Boolean, entreVentanas: Boolean): Boolean = hayCristal && entreVentanas

/** Cómo se pinta una superficie: su tinte, cuánto desenfoca lo de debajo y su filo. Macizo, las mismas medidas. */
data class Aspecto(val fondo: Color, val desenfoque: Dp, val filo: Color?)

/** El desenfoque del cristal (CRISTAL.md): 24. */
val DESENFOQUE_CRISTAL = 24.dp

/** El aspecto de [tipo] con cristal o macizo. Macizos: barra, menús, hojas y diálogos en `superficie`; cabecera y zona del botón, en `fondo`. */
fun aspecto(tipo: TipoCristal, cristal: Boolean, t: StmTokens): Aspecto {
    val desenfoque = if (cristal) DESENFOQUE_CRISTAL else 0.dp
    return when (tipo) {
        TipoCristal.Barra -> Aspecto(if (cristal) t.cristal else t.superficie, desenfoque, t.cristalBorde)
        TipoCristal.Cabecera -> Aspecto(if (cristal) t.cristal else t.fondo, desenfoque, null)
        TipoCristal.Hoja -> Aspecto(if (cristal) t.cristalFuerte else t.superficie, desenfoque, t.cristalBorde)
        TipoCristal.Fondo -> Aspecto(if (cristal) t.cristalFondo else t.fondo, desenfoque, null)
    }
}

/** Si la app pinta cristal ahora: lo da [StmTheme] y cambia al cambiar el ahorro de batería o el texto de alto contraste. */
val LocalHayCristal = staticCompositionLocalOf { false }

/** Lo que hay debajo del cristal que se pinte aquí, o nada (otra ventana, o ya dentro de un cristal). */
val LocalFuenteCristal = staticCompositionLocalOf<FuenteCristal?> { null }

/** Dentro de un cristal: lo de dentro es macizo. Nunca cristal sobre cristal. */
private val LocalDentroDeCristal = staticCompositionLocalOf { false }

/** Si esto se pinta dentro de un cristal (una hoja, un menú, un diálogo). */
@Composable
fun dentroDeCristal(): Boolean = LocalDentroDeCristal.current

/**
 * Lo que queda debajo del cristal: el contenido grabado en una [capa] y dónde está. El cristal vuelve a pintar su trozo
 * desenfocado; no se rehace el contenido, solo se repite lo grabado.
 */
@Stable
class FuenteCristal internal constructor(internal val capa: GraphicsLayer) {
    internal var sitio: LayoutCoordinates? = null

    /** Cambia cada vez que se graba: el cristal se repinta con lo nuevo. */
    internal var version by mutableIntStateOf(0)
}

@Composable
fun recuerdaFuenteCristal(): FuenteCristal {
    val capa = rememberGraphicsLayer()
    return remember(capa) { FuenteCristal(capa) }
}

/** Graba lo que pinta para que el cristal de encima lo desenfoque. Sin [fuente], no graba nada. */
fun Modifier.fuenteCristal(fuente: FuenteCristal?): Modifier = if (fuente == null) {
    this
} else {
    onPlaced { fuente.sitio = it }.drawWithContent {
        fuente.capa.record { this@drawWithContent.drawContent() }
        drawLayer(fuente.capa)
        // Sin leerlo aquí: si no, la fuente se volvería a pintar cada vez que se graba.
        Snapshot.withoutReadObservation { fuente.version += 1 }
    }
}

/**
 * La superficie de cristal de toda la app: [tipo] decide el tinte, y esto, si hay cristal o es maciza. Sin cristal, la misma
 * forma, medidas y sombra en el color macizo. [visible] (de 0 a 1) apaga el tinte y el desenfoque, como en la cabecera sin nada
 * debajo. [velo] (de 0 a 1) es el velo de la hoja o del diálogo, que también se ve a través. En las hojas, los grises de `relleno`
 * pasan a `rellenoFuerte`.
 */
@Composable
fun Cristal(
    tipo: TipoCristal,
    modifier: Modifier = Modifier,
    forma: Shape = RectangleShape,
    sombra: Dp = 0.dp,
    colorSombra: Color = DefaultShadowColor,
    visible: () -> Float = { 1f },
    velo: () -> Float = { 0f },
    content: @Composable BoxScope.() -> Unit,
) {
    val t = Stm.tokens
    val fuente = LocalFuenteCristal.current.takeIf { !LocalDentroDeCristal.current }
    val cristal = LocalHayCristal.current && fuente != null
    val a = aspecto(tipo, cristal, t)
    val trozo = rememberGraphicsLayer()
    val conSombra = if (sombra > 0.dp) Modifier.shadow(sombra, forma, ambientColor = colorSombra, spotColor = colorSombra) else Modifier
    val filo = a.filo?.let { Modifier.border(1.dp, it, forma) } ?: Modifier
    Box(
        // Lo que pasa por debajo no se toca a través del cristal, tampoco por sus huecos sin botones.
        modifier.then(conSombra).clip(forma).pointerInput(Unit) {}
            .then(if (cristal) DesenfocaElemento(fuente, trozo, a.desenfoque, t.fondo, visible, t.velo, velo) else Modifier)
            .drawWithContent {
                drawRect(a.fondo, alpha = visible())
                drawContent()
            }.then(filo),
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalDentroDeCristal provides true, LocalFuenteCristal provides null) {
            if (tipo == TipoCristal.Hoja) ConRellenoFuerte { content() } else content()
        }
    }
}

private data class DesenfocaElemento(
    val fuente: FuenteCristal,
    val trozo: GraphicsLayer,
    val radio: Dp,
    val base: Color,
    val visible: () -> Float,
    val colorVelo: Color,
    val velo: () -> Float,
) : ModifierNodeElement<DesenfocaNodo>() {
    override fun create() = DesenfocaNodo(fuente, trozo, radio, base, visible, colorVelo, velo)

    override fun update(node: DesenfocaNodo) {
        node.fuente = fuente
        node.trozo = trozo
        node.radio = radio
        node.base = base
        node.visible = visible
        node.colorVelo = colorVelo
        node.velo = velo
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "desenfoca"
    }
}

/**
 * Pinta, debajo de lo suyo, el trozo de [fuente] que tiene detrás, desenfocado. El sitio se mira al pintar, así que sigue a la
 * hoja que sube o a la barra que baja.
 */
private class DesenfocaNodo(
    var fuente: FuenteCristal,
    var trozo: GraphicsLayer,
    var radio: Dp,
    var base: Color,
    var visible: () -> Float,
    var colorVelo: Color,
    var velo: () -> Float,
) : Modifier.Node(), DrawModifierNode {
    override fun ContentDrawScope.draw() {
        // Se lee para repintar cuando cambia lo de debajo.
        fuente.version
        val origen = fuente.sitio
        val cuanto = visible()
        val yo = requireLayoutCoordinates()
        if (cuanto > 0f && origen != null && origen.isAttached && yo.isAttached) {
            val donde = dondeEstoy(origen, yo)
            val r = radio.toPx()
            trozo.record {
                // Debajo, el fondo: lo transparente del contenido no deja ver los bordes nítidos de debajo del cristal.
                drawRect(base)
                translate(-donde.x, -donde.y) { drawLayer(fuente.capa) }
                // El velo de la hoja o del diálogo también queda detrás del cristal.
                drawRect(colorVelo, alpha = velo())
            }
            trozo.renderEffect = if (r > 0f) BlurEffect(r, r, TileMode.Clamp) else null
            trozo.alpha = cuanto
            drawLayer(trozo)
        }
        drawContent()
    }
}

/**
 * Dónde está [yo] en [origen]. En la misma ventana, con lo que sabe Compose; desde otra (el diálogo de «Salir sin guardar»), por
 * la pantalla, que las dos comparten.
 */
private fun dondeEstoy(origen: LayoutCoordinates, yo: LayoutCoordinates): Offset = if (origen.findRootCoordinates() === yo.findRootCoordinates()) {
    origen.localPositionOf(yo, Offset.Zero)
} else {
    origen.screenToLocal(yo.localToScreen(Offset.Zero))
}

// ───────────────────────── Lo que decide el sistema ─────────────────────────

/** Si hay cristal ahora, mirando el ahorro de batería y el texto de alto contraste, también cuando cambian con la app abierta. */
@Composable
fun recuerdaHayCristal(): Boolean {
    val ahorro = ahorroDeBateria()
    val altoContraste = textoDeAltoContraste()
    return hayCristal(Build.VERSION.SDK_INT, ahorro, altoContraste)
}

@Composable
private fun ahorroDeBateria(): Boolean {
    val context = LocalContext.current
    val energia = remember(context) { context.getSystemService(PowerManager::class.java) }
    var ahorro by remember(context) { mutableStateOf(energia?.isPowerSaveMode == true) }
    DisposableEffect(context) {
        val receptor = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                ahorro = energia?.isPowerSaveMode == true
            }
        }
        // Es del sistema: llega aunque el receptor no se exporte.
        ContextCompat.registerReceiver(context, receptor, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        ahorro = energia?.isPowerSaveMode == true
        onDispose { context.unregisterReceiver(receptor) }
    }
    return ahorro
}

/**
 * El ajuste «Texto de alto contraste». Hasta Android 16 no hay API pública: se lee el ajuste del sistema, que es legible, y si
 * algún fabricante lo cierra se toma como apagado.
 */
@Composable
private fun textoDeAltoContraste(): Boolean {
    val context = LocalContext.current
    var activo by remember(context) { mutableStateOf(leeAltoContraste(context)) }
    DisposableEffect(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val accesibilidad = context.getSystemService(AccessibilityManager::class.java)
            val oyente = AccessibilityManager.HighContrastTextStateChangeListener { activo = it }
            accesibilidad?.addHighContrastTextStateChangeListener(context.mainExecutor, oyente)
            activo = leeAltoContraste(context)
            onDispose { accesibilidad?.removeHighContrastTextStateChangeListener(oyente) }
        } else {
            val observador = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    activo = leeAltoContraste(context)
                }
            }
            val registrado = runCatching {
                context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(ALTO_CONTRASTE), false, observador)
            }.isSuccess
            activo = leeAltoContraste(context)
            onDispose { if (registrado) context.contentResolver.unregisterContentObserver(observador) }
        }
    }
    return activo
}

private const val ALTO_CONTRASTE = "high_text_contrast_enabled"

private fun leeAltoContraste(context: Context): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
    context.getSystemService(AccessibilityManager::class.java)?.isHighContrastTextEnabled == true
} else {
    try {
        Settings.Secure.getInt(context.contentResolver, ALTO_CONTRASTE, 0) == 1
    } catch (_: SecurityException) {
        false
    }
}

/** Si el sistema desenfoca detrás de otra ventana; el fabricante lo puede apagar, y cambia, por ejemplo, con el ahorro de batería. */
@Composable
fun desenfoqueEntreVentanas(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val context = LocalContext.current
    val ventanas = remember(context) { context.getSystemService(WindowManager::class.java) }
    var activo by remember(context) { mutableStateOf(ventanas?.isCrossWindowBlurEnabled == true) }
    DisposableEffect(context) {
        val oyente = Consumer<Boolean> { activo = it }
        ventanas?.addCrossWindowBlurEnabledListener(context.mainExecutor, oyente)
        onDispose { ventanas?.removeCrossWindowBlurEnabledListener(oyente) }
    }
    return activo
}

/**
 * El fondo de una superficie de [tipo] que es otra ventana de Android (el calendario de fecha). Con cristal, el sistema desenfoca
 * detrás con [desenfocaVentana]; sin desenfoque entre ventanas, macizo.
 */
@Composable
fun fondoDeOtraVentana(tipo: TipoCristal = TipoCristal.Hoja): Pair<Color, Boolean> {
    val cristal = hayCristalEnOtraVentana(LocalHayCristal.current, desenfoqueEntreVentanas())
    return aspecto(tipo, cristal, Stm.tokens).fondo to cristal
}

/**
 * Dentro de otra ventana: le pide al sistema que desenfoque lo de detrás, con las esquinas de [radioEsquina], o que lo deje de
 * hacer. Solo desde Android 12.
 */
@Composable
fun DesenfocaVentana(cristal: Boolean, radioEsquina: Dp) {
    val ventana = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val densidad = LocalDensity.current
    SideEffect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // El sistema recorta el desenfoque con el contorno del fondo de la ventana: transparente y con las esquinas del diálogo.
            if (cristal) ventana.setBackgroundDrawable(GradientDrawable().apply { cornerRadius = with(densidad) { radioEsquina.toPx() } })
            ventana.setBackgroundBlurRadius(if (cristal) with(densidad) { DESENFOQUE_CRISTAL.roundToPx() } else 0)
        }
    }
}
