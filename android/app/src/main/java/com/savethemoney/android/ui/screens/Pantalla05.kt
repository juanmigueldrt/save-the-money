package com.savethemoney.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.Change
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementBulkEdit
import com.savethemoney.android.data.MovementDateFilter
import com.savethemoney.android.data.MovementFilter
import com.savethemoney.android.data.MovementKindFilter
import com.savethemoney.android.data.MovementStatusFilter
import com.savethemoney.android.data.MovementTags
import com.savethemoney.android.data.MovementText
import com.savethemoney.android.data.Payee
import com.savethemoney.android.data.WeeklySummary
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.LocalSinGuardar
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.Vista
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Cristal
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.FilaEscribir
import com.savethemoney.android.ui.components.Filas
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.TipoCristal
import com.savethemoney.android.ui.components.TituloSinPartir
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.SeAbreSi
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.panel.Menu
import com.savethemoney.android.ui.panel.OpcionMenu
import com.savethemoney.android.ui.panel.anuncia
import com.savethemoney.android.ui.panel.menuAbierto
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo
import kotlinx.coroutines.delay

/** Lo que se abre encima de la lista. Los selectores vuelven a los filtros. */
private enum class HojaMovimientos { Filtros, Cuenta, Tipo, Categoria, Fechas, Estado, Etiqueta, Borrar }

