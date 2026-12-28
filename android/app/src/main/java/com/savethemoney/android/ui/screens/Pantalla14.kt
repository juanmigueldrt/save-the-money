package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Budget
import com.savethemoney.android.data.BudgetGroup
import com.savethemoney.android.data.BudgetPeriod
import com.savethemoney.android.data.BudgetReport
import com.savethemoney.android.data.BudgetTemplate
import com.savethemoney.android.data.Escalera
import com.savethemoney.android.data.FlexBudget
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.BudgetModel
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.Vista
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.frases
import com.savethemoney.android.ui.graficos.FrasesGraficos
import com.savethemoney.android.ui.graficos.GraficoEscalera
import com.savethemoney.android.ui.graficos.importeDe
import com.savethemoney.android.ui.graficos.nombreDe
import com.savethemoney.android.ui.iconoCategoria
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.SeAbre
import com.savethemoney.android.ui.movimiento.haLlegadoA
import com.savethemoney.android.ui.movimiento.recuerdaColor
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.recuerdaMedida
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import kotlin.math.abs

/** 14 Presupuesto: lo que puedes gastar hoy, el reparto o la vista flexible, las categorías y los presupuestos extra. */
@Composable
fun Pantalla14(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val budgets = finance.budgets
    val action = rememberAction()
    var eligiendoPeriodo by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { budgets.load() }
    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.presupuesto_presupuesto), nav::back) {
                BotonIcono(Iconos.calendarDays, stringResource(R.string.dia_de_cobro_dia_de_cobro), { nav.go(Route.DiaDeCobro) }, tipo = TipoBoton.Tarjeta)
                if (budgets.budget != null) {
                    BotonIcono(Iconos.pencil, stringResource(R.string.presupuesto_editar_presupuesto), { nav.go(Route.EditarPresupuesto()) }, tipo = TipoBoton.Tarjeta)
                }
            }
        },
        destino = Destino(Tab.Mas, nav),
        snackbar = budgets.error?.takeIf { budgets.isLoaded }?.let { e -> { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Snackbar(e) } } },
        overlay = if (eligiendoPeriodo) {
            { SelectorPeriodos(budgets) { eligiendoPeriodo = false } }
        } else null,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SelectorPeriodo(budgets) { eligiendoPeriodo = true }
            when {
                budgets.isLoaded -> Contenido(budgets, finance, nav)
                budgets.error != null -> EstadoPantalla(
                    Iconos.circleAlert, stringResource(R.string.presupuesto_no_llega), stringResource(R.string.prestado_revisa_la_conexion),
                    stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
                ) { action.run { budgets.load() } }
                else -> CargandoLista()
            }
        }
    }
}

