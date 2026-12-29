package com.savethemoney.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.Dashboard
import com.savethemoney.android.data.DashboardWidget
import com.savethemoney.android.data.WidgetKind
import com.savethemoney.android.ui.DashboardModel
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.Vista
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Cristal
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.TipoCristal
import com.savethemoney.android.ui.components.TituloSinPartir
import com.savethemoney.android.ui.components.duracionDeAviso
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Guardado
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.SeAbreSi
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.panel.DialogoBorrar
import com.savethemoney.android.ui.panel.DialogoNombre
import com.savethemoney.android.ui.panel.Entorno
import com.savethemoney.android.ui.panel.HojaAnadir
import com.savethemoney.android.ui.panel.HojaPaneles
import com.savethemoney.android.ui.panel.HojaTarjeta
import com.savethemoney.android.ui.panel.LocalEsqueletoYa
import com.savethemoney.android.ui.panel.Mandos
import com.savethemoney.android.ui.panel.Marco
import com.savethemoney.android.ui.panel.Menu
import com.savethemoney.android.ui.panel.MiniaturaVacia
import com.savethemoney.android.ui.panel.OpcionMenu
import com.savethemoney.android.ui.panel.RejillaPanel
import com.savethemoney.android.ui.panel.SeparadorMenu
import com.savethemoney.android.ui.panel.Tarjeta
import com.savethemoney.android.ui.panel.Tono
import com.savethemoney.android.ui.panel.cara
import com.savethemoney.android.ui.panel.cargando
import com.savethemoney.android.ui.panel.esqueletoVisible
import com.savethemoney.android.ui.panel.ficha
import com.savethemoney.android.ui.panel.menuAbierto
import com.savethemoney.android.ui.panel.repartoDeTonos
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** Lo que hay abierto encima del panel. */
private sealed interface Capa {
    data object Paneles : Capa
    data object Anadir : Capa
    data class Tarjeta(val id: String) : Capa
    data class Nombre(val panel: Dashboard) : Capa
    data class Borrar(val panel: Dashboard) : Capa
}

/** Lo que hace falta debajo de la última tarjeta para que también se vea encima de su hoja. */
private val HUECO_DE_HOJA = 360.dp

/** Se ha visto el panel cargando: al llegar los datos, las tarjetas se funden con ellos. */
private var cargaba = false

