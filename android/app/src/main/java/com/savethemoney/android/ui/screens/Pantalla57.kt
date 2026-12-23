package com.savethemoney.android.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.MonthComparison
import com.savethemoney.android.data.ReportKind
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.BarrasComparadas
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.Divider
import com.savethemoney.android.ui.components.EtiquetaGrafico
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.LeyendaDelMes
import com.savethemoney.android.ui.panel.coloresDelMes
import com.savethemoney.android.ui.panel.datosComparar
import com.savethemoney.android.ui.panel.detalleDelMes
import com.savethemoney.android.ui.panel.diferencia
import com.savethemoney.android.ui.panel.esqueletoVisible
import com.savethemoney.android.ui.panel.nombreDelMes
import com.savethemoney.android.ui.panel.paresDelMes
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** 57 Comparar: lo gastado o ingresado este mes frente al anterior, por semanas, y en qué categorías cambia. */
@Composable
fun Pantalla57(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val tracking = finance.tracking
    var kind by rememberSaveable { mutableStateOf(ReportKind.Expense) }
    val recarga = rememberAction()
    LaunchedEffect(finance.recent) { tracking.loadReports() }
    val reintenta = {
        recarga.run {
            finance.load()
            tracking.loadReports()
        }
    }
    val estado = datosComparar(finance)
    val datos = (estado as? EstadoTarjeta.Lista)?.datos
    val mes = remember(datos, kind) { datos?.mes(kind) }
    val context = LocalContext.current
    val resources = LocalResources.current

    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.comparar_comparar), nav::back) {
                if (mes != null) {
                    BotonIcono(Iconos.share2, stringResource(R.string.comparar_compartir), {
                        val envio = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, textoComparacion(mes, resources))
                        context.startActivity(Intent.createChooser(envio, resources.getString(R.string.comparar_compartir)))
                    }, tipo = TipoBoton.Tarjeta)
                }
            }
        },
        destino = Destino(Tab.Mas, nav),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) {
            when {
                mes != null -> {
                    AvisoDatosViejos(finance, finance.error ?: tracking.error, recarga.busy, reintenta)
                    ChipRow {
                        ReportKind.entries.forEach { k -> Chip(stringResource(k.titulo), selected = k == kind, onClick = { kind = k }) }
                    }
                    Grafico(mes)
                    DondeCambia(mes)
                }
                estado == EstadoTarjeta.Cargando || recarga.busy -> CargandoComparacion()
                estado == EstadoTarjeta.Vacia -> Recado(
                    Iconos.chartColumn, stringResource(R.string.comparar_aun_no_hay), faltaUnMes(finance), stringResource(R.string.comparar_anadir_gasto),
                ) { nav.go(Route.FormMovimiento()) }
                else -> Recado(
                    Iconos.circleAlert, stringResource(R.string.comparar_no_llega), stringResource(R.string.prestado_revisa_la_conexion), stringResource(R.string.comun_reintentar), reintenta,
                )
            }
        }
    }
}

/** «Hace falta un mes completo de gastos. Llevas 9 días.», contados desde el primer movimiento. */
@Composable
private fun faltaUnMes(finance: FinanceModel): String {
    val hoy = finance.today()
    val primero = finance.tracking.reportMovements.minOfOrNull { it.day }?.takeIf { !it.isAfter(hoy) } ?: return stringResource(R.string.comparar_falta_un_mes)
    val dias = ChronoUnit.DAYS.between(primero, hoy).toInt() + 1
    return pluralStringResource(R.plurals.comparar_llevas_dias, dias, dias)
}

