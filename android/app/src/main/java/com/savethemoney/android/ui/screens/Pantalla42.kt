package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.InvestmentPlan
import com.savethemoney.android.data.InvestmentText
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurrenceUnit
import com.savethemoney.android.data.parseDecimal
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import java.util.UUID

/** Lo que se abre encima del formulario de un plan. */
private enum class EnPlan { Activo, Cada, Cuenta, Aviso, Borrar }

/** 42 Nuevo plan de aportación o editar [planId]. */
@Composable
fun Pantalla42(nav: Nav, planId: String?) {
    val finance = LocalSession.current.finance ?: return
    val inv = finance.investments
    val hoy = finance.today()
    val action = rememberAction()
    val editando = rememberFila(planId, action.busy) { id -> inv.plans.firstOrNull { it.id == id } }
    if (planId != null && editando == null) return NoEncontrado(nav)
    var activo by rememberSaveable { mutableStateOf(editando?.holdingId ?: inv.activeHoldings.firstOrNull()?.id) }
    var importe by rememberSaveable { mutableStateOf(editando?.let { Money.input(it.amountMinor) }.orEmpty()) }
    var cada by rememberSaveable { mutableIntStateOf(editando?.every ?: 1) }
    var unidad by rememberSaveable { mutableStateOf(editando?.unit ?: RecurrenceUnit.Month) }
    var cuenta by rememberSaveable { mutableStateOf(editando?.accountId) }
    var inicio by rememberSaveable { mutableStateOf(editando?.startDay ?: hoy) }
    var rentabilidad by rememberSaveable { mutableStateOf(editando?.let { InvestmentText.plain(it.expectedAnnualReturn) } ?: "5") }
    var aviso by rememberSaveable { mutableStateOf(if (editando != null) editando.remindDaysBefore else 1) }
    var encima by rememberSaveable { mutableStateOf<EnPlan?>(null) }
    var eligeFecha by remember { mutableStateOf(false) }
    recuerdaCambios(activo, importe, cada, unidad, cuenta, inicio, rentabilidad, aviso, accion = action)
    // Identificador del plan nuevo, uno por formulario: reintentar el alta con el mismo no crea otro.
    val idPlan = rememberSaveable { UUID.randomUUID().toString() }
    val resources = LocalResources.current
    val recurrencia = Recurrence(cada, unidad)

    val borrador = run {
        val id = activo
        val dinero = Money.entered(importe)
        val tasa = parseDecimal(rentabilidad, maxFractionDigits = 2)
        if (id == null || dinero == null || tasa == null) null
        else (editando ?: InvestmentPlan(idPlan, inv.householdId, id, amountMinor = dinero, startsOn = inicio.toString())).copy(
            amountMinor = dinero, every = cada, unit = unidad, accountId = cuenta, startsOn = inicio.toString(),
            expectedAnnualReturn = tasa, remindDaysBefore = aviso,
        )
    }

    fun guardar() = action.run {
        if (activo == null) noVale(resources.getString(R.string.form_plan_elige_un_activo), "activo")
        val item = borrador ?: noVale(resources.getString(R.string.form_plan_escribe_el_importe_y_la), if (Money.entered(importe) == null) "importe" else "rentabilidad")
        item.issue?.let { noVale(it, if (item.amountMinor <= 0) "importe" else null) }
        inv.save(item)
        action.cierra(nav)
    }

    val sinAviso = stringResource(R.string.form_plan_sin_aviso)
    val textoDeAviso = @Composable { dias: Int? -> if (dias == null) sinAviso else textoAviso(dias).replaceFirstChar(Char::uppercase) }
    StmScreen(
        topBar = { CabeceraInterna(stringResource(if (editando == null) R.string.form_plan_nuevo_plan else R.string.form_plan_editar_plan), nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.comun_guardar), accion = action, onClick = ::guardar) },
        overlay = encima?.let { que ->
            {
                val cerrar = { encima = null }
                when (que) {
                    EnPlan.Activo -> HojaElegir(stringResource(R.string.activo_activo), inv.activeHoldings.map { h -> Eleccion(h.trimmedName, h.id == activo) { activo = h.id } }, cerrar)
                    EnPlan.Cada -> HojaElegir(
                        stringResource(R.string.comun_cada),
                        Recurrence.Common.map { r ->
                            Eleccion(r.title, r == recurrencia) {
                                cada = r.every
                                unidad = r.unit
                            }
                        },
                        cerrar,
                    )
                    // El que ya tuviera, aunque no sea de los habituales, también sale.
                    EnPlan.Aviso -> HojaElegir(
                        stringResource(R.string.form_plan_aviso),
                        (listOf(null, 0, 1, 3) + aviso).distinct().map { d -> Eleccion(textoDeAviso(d), d == aviso) { aviso = d } }, cerrar,
                    )
                    EnPlan.Cuenta -> HojaCuentas(stringResource(R.string.form_plan_sale_de), stringResource(R.string.form_activo_ninguna_cuenta), finance, cuenta, { cuenta = it }, cerrar)
                    EnPlan.Borrar -> DialogoConfirmar(stringResource(R.string.form_plan_borrar_este_plan), stringResource(R.string.form_plan_las_compras_que_ya_apuntaste_no), stringResource(R.string.comun_borrar), cerrar, marcha = action) {
                        if (editando != null) {
                            action.run {
                                inv.delete(editando)
                                action.cierra(nav)
                            }
                        }
                    }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val nombreActivo = inv.holding(activo)?.trimmedName ?: stringResource(R.string.form_plan_elige_uno)
            if (editando == null) {
                Grupo(null, { FilaElegir(stringResource(R.string.activo_activo), nombreActivo, error = action.falta("activo", activo)) { encima = EnPlan.Activo } })
            } else {
                val ganancia = inv.holding(editando.holdingId)?.let(inv::position)?.gainFraction
                val estado = if (editando.isPaused) stringResource(R.string.form_plan_en_pausa) else editando.nextDue(hoy)?.let { Fechas.dia(it, hoy) } ?: stringResource(R.string.form_plan_terminado)
                Grupo(
                    null,
                    { FilaDato(stringResource(R.string.activo_activo), nombreActivo) },
                    { FilaDato(stringResource(if (editando.isPaused) R.string.form_plan_estado else R.string.form_plan_proxima), estado) },
                    { FilaDato(stringResource(R.string.form_plan_invertido_con_el_plan), Money.escrito(editando.invested(inv.trades, hoy))) },
                    { FilaDato(stringResource(R.string.form_plan_rentabilidad_del_activo), ganancia?.let(InvestmentText::percent) ?: "—") },
                )
            }
            CampoNombre(stringResource(R.string.comun_importe), importe, { importe = it }, null, action.falta("importe", importe), foco = editando == null, dinero = true, cuentas = true)
            Grupo(
                null,
                { FilaElegir(stringResource(R.string.comun_cada), recurrencia.title) { encima = EnPlan.Cada } },
                { FilaElegir(stringResource(R.string.form_plan_sale_de), finance.account(cuenta)?.name ?: stringResource(R.string.form_activo_ninguna_cuenta)) { encima = EnPlan.Cuenta } },
                { FilaElegir(stringResource(R.string.form_plan_primera_aportacion), Fechas.largo(inicio, hoy)) { eligeFecha = true } },
                { FilaElegir(stringResource(R.string.form_plan_aviso), textoDeAviso(aviso)) { encima = EnPlan.Aviso } },
            )
            CampoNumero(stringResource(R.string.form_plan_rentabilidad_anual_supuesta), rentabilidad, { rentabilidad = it }, null, porcentaje = true, error = action.falta("rentabilidad", rentabilidad))
            borrador?.takeIf { it.issue == null }?.let { plan ->
                Grupo(
                    stringResource(R.string.form_plan_si_se_cumple),
                    { FilaDato(stringResource(R.string.form_plan_en_1_ano), Money.escrito(plan.projectedValue(12))) },
                    { FilaDato(stringResource(R.string.form_plan_en_5_anos), Money.escrito(plan.projectedValue(60))) },
                )
            }
            Ayuda(stringResource(R.string.form_plan_es_una_cuenta_con_lo_que_supones))
            if (editando != null) Boton(stringResource(R.string.form_plan_borrar_plan), { encima = EnPlan.Borrar }, Modifier.fillMaxWidth(), TipoBoton.Destructivo, accion = action)
        }
    }
    if (eligeFecha) SelectorFecha(inicio, { inicio = it }) { eligeFecha = false }
}
