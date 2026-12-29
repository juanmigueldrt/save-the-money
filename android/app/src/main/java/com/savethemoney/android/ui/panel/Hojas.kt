package com.savethemoney.android.ui.panel

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.Dashboard
import com.savethemoney.android.data.DashboardWidget
import com.savethemoney.android.data.WidgetKind
import com.savethemoney.android.data.WidgetSize
import com.savethemoney.android.ui.AvisoDeCampo
import com.savethemoney.android.ui.EnEstaCapa
import com.savethemoney.android.ui.LecturaDelAviso
import com.savethemoney.android.ui.components.AvisoDelCampo
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.BottomSheet
import com.savethemoney.android.ui.components.Calculadora
import com.savethemoney.android.ui.components.Cristal
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.components.LocalMenus
import com.savethemoney.android.ui.components.MenuPuesto
import com.savethemoney.android.ui.components.StmDialog
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.TipoCristal
import com.savethemoney.android.ui.components.campoMal
import com.savethemoney.android.ui.components.conLector
import com.savethemoney.android.ui.components.dentroDeCristal
import com.savethemoney.android.ui.components.menuRetieneElFoco
import com.savethemoney.android.ui.components.recuerdaCampo
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.components.tapSelect
import com.savethemoney.android.ui.components.traeSiFalta
import com.savethemoney.android.ui.components.vuelve
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.leido
import com.savethemoney.android.ui.movimiento.Capas
import com.savethemoney.android.ui.movimiento.LocalCierraCapa
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.funde
import com.savethemoney.android.ui.movimiento.recorre
import com.savethemoney.android.ui.movimiento.recuerdaColor
import com.savethemoney.android.ui.movimiento.recuerdaPaso
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.movimiento.sinMovimiento
import com.savethemoney.android.ui.movimiento.sinToques
import com.savethemoney.android.ui.movimiento.vuelveAlBoton
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.screens.ConEuro
import com.savethemoney.android.ui.screens.ConPorCiento
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** TalkBack lee [texto] cuando cambia. Compose solo avisa del cambio si también es la descripción. */
internal fun Modifier.anuncia(texto: String) = semantics {
    liveRegion = LiveRegionMode.Polite
    contentDescription = texto
}

/** Hoja del rediseño: título, línea de detalle y «Cerrar». Se desplaza si no cabe. TalkBack lee el [detalle] cuando cambia. */
@Composable
fun BoxScope.Hoja(titulo: String, onDismiss: () -> Unit, detalle: String? = null, contenido: @Composable ColumnScope.() -> Unit) =
    BottomSheet(null, tieneCerrar = true, onDismiss = onDismiss) {
        val cierra = LocalCierraCapa.current ?: onDismiss
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics { paneTitle = titulo },
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(titulo, Modifier.seFunde(titulo).semantics { heading() }, style = StmType.encabezado, color = Stm.tokens.texto)
                if (detalle != null) Text(detalle, Modifier.anuncia(leido(detalle)), style = StmType.detalle, color = Stm.tokens.texto2)
            }
            BotonIcono(Iconos.x, stringResource(R.string.panel_cerrar), cierra)
        }
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = contenido,
        )
    }

/**
 * «Más opciones» de una tarjeta: todo lo que se hace arrastrando, sin arrastrar. «Pasar a otro panel» cambia la hoja por dentro y
 * pregunta a cuál de los [destinos]. Si la tarjeta [yaNoEsta], la hoja se cierra.
 */
