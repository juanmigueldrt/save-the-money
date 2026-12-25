package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType

/** 33 Empezar de cero: qué se borra, cómo guardar una copia y la palabra que lo confirma. */
@Composable
fun Pantalla33(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    var escrito by remember { mutableStateOf("") }
    val action = rememberAction()
    val exporta = rememberExportarCsv()
    val palabra = stringResource(R.string.borrar_datos_palabra)
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.borrar_datos_empezar_de_cero), nav::back) },
        bottomBar = {
            PieAccion(stringResource(R.string.borrar_datos_borrar_todo), enabled = escrito.trim().equals(palabra, ignoreCase = true) && !exporta.ocupado, accion = action, tipo = TipoBoton.Destructivo, cargando = stringResource(R.string.comun_borrando)) {
                action.run {
                    finance.resetHousehold()
                    nav.reset(Route.Inicio)
                }
            }
        },
        snackbar = exporta.aviso(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.borrar_datos_se_borra_lo_que_creaste, finance.household.name), Modifier.semantics { heading() }, style = StmType.encabezado, color = Stm.tokens.texto)
            Text(stringResource(R.string.borrar_datos_que_se_borra), style = StmType.cuerpo, color = Stm.tokens.texto2)
            Alerta(stringResource(R.string.mas_no_se_puede_deshacer), stringResource(R.string.mas_si_quieres_una_copia), error = true)
            Boton(stringResource(R.string.borrar_datos_exportar_csv), exporta::crea, Modifier.fillMaxWidth(), TipoBoton.Secundario, Iconos.upload, enabled = !exporta.ocupado, accion = action)
            CampoNombre(stringResource(R.string.borrar_datos_escribe_para_confirmar, palabra), escrito, { escrito = it }, null, null)
        }
    }
}
