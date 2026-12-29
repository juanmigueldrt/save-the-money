package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.BudgetPeriod
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Rio
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.AlLadoODebajo
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.Destino
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.FilaDato
import com.savethemoney.android.ui.components.Grupo
import com.savethemoney.android.ui.components.IconBtn
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.LargeTitle
import com.savethemoney.android.ui.components.LeadIcon
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.Tab
import com.savethemoney.android.ui.components.TopBar
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.frases
import com.savethemoney.android.ui.graficos.FrasesGraficos
import com.savethemoney.android.ui.graficos.GraficoRio
import com.savethemoney.android.ui.iconoCategoria
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.icons.StmIcons
import com.savethemoney.android.ui.movimiento.seFunde
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import java.time.LocalDate
import java.time.YearMonth

/**
 * 16 Flujo de caja: periodo, el río de lo que entra a lo que sale (GRAFICOS.md, «Río») y, debajo, los mismos datos en filas:
 * lo que entra, lo que sale por categoría y lo que te queda.
 */
@Composable
fun Pantalla16(nav: Nav) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val budgets = finance.budgets
    val action = rememberAction()
    var period by remember { mutableIntStateOf(0) }
    var eligiendo by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { budgets.load() }
    val months = listOf(1, 3, 12)[period]
    val rango = budgets.range(months)
    val titulo = if (months == 1) budgets.period.title else BudgetPeriod(rango.start, rango.endInclusive).title
    StmScreen(
        topBar = {
            TopBar(null, onNav = nav::back) {
                IconBtn(StmIcons.calendarMonth, { eligiendo = true }, contentDescription = stringResource(R.string.analisis_elegir_periodo))
            }
            LargeTitle(stringResource(R.string.flujo_flujo_de_caja), titulo)
        },
        destino = Destino(Tab.Mas, nav),
        snackbar = budgets.error?.takeIf { budgets.isLoaded }?.let { e -> { Snackbar(e) } },
        overlay = if (eligiendo) {
            { SelectorPeriodos(budgets, { eligiendo = false }) }
        } else null,
    ) {
        SelectorPeriodo(budgets)
        Spacer(Modifier.height(16.dp))
        Segmented(listOf(stringResource(R.string.flujo_mes), stringResource(R.string.flujo_trimestre), stringResource(R.string.flujo_ano)), period, { period = it }, Modifier, hug = true)
        Spacer(Modifier.height(16.dp))
        val periodo = nombreDelPeriodo(rango, months)
        when {
            budgets.isLoaded -> {
                val rio = Rio.de(budgets.report(finance.categories, months))
                if (rio.vacio) {
                    EstadoPantalla(
                        Iconos.banknote, stringResource(R.string.flujo_nada_en, periodo), stringResource(R.string.flujo_apunta_un_ingreso),
                        stringResource(R.string.flujo_anadir_movimiento), Iconos.plus,
                    ) { nav.go(Route.FormMovimiento()) }
                } else {
                    Column(Modifier.seFunde(period), verticalArrangement = Arrangement.spacedBy(12.dp)) { Contenido(rio, periodo, finance, nav) }
                }
            }
            budgets.error != null -> EstadoPantalla(
                Iconos.circleAlert, stringResource(R.string.flujo_no_llega), stringResource(R.string.prestado_revisa_la_conexion),
                stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
            ) { action.run { budgets.load() } }
            else -> CargandoLista()
        }
    }
}

/** «diciembre» si el periodo es un mes natural; si no, «este periodo». */
@Composable
private fun nombreDelPeriodo(rango: ClosedRange<LocalDate>, months: Int): String {
    val mes = YearMonth.from(rango.start)
    val natural = months == 1 && rango.start.dayOfMonth == 1 && rango.endInclusive == mes.atEndOfMonth()
    return if (natural) Fechas.mes(rango.start) else stringResource(R.string.flujo_este_periodo)
}