@Composable
fun BoxScope.HojaTarjeta(
    titulo: String,
    widget: DashboardWidget,
    puesto: Int,
    total: Int,
    destinos: List<Dashboard>,
    yaNoEsta: Boolean,
    ocupado: Boolean,
    onSize: (WidgetSize) -> Unit,
    onMove: (Int) -> Unit,
    onPasar: (Dashboard) -> Unit,
    onQuitar: () -> Unit,
    onDismiss: () -> Unit,
) {
    val vibra = recuerdaVibracion()
    var eligiendo by remember { mutableStateOf(false) }
    Hoja(
        if (eligiendo) stringResource(R.string.panel_pasar_a_otro_panel) else titulo, onDismiss,
        if (eligiendo) null else stringResource(R.string.panel_tarjeta_de, puesto + 1, total),
    ) {
        val cierra = LocalCierraCapa.current ?: onDismiss
        LaunchedEffect(yaNoEsta) { if (yaNoEsta) cierra() }
        // Mientras se cierra no se puede elegir otra vez.
        var elegido by remember { mutableStateOf(false) }
        // La lista de paneles sale donde se acaba de tocar: un doble toque no elige ninguno.
        var listo by remember { mutableStateOf(false) }
        LaunchedEffect(eligiendo) {
            if (eligiendo) delay(DOBLE_TOQUE_MS)
            listo = eligiendo
        }
        CambiaDeAlto(eligiendo) { aDonde ->
            if (aDonde) {
                Column {
                    destinos.forEach { panel ->
                        FilaPanel(
                            panel, abierto = false,
                            Modifier.tap(StmShapes.interior) {
                                // Con otra cosa a medias no se pasaría: la hoja sigue abierta para repetirlo.
                                if (listo && !elegido && !ocupado) {
                                    elegido = true
                                    vibra(Vibra.Seleccion)
                                    onPasar(panel)
                                    cierra()
                                }
                            },
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WidgetSize.entries.forEach { size ->
                            OpcionTamano(size, size == widget.size, Modifier.weight(1f)) {
                                if (size != widget.size) vibra(Vibra.Seleccion)
                                onSize(size)
                            }
                        }
                    }
                    Column {
                        Accion(Iconos.arrowUp, stringResource(R.string.panel_mover_antes), if (puesto > 0) stringResource(R.string.panel_queda_la, puesto) else null, enabled = puesto > 0) { onMove(puesto - 1) }
                        Accion(
                            Iconos.arrowDown, stringResource(R.string.panel_mover_despues), if (puesto < total - 1) stringResource(R.string.panel_queda_la, puesto + 2) else null,
                            enabled = puesto < total - 1,
                        ) { onMove(puesto + 1) }
                        val hayOtro = destinos.isNotEmpty()
                        Accion(Iconos.layoutDashboard, stringResource(R.string.panel_pasar_a_otro_panel), if (hayOtro) null else stringResource(R.string.panel_solo_tienes_un_panel), enabled = hayOtro) { eligiendo = true }
                        Accion(Iconos.trash2, stringResource(R.string.panel_quitar_del_panel), color = Stm.tokens.error, onClick = onQuitar)
                    }
                }
            }
        }
    }
}

private const val DOBLE_TOQUE_MS = 300L

/** Lo de dentro de una hoja se cambia por otra cosa y la hoja va hasta su alto. */
@Composable
private fun CambiaDeAlto(cual: Boolean, contenido: @Composable (Boolean) -> Unit) {
    // Sin movimiento, `AnimatedContent` acaba en el primer fotograma y no se ve el fundido.
    if (sinMovimiento()) return Box(Modifier.seFunde(cual)) { contenido(cual) }
    AnimatedContent(
        cual,
        transitionSpec = { fadeIn(Movimiento.rapido()) togetherWith fadeOut(Movimiento.toque()) using SizeTransform { _, _ -> Movimiento.reacomodo() } },
        label = "hoja",
    ) { contenido(it) }
}

@Composable
private fun OpcionTamano(size: WidgetSize, elegido: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val t = Stm.tokens
    val lee = stringResource(size.leido)
    Column(
        modifier.clip(StmShapes.interior).tapSelect(elegido, Role.RadioButton, onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(StmShapes.interior).background(t.relleno)
                .let { if (elegido) it.border(2.dp, t.texto, StmShapes.interior) else it },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(if (size.columns == 1) 20.dp else 44.dp, if (size.rows == 1) 20.dp else 44.dp)
                    .clip(RoundedCornerShape(5.dp)).background(if (elegido) t.texto else t.bordeControl),
            )
        }
        Text(
            "${size.columns} × ${size.rows}" + if (elegido) " ✓" else "", Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = lee },
            style = if (elegido) StmType.detalleFuerte else StmType.detalle, color = t.texto, textAlign = TextAlign.Center,
        )
    }
}

/** Una acción de una hoja: icono, texto y, a la derecha, un detalle. */
@Composable
internal fun Accion(icono: Icono, texto: String, detalle: String? = null, color: Color = Stm.tokens.texto, enabled: Boolean = true, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f).heightIn(min = Dimens.zonaTactil).tap(enabled = enabled, onClick = onClick).padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    StmIcon(icono, color, size = 20.dp)
    Text(texto, Modifier.weight(1f), style = StmType.cuerpo, color = color)
    if (detalle != null) Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
}

