package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CircleContribution
import com.savethemoney.android.data.CircleProgress
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.SavingsCircle
import com.savethemoney.android.data.active
import com.savethemoney.android.ui.movimiento.Guardado
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.Instant
import java.time.LocalDate

/** Las juntas de quien ha entrado y lo que ha puesto en ellas (docs/decisiones/juntas.md). */
class CircleModel(private val household: Household, private val service: FinanceService, private val today: () -> LocalDate) {
    var circles by mutableStateOf(emptyList<SavingsCircle>())
        private set
    var contributions by mutableStateOf(emptyList<CircleContribution>())
        private set

    /** Han llegado alguna vez. */
    var isLoaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var loads by mutableStateOf(0)
    val isLoading: Boolean get() = loads > 0

    private val turns = ReadTurns()

    fun circle(id: String): SavingsCircle? = circles.firstOrNull { it.id == id }
    fun progress(circle: SavingsCircle) = CircleProgress(circle, contributions, today())
    val active: List<CircleProgress> get() = circles.active(contributions, today())
    val archived: List<CircleProgress> get() = circles.filter { it.isArchived }.sortedBy { it.trimmedName.lowercase() }.map(::progress)

    /** Nunca lanza: si falla, se quedan los datos que había y [error] dice por qué. */
    suspend fun load() {
        val turn = turns.next()
        loads++
        try {
            read(turn)
            turns.store(::error, null, turn)
        } catch (e: Exception) {
            turns.fallaCarga(::error, turn, e)
        } finally {
            loads--
        }
    }

    /** Las dos listas o ninguna: una junta sin sus aportes diría que no se ha puesto nada. */
    private suspend fun read(turn: Long) = coroutineScope {
        val c = async { service.savingsCircles(household.id) }
        val k = async { service.circleContributions(household.id) }
        val newCircles = c.await()
        val newContributions = k.await()
        turns.store(::circles, newCircles, turn)
        turns.store(::contributions, newContributions, turn)
        isLoaded = true
    }

    // Escrituras: cada una corre como [escritura], así que termina aunque se salga de la pantalla.

    /** Una escritura falló cuando su pantalla ya no estaba: el aviso sale en el error del modelo. */
    private fun sinPantalla(e: Exception) {
        turns.changed(::error, (e as? AppError)?.message ?: AppError.Unknown("app").message)
    }

    /**
     * Sin versión ([SavingsCircle.updatedAt]) es un alta, con el id que le dio el formulario: guardarla otra vez no crea otra. Con
     * versión es un cambio sobre esa versión.
     */
    suspend fun save(circle: SavingsCircle): SavingsCircle = escritura(::sinPantalla) {
        circle.issue?.let { throw AppError.InvalidInput(it) }
        val saved = recargaSiFalla { if (circle.updatedAt == null) create(circle.clean) else service.updateSavingsCircle(circle) }
        Guardado.apunta(saved.id)
        turns.changed(::circles, circles.filter { it.id != saved.id } + saved)
        saved
    }

    /** Repetir un alta devuelve lo guardado sin tocarlo: lo que se cambiara entre un intento y otro se guarda aparte. */
    private suspend fun create(circle: SavingsCircle): SavingsCircle {
        val stored = service.createSavingsCircle(circle)
        val wanted = circle.copy(payoutReceivedOn = stored.payoutReceivedOn, archivedAt = stored.archivedAt, updatedAt = stored.updatedAt)
        return if (wanted == stored) stored else service.updateSavingsCircle(wanted)
    }

    /** «Ya lo he recibido» (hoy) o, si no, «Aún no me ha llegado». */
    suspend fun setReceived(circle: SavingsCircle, received: Boolean): SavingsCircle =
        save(circle.copy(payoutReceivedOn = if (received) today().toString() else null))

    suspend fun setArchived(circle: SavingsCircle, archived: Boolean): SavingsCircle =
        save(circle.copy(archivedAt = if (archived) Instant.now().toString() else null))

    suspend fun delete(circle: SavingsCircle): Unit = escritura(::sinPantalla) {
        service.deleteSavingsCircle(circle.id)
        turns.changed(::circles, circles.filter { it.id != circle.id })
        turns.changed(::contributions, contributions.filter { it.circleId != circle.id })
    }

    /** [id] lo da el formulario, uno por formulario: apuntarlo otra vez con el mismo no lo duplica. */
    suspend fun contribute(id: String, circle: SavingsCircle, amount: Long, day: LocalDate): Unit = escritura(::sinPantalla) {
        add(CircleContribution(id, household.id, circle.id, amount, day.toString()))
    }

    /** «Deshacer» de borrar un aporte: vuelve con su mismo id, así que repetirlo no lo duplica. */
    suspend fun restore(contribution: CircleContribution): Unit = escritura(::sinPantalla) { add(contribution) }

    private suspend fun add(item: CircleContribution) {
        item.issue?.let { throw AppError.InvalidInput(it) }
        val saved = recargaSiFalla { service.createCircleContribution(item) }
        turns.changed(::contributions, contributions.filter { it.id != saved.id } + saved)
    }

    suspend fun delete(contribution: CircleContribution): Unit = escritura(::sinPantalla) {
        service.deleteCircleContribution(contribution.id)
        turns.changed(::contributions, contributions.filter { it.id != contribution.id })
    }

    /** Puede que otro dispositivo lo cambiara antes: se recarga para que se vea lo que hay detrás del aviso. */
    private suspend fun <T> recargaSiFalla(write: suspend () -> T): T = try {
        write()
    } catch (e: AppError) {
        reloadAfterSave { read(turns.next()) }
        throw e
    }
}
