package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Money
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Divider
import com.savethemoney.android.ui.components.LeadIcon
import com.savethemoney.android.ui.components.ListCard
import com.savethemoney.android.ui.components.ListItem
import com.savethemoney.android.ui.components.SectionHeader
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.iconoCuenta
import com.savethemoney.android.ui.icons.StmIcons
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.titulo

/** Cada cuenta con su saldo y, plegadas, las archivadas. Estaba en Inicio; desde el panel nuevo vive en Patrimonio. */
@Composable
internal fun CuentasSection(finance: FinanceModel, nav: Nav) {
    val c = Stm.colors
    val cuentas = finance.activeAccounts
    SectionHeader(stringResource(R.string.inicio_cuentas), stringResource(R.string.comun_anadir)) { nav.go(Route.FormCuenta()) }
    if (cuentas.isEmpty()) {
        Vacio(stringResource(R.string.inicio_anade_tu_primera_cuenta_para))
    } else {
        ListCard {
            // La misma cifra que la tarjeta «Saldo total» del panel, que abre esta pantalla.
            ListItem(stringResource(R.string.patrimonio_en_tus_cuentas), trailingText = finance.totalBalance?.let { Money.format(it) } ?: "—")
            cuentas.forEach { cuenta ->
                Divider()
                ListItem(
                    cuenta.name,
                    if (cuenta.isShared) stringResource(R.string.comun_tipo_cuenta_compartida, stringResource(cuenta.kind.titulo)) else stringResource(cuenta.kind.titulo),
                    trailingText = Money.format(finance.balance(cuenta)),
                    leading = { LeadIcon(iconoCuenta(cuenta.kind)) },
                    onClick = {
                        nav.go(Route.Cuenta(cuenta.id))
                    },
                )
            }
        }
    }
    val archivadas = finance.archivedAccounts
    if (archivadas.isNotEmpty()) {
        var abiertas by remember { mutableStateOf(false) }
        Spacer(Modifier.height(16.dp))
        ListCard {
            ListItem(
                stringResource(R.string.inicio_archivadas, archivadas.size), if (abiertas) null else stringResource(R.string.inicio_abrelas_para_verlas_o),
                trailing = { StmIcon(if (abiertas) StmIcons.arrowDropDown else StmIcons.chevronRight, c.onSurfaceVariant) },
                onClick = { abiertas = !abiertas },
            )
            if (abiertas) {
                archivadas.forEach { cuenta ->
                    Divider()
                    ListItem(
                        cuenta.name, stringResource(R.string.inicio_archivada, stringResource(cuenta.kind.titulo)),
                        trailingText = Money.format(finance.balance(cuenta)),
                        trailingColor = c.onSurfaceVariant,
                        leading = { LeadIcon(iconoCuenta(cuenta.kind)) },
                        onClick = {
                            nav.go(Route.Cuenta(cuenta.id))
                        },
                    )
                }
            }
        }
    }
}