/** «Mis paneles»: abrir otro, cambiarle el nombre, borrarlo o crear uno. Sin [puede], los paneles no han llegado y no se tocan. */
@Composable
fun BoxScope.HojaPaneles(
    paneles: List<Dashboard>,
    abierto: String,
    puede: Boolean,
    onOpen: (Dashboard) -> Unit,
    onRename: (Dashboard) -> Unit,
    onDelete: (Dashboard) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) =
    Hoja(stringResource(R.string.panel_mis_paneles), onDismiss) {
        // Cada fila lleva dentro su botón de opciones, así que su puesto se dice a mano. Con `selectableGroup`, Compose lo
        // calcularía otra vez dentro de cada fila y TalkBack leería «1 de 5» en todas.
        Column(Modifier.semantics { collectionInfo = CollectionInfo(paneles.size, 1) }) {
            paneles.forEachIndexed { i, panel ->
                var menu by remember { mutableStateOf(false) }
                val boton = remember { FocusRequester() }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilaPanel(
                        panel, panel.id == abierto,
                        Modifier.weight(1f).clip(StmShapes.interior).semantics { collectionItemInfo = CollectionItemInfo(i, 1, 0, 1) }
                            .tapSelect(panel.id == abierto, Role.RadioButton) { onOpen(panel) },
                    )
                    Box {
                        BotonIcono(Iconos.ellipsis, stringResource(R.string.panel_mas_opciones_de, panel.name), { menu = true }, Modifier.menuAbierto(menu, boton))
                        Menu(menu, { menu = false }, boton) {
                            OpcionMenu(Iconos.pencil, stringResource(R.string.panel_cambiar_nombre), puede) {
                                menu = false
                                onRename(panel)
                            }
                            val unico = paneles.size == 1
                            OpcionMenu(
                                Iconos.trash2, stringResource(R.string.panel_borrar_panel), puede && !unico, color = Stm.tokens.error,
                                detalle = if (unico) stringResource(R.string.panel_es_el_unico_que_tienes) else null,
                            ) {
                                menu = false
                                onDelete(panel)
                            }
                        }
                    }
                }
            }
        }
        Boton(stringResource(R.string.panel_nuevo_panel), onNew, Modifier.fillMaxWidth(), icono = Iconos.plus)
    }

