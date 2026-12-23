package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.NetWorthProjection
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.LocalSession
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Divider
import com.savethemoney.android.ui.components.IconBtn
import com.savethemoney.android.ui.components.LeadIcon
import com.savethemoney.android.ui.components.LineChart
import com.savethemoney.android.ui.components.ListCard
import com.savethemoney.android.ui.components.ListHeader
import com.savethemoney.android.ui.components.ListItem
import com.savethemoney.android.ui.components.Pill
import com.savethemoney.android.ui.components.Segmented
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.StmCard
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.StmScreen
import com.savethemoney.android.ui.components.TopBar
import com.savethemoney.android.ui.icons.StmIcons
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType

/** 17 Patrimonio neto: cifra, variación, evolución por periodo y lista de activos y deudas. */
@Composable
fun Pantalla17(nav: Nav) {
    val session = LocalSession.current
    val finance = session.finance ?: return
    val tracking = finance.tracking
    val c = Stm.colors
    var range by remember { mutableIntStateOf(1) }
    LaunchedEffect(finance.recent) { tracking.loadMovements() }
    val inversion = finance.investments
    // Nulo hasta que llegan los activos: sin ellos la cifra sería otra.
    val hoy = finance.netWorth
    val meses = listOf(2, 7, 13, tracking.monthsWithData)[range]
    // Rehacer el patrimonio recorre todos los movimientos: sólo cuando cambian sus datos, no en cada recomposición.
    val dia = tracking.today()
    val datos = listOf(tracking.amounts, finance.accounts, inversion.holdings, inversion.trades, inversion.prices, hoy == null, dia)
    val historia = remember(datos, meses) { if (hoy == null) emptyList() else tracking.history(finance.accounts, meses, inversion) }
    val cambio = (historia.lastOrNull()?.net ?: 0) - (historia.firstOrNull()?.net ?: 0)
    val tramo = listOf(R.string.patrimonio_cambio_en_1_mes, R.string.patrimonio_cambio_en_6_meses, R.string.patrimonio_cambio_en_1_ano, R.string.patrimonio_cambio_desde_el_principio)[range]
    val tarjetas = finance.activeAccounts.filter { it.kind == AccountKind.CreditCard && it.includeInNetWorth }.sumOf { minOf(0, finance.balance(it)) }
    val otrasDeudas = -(hoy?.liabilities ?: 0) - tarjetas
    StmScreen(
        topBar = {
            TopBar(stringResource(R.string.patrimonio_patrimonio_neto), onNav = nav::back) {
                IconBtn(StmIcons.add, {
                    nav.go(Route.FormCuenta())
                }, contentDescription = stringResource(R.string.patrimonio_anadir_cuenta))
            }
        },
        snackbar = (tracking.error ?: inversion.error.takeIf { hoy == null })?.let { e -> { Snackbar(e) } },
    ) {
        Spacer(Modifier.height(8.dp))
        Text(hoy?.let { euros(it.net) } ?: "—", style = StmType.displayMedium, color = if ((hoy?.net ?: 0) < 0) c.error else c.onSurface)
        if (hoy != null) {
            Spacer(Modifier.height(4.dp))
            Pill(stringResource(tramo, euros(cambio, signed = true)), positive = cambio >= 0, icon = if (cambio >= 0) StmIcons.arrowUpward else null)
        }
        Spacer(Modifier.height(20.dp))
        Segmented(listOf(stringResource(R.string.patrimonio_1m), stringResource(R.string.patrimonio_6m), stringResource(R.string.patrimonio_1a), stringResource(R.string.patrimonio_todo)), range, { range = it }, Modifier, hug = true)
        Spacer(Modifier.height(16.dp))
        StmCard {
            LineChart(normalizar(historia.map { it.net }), plotHeight = 160.dp)
        }
        val prevision = remember(datos) {
            if (hoy == null || finance.accounts.isEmpty()) null else NetWorthProjection.of(tracking.history(finance.accounts, 7, inversion))
        }
        if (prevision != null) {
            Spacer(Modifier.height(16.dp))
            StmCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.patrimonio_a_final_de_ano), Modifier.weight(1f), style = StmType.titleMedium, color = c.onSurface)
                    Text(euros(prevision.endOfYear), style = StmType.labelLarge, color = if (prevision.endOfYear < 0) c.error else c.onSurface)
                }
                Spacer(Modifier.height(8.dp))
                LineChart(normalizar(prevision.points.map { it.second }), plotHeight = 80.dp, dashed = true)
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    prevision.points.forEach { (mes, _) -> Text(Fechas.mes(mes.atDay(1)).take(3), style = StmType.labelSmall, color = c.onSurfaceVariant) }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.patrimonio_si_sigue_como_los_ultimos_meses, euros(prevision.monthlyChange, signed = true)),
                    style = StmType.bodySmall, color = c.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        ListCard {
            ListHeader(stringResource(R.string.patrimonio_activos))
            ListItem(
                stringResource(R.string.patrimonio_cuentas), leading = { LeadIcon(StmIcons.accountBalance) },
                trailingText = hoy?.let { euros(it.inAccounts) } ?: "—", onClick = { nav.go(Route.Movimientos) },
            )
            Divider()
            ListItem(
                stringResource(R.string.patrimonio_inversiones), leading = { LeadIcon(StmIcons.candlestickChart, c.tertiaryContainer, c.onTertiaryContainer) },
                trailingText = hoy?.let { euros(it.investments) } ?: "—", onClick = { nav.go(Route.Cartera) },
            )
            ListHeader(stringResource(R.string.patrimonio_deudas))
            ListItem(
                stringResource(R.string.tarjetas_tarjetas), leading = { LeadIcon(StmIcons.creditCard, c.errorContainer, c.onErrorContainer) },
                trailingText = euros(tarjetas), onClick = { nav.go(Route.Tarjetas) },
            )
            if (hoy != null && otrasDeudas != 0L) {
                Divider()
                ListItem(stringResource(R.string.patrimonio_otras_deudas), leading = { LeadIcon(StmIcons.description, c.errorContainer, c.onErrorContainer) }, trailingText = euros(otrasDeudas))
            }
        }
        Spacer(Modifier.height(16.dp))
        CuentasSection(finance, nav)
        // El diseño no dibuja cómo se llega a estas dos; en iOS están en el mismo apartado.
        Spacer(Modifier.height(16.dp))
        ListCard {
            ListItem(stringResource(R.string.informes_informes), leading = { LeadIcon(StmIcons.description) }, trailing = { StmIcon(StmIcons.chevronRight, c.onSurfaceVariant) }, onClick = { nav.go(Route.Informes) })
            Divider()
            ListItem(stringResource(R.string.score_score_crediticio), leading = { LeadIcon(StmIcons.creditScore) }, trailing = { StmIcon(StmIcons.chevronRight, c.onSurfaceVariant) }, onClick = { nav.go(Route.Score) })
        }
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.patrimonio_se_calcula_con_el_saldo_inicial),
            style = StmType.bodySmall, color = c.onSurfaceVariant,
        )
    }
}
