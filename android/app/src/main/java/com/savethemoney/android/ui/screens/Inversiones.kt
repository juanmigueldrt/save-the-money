package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import com.savethemoney.android.R
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.InvestmentText
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Pieza
import com.savethemoney.android.data.Position
import com.savethemoney.android.data.Region
import com.savethemoney.android.data.Trozo
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.InvestmentModel
import com.savethemoney.android.ui.components.Eleccion
import com.savethemoney.android.ui.components.HojaElegir
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.panel.CampoNombre
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.titulo
import java.math.BigDecimal
import kotlin.math.abs

@Composable
internal fun sinCuenta() = stringResource(R.string.inversiones_no_apuntar_en_ninguna_cuenta)

/** Un activo con lo que vale y lo que se ha ganado con él. */
@Composable
internal fun FilaActivo(p: Position, inv: InvestmentModel, onClick: () -> Unit) {
    val h = p.holding
    val tiene = p.quantity.signum() > 0
    val base = if (tiene) stringResource(R.string.cartera_participaciones, InvestmentText.shownQuantity(p.quantity)) else stringResource(h.kind.titulo)
    FilaConIcono(Iconos.trendingUp, h.trimmedName, base, onClick = onClick) {
        Column(horizontalAlignment = if (letraGrande()) Alignment.Start else Alignment.End) {
            CifraFila(dineroEscrito(p.value, h.currency))
            if (tiene && h.currency == Region.CURRENCY) Importe(p.gain, style = StmType.detalleFuerte)
        }
    }
}

/** Un importe en la moneda del activo. */
internal fun dinero(minor: Long, moneda: String): String = dineroEscrito(minor, moneda).texto

/** [dinero] por trozos, para pintarlo suelto. */
internal fun dineroEscrito(minor: Long, moneda: String): ImporteEscrito =
    if (moneda == Region.CURRENCY) Money.escrito(minor) else Money.escrito(minor, symbol = false) + ImporteEscrito(listOf(Trozo(Pieza.Espacio, " "), Trozo(Pieza.Moneda, moneda)))

/** Los puntos de un precio como enteros, para [GraficoLinea]: guardan seis decimales. */
internal fun BigDecimal.enPuntos(): Long = movePointRight(6).toLong()

/** «8,3 %», sin signo: lo dice la cifra de al lado. */
internal fun porcentaje(fraccion: Double): String = InvestmentText.percent(abs(fraccion)).removePrefix("+")

/** Un número con decimales: un precio (con su [moneda] en la etiqueta), unas participaciones o, con [porcentaje], una comisión. */
@Composable
internal fun CampoNumero(etiqueta: String, valor: String, onValueChange: (String) -> Unit, ayuda: String?, moneda: String? = null, porcentaje: Boolean = false, foco: Boolean = false, error: String? = null) {
    val nombre = if (moneda == null) etiqueta else stringResource(R.string.inversiones_en_moneda, etiqueta, if (moneda == "EUR") "€" else moneda)
    CampoNombre(nombre, valor, onValueChange, ayuda, error, foco = foco, numero = !porcentaje, porcentaje = porcentaje)
}

/** Elegir una cuenta o [ninguna] (nulo). */
@Composable
internal fun BoxScope.HojaCuentas(titulo: String, ninguna: String, finance: FinanceModel, elegida: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) = HojaElegir(
    titulo, listOf(Eleccion(ninguna, elegida == null) { onPick(null) }) + finance.activeAccounts.map { a -> Eleccion(a.name, a.id == elegida) { onPick(a.id) } }, onDismiss,
)
