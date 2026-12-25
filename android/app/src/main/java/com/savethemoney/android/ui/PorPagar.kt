package com.savethemoney.android.ui

import com.savethemoney.android.R
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ChargeRejection
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.MovementOrigin
import com.savethemoney.android.data.RecurringCharge
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.ui.movimiento.Guardado
import kotlinx.coroutines.sync.withLock

// Devolver un pago a «por pagar» y borrar el movimiento que lo pagaba, con su «Deshacer» (docs/decisiones/pagos.md, ORC-490).

/** Lo que hay que volver a poner si se deshace el borrado de un movimiento. */
internal class AntesDeBorrar(val cargos: List<RecurringCharge>, val rechazos: List<ChargeRejection>)

/** La [Deshacer.clave] de un pago devuelto: mientras se ve el aviso, su fila no salta de «Pagado». */
internal fun claveDevuelto(pagoId: String) = "devuelto|$pagoId"

private fun FinanceModel.serie(charge: RecurringCharge) = planning.series.firstOrNull { it.id == charge.seriesId }
private fun FinanceModel.nombre(charge: RecurringCharge) = serie(charge)?.trimmedName.orEmpty()
private fun FinanceModel.esIngreso(charge: RecurringCharge) = serie(charge)?.kind == RecurringKind.Income

/**
 * Devuelve a «por pagar» [charge], que se ve pagado con [movement] (nulo: sin movimiento). Si lo apuntó la app se borra con él; si ya
 * estaba, se queda y no se vuelven a unir. Nunca lanza un fallo del servidor: el aviso lo dice y, sin conexión, ofrece repetirlo.
 * true si está hecho.
 */
suspend fun FinanceModel.pasaAPorPagar(charge: RecurringCharge, movement: Movement?): Boolean = escritura(::sinPantalla) {
    try {
        devuelve(charge, movement)
        true
    } catch (_: AppError.Network) {
        val texto = if (esIngreso(charge)) R.string.por_pagar_sigue_cobrado else R.string.por_pagar_sigue_pagado
        deshacer.ofreceRepetir(texto, nombre(charge), setOfNotNull(charge.id, charge.transactionId)) { devuelve(charge, movement) }
        false
    } catch (e: AppError) {
        deshacer.noSePuede(e.message)
        false
    }
}

private suspend fun FinanceModel.devuelve(visto: RecurringCharge, movement: Movement?) {
    // La misma copia en cada intento de deshacerlo: si se pierde la respuesta, repetir no lo apunta dos veces.
    val copia = movement?.takeIf { visto.movementOrigin == MovementOrigin.Created }?.toDraft()
    val aparta = setOfNotNull(visto.id, visto.transactionId, copia?.id)
    apartando(aparta) {
        cerrando(listOfNotNull(movement.takeIf { copia != null })) {
            val charge = pagando.withLock { planning.current(visto).also { planning.unpay(it, movement, visto.movementOrigin) } }
            if (copia != null && tappedMovement?.id == movement?.id) tappedMovement = null
            val dato = nombre(charge)
            val ingreso = esIngreso(charge)
            when (val queda = planning.returned(charge)) {
                is PlanningModel.Returned.Open ->
                    deshacer.ofrece(if (ingreso) R.string.por_pagar_vuelve_por_cobrar else R.string.por_pagar_vuelve, dato, claveDevuelto(queda.id), aparta = aparta) { vuelveAPagar(charge, copia) }
                // Sin «Deshacer»: serían dos pagados en el mismo periodo, y el servidor no lo acepta. La pregunta ya lo ha dicho.
                is PlanningModel.Returned.Covered ->
                    deshacer.avisa(if (ingreso) R.string.por_pagar_ya_tiene_otro_cobro else R.string.por_pagar_ya_tiene_otro_pago, dato, otro = Fechas.fecha(queda.day, today()))
            }
        }
    }
}

/** «Deshacer» de [devuelve]: [charge] vuelve a estar pagado, con su movimiento o con [copia], el que se borró apuntado otra vez. */
private suspend fun FinanceModel.vuelveAPagar(charge: RecurringCharge, copia: MovementDraft?) {
    guardarYRecargar({ reloadAll(conCargos = true) }) {
        pagando.withLock {
            if (copia == null) {
                planning.relink(charge, charge.transactionId)
            } else {
                try {
                    // Si otro dispositivo ya lo ha pagado, apuntarlo otra vez lo cobraría dos veces.
                    planning.requireFree(charge, copia.id)
                    service.addMovement(copia, household.id)
                    planning.relink(charge, copia.id)
                } catch (e: AppError.MovementChanged) {
                    service.deleteMovement(copia.id)
                    throw e
                }
            }
        }
    }
    Guardado.olvida()
}

