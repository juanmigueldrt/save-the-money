package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.Btn
import com.savethemoney.android.ui.components.BtnKind
import com.savethemoney.android.ui.components.FalloDe
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

/** Hay sesión guardada pero no se ha podido cargar: aviso y «Reintentar», sin pedir entrar otra vez. */
@Composable
fun SinConexion(message: String) {
    val c = Stm.colors
    val session = LocalSession.current
    val action = rememberAction()
    StmScreen {
        Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, style = StmType.bodyLarge, color = c.onSurface, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Btn(stringResource(R.string.comun_reintentar), { action.run { session.start() } }, Modifier.fillMaxWidth(), large = true, accion = action, cargando = stringResource(R.string.comun_un_momento))
            Spacer(Modifier.height(8.dp))
            // Salida por si el fallo no se arregla reintentando.
            Btn(stringResource(R.string.acceso_cerrar_sesion), { action.run { session.signOut() } }, kind = BtnKind.Text, accion = action, cargando = stringResource(R.string.comun_un_momento))
        }
    }
}

/** Enlace de invitación con un hogar ya abierto: pregunta antes de unirse; nunca se une solo. */
@Composable
fun BoxScope.UnirseDesdeEnlace() {
    val session = LocalSession.current
    val code = session.pendingInvite ?: return
    val action = rememberAction()
    val cierra = { session.pendingInvite = null }
    Hoja(stringResource(R.string.acceso_unirte_a_otro_hogar), cierra) {
        Text(stringResource(R.string.acceso_seguiras_tambien, session.household?.name.orEmpty()), style = StmType.cuerpo, color = Stm.tokens.texto2)
        FalloDe(action)
        Boton(stringResource(R.string.acceso_unirme_con, codigoLegible(code.value)), { action.run { session.join(code) } }, Modifier.fillMaxWidth(), accion = action, cargando = stringResource(R.string.comun_un_momento))
        Boton(stringResource(R.string.acceso_ahora_no), cierra, Modifier.fillMaxWidth(), TipoBoton.Secundario)
    }
}

/** «4K9 Q2X»: de tres en tres se dicta mejor. */
internal fun codigoLegible(codigo: String): String = codigo.chunked(3).joinToString(" ")

/**
 * Cuándo caduca una invitación, en la hora de [zona]. El servidor manda ISO 8601 con desfase y microsegundos
 * («2026-11-26T10:00:00.123456+00:00»); si no se entiende, null y no se muestra nada.
 */
internal fun caducidad(expira: String, zona: ZoneId = ZoneId.systemDefault()): LocalDateTime? =
    runCatching { OffsetDateTime.parse(expira).atZoneSameInstant(zona).toLocalDateTime() }.getOrNull()

/** «15:20» o «9:05». */
internal fun hora(cuando: LocalDateTime): String = "%d:%02d".format(cuando.hour, cuando.minute)
