package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.MovementText
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType

/** 34 Un movimiento, abierto desde una cuenta o desde Pagos: sus datos y las mismas acciones que en la lista. */
@Composable
fun Pantalla34(nav: Nav, movementId: String) {
    val finance = LocalSession.current.finance ?: return
    val action = rememberAction()
    val m = rememberMovimiento(movementId, finance, action.busy) ?: return NoEncontrado(nav)
    var confirmaTransferencia by remember { mutableStateOf(false) }
    var pago by rememberSaveable { mutableStateOf<String?>(null) }
    val hoy = finance.today()
    StmScreen(
        topBar = { CabeceraInterna(MovementText.display(m.description), nav::back) },
        snackbar = action.error?.let { { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { AvisoDeFallo(action) } } },
        overlay = if (confirmaTransferencia) {
            { DialogoBorrarTransferencia(m, finance, action, { confirmaTransferencia = false }, nav::back) }
        } else pago?.let { cargo ->
            {
                val cierra = { pago = null }
                CapaPago(cargo, finance, nav, action, onVer = { cierra() }, onDismiss = cierra, onBorrado = nav::back)
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StmCard {
                Importe(m.amountMinor, style = StmType.cifraGrande, neutro = m.excluded || m.transferId != null)
                Text(Fechas.diaLargo(m.day, hoy), Modifier.padding(top = 4.dp), style = StmType.detalle, color = Stm.tokens.texto2)
            }
            finance.pagoDe(m)?.let { cargo -> StmCard { EsElPago(cargo, finance) { pago = cargo.id } } }
            Grupo(
                null,
                { FilaDato(stringResource(R.string.comun_categoria), finance.category(m.categoryId)?.name ?: stringResource(R.string.comun_sin_categoria)) },
                finance.account(m.accountId)?.name?.let { { FilaDato(stringResource(R.string.comun_cuenta), it) } },
                m.payee?.let { { FilaDato(stringResource(R.string.movimientos_beneficiario), it) } },
                if (m.tags.isEmpty()) null else ({ FilaDato(stringResource(R.string.movimientos_etiquetas), m.tags.joinToString(" ") { "#$it" }) }),
                if (m.notes.isNullOrEmpty()) {
                    { FilaElegir(stringResource(R.string.movimientos_anadir_nota)) { nav.go(Route.FormMovimiento(movementId = m.id)) } }
                } else {
                    { FilaDato(stringResource(R.string.form_movimiento_nota), m.notes) }
                },
                if (!m.isReviewed && !m.excluded) null else ({
                    val estado = listOfNotNull(
                        if (m.isReviewed) stringResource(R.string.movimientos_revisado) else null,
                        if (m.excluded) stringResource(R.string.movimientos_excluido_del_presupuesto) else null,
                    )
                    FilaDato(stringResource(R.string.movimientos_estado), estado.joinToString(" · "))
                }),
            )
            StmCard { AccionesDeMovimiento(m, finance, nav, action, cerrar = {}, fuera = nav::back) { confirmaTransferencia = true } }
        }
    }
}
