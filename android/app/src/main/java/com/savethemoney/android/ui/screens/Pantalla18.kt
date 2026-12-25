package com.savethemoney.android.ui.screens

import android.content.Intent
import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.GroupedSpending
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.ReportKind
import com.savethemoney.android.data.ReportPeriod
import com.savethemoney.android.data.SpendingReport
import com.savethemoney.android.data.biggestRise
import com.savethemoney.android.data.monthContaining
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.BarrasComparadas
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.ColorBarra
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.EtiquetaGrafico
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.GrupoDeBarras
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.LeyendaBarras
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo
import com.savethemoney.android.ui.tituloAnterior
import java.time.LocalDate

/** Lo que se elige en una hoja de Informes. */
private enum class EnInformes { Periodo, Categoria }

/** 18 Informes: ingresos y gastos de seis meses, o un periodo por categoría, etiqueta o beneficiario. Se comparten como texto. */
@Composable
fun Pantalla18(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val tracking = finance.tracking
    var vista by rememberSaveable { mutableIntStateOf(0) }
    var kind by rememberSaveable { mutableStateOf(ReportKind.Expense) }
    var period by rememberSaveable { mutableStateOf(ReportPeriod.ThisMonth) }
    var categoria by rememberSaveable { mutableStateOf<String?>(null) }
    var encima by rememberSaveable { mutableStateOf<EnInformes?>(null) }
    val recarga = rememberAction()
    LaunchedEffect(finance.recent) { tracking.loadReports() }
    val hoy = finance.today()
    val inicioMes = finance.household.monthStartDay
    val movimientos = tracking.reportMovements
    val categorias = finance.categories
    // Cada informe recorre todos los movimientos: se recuerdan y solo se rehacen si cambian sus datos o los filtros.
    val informe = { p: ClosedRange<LocalDate>, k: ReportKind, solo: String? -> SpendingReport(movimientos, categorias, p, k, setOfNotNull(solo), inicioMes) }
    val seis = ReportPeriod.Last6Months.range(hoy, inicioMes)
    val ingresos = remember(movimientos, categorias, seis, inicioMes) { informe(seis, ReportKind.Income, null) }
    val gastos = remember(movimientos, categorias, seis, inicioMes) { informe(seis, ReportKind.Expense, null) }
    val actual = remember(movimientos, categorias, period, hoy, kind, categoria, inicioMes) { informe(period.range(hoy, inicioMes), kind, categoria) }
    val anterior = remember(movimientos, categorias, period, hoy, kind, categoria, inicioMes) { informe(period.previousRange(hoy, inicioMes), kind, categoria) }
    val sube = remember(movimientos, categorias, hoy, inicioMes) { biggestRise(movimientos, categorias, monthContaining(hoy, inicioMes), inicioMes) }
    val agrupacion = when (vista) {
        2 -> GroupedSpending.Grouping.Tag
        3 -> GroupedSpending.Grouping.Payee
        else -> null
    }
    val agrupado = remember(agrupacion, movimientos, categorias, period, hoy, inicioMes) { agrupacion?.let { tracking.grouped(it, categorias, period) }.orEmpty() }
    val context = LocalContext.current
    val resources = LocalResources.current
    val compartir = {
        val texto = when {
            agrupacion != null -> textoAgrupado(agrupacion, agrupado, period, resources)
            vista == 1 -> textoInforme(actual, anterior, period, finance.category(categoria)?.name, resources)
            else -> textoIngresosGastos(ingresos, gastos, resources)
        }
        val envio = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, resources.getString(R.string.informes_informe_de_save_the_money)).putExtra(Intent.EXTRA_TEXT, texto)
        context.startActivity(Intent.createChooser(envio, resources.getString(R.string.informes_compartir_informe)))
    }
    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.informes_informes), nav::back) {
                if (tracking.reportsLoaded) BotonIcono(Iconos.share2, stringResource(R.string.informes_compartir), compartir, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Mas, nav),
        snackbar = tracking.error?.takeIf { tracking.reportsLoaded }?.let { e -> { AvisoAbajo(e) } },
        overlay = encima?.let { que ->
            {
                val cerrar = { encima = null }
                when (que) {
                    EnInformes.Periodo -> HojaElegir(stringResource(R.string.informes_periodo), ReportPeriod.entries.map { p -> Eleccion(stringResource(p.titulo), p == period) { period = p } }, cerrar)
                    EnInformes.Categoria -> HojaElegir(
                        stringResource(R.string.comun_categoria),
                        listOf(Eleccion(stringResource(R.string.informes_todas), categoria == null) { categoria = null }) +
                            finance.categories(if (kind == ReportKind.Expense) CategoryKind.Expense else CategoryKind.Income).map { x -> Eleccion(x.name, x.id == categoria) { categoria = x.id } },
                        cerrar,
                    )
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!tracking.reportsLoaded) {
                if (tracking.error == null || recarga.busy) CargandoLista()
                else EstadoPantalla(
                    Iconos.circleAlert, stringResource(R.string.informes_no_llegan), stringResource(R.string.patrimonio_revisa_la_conexion),
                    stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
                ) { recarga.run { tracking.loadReports() } }
                return@Column
            }
            ChipRow(Modifier.fillMaxWidth()) {
                listOf(R.string.informes_ingresos_y_gastos, R.string.informes_por_categoria, R.string.informes_por_etiqueta, R.string.informes_por_beneficiario)
                    .forEachIndexed { i, nombre -> Chip(stringResource(nombre), selected = i == vista, onClick = { vista = i }) }
            }
            if (vista == 0) {
                SeisMeses(ingresos, gastos)
                Grupo(
                    null,
                    { FilaDato(stringResource(R.string.informes_ahorro_medio), stringResource(R.string.informes_lo_que_te_queda_cada_mes)) { Importe(ingresos.averagePerMonth - gastos.averagePerMonth) } },
                    sube?.let { s ->
                        {
                            val mes = Fechas.mes(s.previous.atDay(1))
                            FilaElegir(
                                stringResource(R.string.informes_categoria_que_mas_sube), s.title,
                                s.percent?.let { stringResource(R.string.informes_sube_con_porcentaje, it, mes) } ?: stringResource(R.string.informes_sube, mes),
                            ) { nav.go(Route.Presupuesto) }
                        }
                    },
                )
            } else {
                if (vista == 1) {
                    Segmented(ReportKind.entries.map { stringResource(it.titulo) }, kind.ordinal, {
                        kind = ReportKind.entries[it]
                        categoria = null
                    })
                }
                Grupo(
                    null,
                    { FilaElegir(stringResource(R.string.informes_periodo), stringResource(period.titulo)) { encima = EnInformes.Periodo } },
                    if (vista != 1) null else ({ FilaElegir(stringResource(R.string.comun_categoria), finance.category(categoria)?.name ?: stringResource(R.string.informes_todas)) { encima = EnInformes.Categoria } }),
                )
                if (agrupacion != null) {
                    Agrupado(agrupacion, agrupado)
                } else {
                    Total(actual, anterior, period, sube?.title?.takeIf { kind == ReportKind.Expense && period == ReportPeriod.ThisMonth && categoria == null })
                    PorCategoria(actual)
                }
            }
            Ayuda(stringResource(if (agrupacion == GroupedSpending.Grouping.Tag) R.string.informes_un_movimiento_con_varias_etiquetas else R.string.informes_no_cuentan))
        }
    }
}

