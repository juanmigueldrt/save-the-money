package com.savethemoney.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.savethemoney.android.R
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ChargeStatus
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementText
import com.savethemoney.android.data.PaymentStatus
import com.savethemoney.android.data.RecurringCharge
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.ui.Action
import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.Nav
import com.savethemoney.android.ui.TextosPago
import com.savethemoney.android.ui.components.AlLadoODebajo
import com.savethemoney.android.ui.components.Boton
import com.savethemoney.android.ui.components.DialogoConfirmar
import com.savethemoney.android.ui.components.Importe
import com.savethemoney.android.ui.components.MerchantLogo
import com.savethemoney.android.ui.components.StmIcon
import com.savethemoney.android.ui.components.TipoBoton
import com.savethemoney.android.ui.components.tap
import com.savethemoney.android.ui.frases
import com.savethemoney.android.ui.iconoCategoria
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.ui.leido
import com.savethemoney.android.ui.movimiento.Vibra
import com.savethemoney.android.ui.movimiento.recuerdaVibracion
import com.savethemoney.android.ui.panel.Hoja
import com.savethemoney.android.ui.pasaAPorPagar
import com.savethemoney.android.ui.rememberAction
import com.savethemoney.android.ui.theme.Stm
import com.savethemoney.android.ui.theme.StmShapes
import com.savethemoney.android.ui.theme.StmType
import com.savethemoney.android.ui.trasGuardar

/** Los textos de un pago ya pagado. Nulo si su pago fijo no está cargado. */
@Composable
internal fun textosPago(charge: RecurringCharge, finance: FinanceModel): TextosPago? {
    val serie = finance.planning.series.firstOrNull { it.id == charge.seriesId } ?: return null
    return TextosPago(serie, charge, LocalResources.current.frases(), finance.today())
}

/**
 * Con qué se pagó el cargo [chargeId] y por qué, y la pregunta para devolverlo a «por pagar» (ORC-490). [onVer] enseña su movimiento;
 * [onPasa] cierra lo que haya abierto al decir que sí, y [onBorrado] sale de donde se viera el movimiento, que se ha ido con él.
 */
@Composable
internal fun BoxScope.CapaPago(
    chargeId: String,
    finance: FinanceModel,
    nav: Nav,
    action: Action,
    onVer: (Movement) -> Unit,
    onDismiss: () -> Unit,
    onPasa: () -> Unit = onDismiss,
    onBorrado: () -> Unit = {},
) {
    val charge = finance.planning.charges.firstOrNull { it.id == chargeId && it.status == ChargeStatus.Confirmed }
    val textos = charge?.let { textosPago(it, finance) }
    if (charge == null || textos == null) {
        // Otro dispositivo lo ha cambiado: ya no hay nada que preguntar.
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val movement = charge.transactionId?.let(finance::movement)
    var pregunta by remember { mutableStateOf(false) }
    val vibra = recuerdaVibracion()
    if (pregunta) {
        DialogoConfirmar(
            textos.pregunta, textos.quePasa(movement, finance.planning.isCovered(charge)), textos.si, { pregunta = false },
            tipo = if (textos.seBorra) TipoBoton.Destructivo else TipoBoton.Primario, apilados = true,
        ) {
            vibra(Vibra.Leve)
            onPasa()
            action.run {
                var hecho = false
                nav.trasGuardar({ hecho = finance.pasaAPorPagar(charge, movement) }) { if (hecho && textos.seBorra) onBorrado() }
            }
        }
    } else {
        HojaPago(charge, movement, textos, finance, libre = !action.busy, onVer, { pregunta = true }, onDismiss)
    }
}

@Composable
private fun BoxScope.HojaPago(
    charge: RecurringCharge,
    movement: Movement?,
    textos: TextosPago,
    finance: FinanceModel,
    libre: Boolean,
    onVer: (Movement) -> Unit,
    onPregunta: () -> Unit,
    onDismiss: () -> Unit,
) {
    val carga = rememberAction()
    val falta = charge.transactionId?.takeIf { movement == null }
    fun trae(id: String) = carga.run {
        finance.traeDePagos(listOf(id))
        // Ya no existe: el cargo que lo tenía también ha cambiado.
        if (finance.movement(id) == null) finance.reloadAll(conCargos = true)
        if (finance.planning.charges.any { it.id == charge.id && it.transactionId == id } && finance.movement(id) == null) throw AppError.Network
    }
    LaunchedEffect(falta) { if (falta != null) trae(falta) }
    Hoja(finance.planning.series.first { it.id == charge.seriesId }.trimmedName, onDismiss, textos.detalle) {
        ConQueSePago(textos)
        when {
            movement != null -> FilaDelMovimiento(movement, textos, finance) { onVer(movement) }
            falta == null -> Unit
            carga.error == null -> {
                val lee = stringResource(R.string.comun_cargando)
                Box(Modifier.fillMaxWidth().height(64.dp).clip(StmShapes.interior).background(Stm.tokens.rellenoFuerte).semantics { contentDescription = lee })
            }
            else -> {
                Text(stringResource(R.string.por_pagar_no_llega), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = StmType.cuerpo, color = Stm.tokens.texto)
                Boton(stringResource(R.string.comun_reintentar), { trae(falta) }, Modifier.fillMaxWidth(), TipoBoton.Secundario)
            }
        }
        if (falta == null) {
            textos.porQue?.let {
                Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StmIcon(Iconos.info, Stm.tokens.texto2, size = 18.dp)
                    Text(it, Modifier.weight(1f), style = StmType.detalle, color = Stm.tokens.texto2)
                }
            }
            Boton(textos.boton, onPregunta, Modifier.fillMaxWidth(), TipoBoton.Secundario, enabled = libre)
        }
    }
}

