package com.savethemoney.android.ui.components

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import com.savethemoney.android.R
import com.savethemoney.android.data.AmountExpression
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Pieza
import com.savethemoney.android.data.Trozo
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.AvisoDeshacer
import com.savethemoney.android.ui.LocalDeshacer
import com.savethemoney.android.ui.fallosDeCampo
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.StmIcons
import com.savethemoney.android.ui.leido
import com.savethemoney.android.ui.movimiento.Capa
import com.savethemoney.android.ui.movimiento.Capas
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.LocalCapa
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.movimiento.LocalPaso
import com.savethemoney.android.ui.movimiento.Medida
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.Oscurece
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.aParte
import com.savethemoney.android.ui.movimiento.encoge
import com.savethemoney.android.ui.movimiento.entraYSale
import com.savethemoney.android.ui.movimiento.funde
import com.savethemoney.android.ui.movimiento.mezcla
import com.savethemoney.android.ui.movimiento.recuerdaCapa
import com.savethemoney.android.ui.movimiento.recuerdaColor
import com.savethemoney.android.ui.movimiento.recuerdaMedida
import com.savethemoney.android.ui.movimiento.recuerdaPaso
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.movimiento.seVe
import com.savethemoney.android.ui.movimiento.sinMovimiento
import com.savethemoney.android.ui.panel.LETRA_GRANDE
import com.savethemoney.android.ui.sinPartir
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

// Componentes comunes con los colores, formas y letra del rediseño (docs/design.md).
// Los altos son mínimos, para que la letra grande no se corte.

/**
 * Icono a mano alzada: solo trazo hasta 31 dp; desde 32, con su mancha lima si la tiene.
 * Sobre la tarjeta de contraste, [reserva] es `iconoReservaContraste`. Sobre acento o lima, [mancha] va en falso.
 */
@Composable
fun StmIcon(
    icon: Icono,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    contentDescription: String? = null,
    mancha: Boolean = true,
    reserva: Color = Stm.tokens.iconoReserva,
) {
    val trazo = icon.trazo(size.value)
    val fondo = icon.mancha.takeIf { mancha && size.value >= Icono.DESDE_MANCHA }
    if (fondo == null) {
        Icon(trazo, contentDescription, modifier.size(size), tint = tint)
        return
    }
    Box(modifier.size(size)) {
        Icon(fondo, null, Modifier.matchParentSize(), tint = Stm.tokens.lima)
        icon.reserva?.let { Icon(it, null, Modifier.matchParentSize(), tint = reserva) }
        Icon(trazo, contentDescription, Modifier.matchParentSize(), tint = tint)
    }
}

/** Toque que se oscurece con la forma del elemento. [fuente], para quien además [encoge]. */
fun Modifier.tap(
    shape: Shape? = null,
    enabled: Boolean = true,
    role: Role = Role.Button,
    fuente: MutableInteractionSource? = null,
    indicacion: Indication? = shape?.let { Oscurece(it) },
    onClick: (() -> Unit)?,
): Modifier {
    if (onClick == null) return this
    val forma = if (shape != null) clip(shape) else this
    return if (fuente == null && indicacion == null) {
        forma.clickable(enabled = enabled, role = role, onClick = onClick)
    } else {
        forma.clickable(fuente, indicacion ?: Oscurece(), enabled, role = role, onClick = onClick)
    }
}

/** Interruptor o casilla: TalkBack anuncia «activado»/«desactivado»; sin [onChange] anuncia el estado pero no es pulsable. */
fun Modifier.tapToggle(checked: Boolean, kind: Role, onChange: ((Boolean) -> Unit)?): Modifier =
    if (onChange == null) {
        semantics {
            role = kind
            toggleableState = ToggleableState(checked)
        }
    } else {
        toggleable(checked, role = kind, onValueChange = onChange)
    }

/** Opción de un grupo (chip, segmento, pestaña): TalkBack anuncia «seleccionado»; sin [onClick] no es pulsable. */
fun Modifier.tapSelect(isSelected: Boolean, kind: Role, onClick: (() -> Unit)?): Modifier =
    if (onClick == null) soloElegido(isSelected, kind) else selectable(isSelected, role = kind, onClick = onClick)

/** Lo mismo con su propia [fuente], para quien además [encoge], y cómo se oscurece. */
fun Modifier.tapSelect(isSelected: Boolean, kind: Role, fuente: MutableInteractionSource, indicacion: Indication, onClick: (() -> Unit)?): Modifier =
    if (onClick == null) soloElegido(isSelected, kind) else selectable(isSelected, fuente, indicacion, role = kind, onClick = onClick)

/** Una opción de varias, de las que llevan su punto: vibra al cambiar. */
@Composable
fun Modifier.eligeOpcion(elegida: Boolean, onClick: () -> Unit): Modifier {
    val vibra = recuerdaVibracion()
    return tapSelect(elegida, Role.RadioButton) {
        if (!elegida) vibra(Vibra.Seleccion)
        onClick()
    }
}

private fun Modifier.soloElegido(isSelected: Boolean, kind: Role) = semantics {
    role = kind
    selected = isSelected
}

// ───────────────────────── Estructura de pantalla ─────────────────────────