/** 04 Inicio: el panel de tarjetas de cada persona, para verlo y para editarlo. */
@Composable
fun Pantalla04(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val panel = finance.dashboards
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val ajuste = remember(scroll) { SinEmpujar(scroll) }
    val action = rememberAction()
    val recarga = rememberAction()
    var capa by remember { mutableStateOf<Capa?>(null) }
    var arrastrando by remember { mutableStateOf(false) }
    val resources = LocalResources.current
    val vibra = recuerdaVibracion()
    val llega = remember { cargaba }
    SideEffect { cargaba = false }

    // Dónde queda la rejilla dentro de lo que se desplaza.
    var contenido by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var rejilla by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val abierta = (capa as? Capa.Tarjeta)?.id

    // La última que se ha añadido y dónde estaba el panel: al deshacerla se vuelve ahí.
    var anadida by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val deshace: () -> Unit = {
        vibra(Vibra.Leve)
        panel.undo()
        anadida?.let { (id, donde) ->
            if (panel.current.visible.none { it.id == id }) {
                anadida = null
                scope.launch { scroll.animateScrollTo(donde, Movimiento.reacomodo()) }
            }
        }
    }
    val margen = with(LocalDensity.current) { 8.dp.toPx() }
    val huecoAlCerrar by animateDpAsState(if (abierta != null) HUECO_DE_HOJA else 0.dp, Movimiento.reacomodo(), label = "hueco")

    // Algo que ha salido bien y hay que decir.
    var hecho by remember { mutableStateOf<String?>(null) }
    val listo: () -> Unit = {
        capa = null
        scope.launch { panel.finishEditing() }
    }
    BackHandler(enabled = panel.isEditing, onBack = listo)
    // La edición también acaba sola, al pasar la app a segundo plano: sus hojas ya no valen.
    LaunchedEffect(panel.isEditing) {
        if (!panel.isEditing && (capa is Capa.Anadir || capa is Capa.Tarjeta)) capa = null
    }
    BackHandler(enabled = capa != null) { capa = null }
    // Presupuesto comparte el periodo que se mira: aquí vale el actual.
    // Y vuelve a leerse cuando cambian los movimientos, que la recarga de después de apuntar no lo trae.
    LaunchedEffect(finance.recent) {
        if (!finance.budgets.isCurrentPeriod) finance.budgets.showCurrent() else if (finance.budgets.isLoaded) finance.budgets.load()
    }
    // Comparar necesita más movimientos que el resto: solo se piden si su tarjeta está puesta.
    val compara = panel.current.visible.any { it.known == WidgetKind.Compare }
    LaunchedEffect(compara, finance.recent, finance.loadedAt, finance.categories) { if (compara) finance.loadComparison() }
    val pasada = panel.moved?.let { m ->
        val destino = panel.all.firstOrNull { it.id == m.targetId } ?: return@let null
        m.widget.known?.let { stringResource(R.string.panel_esta_ahora_en, stringResource(it.ficha.titulo), destino.name) }
    }
    // «Deshacer» es de este aviso: al salir de la pantalla ya no se ofrece.
    DisposableEffect(panel) { onDispose { panel.forgetMove() } }
    val fallo = action.error ?: panel.notice
    val aviso = fallo ?: pasada ?: hecho
    val enDialogo = capa is Capa.Nombre || capa is Capa.Borrar
    val conDeshacer = fallo == null && pasada != null
    val duracion = duracionDeAviso(conBoton = conDeshacer)
    LaunchedEffect(aviso, panel.moved?.widget?.id, enDialogo) {
        // El error de un diálogo se queda en él hasta que se cierre o se repita.
        if (aviso != null && !enDialogo) {
            delay(duracion)
            action.error = null
            panel.notice = null
            hecho = null
            // Tras un error, «Deshacer» vuelve a salir: se puede intentar otra vez. También si el tiempo se acaba deshaciendo.
            if (conDeshacer && !action.busy) panel.forgetMove()
        }
    }
    StmScreen(
        scrollState = scroll,
        alMedir = ajuste::aplica,
        topBar = {
            Box(Modifier.seFunde(panel.isEditing, Movimiento.normal())) {
                if (panel.isEditing) CabeceraEdicion(panel.current.name, listo) else CabeceraPanel(panel, { capa = Capa.Paneles }) { capa = Capa.Nombre(panel.current) }
            }
        },
        destino = Destino(Tab.Panel, nav),
        acciones = if (panel.isEditing) {
            { BarraEdicion(panel, deshace) { capa = Capa.Anadir } }
        } else null,
        // El error al cambiar el nombre o al borrar sale en su diálogo.
        snackbar = aviso?.takeIf { !enDialogo }?.let {
            {
                Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    if (conDeshacer) {
                        Snackbar(it, stringResource(R.string.comun_deshacer), Iconos.circleCheck) {
                            action.run {
                                panel.undoMove()
                                vibra(Vibra.Leve)
                            }
                        }
                    } else {
                        Snackbar(it, icon = Iconos.circleCheck.takeIf { _ -> it == hecho })
                    }
                }
            }
        },
        overlay = capa?.let { abierta ->
            {
                CapaPanel(abierta, panel, action.busy, action.error, nav, {
                    // Un error de antes no es de lo que se abre ahora. La hoja de una tarjeta, al cerrarse, no se lleva el de pasarla a otro panel.
                    if (it != null || capa !is Capa.Tarjeta) action.error = null
                    capa = it
                }, { borrado, eraElAbierto ->
                    if (eraElAbierto) scope.launch { scroll.scrollTo(0) }
                    hecho = if (eraElAbierto) resources.getString(R.string.panel_borrado_ahora_ves, borrado, panel.current.name) else resources.getString(R.string.panel_borrado, borrado)
                }, {
                    // La nueva va al final: se baja a verla.
                    anadida = panel.current.visible.lastOrNull()?.let { it.id to scroll.value }
                    scope.launch {
                        repeat(2) { withFrameNanos {} }
                        scroll.animateScrollTo(scroll.maxValue, Movimiento.reacomodo())
                    }
                }, { scope.launch { scroll.scrollTo(0) } }) { action.run(it) }
            }
        },
    ) {
        Column(Modifier.onGloballyPositioned { contenido = it }) {
            Column(Modifier.sinEmpujar(ajuste)) {
                SeAbreSi(panel.isEditing) {
                    val texto = stringResource(if (arrastrando) R.string.panel_suelta_la_tarjeta_en_el_hueco else R.string.panel_manten_pulsada_una_tarjeta)
                    Ayuda(texto, Modifier.padding(bottom = Dimens.separacion).seFunde(texto))
                }
                Avisos(finance, panel, recarga.busy, { recarga.run { finance.load() } }) { recarga.run { panel.retry() } }
            }
            val vacio = panel.current.visible.isEmpty() && !panel.isEditing
            Box(Modifier.onGloballyPositioned { rejilla = it }.seFunde(if (vacio) null else panel.current.id, Movimiento.normal())) {
                if (vacio) {
                    PanelVacio(panel.canEdit, {
                        panel.startEditing()
                        capa = Capa.Anadir
                    }) {
                        panel.startEditing()
                        panel.fill(DashboardModel.starterWidgets())
                    }
                } else {
                    val entorno = Entorno(finance, nav, panel.status == DashboardModel.Status.Loading) { recarga.run { finance.load() } }
                    key(panel.current.id) {
                        Rejilla(panel, scroll, entorno, llega, { arrastrando = it }, abierta, { alto ->
                            // Con la hoja puesta, el panel se mueve para que la tarjeta se vea encima.
                            val desde = contenido?.takeIf { it.isAttached }
                            val hasta = rejilla?.takeIf { it.isAttached }
                            if (desde != null && hasta != null) {
                                scroll.animateScrollTo((desde.localPositionOf(hasta, Offset.Zero).y + alto - margen).roundToInt().coerceAtLeast(0), Movimiento.reacomodo())
                            }
                        }) { capa = Capa.Tarjeta(it) }
                    }
                }
            }
            // Al cerrar la hoja se va poco a poco: el panel no da un salto.
            Spacer(Modifier.height(if (abierta != null) HUECO_DE_HOJA else huecoAlCerrar.coerceAtLeast(0.dp)))
        }
    }
}

