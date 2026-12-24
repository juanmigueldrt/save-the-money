package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.MonthlyBills
import com.savethemoney.android.data.PaymentStatus
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.compartir
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.escribirPdfPagos
import com.savethemoney.android.ui.ficheroExportar
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.YearMonth

/** 36 PDF de pagos: los cargos del mes, cómo va cada uno y el PDF para compartir o imprimir. */
@Composable
fun Pantalla36(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val context = LocalContext.current
    val resources = LocalResources.current
    val hoy = finance.today()
    var siguiente by rememberSaveable { mutableStateOf(false) }
    val mes = YearMonth.from(hoy).plusMonths(if (siguiente) 1 else 0)
    val bills = MonthlyBills(finance.planning.series, mes, finance.accounts)
    val estados = finance.planning.schedule.between(mes.atDay(1), mes.atEndOfMonth()).associate { (it.series.id to it.due) to it.status }
    val action = rememberAction()
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.pagos_del_mes_pdf_de_pagos), nav::back) },
        bottomBar = {
            PieAccion(stringResource(R.string.pagos_del_mes_crear_pdf), enabled = bills.lines.isNotEmpty() && !action.busy) {
                action.run {
                    val fichero = ficheroExportar(context, bills.fileName)
                    withContext(Dispatchers.IO) { escribirPdfPagos(bills, finance.household.name, hoy, fichero, resources) }
                    compartir(context, fichero, "application/pdf")
                }
            }
        },
        snackbar = action.error?.let { e -> { AvisoAbajo(e) } },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Segmentos(listOf(stringResource(R.string.pagos_del_mes_este_mes), stringResource(R.string.pagos_del_mes_el_mes_que_viene)), if (siguiente) 1 else 0) { siguiente = it == 1 }
            StmCard {
                Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.pagos_del_mes_total_de, Fechas.mes(mes.atDay(1))), style = StmType.detalle, color = Stm.tokens.texto2)
                    Text(Money.format(bills.total), style = StmType.cifraGrande, color = Stm.tokens.texto)
                    if (!siguiente) Text(stringResource(R.string.pagos_del_mes_quedan_por_pagar, Money.format(-finance.planning.schedule.month(mes).openTotal)), style = StmType.detalle, color = Stm.tokens.texto2)
                }
            }
            if (bills.lines.isEmpty()) {
                Ayuda(stringResource(R.string.pagos_del_mes_no_hay_pagos_fijos_este_mes))
            } else {
                Grupo(null, *bills.lines.map { l -> @Composable { FilaDelPdf(l, estados[l.seriesId to l.due]) } }.toTypedArray())
            }
            Ayuda(stringResource(R.string.pagos_del_mes_salen_los_cargos_de_suscripciones))
        }
    }
}

/** Un cargo. Con la letra grande, el importe y el estado bajan para no cortar el nombre. */
@Composable
private fun FilaDelPdf(linea: MonthlyBills.Line, estado: PaymentStatus?) = Row(
    Modifier.fillMaxWidth().heightIn(min = 68.dp).semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 8.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    val t = Stm.tokens
    val grande = letraGrande()
    val importe = @Composable {
        Text(Money.format(linea.amount), style = StmType.cuerpoFuerte, color = t.texto)
        if (estado != null) Etiqueta(estado)
    }
    Text("${linea.due.dayOfMonth}", Modifier.widthIn(min = 24.dp), style = StmType.cuerpoFuerte, color = t.texto2)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (grande) 4.dp else 0.dp)) {
        Text(linea.name, style = StmType.cuerpoFuerte, color = t.texto)
        linea.accountName?.let { Text(it, style = StmType.detalle, color = t.texto2) }
        if (grande) importe()
    }
    if (!grande) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) { importe() }
}