/**
 * Pantalla completa: barra superior, contenido desplazable, barra de navegación, FAB y capas
 * (hojas, diálogos, snackbar). El fondo es `surface`. Con [destino], la barra de navegación flota sobre
 * el contenido y su «+» abre «Añadir»; [bottomBar] es para las barras propias de una pantalla. Con [acciones], la de navegación baja
 * y sube esta en su sitio. [alMedir] corre con el contenido ya medido y sin colocar: lo que mueva entonces [scrollState] se ve en el
 * mismo fotograma.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StmScreen(
    topBar: @Composable ColumnScope.() -> Unit = {},
    destino: Destino? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    acciones: (@Composable () -> Unit)? = null,
    fab: (@Composable () -> Unit)? = null,
    snackbar: (@Composable () -> Unit)? = null,
    scroll: Boolean = true,
    scrollState: ScrollState = rememberScrollState(),
    alMedir: () -> Unit = {},
    contentPadding: Dp = 16.dp,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var anadiendo by remember { mutableStateOf(false) }
    val creando = anadiendo && destino != null
    BackHandler(enabled = creando) { anadiendo = false }
    val paso = LocalPaso.current
    val yaHabiaBarra = remember { paso?.conBarra?.get(0) == true }
    LaunchedEffect(destino != null) { paso?.conBarra?.set(0, destino != null) }
    // Lo que se dice abajo espera a que se cierre lo que hay encima, que dice lo suyo.
    val deshacer = LocalDeshacer.current?.takeIf { it.hayAviso }
    val aviso = if (overlay != null) null else snackbar ?: deshacer?.let { { AvisoDeshacer(it) } }
    // Lo que tapan la cabecera fija y lo fijo de abajo (ORC-532): el contenido pasa por debajo y empieza y acaba fuera de ellos.
    val tapado = remember { Tapado() }
    // Los menús se pintan aquí, encima de todo.
    val menus = remember { Menus() }
    val fuentePantalla = recuerdaFuenteCristal()
    val fuenteContenido = recuerdaFuenteCristal()
    val hayCristal = LocalHayCristal.current
    // La pantalla entera solo se graba con algo encima que la desenfoque (hoja, diálogo o menú, también mientras se cierran). Se
    // graba en el mismo fotograma en que se abre, antes de pintar lo de encima: sale ya desenfocado.
    val grabaPantalla = hayCristal && (overlay != null || creando || menus.abierto)
    // Escape, con algo encima, hace lo de Atrás y no llega a lo de debajo. Se lo pasa la actividad ([TeclaEscape]), también sin
    // nada enfocado.
    val atras = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val escape = rememberUpdatedState { evento: android.view.KeyEvent ->
        val yendose = menus.yendose || Capas.yendose > 0
        val algo = overlay != null || creando || Capas.abiertas > 0
        when (escapeConAlgoEncima(true, evento.action == android.view.KeyEvent.ACTION_UP, menus.abierto, algo, yendose)) {
            Escape.Pasa -> false
            Escape.Traga -> true
            Escape.Atras -> {
                atras?.onBackPressed()
                true
            }
        }
    }
    DisposableEffect(Unit) {
        val pantalla: (android.view.KeyEvent) -> Boolean = { escape.value(it) }
        TeclaEscape.pon(pantalla)
        onDispose { TeclaEscape.quita(pantalla) }
    }
    // Lo enfocado, para volver a enseñarlo si crece lo que lo tapa (el teclado sube lo fijo de abajo, que lleva su hueco).
    val pideVer = remember { BringIntoViewRequester() }
    val vistos = remember { arrayOfNulls<LayoutCoordinates>(2) }
    if (scroll) {
        LaunchedEffect(tapado) {
            snapshotFlow { tapado.pie to tapado.arriba }.drop(1).collectLatest {
                val columna = vistos[0]
                val enfocado = vistos[1]
                if (columna?.isAttached == true && enfocado?.isAttached == true) pideVer.bringIntoView(columna.localBoundingBoxOf(enfocado, clipBounds = false))
            }
        }
    }
    // Dentro de la app el fondo es el de debajo: así se ven a la vez la pantalla que entra y la que sale.
    Box(Modifier.fillMaxSize().let { if (paso == null) it.background(Stm.colors.surface) else it }) {
        CompositionLocalProvider(LocalMenus provides menus) {
            // Con una hoja, un diálogo o un menú encima, TalkBack no lee lo de debajo.
            Column(
                Modifier.fillMaxSize().fuenteCristal(fuentePantalla.takeIf { grabaPantalla })
                    .let { if (overlay != null || creando || menus.abierto) it.clearAndSetSemantics {} else it },
            ) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    // La cabecera va primero, para TalkBack y el teclado, y se pinta encima.
                    CompositionLocalProvider(LocalFuenteCristal provides fuenteContenido) {
                        Cabecera(scrollState, tapado, Modifier.align(Alignment.TopCenter).zIndex(1f).entraYSale(), topBar)
                    }
                    val body = Modifier.fillMaxSize().entraYSale().let { if (scroll) it.trasMedir(alMedir).verticalScroll(scrollState) else it }
                    Box(Modifier.fillMaxSize().fuenteCristal(fuenteContenido.takeIf { hayCristal })) {
                        // Solo para este desplazamiento: los carruseles y las listas de dentro, como siempre.
                        val comoSiempre = LocalBringIntoViewSpec.current
                        CompositionLocalProvider(LocalBringIntoViewSpec provides tapado.acercar) {
                            Column(
                                body.padding(horizontal = contentPadding).bringIntoViewRequester(pideVer).onPlaced { vistos[0] = it }
                                    .onFocusedBoundsChanged { vistos[1] = it },
                            ) {
                                Spacer(Modifier.altoDe { tapado.arriba })
                                Spacer(Modifier.height(4.dp))
                                CompositionLocalProvider(LocalBringIntoViewSpec provides comoSiempre) { content() }
                                // Espacio para que el FAB no tape lo último.
                                Spacer(Modifier.height(if (fab != null) 88.dp else 24.dp))
                                // Y para que lo último se pueda subir por encima de la barra flotante o de lo fijo de abajo.
                                if (destino != null) Spacer(Modifier.navigationBarsPadding().height(ALTO_BARRA))
                                Spacer(Modifier.altoDe { tapado.pie })
                            }
                        }
                    }
                    CompositionLocalProvider(LocalFuenteCristal provides fuenteContenido) {
                        val sobreBarra = if (destino != null) Modifier.navigationBarsPadding().padding(bottom = ALTO_BARRA + 12.dp) else Modifier
                        Column(
                            Modifier.align(Alignment.BottomEnd).entraYSale(quieta = true).then(sobreBarra).offset { IntOffset(0, -tapado.pie) }
                                .padding(horizontal = 16.dp),
                            horizontalAlignment = Alignment.End,
                        ) {
                            fab?.invoke()
                            if (aviso != null) {
                                Spacer(Modifier.height(12.dp))
                                aviso()
                            }
                            if (fab != null || aviso != null) Spacer(Modifier.height(if (bottomBar == null && destino == null) 16.dp else 0.dp))
                        }
                        if (destino != null) {
                            DosBarras(acciones, Modifier.align(Alignment.BottomCenter).entraYSale(quieta = true, yaEstaba = yaHabiaBarra)) {
                                BarraNavegacion(destino, creando, { anadiendo = true })
                            }
                        }
                        if (bottomBar != null) {
                            // Lo fijo de abajo: el contenido pasa por debajo, esmerilado.
                            Cristal(
                                TipoCristal.Fondo, Modifier.align(Alignment.BottomCenter).fillMaxWidth().entraYSale().onSizeChanged { tapado.pie = it.height },
                            ) { Box { bottomBar() } }
                        } else {
                            SideEffect { tapado.pie = 0 }
                        }
                    }
                }
                if (bottomBar == null && destino == null) Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
            CompositionLocalProvider(LocalFuenteCristal provides fuentePantalla) {
                if (overlay != null) Box(Modifier.fillMaxSize().zIndex(1f).entraYSale(quieta = true, yaEstaba = true), content = overlay)
                if (creando) Box(Modifier.fillMaxSize().zIndex(1f).entraYSale(quieta = true, yaEstaba = true)) { HojaCrear(destino.nav) { anadiendo = false } }
            }
            CapaMenus(menus, fuentePantalla.takeIf { hayCristal })
        }
    }
}

/**
 * Cuánto tapan, en píxeles, la cabecera fija ([arriba]) y lo fijo de abajo ([pie]). [acercar] lleva lo que pide verse (el foco del
 * teclado, el de TalkBack, el campo que se escribe) a la parte que no tapan.
 */
@Stable
internal class Tapado {
    var arriba by mutableIntStateOf(0)
    var pie by mutableIntStateOf(0)

    @OptIn(ExperimentalFoundationApi::class)
    val acercar = object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
            distanciaParaVer(offset, size, containerSize, arriba.toFloat(), pie.toFloat())
    }
}

/**
 * Cuánto desplazar para que algo de [size] en [offset] se vea entero en un hueco de [containerSize] del que se tapan [arriba] y
 * [abajo]. Como hace Compose sin nada encima: no se mueve si ya se ve o si es más grande que el hueco y lo llena, y si no, lo justo.
 */
internal fun distanciaParaVer(offset: Float, size: Float, containerSize: Float, arriba: Float, abajo: Float): Float {
    val inicio = offset - arriba
    val hueco = containerSize - arriba - abajo
    val fin = inicio + size
    return when {
        inicio >= 0f && fin <= hueco -> 0f
        inicio < 0f && fin > hueco -> 0f
        abs(inicio) < abs(fin - hueco) -> inicio
        else -> fin - hueco
    }
}