/**
 * Lo de arriba del panel puede crecer o encoger: si se ha bajado, el desplazamiento lo compensa y lo que se está mirando no se mueve.
 * [mide] lo apunta y [aplica] lo hace con todo medido: antes, el desplazamiento no sabe aún hasta dónde puede llegar.
 */
private class SinEmpujar(private val scroll: ScrollState) {
    private var alto = -1
    private var destino: Int? = null

    fun mide(nuevo: Int) {
        val cambio = if (alto < 0) 0 else nuevo - alto
        alto = nuevo
        // Sin apuntarse a los cambios del desplazamiento: no hay que volver a medir cada vez que se mueve.
        if (cambio != 0) Snapshot.withoutReadObservation { if (scroll.value > 0) destino = (destino ?: scroll.value) + cambio }
    }

    fun aplica() {
        val a = destino ?: return
        destino = null
        // Al medir puede haberse recortado ya: se va al sitio, no se suma.
        Snapshot.withoutReadObservation { scroll.dispatchRawDelta((a - scroll.value).toFloat()) }
    }
}

private fun Modifier.sinEmpujar(ajuste: SinEmpujar): Modifier = layout { medible, limites ->
    val pieza = medible.measure(limites)
    ajuste.mide(pieza.height)
    layout(pieza.width, pieza.height) {
        // Si el alto total no ha cambiado, la pantalla no se ha vuelto a medir y sigue pendiente.
        ajuste.aplica()
        pieza.place(0, 0)
    }
}