/** «Pagado» con este movimiento. TalkBack lo lee como una sola frase. */
@Composable
private fun ConQueSePago(textos: TextosPago) {
    val lee = "${textos.estado} ${textos.conQue}"
    val una = Modifier.clearAndSetSemantics { contentDescription = lee }
    val etiqueta = @Composable { Etiqueta(PaymentStatus.Paid, textos.estado) }
    val resto = @Composable { Text(textos.conQue, style = StmType.cuerpoFuerte, color = Stm.tokens.texto) }
    if (letraGrande()) {
        Column(una, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            etiqueta()
            resto()
        }
    } else {
        Row(una, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            etiqueta()
            resto()
        }
    }
}

@Composable
private fun FilaDelMovimiento(m: Movement, textos: TextosPago, finance: FinanceModel, onClick: () -> Unit) {
    val nombre = MovementText.display(m.description)
    val detalle = listOfNotNull(textos.cuando(m), finance.account(m.accountId)?.name)
    Caja((listOf(nombre) + detalle + leido(Money.format(m.amountMinor))).joinToString(", "), stringResource(R.string.por_pagar_ver_el_movimiento), onClick) {
        MerchantLogo(m.description, iconoCategoria(finance.category(m.categoryId)), Stm.tokens.superficie, Stm.tokens.texto, 40.dp)
        AlLadoODebajo(
            Modifier.weight(1f),
            nombre = {
                Column {
                    Text(nombre, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
                    Text(detalle.joinToString(" · "), style = StmType.detalle, color = Stm.tokens.texto2)
                }
            },
            valor = { Importe(m.amountMinor) },
        )
    }
}

/** Una fila en gris que abre algo. TalkBack lee [lee] y dice que al tocarla dos veces se puede [accion]. */
@Composable
private fun Caja(lee: String, accion: String, onClick: () -> Unit, contenido: @Composable RowScope.() -> Unit) = Box(
    Modifier.fillMaxWidth().semantics {
        contentDescription = lee
        this.onClick(label = accion, action = null)
    }.clip(StmShapes.interior).background(Stm.tokens.fondo).tap(onClick = onClick),
) {
    Row(
        Modifier.clearAndSetSemantics {}.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        contenido()
        StmIcon(Iconos.chevronRight, Stm.tokens.texto2, size = 18.dp)
    }
}

/** En la tarjeta del día: con qué se pagó. Mientras no llega su movimiento, una barra gris. */
@Composable
internal fun PagadoCon(charge: RecurringCharge, finance: FinanceModel, onClick: () -> Unit) {
    val textos = textosPago(charge, finance) ?: return
    val movement = charge.transactionId?.let(finance::movement)
    val cual = when {
        charge.transactionId == null -> stringResource(R.string.por_pagar_dia_sin_movimiento)
        else -> movement?.let(textos::movimiento)
    }
    val conQue = textos.pagadoCon.takeIf { charge.transactionId != null }
    Caja(listOfNotNull(conQue, cual).joinToString(" "), verConQue(finance.planning.series.firstOrNull { it.id == charge.seriesId }?.kind == RecurringKind.Income), onClick) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (conQue != null) Text(conQue, style = StmType.detalle, color = Stm.tokens.texto2)
            if (cual != null) {
                Text(cual, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
            } else {
                Box(Modifier.size(140.dp, 16.dp).clip(StmShapes.grafico).background(Stm.tokens.rellenoFuerte))
            }
        }
    }
}

@Composable
internal fun verConQue(ingreso: Boolean) = stringResource(if (ingreso) R.string.por_pagar_ver_con_que_cobro else R.string.por_pagar_ver_con_que)

/** El cargo que paga [m], si paga alguno. */
internal fun FinanceModel.pagoDe(m: Movement): RecurringCharge? = planning.charges.firstOrNull { it.transactionId == m.id && it.status == ChargeStatus.Confirmed }

/** «Es el pago de Comunidad», en el detalle de su movimiento. */
@Composable
internal fun EsElPago(charge: RecurringCharge, finance: FinanceModel, onClick: () -> Unit) {
    val textos = textosPago(charge, finance) ?: return
    Caja("${textos.esElPago}, ${textos.delDia.replaceFirstChar { it.lowercase() }}", verConQue(finance.planning.series.firstOrNull { it.id == charge.seriesId }?.kind == RecurringKind.Income), onClick) {
        Box(Modifier.size(40.dp).clip(StmShapes.completo).background(Stm.tokens.superficie), contentAlignment = Alignment.Center) {
            StmIcon(Iconos.calendarCheck, Stm.tokens.texto, size = 20.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(textos.esElPago, style = StmType.cuerpoFuerte, color = Stm.tokens.texto)
            Text(textos.delDia, style = StmType.detalle, color = Stm.tokens.texto2)
        }
    }
}