/** Un hueco tan alto como diga [alto], en píxeles, leído al medir: cambia sin recomponer. */
private fun Modifier.altoDe(alto: () -> Int) = layout { medible, limites ->
    val pieza = medible.measure(limites.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val h = alto()
    layout(pieza.width, h) { pieza.place(0, 0) }
}

/**
 * La cabecera fija del móvil: sin desplazar se ve como siempre; al pasar algo por debajo aparece la banda de cristal, sin
 * transición con «Quitar animaciones».
 */
@Composable
private fun Cabecera(scroll: ScrollState, tapado: Tapado, modifier: Modifier, topBar: @Composable ColumnScope.() -> Unit) {
    val debajo by remember { derivedStateOf { scroll.value > 0 } }
    val tinta = remember { Animatable(if (debajo) 1f else 0f) }
    LaunchedEffect(debajo) { if (sinMovimiento()) tinta.snapTo(if (debajo) 1f else 0f) else tinta.funde(if (debajo) 1f else 0f, Movimiento.rapido()) }
    Cristal(TipoCristal.Cabecera, modifier.fillMaxWidth().onSizeChanged { tapado.arriba = it.height }, visible = { tinta.value }) {
        Column(Modifier.statusBarsPadding(), content = topBar)
    }
}

private fun Modifier.trasMedir(hace: () -> Unit) = layout { medible, limites ->
    val pieza = medible.measure(limites)
    hace()
    layout(pieza.width, pieza.height) { pieza.place(0, 0) }
}

/** La barra de [navegacion] y, mientras las haya, la de [acciones]: una baja y la otra sube en su sitio. */
@Composable
private fun DosBarras(acciones: (@Composable () -> Unit)?, modifier: Modifier, navegacion: @Composable () -> Unit) {
    val cambio = recuerdaPaso(acciones != null, Movimiento.normal(), soloTinta = true)
    // No es estado: solo se lee mientras se va.
    val ultimas = remember { arrayOf(acciones) }
    if (acciones != null) ultimas[0] = acciones
    val soloNavegacion by remember { derivedStateOf { cambio.value == 0f } }
    val soloAcciones by remember { derivedStateOf { cambio.value == 1f } }
    val baja = { cuanto: () -> Float ->
        Modifier.graphicsLayer {
            alpha = 1f - cuanto()
            compositingStrategy = CompositingStrategy.ModulateAlpha
            translationY = if (sinMovimiento()) 0f else 90.dp.toPx() * cuanto()
        }
    }
    Box(modifier.fillMaxWidth()) {
        if (acciones == null || !soloAcciones) Box(Modifier.zIndex(if (acciones == null) 1f else 0f).then(baja { cambio.value })) { navegacion() }
        if (acciones != null || !soloNavegacion) Box(baja { 1f - cambio.value }) { ultimas[0]?.invoke() }
    }
}

/** «Barra superior» pequeña: icono de navegación, título y acciones (64 dp). */
@Composable
fun TopBar(
    title: String?,
    navIcon: Icono? = StmIcons.arrowBack,
    onNav: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (navIcon != null) IconBtn(navIcon, onNav, contentDescription = stringResource(R.string.comun_atras)) else Spacer(Modifier.width(4.dp))
        TituloSinPartir(
            title.orEmpty(), StmType.appBarTitle, Stm.colors.onSurface, Modifier.weight(1f).padding(start = 8.dp, end = 8.dp),
            maxLines = if (LocalDensity.current.fontScale > LETRA_GRANDE) 3 else 2,
        )
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/**
 * Un título que nunca se parte dentro de una palabra: pasa de línea entre palabras y, si su palabra más larga no cabe sola en una
 * línea, encoge lo justo ([escalaDelTitulo]). Solo lleva «…» si con [maxLines] líneas no cabe ni así.
 */
@Composable
internal fun TituloSinPartir(titulo: String, estilo: TextStyle, color: Color, modifier: Modifier = Modifier, texto: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    BoxWithConstraints(modifier) {
        // En píxeles: Android no agranda igual todos los tamaños, así que encoger los sp un 10 % no encoge el texto un 10 %.
        val medidor = rememberTextMeasurer()
        val palabra = titulo.split(' ').maxOf { medidor.measure(it, estilo).size.width }
        val cabe = escalaDelTitulo(constraints.maxWidth, palabra)
        Text(
            titulo, texto, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            style = if (cabe < 1f) with(LocalDensity.current) { estilo.copy(fontSize = (estilo.fontSize.toPx() * cabe * 0.98f).toSp(), lineHeight = (estilo.lineHeight.toPx() * cabe).toSp()) } else estilo,
        )
    }

/** Cuánto encoge un título para que su palabra más larga, de [palabra] de ancho, quepa en una línea de [ancho]: lo justo, sin tope. */
internal fun escalaDelTitulo(ancho: Int, palabra: Int): Float = (ancho.toFloat() / palabra.coerceAtLeast(1)).coerceIn(0f, 1f)

/** Título grande bajo la barra («Título» de la barra superior de 152 dp). */
@Composable
fun LargeTitle(title: String, subtitle: String? = null, style: TextStyle = StmType.headlineLarge) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp)) {
        TituloSinPartir(title, style, Stm.colors.onSurface)
        if (subtitle != null) Text(subtitle, style = StmType.bodyMedium, color = Stm.colors.onSurfaceVariant)
    }
}

// ───────────────────────── Botones ─────────────────────────

/** «Botón de icono» de 40 dp. */
@Composable
fun IconBtn(icon: Icono, onClick: (() -> Unit)?, tint: Color = Stm.colors.onSurfaceVariant, contentDescription: String? = null) {
    val fuente = remember { MutableInteractionSource() }
    Box(Modifier.encoge(fuente).size(40.dp).tap(CircleShape, fuente = fuente, onClick = onClick), contentAlignment = Alignment.Center) {
        StmIcon(icon, tint, contentDescription = contentDescription)
    }
}

enum class BtnKind { Filled, Tonal, Outlined, Text, Error }

/** «Botón»: acento, gris, con borde, de texto (subrayado) o destructivo. Alto 40 (pequeño) o 56 (grande). [accion], como en [Boton]. */
@Composable
fun Btn(
    label: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    kind: BtnKind = BtnKind.Filled,
    icon: Icono? = null,
    large: Boolean = false,
    color: Color? = null,
    enabled: Boolean = true,
    accion: Action? = null,
    cargando: String = stringResource(R.string.comun_guardando),
    hecho: String = stringResource(R.string.comun_guardado),
) {
    val t = Stm.tokens
    val marcha = recuerdaMarcha(accion)
    val fuente = remember { MutableInteractionSource() }
    val (bg, fg) = when (kind) {
        BtnKind.Filled -> t.acento to t.sobreAcento
        BtnKind.Tonal -> t.relleno to t.texto
        BtnKind.Outlined, BtnKind.Text -> Color.Transparent to t.texto
        BtnKind.Error -> t.errorSuave to t.error
    }
    // Uno de solo texto no tiene fondo que llenar de lima.
    val lleno = marcha.hecho && kind != BtnKind.Text
    val fondo by recuerdaColor(if (lleno) t.lima else bg)
    val content = if (lleno) t.sobreLima else color ?: fg
    val dice = marcha.dice(cargando, hecho)
    val rotulo = dice ?: label
    LeeAlCambiar(dice)
    val h = if (large) 56.dp else 40.dp
    val shape = RoundedCornerShape(h / 2)
    val pad = when {
        kind == BtnKind.Text -> 12.dp
        large -> 24.dp
        icon != null -> 16.dp
        else -> 24.dp
    }
    Row(
        // Desactivado: todo al 40 %.
        modifier.alpha(if (enabled) 1f else 0.4f).encoge(fuente).heightIn(min = h).clip(shape).drawBehind { drawRect(fondo) }
            .let { if (kind == BtnKind.Outlined) it.border(1.dp, t.bordeControl, shape) else it }
            .tap(enabled = enabled && marcha.libre, fuente = fuente, indicacion = Oscurece(shape, content), onClick = onClick?.let { toca -> { marcha.toca(toca) } })
            .padding(start = pad, end = if (icon != null && kind != BtnKind.Text) 24.dp else pad),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CaraDeBoton(marcha, rotulo, content, icon, subrayado = kind == BtnKind.Text, lineas = 1)
    }
}

