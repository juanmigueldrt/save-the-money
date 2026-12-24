package com.savethemoney.android.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.PayFrequency
import com.savethemoney.android.data.PaySchedule
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.FilaPaso
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.tapSelect
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo

/** 44 Día de cobro: de ahí salen los periodos del presupuesto. Sólo lo ve quien lo guarda. */
@Composable
fun Pantalla44(nav: Nav) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val budgets = finance.budgets
    val action = rememberAction()
    LaunchedEffect(Unit) { if (!budgets.isLoaded) budgets.load() }
    // Hasta que llega lo guardado no se puede editar: se escribiría un cobro mensual encima del que ya hay.
    // Al guardar, el periodo cambia y se vuelve a cargar: ahí ya no hace falta esperar.
    var haLlegado by rememberSaveable { mutableStateOf(false) }
    if (budgets.isLoaded) haLlegado = true
    if (!haLlegado) return SinCargar(stringResource(R.string.dia_de_cobro_dia_de_cobro), budgets, action, nav)
    val actual = budgets.schedule
    val hoy = finance.today()
    var frecuencia by rememberSaveable { mutableStateOf(actual.frequency) }
    var dia1 by rememberSaveable { mutableStateOf(actual.day1) }
    var dia2 by rememberSaveable { mutableStateOf(actual.day2 ?: maxOf(15, actual.day1 + 1)) }
    var ancla by rememberSaveable { mutableStateOf(actual.anchor ?: hoy) }
    var eligeFecha by remember { mutableStateOf(false) }
    val schedule = PaySchedule(
        frecuencia, dia1, if (frecuencia == PayFrequency.TwiceMonthly) dia2 else null, if (frecuencia.usesAnchor) ancla else null,
    )
    val guardar = {
        action.run {
            schedule.issue?.let { throw AppError.InvalidInput(it) }
            budgets.save(schedule)
            nav.back()
        }
    }
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.dia_de_cobro_dia_de_cobro), nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.comun_guardar), enabled = !action.busy, onClick = guardar) },
        snackbar = action.error?.let { e -> { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Snackbar(e) } } },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.selectableGroup()) {
                Grupo(stringResource(R.string.dia_de_cobro_cuando_cobras), *PayFrequency.entries.map { f -> @Composable { FilaRadio(stringResource(f.titulo), f == frecuencia) { frecuencia = f } } }.toTypedArray())
            }
            when (frecuencia) {
                PayFrequency.Monthly -> Grupo(null, { FilaDia(R.string.dia_de_cobro_el_dia, dia1, 1..31) { dia1 = it } })
                PayFrequency.TwiceMonthly -> Grupo(
                    null,
                    { FilaDia(R.string.dia_de_cobro_primer_dia, dia1, 1..30) { dia1 = it } },
                    { FilaDia(R.string.dia_de_cobro_segundo_dia, dia2, 2..31) { dia2 = it } },
                )
                else -> Grupo(null, { FilaElegir(stringResource(R.string.dia_de_cobro_un_dia_que_cobraste), Fechas.largo(ancla, hoy)) { eligeFecha = true } })
            }
            val issue = schedule.issue
            if (issue != null) {
                Alerta(issue, error = true)
            } else {
                val periodo = schedule.period(hoy)
                Grupo(
                    stringResource(R.string.dia_de_cobro_periodo_de_hoy),
                    { FilaDato(stringResource(R.string.dia_de_cobro_del), Fechas.largo(periodo.start, hoy)) },
                    { FilaDato(stringResource(R.string.dia_de_cobro_al), Fechas.largo(periodo.end, hoy)) },
                )
            }
            Ayuda(stringResource(R.string.dia_de_cobro_el_presupuesto_va_de_un_cobro), Iconos.info)
        }
    }
    if (eligeFecha) SelectorFecha(ancla, { ancla = it }) { eligeFecha = false }
}

@Composable
private fun FilaDia(@StringRes nombre: Int, dia: Int, dias: IntRange, onDia: (Int) -> Unit) = FilaPaso(
    stringResource(nombre), "$dia", onMenos = if (dia > dias.first) ({ onDia(dia - 1) }) else null, onMas = if (dia < dias.last) ({ onDia(dia + 1) }) else null,
)

@Composable
private fun FilaRadio(texto: String, elegida: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).tapSelect(elegida, Role.RadioButton, onClick).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val t = Stm.tokens
    Text(texto, Modifier.weight(1f), style = if (elegida) StmType.cuerpoFuerte else StmType.cuerpo, color = t.texto)
    Box(Modifier.size(24.dp).border(2.dp, if (elegida) t.texto else t.bordeControl, StmShapes.completo), contentAlignment = Alignment.Center) {
        if (elegida) Box(Modifier.size(10.dp).background(t.texto, StmShapes.completo))
    }
}
