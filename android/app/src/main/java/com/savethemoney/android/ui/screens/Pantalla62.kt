package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ChangePasswordForm
import com.savethemoney.android.data.SignUpForm
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType

/** 62 Cambiar la contraseña (ORC-57): la actual y la nueva dos veces, con la misma regla que al crear la cuenta. */
@Composable
fun Pantalla62(nav: Nav) {
    val session = LocalSession.current
    // Sin guardar al recrear la pantalla: una contraseña no se escribe en el estado que guarda Android.
    var actual by remember { mutableStateOf("") }
    var nueva by remember { mutableStateOf("") }
    var repite by remember { mutableStateOf("") }
    val action = rememberAction()
    recuerdaCambios(actual, nueva, repite, accion = action)
    val form = ChangePasswordForm(actual, nueva, repite)
    val cambia = {
        if (form.firstIssue == null) {
            action.run {
                try {
                    session.changePassword(form)
                } catch (e: AppError.WrongCurrentPassword) {
                    noVale(e.message, "actual")
                }
                action.cierra(nav)
            }
        }
    }
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.mas_cambiar_la_contrasena), nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.mas_cambiar_contrasena), enabled = form.firstIssue == null, accion = action, onClick = cambia) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNombre(
                stringResource(R.string.mas_contrasena_actual), actual, { actual = it }, null, action.falta("actual", actual), foco = true, clave = true,
            )
            // Los avisos salen en cuanto se escribe en el campo, como al crear la cuenta.
            val corta = nueva.isNotEmpty() && nueva.length < SignUpForm.MIN_PASSWORD
            CampoNombre(
                stringResource(R.string.mas_nueva_contrasena), nueva, { nueva = it }, stringResource(R.string.mas_al_menos_caracteres, SignUpForm.MIN_PASSWORD),
                when {
                    corta -> stringResource(R.string.crear_cuenta_usa_al_menos_caracteres, SignUpForm.MIN_PASSWORD)
                    nueva.isNotEmpty() && nueva == actual -> ChangePasswordForm.SAME_PASSWORD
                    else -> null
                },
                clave = true,
            )
            CampoNombre(
                stringResource(R.string.mas_repite_la_nueva), repite, { repite = it }, null,
                if (repite.isNotEmpty() && repite != nueva) stringResource(R.string.crear_cuenta_las_contrasenas_no_coinciden) else null, clave = true, onDone = { action.conTecla(cambia) },
            )
            Ayuda(stringResource(R.string.mas_al_cambiarla), Iconos.info)
        }
    }
}

/** 65 Borrar mi cuenta (ORC-74): lo que se borra, la contraseña y un botón que dice lo que hace. También sin hogar. */
@Composable
fun Pantalla65(nav: Nav) {
    val session = LocalSession.current
    var clave by remember { mutableStateOf("") }
    val action = rememberAction()
    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.mas_borrar_mi_cuenta), nav::back) },
        // Al terminar, la sesión pasa a «sin sesión» y la app vuelve a la entrada.
        bottomBar = {
            PieAccion(
                stringResource(R.string.mas_borrar_mi_cuenta_para_siempre), enabled = clave.isNotEmpty(), accion = action, tipo = TipoBoton.Destructivo,
                cargando = stringResource(R.string.comun_borrando),
            ) {
                action.run {
                    try {
                        session.deleteAccount(clave)
                    } catch (e: AppError.WrongCurrentPassword) {
                        // Solo este va en su campo; los demás (sin conexión…) no son culpa de la contraseña.
                        noVale(e.message, "clave")
                    }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.mas_se_borran_tu_usuario), Modifier.semantics { heading() }, style = StmType.encabezado, color = Stm.tokens.texto)
            Text(stringResource(R.string.mas_aviso_borrar_cuenta), style = StmType.cuerpo, color = Stm.tokens.texto2)
            Alerta(stringResource(R.string.mas_no_se_puede_deshacer), stringResource(R.string.mas_si_quieres_una_copia), error = true)
            CampoNombre(
                stringResource(R.string.comun_contrasena), clave, { clave = it }, null, action.falta("clave", clave), clave = true,
            )
        }
    }
}