/** «FAB» extendido: píldora de acento de 56 dp, con sombra. */
@Composable
fun Fab(label: String, icon: Icono = StmIcons.add, onClick: (() -> Unit)?) {
    val shape = StmShapes.completo
    val fuente = remember { MutableInteractionSource() }
    Row(
        Modifier.encoge(fuente).heightIn(min = 56.dp).shadow(6.dp, shape).clip(shape).background(Stm.colors.primaryContainer)
            .tap(fuente = fuente, indicacion = Oscurece(shape, Stm.colors.onPrimaryContainer), onClick = onClick).padding(start = 16.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StmIcon(icon, Stm.colors.onPrimaryContainer)
        Spacer(Modifier.width(12.dp))
        Text(label, style = StmType.cuerpoFuerte, color = Stm.colors.onPrimaryContainer)
    }
}

// ───────────────────────── Selección ─────────────────────────

/** «Chip» de filtro o de acción: píldora con borde; el elegido se llena de contraste y su ✓ abre su hueco. */
@Composable
fun Chip(
    label: String,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    icon: Icono? = null,
    labelColor: Color = Stm.tokens.texto,
) {
    val t = Stm.tokens
    val shape = StmShapes.completo
    val vibra = recuerdaVibracion()
    val fuente = remember { MutableInteractionSource() }
    val tinta = recuerdaPaso(selected, soloTinta = true)
    // Con icono, el hueco ya está abierto: el ✓ ocupa su sitio.
    val hueco = recuerdaPaso(selected || icon != null)
    val color = lerp(labelColor, t.sobreContraste, tinta.value)
    Row(
        Modifier.encoge(fuente).heightIn(min = 32.dp).clip(shape)
            .drawBehind {
                drawRect(lerp(t.superficie, t.contraste, tinta.value))
                val linea = 1.dp.toPx()
                val alto = size.height - linea
                drawRoundRect(t.bordeControl, Offset(linea / 2, linea / 2), Size(size.width - linea, alto), CornerRadius(alto / 2), Stroke(linea), alpha = 1f - tinta.value)
            }
            .tapSelect(selected, Role.Checkbox, fuente, Oscurece(shape, color), onClick?.let { elige ->
                {
                    vibra(Vibra.Seleccion)
                    elige()
                }
            })
            .padding(start = 10.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.layout { medible, _ ->
                val pieza = medible.measure(Constraints())
                val abierto = hueco.value.coerceIn(0f, 1f)
                // Cerrado deja los 4 que faltan para el margen de 14.
                val ancho = mezcla(4.dp.toPx(), pieza.width + 6.dp.toPx(), abierto).roundToInt()
                layout(ancho, pieza.height) { pieza.place(0, 0) }
            },
        ) {
            if (icon != null && !selected) StmIcon(icon, color, size = 16.dp) else StmIcon(StmIcons.check, color, Modifier.graphicsLayer { alpha = tinta.value }, size = 16.dp)
        }
        Text(label, style = StmType.detalleFuerte, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Fila de chips que salta de línea («Fila» con huecos de 8). */
@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/**
 * «Segmentos»: una pastilla con borde se desliza hasta el elegido, que va en negrita. Con [hug], cada uno se ajusta a su texto. Con
 * la letra grande, si alguno no cabe en su parte del ancho, van uno debajo de otro.
 */
@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier.fillMaxWidth(),
    hug: Boolean = false,
) {
    val t = Stm.tokens
    val vibra = recuerdaVibracion()
    val ultimo = (options.size - 1).coerceAtLeast(1)
    val puesto = recuerdaMedida(selected.toFloat() / ultimo, spec = Movimiento.normal(), esDinero = false)
    // Dónde ha caído cada opción: la pastilla va de una a otra.
    val sitios = remember { mutableStateMapOf<Int, Rect>() }
    val pastilla = { radio: Dp? ->
        Modifier.drawBehind {
            val x = puesto.valor * ultimo
            val de = sitios[floor(x).toInt()] ?: return@drawBehind
            val sitio = lerp(de, sitios[ceil(x).toInt()] ?: de, x - floor(x))
            val esquina = CornerRadius(radio?.toPx() ?: (sitio.height / 2))
            drawRoundRect(t.superficie, sitio.topLeft, sitio.size, esquina, alpha = puesto.tinta)
            val linea = 1.dp.toPx()
            val borde = sitio.deflate(linea / 2)
            drawRoundRect(t.bordeControl, borde.topLeft, borde.size, esquina, Stroke(linea), alpha = puesto.tinta)
        }
    }
    val opcion = @Composable { i: Int, forma: Shape, sitio: Modifier ->
        val on = i == selected
        Box(
            sitio.onPlaced { sitios[i] = it.boundsInParent() }.clip(forma)
                .tapSelect(on, Role.RadioButton, onSelect?.let { elige ->
                    {
                        if (!on) vibra(Vibra.Seleccion)
                        elige(i)
                    }
                })
                .padding(horizontal = if (hug) 12.dp else 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                options[i], style = if (on) StmType.detalleFuerte else StmType.detalle, color = t.texto,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (!hug && !cabenAlLado(options)) {
        Column(
            modifier.clip(StmShapes.interior).background(t.rellenoFuerte).padding(4.dp).then(pastilla(16.dp)).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) { options.indices.forEach { opcion(it, StmShapes.interior, Modifier.fillMaxWidth().heightIn(min = 48.dp)) } }
        return
    }
    Row(
        modifier.height(IntrinsicSize.Min).heightIn(min = 40.dp).clip(StmShapes.completo).background(t.rellenoFuerte).padding(4.dp).then(pastilla(null)).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) { options.indices.forEach { opcion(it, StmShapes.completo, (if (hug) Modifier.widthIn(min = 48.dp) else Modifier.weight(1f)).fillMaxHeight()) } }
}

/** Si las opciones caben a lo ancho de la pantalla, en partes iguales. Con la letra normal no se mira: el diseño ya lo cuenta. */
@Composable
private fun cabenAlLado(opciones: List<String>): Boolean {
    val densidad = LocalDensity.current
    if (densidad.fontScale <= LETRA_GRANDE) return true
    val medidor = rememberTextMeasurer()
    val ancho = LocalConfiguration.current.screenWidthDp.dp - Dimens.margenPantalla * 2 - 8.dp - 4.dp * (opciones.size - 1)
    val parte = with(densidad) { (ancho / opciones.size - 8.dp).roundToPx() }
    return opciones.all { medidor.measure(it, StmType.detalleFuerte).size.width <= parte }
}

/**
 * «Interruptor» de 52 × 32: el botón pasa al otro lado y crece, y el fondo se llena. No espera a que se guarde. Solo es el dibujo: se
 * pulsa y se lee su fila entera ([ListItemCambia], [FilaCambia]).
 */
@Composable
fun StmSwitch(checked: Boolean) = Box(Modifier.size(52.dp, 48.dp), contentAlignment = Alignment.Center) { DibujoInterruptor(checked) }

@Composable
private fun DibujoInterruptor(puesto: Boolean) {
    val t = Stm.tokens
    val paso = recuerdaPaso(puesto, soloTinta = true)
    Canvas(Modifier.size(52.dp, 32.dp)) {
        val p = paso.value.coerceIn(0f, 1f)
        val color = lerp(t.bordeControl, t.sobreAcento, p)
        val linea = 2.dp.toPx()
        drawRoundRect(lerp(t.superficie, t.acento, p), cornerRadius = CornerRadius(size.height / 2))
        drawRoundRect(color, Offset(linea / 2, linea / 2), Size(size.width - linea, size.height - linea), CornerRadius((size.height - linea) / 2), Stroke(linea))
        val boton = { donde: Float, alfa: Float ->
            drawCircle(color, mezcla(9.dp.toPx(), 12.dp.toPx(), donde), Offset(mezcla(16.dp.toPx(), 36.dp.toPx(), donde), size.height / 2), alpha = alfa)
        }
        if (sinMovimiento()) {
            boton(0f, 1f - p)
            boton(1f, p)
        } else {
            boton(p, 1f)
        }
    }
}

// ───────────────────────── Campos ─────────────────────────

/** Tocar el campo por cualquier sitio, también por el rótulo, empieza a escribir. TalkBack ya lo hace desde el propio texto. */
@Composable
private fun Modifier.escribeAlTocar(focus: FocusRequester, activo: Boolean): Modifier {
    val teclado = LocalSoftwareKeyboardController.current
    return if (!activo) this else pointerInput(focus) {
        detectTapGestures {
            focus.requestFocus()
            teclado?.show()
        }
    }
}

/**
 * «Campo de texto» con fondo de tarjeta y borde (56 dp), con la etiqueta dentro.
 * Con [onValueChange] nulo se pinta como solo lectura (selector que abre otra pantalla).
 */
@Composable
fun FilledField(
    label: String,
    value: String,
    onValueChange: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier.fillMaxWidth(),
    leading: Icono? = null,
    trailing: Icono? = null,
    suffix: String? = null,
    supporting: String? = null,
    error: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    onClick: (() -> Unit)? = null,
    autoFocus: Boolean = false,
    /** Campo de importe que también hace cuentas ("12,50+3×2"). */
    calculator: Boolean = false,
) {
    val c = Stm.colors
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    if (autoFocus && onValueChange != null) LaunchedEffect(Unit) { focus.requestFocus() }
    val accent by recuerdaColor(if (error) c.error else if (focused) Stm.tokens.foco else c.outline)
    Column(modifier.traeSiFalta(error, focus.takeIf { onValueChange != null })) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(StmShapes.interior)
                .background(c.surfaceContainerLowest)
                .border(if (focused || error) 2.dp else 1.dp, accent, StmShapes.interior)
                .then(if (onClick == null) Modifier else Modifier.semantics { campoMal(supporting.takeIf { error }) })
                .tap(onClick = onClick)
                .escribeAlTocar(focus, onValueChange != null && onClick == null)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                StmIcon(leading, c.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(label, style = StmType.bodySmall, color = if (error) c.error else c.onSurfaceVariant)
                FieldText(value, onValueChange, keyboard, false, Modifier.focusRequester(focus).onFocusChanged { focused = it.isFocused }.semantics { campoMal(supporting.takeIf { error }) })
            }
            if (suffix != null) Text(suffix, style = StmType.bodyLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp))
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                StmIcon(trailing, if (error) c.error else c.onSurfaceVariant)
            }
        }
        SeAbre(supporting) { Supporting(it, error) }
        if (calculator && onValueChange != null) Calculadora(value, onValueChange, focused)
    }
}

/** «Campo de texto» con borde y etiqueta flotante sobre el borde. */
@Composable
fun OutlinedField(
    label: String,
    value: String,
    onValueChange: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier.fillMaxWidth(),
    leading: Icono? = null,
    trailing: Icono? = null,
    onTrailing: (() -> Unit)? = null,
    supporting: String? = null,
    error: Boolean = false,
    password: Boolean = false,
    placeholder: String? = null,
    labelBackground: Color = Stm.colors.surface,
    keyboard: KeyboardType = KeyboardType.Text,
    autoFocus: Boolean = false,
) {
    val c = Stm.colors
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    if (autoFocus && onValueChange != null) LaunchedEffect(Unit) { focus.requestFocus() }
    val accent by recuerdaColor(if (error) c.error else if (focused) Stm.tokens.foco else c.outline)
    val shape = StmShapes.interior
    Column(modifier.traeSiFalta(error, focus.takeIf { onValueChange != null })) {
        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).border(BorderStroke(if (focused || error) 2.dp else 1.dp, accent), shape)
                    .escribeAlTocar(focus, onValueChange != null)
                    .padding(start = 16.dp, end = if (trailing != null) 8.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leading != null) {
                    StmIcon(leading, c.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                }
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty() && placeholder != null) Text(placeholder, style = StmType.bodyLarge, color = c.onSurfaceVariant)
                    FieldText(value, onValueChange, keyboard, password, Modifier.focusRequester(focus).onFocusChanged { focused = it.isFocused }.semantics { campoMal(supporting.takeIf { error }) })
                }
                if (trailing != null) {
                    Box(Modifier.size(40.dp).tap(CircleShape, onClick = onTrailing), contentAlignment = Alignment.Center) {
                        StmIcon(trailing, if (error) c.error else c.onSurfaceVariant)
                    }
                }
            }
            run {
                Text(
                    label, style = StmType.bodySmall,
                    color = if (error) c.error else c.onSurfaceVariant,
                    modifier = Modifier.offset(x = if (leading != null) 48.dp else 14.dp, y = (-9).dp)
                        .background(labelBackground).padding(horizontal = 4.dp),
                )
            }
        }
        SeAbre(supporting) { Supporting(it, error) }
    }
}