/** 05 Movimientos: búsqueda, filtros, lista por días, acciones, varios a la vez y aviso de borrado. [acciones]: el que sale abierto. */
@Composable
fun Pantalla05(nav: Nav, acciones: String? = null) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    var hoja by remember { mutableStateOf<HojaMovimientos?>(null) }
    var tocado by rememberSaveable { mutableStateOf(acciones) }
    var transferencia by remember { mutableStateOf<Movement?>(null) }
    // El cargo que paga el movimiento abierto, si se mira con qué se pagó.
    var pago by rememberSaveable { mutableStateOf<String?>(null) }
    var eligeDesde by remember { mutableStateOf<Boolean?>(null) }
    val action = rememberAction()
    val scroll = rememberScrollState()
    val filtro = finance.movementFilter
    // Modo «Seleccionar»: tocar marca en vez de abrir, y abajo salen las acciones para todos.
    var seleccionando by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf(false) }
    var elegidos by remember { mutableStateOf(emptySet<String>()) }
    // Las filas cargadas de la lista general (ORC-85). La búsqueda la hace el servidor; lo demás se filtra aquí, sobre lo cargado.
    val general = finance.list.accountId == null
    val cargados = if (general) finance.list.rows else emptyList()
    val visibles = filtro.copy(search = "").apply(cargados.filter { it.id !in finance.borrando }, finance.categories, finance.today(), finance.household.monthStartDay)
    val filtrando = filtro.activeCount > 0 || filtro.search.isNotBlank()
    LaunchedEffect(filtro.search) {
        // Al escribir, espera a que se pare un momento antes de preguntar al servidor.
        if (finance.list.search != filtro.search) delay(300)
        finance.showList(null, filtro.search)
    }
    val marcados = visibles.filter { it.id in elegidos }
    fun terminaSeleccion() {
        seleccionando = false
        elegidos = emptySet()
    }
    val vibra = recuerdaVibracion()
    if (editando) return EditarVarios(finance, marcados, { editando = false }) { terminaSeleccion() }

    BackHandler(enabled = seleccionando) { terminaSeleccion() }
    val cargando = finance.isLoading || finance.isLoadingList || !general
    val movimiento = tocado?.let { finance.movement(it) }
    val quitarFiltros = { finance.movementFilter = MovementFilter() }
    val nuevo = { nav.go(if (finance.activeAccounts.isEmpty()) Route.FormCuenta() else Route.FormMovimiento()) }
    StmScreen(
        scrollState = scroll,
        topBar = {
            Column(Modifier.seFunde(seleccionando)) {
                if (seleccionando) {
                    CabeceraSeleccion(
                        marcados.size, todos = marcados.size == visibles.size && visibles.isNotEmpty(), onCerrar = ::terminaSeleccion,
                        onTodos = { elegidos = if (marcados.size == visibles.size) emptySet() else visibles.map { it.id }.toSet() },
                    )
                } else {
                    CabeceraMovimientos(
                        nav, puedeSeleccionar = visibles.isNotEmpty(), filtrando, onOjo = { session.setIncognito(!Vista.incognito) },
                        onSeleccionar = { seleccionando = true }, onQuitarFiltros = quitarFiltros,
                    )
                    if (cargados.isNotEmpty() || filtrando || cargando) {
                        BuscarYFiltrar(filtro, { finance.movementFilter = filtro.copy(search = it) }) { hoja = HojaMovimientos.Filtros }
                    }
                }
            }
        },
        destino = Destino(Tab.Movimientos, nav),
        acciones = if (!seleccionando) null else {
            {
                BarraSeleccion(
                    marcados.isNotEmpty() && !action.busy,
                    onRevisado = {
                        action.run {
                            finance.update(MovementBulkEdit(reviewed = true).changes(marcados))
                            vibra(Vibra.Exito)
                            terminaSeleccion()
                        }
                    },
                    onEditar = { editando = true },
                    onBorrar = { hoja = HojaMovimientos.Borrar },
                )
            }
        },
        snackbar = if (action.error != null) {
            { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { AvisoDeFallo(action) } }
        } else null,
        overlay = when {
            transferencia != null -> {
                { transferencia?.let { m -> DialogoBorrarTransferencia(m, finance, action, { transferencia = null }) {} } }
            }
            pago != null -> {
                {
                    pago?.let { cargo ->
                        val alMovimiento = { pago = null }
                        CapaPago(cargo, finance, nav, action, onVer = { alMovimiento() }, onDismiss = alMovimiento, onPasa = {
                            pago = null
                            tocado = null
                        })
                    }
                }
            }
            movimiento != null -> {
                {
                    HojaAcciones(movimiento, finance, nav, action, { tocado = null }, { pago = it }) {
                        tocado = null
                        transferencia = movimiento
                    }
                }
            }
            hoja == HojaMovimientos.Borrar -> {
                {
                    // Sus filas se cierran al empezar a borrar: la pregunta sigue siendo la misma.
                    val aBorrar = remember { marcados }
                    DialogoConfirmar(
                        pluralStringResource(R.plurals.movimientos_borrar_movimientos, aBorrar.size, aBorrar.size),
                        alBorrar(aBorrar, finance, if (aBorrar.any { it.transferId != null }) stringResource(R.string.movimientos_las_transferencias_se_borran_con) else null),
                        stringResource(R.string.comun_borrar), { hoja = null }, marcha = action,
                    ) {
                        action.run {
                            finance.delete(aBorrar)
                            action.yaEsta()
                            hoja = null
                            terminaSeleccion()
                        }
                    }
                }
            }
            hoja != null -> {
                { hoja?.let { HojaDeFiltros(it, finance, visibles.size, { nueva -> hoja = nueva }) { desde -> eligeDesde = desde } } }
            }
            else -> null
        },
    ) {
        Column {
            SeAbreSi(filtrando) { Box(Modifier.padding(bottom = 12.dp)) { ResumenFiltro(visibles, finance, quitarFiltros) } }
            // Al buscar, filtrar o seleccionar estorban.
            SeAbreSi(!filtrando && !seleccionando && (cargados.isNotEmpty() || finance.planning.pending.isNotEmpty())) {
                Box(Modifier.padding(bottom = 12.dp)) { AccesosMovimientos(finance, nav) }
            }
            SeAbre(visibles.takeIf { it.isNotEmpty() }, deGolpe = true) { vistos ->
                ListaMovimientos(vistos, finance, "movimientos", seleccion = if (seleccionando) elegidos else null) { m ->
                    if (seleccionando) {
                        vibra(Vibra.Leve)
                        elegidos = if (m.id in elegidos) elegidos - m.id else elegidos + m.id
                    } else {
                        action.error = null
                        finance.tappedMovement = m
                        tocado = m.id
                    }
                }
            }
            when {
                visibles.isNotEmpty() -> Unit
                cargados.isEmpty() && cargando -> CargandoLista()
                cargados.isEmpty() && finance.listError != null -> EstadoPantalla(
                    Iconos.circleAlert, stringResource(R.string.movimientos_no_llegan), stringResource(R.string.panel_revisa_la_conexion),
                    stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
                ) { action.run { finance.retryList() } }
                cargados.isEmpty() && filtro.search.isBlank() -> EstadoPantalla(
                    Iconos.arrowLeftRight, stringResource(R.string.movimientos_no_hay), stringResource(R.string.movimientos_apunta_el_primero),
                    stringResource(R.string.form_movimiento_nuevo_movimiento), Iconos.plus, onClick = nuevo,
                )
                else -> EstadoPantalla(
                    Iconos.search, stringResource(R.string.movimientos_nada_coincide), stringResource(R.string.movimientos_prueba_con_otra),
                    stringResource(R.string.movimientos_quitar_filtros), onClick = quitarFiltros,
                )
            }
            if (general && cargados.isNotEmpty()) Box(Modifier.padding(top = 12.dp)) { PieLista(finance) }
        }
    }
    eligeDesde?.let { desde ->
        SelectorFecha((if (desde) filtro.customFrom else filtro.customThrough) ?: finance.today(), { dia ->
            finance.movementFilter = if (desde) finance.movementFilter.copy(customFrom = dia) else finance.movementFilter.copy(customThrough = dia)
        }) { eligeDesde = null }
    }
}

