package com.savethemoney.android.ui

import androidx.annotation.StringRes
import com.savethemoney.android.R
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CardInstallment
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.InvestmentPlan
import com.savethemoney.android.data.InvestmentTrade
import com.savethemoney.android.data.Loan
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.SavingsCircle
import com.savethemoney.android.data.TradeSide
import com.savethemoney.android.data.UndoStep
import com.savethemoney.android.data.UndoTable
import com.savethemoney.android.ui.movimiento.Guardado
import java.time.LocalDate

// Lo que se apunta con «Deshacer» y cómo se quita, caso a caso (docs/decisiones/deshacer.md).

/** Ofrece quitar [guardados]: un movimiento o las dos patas de una transferencia. */
internal fun FinanceModel.ofreceQuitar(@StringRes texto: Int, guardados: List<Movement>) = deshacer.ofrece(texto) { quita(guardados) }

/** Una compra con la tarjeta: con ella se van su aplazado o el pago fijo que creó. */
internal fun FinanceModel.ofreceQuitar(compra: Movement, aplazado: CardInstallment?, fijo: RecurringSeries?) {
    // Los que la propia app haya emparejado al guardar no son un cambio.
    val cerrados = fijo?.let { planning.settledCharges(it.id) }.orEmpty()
    deshacer.ofrece(R.string.deshacer_gasto_apuntado) {
        quita(
            listOf(compra),
            comprueba = {
                if (aplazado != null) {
                    val ahora = service.cardInstallments(household.id).firstOrNull { it.movementId == compra.id }
                    if (UndoStep.created(aplazado.updatedAt, ahora != null, ahora?.updatedAt) == UndoStep.Changed) throw AppError.MovementChanged
                }
                if (fijo != null) planning.requireUnchanged(fijo, cerrados)
            },
            antes = fijo?.let { { planning.undo(it) } },
        )
    }
}

/** Una compra o venta, con su plan mensual y su movimiento en la cuenta. */
internal suspend fun FinanceModel.ofreceQuitar(guardada: InvestmentTrade, plan: InvestmentPlan?, conCuenta: Boolean) {
    val movimientos = if (!conCuenta) {
        emptyList()
    } else {
        try {
            // De hace tiempo puede no estar entre los recientes.
            listOf(recent.firstOrNull { it.tradeId == guardada.id } ?: service.movements(household.id, guardada.day, guardada.day).first { it.tradeId == guardada.id })
        } catch (_: AppError) {
            // Sin saber cuál es, deshacer dejaría el movimiento suelto.
            return deshacer.olvida()
        } catch (_: NoSuchElementException) {
            return deshacer.olvida()
        }
    }
    deshacer.ofrece(if (guardada.side == TradeSide.Buy) R.string.deshacer_compra_apuntada else R.string.deshacer_venta_apuntada) {
        quita(movimientos, comprueba = { investments.requireUnchanged(guardada, plan) }, antes = { investments.undo(guardada, plan) })
    }
}

/**
 * Quita [guardados] si siguen como se guardaron. Primero se comprueba todo, también lo de [comprueba]; después se hace [antes] y se
 * borran. Lo que ya no está cuenta como hecho, así que repetirlo sigue por donde se quedó. Si ya se ha quitado algo y lo demás ha
 * cambiado entre la lectura y el borrado, se ha deshecho solo una parte ([DeshechoAMedias]).
 */
private suspend fun FinanceModel.quita(guardados: List<Movement>, comprueba: suspend () -> Unit = {}, antes: (suspend () -> Unit)? = null) {
    var quitado = false
    try {
        quitaDeVerdad(guardados, comprueba, antes) { quitado = true }
    } catch (e: AppError.MovementChanged) {
        throw if (quitado) DeshechoAMedias() else e
    }
}