@Composable
private fun Contenido(budgets: BudgetModel, finance: FinanceModel, nav: Nav) {
    val report = budgets.report(finance.categories)
    val plantilla = budgets.budget?.template ?: BudgetTemplate.FiftyThirtyTwenty
    val reparto = "${plantilla.needs}/${plantilla.wants}/${plantilla.savings}"
    // Sin presupuesto y sin nada apuntado no hay reparto que enseñar.
    val hayAlgo = budgets.budget != null || report.base > 0 || report.totalSpent != 0L
    if (budgets.isCurrentPeriod && hayAlgo) GastarHoyCard(budgets, finance)
    if (budgets.budget == null) SinPresupuesto(budgets.proposal, nav)
    if (hayAlgo) {
        Segmented(listOf(reparto, stringResource(R.string.editar_presupuesto_flexible)), if (Vista.presupuestoFlexible) 1 else 0, { Vista.setPresupuestoFlexible(it == 1) })
        if (Vista.presupuestoFlexible) {
            Flexible(FlexBudget(report, finance.planning.series, finance.today()), previstos = budgets.budget.hayPrevistos)
        } else {
            val conLineas = BudgetGroup.entries.map { it to report.lines(it) }
            val entrada = recuerdaEntrada("presupuesto", report.groups.size + conLineas.sumOf { it.second.size })
            Lista(stringResource(R.string.presupuesto_reparto, reparto)) {
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    report.groups.forEachIndexed { i, g -> LineaGasto(g.group.title, g.spent, g.allocated, entrada, i, "presupuesto:${g.group.name}", fuerte = true) }
                }
            }
            var orden = report.groups.size
            conLineas.forEach { (grupo, lineas) ->
                val antes = orden
                orden += lineas.size
                if (lineas.isNotEmpty()) {
                    Lista(grupo.title) {
                        lineas.forEachIndexed { i, linea ->
                            if (i > 0) LineaFila(0.dp)
                            key(linea.category.id) {
                                LineaGasto(
                                    linea.category.name, linea.spent, linea.available, entrada, antes + i, "presupuesto:${linea.category.id}",
                                    Modifier.tap { nav.go(Route.Movimientos) }.padding(vertical = 10.dp), iconoCategoria(linea.category), arrastre = linea.carried,
                                )
                            }
                        }
                    }
                }
            }
            TarjetaEscalera(Escalera.de(report), budgets.period, budgets.isCurrentPeriod, nav)
            Cifras(budgets, report, finance)
        }
    }
    if (report.uncategorized > 0) {
        StmCard(onClick = { nav.go(Route.Movimientos) }) {
            FilaDato(stringResource(R.string.presupuesto_gastos_sin_categoria), stringResource(R.string.presupuesto_ponles_categoria_en_movimientos), 0.dp) {
                ImporteSuelto(Money.escrito(report.uncategorized), StmType.cuerpoFuerte, Stm.tokens.texto)
            }
        }
    }
    ExtrasSection(budgets, finance, nav)
}

/** Aún no hay presupuesto en este periodo: crear uno desde cero o partir del último. */
@Composable
private fun SinPresupuesto(ultimo: Budget?, nav: Nav) = StmCard(padding = 24.dp) {
    val t = Stm.tokens
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        IconoGrande(Iconos.chartPie, 72.dp)
        Text(stringResource(R.string.presupuesto_aun_no_hay), Modifier.semantics { heading() }, style = StmType.encabezado, color = t.texto, textAlign = TextAlign.Center)
        Text(stringResource(R.string.presupuesto_mientras_tanto), style = StmType.cuerpo, color = t.texto2, textAlign = TextAlign.Center)
        Boton(stringResource(R.string.presupuesto_crear_presupuesto), { nav.go(Route.EditarPresupuesto(deCero = true)) }, Modifier.fillMaxWidth(), icono = Iconos.plus)
        if (ultimo != null) {
            Boton(stringResource(R.string.presupuesto_partir_del_de, ultimo.period.title.lowercase()), { nav.go(Route.EditarPresupuesto()) }, Modifier.fillMaxWidth(), TipoBoton.Texto)
        }
    }
}

