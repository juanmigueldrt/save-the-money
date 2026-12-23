package com.savethemoney.android.ui.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.WidgetKind
import com.savethemoney.android.data.WidgetSize
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.Route
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.LeadIcon
import com.savethemoney.android.ui.iconoCuenta
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType

/** Qué hace falta para pintar una tarjeta. */
class Entorno(val finance: FinanceModel, val nav: Nav, val cargandoPanel: Boolean, val reintentar: () -> Unit)

/** El contenido de cada tarjeta, según su tamaño. Una nueva se añade aquí, en [WidgetKind] y en `Catalogo.kt`. */
@Composable
fun ColumnScope.ContenidoTarjeta(kind: WidgetKind, marco: Marco, entorno: Entorno) {
    if (entorno.cargandoPanel) {
        Esqueleto(marco)
        return
    }
    when (kind) {
        WidgetKind.TotalBalance -> when (val estado = datosSaldo(entorno.finance)) {
            EstadoTarjeta.Cargando -> Esqueleto(marco)
            EstadoTarjeta.Error -> ErrorDeCarga(marco, stringResource(R.string.panel_no_llega_tu_saldo), entorno.reintentar)
            EstadoTarjeta.Vacia -> Mensaje(
                marco, stringResource(R.string.panel_sin_cuentas), stringResource(R.string.panel_anade_una_y_veras_tu_saldo),
                stringResource(R.string.patrimonio_anadir_cuenta), error = false,
            ) { entorno.nav.go(Route.FormCuenta()) }
            is EstadoTarjeta.Lista -> Saldo(estado.datos, marco, Fechas.mes(entorno.finance.today()))
        }
        // Faltan sus dibujos en el maestro (ORC-426): los datos ya están en Datos.kt.
        WidgetKind.Budget, WidgetKind.Cards -> Unit
    }
}

@Composable
private fun ColumnScope.ErrorDeCarga(marco: Marco, frase: String, reintentar: () -> Unit) =
    Mensaje(marco, frase, stringResource(R.string.panel_revisa_la_conexion), stringResource(R.string.comun_reintentar), error = true, onClick = reintentar)

@Composable
private fun ColumnScope.Saldo(datos: DatosSaldo, marco: Marco, mes: String) {
    val color = marco.tono.texto
    if (marco.grande) {
        Cifra(Money.format(datos.total), StmType.encabezado, color)
        Movido(stringResource(R.string.panel_ingresos_de, mes), datos.income)
        Movido(stringResource(R.string.panel_gastos_hasta_hoy), -datos.spent)
        return
    }
    Cifra(Money.format(datos.total), if (marco.corta) StmType.cifra else StmType.cifraGrande, color)
    if (marco.corta) {
        Relleno()
        // En 1x1 no caben los rótulos: el signo y la flecha dicen cuál es cuál.
        Importe(datos.income, style = StmType.detalleFuerte)
        Importe(-datos.spent, style = StmType.detalleFuerte)
        return
    }
    if (marco.size == WidgetSize.Wide) Relleno() else Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Movido(stringResource(R.string.panel_ingresos_de, mes), datos.income, Modifier.weight(1f))
        Movido(stringResource(R.string.panel_gastos_hasta_hoy), -datos.spent, Modifier.weight(1f))
    }
    if (marco.size != WidgetSize.Large) return
    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(Stm.tokens.borde))
    // Con la letra algo más grande cabe una cuenta menos.
    datos.accounts.take(if (LocalDensity.current.fontScale > 1.1f) 2 else 3).forEach { (cuenta, saldo) ->
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            LeadIcon(iconoCuenta(cuenta.kind), Stm.tokens.relleno, Stm.tokens.texto, size = 36.dp)
            Text(cuenta.name, Modifier.weight(1f), style = StmType.cuerpo, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Money.format(saldo), style = StmType.cuerpoFuerte, color = color, maxLines = 1)
        }
    }
    Relleno()
    Row(
        Modifier.fillMaxWidth().clip(StmShapes.interior).background(Stm.tokens.relleno).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.panel_te_queda_de_este_mes), Modifier.weight(1f), style = StmType.detalle, color = Stm.tokens.texto2)
        Importe(datos.left)
    }
}

/** Un rótulo con lo que ha entrado o salido debajo. */
@Composable
private fun Movido(rotulo: String, importe: Long, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(rotulo, style = StmType.micro, color = Stm.tokens.texto2)
    Importe(importe)
}