/** Lo que no se ha podido hacer. Si repetirlo puede salir bien, con «Reintentar». */
@Composable
internal fun AvisoDeFallo(action: Action) =
    if (action.repetible) Snackbar(action.error.orEmpty(), stringResource(R.string.comun_reintentar), Iconos.circleAlert, action::repite) else Snackbar(action.error.orEmpty())

/** Atrás, título, el ojo de los importes y «···». */
@Composable
private fun CabeceraMovimientos(nav: Nav, puedeSeleccionar: Boolean, filtrando: Boolean, onOjo: () -> Unit, onSeleccionar: () -> Unit, onQuitarFiltros: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val boton = remember { FocusRequester() }
    CabeceraInterna(stringResource(R.string.movimientos_movimientos), if (nav.canGoBack) nav::back else null) {
        BotonIcono(
            if (Vista.incognito) Iconos.eyeOff else Iconos.eye, stringResource(if (Vista.incognito) R.string.comun_mostrar_importes else R.string.comun_ocultar_importes),
            onOjo, tipo = TipoBoton.Tarjeta,
        )
        Box {
            BotonIcono(Iconos.ellipsis, stringResource(R.string.comun_mas_opciones), { menu = true }, Modifier.menuAbierto(menu, boton), TipoBoton.Tarjeta)
            Menu(menu, { menu = false }, boton) {
                OpcionMenu(Iconos.check, stringResource(R.string.movimientos_seleccionar), enabled = puedeSeleccionar) {
                    menu = false
                    onSeleccionar()
                }
                if (filtrando) {
                    OpcionMenu(Iconos.x, stringResource(R.string.movimientos_quitar_filtros_y_busqueda)) {
                        menu = false
                        onQuitarFiltros()
                    }
                }
                OpcionMenu(Iconos.download, stringResource(R.string.importar_csv_importar_csv)) {
                    menu = false
                    nav.go(Route.ImportarCsv())
                }
            }
        }
    }
}

