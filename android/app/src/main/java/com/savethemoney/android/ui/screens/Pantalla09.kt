package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.CampoDeSaldo
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.avisoDeDeuda
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.frases
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo
import java.util.UUID

/** 09 Nueva o editar cuenta: nombre, tipo, saldo inicial, si es la predeterminada y si cuenta en el patrimonio. */
@Composable
fun Pantalla09(nav: Nav, accountId: String?, kind: AccountKind?) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val editando = rememberRow(accountId, finance::account)
    if (accountId != null && editando == null) return NoEncontrado(nav)
    var nombre by rememberSaveable { mutableStateOf(editando?.name ?: "") }
    var tipo by rememberSaveable { mutableStateOf(editando?.kind ?: kind ?: AccountKind.Checking) }
    var saldo by rememberSaveable { mutableStateOf(editando?.openingMinor?.takeIf { it != 0L }?.let(Money::input) ?: "") }
    var predeterminada by rememberSaveable { mutableStateOf(editando?.isDefault ?: false) }
    var patrimonio by rememberSaveable { mutableStateOf(editando?.includeInNetWorth ?: true) }
    val action = rememberAction()
    recuerdaCambios(nombre, tipo, saldo, predeterminada, patrimonio, accion = action)
    // Identificador de la cuenta nueva, uno por formulario: reintentar el alta con el mismo no crea otra.
    val idCuenta = rememberSaveable { UUID.randomUUID().toString() }
    // Una tarjeta ya creada no puede cambiar de tipo (el servidor también lo rechaza).
    val tarjetaFija = editando?.kind == AccountKind.CreditCard
    val resources = LocalResources.current

    // Los campos se comprueban en el orden en que se ven: se avisa del primero.
    fun guardar() = action.run {
        AccountDraft(nombre, tipo).issue?.let { noVale(it, "nombre") }
        val apertura = if (saldo.isBlank()) 0L else Money.entered(saldo) ?: noVale(resources.getString(R.string.form_cuenta_el_saldo_inicial_no_es_un), "saldo")
        // Quién la ve lo decide quien la crea (`created_by`): al editar se queda como estaba; una nueva es de quien la crea.
        val dueno = if (editando != null) editando.ownerId else session.profile?.id
        val draft = AccountDraft(nombre, tipo, apertura, dueno, idCuenta)
        if (editando != null) {
            finance.updateAccount(
                editando.copy(
                    name = draft.trimmedName, kind = tipo, openingMinor = apertura, ownerId = dueno,
                    isDefault = predeterminada, includeInNetWorth = patrimonio,
                ),
            )
        } else {
            val nueva = finance.createAccount(draft)
            if (predeterminada || !patrimonio) finance.updateAccount(nueva.copy(isDefault = predeterminada, includeInNetWorth = patrimonio))
        }
        action.cierra(nav)
    }

    StmScreen(
        topBar = { CabeceraInterna(stringResource(if (editando != null) R.string.form_cuenta_editar_cuenta else R.string.form_cuenta_nueva_cuenta), nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.comun_guardar), accion = action, onClick = ::guardar) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNombre(stringResource(R.string.comun_nombre), nombre, { nombre = it }, null, action.falta("nombre", nombre), foco = editando == null)
            Text(stringResource(R.string.form_cuenta_tipo), Modifier.semantics { heading() }, style = StmType.detalleFuerte, color = Stm.tokens.texto)
            ChipRow(Modifier.fillMaxWidth()) {
                AccountKind.entries.filter { !tarjetaFija || it == AccountKind.CreditCard }.forEach { t ->
                    Chip(stringResource(if (t == AccountKind.Checking) R.string.form_cuenta_corriente else t.titulo), selected = t == tipo, onClick = { tipo = t })
                }
            }
            if (tarjetaFija) Ayuda(stringResource(R.string.form_cuenta_una_tarjeta_de_credito_no_puede))
            CampoNombre(
                stringResource(R.string.form_cuenta_saldo_inicial), saldo, { saldo = it },
                stringResource(if (tipo.isLiability) R.string.form_cuenta_lo_que_debias else R.string.form_cuenta_lo_que_habia), action.falta("saldo", saldo), dinero = true, cuentas = true,
                aviso = avisoDeDeuda(CampoDeSaldo.Inicial, tipo, saldo, resources.frases()),
            )
            Grupo(
                null,
                { FilaCambia(stringResource(R.string.form_cuenta_cuenta_predeterminada), predeterminada, stringResource(R.string.form_cuenta_sale_elegida)) { predeterminada = it } },
                { FilaCambia(stringResource(R.string.form_cuenta_contar_en_el_patrimonio), patrimonio, stringResource(R.string.form_cuenta_si_no_guarda_su_saldo)) { patrimonio = it } },
            )
            Ayuda(stringResource(R.string.form_cuenta_solo_tu_ves_esta_cuenta), Iconos.lock)
        }
    }
}