@Composable
private fun FilaPanel(panel: Dashboard, abierto: Boolean, modifier: Modifier) = Row(
    modifier.heightIn(min = 68.dp).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Miniatura(panel.widgets, 52.dp, activa = abierto)
    Column(Modifier.weight(1f)) {
        Text(panel.name, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
        val cuantas = cuantasTarjetas(panel.visible.size)
        Text(if (abierto) stringResource(R.string.panel_abierto, cuantas) else cuantas, style = StmType.detalle, color = Stm.tokens.texto2)
    }
    if (abierto) StmIcon(Iconos.check, Stm.tokens.texto, size = 24.dp)
}

@Composable
fun cuantasTarjetas(n: Int): String = pluralStringResource(R.plurals.panel_widgets, n, n)

/**
 * «Menú de widget» del diseño: crece desde la esquina del botón que lo abre, y al cerrarse se apaga antes de irse. [boton] es el
 * de [menuAbierto]: con TalkBack o el teclado, la lectura entra en el menú al abrirlo y vuelve al botón al cerrarlo. TalkBack lo
 * anuncia con [titulo].
 */
@Composable
fun Menu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    boton: FocusRequester,
    titulo: String = stringResource(R.string.comun_mas_opciones),
    contenido: @Composable ColumnScope.() -> Unit,
) {
    val context = LocalContext.current
    val modo = LocalInputModeManager.current
    // Sin TalkBack ni teclado no hay foco que mover: se toca.
    val conFoco = { modo.inputMode == InputMode.Keyboard || context.conLector() }
    val tinta = remember { Animatable(0f) }
    val escala = remember { Animatable(MENU_CERRADO) }
    var puesto by remember { mutableStateOf(false) }
    var capasAlAbrir by remember { mutableIntStateOf(0) }
    LaunchedEffect(expanded) {
        if (expanded) {
            if (!puesto) capasAlAbrir = Capas.abiertas
            puesto = true
            launch { escala.recorre(1f, Movimiento.rapido()) }
            tinta.funde(1f, Movimiento.rapido())
        } else {
            val estaba = puesto
            tinta.funde(0f, Movimiento.toque())
            escala.snapTo(MENU_CERRADO)
            puesto = false
            // Ya sin el menú y con la pantalla otra vez legible, la lectura vuelve al botón. Si la opción abrió una hoja o un diálogo,
            // no se le quita el foco: vuelve al botón cuando se cierre, si sigue en pantalla.
            if (estaba && conFoco()) {
                snapshotFlow { Capas.abiertas }.first { vuelveAlBoton(true, capasAlAbrir, it) }
                withFrameNanos {}
                runCatching { boton.requestFocus() }
            }
        }
    }
    if (!expanded && !puesto) return
    val menus = checkNotNull(LocalMenus.current) { "Un menú solo se abre dentro de StmScreen" }
    val sobreCristal = dentroDeCristal()
    // De dónde sale: el sitio de lo que lo contiene, como hacía el Popup.
    var ancla by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Layout({}, Modifier.onPlaced { ancla = it.parentLayoutCoordinates }) { _, _ -> layout(0, 0) {} }
    val actual = rememberUpdatedState(contenido)
    val cierra = rememberUpdatedState(onDismiss)
    val abierto = rememberUpdatedState(expanded)
    val foco = remember { FocusRequester() }
    val nombre = rememberUpdatedState(titulo)
    val puestoAqui = remember {
        MenuPuesto({ ancla }, sobreCristal, { cierra.value() }, { abierto.value }) { encima ->
            CuerpoMenu(tinta::value, escala::value, abierto.value, foco, nombre.value, encima, actual.value)
        }
    }
    DisposableEffect(menus) {
        menus.actual = puestoAqui
        onDispose { if (menus.actual === puestoAqui) menus.actual = null }
    }
    // Con TalkBack o el teclado, el foco entra en el menú (cuando ya está pintado) y no sale hasta cerrarlo.
    LaunchedEffect(expanded) {
        if (expanded && conFoco()) {
            withFrameNanos {}
            runCatching { foco.requestFocus() }
        }
    }
}

private const val MENU_CERRADO = 0.92f

@Composable
private fun CuerpoMenu(
    tinta: () -> Float,
    escala: () -> Float,
    expanded: Boolean,
    foco: FocusRequester,
    titulo: String,
    encima: () -> Boolean,
    contenido: @Composable ColumnScope.() -> Unit,
) =
    Cristal(
        TipoCristal.Hoja,
        Modifier.graphicsLayer {
            alpha = tinta()
            // Así no se recorta la sombra mientras se funde.
            compositingStrategy = CompositingStrategy.ModulateAlpha
            scaleX = escala()
            scaleY = escala()
            // Crece desde el botón: desde arriba si sale debajo, desde abajo si sale encima.
            transformOrigin = TransformOrigin(1f - (24.dp.toPx() / size.width).coerceAtMost(1f), if (encima()) 1f else 0f)
        }.widthIn(min = 248.dp).width(IntrinsicSize.Max),
        StmShapes.tarjeta, sombra = 12.dp,
    ) {
        Column(
            // Ya no es otra ventana: con el título del panel, TalkBack anuncia que se abre.
            Modifier.semantics { paneTitle = titulo }.then(if (expanded) Modifier else Modifier.sinToques()).focusRequester(foco)
                // Con el teclado no se sale del menú: se cierra con Atrás o Escape. Ya cerrándose, deja que el foco vuelva al botón.
                .focusProperties { onExit = { if (menuRetieneElFoco(expanded)) cancelFocusChange() } }.focusGroup()
                .verticalScroll(rememberScrollState()).padding(8.dp),
            content = contenido,
        )
    }

@Composable
fun OpcionMenu(icono: Icono, texto: String, enabled: Boolean = true, color: Color = Stm.tokens.texto, detalle: String? = null, onClick: () -> Unit) {
    // Apagada, solo se atenúa la opción: el [detalle] dice por qué y tiene que leerse.
    val tinta = if (enabled) color else Stm.tokens.texto
    val apagada = Modifier.alpha(if (enabled) 1f else 0.4f)
    DropdownMenuItem(
        {
            Column {
                Text(texto, apagada, style = StmType.cuerpo, color = tinta)
                if (detalle != null) Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
            }
        },
        onClick, Modifier.clip(StmShapes.interior),
        leadingIcon = { StmIcon(icono, tinta, apagada, size = 20.dp) }, enabled = enabled,
    )
}

