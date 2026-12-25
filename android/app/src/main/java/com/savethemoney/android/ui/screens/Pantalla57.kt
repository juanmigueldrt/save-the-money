package com.savethemoney.android.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Comparison
import com.savethemoney.android.data.ComparisonFilter
import com.savethemoney.android.data.ComparisonSpan
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.ReportKind
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.TextosComparar
import com.savethemoney.android.ui.components.BarrasComparadas
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.Divider
import com.savethemoney.android.ui.components.EtiquetaGrafico
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.cuantasBarras
import com.savethemoney.android.ui.conEuroPegado
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.asoma
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.LeyendaComparada
import com.savethemoney.android.ui.panel.datosComparar
import com.savethemoney.android.ui.panel.esqueletoVisible
import com.savethemoney.android.ui.panel.gruposComparados
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo
import java.time.temporal.ChronoUnit

/** 57 Comparar: un tramo frente al anterior, o lo que entra frente a lo que sale. Las frases y las cuentas, en docs/decisiones/comparar.md. */
@Composable
fun Pantalla57(nav: Nav, inicial: ComparisonFilter) {
    val finance = LocalSession.current.finance ?: return
    val tracking = finance.tracking
    var filtro by rememberSaveable { mutableStateOf(inicial) }
    var span by rememberSaveable { mutableStateOf(ComparisonSpan.Month) }
    val recarga = rememberAction()
    LaunchedEffect(finance.recent, finance.categories) { finance.loadComparison(siempre = true) }
    val reintenta = {
        recarga.run {
            finance.load()
            finance.loadComparison(siempre = true)
        }
    }
    val estado = datosComparar(finance, span)
    val c = (estado as? EstadoTarjeta.Lista)?.datos
    val context = LocalContext.current
    val resources = LocalResources.current

    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.comparar_comparar), nav::back) {
                if (c != null) {
                    BotonIcono(Iconos.share2, stringResource(R.string.comparar_compartir), {
                        // Con las cifras completas aunque estén ocultas, como en Informes.
                        val texto = TextosComparar(c, filtro, resources, Money.Display.Standard).compartir()
                        val envio = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto)
                        context.startActivity(Intent.createChooser(envio, resources.getString(R.string.comparar_compartir)))
                    }, tipo = TipoBoton.Tarjeta)
                }
            }
        },
        destino = Destino(Tab.Mas, nav),
    ) {
        val cual = if (c != null) "lista" else if (estado == EstadoTarjeta.Vacia) "vacia" else "carga"
        Column(Modifier.seFunde(cual, Movimiento.normal(), vista = "comparar"), verticalArrangement = Arrangement.spacedBy(Dimens.separacion)) {
            when {
                c != null -> {
                    AvisoDatosViejos(finance, finance.error ?: tracking.comparisonError, recarga.busy, onRecargar = reintenta)
                    ChipRow {
                        ComparisonFilter.entries.forEach { f -> Chip(stringResource(f.titulo), selected = f == filtro, onClick = { filtro = f }) }
                    }
                    Segmented(ComparisonSpan.entries.map { stringResource(it.titulo) }, span.ordinal, { span = ComparisonSpan.entries[it] })
                    val textos = TextosComparar(c, filtro, resources, Money.display)
                    Grafico(c, filtro, textos)
                    if (filtro == ComparisonFilter.Both) Resumen(c, textos) else if (textos.comparado) DondeCambia(c.side(filtro), textos)
                }
                // Al reintentar, el mensaje se queda y es su botón el que dice que está cargando.
                estado == EstadoTarjeta.Cargando && !recarga.busy -> CargandoComparacion()
                estado == EstadoTarjeta.Vacia -> Recado(
                    Iconos.chartColumn, stringResource(R.string.comparar_aun_no_hay), faltaUnMes(finance), stringResource(R.string.comparar_anadir_gasto),
                ) { nav.go(Route.FormMovimiento()) }
                else -> Recado(
                    Iconos.circleAlert, stringResource(R.string.comparar_no_llega), stringResource(R.string.prestado_revisa_la_conexion), stringResource(R.string.comun_reintentar), recarga, reintenta,
                )
            }
        }
    }
}

/** «Hace falta un mes completo de gastos. Llevas 9 días.», contados desde el primer día con datos. */
@Composable
private fun faltaUnMes(finance: FinanceModel): String {
    val primero = finance.comparison(ComparisonSpan.Month).firstDay ?: return stringResource(R.string.comparar_falta_un_mes)
    val dias = ChronoUnit.DAYS.between(primero, finance.today()).toInt() + 1
    return pluralStringResource(R.plurals.comparar_llevas_dias, dias, dias)
}

