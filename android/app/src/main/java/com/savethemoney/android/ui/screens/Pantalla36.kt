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
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.compartir
import com.savethemoney.android.ui.components.AlLadoODebajo
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.escribirPdfPagos
import com.savethemoney.android.ui.ficheroExportar
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.datosPdfPagos
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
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
    val estado = datosPdfPagos(finance, mes)
    val bills = (estado as? EstadoTarjeta.Lista)?.datos
    val action = rememberAction()
    val recarga = rememberAction()
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.pagos_del_mes_pdf_de_pagos), nav::back) },
        bottomBar = {
            PieAccion(stringResource(R.string.pagos_del_mes_crear_pdf), enabled = bills?.lines.orEmpty().isNotEmpty(), accion = action, cargando = stringResource(R.string.comun_un_momento)) {
                if (bills != null) action.run {
                    val fichero = ficheroExportar(context, bills.fileName)
                    withContext(Dispatchers.IO) { escribirPdfPagos(bills, finance.household.name, hoy, fichero, resources) }
                    compartir(context, fichero, "application/pdf")
                }
            }
        },
    ) {
        Column(Modifier.seFunde(bills == null, Movimiento.normal()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Segmentos(listOf(stringResource(R.string.pagos_del_mes_este_mes), stringResource(R.string.pagos_del_mes_el_mes_que_viene)), if (siguiente) 1 else 0) { siguiente = it == 1 }
            if (bills == null) {
                // Al reintentar, el mensaje se queda y es su botón el que dice que está cargando.
                if (estado == EstadoTarjeta.Cargando && !recarga.busy) {
                    CargandoLista()
                } else {
                    Recado(Iconos.circleAlert, stringResource(R.string.pagos_no_llegan), stringResource(R.string.panel_revisa_la_conexion), stringResource(R.string.comun_reintentar), recarga) {
                        recarga.run { finance.load() }
                    }
                }
                return@Column
            }
            StmCard {
                Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.pagos_del_mes_total_de, Fechas.mes(mes.atDay(1))), style = StmType.detalle, color = Stm.tokens.texto2)
                    ImporteSuelto(Money.escrito(bills.total), StmType.cifraGrande, Stm.tokens.texto)
                    if (!siguiente) Text(stringResource(R.string.pagos_del_mes_quedan_por_pagar, Money.format(bills.open)), style = StmType.detalle, color = Stm.tokens.texto2)
                }
            }
            if (bills.lines.isEmpty()) {
                Ayuda(stringResource(R.string.pagos_del_mes_no_hay_pagos_fijos_este_mes))
            } else {
                Grupo(null, *bills.lines.map { l -> @Composable { FilaDelPdf(l, if (YearMonth.from(l.due) == mes) "${l.due.dayOfMonth}" else Fechas.cercana(l.due, hoy), YearMonth.from(l.due) == mes) } }.toTypedArray())
            }
            Ayuda(stringResource(R.string.pagos_del_mes_salen_los_cargos_de_suscripciones))
        }
    }
}

/**
 * Un cargo, con su [dia] (y el mes, si viene de antes). Si no caben o con la letra grande, el importe y el estado bajan para no cortar el nombre.
 * [soloNumero]: el día es una cifra suelta, en Outfit.
 */
@Composable
private fun FilaDelPdf(linea: MonthlyBills.Line, dia: String, soloNumero: Boolean) = Row(
    Modifier.fillMaxWidth().heightIn(min = 68.dp).semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 8.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    val t = Stm.tokens
    Text(dia, Modifier.widthIn(min = 24.dp), style = if (soloNumero) StmType.cuerpoFuerte.numeros else StmType.cuerpoFuerte, color = t.texto2)
    AlLadoODebajo(
        Modifier.weight(1f), hueco = 10.dp,
        nombre = {
            Column {
                Text(linea.name, style = StmType.cuerpoFuerte, color = t.texto)
                linea.accountName?.let { Text(it, style = StmType.detalle, color = t.texto2) }
            }
        },
        valor = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ImporteSuelto(Money.escrito(linea.amount), StmType.cuerpoFuerte, t.texto)
                Etiqueta(linea.status)
            }
        },
    )
}
