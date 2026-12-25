package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.GoalContribution
import com.savethemoney.android.data.GoalProgress
import com.savethemoney.android.data.ChargeStatus
import com.savethemoney.android.data.DayChange
import com.savethemoney.android.data.DayChangeSkips
import com.savethemoney.android.data.HabitReminderPlanner
import com.savethemoney.android.data.HabitSettings
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.PaymentSchedule
import com.savethemoney.android.data.PendingCharge
import com.savethemoney.android.data.PendingCharges
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurringCharge
import com.savethemoney.android.data.Notifier
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.ReminderPlanner
import com.savethemoney.android.data.ScheduledPayment
import com.savethemoney.android.data.SubscriptionList
import com.savethemoney.android.data.UndoStep
import com.savethemoney.android.data.UndoTable
import com.savethemoney.android.data.UpcomingCharge
import com.savethemoney.android.data.upcoming
import com.savethemoney.android.ui.movimiento.Guardado
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.text.Collator
import java.time.Instant
import java.time.LocalDate

/** Lo que deja [PlanningModel.markPaid], para poder deshacerlo. */
data class PaidCharge(val chargeId: String, val movementId: String)

/** Un cambio de día a medias: el cargo del día viejo y si su guardado sigue en marcha. Cada guardado apunta uno nuevo. */
private class CambioDeDia(val chargeId: String) {
    var guardando = true
}

/** Un pago que se repite y cambia de día (ORC-491): a qué día y cómo se repite al acabar, y qué se salta. */
private class Salto(val startsOn: String, val recurrence: Recurrence, val skips: DayChangeSkips) {
    var guardando = true

    fun reached(item: RecurringSeries) = item.startsOn.take(10) == startsOn && item.recurrence == recurrence
}

