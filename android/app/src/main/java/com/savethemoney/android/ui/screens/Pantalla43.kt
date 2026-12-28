package com.savethemoney.android.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CalendarPayment
import com.savethemoney.android.data.ChargeStatus
import com.savethemoney.android.data.DayMark
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Orbita
import com.savethemoney.android.data.PaymentCalendar
import com.savethemoney.android.data.PaymentStatus
import com.savethemoney.android.data.Payments
import com.savethemoney.android.data.RecurringCharge
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.ScheduledPayment
import com.savethemoney.android.data.startOfWeek
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.claveDevuelto
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.Divider
import com.savethemoney.android.ui.components.FilaGrande
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.LeadIcon
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.SelectorSheet
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.duracionDeAviso
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.components.tapToggle
import com.savethemoney.android.ui.conVibracion
import com.savethemoney.android.ui.frases
import com.savethemoney.android.ui.graficos.FrasesGraficos
import com.savethemoney.android.ui.graficos.GraficoOrbita
import com.savethemoney.android.ui.iconoPago
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.leido
import com.savethemoney.android.ui.movimiento.CasillaRedonda
import com.savethemoney.android.ui.movimiento.LocalDinero
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.alLlegar
import com.savethemoney.android.ui.movimiento.asoma
import com.savethemoney.android.ui.movimiento.oLleva
import com.savethemoney.android.ui.movimiento.recuerdaSiTarda
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.movimiento.sinMovimiento
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.panel.Dias
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.LETRA_GRANDE
import com.savethemoney.android.ui.panel.anuncia
import com.savethemoney.android.ui.panel.cuandoVence
import com.savethemoney.android.ui.panel.datosPagos
import com.savethemoney.android.ui.panel.semanasDe
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.trasladoDeRecibo
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth

/** Lo que hay abierto encima de Pagos. */
private sealed interface CapaPagos {
    /** Desde qué cuenta se paga, cuando el pago fijo no lo dice. */
    data class Cuenta(val pago: ScheduledPayment) : CapaPagos
    data class Aviso(val pago: ScheduledPayment) : CapaPagos

    /** Con qué se pagó un cargo. */
    data class Pagado(val chargeId: String) : CapaPagos
}

/** La tercera vista de Pagos: los próximos 14 días en órbita. */
private const val PROXIMOS = 2

/**
 * 43 Pagos: el calendario por mes o por semana, lo que queda por pagar y el desglose de un día. O «Próximos»: lo de los
 * próximos 14 días en órbita (GRAFICOS.md, «Órbita»).
 */