@Composable
private fun FieldText(value: String, onValueChange: ((String) -> Unit)?, keyboard: KeyboardType, password: Boolean, modifier: Modifier) {
    // Lo que se escribe en un campo de cifras va en Outfit, en un solo peso: el del estilo (ORC-530).
    val estilo = if (keyboard == KeyboardType.Decimal || keyboard == KeyboardType.Number) StmType.bodyLarge.numeros else StmType.bodyLarge
    val c = Stm.colors
    if (onValueChange == null) {
        Text(value, Modifier.seFunde(value), style = estilo, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    } else {
        val escrito = recuerdaCampo(value)
        BasicTextField(
            escrito.campo, { escrito.escribe(it)?.let(onValueChange) }, modifier.fillMaxWidth(), singleLine = true,
            textStyle = estilo.copy(color = c.onSurface),
            cursorBrush = SolidColor(c.primary),
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard),
            visualTransformation = if (password) PasswordVisualTransformation('•') else VisualTransformation.None,
        )
    }
}

/**
 * Debajo de un campo de importe: el resultado de la cuenta ("= 18,50 €") y, con [teclas],
 * las operaciones que el teclado numérico no trae (+ − × ÷ y paréntesis).
 */
@Composable
fun Calculadora(value: String, onValueChange: (String) -> Unit, teclas: Boolean) {
    val conCuenta = AmountExpression.showsResult(value)
    val resultado = if (conCuenta) AmountExpression.evaluate(value) else null
    if (conCuenta) {
        Supporting(resultado?.let { "= " + Money.format(it, options = Money.Display.Standard) } ?: stringResource(R.string.calculadora_la_cuenta_no_esta_completa), resultado == null)
    }
    if (!teclas) return
    Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("+" to stringResource(R.string.calculadora_mas), "−" to stringResource(R.string.calculadora_menos), "×" to stringResource(R.string.calculadora_por), "÷" to stringResource(R.string.calculadora_entre), "(" to stringResource(R.string.calculadora_abrir_parentesis), ")" to stringResource(R.string.calculadora_cerrar_parentesis))
            .forEach { (simbolo, nombre) -> TeclaCalculadora(simbolo, nombre) { onValueChange(value + simbolo) } }
        if (resultado != null) TeclaCalculadora("=", stringResource(R.string.calculadora_calcular)) { onValueChange(Money.input(resultado)) }
    }
}

