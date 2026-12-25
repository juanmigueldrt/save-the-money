package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CreditScore
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.GraficoLinea
import com.savethemoney.android.ui.components.GrupoVivo
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.panel.fraction
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo
import java.time.LocalDate

/** 19 Score crediticio: el último, cómo ha ido y todos los apuntados. Es personal. */
@Composable
fun Pantalla19(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val tracking = finance.tracking
    val hoy = finance.today()
    var borrando by remember { mutableStateOf<CreditScore?>(null) }
    val action = rememberAction()
    LaunchedEffect(Unit) { tracking.loadScores() }
    val apuntar = { nav.go(Route.ApuntarScore) }
    val ultimo = tracking.latestScore
    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.score_score_crediticio), nav::back) {
                BotonIcono(Iconos.plus, stringResource(R.string.apuntar_score_apuntar_score), apuntar, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Mas, nav),
        snackbar = (action.error ?: tracking.error?.takeIf { tracking.scoresLoaded })?.let { e -> { AvisoAbajo(e) } },
        overlay = borrando?.let { item ->
            {
                DialogoConfirmar(stringResource(R.string.score_borrar_este_score), stringResource(R.string.score_de, item.score, item.maxScore), stringResource(R.string.comun_borrar), { borrando = null }, marcha = action) {
                    action.run {
                        tracking.delete(item)
                        action.yaEsta()
                        borrando = null
                    }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                ultimo != null -> {
                    Ultimo(ultimo, hoy)
                    // Solo los de la misma escala que el último: 700 de 850 y 700 de 1000 no son lo mismo.
                    val puntos = tracking.scores.filter { it.maxScore == ultimo.maxScore }.reversed()
                    if (puntos.size > 1) {
                        StmCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.score_evolucion), Modifier.semantics { heading() }, style = StmType.cabecera, color = Stm.tokens.texto)
                                GraficoLinea(puntos.map { it.score.toLong() }, deCifraACifra("${puntos.first().score}", "${puntos.last().score}"), 90.dp, entrada = recuerdaEntrada("score"), clave = "score")
                            }
                        }
                    }
                    // Lo que cambia cada uno frente al anterior, si es de su misma escala.
                    val cambios = tracking.scores.mapIndexed { i, item -> tracking.scores.getOrNull(i + 1)?.takeIf { it.maxScore == item.maxScore }?.let { item.score - it.score } }
                    GrupoVivo(stringResource(R.string.score_historial), tracking.scores.zip(cambios), { it.first.id }, "score") { (item, cambio) ->
                        FilaScore(item, cambio, hoy, !action.busy) { borrando = item }
                    }
                    Ayuda(stringResource(R.string.score_lo_apuntas_tu_a_mano), Iconos.lock)
                }
                tracking.scoresLoaded -> EstadoPantalla(
                    Iconos.shieldCheck, stringResource(R.string.score_sin_score_todavia), stringResource(R.string.score_apunta_el_score_que_te_da),
                    stringResource(R.string.apuntar_score_apuntar_score), Iconos.plus, onClick = apuntar,
                )
                tracking.error != null && !action.busy -> EstadoPantalla(
                    Iconos.circleAlert, stringResource(R.string.score_no_llega), stringResource(R.string.patrimonio_revisa_la_conexion),
                    stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
                ) { action.run { tracking.loadScores() } }
                else -> CargandoLista()
            }
        }
    }
}

@Composable
private fun Ultimo(item: CreditScore, hoy: LocalDate) = StmCard {
    val t = Stm.tokens
    Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Etiqueta(stringResource(R.string.score_tu_score))
        val cifra = @Composable {
            CifraQueRueda("${item.score}", StmType.cifraEnorme, t.texto, clave = "score")
            Text(stringResource(R.string.score_de_maximo, item.maxScore), style = StmType.cuerpo, color = t.texto2)
        }
        if (letraGrande()) cifra() else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) { cifra() }
        Progress(item.fraction.toFloat(), entrada = recuerdaEntrada("score.barra"), clave = "score.barra")
        Text(stringResource(item.rating.titulo), style = StmType.cuerpoFuerte, color = t.texto)
        Etiqueta(listOfNotNull(item.trimmedProvider, Fechas.largo(item.day, hoy)).joinToString(" · "))
    }
}

/** Un score apuntado, con lo que ha cambiado desde el anterior de su escala, y la papelera. */
@Composable
private fun FilaScore(item: CreditScore, cambio: Int?, hoy: LocalDate, enabled: Boolean, onBorrar: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    val t = Stm.tokens
    val diferencia = cambio?.takeIf { it != 0 }?.let { if (it > 0) "+$it" else "${Money.MINUS}${-it}" }
    Row(Modifier.weight(1f).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.score_de_2, item.score, item.maxScore, stringResource(item.rating.titulo)), style = StmType.cuerpoFuerte, color = t.texto)
            Text(listOfNotNull(Fechas.largo(item.day, hoy), item.trimmedProvider, item.note).joinToString(" · "), style = StmType.detalle, color = t.texto2)
            if (letraGrande() && diferencia != null) Text(diferencia, style = StmType.detalleFuerte, color = t.texto)
        }
        if (!letraGrande() && diferencia != null) Text(diferencia, style = StmType.detalleFuerte, color = t.texto)
    }
    BotonIcono(Iconos.trash2, stringResource(R.string.score_borrar_el_del, item.score, Fechas.largo(item.day, hoy)), onBorrar, enabled = enabled)
}