/** Lo gastado frente a lo que hay: nombre, «X de Y» y barra; en rojo y con lo que sobra de más si se pasa, cuando la barra llega. */
@Composable
private fun LineaGasto(
    nombre: String,
    gastado: Long,
    limite: Long?,
    entrada: Entrada,
    orden: Int,
    clave: String,
    modifier: Modifier = Modifier,
    icono: Icono? = null,
    fuerte: Boolean = false,
    arrastre: Long = 0,
) {
    val t = Stm.tokens
    val parte = when {
        limite == null -> 0f
        limite > 0 -> (gastado.toDouble() / limite).toFloat()
        else -> if (gastado > 0) 1f else 0f
    }
    val medida = recuerdaMedida(parte, clave)
    val sePasa = limite != null && gastado > limite
    val pasado = sePasa && medida.haLlegadoA()
    val color by recuerdaColor(if (pasado) t.error else t.texto)
    // «80 de 120,00 €» es un importe suelto: los euros en negrita y lo demás en normal.
    val cuanto = if (limite == null) Money.escrito(gastado) else ImporteEscrito.conPlantilla(stringResource(R.string.presupuesto_de_2), Money.escrito(gastado, symbol = false), Money.escrito(limite))
    val grande = letraGrande()
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (icono != null) StmIcon(icono, t.texto, size = 20.dp)
            Column(Modifier.weight(1f)) {
                Text(nombre, style = if (fuerte) StmType.cuerpoFuerte else StmType.cuerpo, color = t.texto)
                if (grande) ImporteSuelto(cuanto, StmType.detalleFuerte, color, rueda = true, clave = clave)
            }
            if (!grande) ImporteSuelto(cuanto, StmType.detalleFuerte, color, rueda = true, clave = clave)
        }
        if (limite != null) {
            // El porcentaje y «12,00 € por encima», sueltos: en Outfit, con los euros en negrita.
            val detalle = listOfNotNull(
                if (limite > 0 && !fuerte) ImporteEscrito.texto("${gastado.coerceAtLeast(0) * 100 / limite}\u00A0%") else null,
                if (pasado) ImporteEscrito.conPlantilla(stringResource(R.string.presupuesto_por_encima), Money.escrito(gastado - limite)) else null,
            ).reduceOrNull { a, b -> a + ImporteEscrito.texto(" · ") + b }
            // Juntas: el hueco del detalle se abre con su separación.
            Column {
                Progress(parte, color = if (sePasa) t.error else t.lima, entrada = entrada, orden = orden, medida = medida)
                SeAbre(detalle) {
                    ImporteSuelto(it, StmType.detalle, if (pasado) t.error else t.texto2, Modifier.padding(top = 6.dp).seFunde(pasado), rueda = true)
                }
            }
        }
        if (arrastre != 0L) {
            Text(
                if (arrastre < 0) stringResource(R.string.presupuesto_incluye_de_menos_del_periodo, Money.format(-arrastre)) else stringResource(R.string.presupuesto_incluye_que_sobro_del_periodo, Money.format(arrastre)),
                style = StmType.detalle, color = t.texto2,
            )
        }
    }
}

@Composable
private fun Cifras(budgets: BudgetModel, report: BudgetReport, finance: FinanceModel) {
    val insights = budgets.insights(finance.categories)
    val conPresupuesto = budgets.budget != null
    val previstos = budgets.budget.hayPrevistos
    val queda = report.base - report.totalSpent
    Grupo(
        stringResource(R.string.presupuesto_tus_cifras),
        // Con ingresos previstos, los de verdad se dicen aparte.
        if (!previstos) null else ({ FilaDato(stringResource(R.string.presupuesto_ingresos_del_periodo), Money.escrito(report.income)) }),
        { FilaDato(stringResource(if (previstos) R.string.editar_presupuesto_ingresos_previstos else R.string.presupuesto_ingresos_del_periodo), Money.escrito(report.base)) },
        { FilaDato(stringResource(R.string.editar_presupuesto_gastado)) { Importe(-report.totalSpent) } },
        { FilaDato(stringResource(if (queda < 0) R.string.editar_presupuesto_gastado_de_mas else R.string.presupuesto_te_queda), Money.escrito(abs(queda))) },
        if (!conPresupuesto) null else ({
            val libre = insights.unbudgeted
            FilaDato(stringResource(if (libre < 0) R.string.presupuesto_limites_por_encima_de_lo_previsto else R.string.presupuesto_queda_por_presupuestar), Money.escrito(abs(libre)))
        }),
        if (!conPresupuesto || !budgets.isCurrentPeriod) null else ({ FilaDato(stringResource(R.string.presupuesto_al_ritmo_de_hoy_gastaras), Money.escrito(insights.projectedSpent)) }),
    )
}

/** Lo que dice la escalera debajo del título: «Este mes sale más…» solo si es el periodo de ahora. */
internal fun saleMas(falta: Boolean, actual: Boolean): Int = when {
    !falta -> R.string.escalera_de_lo_que_entra
    actual -> R.string.escalera_sale_mas
    else -> R.string.escalera_sale_mas_otro
}

/**
 * «Lo que queda del mes» (GRAFICOS.md, «Escalera»), encima de «Tus cifras» y con sus mismas cifras: de los ingresos a lo que
 * queda. Sin ingresos no hay dibujo: se pide el primero. Con la letra grande, el dibujo va sin rótulos y sus datos, en filas.
 */