/** El buscador y, al lado, los filtros con cuántos hay puestos. */
@Composable
private fun BuscarYFiltrar(filtro: MovementFilter, onBuscar: (String) -> Unit, onFiltros: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    val t = Stm.tokens
    val n = filtro.activeCount
    CampoBusqueda(filtro.search, onBuscar, stringResource(R.string.movimientos_concepto_beneficiario_etiqueta_o), Modifier.weight(1f))
    val lee = if (n > 0) stringResource(R.string.movimientos_filtros, n) else stringResource(R.string.movimientos_filtros_2)
    Row(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(StmShapes.completo).background(if (n > 0) t.contraste else t.superficie).tap(onClick = onFiltros)
            .semantics { contentDescription = lee }.padding(horizontal = if (n > 0) 14.dp else 0.dp),
        Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        StmIcon(Iconos.filter, if (n > 0) t.sobreContraste else t.texto, size = 20.dp)
        if (n > 0) Text("$n", Modifier.clearAndSetSemantics {}, style = StmType.detalleFuerte, color = t.sobreContraste)
    }
}

/** Lo que espera confirmación, solo si hay algo, y la semana pasada. El diseño no dibuja por dónde se entra a ellas. */
@Composable
private fun AccesosMovimientos(finance: FinanceModel, nav: Nav) {
    val hoy = finance.today()
    val pendientes = finance.planning.pending.size
    val semana = remember(finance.recent, finance.categories, hoy) { WeeklySummary(finance.recent, finance.categories, hoy) }
    Grupo(
        null,
        if (pendientes == 0) null else ({
            FilaElegir(stringResource(R.string.movimientos_por_confirmar), "$pendientes", icono = Iconos.calendarCheck) { nav.go(Route.PorConfirmar) }
        }),
        {
            FilaElegir(stringResource(R.string.movimientos_la_semana_pasada), detalle = semana.title, icono = Iconos.chartColumn, cifra = { Importe(-semana.week.spent) }) {
                nav.go(Route.ResumenSemanal)
            }
        },
    )
}

@Composable
private fun BoxScope.HojaAcciones(m: Movement, finance: FinanceModel, nav: Nav, action: Action, onDismiss: () -> Unit, onPago: (String) -> Unit, onBorrarTransferencia: () -> Unit) =
    Hoja(MovementText.display(m.description), onDismiss) {
        Importe(m.amountMinor, style = StmType.cifraGrande, neutro = m.transferId != null || m.excluded)
        Text(
            listOfNotNull(finance.category(m.categoryId)?.name ?: stringResource(R.string.comun_sin_categoria), finance.account(m.accountId)?.name, Fechas.diaLargo(m.day, finance.today())).joinToString(" · "),
            style = StmType.detalle, color = Stm.tokens.texto2,
        )
        finance.pagoDe(m)?.let { cargo -> EsElPago(cargo, finance) { onPago(cargo.id) } }
        AccionesDeMovimiento(m, finance, nav, action, onDismiss, onBorrarTransferencia = onBorrarTransferencia)
    }

