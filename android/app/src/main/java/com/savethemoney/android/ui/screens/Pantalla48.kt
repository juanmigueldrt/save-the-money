package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Dashboard
import com.savethemoney.android.data.DashboardWidget
import com.savethemoney.android.ui.DashboardModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tapSelect
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.panel.Miniatura
import com.savethemoney.android.ui.panel.cuantasTarjetas
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import java.util.UUID

/** 48 Nuevo panel: su nombre y con qué empieza. Solo ofrece plantillas con tarjetas que ya existen. */
@Composable
fun Pantalla48(nav: Nav) {
    val panel = (LocalSession.current.finance ?: return).dashboards
    val action = rememberAction()
    // El mismo id en cada intento: si se pierde la respuesta, repetir no crea dos.
    val id = rememberSaveable { UUID.randomUUID().toString() }
    var nombre by rememberSaveable { mutableStateOf("") }
    var tocado by rememberSaveable { mutableStateOf(false) }
    var elegida by rememberSaveable { mutableIntStateOf(1) }
    val plantilla = remember { DashboardModel.starterWidgets() }
    val fallo = Dashboard.nameIssue(nombre)
    val opciones = listOf(emptyList(), plantilla, panel.current.widgets)
    val crea: () -> Unit = {
        tocado = true
        if (fallo == null) {
            action.run {
                panel.create(id, nombre, opciones[elegida])
                nav.back()
            }
        }
    }
    StmScreen(
        topBar = {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Dimens.margenPantalla),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                BotonIcono(Iconos.arrowLeft, stringResource(R.string.comun_atras), nav::back, tipo = TipoBoton.Tarjeta)
                Text(stringResource(R.string.panel_nuevo_panel), Modifier.weight(1f).semantics { heading() }, style = StmType.encabezado, color = Stm.tokens.texto)
            }
        },
        bottomBar = {
            Boton(
                stringResource(R.string.panel_crear_panel), crea,
                Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp), enabled = !action.busy,
            )
        },
        snackbar = action.error?.let { e -> { Snackbar(e) } },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNombre(
                stringResource(R.string.comun_nombre), nombre,
                {
                    nombre = it
                    tocado = true
                },
                stringResource(R.string.panel_hasta_letras, Dashboard.MAX_NAME), fallo.takeIf { tocado }, foco = true, onDone = crea,
            )
            Text(stringResource(R.string.panel_empezar_con), Modifier.semantics { heading() }, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Plantilla(stringResource(R.string.panel_vacio), stringResource(R.string.panel_eliges_tu_cada_widget), null, elegida == 0) { elegida = 0 }
                Plantilla(DashboardModel.STARTER_NAME, stringResource(R.string.panel_plantilla_diario_detalle), plantilla, elegida == 1) { elegida = 1 }
                Plantilla(stringResource(R.string.panel_copia_de, panel.current.name), cuantasTarjetas(panel.current.visible.size), panel.current.widgets, elegida == 2) { elegida = 2 }
            }
        }
    }
}

@Composable
private fun Plantilla(titulo: String, detalle: String, widgets: List<DashboardWidget>?, elegida: Boolean, onClick: () -> Unit) {
    val t = Stm.tokens
    Row(
        Modifier.fillMaxWidth().clip(StmShapes.interior).background(t.superficie)
            .border(if (elegida) 2.dp else 1.dp, if (elegida) t.texto else t.borde, StmShapes.interior)
            .tapSelect(elegida, Role.RadioButton, onClick).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (widgets != null) {
            Miniatura(widgets, 52.dp, activa = elegida)
        } else {
            Box(Modifier.size(52.dp).clip(StmShapes.completo).background(t.relleno), contentAlignment = Alignment.Center) { StmIcon(Iconos.plus, t.texto, size = 20.dp) }
        }
        Column(Modifier.weight(1f)) {
            Text(titulo, style = StmType.cuerpoFuerte, color = t.texto)
            Text(detalle, style = StmType.detalle, color = t.texto2)
        }
        Box(Modifier.size(24.dp).border(2.dp, if (elegida) t.texto else t.bordeControl, StmShapes.completo), contentAlignment = Alignment.Center) {
            if (elegida) Box(Modifier.size(10.dp).clip(StmShapes.completo).background(t.texto))
        }
    }
}