@Composable
fun Pantalla43(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val planning = finance.planning
    val hoy = finance.today()
    var vista by rememberSaveable { mutableIntStateOf(0) }
    var ancla by rememberSaveable { mutableStateOf(hoy) }
    // Cuántas páginas se ha movido el calendario: dice por qué lado entra la nueva.
    var paso by rememberSaveable { mutableIntStateOf(0) }
    var tocado by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var capa by remember { mutableStateOf<CapaPagos?>(null) }
    // Cada pago se marca por su cuenta: se puede tocar otro sin esperar al primero.
    val scope = rememberCoroutineScope()
    val marcas = remember { mutableStateMapOf<String, Action>() }
    val enCurso = marcas.filterValues { it.busy }.keys
    // Lo último marcado se queda en su sitio de la lista mientras se ve su aviso.
    val deshacer = finance.deshacer
    val reciente = deshacer.clave
    // El que se está deshaciendo: su casilla se vacía ya, sin esperar al dinero.
    val quitando = deshacer.deshaciendo
    val dinero = LocalDinero.current
    val action = rememberAction()
    val recarga = rememberAction()
    val vibra = recuerdaVibracion()
    val porMes = vista == 0

    val agenda = alLlegar(planning.schedule)
    val mes = YearMonth.from(ancla)
    val lunes = ancla.startOfWeek
    val pagos = if (porMes) agenda.month(mes) else agenda.week(lunes)
    // Lo que ya está guardado, aunque el dinero no haya llegado: es lo que dicen la casilla y la etiqueta, y no se marca dos veces.
    val guardados = planning.schedule.let { if (porMes) it.month(mes) else it.week(lunes) }.all.associateBy { it.id }
    val estadoDe: (ScheduledPayment) -> PaymentStatus = { guardados[it.id]?.status ?: it.status }
    val cargoDe: (ScheduledPayment) -> RecurringCharge? = { p -> (guardados[p.id] ?: p).charge?.takeIf { it.status == ChargeStatus.Confirmed } }
    val abrePago: (ScheduledPayment) -> Unit = { p -> cargoDe(p)?.let { capa = CapaPagos.Pagado(it.id) } }
    // Los movimientos que pagan lo que se ve, de una vez. Si no llegan, la fila solo dice el día.
    val conMovimiento = guardados.values.mapNotNull { cargoDe(it)?.transactionId }.toSet()
    val sinCargar = conMovimiento.filter { finance.movement(it) == null }.toSet()
    LaunchedEffect(sinCargar, finance.recent) {
        try {
            finance.traeDePagos(sinCargar)
        } catch (_: AppError) {
        }
    }
    val previstos = otrosPrevistos(finance)
    val otros = previstos.let { if (porMes) it.month(mes) else it.between(lunes, lunes.plusDays(6)) }
    // Por semana siempre hay un día abierto; por mes, solo si se toca.
    val dia = tocado ?: if (porMes) null else diaDePartida(pagos, lunes, hoy)

    fun mueve(n: Long) {
        vibra(Vibra.Seleccion)
        paso += n.toInt()
        ancla = if (porMes) mes.plusMonths(n).let { if (it == YearMonth.from(hoy)) hoy else it.atDay(1) } else lunes.plusWeeks(n).let { if (it == hoy.startOfWeek) hoy else it }
        tocado = null
    }
    fun paga(pago: ScheduledPayment, cuenta: String) = marcas.getOrPut(pago.id) { Action(scope) }.run {
        // Por semana, el día abierto no cambia al dejar de estar pendiente.
        if (!porMes) tocado = dia
        conVibracion(vibra) {
            if (pago.isExpense) {
                val traslado = trasladoDeRecibo(pago.amount)
                dinero.oLleva(traslado) { finance.markPaid(pago, cuenta) }
                // Si mientras tanto se ha marcado otro, «Deshacer» ya es del otro.
                if (deshacer.clave == pago.id) deshacer.traslado = traslado
            } else {
                finance.markPaid(pago, cuenta)
            }
        }
    }
    val marca: (ScheduledPayment) -> Unit = { pago ->
        val activas = finance.activeAccounts
        val cuenta = pago.series.accountId?.takeIf { id -> activas.any { it.id == id } } ?: activas.singleOrNull()?.id
        when {
            pago.id in enCurso || pago.id == quitando || estadoDe(pago) == PaymentStatus.Paid -> Unit
            cuenta != null -> paga(pago, cuenta)
            activas.isEmpty() -> nav.go(Route.FormCuenta())
            else -> capa = CapaPagos.Cuenta(pago)
        }
    }
    val abreDia: (LocalDate) -> Unit = {
        vibra(Vibra.Seleccion)
        tocado = if (porMes && tocado == it) null else it
    }
    // La página que se va sigue con sus marcas, así que cada día mira su mes.
    val meses = HashMap<YearMonth, Pair<Payments, Set<LocalDate>>>()
    val marcaDe: (LocalDate) -> DayMark = { d ->
        val (suyos, conOtros) = YearMonth.from(d).let { m -> meses.getOrPut(m) { agenda.month(m) to previstos.month(m).mapTo(HashSet()) { it.day } } }
        suyos.mark(d).let { if (it == DayMark.None && d in conOtros) DayMark.Other else it }
    }
    val nuevo = { nav.go(Route.FormPagoFijo(kind = RecurringKind.Essential)) }

    val conFallo = action.takeIf { it.error != null } ?: marcas.values.firstOrNull { it.error != null }
    val duracion = duracionDeAviso(conBoton = conFallo?.repetible == true)
    LaunchedEffect(conFallo, conFallo?.fallos) {
        if (conFallo != null) {
            delay(duracion)
            // Después vuelve a salir lo que hubiera: el fallo de otro pago o «Deshacer».
            conFallo.error = null
        }
    }

    StmScreen(
        topBar = {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Dimens.margenPantalla),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (nav.canGoBack) BotonIcono(Iconos.arrowLeft, stringResource(R.string.comun_atras), nav::back, tipo = TipoBoton.Tarjeta)
                Text(stringResource(R.string.nav_pagos), Modifier.weight(1f).semantics { heading() }, style = StmType.encabezado, color = Stm.tokens.texto)
                BotonIcono(Iconos.plus, stringResource(R.string.pagos_anadir_pago), nuevo, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Pagos, nav),
        snackbar = conFallo?.let { { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { AvisoDeFallo(it) } } },
        overlay = capa?.let { abierta ->
            {
                val cierra = { capa = null }
                when (abierta) {
                    is CapaPagos.Cuenta -> SelectorSheet(stringResource(R.string.comun_elige_una_cuenta), finance.activeAccounts.map { a -> a.name to { paga(abierta.pago, a.id) } }, cierra)
                    is CapaPagos.Pagado -> CapaPago(abierta.chargeId, finance, nav, action, onVer = {
                        cierra()
                        nav.go(Route.DetalleMovimiento(it.id))
                    }, onDismiss = cierra)
                    is CapaPagos.Aviso -> {
                        val serie = abierta.pago.series
                        val opciones = listOf<Int?>(null, 0, 1, 2, 3, 7).let { if (serie.remindDaysBefore in it) it else it + serie.remindDaysBefore }
                        SelectorSheet(
                            stringResource(R.string.pagos_recordarme),
                            opciones.map { dias ->
                                val texto = if (dias == null) stringResource(R.string.pagos_no_avisarme) else textoAviso(dias).replaceFirstChar { it.uppercase() }
                                val puesto = if (dias == serie.remindDaysBefore) stringResource(R.string.pagos_elegido_ahora, texto) else texto
                                puesto to { action.run { planning.save(serie.copy(remindDaysBefore = dias)) } }
                            },
                            cierra,
                        )
                    }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) {
            Segmented(listOf(stringResource(R.string.pagos_mes), stringResource(R.string.pagos_semana), stringResource(R.string.pagos_proximos)), vista, {
                vista = it
                tocado = null
            })
            AvisoDatosViejos(finance, finance.error ?: planning.error, recarga.busy) { recarga.run { finance.load() } }
            val estado = datosPagos(finance)
            when {
                estado == EstadoTarjeta.Cargando && !recarga.busy -> CargandoPagos()
                // Al reintentar, el mensaje se queda y es su botón el que dice que está cargando.
                estado == EstadoTarjeta.Cargando || estado == EstadoTarjeta.Error -> Recado(Iconos.circleAlert, stringResource(R.string.pagos_no_llegan), stringResource(R.string.panel_revisa_la_conexion), stringResource(R.string.comun_reintentar), marcha = recarga) {
                    recarga.run { finance.load() }
                }
                vista == PROXIMOS -> {
                    // Tocar una fila lleva a su día en el mes.
                    val enElMes = { d: LocalDate ->
                        vista = 0
                        ancla = d
                        tocado = d
                    }
                    Proximos(finance, Orbita.de(agenda, previstos, hoy), agenda.next, hoy, enCurso, quitando, estadoDe, cargoDe, marca, abrePago, enElMes)
                    StmCard {
                        FilaGrande(Iconos.repeat, stringResource(R.string.pagos_fijos_pagos_fijos), stringResource(R.string.pagos_fijos_detalle), flecha = true) { nav.go(Route.PagosFijos) }
                    }
                }
                else -> {
                    CalendarioDePagos(porMes, ancla, paso, hoy, pagos.openTotal, marcaDe, dia, ::mueve, abreDia)
                    Column(Modifier.seFunde(dia), verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) {
                        if (dia != null) {
                            DetalleDelDia(finance, dia, hoy, pagos, otros, enCurso, estadoDe, cargoDe, marca, { capa = CapaPagos.Aviso(it) }, abrePago, nav)
                            if (!porMes) {
                                val demas = (pagos.all.map { it.due } + otros.map { it.day }).any { it != dia }
                                if (!demas) Nota(stringResource(R.string.pagos_los_demas_dias_no_hay))
                            }
                        } else if (planning.activeSeries.isEmpty() && pagos.all.isEmpty() && otros.isEmpty()) {
                            Recado(Iconos.calendarCheck, stringResource(R.string.pagos_sin_pagos_este_mes), stringResource(R.string.pagos_apunta_el_primero), stringResource(R.string.pagos_anadir_pago), onClick = nuevo)
                        } else {
                            ListasDelMes(finance, pagos, otros, hoy, reciente, enCurso, quitando, estadoDe, cargoDe, marca, abreDia, abrePago)
                        }
                    }
                    StmCard {
                        FilaGrande(Iconos.repeat, stringResource(R.string.pagos_fijos_pagos_fijos), stringResource(R.string.pagos_fijos_detalle), flecha = true) { nav.go(Route.PagosFijos) }
                    }
                }
            }
        }
    }
}

/**
 * «Próximos» (GRAFICOS.md, «Órbita»): lo que vas a pagar en 14 días, en la órbita y en la lista de debajo, con lo vencido el
 * primero. Los mismos pagos en los dos sitios y en el mismo orden; los pagos fijos se marcan como pagados aquí también.
 */
@Composable
private fun Proximos(
    finance: FinanceModel,
    orbita: Orbita,
    siguiente: ScheduledPayment?,
    hoy: LocalDate,
    enCurso: Set<String>,
    quitando: String?,
    estadoDe: (ScheduledPayment) -> PaymentStatus,
    cargoDe: (ScheduledPayment) -> RecurringCharge?,
    onMarca: (ScheduledPayment) -> Unit,
    onPago: (ScheduledPayment) -> Unit,
    onDia: (LocalDate) -> Unit,
) {
    val t = Stm.tokens
    val textos = FrasesGraficos(LocalResources.current.frases(), Money.display)
    val proximo = siguiente?.let { it.series.trimmedName to it.due }
    val detalle = when {
        !orbita.vacia -> stringResource(R.string.orbita_detalle)
        proximo != null -> stringResource(R.string.orbita_siguiente, proximo.first, Fechas.fecha(proximo.second, hoy))
        else -> stringResource(R.string.orbita_nada_a_la_vista)
    }
    StmCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(stringResource(R.string.orbita_titulo), Modifier.semantics { heading() }, style = StmType.cabecera, color = t.texto)
                Importe(-orbita.total, style = StmType.cifraGrande, rueda = true)
                Text(detalle, style = StmType.detalle, color = t.texto2)
            }
            Spacer(Modifier.height(4.dp))
            GraficoOrbita(orbita, textos.orbita(orbita, proximo))
        }
    }
    if (orbita.vacia) Nota(stringResource(R.string.orbita_despues))
    if (orbita.lista.isEmpty()) return
    Lista(stringResource(R.string.pagos_por_pagar)) {
        orbita.lista.forEachIndexed { i, pago ->
            val fijo = pago.entrada.pago
            key(fijo?.id ?: "${pago.nombre}|${pago.dia}|$i") {
                if (i > 0) Divider(inset = 0.dp, endInset = 0.dp)
                if (fijo != null) {
                    FilaPagoDelMes(fijo, hoy, estadoDe(fijo), quitando == fijo.id, fijo.id in enCurso, onMarca, conQueSePago(cargoDe(fijo), finance)) {
                        if (cargoDe(fijo) != null) onPago(fijo) else onDia(fijo.due)
                    }
                } else {
                    FilaPrevista(pago.nombre, "${Fechas.diaSemana(pago.dia)} · ${pago.entrada.fuente}", -pago.importe) { onDia(pago.dia) }
                }
            }
        }
    }
}

