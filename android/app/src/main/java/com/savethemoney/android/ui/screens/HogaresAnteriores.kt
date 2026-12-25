package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.MovementsCsv
import com.savethemoney.android.data.RemovedHousehold
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.compartir
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.ficheroExportar
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.rememberAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Hogares de los que te han quitado (ORC-56): hasta cuándo se guardan tus datos y cómo llevártelos. Una tarjeta por hogar; nada si no hay ninguno. */
@Composable
internal fun HogaresAnteriores() {
    val quitados = LocalSession.current.removedHouseholds
    if (quitados.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        quitados.forEach { key(it.householdId) { HogarAnterior(it) } }
    }
}

@Composable
private fun HogarAnterior(quitado: RemovedHousehold) = StmCard {
    val session = LocalSession.current
    val context = LocalContext.current
    val action = rememberAction()
    val hasta = quitado.exportDay()?.let { stringResource(R.string.comun_dia_de_mes_de_ano, it.dayOfMonth, Fechas.mes(it), it.year) } ?: quitado.exportUntil.take(10)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CabeceraConDibujo(Iconos.house, stringResource(R.string.hogares_anteriores_ya_no_estas_en, quitado.name), stringResource(R.string.hogares_anteriores_lo_tuyo_se_guarda, hasta))
        // Igual que «CSV para Excel» de Más opciones, con lo que devuelve el servidor a quien ya no es miembro.
        Boton(stringResource(R.string.hogares_anteriores_exportar), {
            action.run {
                val datos = session.backend.removedHouseholdExport(quitado.householdId)
                val fichero = ficheroExportar(context, MovementsCsv.fileName(LocalDate.now()))
                withContext(Dispatchers.IO) { fichero.writeBytes(MovementsCsv.bytes(datos.movements, datos.accounts, datos.categories)) }
                compartir(context, fichero, "text/csv")
            }
        }, Modifier.fillMaxWidth(), icono = Iconos.download, accion = action, cargando = stringResource(R.string.comun_un_momento))
        action.error?.let { Alerta(it, error = true) }
    }
}