@Composable
private fun Rejilla(
    panel: DashboardModel,
    scroll: ScrollState,
    entorno: Entorno,
    llega: Boolean,
    onDragging: (Boolean) -> Unit,
    abierta: String?,
    alCambiar: suspend (Float) -> Unit,
    onMenu: (String) -> Unit,
) = RejillaPanel(panel.current.visible, scroll, if (panel.isEditing) panel::move else null, onDragging, abierta, alCambiar) { widget, grande, arrastrada, modifier ->
    val kind = widget.known ?: return@RejillaPanel
    val ficha = kind.ficha
    val visibles = panel.current.visible
    // La que se quita ya no está entre las visibles: se apaga como estaba.
    val ultimo = remember { arrayOfNulls<Marco>(1) }
    val marco = ultimo[0].takeIf { visibles.none { it.id == widget.id } } ?: marco(widget, visibles, grande)
    ultimo[0] = marco
    val cara = kind.cara(marco, entorno)
    Tarjeta(
        cara, marco, modifier,
        mandos = if (panel.isEditing) Mandos(stringResource(ficha.titulo)) { onMenu(widget.id) } else null,
        arrastrando = arrastrada,
        llega = llega,
        onOpen = { cara.abre?.let(entorno.nav::go) ?: ficha.abrir(entorno.nav) },
    )
}

/** El sitio de una tarjeta entre las [visibles] de su panel. */
private fun marco(widget: DashboardWidget, visibles: List<DashboardWidget>, grande: Boolean): Marco {
    val tonos = repartoDeTonos(visibles.mapNotNull { it.known?.ficha?.tono })
    return Marco(widget.size, tonos.getOrElse(visibles.indexOfFirst { it.id == widget.id }) { Tono.Normal }, grande)
}

/**
 * Inicio al abrir la app, antes de tener los datos: la misma pantalla con sus tarjetas en «Cargando». Hasta que llegan los
 * paneles de [finance] se ve la forma del de partida.
 */
@Composable
fun PanelAbriendo(finance: FinanceModel?) {
    val partida = remember { DashboardModel.starterWidgets() }
    val panel = finance?.dashboards?.takeIf { it.status != DashboardModel.Status.Loading }?.current
    val widgets = panel?.visible ?: partida
    val scroll = rememberScrollState()
    // Se espera una vez por todas: si al llegar los paneles cambian las tarjetas, las barras no vuelven a apagarse.
    val visible = esqueletoVisible()
    SideEffect { cargaba = true }
    StmScreen(
        scrollState = scroll,
        topBar = {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Dimens.margenPantalla),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (panel != null) {
                        TituloSinPartir(panel.name, StmType.titulo, Stm.tokens.texto, maxLines = 2)
                    } else if (visible) {
                        Box(Modifier.size(120.dp, 28.dp).clip(StmShapes.grafico).background(Stm.tokens.rellenoFuerte))
                    }
                }
                BotonIcono(Iconos.ellipsis, "", {}, tipo = TipoBoton.Tarjeta)
            }
        },
        // La barra se ve, pero aún no lleva a ningún sitio.
        destino = Destino(Tab.Panel, remember { Nav(Route.Inicio) }),
    ) {
        CompositionLocalProvider(LocalEsqueletoYa provides visible) {
            // Al llegar los paneles, las suyas ocupan el sitio de las de partida sin apagarse.
            key(panel == null) {
                RejillaPanel(widgets, scroll, null) { widget, grande, _, modifier ->
                    val kind = widget.known ?: return@RejillaPanel
                    val marco = marco(widget, widgets, grande)
                    Tarjeta(kind.cargando(marco), marco, modifier)
                }
            }
        }
    }
}

