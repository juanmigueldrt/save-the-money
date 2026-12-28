package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.savethemoney.android.data.CardInstallment
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementText
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.Chip
import com.savethemoney.android.ui.components.ChipRow
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FilaCifra
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.HojaElegir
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

/** 13 Pagar a plazos: la compra, en cuántos meses, el interés y lo que se pagará. Con la compra ya a plazos, los cambia o los quita. */
@Composable
fun Pantalla13(nav: Nav, cardId: String?, movementId: String?) {
    val finance = LocalSession.current.finance ?: return
    val cards = finance.cards
    val titulo = stringResource(R.string.acciones_movimiento_pagar_a_plazos)
    if (!cards.isLoaded) return StmScreen(topBar = { CabeceraInterna(titulo, nav::back) }) { TarjetasSinCargar(finance) }
    val cuenta = cards.card(cardId) ?: return NoEncontrado(nav)
    val candidatas = cards.deferrable(cuenta)
    var compraId by rememberSaveable { mutableStateOf(movementId ?: candidatas.singleOrNull()?.id) }
    val compra = cards.movements(cuenta).firstOrNull { it.id == compraId }
    val plan = compra?.let(cards::installment)
    val valida = compra != null && (plan != null || candidatas.any { it.id == compra.id })
    val action = rememberAction()
    // Si no hay ninguna que se pueda aplazar (o la que se pidió no se puede), se explica.
    if (!valida && !action.busy && (movementId != null || candidatas.isEmpty())) {
        return StmScreen(topBar = { CabeceraInterna(titulo, nav::back) }) {
            EstadoPantalla(
                Iconos.calendarDays, stringResource(R.string.aplazar_compra_no_se_puede), stringResource(R.string.aplazar_compra_solo_compras_de_50_o_mas), stringResource(R.string.comun_entendido), onClick = nav::back,
            )
        }
    }
    var meses by rememberSaveable(compraId) { mutableIntStateOf(plan?.months ?: CardInstallment.commonMonths.first()) }
    var tin by rememberSaveable(compraId) { mutableStateOf(tasa(plan?.rate ?: cards.summary(cuenta)?.terms?.installmentRate ?: 14.0)) }
    var eligiendo by rememberSaveable { mutableStateOf(compraId == null) }
    var quitando by rememberSaveable { mutableStateOf(false) }
    recuerdaCambios(compraId, meses, tin, accion = action)
    val interes = leerInteres(tin)
    val resources = LocalResources.current
    val cuando = @Composable { m: Movement -> stringResource(R.string.aplazar_compra_importe_y_dia, Money.format(-m.amountMinor), Fechas.cercana(m.day, finance.today())) }
    StmScreen(
        topBar = { CabeceraInterna(titulo, nav::back) },
        bottomBar = {
            PieAccion(if (plan == null) titulo else stringResource(R.string.comun_guardar), enabled = valida, accion = action) {
                action.run {
                    val tipo = interes ?: noVale(resources.getString(R.string.aplazar_compra_revisa_el_interes), "tin")
                    cards.deferPurchase(compra ?: return@run, meses, cuenta, tipo)
                    action.cierra(nav)
                }
            }
        },
        overlay = when {
            quitando && plan != null -> {
                {
                    DialogoConfirmar(stringResource(R.string.aplazar_compra_quitar_pregunta), stringResource(R.string.aplazar_compra_vuelve_al_extracto), stringResource(R.string.aplazar_compra_quitar), { quitando = false }, haciendo = stringResource(R.string.comun_un_momento), hecho = stringResource(R.string.comun_hecho), marcha = action) {
                        action.run {
                            cards.remove(plan)
                            nav.sinPreguntar(nav::back)
                        }
                    }
                }
            }
            eligiendo && plan == null -> {
                {
                    HojaElegir(
                        stringResource(R.string.aplazar_compra_elige_una_compra),
                        candidatas.map { m -> Eleccion("${MovementText.display(m.description)} · ${cuando(m)}", m.id == compraId) { compraId = m.id } },
                    ) { eligiendo = false }
                }
            }
            else -> null
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val rotulo = stringResource(R.string.aplazar_compra_compra)
            val nombre = if (compra == null) stringResource(R.string.aplazar_compra_elige_una_compra) else MovementText.display(compra.description)
            val detalle = compra?.let { cuando(it) }
            Grupo(null, { if (plan == null) FilaElegir(rotulo, nombre, detalle) { eligiendo = true } else FilaDato(rotulo, nombre, detalle) })
            Text(stringResource(R.string.aplazar_compra_en_cuantos_meses), Modifier.padding(horizontal = 4.dp).semantics { heading() }, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
            ChipRow {
                // También el plazo que ya tenga, aunque no sea de los que se ofrecen.
                (CardInstallment.commonMonths + listOfNotNull(plan?.months)).distinct().sorted().forEach { n -> Chip("$n", selected = n == meses, onClick = { meses = n }) }
            }
            CampoNombre(
                stringResource(R.string.condiciones_tarjeta_interes_a_plazos), tin, { tin = it }, null,
                if (interes == null) stringResource(R.string.condiciones_tarjeta_entre_0_y_60) else action.falta("tin", tin), porcentaje = true,
            )
            if (compra != null && interes != null) {
                val importe = -compra.amountMinor
                val cuota = CardInstallment.payment(importe, meses, interes)
                Grupo(
                    stringResource(R.string.aplazar_compra_lo_que_pagaras),
                    { FilaCifra(stringResource(R.string.condiciones_tarjeta_cuota_al_mes), Money.escrito(cuota)) },
                    { FilaCifra(stringResource(R.string.aplazar_compra_total), Money.escrito(cuota * meses)) },
                    { FilaCifra(stringResource(R.string.aplazar_compra_intereses), Money.escrito(cuota * meses - importe), stringResource(R.string.tarjeta_tin, tasa(interes))) },
                )
            }
            if (plan == null) {
                Ayuda(stringResource(R.string.aplazar_compra_solo_del_extracto_abierto), Iconos.info)
            } else {
                Boton(stringResource(R.string.aplazar_compra_quitar_los_plazos), { quitando = true }, Modifier.fillMaxWidth(), TipoBoton.Destructivo, accion = action)
            }
        }
    }
}
