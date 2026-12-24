package com.savethemoney.android.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.InviteCode
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Dimens
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo

/** 03 Sin hogar: crear uno o unirse con el código o el QR de quien ya está. */
@Composable
fun Pantalla03(nav: Nav) {
    val session = LocalSession.current
    val create = rememberAction()
    val join = rememberAction()
    val cuenta = rememberAction()
    // De una en una: las dos a la vez crearían un hogar y entrarían en otro.
    val ocupado = create.busy || join.busy
    val persona = session.profile?.name.orEmpty()
    val propuesto = if (persona.isEmpty()) "" else stringResource(R.string.tu_hogar_casa_de, persona)
    var nombre by rememberSaveable { mutableStateOf(propuesto) }
    var code by rememberSaveable { mutableStateOf(session.pendingInvite?.value.orEmpty()) }
    val parsed = InviteCode.parse(code)
    var borraCuenta by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(session) { onDispose { session.forgetAccountResult() } }
    // El del QR o el de un enlace que llega con la pantalla ya abierta.
    LaunchedEffect(session.pendingInvite) { session.pendingInvite?.let { code = it.value } }
    StmScreen(
        // Si la hoja se ha cerrado a mitad, el error sale aquí.
        snackbar = (cuenta.error ?: session.accountError)?.takeIf { !borraCuenta }?.let { e -> { AvisoAbajo(e) } },
        topBar = { Marca() },
        overlay = if (borraCuenta) {
            { HojaBorrarCuenta(cuenta) { borraCuenta = false } }
        } else {
            null
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (persona.isEmpty()) stringResource(R.string.tu_hogar_tu_hogar) else stringResource(R.string.tu_hogar_hola, persona), Modifier.semantics { heading() }, style = StmType.titulo, color = Stm.tokens.texto)
            Text(stringResource(R.string.tu_hogar_crea_el_tuyo), style = StmType.cuerpo, color = Stm.tokens.texto2)
            Opcion(Iconos.house, stringResource(R.string.tu_hogar_crear_un_hogar), stringResource(R.string.tu_hogar_para_ti)) {
                CampoNombre(
                    stringResource(R.string.hogar_nombre_del_hogar), nombre,
                    {
                        nombre = it
                        create.error = null
                    },
                    null, create.error,
                )
                Boton(stringResource(R.string.tu_hogar_crear_hogar), { if (!join.busy) create.run { session.createHousehold(nombre) } }, Modifier.fillMaxWidth(), enabled = nombre.isNotBlank() && !ocupado)
            }
            Opcion(Iconos.key, stringResource(R.string.tu_hogar_unirme_con_un_codigo), stringResource(R.string.tu_hogar_te_lo_da)) {
                CampoNombre(
                    stringResource(R.string.tu_hogar_codigo), code,
                    {
                        code = it
                        join.error = null
                    },
                    stringResource(R.string.tu_hogar_seis_letras), join.error,
                )
                DosBotones(
                    Modifier.fillMaxWidth(),
                    { m -> Boton(stringResource(R.string.tu_hogar_unirme), { if (!create.busy) parsed?.let { join.run { session.join(it) } } }, m, TipoBoton.Contraste, enabled = parsed != null && !ocupado) },
                    { m -> Boton(stringResource(R.string.tu_hogar_escanear), { nav.go(Route.EscanerQr) }, m, TipoBoton.Secundario, Iconos.qrCode) },
                )
            }
            HogaresAnteriores()
            Column {
                Boton(stringResource(R.string.acceso_cerrar_sesion), { cuenta.run { session.signOut() } }, Modifier.fillMaxWidth(), TipoBoton.Texto, enabled = !cuenta.busy)
                // Quien aún no tiene hogar también tiene que poder borrar su cuenta (ORC-74).
                Boton(
                    stringResource(R.string.mas_borrar_mi_cuenta),
                    {
                        cuenta.error = null
                        borraCuenta = true
                    },
                    Modifier.fillMaxWidth(), TipoBoton.Texto,
                )
            }
        }
    }
}

/** El dibujo de la app y su nombre. */
@Composable
private fun Marca() = Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Dimens.margenPantalla), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Box(Modifier.size(32.dp).clip(StmShapes.interior).background(colorResource(R.color.icono_fondo)), contentAlignment = Alignment.Center) {
        // El dibujo del icono ocupa el centro de su lienzo: a 48 llena estos 32.
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(48.dp))
    }
    Text(stringResource(R.string.app_name), style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
}

/** Una de las dos formas de empezar: qué es y lo que hay que rellenar. */
@Composable
private fun Opcion(icono: Icono, titulo: String, detalle: String, contenido: @Composable ColumnScope.() -> Unit) = StmCard {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CabeceraConDibujo(icono, titulo, detalle)
        contenido()
    }
}

/** Dibujo, título y una línea debajo. */
@Composable
internal fun CabeceraConDibujo(icono: Icono, titulo: String, detalle: String) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    IconoGrande(icono)
    Column(Modifier.weight(1f)) {
        Text(titulo, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
        Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
    }
}