/** Separa en un menú lo que no va con lo de arriba. */
@Composable
fun SeparadorMenu() = Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Stm.tokens.borde))

/** El botón que tiene su menú abierto se queda oscurecido y con borde. [boton] es el de [Menu]: ahí vuelve la lectura al cerrarlo. */
@Composable
fun Modifier.menuAbierto(abierto: Boolean, boton: FocusRequester): Modifier {
    val conBoton = focusRequester(boton)
    if (!abierto) return conBoton
    val tinta = Stm.tokens.texto
    return conBoton.border(2.dp, tinta, StmShapes.completo).drawWithContent {
        drawContent()
        drawCircle(tinta, alpha = 0.12f)
    }
}

/** «Añadir widget»: solo las tarjetas que esta versión sabe pintar. */
@Composable
fun BoxScope.HojaAnadir(puestas: Set<WidgetKind>, onAdd: (WidgetKind) -> Unit, onDismiss: () -> Unit) =
    Hoja(stringResource(R.string.panel_anadir_widget), onDismiss, stringResource(R.string.panel_puedes_poner_el_mismo_dos_veces)) {
        val t = Stm.tokens
        val cierra = LocalCierraCapa.current ?: onDismiss
        // Un segundo toque mientras se cierra pondría otra.
        var puesta by remember { mutableStateOf(false) }
        val pone = { kind: WidgetKind ->
            if (!puesta) {
                puesta = true
                onAdd(kind)
                cierra()
            }
        }
        var busca by rememberSaveable { mutableStateOf("") }
        val buscar = stringResource(R.string.comun_buscar)
        Row(
            Modifier.fillMaxWidth().heightIn(min = Dimens.zonaTactil).clip(StmShapes.completo).background(t.relleno).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            StmIcon(Iconos.search, t.texto2, size = 20.dp)
            Box(Modifier.weight(1f)) {
                if (busca.isEmpty()) Text(buscar, Modifier.clearAndSetSemantics {}, style = StmType.cuerpo, color = t.texto2)
                BasicTextField(
                    busca, { busca = it }, Modifier.fillMaxWidth().semantics { contentDescription = buscar }, singleLine = true,
                    textStyle = StmType.cuerpo.copy(color = t.texto), cursorBrush = SolidColor(t.texto),
                )
            }
        }
        val fichas = WidgetKind.entries.map { Triple(it, stringResource(it.ficha.titulo), stringResource(it.ficha.detalle)) }
            .filter { (_, titulo, detalle) -> busca.isBlank() || "$titulo $detalle".contains(busca.trim(), ignoreCase = true) }
        Column {
            fichas.forEach { (kind, titulo, detalle) ->
                val ya = kind in puestas
                val grande = LocalDensity.current.fontScale > LETRA_GRANDE
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconoGrande(kind.ficha.icono)
                    Row(
                        Modifier.weight(1f).semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(titulo, style = StmType.cuerpoFuerte, color = t.texto)
                            Text(detalle, style = StmType.detalle, color = t.texto2)
                            if (ya && grande) Text(stringResource(R.string.panel_ya_esta), style = StmType.detalle, color = t.texto2)
                        }
                        if (ya && !grande) Text(stringResource(R.string.panel_ya_esta), style = StmType.detalle, color = t.texto2)
                    }
                    BotonIcono(Iconos.plus, stringResource(R.string.panel_anadir_la, titulo), { pone(kind) }, tipo = if (ya) TipoBoton.Secundario else TipoBoton.Primario)
                }
            }
            if (fichas.isEmpty()) Text(stringResource(R.string.panel_ninguna_se_llama_asi), Modifier.padding(vertical = 12.dp), style = StmType.cuerpo, color = t.texto2)
        }
    }