@Composable
private fun Contenido(rio: Rio, periodo: String, finance: FinanceModel, nav: Nav) {
    val t = Stm.tokens
    val resources = LocalResources.current
    val frase = FrasesGraficos(resources.frases(), Money.display).rio(rio, periodo)
    StmCard(color = t.contraste) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Text(stringResource(R.string.flujo_ha_entrado), style = StmType.detalle, color = t.sobreContraste2)
            ImporteSuelto(Money.escrito(rio.entrado), StmType.cifraGrande, t.sobreContraste, rueda = true, clave = "flujo:entrado")
            val faltan = Money.escrito(rio.teFaltan).texto
            Text(
                if (rio.teFaltan > 0) stringResource(R.string.flujo_faltan_es_el_hueco, faltan) else stringResource(R.string.flujo_cuanto_mas_ancho),
                style = StmType.detalle, color = t.sobreContraste2,
            )
        }
        Spacer(Modifier.height(8.dp))
        GraficoRio(rio, frase)
    }
    if (rio.teFaltan > 0) TeQueda(rio)
    if (rio.entradas.isNotEmpty()) {
        Grupo(
            stringResource(R.string.flujo_entra),
            *rio.entradas.map { e ->
                @Composable { FilaDato(e.nombre, if (e.devuelto) stringResource(R.string.flujo_dinero_devuelto) else null) { Importe(e.importe) } }
            }.toTypedArray(),
        )
    }
    if (rio.gastos.isNotEmpty()) {
        Grupo(
            stringResource(R.string.flujo_sale),
            *rio.gastos.map { gasto -> @Composable { FilaGasto(gasto, rio.porcentaje(gasto.importe), finance) { nav.go(Route.Movimientos) } } }.toTypedArray(),
        )
    }
    if (rio.teFaltan == 0L) TeQueda(rio)
    Text(stringResource(R.string.flujo_no_cuentan), Modifier.padding(horizontal = 4.dp), style = StmType.detalle, color = t.texto2)
}

/** Una categoría de «Sale»: su icono, su parte del gasto y su importe. Abre los movimientos. */
@Composable
private fun FilaGasto(gasto: Rio.Gasto, porcentaje: Int, finance: FinanceModel, onClick: () -> Unit) {
    val t = Stm.tokens
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).tap(StmShapes.interior, onClick = onClick).semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        LeadIcon(iconoCategoria(gasto.categoriaId?.let(finance::category)), t.relleno, t.texto, 36.dp)
        AlLadoODebajo(
            Modifier.weight(1f),
            nombre = {
                Column {
                    Text(gasto.nombre, style = StmType.cuerpo, color = t.texto)
                    Text(
                        stringResource(if (gasto.devuelto) R.string.flujo_ingreso_devuelto_del_gasto else R.string.flujo_del_gasto, porcentaje),
                        style = StmType.detalle, color = t.texto2,
                    )
                }
            },
            valor = { Importe(-gasto.importe) },
        )
        StmIcon(Iconos.chevronRight, t.texto2, size = 18.dp)
    }
}

/** Lo que entra menos lo que sale; si sale más, lo que falta, en rojo. */
@Composable
private fun TeQueda(rio: Rio) {
    val t = Stm.tokens
    val falta = rio.teFaltan > 0
    StmCard {
        Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AlLadoODebajo(
                Modifier.fillMaxWidth(),
                nombre = { Text(stringResource(if (falta) R.string.flujo_te_faltan else R.string.flujo_te_queda), style = StmType.cuerpoFuerte, color = t.texto) },
                valor = { ImporteSuelto(Money.escrito(if (falta) rio.teFaltan else rio.teQueda), StmType.cifra, if (falta) t.error else t.texto) },
            )
            Text(stringResource(if (falta) R.string.flujo_ha_salido_mas else R.string.flujo_lo_que_entra_menos), style = StmType.detalle, color = t.texto2)
        }
    }
}
