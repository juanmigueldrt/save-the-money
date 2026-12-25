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
import com.savethemoney.android.data.AssetClass
import com.savethemoney.android.data.Holding
import com.savethemoney.android.data.InvestmentKind
import com.savethemoney.android.data.InvestmentText
import com.savethemoney.android.data.Region
import com.savethemoney.android.data.parseDecimal
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.FilaEscribir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo
import com.savethemoney.android.ui.trasGuardar
import java.math.BigDecimal
import java.util.UUID

/** Lo que se abre encima del formulario de un activo. */
private enum class EnActivo { Clase, Cuenta, Borrar }

/** 39 Nuevo activo o editar [holdingId]. */
@Composable
fun Pantalla39(nav: Nav, holdingId: String?) {
    val finance = LocalSession.current.finance ?: return
    val inv = finance.investments
    val action = rememberAction()
    val vibra = recuerdaVibracion()
    val editando = rememberFila(holdingId, action.busy, inv::holding)
    if (holdingId != null && editando == null) return NoEncontrado(nav)
    var nombre by rememberSaveable { mutableStateOf(editando?.name.orEmpty()) }
    var simbolo by rememberSaveable { mutableStateOf(editando?.symbol.orEmpty()) }
    var tipo by rememberSaveable { mutableStateOf(editando?.kind ?: InvestmentKind.Fund) }
    var clase by rememberSaveable { mutableStateOf(editando?.assetClass ?: AssetClass.Equity) }
    // Quién lo ve lo decide quien lo crea (`created_by`): al editar se queda como estaba; uno nuevo es de quien lo crea.
    val dueno = if (editando != null) editando.ownerId else LocalSession.current.profile?.id
    var cuenta by rememberSaveable { mutableStateOf(editando?.accountId) }
    var precio by rememberSaveable { mutableStateOf(editando?.price?.takeIf { it.signum() > 0 }?.let(InvestmentText::plain).orEmpty()) }
    var comision by rememberSaveable { mutableStateOf(editando?.feeRate?.takeIf { it.signum() > 0 }?.let(InvestmentText::plain).orEmpty()) }
    var nota by rememberSaveable { mutableStateOf(editando?.note.orEmpty()) }
    var encima by rememberSaveable { mutableStateOf<EnActivo?>(null) }
    recuerdaCambios(nombre, simbolo, tipo, clase, cuenta, precio, comision, nota, accion = action)
    // Identificador del activo nuevo, uno por formulario: reintentar el alta con el mismo no crea otro.
    val idActivo = rememberSaveable { UUID.randomUUID().toString() }
    val resources = LocalResources.current

    // Los campos se comprueban en el orden en que se ven: se avisa del primero.
    fun guardar() = action.run {
        Holding("", "", nombre).issue?.let { noVale(it, "nombre") }
        val valor = if (precio.isBlank()) BigDecimal.ZERO else parseDecimal(precio, maxFractionDigits = 6) ?: noVale(resources.getString(R.string.form_activo_escribe_el_precio_con_coma_para), "precio")
        val tasa = if (comision.isBlank()) BigDecimal.ZERO else parseDecimal(comision, maxFractionDigits = 3) ?: noVale(resources.getString(R.string.form_activo_escribe_la_comision_con_numeros_p), "comision")
        val hoy = finance.today()
        val cambiaPrecio = editando?.let { it.price.compareTo(valor) != 0 } ?: (valor.signum() > 0)
        val base = editando ?: Holding(
            idActivo, inv.householdId, nombre, price = valor, priceOn = if (valor.signum() > 0) hoy.toString() else null,
        )
        val item = base.copy(
            name = nombre, symbol = simbolo, kind = tipo, assetClass = clase, ownerId = dueno, accountId = cuenta, feeRate = tasa,
            note = nota.trim().ifEmpty { null },
        )
        item.issue?.let { noVale(it) }
        // Un precio nuevo también queda en el histórico, para el gráfico: va en la misma escritura que el activo.
        inv.save(item, price = valor.takeIf { cambiaPrecio && it.signum() > 0 }, priceDay = hoy)
        action.cierra(nav)
    }

    StmScreen(
        topBar = { CabeceraInterna(stringResource(if (editando == null) R.string.form_activo_nuevo_activo else R.string.form_activo_editar_activo), nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.comun_guardar), accion = action, onClick = ::guardar) },
        overlay = encima?.let { que ->
            {
                val cerrar = { encima = null }
                when (que) {
                    EnActivo.Clase -> HojaElegir(stringResource(R.string.form_activo_clase), AssetClass.entries.map { a -> Eleccion(stringResource(a.titulo), a == clase) { clase = a } }, cerrar)
                    EnActivo.Cuenta -> HojaCuentas(stringResource(R.string.form_activo_donde_esta), stringResource(R.string.form_activo_ninguna_cuenta), finance, cuenta, { cuenta = it }, cerrar)
                    EnActivo.Borrar -> DialogoConfirmar(stringResource(R.string.form_activo_borrar_este_activo), stringResource(R.string.form_activo_se_borran_tambien_sus_precios), stringResource(R.string.comun_borrar), cerrar, marcha = action) {
                        if (editando != null) {
                            action.run {
                                inv.delete(editando)
                                action.cierra(nav) {
                                    nav.back()
                                    // Su ficha ya no tiene nada que enseñar.
                                    if ((nav.current as? Route.Activo)?.holdingId == editando.id) nav.back()
                                }
                            }
                        }
                    }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNombre(stringResource(R.string.comun_nombre), nombre, { nombre = it }, null, action.falta("nombre", nombre), foco = editando == null)
            CampoNombre(stringResource(R.string.form_activo_ticker_o_isin_opcional), simbolo, { simbolo = it }, null, null)
            Text(stringResource(R.string.form_activo_tipo), Modifier.semantics { heading() }, style = StmType.detalleFuerte, color = Stm.tokens.texto)
            ChipRow(Modifier.fillMaxWidth()) {
                InvestmentKind.entries.forEach { k ->
                    Chip(stringResource(k.titulo), selected = k == tipo, onClick = {
                        tipo = k
                        if (editando == null) clase = k.defaultAssetClass
                    })
                }
            }
            CampoNumero(stringResource(R.string.form_activo_precio_actual_por_participacion), precio, { precio = it }, stringResource(R.string.form_activo_el_precio_lo_apuntas_tu_buscalo), editando?.currency ?: Region.CURRENCY, error = action.falta("precio", precio))
            CampoNumero(stringResource(R.string.form_activo_comision_de_compra), comision, { comision = it }, null, porcentaje = true, error = action.falta("comision", comision))
            Grupo(
                null,
                { FilaElegir(stringResource(R.string.form_activo_clase), stringResource(clase.titulo)) { encima = EnActivo.Clase } },
                { FilaElegir(stringResource(R.string.form_activo_donde_esta), finance.account(cuenta)?.name ?: stringResource(R.string.form_activo_ninguna_cuenta)) { encima = EnActivo.Cuenta } },
                { FilaEscribir(stringResource(R.string.form_movimiento_nota), nota, { nota = it }, stringResource(R.string.inversiones_opcional), lineas = 6) },
            )
            Ayuda(stringResource(R.string.form_activo_solo_tu_ves_tus_inversiones), Iconos.lock)
            if (editando != null) {
                Boton(stringResource(if (editando.isArchived) R.string.comun_desarchivar else R.string.comun_archivar), {
                    action.run {
                        nav.trasGuardar({
                            finance.cambiaArchivado(editando)
                            vibra(Vibra.Leve)
                        }) {
                            nav.back()
                            // Lo archivado se ve en la lista, no en su ficha.
                            if (!editando.isArchived && (nav.current as? Route.Activo)?.holdingId == editando.id) nav.back()
                        }
                    }
                }, Modifier.fillMaxWidth(), TipoBoton.Tarjeta, accion = action)
                Boton(stringResource(R.string.form_activo_borrar_activo_y_sus_operaciones), { encima = EnActivo.Borrar }, Modifier.fillMaxWidth(), TipoBoton.Destructivo, accion = action)
            }
        }
    }
}