/** Lo que también se espera y no sale de los pagos fijos: cargos de tarjeta e inversiones. Aquí no se confirma. */
@Composable
private fun otrosPrevistos(finance: FinanceModel): PaymentCalendar {
    val inv = finance.investments
    val inversion = stringResource(R.string.calendario_inversion)
    return PaymentCalendar(emptyList(), finance.cards.cardAccounts.mapNotNull { a -> finance.cards.summary(a)?.let { a.name to it } }, inv.plans) { id ->
        inv.holding(id)?.trimmedName ?: inversion
    }
}

/** El día que se abre solo en una semana: el primero con algo por pagar, si no hoy, y si no el primero con pagos. */
private fun diaDePartida(pagos: Payments, lunes: LocalDate, hoy: LocalDate): LocalDate =
    pagos.open.firstOrNull()?.due ?: hoy.takeIf { it.startOfWeek == lunes } ?: pagos.all.firstOrNull()?.due ?: lunes

/** Al pasar de página, la nueva entra por el lado de la flecha. De mes a semana se cierran las demás semanas. */
@Composable
private fun CalendarioDePagos(
    porMes: Boolean,
    ancla: LocalDate,
    paso: Int,
    hoy: LocalDate,
    porPagar: Long,
    marca: (LocalDate) -> DayMark,
    dia: LocalDate?,
    onMueve: (Long) -> Unit,
    onDia: (LocalDate) -> Unit,
) {
    val t = Stm.tokens
    val lunes = ancla.startOfWeek
    // El día de cada página, para seguir pintando la que se va.
    val paginas = remember { HashMap<Int, LocalDate>() }
    paginas[paso] = ancla
    val quieto = sinMovimiento()
    Column(Modifier.fillMaxWidth().clip(StmShapes.tarjeta).background(t.contraste).padding(horizontal = 6.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val titulo = if (porMes) "${Fechas.mesTitulo(ancla)} ${ancla.year}" else Fechas.semana(lunes)
            Text(
                titulo, Modifier.weight(1f).seFunde(titulo).anuncia(titulo).semantics { heading() },
                style = StmType.encabezado, color = t.sobreContraste,
            )
            Flecha(Iconos.chevronLeft, stringResource(if (porMes) R.string.calendario_mes_anterior else R.string.pagos_semana_anterior)) { onMueve(-1) }
            Flecha(Iconos.chevronRight, stringResource(if (porMes) R.string.calendario_mes_siguiente else R.string.pagos_semana_siguiente)) { onMueve(1) }
        }
        AnimatedContent(
            paso, if (quieto) Modifier.seFunde(paso) else Modifier,
            transitionSpec = {
                val lado = if (targetState > initialState) 1 else -1
                if (quieto) {
                    EnterTransition.None togetherWith ExitTransition.None using SizeTransform { _, _ -> snap() }
                } else {
                    slideInHorizontally(Movimiento.normal()) { it * lado } togetherWith slideOutHorizontally(Movimiento.normal()) { -it * lado } using
                        SizeTransform { _, _ -> Movimiento.normal() }
                }
            },
            label = "pagina",
        ) { n ->
            val suya = paginas[n] ?: ancla
            val suLunes = suya.startOfWeek
            val semanas = semanasDe(YearMonth.from(suya)).map { semana ->
                // Por semana se ven también sus días de los meses de al lado.
                if (!porMes && semana.firstNotNullOf { it }.startOfWeek == suLunes) (0L..6L).map { suLunes.plusDays(it) } else semana
            }
            Dias(semanas, 48.dp, hoy, marca, elegido = dia, onDia = onDia, soloSemana = suLunes.takeIf { !porMes })
        }
        SeAbre(porPagar.takeIf { !porMes }) { total ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.pagos_por_pagar), Modifier.weight(1f), style = StmType.detalle, color = t.sobreContraste2)
                Importe(total, contraste = true, rueda = true)
            }
        }
    }
}