/** El titular, las barras y el detalle del grupo elegido: al entrar o cambiar de tramo, el de hoy. */
@Composable
private fun Grafico(c: Comparison, filtro: ComparisonFilter, textos: TextosComparar) = StmCard {
    val t = Stm.tokens
    var elegido by rememberSaveable(c.span, c.today.toString()) { mutableIntStateOf(c.currentGroup) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val vista = filtro to c.span
        Text(textos.titular.conEuroPegado(), Modifier.seFunde(vista).semantics { heading() }, style = StmType.encabezado, color = t.texto)
        Text(textos.linea.conEuroPegado(), Modifier.seFunde(vista), style = StmType.detalle, color = t.texto2)
        EtiquetaGrafico(textos.nombre(elegido), elegido, c.groups.size) {
            if (!textos.haLlegado(elegido)) Text(stringResource(R.string.comparar_aun_no_ha_llegado), style = StmType.detalleFuerte, color = t.sobreContraste)
            textos.cifras(elegido).forEach { (importe, que) -> CifraDeEtiqueta(importe, que) }
        }
        val grupos = gruposComparados(c, filtro, textos)
        BarrasComparadas(grupos, Modifier.height(if (letraGrande()) 176.dp else 152.dp), elegido = elegido, entrada = recuerdaEntrada("comparar", cuantasBarras(grupos))) { elegido = it }
        LeyendaComparada(filtro, textos)
    }
}

/** Una cifra dentro de la etiqueta de un gráfico y qué es. Con la letra grande, lo segundo pasa entero a la línea de abajo. */
@Composable
internal fun CifraDeEtiqueta(importe: Long, que: String) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
    Importe(importe, style = StmType.detalleFuerte, contraste = true)
    Text(que, style = StmType.micro, color = Stm.tokens.sobreContraste2)
}

/** Una fila: qué es a la izquierda y las cifras a la derecha o, con la letra grande, debajo. */
@Composable
private fun Fila(nombre: String, fuerte: Boolean = false, alto: Dp = 60.dp, cifras: @Composable () -> Unit) {
    val grande = letraGrande()
    Row(
        Modifier.fillMaxWidth().heightIn(min = alto).padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(nombre, style = if (fuerte) StmType.cuerpoFuerte else StmType.cuerpo, color = Stm.tokens.texto)
            if (grande) cifras()
        }
        if (!grande) cifras()
    }
}

/** Las categorías que más cambian: lo de ahora y cuánto más o menos es. Suman la diferencia del titular. */
@Composable
private fun DondeCambia(lado: Comparison.Side, textos: TextosComparar) {
    if (lado.changes.isEmpty()) return
    val signo = if (lado.kind == ReportKind.Expense) -1 else 1
    val filas = lado.changes.map { Triple(it.title, it.amount, it.difference) } + listOfNotNull(lado.others?.let { Triple(textos.otras(it.count), it.amount, it.difference) })
    Lista(stringResource(R.string.comparar_donde_cambia)) {
        filas.forEachIndexed { i, (nombre, importe, diferencia) ->
            if (i > 0) Divider(inset = 0.dp, endInset = 0.dp)
            Fila(nombre) {
                Column(horizontalAlignment = if (letraGrande()) Alignment.Start else Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Importe(importe * signo)
                    Text(textos.cambio(diferencia), style = StmType.detalle, color = Stm.tokens.texto2)
                }
            }
        }
    }
}

/** «Los dos»: lo que entra, lo que sale y lo que queda. */
@Composable
private fun Resumen(c: Comparison, textos: TextosComparar) = Lista(textos.ahora.replaceFirstChar { it.uppercase() }) {
    Fila(stringResource(R.string.informe_tipo_ingresos), alto = 44.dp) { Importe(c.income.total) }
    Divider(inset = 0.dp, endInset = 0.dp)
    Fila(stringResource(R.string.informe_tipo_gastos), alto = 44.dp) { Importe(-c.expense.total) }
    Divider(inset = 0.dp, endInset = 0.dp)
    Fila(stringResource(R.string.comparar_diferencia), fuerte = true, alto = 44.dp) { Importe(c.left) }
}

/** Cargando: la forma del gráfico y de la lista, quietas. */
@Composable
private fun CargandoComparacion() {
    if (!esqueletoVisible()) return
    val lee = stringResource(R.string.comun_cargando)
    Box(Modifier.asoma().fillMaxWidth().height(300.dp).clip(StmShapes.tarjeta).background(Stm.tokens.superficie).semantics { contentDescription = lee })
    StmCard(Modifier.asoma().fillMaxWidth()) {
        repeat(3) {
            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp).height(20.dp).clip(StmShapes.grafico).background(Stm.tokens.rellenoFuerte))
        }
    }
}