/** La frase, las barras por semanas y el detalle de la elegida: al abrir, la semana en curso. */
@Composable
private fun Grafico(mes: MonthComparison) = StmCard {
    val t = Stm.tokens
    var elegida by rememberSaveable(mes.month.toString()) { mutableIntStateOf(mes.weeks.indexOfLast { it.current != null }) }
    val semana = mes.weeks[elegida]
    val (antes, ahora) = coloresDelMes(mes.kind)
    val signo = if (mes.kind == ReportKind.Expense) -1 else 1
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.comparar_cuanto_que_en, diferencia(mes.difference), nombreDelMes(mes.previousMonth)),
            Modifier.semantics { heading() }, style = StmType.encabezado, color = t.texto,
        )
        Text(detalleDelMes(mes), style = StmType.detalle, color = t.texto2)
        EtiquetaGrafico(stringResource(R.string.comparar_del_al, "${semana.start.dayOfMonth}", "${semana.end.dayOfMonth}"), elegida, mes.weeks.size) {
            semana.current?.let { EnEl(it * signo, nombreDelMes(mes.month)) }
            EnEl(semana.previous * signo, nombreDelMes(mes.previousMonth))
        }
        BarrasComparadas(paresDelMes(mes), antes, ahora, Modifier.height(if (letraGrande()) 176.dp else 152.dp), elegido = elegida) { elegida = it }
        LeyendaDelMes(mes)
    }
}

/** «▼ −214,75 € en diciembre», dentro de la etiqueta del gráfico. */
@Composable
private fun EnEl(importe: Long, mes: String) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    Importe(importe, style = StmType.detalleFuerte, contraste = true)
    Text(stringResource(R.string.comparar_en, mes), style = StmType.micro, color = Stm.tokens.sobreContraste2)
}

/** Las categorías que más cambian: lo de este mes y cuánto más o menos es. */
@Composable
private fun DondeCambia(mes: MonthComparison) = Lista(stringResource(R.string.comparar_donde_cambia)) {
    val t = Stm.tokens
    val signo = if (mes.kind == ReportKind.Expense) -1 else 1
    if (mes.changes.isEmpty()) Nota(stringResource(R.string.comparar_ninguna_categoria_cambia))
    mes.changes.forEachIndexed { i, cambio ->
        key(cambio.id) {
            if (i > 0) Divider(inset = 0.dp, endInset = 0.dp)
            val grande = letraGrande()
            val cifras = @Composable {
                Column(horizontalAlignment = if (grande) Alignment.Start else Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Importe(cambio.amount * signo)
                    Text(diferencia(cambio.difference), style = StmType.detalle, color = t.texto2)
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(cambio.title, style = StmType.cuerpo, color = t.texto)
                    if (grande) cifras()
                }
                if (!grande) cifras()
            }
        }
    }
}

/** Cargando: la forma del gráfico y de la lista, quietas. */
@Composable
private fun CargandoComparacion() {
    if (!esqueletoVisible()) return
    val lee = stringResource(R.string.comun_cargando)
    Box(Modifier.fillMaxWidth().height(300.dp).clip(StmShapes.tarjeta).background(Stm.tokens.superficie).semantics { contentDescription = lee })
    StmCard {
        repeat(3) {
            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp).height(20.dp).clip(StmShapes.grafico).background(Stm.tokens.rellenoFuerte))
        }
    }
}

/** La comparación en texto, siempre con importes completos: compartirla es enseñarla, como en Informes. */
private fun textoComparacion(mes: MonthComparison, resources: android.content.res.Resources): String {
    val e = { minor: Long -> Money.format(minor, options = Money.Display.Standard) }
    fun cambio(minor: Long) = when {
        minor == 0L -> resources.getString(R.string.comparar_lo_mismo)
        else -> resources.getString(if (minor > 0) R.string.comparar_mas else R.string.comparar_menos, e(abs(minor)))
    }
    return buildString {
        appendLine(resources.getString(R.string.comparar_titulo_compartido, resources.getString(mes.kind.titulo), nombreDelMes(mes.month), nombreDelMes(mes.previousMonth)))
        appendLine(resources.getString(R.string.comparar_cuanto_que_en, cambio(mes.difference), nombreDelMes(mes.previousMonth)))
        appendLine(
            resources.getString(
                R.string.comparar_dos_periodos,
                Fechas.corto(mes.range.start), Fechas.corto(mes.range.endInclusive), e(mes.total),
                Fechas.corto(mes.previousRange.start), Fechas.corto(mes.previousRange.endInclusive), e(mes.previousTotal),
            ),
        )
        if (mes.changes.isNotEmpty()) {
            appendLine()
            appendLine(resources.getString(R.string.comparar_donde_cambia))
        }
        mes.changes.forEach { appendLine(resources.getString(R.string.comparar_linea_compartida, it.title, e(it.amount), cambio(it.difference))) }
    }.trimEnd()
}