@Composable
private fun Flecha(icono: Icono, descripcion: String, onClick: () -> Unit) {
    val t = Stm.tokens
    Box(Modifier.size(Dimens.zonaTactil).clip(StmShapes.completo).background(t.contrasteRelleno).tap(onClick = onClick), contentAlignment = Alignment.Center) {
        StmIcon(icono, t.sobreContraste, size = 20.dp, contentDescription = descripcion)
    }
}

/** Con la letra así de grande, lo que iba lado a lado va uno debajo de otro. */
@Composable
internal fun letraGrande() = LocalDensity.current.fontScale > LETRA_GRANDE

/** Los totales del mes, lo que queda por pagar, lo pagado y lo demás que se espera. */
@Composable
private fun ListasDelMes(
    finance: FinanceModel,
    pagos: Payments,
    otros: List<CalendarPayment>,
    hoy: LocalDate,
    reciente: String?,
    enCurso: Set<String>,
    quitando: String?,
    estadoDe: (ScheduledPayment) -> PaymentStatus,
    cargoDe: (ScheduledPayment) -> RecurringCharge?,
    onMarca: (ScheduledPayment) -> Unit,
    onDia: (LocalDate) -> Unit,
    onPago: (ScheduledPayment) -> Unit,
) {
    if (letraGrande()) {
        Total(stringResource(R.string.pagos_por_pagar), pagos.openTotal, Cifras.PAGOS_POR_PAGAR)
        Total(stringResource(R.string.pagos_pagado), pagos.paidTotal, Cifras.PAGOS_PAGADO)
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Total(stringResource(R.string.pagos_por_pagar), pagos.openTotal, Cifras.PAGOS_POR_PAGAR, Modifier.weight(1f))
            Total(stringResource(R.string.pagos_pagado), pagos.paidTotal, Cifras.PAGOS_PAGADO, Modifier.weight(1f))
        }
    }
    // Va aparte de lo que queda por pagar, pero a la vista: es dinero que también sale.
    val saldra = otros.filter { it.amount < 0 }.sumOf { it.amount }
    if (saldra != 0L) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.pagos_aparte_tarjetas_e_inversiones), Modifier.weight(1f), style = StmType.detalle, color = Stm.tokens.texto2)
            Importe(saldra)
        }
    }
    // Lo recién marcado no salta de lista: se ve cómo queda hecho donde se ha tocado. Lo recién deshecho, tampoco.
    // Lo devuelto a «por pagar» espera en «Pagado» a que se vaya su aviso.
    fun devuelto(p: ScheduledPayment) = claveDevuelto(p.id).let { it == reciente || it == quitando }
    val porPagar = pagos.all.filter { it.isExpense && !devuelto(it) && (it.isOpen || it.id == reciente || it.id == quitando || (it.status == PaymentStatus.Paid && estadoDe(it) != PaymentStatus.Paid)) }
    val pagados = pagos.all.filter { it.isExpense && (devuelto(it) || (it.status == PaymentStatus.Paid && it.id != reciente && it.id != quitando && estadoDe(it) == PaymentStatus.Paid)) }
    if (porPagar.isEmpty() && pagados.isEmpty()) {
        Nota(stringResource(R.string.pagos_sin_pagos_este_mes))
    } else {
        Lista(stringResource(R.string.pagos_por_pagar)) {
            if (porPagar.isEmpty()) Text(stringResource(R.string.pagos_nada_por_pagar), Modifier.padding(bottom = 8.dp), style = StmType.cuerpo, color = Stm.tokens.texto2)
            porPagar.forEachIndexed { i, p ->
                key(p.id) {
                    if (i > 0) Divider(inset = 0.dp, endInset = 0.dp)
                    FilaPagoDelMes(p, hoy, estadoDe(p), quitando == p.id, p.id in enCurso, onMarca, conQueSePago(cargoDe(p), finance)) { if (cargoDe(p) != null) onPago(p) else onDia(p.due) }
                }
            }
        }
    }
    if (pagos.income.isNotEmpty() || otros.isNotEmpty()) {
        Lista(stringResource(R.string.pagos_tambien_previsto)) {
            val filas = pagos.income.map { Triple(it.due, it.series.trimmedName, it.amount) to stringResource(R.string.pagos_ingreso) } +
                otros.map { Triple(it.day, it.name, it.amount) to it.source }
            filas.sortedBy { it.first.first }.forEachIndexed { i, (fila, origen) ->
                if (i > 0) Divider(inset = 0.dp, endInset = 0.dp)
                FilaPrevista(fila.second, "${Fechas.diaSemana(fila.first)} · $origen", fila.third) { onDia(fila.first) }
            }
        }
    }
    if (pagados.isNotEmpty()) {
        Lista(stringResource(R.string.pagos_pagado)) {
            pagados.forEachIndexed { i, p ->
                key(p.id) {
                    if (i > 0) Divider(inset = 0.dp, endInset = 0.dp)
                    FilaPagoDelMes(p, hoy, estadoDe(p), quitando = false, p.id in enCurso, onMarca, conQueSePago(cargoDe(p), finance), pagada = true) { if (cargoDe(p) != null) onPago(p) else onDia(p.due) }
                }
            }
        }
    }
}

