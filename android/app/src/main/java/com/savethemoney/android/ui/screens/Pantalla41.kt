package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import com.savethemoney.android.data.InvestmentText
import com.savethemoney.android.data.InvestmentTrade
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.TradeCash
import com.savethemoney.android.data.TradeSide
import com.savethemoney.android.data.parseDecimal
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.cierraConDinero
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.FilaElegir
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.PieAccion
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.falta
import com.savethemoney.android.ui.movimiento.LocalDinero
import com.savethemoney.android.ui.noVale
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.recuerdaCambios
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.trasladoDeOperacion
import java.util.UUID

/** 41 Apuntar una venta. */
@Composable
fun Pantalla41(nav: Nav, holdingId: String) {
    val finance = LocalSession.current.finance ?: return
    val inv = finance.investments
    val h = inv.holding(holdingId) ?: return NoEncontrado(nav)
    val hoy = finance.today()
    var cantidad by rememberSaveable { mutableStateOf("") }
    var precio by rememberSaveable { mutableStateOf(InvestmentText.plain(h.price)) }
    var comision by rememberSaveable { mutableStateOf("") }
    var fecha by rememberSaveable { mutableStateOf(hoy) }
    var cuenta by rememberSaveable { mutableStateOf(h.accountId) }
    var eligeFecha by remember { mutableStateOf(false) }
    var eligeCuenta by rememberSaveable { mutableStateOf(false) }
    // Uno por formulario: reintentar tras un fallo no duplica la venta.
    val idVenta = rememberSaveable { UUID.randomUUID().toString() }
    val action = rememberAction()
    recuerdaCambios(cantidad, precio, comision, fecha, cuenta, accion = action)
    val viaje = LocalDinero.current
    val resources = LocalResources.current

    fun guardar() = action.run {
        val unidades = parseDecimal(cantidad)
        val valor = parseDecimal(precio, maxFractionDigits = 6)
        if (unidades == null || valor == null) noVale(resources.getString(R.string.vender_escribe_las_participaciones_y_el), if (unidades == null) "cantidad" else "precio")
        val fee = if (comision.isBlank()) 0L else Money.entered(comision)?.takeIf { it >= 0 } ?: noVale(resources.getString(R.string.vender_escribe_la_comision_con_numeros), "comision")
        val trade = InvestmentTrade(idVenta, h.householdId, h.id, fecha.toString(), TradeSide.Sell, unidades, valor, fee)
        finance.addTrade(trade, cuenta?.let { TradeCash(it, null, trade.cashImpact, "Venta de ${h.trimmedName}") })
        action.cierraConDinero(nav, finance, viaje, trasladoDeOperacion(trade, h.currency))
    }

    StmScreen(
        topBar = { CabeceraInterna(stringResource(R.string.vender_vender_activo, h.trimmedName), nav::back) },
        bottomBar = { PieAccion(stringResource(R.string.vender_apuntar_venta), accion = action, onClick = ::guardar) },
        overlay = if (!eligeCuenta) null else ({ HojaCuentas(stringResource(R.string.vender_ingresar_en), sinCuenta(), finance, cuenta, { cuenta = it }) { eligeCuenta = false } }),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CampoNumero(stringResource(R.string.activo_participaciones), cantidad, { cantidad = it }, stringResource(R.string.vender_tienes, InvestmentText.shownQuantity(inv.position(h).quantity)), foco = true, error = action.falta("cantidad", cantidad))
            CampoNumero(stringResource(R.string.apuntar_precio_precio_por_participacion), precio, { precio = it }, null, h.currency, error = action.falta("precio", precio))
            CampoNombre(stringResource(R.string.vender_comision_opcional), comision, { comision = it }, null, action.falta("comision", comision), dinero = true)
            Grupo(
                null,
                { FilaElegir(stringResource(R.string.comun_fecha), Fechas.largo(fecha, hoy)) { eligeFecha = true } },
                { FilaElegir(stringResource(R.string.vender_ingresar_en), finance.account(cuenta)?.name ?: sinCuenta()) { eligeCuenta = true } },
            )
            Ayuda(stringResource(R.string.vender_si_eliges_una_cuenta_se_apunta))
        }
    }
    if (eligeFecha) SelectorFecha(fecha, { if (!it.isAfter(hoy)) fecha = it }) { eligeFecha = false }
}