/** «Cambiar nombre». El [error] es el del servidor; el de la longitud sale mientras se escribe. */
@Composable
fun BoxScope.DialogoNombre(inicial: String, ocupado: Boolean, error: String?, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var nombre by rememberSaveable { mutableStateOf(inicial) }
    val cambios = recuerdaCambios(nombre, ocupado = ocupado, cierra = onDismiss)
    val fallo = Dashboard.nameIssue(nombre)
    val guarda: () -> Unit = { if (fallo == null && !ocupado) onSave(nombre) }
    StmDialog(
        stringResource(R.string.panel_cambiar_nombre), stringResource(R.string.panel_solo_lo_ves_tu), onDismiss = onDismiss,
        actions = {
            Boton(stringResource(R.string.comun_cancelar), LocalCierraCapa.current ?: onDismiss, Modifier.weight(1f), TipoBoton.Secundario)
            Boton(stringResource(R.string.comun_guardar), guarda, Modifier.weight(1f), enabled = fallo == null && !ocupado)
        },
    ) {
        cambios.EnEstaCapa()
        CampoNombre(stringResource(R.string.panel_nombre_del_panel), nombre, { nombre = it }, null, error ?: fallo, Modifier.padding(top = 12.dp), foco = true, onDone = guarda)
    }
}

/** «Borrar panel»: siempre pregunta. Si falla sigue abierto, dice por qué y deja reintentar. */
@Composable
fun BoxScope.DialogoBorrar(panel: Dashboard, ocupado: Boolean, error: String?, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val t = Stm.tokens
    val cuantas = panel.visible.size
    StmDialog(
        stringResource(R.string.panel_borrar_este, panel.name),
        if (cuantas == 0) stringResource(R.string.panel_borrar_aviso_vacio) else pluralStringResource(R.plurals.panel_borrar_aviso, cuantas, cuantas),
        onDismiss = onDismiss,
        actions = {
            val cancelar = @Composable { m: Modifier -> Boton(stringResource(R.string.comun_cancelar), onDismiss, m, TipoBoton.Secundario) }
            val borrar = @Composable { m: Modifier ->
                Boton(stringResource(if (error == null) R.string.comun_borrar else R.string.comun_reintentar), onDelete, m, TipoBoton.Destructivo, enabled = !ocupado)
            }
            if (LocalDensity.current.fontScale > LETRA_GRANDE) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cancelar(Modifier.fillMaxWidth())
                    borrar(Modifier.fillMaxWidth())
                }
            } else {
                cancelar(Modifier.weight(1f))
                borrar(Modifier.weight(1f))
            }
        },
    ) {
        if (error != null) {
            Row(
                Modifier.padding(top = 12.dp).fillMaxWidth().clip(StmShapes.interior).background(t.errorSuave).padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                StmIcon(Iconos.circleAlert, t.error, size = 20.dp)
                val motivo = if (error == AppError.Network.message) stringResource(R.string.panel_revisa_la_conexion) else error
                Text(stringResource(R.string.panel_no_se_ha_borrado, motivo), Modifier.weight(1f), style = StmType.detalleFuerte, color = t.error)
            }
        }
    }
}

/**
 * Un campo con su etiqueta encima y la ayuda o el error debajo: un nombre, una nota de varias [lineas], un importe (con [dinero]) o un tipo de interés (con [porcentaje]).
 */