@Composable
private fun TarjetaEscalera(escalera: Escalera, periodo: BudgetPeriod, actual: Boolean, nav: Nav) = StmCard {
    val t = Stm.tokens
    val falta = escalera.teQueda < 0
    Text(
        stringResource(if (falta) R.string.escalera_lo_que_falta else R.string.escalera_lo_que_queda), Modifier.semantics { heading() },
        style = StmType.cabecera, color = t.texto,
    )
    Spacer(Modifier.height(4.dp))
    if (escalera.vacia) {
        Text(stringResource(R.string.escalera_falta_un_ingreso, Fechas.mes(periodo.end)), style = StmType.cuerpo, color = t.texto2)
        Spacer(Modifier.height(12.dp))
        Boton(stringResource(R.string.escalera_anadir_ingreso), { nav.go(Route.FormMovimiento(income = true)) }, tipo = TipoBoton.Secundario, icono = Iconos.plus)
        return@StmCard
    }
    Text(stringResource(saleMas(falta, actual)), style = StmType.detalle, color = t.texto2)
    Spacer(Modifier.height(6.dp))
    val nombres = escalera.barras.map { nombreDe(it) }
    val frase = FrasesGraficos(LocalResources.current.frases(), Money.display).escalera(escalera)
    GraficoEscalera(escalera, frase)
    if (letraGrande()) {
        escalera.barras.forEachIndexed { i, barra ->
            LineaFila(0.dp)
            val rojo = barra.tipo == Escalera.Tipo.TeQueda && barra.importe < 0
            FilaDato(nombres[i], lado = 0.dp) { ImporteSuelto(importeDe(barra), StmType.cuerpoFuerte, if (rojo) t.error else t.texto) }
        }
    }
}

/** Si no se han escrito ingresos previstos, se reparte lo que ha entrado de verdad. */
private val Budget?.hayPrevistos: Boolean get() = this != null && expectedIncome > 0

/** Lo que queda para lo que no son pagos fijos ni ahorro, y de dónde sale. */
@Composable
private fun Flexible(flex: FlexBudget, previstos: Boolean) {
    val t = Stm.tokens
    val pasado = flex.remaining < 0
    StmCard {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(if (pasado) R.string.presupuesto_gastado_de_mas_en_lo_flexible else R.string.presupuesto_te_queda_para_lo_flexible), style = StmType.detalle, color = t.texto2)
            ImporteSuelto(Money.escrito(abs(flex.remaining)), StmType.cifraGrande, if (pasado) t.error else t.texto)
            Progress(
                if (flex.flexible > 0) (flex.flexibleSpent.toDouble() / flex.flexible).coerceIn(0.0, 1.0).toFloat() else if (flex.flexibleSpent > 0) 1f else 0f,
                color = if (pasado) t.error else t.lima, entrada = recuerdaEntrada("presupuesto.flexible"),
            )
            flex.perDay?.let { Text(pluralStringResource(R.plurals.presupuesto_unos_al_dia, flex.daysLeft, Money.format(it), flex.daysLeft), style = StmType.detalleFuerte, color = t.texto) }
        }
    }
    Grupo(
        stringResource(R.string.presupuesto_de_donde_sale),
        { FilaDato(stringResource(if (previstos) R.string.editar_presupuesto_ingresos_previstos else R.string.presupuesto_ingresos_del_periodo), Money.escrito(flex.income)) },
        { FilaDato(stringResource(R.string.pagos_fijos_pagos_fijos), Money.escrito(flex.fixed), stringResource(R.string.presupuesto_gastados_en_sus_categorias, Money.format(flex.fixedSpent))) },
        { FilaDato(stringResource(R.string.presupuesto_ahorro_previsto), Money.escrito(flex.savings)) },
        { FilaDato(stringResource(R.string.presupuesto_para_lo_flexible), Money.escrito(flex.flexible)) },
        { FilaDato(stringResource(R.string.presupuesto_gastado_en_lo_flexible)) { Importe(-flex.flexibleSpent) } },
    )
    Ayuda(stringResource(R.string.presupuesto_lo_flexible_es))
}