private suspend fun FinanceModel.quitaDeVerdad(guardados: List<Movement>, comprueba: suspend () -> Unit, antes: (suspend () -> Unit)?, quita: () -> Unit) = cerrando(guardados) {
    comprueba()
    val hay = if (guardados.isEmpty()) emptyList() else service.movements(household.id, guardados.map { it.id })
    val quedan = guardados.filter { suyo ->
        val ahora = hay.firstOrNull { it.id == suyo.id }
        when (UndoStep.created(suyo.updatedAt, ahora != null, ahora?.updatedAt)) {
            UndoStep.Undo -> true
            UndoStep.Done -> false
            UndoStep.Changed -> throw AppError.MovementChanged
        }
    }
    if (antes != null) {
        antes()
        quita()
    }
    val ids = guardados.map { it.id }.toSet()
    if (quedan.isNotEmpty()) {
        // El pago fijo que se emparejara con ellos vuelve a «por pagar» en el mismo borrado (ORC-490).
        val transferencia = quedan.first().transferId
        if (transferencia != null) {
            service.deleteTransfer(transferencia)
        } else {
            quedan.forEach {
                service.deleteUnchanged(UndoTable.Movements, it.id, it.updatedAt ?: throw AppError.MovementChanged)
                quita()
            }
        }
    }
    if (tappedMovement?.id in ids) tappedMovement = null
    Guardado.olvida()
}

/** Aporta a una meta o, con [amount] en negativo, saca de ella. [id] es uno por formulario. */
suspend fun FinanceModel.aporta(amount: Long, goal: Goal, day: LocalDate, note: String?, id: String): Unit = escritura(::sinPantalla) {
    val conseguida = planning.goal(goal.id)?.completedAt
    planning.contribute(amount, goal, day, note, id)
    val guardada = planning.contributions.firstOrNull { it.id == id } ?: return@escritura deshacer.olvida()
    val marca = planning.goal(goal.id)?.completedAt.takeIf { conseguida == null }
    deshacer.ofrece(if (amount < 0) R.string.deshacer_retirada_apuntada else R.string.deshacer_aporte_apuntado) {
        planning.undo(guardada, marca)
        Guardado.olvida()
    }
}

/** Aporta a una junta. [id] es uno por formulario. */
suspend fun FinanceModel.aporta(id: String, circle: SavingsCircle, amount: Long, day: LocalDate): Unit = escritura(::sinPantalla) {
    circles.contribute(id, circle, amount, day)
    val guardado = circles.contributions.firstOrNull { it.id == id } ?: return@escritura deshacer.olvida()
    // Un aporte no se cambia, así que no tiene versión: basta con su id.
    deshacer.ofrece(R.string.deshacer_aporte_apuntado) { circles.delete(guardado) }
}

/** «Ya lo he recibido». */
suspend fun FinanceModel.cobraTurno(circle: SavingsCircle): Unit = escritura(::sinPantalla) {
    deshacer.cambia(
        R.string.deshacer_cobro_apuntado, null, { circles.setReceived(circle, true) }, { circles.circle(circle.id) }, { it.payoutReceivedOn == null }, { it.updatedAt },
    ) { circles.setReceived(it, false) }
}

/** Guarda un préstamo. Si es nuevo, se puede deshacer; si es un cambio, no. */
suspend fun FinanceModel.guarda(loan: Loan): Unit = escritura(::sinPantalla) {
    val guardado = loans.save(loan)
    if (loan.updatedAt != null) return@escritura deshacer.olvida()
    deshacer.ofrece(R.string.deshacer_prestamo_apuntado) { loans.undo(guardado) }
}

/** «Ya me lo devolvió» y «Ya lo devolví». */
suspend fun FinanceModel.devuelve(loan: Loan): Unit = escritura(::sinPantalla) {
    deshacer.cambia(R.string.prestado_marcado, loan.trimmedPerson, { loans.settle(loan) }, { loans.loan(loan.id) }, { it.settledOn == null }, { it.updatedAt }) { loans.reopen(it) }
}