/** Ingresos y gastos de los últimos seis meses, un par de barras por mes. Al tocar un mes salen sus cifras; al entrar, las del de ahora. */
@Composable
private fun SeisMeses(ingresos: SpendingReport, gastos: SpendingReport) = StmCard {
    val t = Stm.tokens
    val entra = ColorBarra(t.lima, t.texto)
    val sale = ColorBarra(t.acento)
    val meses = ingresos.byMonth.zip(gastos.byMonth)
    var elegido by rememberSaveable(meses.last().first.month.toString()) { mutableIntStateOf(meses.lastIndex) }
    val (cobrado, gastado) = meses[elegido]
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column {
            Text(stringResource(R.string.informes_ingresos_y_gastos), Modifier.semantics { heading() }, style = StmType.cabecera, color = t.texto)
            Etiqueta(stringResource(R.string.informes_ultimos_6_meses))
        }
        EtiquetaGrafico("${Fechas.mesTitulo(cobrado.month.atDay(1))} ${cobrado.month.year}", elegido, meses.size) {
            CifraDeEtiqueta(cobrado.amount, stringResource(R.string.comparar_de_ingresos))
            CifraDeEtiqueta(-gastado.amount, stringResource(R.string.comparar_de_gastos))
        }
        BarrasComparadas(
            meses.map { (i, g) ->
                val dia = i.month.atDay(1)
                GrupoDeBarras(
                    Fechas.mes(dia).take(3), listOf(i.amount to entra, g.amount to sale),
                    stringResource(R.string.informes_ingresos_gastos, Fechas.mesTitulo(dia), i.month.year, Money.format(i.amount), Money.format(g.amount)),
                )
            },
            Modifier.height(if (letraGrande()) 176.dp else 152.dp), elegido = elegido, entrada = recuerdaEntrada("informes.meses", meses.size * 2),
        ) { elegido = it }
        LeyendaBarras(listOf(entra to stringResource(R.string.informes_ingresos), sale to stringResource(R.string.informes_gastos)))
    }
}

