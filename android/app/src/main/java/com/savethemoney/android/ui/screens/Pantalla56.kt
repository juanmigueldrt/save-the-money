package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.rememberAction
import java.util.UUID

/** 56 Apuntar un aporte a una junta: cuánto, ya escrito si se sabe, y qué día. */
@Composable
fun Pantalla56(nav: Nav, circleId: String) {
    val finance = LocalSession.current.finance ?: return
    val modelo = finance.circles
    val junta = modelo.circle(circleId) ?: return NoEncontrado(nav)
    val hoy = finance.today()
    // Uno por formulario: repetir el aporte con el mismo no lo apunta dos veces.
    val id = rememberSaveable { UUID.randomUUID().toString() }
    val propuesto = remember { modelo.progress(junta).suggested }
    var importe by rememberSaveable { mutableStateOf(propuesto?.let(Money::input).orEmpty()) }
    var dia by rememberSaveable { mutableStateOf(hoy) }
    var eligeFecha by remember { mutableStateOf(false) }
    val action = rememberAction()
    val resources = LocalResources.current
    val guardar: () -> Unit = {
        action.run {
            val dinero = Money.entered(importe)?.takeIf { it > 0 } ?: throw AppError.InvalidInput(resources.getString(R.string.comun_el_importe_no_es_valido))
            modelo.contribute(id, junta, dinero, dia)
            nav.back()
        }
    }
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.juntas_aportar_a, junta.trimmedName), nav::back) },
        bottomBar = {
            Boton(
                stringResource(R.string.comun_guardar), guardar,
                Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp), enabled = !action.busy,
            )
        },
        snackbar = action.error?.let { e -> { Snackbar(e) } },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CampoImporte(importe, { importe = it }, foco = propuesto == null)
            CampoDia(stringResource(R.string.comun_fecha), Fechas.largo(dia, hoy)) { eligeFecha = true }
            Nota(stringResource(R.string.juntas_solo_lo_apunta))
        }
    }
    if (eligeFecha) SelectorFecha(dia, { dia = it }) { eligeFecha = false }
}