/** «Filtros» y sus selectores. [abrir] cambia de hoja; nula, se cierran. */
@Composable
private fun BoxScope.HojaDeFiltros(hoja: HojaMovimientos, finance: FinanceModel, cuantos: Int, abrir: (HojaMovimientos?) -> Unit, eligeFecha: (Boolean) -> Unit) {
    val filtro = finance.movementFilter
    val hoy = finance.today()
    val volver = { abrir(HojaMovimientos.Filtros) }
    fun cambia(nuevo: MovementFilter) { finance.movementFilter = nuevo }
    val todasLasCuentas = stringResource(R.string.movimientos_todas)
    val todasLasCategorias = stringResource(R.string.movimientos_todas_las_categorias)
    val todasLasEtiquetas = stringResource(R.string.movimientos_todas_las_etiquetas)
    val etiquetas = (finance.knownTags + listOfNotNull(filtro.tag)).distinct()
    when (hoja) {
        HojaMovimientos.Cuenta -> HojaElegir(
            stringResource(R.string.comun_cuenta),
            listOf(Eleccion(todasLasCuentas, filtro.accountId == null) { cambia(filtro.copy(accountId = null)) }) +
                finance.accounts.map { a -> Eleccion(a.name, filtro.accountId == a.id) { cambia(filtro.copy(accountId = a.id)) } },
            volver,
        )
        HojaMovimientos.Tipo -> HojaElegir(
            stringResource(R.string.movimientos_tipo), MovementKindFilter.entries.map { k -> Eleccion(stringResource(k.titulo), filtro.kind == k) { cambia(filtro.copy(kind = k)) } }, volver,
        )
        HojaMovimientos.Categoria -> HojaElegir(
            stringResource(R.string.comun_categoria),
            listOf(Eleccion(todasLasCategorias, filtro.categoryId == null) { cambia(filtro.copy(categoryId = null)) }) +
                (finance.categories(CategoryKind.Expense) + finance.categories(CategoryKind.Income) + finance.categories(CategoryKind.Transfer))
                    .map { cat -> Eleccion(cat.name, filtro.categoryId == cat.id) { cambia(filtro.copy(categoryId = cat.id)) } },
            volver,
        )
        HojaMovimientos.Fechas -> HojaElegir(
            stringResource(R.string.movimientos_fechas),
            MovementDateFilter.entries.map { d ->
                Eleccion(stringResource(d.titulo), filtro.dates == d) {
                    val sinPoner = d == MovementDateFilter.Custom && filtro.customFrom == null
                    cambia(if (sinPoner) filtro.copy(dates = d, customFrom = hoy.minusMonths(1), customThrough = hoy) else filtro.copy(dates = d))
                }
            },
            volver,
        )
        HojaMovimientos.Estado -> HojaElegir(
            stringResource(R.string.movimientos_estado), MovementStatusFilter.entries.map { e -> Eleccion(stringResource(e.titulo), filtro.status == e) { cambia(filtro.copy(status = e)) } }, volver,
        )
        HojaMovimientos.Etiqueta -> HojaElegir(
            stringResource(R.string.movimientos_etiqueta),
            listOf(Eleccion(todasLasEtiquetas, filtro.tag == null) { cambia(filtro.copy(tag = null)) }) +
                etiquetas.map { e -> Eleccion("#$e", filtro.tag == e) { cambia(filtro.copy(tag = e)) } },
            volver,
        )
        HojaMovimientos.Filtros, HojaMovimientos.Borrar -> Hoja(stringResource(R.string.movimientos_filtros_2), { abrir(null) }, stringResource(R.string.movimientos_se_aplican_a_los_cargados)) {
            val aMedida = filtro.dates == MovementDateFilter.Custom
            Column {
                Filas(
                    0.dp,
                    { FilaElegir(stringResource(R.string.comun_cuenta), finance.account(filtro.accountId)?.name ?: todasLasCuentas, lado = 0.dp) { abrir(HojaMovimientos.Cuenta) } },
                    { FilaElegir(stringResource(R.string.movimientos_tipo), stringResource(filtro.kind.titulo), lado = 0.dp) { abrir(HojaMovimientos.Tipo) } },
                    { FilaElegir(stringResource(R.string.comun_categoria), finance.category(filtro.categoryId)?.name ?: stringResource(R.string.movimientos_todas), lado = 0.dp) { abrir(HojaMovimientos.Categoria) } },
                    { FilaElegir(stringResource(R.string.movimientos_fechas), stringResource(filtro.dates.titulo), lado = 0.dp) { abrir(HojaMovimientos.Fechas) } },
                    if (!aMedida) null else ({ FilaElegir(stringResource(R.string.movimientos_desde_2), Fechas.largo(filtro.customFrom ?: hoy, hoy), lado = 0.dp) { eligeFecha(true) } }),
                    if (!aMedida) null else ({ FilaElegir(stringResource(R.string.movimientos_hasta), Fechas.largo(filtro.customThrough ?: hoy, hoy), lado = 0.dp) { eligeFecha(false) } }),
                    { FilaElegir(stringResource(R.string.movimientos_estado), stringResource(filtro.status.titulo), lado = 0.dp) { abrir(HojaMovimientos.Estado) } },
                    if (etiquetas.isEmpty()) null else ({
                        FilaElegir(stringResource(R.string.movimientos_etiqueta), filtro.tag?.let { "#$it" } ?: stringResource(R.string.movimientos_todas), lado = 0.dp) { abrir(HojaMovimientos.Etiqueta) }
                    }),
                )
            }
            DosBotones(
                Modifier.fillMaxWidth(),
                { m -> Boton(stringResource(R.string.movimientos_quitar_filtros), { cambia(MovementFilter(search = filtro.search)) }, m, TipoBoton.Secundario, enabled = filtro.activeCount > 0) },
                { m -> Boton(stringResource(R.string.movimientos_ver_n, cuantos), { abrir(null) }, m) },
            )
        }
    }
}

