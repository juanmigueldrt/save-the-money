package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.InvestmentPlan
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.RecurrenceUnit
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.InvestmentModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.FilasVivas
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import java.time.LocalDate
import java.time.YearMonth

/** 27 Aportaciones automáticas: lo que suman al mes, cada plan con su interruptor y lo que toca este mes. */
@Composable
fun Pantalla27(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val inv = finance.investments
    val hoy = finance.today()
    val action = rememberAction()
    val nuevo = { nav.go(Route.FormPlan()) }
    val planes = inv.livePlans
    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.cartera_aportaciones), nav::back) {
                if (inv.activeHoldings.isNotEmpty()) BotonIcono(Iconos.plus, stringResource(R.string.form_plan_nuevo_plan), nuevo, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Mas, nav),
        snackbar = when {
            action.error != null -> {
                {
                    if (action.repetible) AvisoAbajo(action.error.orEmpty(), stringResource(R.string.comun_reintentar), action::repite) else AvisoAbajo(action.error.orEmpty())
                }
            }
            else -> inv.error?.takeIf { inv.isLoaded }?.let { e -> { AvisoAbajo(e) } }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                !inv.isLoaded && inv.error != null && !action.busy -> EstadoPantalla(
                    Iconos.circleAlert, stringResource(R.string.cartera_no_llegan), stringResource(R.string.patrimonio_revisa_la_conexion),
                    stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
                ) { action.run { inv.load() } }
                !inv.isLoaded -> CargandoLista()
                planes.isEmpty() && inv.activeHoldings.isEmpty() -> EstadoPantalla(
                    Iconos.chartColumn, stringResource(R.string.inversiones_recurrentes_no_hay), stringResource(R.string.inversiones_recurrentes_anade_antes_un_activo_en_la),
                    stringResource(R.string.cartera_anadir_un_activo), Iconos.plus,
                ) { nav.go(Route.FormActivo()) }
                planes.isEmpty() -> EstadoPantalla(
                    Iconos.repeat, stringResource(R.string.inversiones_recurrentes_no_hay), stringResource(R.string.inversiones_recurrentes_un_plan_no_compra_nada_solo),
                    stringResource(R.string.form_plan_nuevo_plan), Iconos.plus, onClick = nuevo,
                )
                else -> {
                    AlMes(inv)
                    FilasVivas(planes, { it.id }, lista = "planes", hueco = 12.dp) { plan -> TarjetaPlan(plan, inv, hoy, action, nav) }
                    val cargos = inv.charges(YearMonth.from(hoy))
                    if (cargos.isNotEmpty()) {
                        Grupo(
                            stringResource(R.string.inversiones_recurrentes_este_mes),
                            *cargos.map { c ->
                                @Composable { FilaDato(Fechas.dia(c.due, hoy), Money.escrito(c.plan.amountMinor), inv.holding(c.plan.holdingId)?.trimmedName) }
                            }.toTypedArray(),
                        )
                    }
                    Ayuda(stringResource(R.string.inversiones_recurrentes_un_plan_no_compra_nada_solo), Iconos.info)
                }
            }
        }
    }
}

@Composable
private fun AlMes(inv: InvestmentModel) = StmCard {
    val (activos, pausados) = inv.planCounts
    Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val en = pluralStringResource(R.plurals.inversiones_recurrentes_al_mes_en, activos, activos)
        Etiqueta(if (pausados > 0) stringResource(R.string.inversiones_recurrentes_y_en_pausa, en, pausados) else en)
        ImporteSuelto(Money.escrito(inv.monthlyPlanned), StmType.cifraGrande, Stm.tokens.texto)
    }
}

@Composable
private fun TarjetaPlan(plan: InvestmentPlan, inv: InvestmentModel, hoy: LocalDate, action: Action, nav: Nav) {
    val importe = "${Money.format(plan.amountMinor)} ${cadaCuanto(plan)}"
    val proxima = plan.nextDue(hoy)
    val detalle = when {
        plan.isPaused -> stringResource(R.string.inversiones_recurrentes_en_pausa, importe)
        proxima == null -> stringResource(R.string.inversiones_recurrentes_terminado, importe)
        else -> stringResource(R.string.inversiones_recurrentes_proxima, importe, Fechas.cercana(proxima, hoy))
    }
    val vibra = recuerdaVibracion()
    // Lo que se acaba de pedir: el interruptor no espera a que se guarde y, si no se guarda, vuelve solo.
    var pedido by remember(plan.id) { mutableStateOf<Boolean?>(null) }
    val cambia: (Boolean) -> Unit = { on ->
        action.run {
            pedido = on
            try {
                inv.setPaused(!on, plan)
            } catch (e: AppError) {
                vibra(Vibra.Error)
                throw e
            } finally {
                pedido = null
            }
        }
    }
    Grupo(
        null,
        {
            FilaCambia(
                inv.holding(plan.holdingId)?.trimmedName ?: stringResource(R.string.activo_activo), pedido ?: !plan.isPaused, detalle,
                onChange = cambia,
            )
        },
        { FilaDato(stringResource(R.string.form_plan_invertido_con_el_plan), Money.escrito(plan.invested(inv.trades, hoy))) },
        { FilaElegir(stringResource(R.string.form_plan_editar_plan)) { nav.go(Route.FormPlan(plan.id)) } },
    )
}

/** «cada mes», «cada 3 meses». */
@Composable
private fun cadaCuanto(plan: InvestmentPlan): String =
    if (plan.every == 1) {
        stringResource(
            when (plan.unit) {
                RecurrenceUnit.Week -> R.string.inversiones_recurrentes_cada_semana
                RecurrenceUnit.Month -> R.string.inversiones_recurrentes_cada_mes
                RecurrenceUnit.Year -> R.string.inversiones_recurrentes_cada_ano
            },
        )
    } else {
        stringResource(R.string.inversiones_recurrentes_cada, periodo(plan.recurrence))
    }
