package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.Loan
import com.savethemoney.android.data.LoanBook
import com.savethemoney.android.data.LoanDirection
import com.savethemoney.android.data.LoanReminders
import com.savethemoney.android.data.Notifier
import com.savethemoney.android.data.UndoTable
import com.savethemoney.android.ui.movimiento.Guardado
import java.time.LocalDate

/** Los préstamos de quien ha entrado (docs/decisiones/prestamos.md); al cambiar se reprograman sus avisos. */
class LoanModel(private val household: Household, private val service: FinanceService, private val notifier: Notifier, private val today: () -> LocalDate) {
    var loans by mutableStateOf(emptyList<Loan>())
        private set

    /** Han llegado alguna vez. */
    var isLoaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var loads by mutableStateOf(0)
    val isLoading: Boolean get() = loads > 0

    private val turns = ReadTurns()

    fun loan(id: String): Loan? = loans.firstOrNull { it.id == id }
    fun book(direction: LoanDirection) = LoanBook(loans, direction, today())

    /** Nunca lanza: si falla, se quedan los datos que había, sus avisos siguen como estaban y [error] dice por qué. */
    suspend fun load() {
        val turn = turns.next()
        loads++
        try {
            val rows = service.loans(household.id)
            if (turns.mayStore(::loans, turn)) {
                loans = rows
                isLoaded = true
                reschedule()
            }
            turns.store(::error, null, turn)
        } catch (e: Exception) {
            turns.fallaCarga(::error, turn, e)
        } finally {
            loads--
        }
    }

    /** También al volver a encender los avisos en Ajustes. */
    fun reschedule() = notifier.replaceReminders(LoanReminders.plan(loans, today()), LoanReminders.PREFIX)

    // Escrituras: cada una corre como [escritura], así que termina aunque se salga de la pantalla.

    /** Una escritura falló cuando su pantalla ya no estaba: el aviso sale en el error del modelo. */
    private fun sinPantalla(e: Exception) {
        turns.changed(::error, (e as? AppError)?.message ?: AppError.Unknown("app").message)
    }

    /**
     * Sin versión ([Loan.updatedAt]) es un alta, con el id que le dio el formulario: guardarla otra vez no crea otra. Con versión
     * es un cambio sobre esa versión.
     */
    suspend fun save(loan: Loan): Loan = escritura(::sinPantalla) {
        loan.issue?.let { throw AppError.InvalidInput(it) }
        val saved = try {
            if (loan.updatedAt == null) create(loan) else service.updateLoan(loan)
        } catch (e: AppError) {
            // Puede que otro dispositivo lo cambiara antes: se recarga para que se vea lo que hay detrás del aviso.
            reloadAfterSave { reload() }
            throw e
        }
        Guardado.apunta(saved.id)
        turns.changed(::loans, loans.filter { it.id != saved.id } + saved)
        reschedule()
        saved
    }

    /** Repetir un alta devuelve lo guardado sin tocarlo: lo que se cambiara entre un intento y otro se guarda aparte. */
    private suspend fun create(loan: Loan): Loan {
        val stored = service.createLoan(loan)
        val wanted = stored.copy(dueOn = loan.dueOn, remind = loan.remind, note = loan.note)
        return if (wanted == stored) stored else service.updateLoan(wanted)
    }

    /** «Ya lo devolví» y «Ya me lo devolvió»: devuelto hoy. Un préstamo con fecha posterior a hoy se da por devuelto ese día. */
    suspend fun settle(loan: Loan): Loan = save(loan.copy(settledOn = maxOf(today(), loan.lentDay).toString()))

    /** Vuelve a estar pendiente. */
    suspend fun reopen(loan: Loan): Loan = save(loan.copy(settledOn = null))

    suspend fun delete(loan: Loan): Unit = escritura(::sinPantalla) {
        service.deleteLoan(loan.id)
        turns.changed(::loans, loans.filter { it.id != loan.id })
        reschedule()
    }

    /** «Deshacer» de un préstamo recién apuntado: se borra solo si sigue como se guardó. */
    internal suspend fun undo(saved: Loan) {
        try {
            service.deleteUnchanged(UndoTable.Loans, saved.id, saved.updatedAt ?: throw AppError.MovementChanged)
        } catch (e: AppError) {
            reloadAfterSave { reload() }
            throw e
        }
        turns.changed(::loans, loans.filter { it.id != saved.id })
        reschedule()
    }

    private suspend fun reload() {
        val turn = turns.next()
        turns.store(::loans, service.loans(household.id), turn)
    }
}