@Composable
private fun TeclaCalculadora(simbolo: String, nombre: String, onClick: () -> Unit) {
    val shape = StmShapes.completo
    Box(
        Modifier.size(48.dp, 40.dp).clip(shape).background(Stm.colors.secondaryContainer)
            .tap(shape, onClick = onClick).semantics { contentDescription = nombre },
        contentAlignment = Alignment.Center,
    ) {
        Text(simbolo, style = StmType.titleMedium, color = Stm.colors.onSecondaryContainer)
    }
}

@Composable
private fun Supporting(text: String, error: Boolean) {
    Text(
        text, style = StmType.bodySmall, color = if (error) Stm.colors.error else Stm.colors.onSurfaceVariant,
        modifier = Modifier.semantics { if (error) liveRegion = LiveRegionMode.Polite }.padding(start = 16.dp, top = 4.dp),
    )
}

/**
 * Al salir su error, y cada vez que se intenta guardar con él, la pantalla va hasta el campo si no se ve. Con TalkBack, además, el
 * foco va a [pide], el campo en el que se escribe; sin él no, para que no se abra el teclado solo.
 */
@Composable
internal fun Modifier.traeSiFalta(error: Boolean, pide: FocusRequester? = null): Modifier {
    val sitio = remember { BringIntoViewRequester() }
    val contexto = LocalContext.current
    val foco = LocalFocusManager.current
    // Los intentos ya vistos: un aviso que sale al escribir en otro campo no se lleva el foco.
    val vistos = remember { intArrayOf(fallosDeCampo) }
    LaunchedEffect(error, fallosDeCampo) {
        val intento = fallosDeCampo != vistos[0]
        vistos[0] = fallosDeCampo
        if (!error) return@LaunchedEffect
        sitio.bringIntoView()
        if (pide != null && intento && contexto.conLector()) {
            // Al pulsar «Guardar» el campo puede seguir con el foco del teclado.
            pide.vuelve(foco)
        }
    }
    return bringIntoViewRequester(sitio)
}

/** Compose avisa a TalkBack de los cambios cada 100 ms: soltar y volver a coger el foco antes no se notaría. */
private const val SUELTA_FOCO_MS = 200L

/** En dp. */
internal const val ANCHO_DIALOGO = 312
internal const val RELLENO_DIALOGO = 24

/** Lleva el foco de TalkBack al campo, aunque ya tenga el del teclado: hay que soltarlo, y que se note, para que vuelva. */
internal suspend fun FocusRequester.vuelve(foco: FocusManager) {
    foco.clearFocus()
    delay(SUELTA_FOCO_MS)
    requestFocus()
}

/** Si hay un lector de pantalla con el que se explora tocando, como TalkBack. */
internal fun Context.conLector() = getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

/** El campo está mal, por [motivo]: TalkBack lo dice al llegar a él. */
internal fun SemanticsPropertyReceiver.campoMal(motivo: String?) {
    if (motivo != null) error(motivo)
}

// ───────────────────────── Contenedores y listas ─────────────────────────

/** «Tarjeta»: `superficie`, esquinas de 24 y sin sombra. */
@Composable
fun StmCard(
    modifier: Modifier = Modifier.fillMaxWidth(),
    color: Color = Stm.colors.surfaceContainerLowest,
    padding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = StmShapes.tarjeta
    val fuente = remember { MutableInteractionSource() }
    val base = if (onClick == null) modifier else modifier.encoge(fuente)
    Column(base.clip(shape).background(color).tap(fuente = fuente, indicacion = Oscurece(shape), onClick = onClick).padding(padding), content = content)
}

/** «Lista» agrupada en tarjeta, con 8 dp arriba y abajo. */
@Composable
fun ListCard(modifier: Modifier = Modifier.fillMaxWidth(), content: @Composable ColumnScope.() -> Unit) {
    StmCard(modifier, padding = 0.dp) {
        Spacer(Modifier.height(8.dp))
        content()
        Spacer(Modifier.height(8.dp))
    }
}

/** «Cabecera de lista» (32 dp). */
@Composable
fun ListHeader(text: String) {
    Text(
        text, style = StmType.labelLarge, color = Stm.colors.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(start = 16.dp, top = 8.dp, end = 16.dp),
    )
}

/** «Cabecera de sección» fuera de tarjeta: título y botón de texto opcional (40 dp). */
@Composable
fun SectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = StmType.titleMedium, color = Stm.colors.onSurface)
        if (action != null) Btn(action, onAction, kind = BtnKind.Text)
    }
}

/** Círculo de 40 dp con icono de 20, solo trazo («Inicio» de un elemento de lista). */
@Composable
fun LeadIcon(icon: Icono, container: Color = Stm.colors.secondaryContainer, tint: Color = Stm.colors.onSecondaryContainer, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        StmIcon(icon, tint, size = 20.dp)
    }
}

/** Dibujo grande con su mancha lima y sin círculo, para secciones, metas y estados vacíos. */
@Composable
fun IconoGrande(icon: Icono, size: Dp = 40.dp) = StmIcon(icon, Stm.tokens.texto, size = size)

/** Avatar de iniciales. */
@Composable
fun Avatar(initial: String, container: Color = Stm.colors.tertiaryContainer, tint: Color = Stm.colors.onTertiaryContainer, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        Text(initial, style = StmType.detalleFuerte, color = tint)
    }
}

/**
 * «Elemento de lista» de 1, 2 o 3 líneas: inicio (icono/avatar), titular, texto secundario y final.
 * El alto mínimo es 56 (una línea) o 72 (dos líneas).
 */