/** Lo gastado o ingresado en el periodo, la media y cómo va frente al anterior. */
@Composable
private fun Total(informe: SpendingReport, anterior: SpendingReport, period: ReportPeriod, sube: String?) = StmCard {
    val gasto = informe.kind == ReportKind.Expense
    val alDia = Money.format(informe.averagePerDay)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Etiqueta(stringResource(if (gasto) R.string.informes_gastado else R.string.informes_ingresado))
            Importe(if (gasto) -informe.total else informe.total, style = StmType.cifraGrande, rueda = true)
        }
        Etiqueta(
            listOfNotNull(
                if (informe.byMonth.size > 1) stringResource(R.string.informes_media_al_mes_y_al_dia, Money.format(informe.averagePerMonth), alDia) else stringResource(R.string.informes_al_dia, alDia),
                sube?.let { stringResource(R.string.informes_la_que_mas_sube, it) },
            ).joinToString(" "),
        )
        comparacion(informe, anterior, period, LocalResources.current)?.let { Etiqueta(it) }
    }
}

@Composable
private fun PorCategoria(informe: SpendingReport) {
    if (informe.byCategory.isEmpty()) return Ayuda(stringResource(R.string.informes_no_hay_movimientos_en_este_periodo))
    val signo = if (informe.kind == ReportKind.Expense) -1 else 1
    val entrada = recuerdaEntrada("informes.categorias", informe.byCategory.size)
    Grupo(
        stringResource(R.string.informes_por_categoria),
        *informe.byCategory.mapIndexed { i, fila ->
            @Composable {
                FilaInforme(fila.title, fila.amount * signo, fila.share, pluralStringResource(R.plurals.informes_porcentaje_y_movimientos, fila.count, Math.round(fila.share * 100).toInt(), fila.count), entrada, i)
            }
        }.toTypedArray(),
    )
}

@Composable
private fun Agrupado(agrupacion: GroupedSpending.Grouping, filas: List<GroupedSpending>) {
    val etiquetas = agrupacion == GroupedSpending.Grouping.Tag
    if (filas.isEmpty()) return Ayuda(stringResource(if (etiquetas) R.string.informes_no_hay_movimientos_con_etiquetas else R.string.informes_no_hay_movimientos_con))
    val tope = filas.maxOf { it.spent }.coerceAtLeast(1)
    val entrada = recuerdaEntrada(if (etiquetas) "informes.etiquetas" else "informes.beneficiarios", filas.size)
    Grupo(
        stringResource(agrupacion.titulo),
        *filas.mapIndexed { i, fila ->
            @Composable {
                val cuantos = pluralStringResource(R.plurals.informes_movimientos, fila.count, fila.count)
                FilaInforme(
                    if (etiquetas) "#${fila.title}" else fila.title, -fila.spent, fila.spent.toDouble() / tope,
                    if (fila.income > 0) stringResource(R.string.informes_con_ingresos, cuantos, Money.format(fila.income)) else cuantos, entrada, i,
                )
            }
        }.toTypedArray(),
    )
}