/** Añade al día con qué se pagó. Nula si está por pagar. */
@Composable
private fun conQueSePago(charge: RecurringCharge?, finance: FinanceModel): ((String) -> String)? {
    val textos = charge?.let { textosPago(it, finance) } ?: return null
    val movement = charge.transactionId?.let(finance::movement)
    return { dia -> textos.fila(dia, movement) }
}

@Composable
internal fun Lista(titulo: String, contenido: @Composable ColumnScope.() -> Unit) = StmCard {
    Text(titulo, Modifier.padding(bottom = 4.dp).semantics { heading() }, style = StmType.cabecera, color = Stm.tokens.texto)
    contenido()
}

@Composable
private fun Total(rotulo: String, importe: Long, clave: String, modifier: Modifier = Modifier) = Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(rotulo, style = StmType.detalle, color = Stm.tokens.texto2)
    Importe(importe, Modifier.sitioDelDinero(clave), StmType.cifra, rueda = true)
}

@Composable
internal fun Nota(texto: String) = Text(texto, Modifier.padding(horizontal = 4.dp), style = StmType.detalle, color = Stm.tokens.texto2)

/**
 * Un pago con su casilla. Con la letra grande, el importe y el estado bajan para no cortar el nombre. [conQue] dice con qué se pagó.
 * En la lista de lo [pagada], la casilla hace lo mismo que la fila y TalkBack no se para en ella.
 */
