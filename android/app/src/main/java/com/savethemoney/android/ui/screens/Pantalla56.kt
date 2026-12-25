package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.aporta
import com.savethemoney.android.ui.cierraConDinero
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.movimiento.LocalDinero
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.trasladoAJunta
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
    recuerdaCambios(importe, dia, accion = action)
    val viaje = LocalDinero.current
    val resources = LocalResources.current
    val guardar: () -> Unit = {
        action.run {
            val dinero = Money.entered(importe)?.takeIf { it > 0 } ?: noVale(resources.getString(R.string.comun_el_importe_no_es_valido), "importe")
            val traslado = trasladoAJunta(dinero, finance.circles.progress(junta))
            finance.aporta(id, junta, dinero, dia)
            action.cierraConDinero(nav, finance, viaje, traslado, todo = true)
        }
    }
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.juntas_aportar_a, junta.trimmedName), nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.comun_guardar), accion = action, onClick = guardar) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CampoImporte(importe, { importe = it }, foco = propuesto == null, error = action.falta("importe", importe))
            CampoDia(stringResource(R.string.comun_fecha), Fechas.largo(dia, hoy)) { eligeFecha = true }
            Nota(stringResource(R.string.juntas_solo_lo_apunta))
        }
    }
    if (eligeFecha) SelectorFecha(dia, { dia = it }) { eligeFecha = false }
}