@Composable
private fun CabeceraPanel(panel: DashboardModel, onPaneles: () -> Unit, onNombre: () -> Unit) {
    val session = LocalSession.current
    var menu by remember { mutableStateOf(false) }
    val boton = remember { FocusRequester() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Dimens.margenPantalla),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.heightIn(min = Dimens.zonaTactil).tap(StmShapes.interior, onClick = onPaneles),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                TituloSinPartir(
                    panel.current.name, StmType.titulo, Stm.tokens.texto,
                    // La flecha acompaña al nombre si el del otro panel es más largo o más corto.
                    Modifier.weight(1f, fill = false).animateContentSize(Movimiento.normal()), Modifier.seFunde(panel.current.id, Movimiento.normal()).semantics { heading() }, maxLines = 2,
                )
                StmIcon(Iconos.chevronDown, Stm.tokens.texto, size = 24.dp, contentDescription = stringResource(R.string.panel_elegir_panel))
            }
        }
        Box {
            BotonIcono(Iconos.ellipsis, stringResource(R.string.panel_mas_opciones_de, panel.current.name), { menu = true }, Modifier.menuAbierto(menu, boton), TipoBoton.Tarjeta)
            Menu(menu, { menu = false }, boton) {
                OpcionMenu(Iconos.layoutGrid, stringResource(R.string.panel_editar_panel), panel.canEdit) {
                    menu = false
                    panel.startEditing()
                }
                OpcionMenu(Iconos.pencil, stringResource(R.string.panel_cambiar_nombre), panel.canEdit) {
                    menu = false
                    onNombre()
                }
                // Aparte: cambia toda la app, no solo este panel.
                SeparadorMenu()
                OpcionMenu(
                    if (Vista.incognito) Iconos.eye else Iconos.eyeOff,
                    stringResource(if (Vista.incognito) R.string.comun_mostrar_importes else R.string.comun_ocultar_importes),
                ) {
                    menu = false
                    session.setIncognito(!Vista.incognito)
                }
            }
        }
    }
}

@Composable
private fun CabeceraEdicion(nombre: String, onListo: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Dimens.margenPantalla),
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        TituloSinPartir(stringResource(R.string.panel_editar_panel), StmType.encabezado, Stm.tokens.texto, texto = Modifier.semantics { heading() })
        Text(nombre, style = StmType.detalle, color = Stm.tokens.texto2)
    }
    Boton(stringResource(R.string.panel_listo), onListo, tipo = TipoBoton.Contraste)
}

@Composable
private fun BarraEdicion(panel: DashboardModel, onDeshacer: () -> Unit, onAnadir: () -> Unit) {
    // Las tarjetas pasan por debajo, esmeriladas; el cristal no deja que les lleguen los toques.
    Cristal(TipoCristal.Fondo, Modifier.fillMaxWidth()) {
        Row(
            Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Boton(stringResource(R.string.panel_anadir_widget), onAnadir, Modifier.weight(1f), icono = Iconos.plus)
            BotonIcono(Iconos.undo2, stringResource(R.string.comun_deshacer), onDeshacer, tipo = TipoBoton.Tarjeta, enabled = panel.canUndo)
        }
    }
}

@Composable
private fun Ayuda(texto: String, modifier: Modifier) = Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    StmIcon(Iconos.info, Stm.tokens.texto2, size = 18.dp)
    // Dos líneas siempre: si cambia de alto al arrastrar, salta toda la rejilla.
    Text(texto, Modifier.weight(1f), style = StmType.detalle, color = Stm.tokens.texto2, minLines = 2)
}