@Composable
private fun FilaPagoDelMes(
    pago: ScheduledPayment,
    hoy: LocalDate,
    estado: PaymentStatus,
    quitando: Boolean,
    enCurso: Boolean,
    onMarca: (ScheduledPayment) -> Unit,
    conQue: ((String) -> String)?,
    pagada: Boolean = false,
    onClick: () -> Unit,
) {
    val grande = letraGrande()
    val dia = if (YearMonth.from(pago.due) == YearMonth.from(hoy)) Fechas.diaSemana(pago.due) else Fechas.dia(pago.due, hoy)
    val fecha = conQue?.invoke(dia) ?: dia
    val lee = if (conQue == null) null else "${pago.series.trimmedName}. ${fecha.replace(" · ", ", ")}. ${leido(Money.format(pago.amount))}. ${stringResource(R.string.pagos_pagado)}."
    val ver = verConQue(ingreso = false)
    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        CasillaDePago(
            estado == PaymentStatus.Paid && !quitando, enCurso, pago.series.trimmedName, if (pago.isOpen) ({ onMarca(pago) }) else null,
            abre = onClick.takeIf { pagada && lee != null },
        )
        val fila = if (lee == null) Modifier.weight(1f).tap(StmShapes.interior, onClick = onClick) else {
            Modifier.weight(1f).semantics {
                contentDescription = lee
                this.onClick(label = ver, action = null)
            }.tap(StmShapes.interior, onClick = onClick)
        }
        Row(
            fila.then(if (lee == null) Modifier else Modifier.clearAndSetSemantics {}).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (grande) 4.dp else 0.dp)) {
                Text(pago.series.trimmedName, style = StmType.cuerpoFuerte, color = Stm.tokens.texto, maxLines = if (grande) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                Text(fecha, style = StmType.detalle, color = Stm.tokens.texto2)
                if (grande) {
                    Importe(pago.amount)
                    Etiqueta(estado)
                }
            }
            if (!grande) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Importe(pago.amount)
                    Etiqueta(estado)
                }
            }
        }
    }
}

