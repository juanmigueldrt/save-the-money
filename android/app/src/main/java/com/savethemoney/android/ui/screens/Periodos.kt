package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.BudgetPeriod
import com.savethemoney.android.data.ExtraBudget
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.BudgetModel
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.AlLadoODebajo
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.conEuroPegado
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.panel.anuncia
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.launch

// PeriodViews.swift: selector de periodo, «Puedes gastar hoy», día de cobro y presupuestos extra.

/** ‹ Diciembre ›, compartido por Presupuesto y Flujo. Tocar el título vuelve al periodo de hoy o hace [onTitulo]. */
@Composable
internal fun SelectorPeriodo(budgets: BudgetModel, onTitulo: (() -> Unit)? = null) {
    val t = Stm.tokens
    val scope = rememberCoroutineScope()
    val period = budgets.period
    val rango = "${BudgetPeriod.dayMonth(period.start)} – ${BudgetPeriod.dayMonth(period.end)}"
    val fechas = if (budgets.isCurrentPeriod) stringResource(R.string.periodos_en_curso, rango) else rango
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        BotonIcono(Iconos.chevronLeft, stringResource(R.string.periodos_periodo_anterior), { scope.launch { budgets.showPrevious() } }, tipo = TipoBoton.Tarjeta)
        Column(
            Modifier.weight(1f).heightIn(min = 48.dp).tap(StmShapes.interior) { if (onTitulo != null) onTitulo() else scope.launch { budgets.showCurrent() } }.anuncia("${period.title}. $fechas"),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Text(period.title, style = StmType.cuerpoFuerte, color = t.texto, textAlign = TextAlign.Center)
            Text(fechas, style = StmType.detalle, color = t.texto2, textAlign = TextAlign.Center)
        }
        BotonIcono(Iconos.chevronRight, stringResource(R.string.periodos_periodo_siguiente), { scope.launch { budgets.showNext() } }, tipo = TipoBoton.Tarjeta)
    }
}

/** Cuánto puedes gastar hoy y cuántos días faltan para cobrar, del periodo en curso. */
@Composable
internal fun GastarHoyCard(budgets: BudgetModel, finance: FinanceModel) {
    val t = Stm.tokens
    val insights = budgets.insights(finance.categories)
    val dias = insights.daysToPayday
    StmCard(color = t.contraste) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.periodos_puedes_gastar_hoy), style = StmType.cabecera, color = t.sobreContraste)
            ImporteSuelto(Money.escrito(insights.perDay), StmType.cifraEnorme, t.sobreContraste)
            Text(
                when {
                    // Solo si lo que falta ya sale de lo que el reparto aparta para ahorrar.
                    insights.usandoElAhorro -> pluralStringResource(R.plurals.periodos_te_has_pasado_usando_el_ahorro_faltan_dias, dias, dias, Money.format(-insights.left).conEuroPegado())
                    insights.left < 0 -> pluralStringResource(R.plurals.periodos_te_has_pasado_faltan_dias, dias, dias, Money.format(-insights.left).conEuroPegado())
                    // Solo si la cifra deja fuera de verdad lo que el reparto aparta para ahorrar.
                    insights.sinTocarElAhorro -> pluralStringResource(R.plurals.periodos_para_gastar_sin_tocar_el_ahorro, dias, dias, Money.format(insights.left).conEuroPegado())
                    else -> pluralStringResource(R.plurals.periodos_te_quedan_faltan_dias, dias, dias, Money.format(insights.left).conEuroPegado())
                },
                style = StmType.detalle, color = t.sobreContraste2,
            )
            if (!budgets.hasOwnSchedule) Text(stringResource(R.string.periodos_dinos_cuando_cobras_en_presupuesto), style = StmType.detalle, color = t.sobreContraste2)
        }
    }
}

/** Presupuestos aparte del del periodo (p. ej. «Vacaciones»), con lo gastado en cada uno. */
@Composable
internal fun ExtrasSection(budgets: BudgetModel, finance: FinanceModel, nav: Nav) = StmCard {
    val t = Stm.tokens
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(stringResource(R.string.periodos_presupuestos_extra), Modifier.weight(1f).semantics { heading() }, style = StmType.cabecera, color = t.texto)
        Boton(stringResource(R.string.comun_anadir), { nav.go(Route.FormExtra()) }, tipo = TipoBoton.Secundario, icono = Iconos.plus)
    }
    if (budgets.extraBudgets.isEmpty()) {
        Text(stringResource(R.string.periodos_para_controlar_un_gasto_concreto), Modifier.padding(top = 8.dp), style = StmType.detalle, color = t.texto2)
    }
    val entrada = recuerdaEntrada("presupuesto.extras", budgets.extraBudgets.size)
    budgets.extraBudgets.forEachIndexed { i, extra ->
        if (i > 0) LineaFila(0.dp)
        key(extra.id) { ExtraRow(extra, gastadoExtra(budgets, finance, extra), entrada, i) { nav.go(Route.FormExtra(extra.id)) } }
    }
}

/** Sus fechas pueden salirse del periodo: se piden sus movimientos aparte. Nulo mientras llegan. */
@Composable
private fun gastadoExtra(budgets: BudgetModel, finance: FinanceModel, extra: ExtraBudget): Long? {
    val gastado by produceState<Long?>(null, extra, finance.recent, finance.categories) {
        value = extra.spent(budgets.movements(extra), finance.categories)
    }
    return gastado
}

@Composable
private fun ExtraRow(extra: ExtraBudget, gastado: Long?, entrada: Entrada, orden: Int, onClick: () -> Unit) {
    val t = Stm.tokens
    val spent = gastado ?: 0
    val over = spent > extra.limit
    val fechas = extra.endsOn?.let { stringResource(R.string.periodos_del_al, Fechas.corto(extra.startsOn), Fechas.corto(it)) } ?: stringResource(R.string.periodos_desde_el_sin_fecha_de_fin, Fechas.corto(extra.startsOn))
    val cuanto = @Composable {
        ImporteSuelto(
            ImporteEscrito.conPlantilla(stringResource(R.string.periodos_de), Money.escrito(spent, symbol = false), Money.escrito(extra.limit)),
            StmType.detalleFuerte, if (over) t.error else t.texto,
        )
    }
    Column(Modifier.fillMaxWidth().tap(onClick = onClick).padding(top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            IconoGrande(Iconos.flag)
            AlLadoODebajo(
                Modifier.weight(1f),
                nombre = {
                    Column {
                        Text(extra.name, style = StmType.cuerpoFuerte, color = t.texto)
                        Text(if (extra.isFavorite) stringResource(R.string.periodos_favorito, fechas) else fechas, style = StmType.detalle, color = t.texto2)
                    }
                },
                valor = cuanto,
            )
        }
        // Lo primero que llega sale ya puesto: no es un cambio.
        key(gastado == null) {
            Progress(
                if (extra.limit > 0) (spent.toDouble() / extra.limit).toFloat() else 0f, color = if (over) t.error else t.lima,
                entrada = entrada.takeIf { gastado != null }, orden = orden, clave = "extra:${extra.id}".takeIf { gastado != null },
            )
        }
    }
}