@Composable
fun ListItem(
    headline: String,
    supporting: String? = null,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    trailingText: String? = null,
    /** El importe suelto del final, en vez de [trailingText]. */
    trailingImporte: ImporteEscrito? = null,
    trailingColor: Color = Stm.colors.onSurface,
    supportingColor: Color = Stm.colors.onSurfaceVariant,
    supportingLines: Int = 1,
    headlineLines: Int = 1,
    onClick: (() -> Unit)? = null,
) {
    val minH = if (supporting == null) 56.dp else 72.dp
    // Con letra grande no se corta nada: el texto ocupa las líneas que haga falta y el importe va debajo.
    val grande = LocalDensity.current.fontScale > LETRA_GRANDE
    Row(
        modifier.fillMaxWidth().heightIn(min = minH).tap(onClick = onClick).padding(start = 16.dp, end = 24.dp, top = if (supporting == null) 8.dp else 12.dp, bottom = if (supporting == null) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(headline, style = StmType.bodyLarge, color = Stm.colors.onSurface, maxLines = if (grande) Int.MAX_VALUE else headlineLines, overflow = TextOverflow.Ellipsis)
            if (supporting != null) {
                Text(supporting, style = StmType.bodyMedium, color = supportingColor, maxLines = if (grande) Int.MAX_VALUE else supportingLines, overflow = TextOverflow.Ellipsis)
            }
            if (trailingImporte != null && grande) ImporteSuelto(trailingImporte, StmType.labelLarge, trailingColor)
            if (trailingText != null && grande) Text(trailingText, style = StmType.labelLarge, color = trailingColor)
        }
        if (trailingImporte != null && !grande) {
            Spacer(Modifier.width(16.dp))
            ImporteSuelto(trailingImporte, StmType.labelLarge, trailingColor, textAlign = TextAlign.End)
        }
        if (trailingText != null && !grande) {
            Spacer(Modifier.width(16.dp))
            Text(trailingText, style = StmType.labelLarge, color = trailingColor, textAlign = TextAlign.End)
        }
        if (trailing != null) {
            Spacer(Modifier.width(16.dp))
            trailing()
        }
    }
}

/** [ListItem] con interruptor: se pulsa entera y TalkBack la lee de una vez, con su estado. */
@Composable
fun ListItemCambia(headline: String, checked: Boolean, supporting: String? = null, supportingLines: Int = 1, headlineLines: Int = 1, onChange: (Boolean) -> Unit) {
    val vibra = recuerdaVibracion()
    ListItem(
        headline, supporting,
        Modifier.tapToggle(checked, Role.Switch) {
            vibra(Vibra.Leve)
            onChange(it)
        },
        trailing = { StmSwitch(checked) }, supportingLines = supportingLines, headlineLines = headlineLines,
    )
}

/** «Divisor» con sangría de 72 dp (alineado con el texto tras el icono). */
@Composable
fun Divider(inset: Dp = 72.dp, endInset: Dp = 16.dp) {
    Box(Modifier.fillMaxWidth().padding(start = inset, end = endInset).height(1.dp).background(Stm.colors.outlineVariant))
}

/**
 * «Importe» de una fila o un total. Gasto: frambuesa, ▼ y −; ingreso: verde, ▲ y +. Es el único texto de color de la app.
 * [neutro], para transferencias y saldos: color de texto y sin flecha. La flecha no se lee: el signo ya lo dice.
 * Con los importes ocultos se quedan el signo y el color. [contraste]: sobre la tarjeta de contraste. [rueda] y [clave], como en
 * [CifraQueRueda]: si cambia mientras se ve, ruedan sus dígitos; en una lista, la fila necesita su `key`.
 */
@Composable
fun Importe(
    minor: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = StmType.cuerpoFuerte,
    neutro: Boolean = false,
    decimals: Boolean = true,
    contraste: Boolean = false,
    rueda: Boolean = false,
    clave: String? = null,
) {
    val t = Stm.tokens
    val escrito = Money.escrito(minor, decimals = decimals, signed = true)
    if (neutro || minor == 0L) {
        val color = if (contraste) t.sobreContraste else t.texto
        ImporteSuelto(escrito, style, color, modifier, rueda = rueda, clave = clave, textAlign = TextAlign.End)
        return
    }
    val gasto = minor < 0
    val color = when {
        gasto -> if (contraste) t.gastoContraste else t.gasto
        else -> if (contraste) t.ingresoContraste else t.ingreso
    }
    val signo = if (gasto) "${Money.MINUS}" else if (Money.display.plusSign) "+" else ""
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Triangulo(gasto, style, color)
        // Oculto, «••••» no lleva signo: se le pone, que el signo se queda.
        val conSigno = if (escrito.texto.startsWith(signo)) escrito else ImporteEscrito(listOf(Trozo(Pieza.Signo, signo)) + escrito.trozos)
        ImporteSuelto(conSigno, style, color, rueda = rueda, clave = clave, textAlign = TextAlign.End)
    }
}

/** ▼ de gasto o ▲ de ingreso, junto a un importe de estilo [style]. No se lee. */
@Composable
internal fun Triangulo(gasto: Boolean, style: TextStyle, color: Color) {
    // Crece con la letra: 9 junto a un texto de 15 y 12 junto a una cifra.
    val lado = with(LocalDensity.current) { (if (style.fontSize.value >= 22f) 12.sp else 9.sp).toDp() }
    Canvas(Modifier.size(lado, lado * 0.85f)) {
        val base = if (gasto) 0f else size.height
        val punta = size.height - base
        val path = Path().apply {
            moveTo(0f, base)
            lineTo(size.width, base)
            lineTo(size.width / 2, punta)
            close()
        }
        drawPath(path, color)
    }
}

/** «Variación»: píldora de 24 dp con flecha: verde sobre gris si es buena; roja sobre rojo claro si no. */
@Composable
fun Pill(text: String, positive: Boolean = true, icon: Icono? = StmIcons.arrowUpward) {
    val c = Stm.colors
    val bg = if (positive) c.successContainer else c.errorContainer
    val fg = if (positive) c.onSuccessContainer else c.onErrorContainer
    Row(
        Modifier.heightIn(min = 24.dp).clip(StmShapes.completo).background(bg).padding(start = if (icon != null) 6.dp else 10.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            StmIcon(icon, fg, size = 16.dp)
            Spacer(Modifier.width(2.dp))
        }
        Text(text, style = StmType.detalleFuerte, color = fg)
    }
}

/**
 * «Progreso»: barra lima con borde, porque la lima sola no llega a 3:1 sobre blanco. [color] cambia el relleno si te pasas.
 *
 * Con [entrada] se llena desde la izquierda, detrás de las [orden] de antes. Si cambia [fraction] mientras se ve, avanza hasta su
 * sitio, y el [color] nuevo llega al cruzar el [limite].
 */
@Composable
fun Progress(
    fraction: Float,
    modifier: Modifier = Modifier.fillMaxWidth(),
    color: Color = Stm.tokens.lima,
    pista: Color = Stm.tokens.relleno,
    borde: Color = Stm.tokens.texto,
    entrada: Entrada? = null,
    orden: Int = 0,
    limite: Float = 1f,
    clave: String? = null,
    medida: Medida = recuerdaMedida(fraction, clave),
) {
    val pasa by rememberUpdatedState(aParte(fraction) >= limite)
    val tinte by recuerdaColor(color) { snapshotFlow { (medida.valor >= limite) == pasa }.first { it } }
    Box(
        modifier.seVe(entrada).height(12.dp).clip(StmShapes.completo).background(pista).border(1.dp, borde, StmShapes.completo).drawBehind {
            val f = (medida.valor * (entrada?.crece(orden) ?: 1f)).coerceIn(0f, 1f)
            val tinta = medida.tinta * (entrada?.tinta ?: 1f)
            val r = CornerRadius(size.height / 2)
            val lleno = Size((size.width * f).coerceAtLeast(if (f > 0f) size.height else 0f), size.height)
            if (f > 0f) {
                drawRoundRect(tinte, size = lleno, cornerRadius = r, alpha = tinta)
                val linea = 1.dp.toPx()
                drawRoundRect(borde, Offset(linea / 2, linea / 2), Size(lleno.width - linea, lleno.height - linea), r, Stroke(linea), alpha = tinta)
            }
        },
    )
}

