package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CreditScore
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.FilaEscribir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType

/** 38 Apuntar un score. */
@Composable
fun Pantalla38(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val tracking = finance.tracking
    val hoy = finance.today()
    val ultimo = remember { tracking.latestScore }
    var score by rememberSaveable { mutableStateOf("") }
    var escala by rememberSaveable { mutableIntStateOf(ultimo?.maxScore ?: 850) }
    var proveedor by rememberSaveable { mutableStateOf(ultimo?.trimmedProvider.orEmpty()) }
    var fecha by rememberSaveable { mutableStateOf(hoy) }
    var nota by rememberSaveable { mutableStateOf("") }
    var eligeFecha by remember { mutableStateOf(false) }
    val action = rememberAction()
    recuerdaCambios(score, escala, proveedor, fecha, nota, accion = action)
    val resources = LocalResources.current

    fun guardar() = action.run {
        val valor = score.trim().toIntOrNull() ?: noVale(resources.getString(R.string.apuntar_score_escribe_el_score_con_numeros), "score")
        tracking.add(CreditScore("", valor, escala, proveedor, fecha.toString(), nota))
        action.cierra(nav)
    }

    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.apuntar_score_apuntar_score), nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.comun_guardar), accion = action, onClick = ::guardar) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNumero(stringResource(R.string.apuntar_score_score), score, { score = it }, null, foco = true, error = action.falta("score", score))
            Text(stringResource(R.string.apuntar_score_escala), Modifier.semantics { heading() }, style = StmType.detalleFuerte, color = Stm.tokens.texto)
            ChipRow(Modifier.fillMaxWidth()) {
                // La del último apunte, aunque no sea de las habituales, también sale.
                (listOf(850, 900, 999, 1000, 100) + escala).distinct().forEach { e -> Chip("$e", selected = e == escala, onClick = { escala = e }) }
            }
            CampoNombre(stringResource(R.string.apuntar_score_proveedor_opcional), proveedor, { proveedor = it }, null, null)
            Grupo(
                null,
                { FilaElegir(stringResource(R.string.comun_fecha), Fechas.largo(fecha, hoy)) { eligeFecha = true } },
                { FilaEscribir(stringResource(R.string.form_movimiento_nota), nota, { nota = it }, stringResource(R.string.inversiones_opcional), lineas = 6) },
            )
            Ayuda(stringResource(R.string.apuntar_score_solo_lo_ves_tu), Iconos.lock)
        }
    }
    if (eligeFecha) SelectorFecha(fecha, { if (!it.isAfter(hoy)) fecha = it }) { eligeFecha = false }
}