/** Cuántos quedan, lo que suman gastos e ingresos (sin transferencias ni excluidos) y qué filtros hay puestos. */
@Composable
private fun ResumenFiltro(items: List<Movement>, finance: FinanceModel, quitar: () -> Unit) {
    val t = Stm.tokens
    val filtro = finance.movementFilter
    val contados = items.filter { !it.excluded && finance.category(it.categoryId)?.kind != CategoryKind.Transfer }
    val gastos = contados.filter { it.isExpense }.sumOf { it.amountMinor }
    val ingresos = contados.filter { !it.isExpense }.sumOf { it.amountMinor }
    val puestos = listOfNotNull(
        filtro.dates.takeIf { it != MovementDateFilter.All }?.let { stringResource(it.titulo) },
        filtro.kind.takeIf { it != MovementKindFilter.All }?.let { stringResource(it.titulo) },
        finance.account(filtro.accountId)?.name, finance.category(filtro.categoryId)?.name,
        filtro.status.takeIf { it != MovementStatusFilter.All }?.let { stringResource(it.titulo) },
        filtro.tag?.let { "#$it" },
    ).joinToString(" · ")
    StmCard {
        FilaDato(pluralStringResource(R.plurals.movimientos_movimientos_2, items.size, items.size), lado = 0.dp) {
            Column(horizontalAlignment = if (letraGrande()) Alignment.Start else Alignment.End) {
                if (gastos != 0L || ingresos == 0L) Importe(gastos, rueda = true)
                if (ingresos != 0L) Importe(ingresos, rueda = true)
            }
        }
        if (puestos.isNotEmpty()) Text(puestos, style = StmType.detalle, color = t.texto2)
        Boton(stringResource(R.string.movimientos_quitar_filtros), quitar, Modifier.align(Alignment.End), TipoBoton.Texto)
    }
}

/** Arriba, en modo «Seleccionar»: salir, cuántos hay y marcarlos todos. */
@Composable
private fun CabeceraSeleccion(cuantos: Int, todos: Boolean, onCerrar: () -> Unit, onTodos: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val titulo = pluralStringResource(R.plurals.movimientos_seleccionados, cuantos, cuantos)
    BotonIcono(Iconos.x, stringResource(R.string.movimientos_terminar_seleccion), onCerrar, tipo = TipoBoton.Tarjeta)
    TituloSinPartir(titulo, StmType.encabezado, Stm.tokens.texto, Modifier.weight(1f), Modifier.anuncia(titulo).semantics { heading() })
    Boton(stringResource(if (todos) R.string.movimientos_ninguno else R.string.movimientos_todos), onTodos, tipo = TipoBoton.Texto)
}

/** Abajo, en modo «Seleccionar»: qué hacer con todos. */
@Composable
private fun BarraSeleccion(enabled: Boolean, onRevisado: () -> Unit, onEditar: () -> Unit, onBorrar: () -> Unit) {
    Cristal(TipoCristal.Barra, Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 8.dp).fillMaxWidth(), StmShapes.completo, sombra = 8.dp, colorSombra = Stm.tokens.sombraFuerte) {
        BarraSeleccionBotones(enabled, onRevisado, onEditar, onBorrar)
    }
}

