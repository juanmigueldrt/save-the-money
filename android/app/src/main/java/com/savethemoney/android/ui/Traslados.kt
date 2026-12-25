package com.savethemoney.android.ui

import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.CircleKind
import com.savethemoney.android.data.CircleProgress
import com.savethemoney.android.data.InvestmentTrade
import com.savethemoney.android.data.Loan
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.Region
import com.savethemoney.android.data.ReportPeriod
import com.savethemoney.android.data.TradeSide
import com.savethemoney.android.ui.movimiento.Dinero
import com.savethemoney.android.ui.movimiento.LO_ESCRITO
import com.savethemoney.android.ui.movimiento.Lado
import com.savethemoney.android.ui.movimiento.Parada
import com.savethemoney.android.ui.movimiento.Ruta
import com.savethemoney.android.ui.movimiento.Traslado
import com.savethemoney.android.ui.movimiento.Vibra
import kotlin.math.abs

/** Las cifras de las que sale o a las que llega dinero. Cada una es un `sitioDelDinero` de su pantalla. */
object Cifras {
    const val PANEL_SALDO = "panel.saldo"
    const val PANEL_INGRESOS = "panel.ingresos"
    const val PANEL_GASTOS = "panel.gastos"
    const val PAGOS_POR_PAGAR = "pagos.porpagar"
    const val PAGOS_PAGADO = "pagos.pagado"

    /** El saldo en grande, en la pantalla de la cuenta. */
    fun cuenta(id: String) = "cuenta:$id"

    /** El saldo en su fila de Patrimonio. */
    fun fila(id: String) = "saldo:$id"
    fun movimiento(id: String) = "movimiento:$id"

    /** Lo que lleva una meta: en su pantalla y en su tarjeta de Ahorro. */
    fun meta(id: String) = "meta:$id"
    fun tarjetaDeMeta(id: String) = "metas:$id"
    fun parte(junta: String) = "junta:$junta"
    fun tarjetaDeJunta(id: String) = "juntas:$id"
    fun turno(junta: String, n: Int) = "turno:$junta:$n"
    fun aporteDelTurno(junta: String) = "aporte:$junta"
    fun cobro(junta: String) = "cobro:$junta"
    fun prestamo(id: String) = "prestamo:$id"
    fun prestado(loan: Loan) = "prestado:${loan.direction}"
    fun pagaTarjeta(tarjeta: String) = "tarjeta.paga:$tarjeta"
    fun disponible(tarjeta: String) = "tarjeta.disponible:$tarjeta"
    fun operacion(id: String) = "operacion:$id"
    fun valor(activo: String) = "valor:$activo"
}

/** D1: de la cuenta que paga a la que recibe. */
internal fun trasladoEntreCuentas(importe: Long, desde: String, hacia: String) =
    Traslado(importe, Ruta(Parada(Cifras.fila(desde)), Parada(Cifras.fila(hacia))), neutro = true)

/** D2, D3 y D4: del saldo a la fila del gasto, o de la fila del ingreso al saldo. [enElPanel], si también cambia sus cifras. */
internal fun trasladoDeMovimiento(importe: Long, cuenta: String, id: String, enElPanel: Boolean): Traslado {
    val saldo = Parada(Cifras.cuenta(cuenta), Lado.AlLado)
    val total = Parada(Cifras.PANEL_SALDO, Lado.AlLado)
    val rutas = if (importe < 0) {
        listOf(Ruta(saldo, Parada(Cifras.movimiento(id), hueco = true)), Ruta(total, Parada(Cifras.PANEL_GASTOS, Lado.Izquierda)))
    } else {
        listOf(Ruta(Parada(Cifras.movimiento(id)), saldo), Ruta(Parada(Cifras.PANEL_INGRESOS, Lado.Izquierda), total))
    }
    return Traslado(importe, if (enElPanel) rutas else rutas.take(1))
}

/** Solo si cambia a la vez el saldo total y lo gastado o ingresado este mes: si no, el viaje diría algo que no ha pasado. */
internal fun FinanceModel.traslado(draft: MovementDraft): Traslado {
    val cuenta = account(draft.accountId)
    val mes = ReportPeriod.ThisMonth.range(today(), household.monthStartDay)
    val enElPanel = cuenta != null && cuenta.kind != AccountKind.CreditCard && countedAccounts.any { it.first.id == cuenta.id } &&
        !draft.excluded && draft.bookedOn in mes && category(draft.categoryId)?.kind != CategoryKind.Transfer
    return trasladoDeMovimiento(draft.amountMinor, draft.accountId, draft.id, enElPanel)
}