/** Lo que hay que saber antes de mirar las cifras: que son viejas, que algo no está guardado o que están ocultas. Al editar, nada. */
@Composable
private fun Avisos(finance: FinanceModel, panel: DashboardModel, ocupado: Boolean, onRecargar: () -> Unit, onGuardar: () -> Unit) {
    val reintentar = stringResource(R.string.comun_reintentar)
    val fallo = finance.error
    val viendo = !panel.isEditing
    val hueco = Modifier.padding(bottom = Dimens.separacion)
    AvisoDatosViejos(finance, fallo.takeIf { viendo }, ocupado, hueco, onRecargar)
    // Sin datos, cada tarjeta ya dice que no llegan y deja reintentar.
    val fallaPanel = panel.error.takeIf { viendo && fallo == null && panel.status == DashboardModel.Status.Failed }
    SeAbre(fallaPanel) { Aviso(Iconos.circleAlert, stringResource(R.string.panel_no_llegan_tus_paneles, it), reintentar, hueco, !ocupado, onClick = onRecargar) }
    SeAbre(panel.unsaved?.reason?.message.takeIf { viendo }) { Aviso(Iconos.circleAlert, stringResource(R.string.panel_sin_guardar, it), reintentar, hueco, !ocupado, onClick = onGuardar) }
    SeAbreSi(viendo && Vista.incognito) {
        Aviso(Iconos.eyeOff, stringResource(R.string.panel_importes_ocultos), stringResource(R.string.panel_mostrar), hueco, borde = false) { Vista.setIncognito(false) }
    }
}

/** La última recarga falló, con [fallo], y lo que se ve es de antes. Si nunca hubo datos no sale. Se cierra al volver la conexión. */
@Composable
internal fun AvisoDatosViejos(finance: FinanceModel, fallo: String?, ocupado: Boolean, modifier: Modifier = Modifier, onRecargar: () -> Unit) {
    val viejos = finance.loadedAt?.let { cuando -> fallo?.let { it to cuando } }
    SeAbre(viejos) { (porQue, cuando) ->
        val sinRed = porQue == AppError.Network.message
        Aviso(
            if (sinRed) Iconos.wifiOff else Iconos.circleAlert,
            if (sinRed) stringResource(R.string.panel_sin_conexion_datos_de, momento(cuando)) else "$porQue ${stringResource(R.string.panel_datos_de, momento(cuando))}",
            stringResource(R.string.comun_reintentar), modifier, !ocupado, onClick = onRecargar,
        )
    }
}

/** «hoy a las 14:05» o «el 3 nov a las 14:05». */
@Composable
private fun momento(t: LocalDateTime): String {
    val hora = "%02d:%02d".format(t.hour, t.minute)
    return if (t.toLocalDate() == LocalDate.now()) stringResource(R.string.panel_hoy_a_las, hora) else stringResource(R.string.panel_el_dia_a_las, Fechas.corto(t.toLocalDate()), hora)
}