@Composable
private fun BarraSeleccionBotones(enabled: Boolean, onRevisado: () -> Unit, onEditar: () -> Unit, onBorrar: () -> Unit) {
    val t = Stm.tokens
    Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        listOf(
            Triple(Iconos.check, R.string.movimientos_revisado, onRevisado),
            Triple(Iconos.pencil, R.string.comun_editar, onEditar),
            Triple(Iconos.trash2, R.string.comun_borrar, onBorrar),
        ).forEach { (icono, texto, onClick) ->
            // Sobre el cristal, todo en `texto`: `error` no llega a 4,5 con una tarjeta de contraste debajo. La confirmación ya avisa.
            Column(
                // Solo se apagan los botones: con la barra entera se vería la lista por debajo.
                Modifier.weight(1f).heightIn(min = 56.dp).alpha(if (enabled) 1f else 0.4f).tap(StmShapes.completo, enabled, onClick = onClick), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
            ) {
                StmIcon(icono, t.texto, size = 20.dp)
                Text(stringResource(texto), style = StmType.detalleFuerte, color = t.texto, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * Cambiar varios movimientos a la vez: fecha, categoría, cuenta, beneficiario, etiquetas, revisado y excluido.
 * Lo que no se toca se queda como estaba en cada uno.
 */
@Composable
private fun EditarVarios(finance: FinanceModel, movimientos: List<Movement>, cerrar: () -> Unit, hecho: () -> Unit) {
    val hoy = finance.today()
    val action = rememberAction()
    var cambiaFecha by remember { mutableStateOf(false) }
    var fecha by remember { mutableStateOf(movimientos.firstOrNull()?.day ?: hoy) }
    var cambiaCategoria by remember { mutableStateOf(false) }
    var categoria by remember { mutableStateOf<String?>(null) }
    var cambiaCuenta by remember { mutableStateOf(false) }
    var cuenta by remember { mutableStateOf(finance.defaultAccount?.id) }
    var cambiaBeneficiario by remember { mutableStateOf(false) }
    var beneficiario by remember { mutableStateOf("") }
    var anadir by remember { mutableStateOf("") }
    var quitar by remember { mutableStateOf("") }
    var revisado by remember { mutableStateOf<Boolean?>(null) }
    var excluido by remember { mutableStateOf<Boolean?>(null) }
    var selector by remember { mutableStateOf<String?>(null) }
    var eligeFecha by remember { mutableStateOf(false) }
    recuerdaCambios(cambiaFecha, fecha, cambiaCategoria, categoria, cambiaCuenta, cuenta, cambiaBeneficiario, beneficiario, anadir, quitar, revisado, excluido, accion = action, cierra = cerrar)
    val edicion = MovementBulkEdit(
        bookedOn = if (cambiaFecha) fecha else null,
        categoryId = if (cambiaCategoria) Change.Set(categoria) else Change.Keep,
        accountId = if (cambiaCuenta) cuenta else null,
        excluded = excluido, reviewed = revisado,
        payee = if (cambiaBeneficiario) Change.Set(Payee.clean(beneficiario)) else Change.Keep,
        addTags = MovementTags.normalize(anadir), removeTags = MovementTags.normalize(quitar),
    )
    val noCambiar = stringResource(R.string.movimientos_no_cambiar)
    val sinCategoria = stringResource(R.string.comun_sin_categoria)
    val opcionesRevisado = listOf(null to noCambiar, true to stringResource(R.string.movimientos_marcar_revisados), false to stringResource(R.string.acciones_movimiento_marcar_sin_revisar))
    val opcionesExcluido = listOf(null to noCambiar, true to stringResource(R.string.movimientos_excluir), false to stringResource(R.string.movimientos_volver_a_contar))
    val usadas = MovementTags.all(movimientos)
    val sinGuardar = LocalSinGuardar.current
    val salir: () -> Unit = { sinGuardar?.sal(salir = cerrar) ?: cerrar() }
    BackHandler(onBack = salir)
    StmScreen(
        topBar = { CabeceraInterna(pluralStringResource(R.plurals.movimientos_editar_movimientos, movimientos.size, movimientos.size), salir) },
        bottomBar = {
            PieAccion(stringResource(R.string.comun_guardar), enabled = !edicion.isEmpty, accion = action) {
                action.run {
                    MovementTags.issue(edicion.addTags)?.let { noVale(it, "etiquetas") }
                    finance.update(edicion.changes(movimientos))
                    action.yaEsta()
                    cerrar()
                    hecho()
                }
            }
        },
        overlay = selector?.let { campo ->
            {
                val cierra = { selector = null }
                when (campo) {
                    "categoria" -> HojaElegir(
                        stringResource(R.string.comun_categoria),
                        listOf(Eleccion(sinCategoria, categoria == null) { categoria = null }) + finance.categories.map { cat -> Eleccion(cat.name, categoria == cat.id) { categoria = cat.id } }, cierra,
                    )
                    "cuenta" -> HojaElegir(stringResource(R.string.comun_cuenta), finance.activeAccounts.map { a -> Eleccion(a.name, cuenta == a.id) { cuenta = a.id } }, cierra)
                    "revisado" -> HojaElegir(stringResource(R.string.movimientos_revisado), opcionesRevisado.map { (v, texto) -> Eleccion(texto, revisado == v) { revisado = v } }, cierra)
                    else -> HojaElegir(stringResource(R.string.movimientos_presupuesto_e_informes), opcionesExcluido.map { (v, texto) -> Eleccion(texto, excluido == v) { excluido = v } }, cierra)
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Grupo(
                null,
                { FilaCambia(stringResource(R.string.movimientos_cambiar_la_fecha), cambiaFecha) { cambiaFecha = it } },
                if (!cambiaFecha) null else ({ FilaElegir(stringResource(R.string.comun_fecha), Fechas.largo(fecha, hoy)) { eligeFecha = true } }),
                { FilaCambia(stringResource(R.string.movimientos_cambiar_la_categoria), cambiaCategoria) { cambiaCategoria = it } },
                if (!cambiaCategoria) null else ({ FilaElegir(stringResource(R.string.comun_categoria), finance.category(categoria)?.name ?: sinCategoria) { selector = "categoria" } }),
                { FilaCambia(stringResource(R.string.movimientos_cambiar_la_cuenta), cambiaCuenta) { cambiaCuenta = it } },
                if (!cambiaCuenta) null else ({ FilaElegir(stringResource(R.string.comun_cuenta), finance.account(cuenta)?.name ?: stringResource(R.string.comun_elige_una_cuenta)) { selector = "cuenta" } }),
                { FilaCambia(stringResource(R.string.movimientos_cambiar_el_beneficiario), cambiaBeneficiario) { cambiaBeneficiario = it } },
                if (!cambiaBeneficiario) null else ({
                    FilaEscribir(stringResource(R.string.movimientos_beneficiario), beneficiario, { beneficiario = it }, stringResource(R.string.movimientos_vacio_lo_quita))
                }),
            )
            Grupo(
                stringResource(R.string.movimientos_etiquetas),
                {
                    val puestas = MovementTags.normalize(anadir)
                    FilaEscribir(
                        stringResource(R.string.comun_anadir), anadir, { anadir = it }, stringResource(R.string.movimientos_ninguna),
                        sugerencias = finance.knownTags.filter { it !in puestas }.take(6), onSugerencia = { anadir = MovementTags.text(puestas + it) }, error = action.falta("etiquetas", anadir),
                    )
                },
                {
                    val puestas = MovementTags.normalize(quitar)
                    FilaEscribir(
                        stringResource(R.string.movimientos_quitar), quitar, { quitar = it }, stringResource(R.string.movimientos_ninguna),
                        detalle = if (usadas.isEmpty()) null else stringResource(R.string.movimientos_ahora_llevan, usadas.joinToString(" ") { "#$it" }),
                        sugerencias = usadas.filter { it !in puestas }, onSugerencia = { quitar = MovementTags.text(puestas + it) },
                    )
                },
            )
            Grupo(
                null,
                { FilaElegir(stringResource(R.string.movimientos_revisado), opcionesRevisado.first { it.first == revisado }.second) { selector = "revisado" } },
                { FilaElegir(stringResource(R.string.movimientos_presupuesto_e_informes), opcionesExcluido.first { it.first == excluido }.second) { selector = "excluido" } },
            )
        }
    }
    if (eligeFecha) SelectorFecha(fecha, { fecha = it }) { eligeFecha = false }
}
