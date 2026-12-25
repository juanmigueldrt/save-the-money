package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.CreditCardSummary
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.IconoGrande
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.FilasVivas
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.movimiento.recuerdaMedida
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo

/** 10 Tarjetas: el próximo cargo de todas y, de cada una, su cargo, cuánto se ha usado y lo gastado en el extracto abierto. */
@Composable
fun Pantalla10(nav: Nav) {
    val finance = LocalSession.current.finance ?: return
    val cards = finance.cards
    val cuentas = cards.cardAccounts
    val nueva = { nav.go(Route.FormCuenta(kind = AccountKind.CreditCard)) }
    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.tarjetas_tarjetas), nav::back) {
                BotonIcono(Iconos.plus, stringResource(R.string.tarjetas_anadir_tarjeta), nueva, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Mas, nav),
        snackbar = cards.error?.takeIf { cards.isLoaded }?.let { e -> { AvisoAbajo(e) } },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                !cards.isLoaded -> TarjetasSinCargar(finance)
                cuentas.isEmpty() -> EstadoPantalla(
                    Iconos.creditCard, stringResource(R.string.tarjetas_aun_no_hay_tarjetas), stringResource(R.string.tarjetas_anade_la_tuya),
                    stringResource(R.string.tarjetas_anadir_tarjeta), Iconos.plus, onClick = nueva,
                )
                else -> {
                    // Con una sola, su cargo ya está en ella.
                    if (cuentas.size > 1 && cards.nextPaymentsTotal > 0) {
                        val puedeSubir = cuentas.any { cards.summary(it)?.next?.isEstimate == true }
                        CargoDestacado(stringResource(R.string.tarjetas_proximos_cargos), cards.nextPaymentsTotal, if (puedeSubir) stringResource(R.string.tarjetas_puede_subir) else null)
                    }
                    val entrada = recuerdaEntrada("tarjetas", cuentas.size)
                    FilasVivas(cuentas, { it.id }, lista = "tarjetas", hueco = 12.dp) { cuenta ->
                        val resumen = cards.summary(cuenta)
                        // La que se cierra ya no tiene puesto.
                        val orden = cuentas.indexOfFirst { it.id == cuenta.id }.coerceAtLeast(0)
                        if (resumen == null) SinCondiciones(cuenta, nav) else TarjetaDeCredito(cuenta, resumen, entrada, orden) { nav.go(Route.Tarjeta(cuenta.id)) }
                    }
                }
            }
        }
    }
}

/** El cargo, en grande y en la tarjeta que contrasta. */
@Composable
internal fun CargoDestacado(titulo: String, cargo: Long, detalle: String?) = StmCard(color = Stm.tokens.contraste) {
    val suave = Stm.tokens.sobreContraste2
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(titulo, style = StmType.detalle, color = suave)
        Importe(-cargo, style = StmType.cifraGrande, contraste = true)
        if (detalle != null) Text(detalle, style = StmType.detalle, color = suave)
    }
}

@Composable
private fun TarjetaDeCredito(cuenta: Account, s: CreditCardSummary, entrada: Entrada, orden: Int, onClick: () -> Unit) = StmCard(onClick = onClick) {
    val t = Stm.tokens
    val resources = LocalResources.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Nombre(cuenta.name, stringResource(s.terms.paymentMode.titulo), abre = true)
        val proximo = s.next
        val cargo = @Composable { m: Modifier ->
            Column(m) {
                Text(stringResource(R.string.comun_proximo_cargo), style = StmType.detalle, color = t.texto2)
                Importe(-(proximo?.amount ?: 0), style = StmType.cifra)
            }
        }
        val cuando = @Composable { if (proximo != null) Etiqueta(Iconos.calendarDays, fechaLarga(proximo.due, resources), t.relleno, t.texto) }
        if (letraGrande()) {
            cargo(Modifier)
            cuando()
        } else {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                cargo(Modifier.weight(1f))
                cuando()
            }
        }
        Uso(s, recuerdaMedida(s.usedFraction.barra(), "tarjetas:${cuenta.id}"), entrada, orden)
        FilaDato(
            stringResource(R.string.tarjetas_gastado_en_este_extracto), stringResource(R.string.tarjetas_se_cobra_el, fechaLarga(s.terms.paymentDate(s.openStatement), resources)), 0.dp,
        ) { Importe(-s.spentThisCycle) }
    }
}

@Composable
private fun SinCondiciones(cuenta: Account, nav: Nav) = StmCard {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Nombre(cuenta.name, stringResource(R.string.tarjetas_falta_poner_el_limite_y_como), abre = false)
        Boton(stringResource(R.string.tarjeta_configurar_tarjeta), { nav.go(Route.CondicionesTarjeta(cuenta.id)) }, Modifier.fillMaxWidth(), TipoBoton.Secundario)
    }
}

@Composable
private fun Nombre(nombre: String, detalle: String, abre: Boolean) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    IconoGrande(Iconos.creditCard)
    Column(Modifier.weight(1f)) {
        Text(nombre, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
        Text(detalle, style = StmType.detalle, color = Stm.tokens.texto2)
    }
    if (abre) StmIcon(Iconos.chevronRight, Stm.tokens.texto2)
}