@Composable
private fun Aviso(icono: Icono, texto: String, accion: String, modifier: Modifier = Modifier, enabled: Boolean = true, borde: Boolean = true, onClick: () -> Unit) {
    val t = Stm.tokens
    Row(
        modifier.fillMaxWidth().heightIn(min = Dimens.zonaTactil).clip(StmShapes.interior).background(t.superficie)
            .let { if (borde) it.border(1.dp, t.bordeControl, StmShapes.interior) else it }.padding(start = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        StmIcon(icono, t.texto, size = 20.dp)
        Text(texto, Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = StmType.detalleFuerte, color = t.texto)
        Boton(accion, onClick, tipo = TipoBoton.Texto, enabled = enabled)
    }
}

@Composable
private fun PanelVacio(puede: Boolean, onAnadir: () -> Unit, onPlantilla: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(StmShapes.tarjeta).background(Stm.tokens.superficie).padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    MiniaturaVacia()
    Text(stringResource(R.string.panel_este_panel_esta_vacio), Modifier.semantics { heading() }, style = StmType.encabezado, color = Stm.tokens.texto, textAlign = TextAlign.Center)
    Text(stringResource(R.string.panel_anade_lo_que_quieras_ver), style = StmType.cuerpo, color = Stm.tokens.texto2, textAlign = TextAlign.Center)
    Spacer(Modifier.height(4.dp))
    Boton(stringResource(R.string.panel_anadir_widget), onAnadir, Modifier.fillMaxWidth(), icono = Iconos.plus, enabled = puede)
    Boton(stringResource(R.string.panel_usar_una_plantilla), onPlantilla, Modifier.fillMaxWidth(), TipoBoton.Texto, enabled = puede)
}

@Composable
private fun BoxScope.CapaPanel(
    capa: Capa,
    panel: DashboardModel,
    ocupado: Boolean,
    error: String?,
    nav: Nav,
    abre: (Capa?) -> Unit,
    onBorrado: (nombre: String, eraElAbierto: Boolean) -> Unit,
    onAnadida: () -> Unit,
    arriba: () -> Unit,
    hace: (suspend () -> Unit) -> Unit,
) {
    val cierra = { abre(null) }
    val visibles = panel.current.visible
    when (capa) {
        Capa.Paneles -> HojaPaneles(
            panel.all, panel.current.id, panel.canEdit,
            onOpen = {
                if (it.id != panel.current.id) arriba()
                panel.open(it.id)
                cierra()
            },
            onRename = { abre(Capa.Nombre(it)) },
            onDelete = { abre(Capa.Borrar(it)) },
            onNew = {
                cierra()
                nav.go(Route.NuevoPanel)
            },
            onDismiss = cierra,
        )
        Capa.Anadir -> {
            val lleno = Dashboard.TOO_MANY_WIDGETS
            HojaAnadir(
                visibles.mapNotNull { it.known }.toSet(),
                onAdd = { kind ->
                    if (panel.add(kind)) {
                        panel.current.visible.lastOrNull()?.let { Guardado.apunta(it.id) }
                        onAnadida()
                    } else {
                        panel.notice = lleno
                    }
                },
                onDismiss = cierra,
            )
        }
        is Capa.Tarjeta -> {
            // Lo último que se vio de ella: al quitarla, la hoja se cierra como estaba.
            val vista = remember(capa) { arrayOfNulls<Triple<DashboardWidget, Int, Int>>(1) }
            val puesto = visibles.indexOfFirst { it.id == capa.id }
            if (puesto >= 0) vista[0] = Triple(visibles[puesto], puesto, visibles.size)
            val (widget, suyo, total) = vista[0] ?: return LaunchedEffect(capa) { cierra() }
            HojaTarjeta(
                widget.known?.let { stringResource(it.ficha.titulo) }.orEmpty(), widget, suyo, total,
                destinos = panel.all.filter { it.id != panel.current.id }, yaNoEsta = puesto < 0, ocupado = ocupado,
                onSize = { panel.resize(widget.id, it) },
                onMove = { panel.move(widget.id, it) },
                onPasar = { destino -> hace { panel.moveToPanel(widget.id, destino.id) } },
                onQuitar = { panel.remove(widget.id) },
                onDismiss = cierra,
            )
        }
        is Capa.Borrar -> DialogoBorrar(
            capa.panel, ocupado, error,
            onDelete = {
                hace {
                    val eraElAbierto = panel.current.id == capa.panel.id
                    panel.delete(capa.panel.id)
                    cierra()
                    onBorrado(capa.panel.name, eraElAbierto)
                }
            },
            onDismiss = cierra,
        )
        is Capa.Nombre -> DialogoNombre(
            capa.panel.name, ocupado, error,
            onSave = { nombre ->
                hace {
                    panel.rename(capa.panel.id, nombre)
                    cierra()
                }
            },
            onDismiss = cierra,
        )
    }
}