/** Una fila con su cifra (debajo, con la letra grande) y una barra de cuánto pesa. */
@Composable
private fun FilaInforme(nombre: String, importe: Long, parte: Double, detalle: String, entrada: Entrada, orden: Int) = Column(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    val t = Stm.tokens
    val grande = letraGrande()
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(nombre, style = StmType.cuerpo, color = t.texto)
            if (grande) Importe(importe)
        }
        if (!grande) Importe(importe)
    }
    Progress(parte.toFloat(), color = t.acento, entrada = entrada, orden = orden)
    Etiqueta(detalle)
}

/** Los gastos por etiqueta o por beneficiario en texto, con importes completos. */
private fun textoAgrupado(agrupacion: GroupedSpending.Grouping, filas: List<GroupedSpending>, period: ReportPeriod, resources: Resources): String {
    val marca = if (agrupacion == GroupedSpending.Grouping.Tag) "#" else ""
    return (listOf("${resources.getString(agrupacion.titulo)} · ${resources.getString(period.titulo).lowercase()}") + filas.map { "$marca${it.title}: ${Money.format(it.spent, options = Money.Display.Standard)}" })
        .joinToString("\n")
}

/**
 * "+12 % · +40,00 € frente al mes pasado a estas alturas".
 * Nulo si no hay nada que comparar.
 */
private fun comparacion(informe: SpendingReport, anterior: SpendingReport, period: ReportPeriod, resources: Resources): String? {
    if (informe.total <= 0 && anterior.total <= 0) return null
    val (diferencia, porcentaje) = informe.change(anterior)
    if (diferencia == 0L) return resources.getString(R.string.informes_igual_que, resources.getString(period.tituloAnterior))
    val pct = porcentaje?.let { (if (it > 0) "+" else "") + "$it % · " } ?: ""
    return resources.getString(R.string.informes_frente_a, pct + Money.format(diferencia, signed = true, options = Money.display.copy(plusSign = true)), resources.getString(period.tituloAnterior))
}

/** El informe por categorías en texto, siempre con importes completos (no respeta el modo incógnito). */
private fun textoInforme(informe: SpendingReport, anterior: SpendingReport, period: ReportPeriod, categoria: String?, resources: Resources): String {
    val e = { minor: Long -> Money.format(minor, options = Money.Display.Standard) }
    val (diferencia, porcentaje) = informe.change(anterior)
    return buildString {
        appendLine("${resources.getString(informe.kind.titulo)} · ${resources.getString(period.titulo)}" + (categoria?.let { " · $it" } ?: ""))
        appendLine(resources.getString(R.string.informes_del_al, Fechas.numerica(informe.range.start), Fechas.numerica(informe.range.endInclusive)))
        appendLine(resources.getString(R.string.informes_total, e(informe.total)))
        appendLine(resources.getString(R.string.informes_media_por_dia, e(informe.averagePerDay)))
        appendLine(resources.getString(R.string.informes_frente_a_2, resources.getString(period.tituloAnterior), Money.format(diferencia, signed = true, options = Money.Display.Standard)) + (porcentaje?.let { " ($it %)" } ?: ""))
        if (informe.byCategory.isNotEmpty()) appendLine()
        informe.byCategory.forEach { appendLine(resources.getString(R.string.informes_movimientos_3, it.title, e(it.amount), Math.round(it.share * 100), it.count.toString())) }
    }.trimEnd()
}

/** Ingresos y gastos de los últimos 6 meses en texto, con importes completos. */
private fun textoIngresosGastos(ingresos: SpendingReport, gastos: SpendingReport, resources: Resources): String {
    val e = { minor: Long -> Money.format(minor, options = Money.Display.Standard) }
    return buildString {
        appendLine(resources.getString(R.string.informes_ingresos_y_gastos_ultimos_6_meses))
        ingresos.byMonth.zip(gastos.byMonth).forEach { (i, g) ->
            appendLine(resources.getString(R.string.informes_ingresos_gastos, Fechas.mesTitulo(i.month.atDay(1)), i.month.year, e(i.amount), e(g.amount)))
        }
        appendLine(resources.getString(R.string.informes_ahorro_medio_al_mes, Money.format(ingresos.averagePerMonth - gastos.averagePerMonth, signed = true, options = Money.Display.Standard)))
    }.trimEnd()
}
