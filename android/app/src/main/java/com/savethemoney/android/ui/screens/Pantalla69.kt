package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.StmSwitch
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.duracionDeAviso
import com.savethemoney.android.ui.components.tapSelect
import com.savethemoney.android.ui.detalle
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.nombre
import com.savethemoney.android.ui.panel.LETRA_GRANDE
import com.savethemoney.android.ui.theme.Pareja
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import kotlinx.coroutines.delay

/**
 * 69 Colores: la pareja de colores de la app (ORC-529, página «Móvil · Colores» del diseño). Cambia al tocar, sin botón de guardar,
 * y el aviso deja deshacerlo. Se guarda en la cuenta; sin conexión, se ve aquí y se guarda al volver.
 */
@Composable
fun Pantalla69(nav: Nav) {
    val colores = LocalSession.current.colores
    // La que había antes del último cambio, para «Deshacer». Nula sin aviso.
    var antes by remember { mutableStateOf<Pareja?>(null) }
    // El guardado sigue en el modelo aunque se salga de aquí; el aviso de un rechazo, en cambio, es de esta pantalla.
    DisposableEffect(Unit) { onDispose { colores.olvidaRechazo() } }
    val elige = { nueva: Pareja, conAviso: Boolean ->
        val previa = colores.pareja
        if (nueva != previa) {
            antes = if (conAviso) previa else null
            colores.elige(nueva)
        }
    }
    val rechazo = colores.rechazo
    // Rechazado: vuelve la de antes, y ya no hay nada que deshacer.
    LaunchedEffect(rechazo) { if (rechazo != null) antes = null }
    val duracion = duracionDeAviso(conBoton = true)
    LaunchedEffect(antes) {
        if (antes == null) return@LaunchedEffect
        delay(duracion)
        antes = null
    }
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.colores_titulo), nav::back) },
        destino = Destino(Tab.Mas, nav),
        snackbar = when {
            rechazo != null -> ({ AvisoAbajo(rechazo.message) })
            antes != null -> ({
                AvisoAbajo(stringResource(R.string.colores_aviso, stringResource(colores.pareja.nombre)), stringResource(R.string.comun_deshacer)) {
                    antes?.let { elige(it, false) }
                }
            })
            else -> null
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (colores.sinGuardar) Alerta(stringResource(R.string.colores_sin_conexion), icono = Iconos.wifiOff)
            Muestra()
            val apiladas = LocalDensity.current.fontScale > LETRA_GRANDE
            val opciones = @Composable { modifier: Modifier ->
                Pareja.entries.forEach { p -> OpcionPareja(p, p == colores.pareja, modifier) { elige(p, true) } }
            }
            if (apiladas) {
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) { opciones(Modifier.fillMaxWidth()) }
            } else {
                Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { opciones(Modifier.weight(1f)) }
            }
            Ayuda(stringResource(R.string.colores_no_cambian))
            Ayuda(stringResource(R.string.colores_se_guarda))
        }
    }
}

/** «Así se ve»: una meta, pagado, vence, un interruptor y el «+», con la pareja que se ve ahora. Solo es dibujo. */
@Composable
private fun Muestra() = StmCard {
    val t = Stm.tokens
    Text(stringResource(R.string.colores_asi_se_ve), Modifier.semantics { heading() }, style = StmType.cabecera, color = t.texto)
    Column(Modifier.padding(top = 12.dp).clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val grande = LocalDensity.current.fontScale > LETRA_GRANDE
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconoGrande(Iconos.umbrella)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (grande) {
                    Text(stringResource(R.string.colores_muestra_meta), style = StmType.cuerpoFuerte, color = t.texto)
                    Text("57\u00A0%", style = StmType.cuerpoFuerte.numeros, color = t.texto)
                } else {
                    Row {
                        Text(stringResource(R.string.colores_muestra_meta), Modifier.weight(1f), style = StmType.cuerpoFuerte, color = t.texto)
                        Text("57\u00A0%", style = StmType.cuerpoFuerte.numeros, color = t.texto)
                    }
                }
                Progress(0.57f)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(StmShapes.completo).background(t.lima).border(1.dp, t.texto, StmShapes.completo), contentAlignment = Alignment.Center) {
                StmIcon(Iconos.check, t.sobreLima, size = 16.dp)
            }
            // Crece con el texto grande: a tamaño fijo, el 23 se cortaba al 200 %.
            Box(
                Modifier.sizeIn(minWidth = 28.dp, minHeight = 28.dp).clip(StmShapes.completo).background(t.acento).padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("23", style = StmType.detalleFuerte.numeros, color = t.sobreAcento)
            }
            Box(Modifier.weight(1f))
            StmSwitch(true)
            Box(Modifier.size(40.dp).clip(StmShapes.completo).background(t.acento), contentAlignment = Alignment.Center) {
                StmIcon(Iconos.plus, t.sobreAcento, size = 20.dp)
            }
        }
    }
}

/** Una pareja: sus dos colores, su nombre y cuáles son. Se lee «Chicle, rosa y amarillo, elegida». */
@Composable
private fun OpcionPareja(pareja: Pareja, elegida: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val t = Stm.tokens
    val p = if (t.fondo.luminance() < 0.5f) pareja.oscuro else pareja.claro
    val nombre = stringResource(pareja.nombre)
    val detalle = stringResource(pareja.detalle)
    val estado = if (elegida) stringResource(R.string.colores_elegida) else ""
    Column(
        modifier.clip(StmShapes.tarjeta).background(t.superficie)
            .let { if (elegida) it.border(2.dp, t.texto, StmShapes.tarjeta) else it }
            .tapSelect(elegida, Role.RadioButton, onClick)
            .semantics {
                contentDescription = "$nombre, $detalle"
                stateDescription = estado
            }
            .padding(16.dp),
    ) {
        Column(Modifier.clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp, 24.dp)) {
                    Box(Modifier.size(24.dp).clip(StmShapes.completo).background(p.acento))
                    Box(Modifier.offset(x = 12.dp).size(24.dp).clip(StmShapes.completo).background(p.lima).border(1.dp, t.texto, StmShapes.completo))
                }
                Box(Modifier.weight(1f))
                if (elegida) StmIcon(Iconos.check, t.texto, size = 20.dp)
            }
            Text(nombre, style = StmType.cuerpoFuerte, color = t.texto)
            Text(detalle, style = StmType.detalle, color = t.texto2)
        }
    }
}