@Composable
private fun FilaPrevista(nombre: String, detalle: String, importe: Long, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 60.dp).tap(StmShapes.interior, onClick = onClick).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val grande = letraGrande()
    Column(Modifier.weight(1f)) {
        Text(nombre, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
        Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
        if (grande) Importe(importe)
    }
    if (!grande) Importe(importe)
}

/** «Marcar como pagado»: 32 a la vista y 48 de zona táctil. Se marca al tocarla; si no se guarda, se vacía. Con [abre] hace eso y no se lee. */
@Composable
private fun CasillaDePago(pagado: Boolean, enCurso: Boolean, nombre: String, onMarca: (() -> Unit)?, abre: (() -> Unit)? = null) {
    val t = Stm.tokens
    val lee = stringResource(R.string.pagos_marcar_de, nombre)
    val base = Modifier.size(Dimens.zonaTactil)
    val zona = if (abre != null) base.clearAndSetSemantics {}.clip(StmShapes.completo).tap(onClick = abre) else {
        base.clip(StmShapes.completo).tapToggle(pagado, Role.Checkbox, onMarca?.let { { _: Boolean -> it() } }).semantics { contentDescription = lee }
    }
    Box(
        zona,
        contentAlignment = Alignment.Center,
    ) {
        CasillaRedonda(pagado || enCurso, t.lima, t.sobreLima, gira = recuerdaSiTarda(enCurso))
    }
}

/** «Estado»: icono y palabra; el color solo acompaña. [texto] cambia la palabra. */
@Composable
internal fun Etiqueta(estado: PaymentStatus, texto: String? = null) {
    val t = Stm.tokens
    val (icono, rotulo) = when (estado) {
        PaymentStatus.Paid -> Iconos.check to R.string.pagos_pagado
        PaymentStatus.Due -> Iconos.clock to R.string.pagos_vence
        PaymentStatus.Overdue -> Iconos.circleAlert to R.string.pagos_vencido
        PaymentStatus.Scheduled -> Iconos.calendarDays to R.string.pagos_programado
        PaymentStatus.Past -> Iconos.calendarDays to R.string.pagos_sin_confirmar
    }
    val (fondo, color) = when (estado) {
        PaymentStatus.Paid -> t.lima to t.sobreLima
        PaymentStatus.Due -> t.acentoSuave to t.texto
        PaymentStatus.Overdue -> t.errorSuave to t.error
        PaymentStatus.Scheduled, PaymentStatus.Past -> t.relleno to t.texto
    }
    Etiqueta(icono, texto ?: stringResource(rotulo), fondo, color)
}

@Composable
internal fun Etiqueta(icono: Icono, texto: String, fondo: Color, color: Color) = Row(
    Modifier.heightIn(min = 26.dp).clip(StmShapes.completo).background(fondo).padding(start = 8.dp, end = 10.dp, top = 2.dp, bottom = 2.dp),
    horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically,
) {
    StmIcon(icono, color, size = 14.dp)
    Text(texto, style = StmType.detalleFuerte, color = color)
}

/** El desglose de un día: cada pago con sus acciones y, debajo, lo demás que se espera. */
@Composable
private fun DetalleDelDia(
    finance: FinanceModel,
    dia: LocalDate,
    hoy: LocalDate,
    pagos: Payments,
    otros: List<CalendarPayment>,
    enCurso: Set<String>,
    estadoDe: (ScheduledPayment) -> PaymentStatus,
    cargoDe: (ScheduledPayment) -> RecurringCharge?,
    onMarca: (ScheduledPayment) -> Unit,
    onRecordar: (ScheduledPayment) -> Unit,
    onPago: (ScheduledPayment) -> Unit,
    nav: Nav,
) {
    val delDia = pagos.on(dia)
    val otrosDelDia = otros.filter { it.day == dia }
    Text(Fechas.diaSemana(dia), Modifier.padding(horizontal = 4.dp).semantics { heading() }, style = StmType.encabezado, color = Stm.tokens.texto)
    if (delDia.isEmpty() && otrosDelDia.isEmpty()) Nota(stringResource(R.string.calendario_sin_pagos_este_dia))
    delDia.forEach { pago -> key(pago.id) { TarjetaDePago(finance, pago, cargoDe(pago), hoy, estadoDe(pago), pago.id !in enCurso, onMarca, onRecordar, onPago, nav) } }
    if (otrosDelDia.isNotEmpty()) {
        Lista(stringResource(R.string.pagos_tambien_previsto)) {
            otrosDelDia.forEachIndexed { i, p ->
                if (i > 0) Divider(inset = 0.dp, endInset = 0.dp)
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
                        Text(p.source, style = StmType.detalle, color = Stm.tokens.texto2)
                    }
                    Importe(p.amount)
                }
            }
        }
    }
}

