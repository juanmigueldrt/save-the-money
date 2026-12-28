package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.BudgetGroup
import com.savethemoney.android.data.BuyQuote
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.InvestmentPlan
import com.savethemoney.android.data.InvestmentText
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.TradeCash
import com.savethemoney.android.data.parseDecimal
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.cierraConDinero
import com.savethemoney.android.ui.components.Alerta
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.FilaCambia
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.LocalDinero
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.theme.numeros
import com.savethemoney.android.ui.trasladoDeOperacion
import java.math.BigDecimal
import java.util.UUID

/** 67 Comprar un activo, por importe o por participaciones. Se apunta aquí: el bróker no recibe ninguna orden. */
@Composable
fun Pantalla67(nav: Nav, holdingId: String) {
    val finance = LocalSession.current.finance ?: return
    val inv = finance.investments
    val h = inv.holding(holdingId) ?: return NoEncontrado(nav)
    val hoy = finance.today()
    val action = rememberAction()
    val viaje = LocalDinero.current
    val resources = LocalResources.current
    var porCantidad by rememberSaveable { mutableStateOf(false) }
    var escrito by rememberSaveable { mutableStateOf("") }
    var comision by rememberSaveable(h.id) { mutableStateOf(InvestmentText.plain(h.feeRate)) }
    var cuenta by rememberSaveable(h.id) { mutableStateOf(h.accountId) }
    var fecha by rememberSaveable { mutableStateOf(hoy) }
    var repetir by rememberSaveable { mutableStateOf(false) }
    // Uno por compra: repetirla no la duplica. Solo cambia al vaciar el importe; mientras se vea lo escrito, sigue siendo esa compra.
    var idCompra by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var eligeCuenta by rememberSaveable { mutableStateOf(false) }
    var eligeFecha by remember { mutableStateOf(false) }
    recuerdaCambios(porCantidad, escrito, comision, cuenta, fecha, repetir, accion = action, clave = idCompra)
    val tasa = if (comision.isBlank()) BigDecimal.ZERO else parseDecimal(comision, maxFractionDigits = 3)
    val calculo = tasa?.let { t ->
        if (porCantidad) parseDecimal(escrito)?.let { BuyQuote.byQuantity(it, h.price, t) } else Money.entered(escrito)?.let { BuyQuote.byAmount(it, h.price, t) }
    }

    fun comprar(c: BuyQuote) = action.run {
        val ahorro = finance.categories.firstOrNull { it.kind == CategoryKind.Expense && it.budgetGroup == BudgetGroup.Savings }
        val cargo = cuenta?.let { TradeCash(it, ahorro?.id, -c.total, "Compra de ${h.trimmedName}") }
        val compra = c.trade(h, h.price, fecha, id = idCompra)
        // Con el id de la compra (uno por cada vez que se pulsa «Comprar»): el plan no se crea dos veces.
        val mensual = if (repetir) InvestmentPlan(compra.id, h.householdId, h.id, cuenta, c.amount, startsOn = fecha.plusMonths(1).toString()) else null
        val completa = finance.addTrade(compra, cargo, mensual)
        if (!completa) {
            // La compra ya está entera: la pantalla sigue abierta, vacía y con otro id, para la siguiente.
            idCompra = UUID.randomUUID().toString()
            escrito = ""
            repetir = false
            noVale(resources.getString(R.string.activo_la_compra_esta_apuntada_pero_no))
        }
        action.cierraConDinero(nav, finance, viaje, trasladoDeOperacion(compra, h.currency))
    }

    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.activo_comprar_2, h.trimmedName), nav::back) },
        bottomBar = {
            PieAccion(
                calculo?.let { stringResource(R.string.activo_comprar_2, Money.format(it.total)) } ?: stringResource(R.string.cartera_comprar), enabled = calculo != null, accion = action,
            ) { calculo?.let(::comprar) }
        },
        overlay = if (!eligeCuenta) null else ({ HojaCuentas(stringResource(R.string.activo_desde), sinCuenta(), finance, cuenta, { cuenta = it }) { eligeCuenta = false } }),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (h.price.signum() <= 0) {
                Alerta(stringResource(R.string.activo_apunta_primero_el_precio_de_hoy))
                return@Column
            }
            Segmented(listOf(stringResource(R.string.comun_importe), stringResource(R.string.activo_participaciones)), if (porCantidad) 1 else 0, {
                porCantidad = it == 1
                escrito = ""
            })
            if (porCantidad) {
                val mal = escrito.isNotBlank() && parseDecimal(escrito) == null
                CampoNumero(stringResource(R.string.activo_participaciones), escrito, { escrito = it }, if (mal) stringResource(R.string.activo_escribe_las_participaciones_con) else null, foco = true)
            } else {
                CampoImporte(escrito, { escrito = it }, foco = true)
            }
            CampoNumero(stringResource(R.string.activo_comision), comision, { comision = it }, if (tasa == null) stringResource(R.string.form_activo_escribe_la_comision_con_numeros_p) else null, porcentaje = true)
            Grupo(
                null,
                {
                    if (porCantidad) FilaImporte(stringResource(R.string.comun_importe), calculo?.amount)
                    else FilaDato(stringResource(R.string.activo_participaciones), stringResource(R.string.activo_a_precio, InvestmentText.price(h.price, h.currency))) {
                        // Las participaciones son una cifra suelta que no es dinero.
                        Text(calculo?.let { InvestmentText.shownQuantity(it.quantity) } ?: "—", style = StmType.cuerpoFuerte.numeros, color = Stm.tokens.texto)
                    }
                },
                { FilaImporte(stringResource(R.string.activo_comision), calculo?.fee) },
                { FilaImporte(stringResource(R.string.activo_total), calculo?.total) },
            )
            Grupo(
                null,
                { FilaElegir(stringResource(R.string.activo_desde), finance.account(cuenta)?.name ?: sinCuenta()) { eligeCuenta = true } },
                { FilaElegir(stringResource(R.string.comun_fecha), Fechas.largo(fecha, hoy)) { eligeFecha = true } },
                { FilaCambia(stringResource(R.string.activo_repetir_cada_mes), repetir) { repetir = it } },
            )
            Ayuda(stringResource(R.string.activo_la_compra_se_apunta_en_la_app), Iconos.info)
        }
    }
    if (eligeFecha) SelectorFecha(fecha, { if (!it.isAfter(hoy)) fecha = it }) { eligeFecha = false }
}

/** Un importe suelto o, mientras no se puede calcular, «—». */
@Composable
private fun FilaImporte(nombre: String, importe: Long?) =
    if (importe == null) FilaDato(nombre, "—") else FilaDato(nombre, Money.escrito(importe))