/** D5: de lo escrito a la meta. No sale de ninguna cuenta, así que al deshacer tampoco vuelve a ninguna. */
internal fun trasladoAMeta(importe: Long, meta: String) = deLoEscrito(importe, Cifras.meta(meta), Cifras.tarjetaDeMeta(meta))

/** D6 y D7: de lo escrito a la parte propia o, por turnos, a quien cobra. Nulo si han pasado todos o aún no ha empezado. */
internal fun trasladoAJunta(importe: Long, p: CircleProgress): Traslado? {
    val junta = p.circle.id
    if (p.circle.kind == CircleKind.Pot) return deLoEscrito(importe, Cifras.parte(junta), Cifras.tarjetaDeJunta(junta))
    if (p.collector == null) return null
    return Traslado(
        importe, Ruta(Parada(LO_ESCRITO, Lado.Izquierda), Parada(Cifras.turno(junta, p.currentTurn), Lado.Centro), vuelta = Parada(Cifras.aporteDelTurno(junta))), neutro = true,
    )
}

private fun deLoEscrito(importe: Long, vararg cifras: String) = Traslado(
    importe, cifras.map { Ruta(Parada(LO_ESCRITO, Lado.Izquierda), Parada(it, Lado.AlLado), vuelta = Parada(it, Lado.AlLado, debajo = true)) }, neutro = true,
)

/** D8: lo que se cobra va al turno propio. */
internal fun trasladoDeCobro(p: CircleProgress) =
    Traslado(p.payout, Ruta(Parada(Cifras.cobro(p.circle.id), Lado.AlLado), Parada(Cifras.turno(p.circle.id, p.myTurn), Lado.Centro)))

/** D9: de la fila de esa persona al total. */
internal fun trasladoDePrestamo(loan: Loan) = Traslado(loan.signedAmount, Ruta(Parada(Cifras.prestamo(loan.id)), Parada(Cifras.prestado(loan), Lado.AlLado)))

/** D11: de la cuenta a lo que queda disponible en la tarjeta. */
internal fun trasladoDePago(importe: Long, tarjeta: String) =
    Traslado(importe, Ruta(Parada(Cifras.pagaTarjeta(tarjeta)), Parada(Cifras.disponible(tarjeta))), neutro = true)

/** D12: de «Por pagar» a «Pagado». */
internal fun trasladoDeRecibo(importe: Long) =
    Traslado(importe, Ruta(Parada(Cifras.PAGOS_POR_PAGAR, Lado.Izquierda), Parada(Cifras.PAGOS_PAGADO, Lado.Izquierda)), cifras = false)

/** D13: la compra sube de su fila a «Valor» y la venta baja de «Valor» a la suya. Nulo en otra moneda: la ficha va en euros. */
internal fun trasladoDeOperacion(op: InvestmentTrade, moneda: String): Traslado? {
    if (moneda != Region.CURRENCY) return null
    val valor = Parada(Cifras.valor(op.holdingId))
    val fila = Parada(Cifras.operacion(op.id), hueco = op.side == TradeSide.Sell)
    return Traslado(abs(op.cashImpact), if (op.side == TradeSide.Buy) Ruta(fila, valor) else Ruta(valor, fila), neutro = true)
}

/**
 * Lo último de un formulario que mueve dinero: deja ver el ✓, vuelve atrás y suelta la ficha. Con «Deshacer», [traslado] irá al revés.
 * Con [todo], las filas y los botones esperan a que llegue.
 */
suspend fun Action.cierraConDinero(nav: Nav, finance: FinanceModel, dinero: Dinero?, traslado: Traslado?, todo: Boolean = false) {
    finance.deshacer.traslado = traslado
    cierra(nav) {
        if (traslado != null) dinero?.suelta(traslado, todo)
        nav.back()
    }
}

/** Un solo toque que guarda: vibra al acabar, bien o mal. */
suspend fun conVibracion(vibra: (Vibra) -> Unit, guarda: suspend () -> Unit) {
    try {
        guarda()
    } catch (e: AppError) {
        vibra(Vibra.Error)
        throw e
    }
    vibra(Vibra.Exito)
}