@Composable
private fun TarjetaDePago(
    finance: FinanceModel,
    pago: ScheduledPayment,
    cargo: RecurringCharge?,
    hoy: LocalDate,
    estado: PaymentStatus,
    sePuede: Boolean,
    onMarca: (ScheduledPayment) -> Unit,
    onRecordar: (ScheduledPayment) -> Unit,
    onPago: (ScheduledPayment) -> Unit,
    nav: Nav,
) {
    val serie = pago.series
    val grande = letraGrande()
    val cada = if (serie.isOneOff) stringResource(R.string.pagos_una_vez) else serie.recurrence.title
    val pagado = estado == PaymentStatus.Paid
    val texto = when {
        pago.isOpen && !pagado -> cuandoVence(pago.due, hoy)
        pagado && !pago.isExpense -> stringResource(R.string.por_pagar_cobrado)
        else -> null
    }
    StmCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                LeadIcon(iconoPago(serie, finance.category(serie.categoryId)), Stm.tokens.relleno, Stm.tokens.texto, size = 48.dp)
                Column(Modifier.weight(1f)) {
                    Text(serie.trimmedName, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
                    Text(listOfNotNull(cada, finance.account(serie.accountId)?.name).joinToString(" · "), style = StmType.detalle, color = Stm.tokens.texto2)
                }
                if (!grande) Etiqueta(estado, texto)
            }
            if (grande) Etiqueta(estado, texto)
            Importe(pago.amount, style = StmType.cifraGrande)
            if (cargo != null) {
                PagadoCon(cargo, finance) { onPago(pago) }
            } else if (pago.isOpen) {
                Boton(
                    stringResource(if (pago.isExpense) R.string.pagos_marcar_como_pagado else R.string.pagos_marcar_como_cobrado), { onMarca(pago) },
                    Modifier.fillMaxWidth(), icono = Iconos.check, enabled = sePuede && !pagado,
                )
            }
            val cambiar = @Composable { m: Modifier -> Boton(stringResource(if (pagado) R.string.por_pagar_cambiar_el_pago else R.string.pagos_cambiar), { nav.go(Route.FormPagoFijo(serie.id)) }, m, TipoBoton.Secundario) }
            val recordar = @Composable { m: Modifier -> Boton(stringResource(R.string.pagos_recordarme), { onRecordar(pago) }, m, TipoBoton.Secundario) }
            if (grande) {
                cambiar(Modifier.fillMaxWidth())
                if (pago.isOpen && !pagado) recordar(Modifier.fillMaxWidth())
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    cambiar(Modifier.weight(1f))
                    if (pago.isOpen && !pagado) recordar(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Vacío o con error: un dibujo, una frase y una sola acción. Con [marcha], si tarda, el botón dice que está cargando. */
@Composable
internal fun Recado(icono: Icono, frase: String, detalle: String, accion: String, marcha: Action? = null, onClick: () -> Unit) = StmCard {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconoGrande(icono, 64.dp)
        Text(frase, Modifier.semantics { heading() }, style = StmType.encabezado, color = Stm.tokens.texto, textAlign = TextAlign.Center)
        Text(detalle, style = StmType.cuerpo, color = Stm.tokens.texto2, textAlign = TextAlign.Center)
        Boton(accion, onClick, Modifier.fillMaxWidth(), accion = marcha, cargando = stringResource(R.string.comun_cargando))
    }
}

/** Cargando: la forma del calendario y de la lista, quietas. Sale a los 300 ms, para no parpadear. */
@Composable
private fun CargandoPagos() {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(300)
        visible = true
    }
    if (!visible) return
    val lee = stringResource(R.string.comun_cargando)
    Box(Modifier.asoma().fillMaxWidth().height(320.dp).clip(StmShapes.tarjeta).background(Stm.tokens.contraste).semantics { contentDescription = lee })
    StmCard(Modifier.asoma().fillMaxWidth()) {
        repeat(3) {
            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp).height(20.dp).clip(StmShapes.grafico).background(Stm.tokens.rellenoFuerte))
        }
        Spacer(Modifier.height(4.dp))
    }
}
