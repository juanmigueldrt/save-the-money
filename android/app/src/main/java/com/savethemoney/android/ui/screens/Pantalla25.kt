package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AllocationSlice
import com.savethemoney.android.data.ChartRange
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Portfolio
import com.savethemoney.android.ui.InvestmentModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Ayuda
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.DosBotones
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.GraficoLinea
import com.savethemoney.android.ui.components.GrupoVivo
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.recuerdaEntrada
import com.savethemoney.android.ui.panel.fraction
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo

/** 25 Inversiones: lo que vale la cartera y cómo ha ido, los activos, comprar y el reparto. */
@Composable
fun Pantalla25(nav: Nav) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val inv = finance.investments
    val action = rememberAction()
    var rango by rememberSaveable { mutableIntStateOf(4) }
    var eligiendo by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        inv.load()
        inv.loadMembers(session.backend)
    }
    val rangos = listOf(ChartRange.Week, ChartRange.Month, ChartRange.HalfYear, ChartRange.Year, ChartRange.All)
    val activos = inv.activeHoldings
    val cartera = inv.portfolio
    val nuevo = { nav.go(Route.FormActivo()) }
    StmScreen(
        topBar = {
            CabeceraInterna(stringResource(R.string.patrimonio_inversiones), nav::back) {
                BotonIcono(Iconos.plus, stringResource(R.string.cartera_anadir_un_activo), nuevo, tipo = TipoBoton.Tarjeta)
            }
        },
        destino = Destino(Tab.Mas, nav),
        snackbar = inv.error?.takeIf { inv.isLoaded }?.let { e -> { AvisoAbajo(e) } },
        overlay = if (!eligiendo) null else ({
            HojaElegir(stringResource(R.string.cartera_comprar_activo), activos.map { h -> Eleccion(h.trimmedName, false) { nav.go(Route.Comprar(h.id)) } }) { eligiendo = false }
        }),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                !inv.isLoaded && inv.error != null && !action.busy -> EstadoPantalla(
                    Iconos.circleAlert, stringResource(R.string.cartera_no_llegan), stringResource(R.string.patrimonio_revisa_la_conexion),
                    stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
                ) { action.run { inv.load() } }
                !inv.isLoaded -> CargandoLista()
                activos.isEmpty() -> EstadoPantalla(
                    Iconos.chartColumn, stringResource(R.string.cartera_sin_inversiones_todavia), stringResource(R.string.cartera_anade_un_fondo_un_etf_o),
                    stringResource(R.string.cartera_anadir_un_activo), Iconos.plus, onClick = nuevo,
                )
                else -> {
                    // Sin nada comprado no hay cartera que enseñar.
                    if (cartera.positions.isNotEmpty()) Cartera(cartera, inv, rangos, rango) { rango = it }
                    GrupoVivo(stringResource(R.string.cartera_tus_activos), activos, { it.id }, "cartera") { h -> FilaActivo(inv.position(h), inv) { nav.go(Route.Activo(h.id)) } }
                    DosBotones(
                        Modifier.fillMaxWidth(),
                        { m -> Boton(stringResource(R.string.cartera_comprar), { activos.singleOrNull()?.let { nav.go(Route.Comprar(it.id)) } ?: run { eligiendo = true } }, m) },
                        { m -> Boton(stringResource(R.string.cartera_aportaciones), { nav.go(Route.InversionesRecurrentes) }, m, TipoBoton.Tarjeta) },
                    )
                    if (cartera.allocation.isNotEmpty()) Distribucion(cartera.allocation)
                    Ayuda(stringResource(R.string.cartera_esto_no_es_asesoramiento_de))
                }
            }
        }
    }
}

@Composable
private fun Cartera(cartera: Portfolio, inv: InvestmentModel, rangos: List<ChartRange>, rango: Int, onRango: (Int) -> Unit) = StmCard {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Etiqueta(stringResource(R.string.cartera_tu_cartera))
            if (cartera.mixedCurrencies) {
                CifraQueRueda(Money.MIXED, StmType.cifraGrande, Stm.tokens.texto)
            } else {
                ImporteSuelto(Money.escrito(cartera.value), StmType.cifraGrande, Stm.tokens.texto, rueda = true)
            }
        }
        // Con varias monedas no hay total: ni ganancia ni línea, que las sumarían sin convertir.
        if (cartera.mixedCurrencies) return@Column
        cartera.gainFraction?.let { Cambio(cartera.gain, stringResource(R.string.cartera_desde_el_inicio, porcentaje(it))) }
        val puntos = remember(inv.holdings, inv.prices, inv.trades, rango, inv.today()) { inv.evolution(rangos[rango]).map { it.value } }
        if (puntos.size > 1) GraficoLinea(puntos, deCifraACifra(Money.format(puntos.first()), Money.format(puntos.last())), 90.dp, entrada = recuerdaEntrada("cartera"))
        Periodos(rangos.map { stringResource(it.titulo) }, rango, onRango)
        Etiqueta(stringResource(R.string.cartera_invertido, Money.format(cartera.cost)))
    }
}

/** Qué parte de la cartera hay en cada clase de activo. */
@Composable
private fun Distribucion(partes: List<AllocationSlice>) = StmCard {
    val t = Stm.tokens
    val entrada = recuerdaEntrada("cartera.reparto", partes.size)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.cartera_distribucion), Modifier.semantics { heading() }, style = StmType.cabecera, color = t.texto)
        partes.forEachIndexed { i, parte ->
            Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(parte.assetClass.titulo), Modifier.weight(1f), style = StmType.cuerpo, color = t.texto)
                    Text(stringResource(R.string.comparar_porcentaje, Math.round(parte.fraction * 100).toInt()), style = StmType.cuerpoFuerte, color = t.texto)
                }
                Progress(parte.fraction.toFloat(), entrada = entrada, orden = i)
            }
        }
    }
}
