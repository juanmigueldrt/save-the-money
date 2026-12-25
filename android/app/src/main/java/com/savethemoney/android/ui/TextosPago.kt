package com.savethemoney.android.ui

import com.savethemoney.android.R
import com.savethemoney.android.data.Money
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementOrigin
import com.savethemoney.android.data.MovementText
import com.savethemoney.android.data.RecurringCharge
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import java.text.Normalizer
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

/** Lo que se dice de un pago ya pagado: con qué movimiento, por qué y qué pasa si no lo está (ORC-490). Un ingreso habla de cobros. */
class TextosPago(private val series: RecurringSeries, private val charge: RecurringCharge, private val frases: TextosComparar.Frases, private val hoy: LocalDate) {
    private val ingreso = series.kind == RecurringKind.Income
    private val nombre = series.trimmedName

    /** El movimiento lo apuntó la app: se borra al decir que no está pagado. */
    val seBorra = charge.transactionId != null && charge.movementOrigin == MovementOrigin.Created
    private val sinMovimiento = charge.transactionId == null

    private fun texto(gasto: Int, cobro: Int, vararg datos: Any) = frases.texto(if (ingreso) cobro else gasto, *datos)
    private fun euros(minor: Long) = Money.format(abs(minor))

    /** «Pagado», la etiqueta. */
    val estado: String = texto(R.string.pagos_pagado, R.string.por_pagar_cobrado)

    /** El día y, si hace falta, con qué se pagó. Sin [movement] cargado, solo el [dia]. */
    fun fila(dia: String, movement: Movement?): String = when {
        sinMovimiento -> frases.texto(R.string.por_pagar_fila_sin_movimiento, dia)
        movement == null || mismoNombre(movement) -> dia
        else -> frases.texto(R.string.por_pagar_fila_con, dia, MovementText.display(movement.description))
    }

    private fun mismoNombre(movement: Movement) = llano(MovementText.display(movement.description)) == llano(nombre)

    /** «Pago del viernes 18 de diciembre · 55,00 €», o el previsto si se pagó otra cantidad. */
    val detalle: String = Fechas.diaCompleto(charge.due, hoy).let { dia ->
        if (charge.planned == charge.amountMinor) {
            texto(R.string.por_pagar_pago_del, R.string.por_pagar_cobro_del, dia, euros(charge.amountMinor))
        } else {
            texto(R.string.por_pagar_pago_del_previsto, R.string.por_pagar_cobro_del_previsto, dia, euros(charge.planned))
        }
    }

    /** Lo que sigue a la etiqueta: «con este movimiento». */
    val conQue: String = frases.texto(if (sinMovimiento) R.string.por_pagar_sin_movimiento else R.string.por_pagar_con_este_movimiento)

    /** Nulo si no se sabe: se pagó antes de guardarlo. */
    val porQue: String? = when {
        sinMovimiento -> texto(R.string.por_pagar_se_borro, R.string.por_pagar_se_borro_cobro)
        charge.movementOrigin == MovementOrigin.Matched -> frases.texto(R.string.por_pagar_los_unio)
        charge.movementOrigin == MovementOrigin.Created -> texto(R.string.por_pagar_lo_apunto, R.string.por_pagar_lo_apunto_cobro)
        else -> null
    }

    val boton: String = if (seBorra || sinMovimiento) texto(R.string.por_pagar_no_esta_pagado, R.string.por_pagar_no_esta_cobrado) else frases.texto(R.string.por_pagar_no_es_este)

    val pregunta: String = texto(R.string.por_pagar_pregunta, R.string.por_pagar_pregunta_cobro, nombre)

    /** Lo que pasa al decir que sí. [movement]: el que se borra, si [seBorra]. [cubierto]: otro pago ya cubre su periodo, y no se puede deshacer. */
    fun quePasa(movement: Movement?, cubierto: Boolean): String = if (cubierto) "${cambios(movement)} ${frases.texto(R.string.movimientos_no_se_puede_deshacer)}" else cambios(movement)

    private fun cambios(movement: Movement?): String = when {
        seBorra -> texto(R.string.por_pagar_tambien_se_borra, R.string.por_pagar_tambien_se_borra_cobro, euros(movement?.amountMinor ?: charge.amountMinor))
        sinMovimiento -> frases.texto(R.string.por_pagar_no_se_borra_ni_cambia)
        else -> frases.texto(R.string.por_pagar_no_se_borra_nada)
    }

    val si: String = if (seBorra) frases.texto(R.string.por_pagar_pasar_y_borrar) else texto(R.string.por_pagar_pasar, R.string.por_pagar_pasar_cobro)

    // La tarjeta del día.

    val pagadoCon: String = texto(R.string.por_pagar_pagado_con, R.string.por_pagar_cobrado_con)

    /** «Floristería El Patio, sábado 19». */
    fun movimiento(movement: Movement) = "${MovementText.display(movement.description)}, ${cuando(movement).replaceFirstChar { it.lowercase() }}"

    /** «Hoy», «Sábado 19» o, si es de otro mes que el pago, «Sábado, 3 de octubre». */
    fun cuando(movement: Movement): String =
        if (movement.day != hoy && YearMonth.from(movement.day) == YearMonth.from(charge.due)) Fechas.diaSemana(movement.day) else Fechas.diaLargo(movement.day, hoy)

    // El detalle del movimiento.

    val esElPago: String = texto(R.string.por_pagar_es_el_pago_de, R.string.por_pagar_es_el_cobro_de, nombre)
    val delDia: String = frases.texto(R.string.por_pagar_del_dia, Fechas.diaCompleto(charge.due, hoy))

    companion object {
        private fun llano(texto: String) = Normalizer.normalize(texto.trim(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
    }
}

/** Cada importe con su «€» en la misma línea. */
internal fun sinPartir(texto: String): String = texto.replace(" €", "\u00A0€")

/** Como lo lee TalkBack: el signo con su nombre y, con los importes ocultos, «importe oculto» en lugar de la cifra. */
internal fun leido(texto: String): String = texto.replace(Regex("[+${Money.MINUS}]?${Money.HIDDEN}(\\s€)?"), "importe oculto").replace("${Money.MINUS}", "menos ")
