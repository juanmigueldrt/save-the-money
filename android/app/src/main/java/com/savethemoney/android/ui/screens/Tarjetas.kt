package com.savethemoney.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.CardPayment
import com.savethemoney.android.data.CardPaymentMode
import com.savethemoney.android.data.CreditCardSummary
import com.savethemoney.android.data.ImporteEscrito
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.parseDecimal
import com.savethemoney.android.ui.Cifras
import com.savethemoney.android.ui.Fechas
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.components.BotonIcono
import com.savethemoney.android.ui.components.CargandoLista
import com.savethemoney.android.ui.components.EstadoPantalla
import com.savethemoney.android.ui.components.ImporteSuelto
import com.savethemoney.android.ui.components.Progress
import com.savethemoney.android.ui.components.Snackbar
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.movimiento.CifraQueRueda
import com.savethemoney.android.ui.movimiento.Entrada
import com.savethemoney.android.ui.movimiento.Medida
import com.savethemoney.android.ui.movimiento.sitioDelDinero
import com.savethemoney.android.ui.panel.Menu
import com.savethemoney.android.ui.panel.OpcionMenu
import com.savethemoney.android.ui.panel.menuAbierto
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

internal fun fechaLarga(d: LocalDate, resources: android.content.res.Resources) = resources.getString(R.string.comun_dia_de_mes, d.dayOfMonth, Fechas.mes(d))

/** "14" o "21,5", para los campos y los textos. */
internal fun tasa(valor: Double) = BigDecimal(valor).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')

internal fun leerTasa(texto: String) = parseDecimal(texto, maxFractionDigits = 2)?.toDouble()

/** Un tipo de interés escrito, o nulo si no lo es o pasa de lo que se admite. */
internal fun leerInteres(texto: String) = leerTasa(texto)?.takeIf { it in 0.0..60.0 }

/** Los intereses ya van dentro de las cuotas: se dicen aparte para que no se sumen dos veces. */
internal fun desglose(p: CardPayment, modo: CardPaymentMode, resources: android.content.res.Resources): String {
    val partes = buildList {
        if (p.purchases > 0) add(resources.getString(if (modo.isRevolving) R.string.tarjetas_desglose_cuota else R.string.tarjetas_desglose_compras, Money.format(p.purchases)))
        if (p.installments > 0) add(resources.getString(R.string.tarjetas_aplazados, Money.format(p.installments)))
    }
    if (partes.isEmpty()) return resources.getString(R.string.tarjetas_sin_cargos)
    val texto = partes.joinToString(" · ")
    return if (p.interest > 0) resources.getString(R.string.tarjetas_incluye_de_intereses, texto, Money.format(p.interest)) else texto
}

/** Dónde cambia de color la barra de uso: en el aviso o, sin él, al llenarse. */
internal val CreditCardSummary.limiteDeAviso: Float get() = (terms.alertPercent ?: 100) / 100f

internal fun Double.barra() = toFloat().coerceIn(0f, 1f)

/** Las condiciones no han llegado: cargando o, si ya no carga nada, el aviso y «Reintentar». Sin ellas no se sabe qué falta por poner. */
@Composable
internal fun TarjetasSinCargar(finance: FinanceModel) {
    val action = rememberAction()
    if (action.busy || finance.isLoading) return CargandoLista()
    EstadoPantalla(
        Iconos.circleAlert, stringResource(R.string.tarjetas_no_llegan), stringResource(R.string.prestado_revisa_la_conexion), stringResource(R.string.comun_reintentar), Iconos.rotateCw, error = true,
    ) { action.run { finance.load() } }
}

/** Cuánto del límite se ha usado: la barra (roja al llegar al aviso), lo usado y lo que queda. */
@Composable
internal fun Uso(s: CreditCardSummary, medida: Medida, entrada: Entrada, orden: Int = 0) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val t = Stm.tokens
    Progress(s.usedFraction.barra(), color = if (s.isOverAlert) t.error else t.acento, entrada = entrada, orden = orden, limite = s.limiteDeAviso, medida = medida)
    DosLados(
        { CifraQueRueda(stringResource(R.string.tarjetas_usado, Money.format(s.used)), StmType.detalleFuerte, t.texto, it) },
        { CifraQueRueda(stringResource(R.string.tarjetas_del_limite, (s.usedFraction * 100).toInt()), StmType.detalle, t.texto2) },
    )
    DosLados(
        { Text(stringResource(R.string.tarjetas_disponible), it, style = StmType.detalle, color = t.texto2) },
        {
            ImporteSuelto(
                ImporteEscrito.conPlantilla(stringResource(R.string.tarjetas_de), Money.escrito(s.available), Money.escrito(s.terms.creditLimit)),
                StmType.detalleFuerte, t.texto, Modifier.sitioDelDinero(Cifras.disponible(s.terms.accountId)), rueda = true,
            )
        },
    )
}

/** Dos textos a los lados o, con la letra grande, uno debajo del otro. */
@Composable
private fun DosLados(uno: @Composable (Modifier) -> Unit, otro: @Composable () -> Unit) {
    val base = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
    if (letraGrande()) {
        Column(base) {
            uno(Modifier)
            otro()
        }
    } else {
        Row(base, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            uno(Modifier.weight(1f))
            otro()
        }
    }
}

/** Un aviso que no tapa la pantalla. TalkBack lo lee al salir. */
@Composable
internal fun AvisoAbajo(texto: String, accion: String? = null, onAccion: (() -> Unit)? = null) =
    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Snackbar(texto, accion, onAction = onAccion) }

/** «Más opciones» de una tarjeta: archivarla o borrarla. */
@Composable
internal fun MenuTarjeta(enabled: Boolean, onArchivar: () -> Unit, onBorrar: () -> Unit) = Box {
    var menu by remember { mutableStateOf(false) }
    val boton = remember { FocusRequester() }
    BotonIcono(Iconos.ellipsis, stringResource(R.string.comun_mas_opciones), { menu = true }, Modifier.menuAbierto(menu, boton), TipoBoton.Tarjeta, enabled)
    Menu(menu, { menu = false }, boton) {
        OpcionMenu(Iconos.eyeOff, stringResource(R.string.tarjetas_archivar_tarjeta)) {
            menu = false
            onArchivar()
        }
        OpcionMenu(Iconos.trash2, stringResource(R.string.tarjetas_borrar_tarjeta_y_movimientos), color = Stm.tokens.error) {
            menu = false
            onBorrar()
        }
    }
}