// ───────────────────────── Capas ─────────────────────────

/** «Velo» que cierra la [capa] al tocarlo o con Atrás. TalkBack lo lee «Cerrar», o se lo salta si la capa [tieneCerrar]. */
@Composable
private fun BoxScope.Velo(capa: Capa, tieneCerrar: Boolean = false) {
    BackHandler(onBack = capa::cierra)
    val color = Stm.tokens.velo
    val cerrar = stringResource(R.string.panel_cerrar)
    Box(
        Modifier.matchParentSize().zIndex(1f).drawBehind { drawRect(color, alpha = capa.velo) }
            .then(if (tieneCerrar) Modifier.clearAndSetSemantics {} else Modifier.semantics { contentDescription = cerrar })
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = capa::cierra),
    )
}

/**
 * «Hoja inferior» modal con asa, título y subtítulo. Sube desde abajo y se cierra tocando fuera, con Atrás o bajándola por el asa.
 * [tieneCerrar]: el contenido ya trae su botón «Cerrar», que llama a [LocalCierraCapa] para que salga igual.
 */
@Composable
fun BoxScope.BottomSheet(
    title: String?,
    subtitle: String? = null,
    tieneCerrar: Boolean = false,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    // La hoja no se pinta sobre el teclado: si sigue abierto, la tapa.
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() }
    val capa = recuerdaCapa(onDismiss)
    Velo(capa, tieneCerrar)
    val shape = StmShapes.hoja
    Cristal(TipoCristal.Hoja, Modifier.align(Alignment.BottomCenter).zIndex(2f).statusBarsPadding().then(capa.hoja()).fillMaxWidth(), shape, sombra = 8.dp, velo = { capa.velo }) {
        HojaPorDentro(capa, title, subtitle, content)
    }
}

@Composable
private fun HojaPorDentro(capa: Capa, title: String?, subtitle: String?, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.pointerInput(Unit) { detectTapGestures {} }
            // Con un campo dentro, la hoja sube por encima del teclado.
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).padding(bottom = 24.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(36.dp).then(capa.asa()), contentAlignment = Alignment.Center) {
            Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(Stm.colors.outline))
        }
        if (title != null) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                Text(title, style = StmType.headlineSmall, color = Stm.colors.onSurface)
                if (subtitle != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(subtitle, style = StmType.bodyMedium, color = Stm.colors.onSurfaceVariant)
                }
            }
        }
        CompositionLocalProvider(LocalCierraCapa provides capa::cierra, LocalCapa provides capa) { content() }
    }
}

/** Hoja para elegir una opción; la lista se desplaza si no cabe. */
@Composable
fun BoxScope.SelectorSheet(title: String, options: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    BottomSheet(title, onDismiss = onDismiss) {
        val cierra = LocalCierraCapa.current ?: onDismiss
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
            options.forEach { (label, pick) ->
                ListItem(label, onClick = {
                    pick()
                    cierra()
                })
            }
        }
    }
}

/** Elemento de una hoja o menú: icono de 24 y texto (56 dp). */
@Composable
fun SheetItem(icon: Icono, label: String, color: Color = Stm.colors.onSurface, iconTint: Color = Stm.colors.onSurfaceVariant, onClick: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).tap(onClick = onClick).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        StmIcon(icon, iconTint)
        Spacer(Modifier.width(16.dp))
        Text(label, style = StmType.bodyLarge, color = color)
    }
}

/** «Diálogo» de 312 dp: icono, título centrado, texto, contenido y acciones a la derecha. */
@Composable
fun BoxScope.StmDialog(
    title: String,
    text: String? = null,
    icon: Icono? = null,
    onDismiss: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val capa = recuerdaCapa(onDismiss, Movimiento.rapido())
    Velo(capa)
    val shape = StmShapes.tarjeta
    // Al abrirse, TalkBack lee el título. En su propia ventana ya lee el de la ventana.
    val ventana = LocalView.current.parent is DialogWindowProvider
    // Con el teclado abierto, el diálogo se centra en lo que queda.
    Cristal(TipoCristal.Hoja, Modifier.align(Alignment.Center).zIndex(2f).then(capa.dialogo()).imePadding().width(ANCHO_DIALOGO.dp), shape, sombra = 6.dp, velo = { capa.velo }) {
        DialogoPorDentro(capa, title, text, icon, ventana, actions, content)
    }
}

@Composable
private fun DialogoPorDentro(
    capa: Capa,
    title: String,
    text: String?,
    icon: Icono?,
    ventana: Boolean,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.pointerInput(Unit) { detectTapGestures {} }
            .then(if (ventana) Modifier else Modifier.semantics { paneTitle = title })
            .padding(RELLENO_DIALOGO.dp),
        horizontalAlignment = if (icon != null) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        if (icon != null) {
            StmIcon(icon, Stm.colors.error)
            Spacer(Modifier.height(16.dp))
        }
        Text(title, style = StmType.headlineSmall, color = Stm.colors.onSurface, textAlign = if (icon != null) TextAlign.Center else TextAlign.Start)
        if (text != null) {
            Spacer(Modifier.height(16.dp))
            Text(sinPartir(text), Modifier.fillMaxWidth().semantics { contentDescription = leido(text) }, style = StmType.bodyMedium, color = Stm.colors.onSurfaceVariant)
        }
        CompositionLocalProvider(LocalCierraCapa provides capa::cierra, LocalCapa provides capa) {
            Column(Modifier.fillMaxWidth(), content = content)
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), content = actions)
        }
    }
}

/**
 * Cuánto se ve un aviso que se cierra solo, en ms. Con TalkBack hace falta más para oírlo y llegar a su botón, y el tiempo
 * recomendado del sistema no lo tiene en cuenta: solo sigue el ajuste de «Tiempo para realizar acciones».
 */
@Composable
fun duracionDeAviso(conBoton: Boolean = false): Long {
    val recomendado = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(6_000, containsText = true, containsControls = conBoton) ?: 6_000
    val lector = LocalContext.current.conLector()
    return if (lector) maxOf(recomendado, 30_000) else recomendado
}

/** «Aviso» flotante, en contraste. */
@Composable
fun Snackbar(message: String, action: String? = null, icon: Icono? = null, onAction: (() -> Unit)? = null) {
    val shape = StmShapes.interior
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).shadow(4.dp, shape).clip(shape).background(Stm.colors.inverseSurface)
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            StmIcon(icon, Stm.colors.inverseOnSurface, size = 20.dp)
            Spacer(Modifier.width(10.dp))
        }
        val boton = @Composable { if (action != null) Btn(action, onAction, kind = BtnKind.Text, color = Stm.colors.inversePrimary) }
        // Con la letra grande, el botón baja para no estrechar el texto.
        val debajo = LocalDensity.current.fontScale > LETRA_GRANDE
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(message, style = StmType.bodyMedium, color = Stm.colors.inverseOnSurface)
            if (debajo) boton()
        }
        if (!debajo) boton()
    }
}
