package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.MovementText
import com.savethemoney.android.data.WeeklySummary
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.LineaFila
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.movimiento.Movimiento
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.movimiento.seVe
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType

/** 47 Resumen semanal: total frente a la anterior, gastos más grandes, categorías y mapa de calor. */
@Composable
fun Pantalla47(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    var semana by rememberSaveable { mutableIntStateOf(1) }
    val hoy = finance.today()
    val resumen = remember(finance.recent, finance.categories, hoy, semana) { WeeklySummary(finance.recent, finance.categories, hoy, includeCurrent = semana == 0) }
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.resumen_semanal_resumen_semanal), nav::back) },
        destino = Destino(Tab.Movimientos, nav),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Segmented(listOf(stringResource(R.string.resumen_semanal_esta_semana), stringResource(R.string.resumen_semanal_la_pasada)), semana, { semana = it })
            StmCard {
                Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(resumen.title, Modifier.seFunde(resumen.title), style = StmType.detalle, color = Stm.tokens.texto2)
                    Importe(-resumen.week.spent, style = StmType.cifraGrande, rueda = true)
                    if (resumen.changeText.isNotEmpty()) Text(resumen.changeText, Modifier.seFunde(resumen.changeText), style = StmType.detalle, color = Stm.tokens.texto2)
                }
            }
            Grupo(
                null,
                { FilaDato(stringResource(R.string.resumen_semanal_ingresos)) { Importe(resumen.week.income, rueda = true) } },
                { FilaDato(stringResource(R.string.resumen_semanal_semana_anterior)) { Importe(-resumen.previous.spent, rueda = true) } },
            )
            Lista(stringResource(R.string.resumen_semanal_gastos_mas_grandes)) {
                if (resumen.biggest.isEmpty()) Text(stringResource(R.string.resumen_semanal_no_hay_gastos_esta_semana), style = StmType.cuerpo, color = Stm.tokens.texto2)
                resumen.biggest.forEachIndexed { i, m ->
                    if (i > 0) LineaFila(0.dp)
                    FilaDato(MovementText.display(m.description), Fechas.diaSemana(m.day), lado = 0.dp) { Importe(m.amountMinor) }
                }
            }
            // El diseño no lo dibuja, pero la app ya lo enseñaba.
            if (resumen.topCategories.isNotEmpty()) {
                val entrada = recuerdaEntrada("semana.categorias", resumen.topCategories.size)
                Lista(stringResource(R.string.resumen_semanal_en_que_se_fue)) {
                    resumen.topCategories.forEachIndexed { i, row ->
                        FilaDato(row.title, lado = 0.dp) { Importe(-row.amount) }
                        Progress(row.share.toFloat(), entrada = entrada, orden = i)
                    }
                }
            }
            Lista(stringResource(R.string.resumen_semanal_dia_a_dia)) {
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MapaCalor(resumen.heatmap)
                    Text(stringResource(R.string.resumen_semanal_cuanto_mas_intenso), style = StmType.detalle, color = Stm.tokens.texto2)
                }
            }
        }
    }
}

private val DIAS = listOf(R.string.resumen_semanal_lunes, R.string.resumen_semanal_martes, R.string.resumen_semanal_miercoles, R.string.resumen_semanal_jueves, R.string.resumen_semanal_viernes, R.string.resumen_semanal_sabado, R.string.resumen_semanal_domingo)

/** Cuadrícula de lunes a domingo, una fila por semana. Al entrar aparecen de arriba abajo, sin moverse. */
@Composable
private fun MapaCalor(semanas: List<List<WeeklySummary.Day>>) {
    val t = Stm.tokens
    val entrada = recuerdaEntrada("semana.mapa", semanas.size, Movimiento.NORMAL_MS, Movimiento.curvaNormal)
    Column(Modifier.seVe(entrada), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(stringResource(R.string.comun_inicial_lunes), stringResource(R.string.comun_inicial_martes), stringResource(R.string.comun_inicial_miercoles), stringResource(R.string.comun_inicial_jueves), stringResource(R.string.comun_inicial_viernes), stringResource(R.string.comun_inicial_sabado), stringResource(R.string.comun_inicial_domingo)).forEach {
                Text(it, Modifier.weight(1f), style = StmType.micro, color = t.texto2, textAlign = TextAlign.Center)
            }
        }
        semanas.forEachIndexed { i, semana ->
            Row(Modifier.graphicsLayer { alpha = entrada.crece(i) * entrada.tinta }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                semana.forEach { d ->
                    val color = if (d.spent == 0L) t.relleno else t.acento.copy(alpha = (0.2 + 0.8 * d.intensity).toFloat())
                    val nombreDia = stringResource(DIAS[d.day.dayOfWeek.value - 1])
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).clip(StmShapes.grafico).background(color)
                            .semantics { contentDescription = "$nombreDia ${Fechas.corto(d.day)}: ${Money.format(d.spent)}" },
                    )
                }
            }
        }
    }
}