/** Borra un movimiento que no es de una transferencia, con su «Deshacer». El pago que pagaba vuelve a «por pagar», y el aviso lo dice. */
internal suspend fun FinanceModel.borra(movement: Movement) {
    // El mismo borrador en cada intento: si se pierde la respuesta, repetir no lo apunta dos veces.
    val copia = movement.toDraft()
    val aparta = mutableSetOf(movement.id, copia.id)
    apartando(aparta) {
        cerrando(listOf(movement)) {
            val leido = AntesDeBorrar(planning.readPaidWith(setOf(movement.id)), service.chargeRejections(household.id, movement.id))
            // Al repetirlo puede estar ya borrado, sin cargo ni rechazos: vale lo que se leyó la primera vez.
            val antes = antesDeBorrar[movement.id]?.takeIf { leido.cargos.isEmpty() && leido.rechazos.isEmpty() } ?: leido
            antesDeBorrar[movement.id] = antes
            aparta += antes.cargos.map { it.id }
            try {
                service.deleteMovement(movement.id)
            } catch (e: AppError.Network) {
                // Pudo llegar y perderse la respuesta.
                if (sigue(movement)) throw e
            }
            if (movement.id == tappedMovement?.id) tappedMovement = null
        }
        val antes = antesDeBorrar.remove(movement.id) ?: AntesDeBorrar(emptyList(), emptyList())
        val deshace = suspend { vuelveAApuntar(copia, antes) }
        val cargo = antes.cargos.firstOrNull()
        if (cargo == null) {
            deshacer.ofrece(R.string.movimientos_movimiento_borrado, aparta = aparta, deshace = deshace)
        } else {
            val ingreso = esIngreso(cargo)
            when (val queda = planning.returned(cargo)) {
                is PlanningModel.Returned.Open ->
                    deshacer.ofrece(if (ingreso) R.string.por_pagar_borrado_por_cobrar else R.string.por_pagar_borrado, nombre(cargo), aparta = aparta, deshace = deshace)
                is PlanningModel.Returned.Covered -> deshacer.ofrece(
                    if (ingreso) R.string.por_pagar_borrado_otro_cobro else R.string.por_pagar_borrado_otro_pago, nombre(cargo),
                    otro = Fechas.fecha(queda.day, today()), aparta = aparta, deshace = deshace,
                )
            }
        }
    }
}

/** Si no se puede saber, se da por hecho que sigue. */
private suspend fun FinanceModel.sigue(movement: Movement): Boolean = try {
    service.movements(household.id, listOf(movement.id)).isNotEmpty()
} catch (_: AppError) {
    true
}

/** «Deshacer» de [borra]. Primero vuelve a pagar su cargo y después, al recargar, se empareja lo demás. Cada paso se puede repetir. */
private suspend fun FinanceModel.vuelveAApuntar(copia: MovementDraft, antes: AntesDeBorrar) {
    guardarYRecargar({ reloadAll(conCargos = true) }) {
        service.addMovement(copia, household.id)
        try {
            service.addRejections(antes.rechazos.map { it.copy(transactionId = copia.id) })
        } catch (e: AppError) {
            // El pago del que se rechazó ya no existe: no hay nada que apartar.
            if (e is AppError.Network) throw e
        }
        for (cargo in antes.cargos) {
            try {
                pagando.withLock { planning.relink(cargo, copia.id) }
            } catch (_: AppError.MovementChanged) {
                // Otro dispositivo ya lo ha pagado: el movimiento vuelve igual, que es lo que se había borrado.
            }
        }
    }
    // Vuelve a su sitio: no es una fila nueva que haya que buscar.
    Guardado.olvida()
}

/** Los pagos que dejan de estarlo al borrar [movements], con la otra pata de sus transferencias. No, los que ya cubre otro pago. */
internal fun FinanceModel.pagosQueVuelven(movements: List<Movement>): List<RecurringCharge> {
    val transferencias = movements.mapNotNull { it.transferId }.toSet()
    val ids = movements.map { it.id }.toSet() + (recent + list.rows).filter { it.transferId in transferencias }.map { it.id }
    return planning.paidWith(ids).filter { !planning.isCovered(it) }
}

/** La frase de la pregunta con los [pagosQueVuelven]; nula si no hay ninguno. */
internal fun FinanceModel.queVuelven(movements: List<Movement>, frases: TextosComparar.Frases): String? {
    val (cobros, pagos) = pagosQueVuelven(movements).partition { esIngreso(it) }
    return listOfNotNull(
        when (pagos.size) {
            0 -> null
            1 -> frases.texto(R.string.por_pagar_vuelve_punto, nombre(pagos.single()))
            else -> frases.texto(R.string.por_pagar_vuelven_varios, pagos.size)
        },
        when (cobros.size) {
            0 -> null
            1 -> frases.texto(R.string.por_pagar_vuelve_por_cobrar_punto, nombre(cobros.single()))
            else -> frases.texto(R.string.por_pagar_vuelven_varios_por_cobrar, cobros.size)
        },
    ).joinToString(" ").ifEmpty { null }
}