@Composable
fun CampoNombre(
    etiqueta: String,
    valor: String,
    onValueChange: (String) -> Unit,
    ayuda: String?,
    error: String?,
    modifier: Modifier = Modifier,
    foco: Boolean = false,
    icono: Icono? = null,
    lineas: Int = 1,
    dinero: Boolean = false,
    porcentaje: Boolean = false,
    /** Un número con decimales, sin nada detrás. */
    numero: Boolean = false,
    clave: Boolean = false,
    /** Con [dinero], también las teclas que el teclado numérico no trae: hacen cuentas y ponen el menos. */
    cuentas: Boolean = false,
    /** Sale en el sitio de la [ayuda], y se quita si hay [error]. */
    aviso: AvisoDeCampo? = null,
    onDone: () -> Unit = {},
) {
    val t = Stm.tokens
    val avisa = aviso.takeIf { error == null }
    var enfocado by remember { mutableStateOf(false) }
    val escrito = recuerdaCampo(valor)
    val pide = remember { FocusRequester() }
    if (foco) LaunchedEffect(Unit) { pide.requestFocus() }
    val borde by recuerdaColor(if (error != null) t.error else if (enfocado) t.foco else t.bordeControl)
    val vuelve = volverAlCampo(pide)
    LeeAlDejarDeEscribir(valor, avisa)
    Column(modifier.traeSiFalta(error != null, pide).seVeEntero(enfocado && avisa != null)) {
        Text(etiqueta, Modifier.padding(bottom = 6.dp).clearAndSetSemantics {}, style = StmType.detalleFuerte, color = t.texto)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(StmShapes.interior).background(t.superficie)
                .border(if (enfocado || error != null) 2.dp else 1.dp, borde, StmShapes.interior).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icono != null) StmIcon(icono, t.texto, size = 20.dp)
            BasicTextField(
                escrito.campo, { escrito.escribe(it)?.let(onValueChange) },
                Modifier.weight(1f).focusRequester(pide).onFocusChanged { enfocado = it.isFocused }.semantics {
                    contentDescription = etiqueta
                    campoMal(error)
                },
                // Un importe, un porcentaje o un número se escriben en Outfit, en un solo peso (ORC-530).
                singleLine = lineas == 1, maxLines = lineas, textStyle = (if (dinero || porcentaje || numero) StmType.cuerpo.numeros else StmType.cuerpo).copy(color = t.texto), cursorBrush = SolidColor(t.texto),
                // En una nota, la tecla de acción cambia de línea.
                keyboardOptions = if (clave) {
                    KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
                } else if (dinero || porcentaje || numero) {
                    KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done)
                } else {
                    KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = if (lineas == 1) ImeAction.Done else ImeAction.Default)
                },
                visualTransformation = if (clave) PasswordVisualTransformation() else if (dinero) ConEuro else if (porcentaje) ConPorCiento else VisualTransformation.None,
                keyboardActions = KeyboardActions(onDone = { onDone() }),
            )
            val falta = recuerdaPaso(error != null, soloTinta = true)
            if (error != null || falta.value > 0f) StmIcon(Iconos.circleAlert, t.error, Modifier.graphicsLayer { alpha = falta.value }, size = 20.dp)
        }
        val debajo = Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }
        SeAbre(error) { Text(it, debajo, style = StmType.detalle, color = t.error) }
        SeAbre(avisa) {
            AvisoDelCampo(it) {
                onValueChange(it.pone)
                vuelve()
            }
        }
        SeAbre(ayuda.takeIf { error == null && avisa == null }) { Text(it, debajo, style = StmType.detalle, color = t.texto2) }
        if (cuentas) Calculadora(valor, onValueChange, enfocado)
    }
}

/** Devuelve el foco al campo después de tocar algo suyo. Con TalkBack hay que soltarlo antes; sin él, no: se cerraría el teclado. */
@Composable
private fun volverAlCampo(pide: FocusRequester): () -> Unit {
    val scope = rememberCoroutineScope()
    val contexto = LocalContext.current
    val foco = LocalFocusManager.current
    return { if (contexto.conLector()) scope.launch { pide.vuelve(foco) } else pide.requestFocus() }
}

/** TalkBack lee [aviso] una vez, un segundo después de la última cifra. */
@Composable
private fun LeeAlDejarDeEscribir(escrito: String, aviso: AvisoDeCampo?) {
    val vista = LocalView.current
    val lectura = remember { LecturaDelAviso(aviso?.leido) }
    LaunchedEffect(escrito, aviso?.leido) {
        // Una región viva leería el aviso con cada cifra.
        @Suppress("DEPRECATION")
        lectura.mira(aviso?.leido) { vista.announceForAccessibility(it) }
    }
}

/** Con [activo], la pantalla sube lo justo para que se vea todo, también mientras crece o sale el teclado. */
@Composable
private fun Modifier.seVeEntero(activo: Boolean): Modifier {
    val sitio = remember { BringIntoViewRequester() }
    var alto by remember { mutableIntStateOf(0) }
    val teclado = WindowInsets.ime
    val densidad = LocalDensity.current
    if (activo) {
        LaunchedEffect(teclado, densidad) {
            snapshotFlow { alto to teclado.getBottom(densidad) }.collectLatest {
                // Lo de alrededor se coloca en este fotograma.
                withFrameNanos {}
                sitio.bringIntoView()
            }
        }
    }
    return onSizeChanged { alto = it.height }.bringIntoViewRequester(sitio)
}