/** Pagos recurrentes y metas del hogar abierto; al cambiar los pagos se reprograman los avisos (PlanningModel de iOS). */
class PlanningModel(
    val household: Household,
    private val service: FinanceService,
    private val notifier: Notifier,
    val today: () -> LocalDate,
) {
    var series by mutableStateOf(emptyList<RecurringSeries>())
        private set
    var goals by mutableStateOf(emptyList<Goal>())
        private set
    var contributions by mutableStateOf(emptyList<GoalContribution>())
        private set
    /** Cargos de los pagos fijos (pendientes, confirmados y saltados). */
    var charges by mutableStateOf(emptyList<RecurringCharge>())
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Los pagos fijos y sus cargos han llegado alguna vez. Sin los cargos, algo ya pagado parecería vencido. */
    val hasPayments: Boolean get() = seriesLoaded && chargesLoaded

    /** Los pagos fijos han llegado alguna vez. */
    var seriesLoaded by mutableStateOf(false)
        private set
    private var chargesLoaded by mutableStateOf(false)

    /** Movimientos (por cargo) que «Deshacer» tenía que borrar y quizá siguen ahí: se borran antes de volver a pagarlo. */
    private val undone = mutableMapOf<String, String>()

    /** Pagos de una vez, con su cargo, que cambian de día, por serie, hasta que [finishMove] acabe. */
    private val moving = mutableMapOf<String, CambioDeDia>()

    /** Pagos que se repiten y cambian de día, por serie, hasta que [finishSkips] acabe. */
    private val skipping = mutableMapOf<String, Salto>()

    /** Qué lectura gana cuando dos se cruzan (ORC-144). */
    private val turns = ReadTurns()

    val activeSeries: List<RecurringSeries> get() = series.filter { !it.isArchived }
    val upcoming: List<UpcomingCharge> get() = series.upcoming(today()).filter { (it.series.id to it.due) !in settled }

    /** Los cargos ya confirmados o saltados, también antes de su día. */
    private val settled: Set<Pair<String, LocalDate>> get() = charges.filter { !it.isPending }.map { it.seriesId to it.due }.toSet()

    /** Los pagos fijos con su estado, para el calendario. */
    val schedule: PaymentSchedule get() = PaymentSchedule(series, charges, today())
    val subscriptions: SubscriptionList get() = SubscriptionList(series, today())
    fun goal(id: String): Goal? = goals.firstOrNull { it.id == id }

    val progress: List<GoalProgress> get() = goals.filter { !it.isArchived }.map(::progress)

    fun progress(goal: Goal) = GoalProgress(goal, contributions, today())
    fun contributions(goal: Goal) = contributions.filter { it.goalId == goal.id }

    /** Cargos que han llegado y esperan que los confirmes. */
    val pending: List<PendingCharge> get() = PendingCharges.pending(charges, series).filter { !it.charge.due.isAfter(today()) }

    /** Próximo gasto fijo, para Inicio. */
    val nextExpense: UpcomingCharge? get() = upcoming.firstOrNull { it.series.kind != RecurringKind.Income }

    /** Nunca lanza: si falla, se quedan los datos que había y [error] dice por qué. */
    suspend fun load() {
        val turn = turns.next()
        // Con el guardado en marcha, esta lectura puede traer aún el día viejo: ese cambio no se olvida.
        val before = moving.filterValues { !it.guardando }
        val beforeSkips = skipping.filterValues { !it.guardando }
        var loaded = false
        try {
            coroutineScope {
                val s = async { service.recurringSeries(household.id) }
                val g = async { service.goals(household.id) }
                val c = async { service.contributions(household.id) }
                // Todo o nada: se espera a las tres antes de guardar ninguna.
                val newSeries = s.await()
                val newGoals = g.await()
                val newContributions = c.await()
                turns.store(::series, newSeries, turn)
                turns.store(::goals, newGoals, turn)
                turns.store(::contributions, newContributions, turn)
            }
            turns.store(::error, null, turn)
            loaded = true
            seriesLoaded = true
        } catch (e: Exception) {
            turns.fallaCarga(::error, turn, e)
        }
        // Aparte: si los cargos fallan, los pagos fijos y las metas se ven igual.
        quietly {
            turns.store(::charges, service.recurringCharges(household.id), turn)
            chargesLoaded = true
        }
        // Lo apuntado antes de esta lectura que no cambió de día: el guardado no llegó. Si se ha vuelto a guardar, es otro.
        if (loaded) before.forEach { (id, cambio) -> if (moving[id] === cambio) forgetSettled(id) }
        if (loaded) beforeSkips.forEach { (id, salto) -> if (skipping[id] === salto && series.none { it.id == id && salto.reached(it) }) skipping -= id }
        // Si la carga falla, los avisos ya programados se quedan como estaban.
        if (loaded) reschedule()
    }

    // MARK: cargos pendientes

    /**
     * Apunta los cargos que han llegado y empareja los pendientes con movimientos ya apuntados
     * (del CSV o a mano), para que no se dupliquen. Se llama cada vez que cambian los movimientos. Nunca lanza.
     */
    suspend fun syncCharges(movements: List<Movement>) {
        if (series.isEmpty()) return
        // Antes de crear o emparejar nada: el cargo del día nuevo parecería por pagar.
        if (moving.isNotEmpty()) reloadCharges()
        for (id in moving.keys.toList()) quietly { finishMove(id) }
        if (skipping.isNotEmpty()) reloadCharges()
        for (id in skipping.keys.toList()) quietly { finishSkips(id) }
        val missing = PendingCharges.missing(series, charges, today())
        if (missing.isNotEmpty()) quietly {
            val created = service.createCharges(missing)
            if (created.size < missing.size) {
                // Si otro dispositivo los creó a la vez, se vuelven a leer.
                readCharges()
            } else {
                turns.changed(::charges, charges + created)
            }
        }
        var stale = false
        for ((chargeId, movement) in PendingCharges.matches(charges, series, movements, reserved = undone.entries.associate { it.value to it.key })) {
            val charge = charges.firstOrNull { it.id == chargeId } ?: continue
            try {
                put(service.updateCharge(charge, ChargeStatus.Confirmed, movement))
                olvidaResto(movement)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                stale = true
            }
        }
        // Si alguno no se pudo enlazar (por ejemplo, otro dispositivo lo cambió antes), se vuelven a leer.
        if (stale) reloadCharges()
        repairMoved()
    }

    /**
     * Un [finishMove] cortado a la mitad, si además se cierra la app, deja el mismo movimiento en el cargo del día nuevo y en el del anterior: el que no es del
     * día de su pago de una vez se salta. Nunca lanza.
     */
    private suspend fun repairMoved() {
        for (item in series.filter { it.isOneOff }) {
            val paid = charges.filter { it.seriesId == item.id && it.status == ChargeStatus.Confirmed && it.transactionId != null }
            val current = paid.firstOrNull { it.due == item.startDay } ?: continue
            for (old in paid.filter { it.id != current.id && it.transactionId == current.transactionId }) {
                quietly { put(service.updateCharge(old, ChargeStatus.Skipped, null)) }
            }
        }
    }

    private suspend fun readCharges() {
        val turn = turns.next()
        turns.store(::charges, service.recurringCharges(household.id), turn)
    }

    private suspend fun readSeries() {
        val turn = turns.next()
        turns.store(::series, service.recurringSeries(household.id), turn)
    }

    /** Nunca lanza: si no se pueden leer, se quedan los que había. */
    private suspend fun reloadCharges() = quietly { readCharges() }

    /** Ese movimiento ya está borrado, o vuelve a ser el pago de un cargo. */
    private fun olvidaResto(movementId: String) {
        undone.values.removeAll { it == movementId }
    }

    // Escrituras: cada una corre como [escritura], así que termina aunque se salga de la pantalla.

    /** Una escritura falló cuando su pantalla ya no estaba: el aviso sale en el error del modelo. */
    private fun sinPantalla(e: Exception) {
        turns.changed(::error, (e as? AppError)?.message ?: AppError.Unknown("app").message)
    }

    /** Un cargo que ya está cambiado en el servidor. */
    private fun put(saved: RecurringCharge) = turns.changed(::charges, charges.map { if (it.id == saved.id) saved else it })

    /**
     * Crea el movimiento del cargo, con el importe, día, cuenta y categoría que se hayan puesto, y devuelve su id. Repetirlo sirve
     * aunque el primer intento llegara y se perdiera la respuesta. Nulo si ya estaba pagado con otro movimiento (uno importado, por
     * ejemplo): está hecho, pero ese movimiento no es de este pago y no se puede deshacer desde aquí.
     */
    suspend fun confirm(item: PendingCharge, draft: MovementDraft): String? = escritura(::sinPantalla) {
        draft.issue?.let { throw AppError.InvalidInput(it) }
        // Ya estaba pagado en otro día: al acabar el cambio, este cargo queda pagado con aquel movimiento.
        if (finishPendingMove(item.series.id) && charges.any { it.id == item.id && it.status == ChargeStatus.Confirmed }) return@escritura null
        // Si «Deshacer» se quedó a medias, su movimiento sigue contando: sin borrarlo, el pago saldría dos veces. En uno de
        // una vez se mira toda la serie, porque ha podido cambiar de día y tener ya otro cargo.
        val restos = charges.filter { it.id == item.id || (item.series.isOneOff && it.seriesId == item.series.id) }.mapNotNull { undone[it.id] }
        // Otro dispositivo ha podido enlazarlo otra vez: borrarlo dejaría ese cargo pagado sin movimiento.
        if (restos.isNotEmpty()) readCharges()
        for (resto in restos) {
            if (charges.none { it.transactionId == resto }) service.deleteMovement(resto)
            olvidaResto(resto)
        }
        val movement = try {
            service.confirmCharge(item.id, draft)
        } catch (e: AppError) {
            reloadCharges()
            val now = charges.firstOrNull { it.id == item.id }
            if (now == null || now.isPending) throw e
            // Con otro importe, o saltado, lo cambió otro dispositivo.
            val stored = now.transactionId?.takeIf { now.amountMinor == draft.amountMinor } ?: throw AppError.MovementChanged
            return@escritura stored.takeIf { isOwn(it, draft) }
        }
        turns.changed(
            ::charges,
            charges.map {
                if (it.id == item.id) it.copy(status = ChargeStatus.Confirmed, transactionId = movement.id, amountMinor = movement.amountMinor) else it
            },
        )
        // Confirmarlo cambia su versión en el servidor: se vuelven a leer.
        reloadCharges()
        movement.id
    }

    /** Si ese movimiento es el que iba a crear [draft]. El importe del cargo no lo dice: al emparejarlo con uno importado no cambia. */
    private suspend fun isOwn(movementId: String, draft: MovementDraft): Boolean {
        var own = false
        // Si no se puede leer no se sabe: mejor no ofrecer borrarlo.
        quietly {
            own = service.movements(household.id, listOf(movementId)).any {
                it.importHash == null && it.accountId == draft.accountId && it.day == draft.bookedOn &&
                    it.amountMinor == draft.amountMinor && it.description == draft.description.trim()
            }
        }
        return own
    }

    /**
     * Marca un pago como pagado (o cobrado) desde [accountId], con el importe previsto. Si aún no había llegado su día, se apunta
     * ahora su cargo y el movimiento lleva la fecha de hoy; si ya había pasado, la suya, como al confirmarlo. Nulo si queda pagado
     * pero no hay nada que deshacer: su movimiento no es de este pago ([confirm]).
     */
    suspend fun markPaid(payment: ScheduledPayment, accountId: String): PaidCharge? = escritura(::sinPantalla) {
        val item = payment.series
        fun stored() = charges.firstOrNull { it.seriesId == item.id && it.due == payment.due }
        if (finishPendingMove(item.id) && stored()?.status == ChargeStatus.Confirmed) {
            reschedule()
            return@escritura null
        }
        if (stored() == null) {
            val new = RecurringCharge(householdId = item.householdId, seriesId = item.id, dueOn = payment.due.toString(), amountMinor = payment.amount)
            val created = service.createCharges(listOf(new))
            // Vacío: otro dispositivo lo creó antes, y hay que leer el suyo.
            if (created.isEmpty()) reloadCharges() else turns.changed(::charges, charges + created)
        }
        val charge = stored()?.takeIf { it.isPending } ?: throw AppError.MovementChanged
        val draft = MovementDraft(accountId, item.categoryId, minOf(payment.due, today()), payment.amount, item.trimmedName)
        val movementId = confirm(PendingCharge(charge, item), draft)
        reschedule()
        movementId?.let { PaidCharge(charge.id, it) }
    }

    /**
     * Deshace [markPaid]: el cargo vuelve a estar pendiente y se borra su movimiento. Si se queda a medias, el movimiento queda
     * apuntado en [undone] y [confirm] lo borra antes de volver a pagar. El cargo se busca por su movimiento: si el pago ha
     * cambiado de día, es otro. Si ese cargo ya lo ha pagado otro dispositivo, no se toca: solo se borra el movimiento que quedaba.
     */
    suspend fun undo(paid: PaidCharge): Unit = escritura(::sinPantalla) {
        // A medio cambiar de día el movimiento puede estar en dos cargos: primero se acaba.
        charges.firstOrNull { it.id == paid.chargeId }?.let { finishPendingMove(it.seriesId) }
        // Se quedó a medias: otro dispositivo ha podido pagar ese cargo o enlazar otra vez el movimiento.
        if (paid.movementId in undone.values) readCharges()
        val charge = charges.firstOrNull { it.transactionId == paid.movementId } ?: charges.firstOrNull { it.id == paid.chargeId && it.isPending }
        if (charge == null && paid.movementId !in undone.values) throw AppError.MovementChanged
        if (charge != null) undone[charge.id] = paid.movementId
        if (charge != null && !charge.isPending) {
            try {
                put(service.updateCharge(charge, ChargeStatus.Pending, null))
            } catch (e: AppError) {
                reloadCharges()
                // Pudo llegar y perderse la respuesta: entonces ya está pendiente.
                if (charges.none { it.id == charge.id && it.isPending }) throw e
            }
        }
        reschedule()
        service.deleteMovement(paid.movementId)
        olvidaResto(paid.movementId)
    }

    // MARK: deshacer lo último que se ha guardado (docs/decisiones/deshacer.md). Quien llama lo hace dentro de una escritura.

    /**
     * Deja por pagar los cargos que se emparejaron con [movementIds], que se van a borrar: sin su movimiento parecerían pagados.
     * Mientras tanto no se emparejan con otro pago; si no se llegan a borrar, vuelven a su cargo.
     */
    internal suspend fun releaseCharges(movementIds: Set<String>) {
        readCharges()
        for (charge in charges.filter { it.transactionId in movementIds }) {
            undone[charge.id] = charge.transactionId ?: continue
            try {
                put(service.updateCharge(charge, ChargeStatus.Pending, null))
            } catch (e: AppError) {
                reloadCharges()
                // Pudo llegar y perderse la respuesta: entonces ya está pendiente.
                if (charges.none { it.id == charge.id && it.isPending }) throw e
            }
        }
    }

    /** Esos movimientos ya no están, o se quedan porque han cambiado. */
    internal fun forgetReleased(movementIds: Set<String>) {
        movementIds.forEach(::olvidaResto)
        reschedule()
    }

    /** Los cargos ya pagados o saltados de un pago fijo, con su movimiento. */
    internal fun settledCharges(seriesId: String): Map<String, String?> =
        charges.filter { it.seriesId == seriesId && !it.isPending }.associate { it.id to it.transactionId }

    /** Falla si [saved] ha cambiado desde que se guardó, o si después se ha pagado o saltado alguno de sus cargos. */
    internal suspend fun requireUnchanged(saved: RecurringSeries, settled: Map<String, String?>) {
        readSeries()
        readCharges()
        val now = series.firstOrNull { it.id == saved.id }
        if (UndoStep.created(saved.updatedAt, now != null, now?.updatedAt) == UndoStep.Changed) throw AppError.MovementChanged
        if (settledCharges(saved.id).any { (id, movement) -> id !in settled || settled[id] != movement }) throw AppError.MovementChanged
    }

    /** Quita el pago fijo que se acaba de crear, con sus cargos. */
    internal suspend fun undo(saved: RecurringSeries) {
        service.deleteUnchanged(UndoTable.Series, saved.id, saved.updatedAt ?: throw AppError.MovementChanged)
        forgetSeries(saved.id)
    }

    private fun forgetSeries(id: String) {
        moving -= id
        turns.changed(::series, series.filter { it.id != id })
        turns.changed(::charges, charges.filter { it.seriesId != id })
        reschedule()
    }

    /**
     * Quita la aportación [saved]. Si su guardado puso [completedAt] a la meta y sin ella ya no llega al objetivo, se la quita también,
     * sobre la meta recién leída.
     */
    internal suspend fun undo(saved: GoalContribution, completedAt: String?) {
        service.deleteContribution(saved.id)
        turns.changed(::contributions, contributions.filter { it.id != saved.id })
        if (completedAt == null) return
        val turn = turns.next()
        turns.store(::goals, service.goals(household.id), turn)
        turns.store(::contributions, service.contributions(household.id), turn)
        val goal = goal(saved.goalId) ?: return
        if (goal.completedAt == completedAt && !progress(goal).isReached) save(goal.copy(completedAt = null))
    }

    /** Ese cargo no se ha cobrado (o no se va a cobrar). */
    suspend fun skip(item: PendingCharge): Unit = escritura(::sinPantalla) {
        val saved = try {
            service.updateCharge(item.charge, ChargeStatus.Skipped, null)
        } catch (e: AppError) {
            // Si otro dispositivo lo cambió antes, se recarga para que se vea lo nuevo detrás del aviso.
            reloadCharges()
            throw e
        }
        turns.changed(::charges, charges.map { if (it.id == saved.id) saved else it })
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    fun reschedule() {
        // De lo que ya se pagó antes de su día no se avisa.
        val done = settled.map { (id, due) -> ReminderPlanner.id(id, due) }.toSet()
        notifier.replaceReminders(ReminderPlanner.plan(series, today()).filter { it.id !in done }, ReminderPlanner.PREFIX)
        rescheduleHabits()
    }

    /** Recordatorio para apuntar gastos y aviso del resumen semanal, según Más opciones. */
    var habits: HabitSettings
        get() = notifier.habits
        set(value) {
            notifier.habits = value
            rescheduleHabits()
        }

    private fun rescheduleHabits() = notifier.replaceReminders(notifier.habits.plan(today()), HabitReminderPlanner.PREFIX)

    var alertsEnabled: Boolean
        get() = notifier.enabled
        set(value) {
            notifier.enabled = value
            reschedule()
        }

    var budgetAlertsEnabled: Boolean
        get() = notifier.budgetAlertsEnabled
        set(value) { notifier.budgetAlertsEnabled = value }

    /**
     * Un pago fijo sin versión ([RecurringSeries.updatedAt]) aún no se ha leído del servidor: es un alta, con el id que le dio el
     * formulario, y guardarlo otra vez con el mismo no crea otro. Con versión es un cambio sobre esa versión.
     */
    suspend fun save(item: RecurringSeries): Unit = escritura(::sinPantalla) {
        item.issue?.let { throw AppError.InvalidInput(it) }
        // Un cambio de día anterior se acaba antes de hacer otro.
        quietly { finishPendingMove(item.id) }
        // Otro dispositivo ha podido pagarlo: sin saberlo, en el día nuevo saldría por pagar. Si no se puede mirar, no se cambia.
        if (series.any { it.id == item.id && it.isOneOff && it.startDay != item.startDay }) readCharges()
        // Uno anterior a medias se acaba antes: lo que dejara por saltar ya no sería del día viejo.
        if (item.id in skipping) {
            quietly {
                readSeries()
                readCharges()
                finishSkips(item.id)
            }
        }
        val salto = rememberSkips(item)
        val cambio = rememberMove(item)
        try {
            store(item)
        } finally {
            cambio?.guardando = false
            salto?.guardando = false
        }
    }

    private suspend fun store(item: RecurringSeries) {
        val saved = try {
            withIcon(if (item.updatedAt == null) service.createRecurring(item) else service.updateRecurring(item), item.icon)
        } catch (e: AppError) {
            // Si otro dispositivo lo cambió antes, se recarga para que se vea lo nuevo detrás del aviso.
            quietly { readSeries() }
            // El cambio de día pudo llegar y perderse la respuesta: entonces ya se ve en el nuevo.
            if (item.id in moving) reloadCharges()
            quietly { finishMove(item.id) }
            quietly { finishSkips(item.id) }
            reschedule()
            throw e
        }
        Guardado.apunta(saved.id)
        val before = series.firstOrNull { it.id == saved.id }
        val collator = Collator.getInstance(com.savethemoney.android.data.Region.locale)
        turns.changed(::series, (series.filter { it.id != saved.id } + saved).sortedWith(compareBy(collator) { it.trimmedName }))
        if (saved.isOneOff && before != null && before.startDay != saved.startDay) {
            // El servidor puede haber movido ya el cargo con el pago (ORC-447): con la versión de antes no se podría tocar.
            reloadCharges()
            moveCharge(saved)
        }
        quietly { finishMove(saved.id) }
        quietly { finishSkips(saved.id) }
        forgetSettled(saved.id)
        reschedule()
    }

    /**
     * Pone el icono, que se guarda aparte, si es otro. Si falla no se pierde lo demás, que ya está guardado: [error] lo dice y se
     * puede volver a elegir.
     */
    private suspend fun withIcon(saved: RecurringSeries, icon: String?): RecurringSeries {
        if (saved.icon == icon) return saved
        return try {
            service.setRecurringIcon(saved, icon)
        } catch (_: AppError) {
            turns.changed(::error, ICON_NOT_SAVED)
            saved
        }
    }

    /** Un pago de una vez cambia de día: el cargo que esperaba en el anterior se salta, para que no salga dos veces. Nunca lanza. */
    private suspend fun moveCharge(item: RecurringSeries) {
        for (charge in charges.filter { it.seriesId == item.id }) {
            val status = when {
                charge.isPending && charge.due != item.startDay -> ChargeStatus.Skipped
                charge.status == ChargeStatus.Skipped && charge.due == item.startDay -> ChargeStatus.Pending
                else -> continue
            }
            quietly {
                val saved = service.updateCharge(charge, status, null)
                turns.changed(::charges, charges.map { if (it.id == saved.id) saved else it })
            }
        }
    }

    /**
     * Si [item] va a cambiar de día un pago de una vez que ya tiene su cargo, pagado o esperando, lo apunta en [moving]. Antes de
     * guardar: puede llegar y perderse la respuesta.
     */
    private fun rememberMove(item: RecurringSeries): CambioDeDia? {
        val old = series.firstOrNull { it.id == item.id } ?: return null
        val chargeId = moving[old.id]?.chargeId ?: run {
            if (!old.isOneOff || old.startDay == item.startDay) return null
            charges.firstOrNull { it.seriesId == old.id && it.due == old.startDay && it.status != ChargeStatus.Skipped }?.id ?: return null
        }
        return CambioDeDia(chargeId).also { moving[old.id] = it }
    }

    /**
     * Si el pago de una vez que cambia de día ya estaba pagado, lo sigue estando en el nuevo, con su mismo movimiento; si
     * no, su cargo del día viejo se salta. Si falla a mitad, lanza y sigue en [moving]: cada paso se puede repetir.
     */
    private suspend fun finishMove(seriesId: String) {
        val paid = moving[seriesId]?.let { cambio -> charges.firstOrNull { it.id == cambio.chargeId } }
        val item = series.firstOrNull { it.id == seriesId }
        if (item == null || !item.isOneOff || paid == null || paid.status == ChargeStatus.Skipped) {
            moving -= seriesId
            return
        }
        // Ya está en su día, o el cambio llegó y aún no se ha leído: lo quita [forgetSettled].
        if (paid.due == item.startDay) return
        if (paid.isPending) {
            moveCharge(item)
            if (charges.any { it.id == paid.id && it.isPending }) throw AppError.Network
            moving -= seriesId
            return
        }
        fun stored() = charges.firstOrNull { it.seriesId == item.id && it.due == item.startDay }
        if (stored() == null) {
            val new = RecurringCharge(householdId = item.householdId, seriesId = item.id, dueOn = item.startDay.toString(), amountMinor = paid.amountMinor)
            val created = service.createCharges(listOf(new))
            // Vacío: ya estaba creado, y hay que leerlo.
            if (created.isEmpty()) reloadCharges() else turns.changed(::charges, charges + created)
        }
        val moved = stored() ?: throw AppError.Network
        if (moved.status != ChargeStatus.Confirmed) put(service.updateCharge(moved, ChargeStatus.Confirmed, paid.transactionId))
        put(service.updateCharge(paid, ChargeStatus.Skipped, null))
        moving -= seriesId
    }

    /**
     * Si [item] cambia de día un pago que se repite igual, apunta en [skipping] qué se salta ([DayChange]). Antes, vuelve a
     * leer los cargos: otro dispositivo ha podido pagarlo. Si no se pueden leer, lanza y no se cambia.
     */
    private suspend fun rememberSkips(item: RecurringSeries): Salto? {
        val old = series.firstOrNull { it.id == item.id } ?: return null
        if (old.isOneOff || item.isOneOff || old.recurrence != item.recurrence || old.startDay == item.startDay) return null
        readCharges()
        val skips = DayChange.skips(old, item, charges, today()).takeIf { !it.isEmpty } ?: return null
        return Salto(item.startsOn.take(10), item.recurrence, skips).also { skipping[item.id] = it }
    }

    /**
     * Acaba el cambio de día de un pago que se repite: primero deja por pagar el día nuevo de lo que estaba por pagar, y
     * después apunta y salta lo que toca. La base no deja apuntar uno saltado: se crea y después se salta. Mientras la serie no
     * esté en el día nuevo, no hace nada. Si falla a mitad, lanza y sigue en [skipping]: cada paso se puede repetir, y mientras
     * tanto sale un pago de más, nunca uno de menos.
     */
    private suspend fun finishSkips(seriesId: String) {
        val salto = skipping[seriesId] ?: return
        val item = series.firstOrNull { it.id == seriesId }
        if (item == null) {
            skipping -= seriesId
            return
        }
        if (!salto.reached(item)) return
        fun stored(day: LocalDate) = charges.firstOrNull { it.seriesId == seriesId && it.due == day }
        for (charge in salto.skips.reopen.mapNotNull { id -> charges.firstOrNull { it.id == id } }) {
            if (charge.status == ChargeStatus.Skipped) put(service.updateCharge(charge, ChargeStatus.Pending, null))
        }
        val new = (salto.skips.open + salto.skips.days).filter { stored(it) == null }.map { due ->
            val amount = item.amountOn(due)
            RecurringCharge(
                householdId = item.householdId, seriesId = item.id, dueOn = due.toString(),
                amountMinor = if (item.kind == RecurringKind.Income) amount else -amount,
            )
        }
        if (new.isNotEmpty()) {
            val created = service.createCharges(new)
            // Si otro dispositivo creó alguno a la vez, se vuelven a leer.
            if (created.size < new.size) readCharges() else turns.changed(::charges, charges + created)
        }
        val toSkip = salto.skips.days.map { stored(it) ?: throw AppError.Network } + salto.skips.charges.mapNotNull { id -> charges.firstOrNull { it.id == id } }
        // Lo que otro dispositivo ya ha pagado o saltado no se toca.
        for (charge in toSkip.filter { it.isPending }) put(service.updateCharge(charge, ChargeStatus.Skipped, null))
        skipping -= seriesId
        reschedule()
    }

    /** Quita de [moving] un pago que está en el día de su cargo. Solo con la serie recién leída o guardada. */
    private fun forgetSettled(seriesId: String) {
        val paid = moving[seriesId]?.let { cambio -> charges.firstOrNull { it.id == cambio.chargeId } } ?: return
        if (series.any { it.id == seriesId && it.startDay == paid.due }) moving -= seriesId
    }

    /**
     * Acaba el cambio de día que [seriesId] tuviera a medias. false si no había ninguno; lanza si no puede. Se vuelve a leer todo: si
     * se perdió la respuesta, aquí la serie sigue en el día viejo.
     */
    private suspend fun finishPendingMove(seriesId: String): Boolean {
        if (seriesId !in moving) return false
        readSeries()
        reloadCharges()
        finishMove(seriesId)
        return true
    }

    /**
     * Los pagos fijos que crea una importación CSV, en una sola escritura: salir de la pantalla a mitad no deja de guardar
     * los que faltan. Para en el primero que falla, como guardarlos uno a uno.
     */
    suspend fun save(items: List<RecurringSeries>): Unit = escritura(::sinPantalla) { items.forEach { save(it) } }

    suspend fun delete(item: RecurringSeries): Unit = escritura(::sinPantalla) {
        service.deleteRecurring(item.id)
        forgetSeries(item.id)
    }

    /**
     * Una meta sin versión ([Goal.updatedAt]) aún no se ha leído del servidor: es un alta, con el id que le dio el formulario,
     * y guardarla otra vez con el mismo no crea otra. Con versión es un cambio sobre esa versión.
     */
    suspend fun save(goal: Goal): Unit = escritura(::sinPantalla) {
        goal.issue?.let { throw AppError.InvalidInput(it) }
        val saved = try {
            if (goal.updatedAt == null) service.createGoal(goal) else service.updateGoal(goal)
        } catch (e: AppError) {
            // Si otro dispositivo la cambió antes, se recarga para que se vea lo nuevo detrás del aviso.
            reloadGoals()
            throw e
        }
        Guardado.apunta(saved.id)
        turns.changed(::goals, if (goals.any { it.id == saved.id }) goals.map { if (it.id == saved.id) saved else it } else goals + saved)
    }

    /** Tras una escritura que ha fallado. Nunca lanza: si también falla, se queda lo que había. */
    private suspend fun reloadGoals() = quietly {
        val turn = turns.next()
        val newGoals = service.goals(household.id)
        val newContributions = service.contributions(household.id)
        turns.store(::goals, newGoals, turn)
        turns.store(::contributions, newContributions, turn)
    }

    suspend fun delete(goal: Goal): Unit = escritura(::sinPantalla) {
        service.deleteGoal(goal.id)
        turns.changed(::goals, goals.filter { it.id != goal.id })
        turns.changed(::contributions, contributions.filter { it.goalId != goal.id })
    }

    /** [id] lo da el formulario, uno por formulario: apuntarla otra vez con el mismo no la duplica. */
    suspend fun contribute(amount: Long, goal: Goal, day: LocalDate, note: String?, id: String = ""): Unit = escritura(::sinPantalla) {
        val item = GoalContribution(id, household.id, goal.id, amount, day.toString(), note?.trim()?.ifEmpty { null })
        item.issue?.let { throw AppError.InvalidInput(it) }
        val saved = try {
            service.addContribution(item)
        } catch (e: AppError) {
            // Puede que ya estuviera guardada con otros datos: se recarga para que se vea detrás del aviso.
            reloadGoals()
            throw e
        }
        turns.changed(::contributions, (contributions.filter { it.id != saved.id } + saved).sortedByDescending { it.madeOn })
        // Al llegar al objetivo, se marca como conseguida. Sobre la meta que hay cargada ahora, no la del formulario: solo se
        // le pone la fecha, así que no pisa nada de lo que otro dispositivo haya cambiado.
        val current = goals.firstOrNull { it.id == goal.id } ?: goal
        if (progress(current).isReached && current.completedAt == null) save(current.copy(completedAt = Instant.now().toString()))
    }

    suspend fun delete(contribution: GoalContribution): Unit = escritura(::sinPantalla) {
        service.deleteContribution(contribution.id)
        turns.changed(::contributions, contributions.filter { it.id != contribution.id })
    }

    companion object {
        const val ICON_NOT_SAVED = "El pago se ha guardado, pero su icono no. Vuelve a elegirlo."
    }
}
