package com.savethemoney.android.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.util.Locale

// Dinero prestado: «Me deben» y «Debo» (docs/decisiones/prestamos.md). Un apunte privado de quien lo escribe.

@Serializable
enum class LoanDirection {
    /** Me deben: presté yo. */
    @SerialName("owed_to_me") OwedToMe,

    /** Debo: me prestaron. */
    @SerialName("i_owe") IOwe,
}

enum class LoanStatus {
    /** Devuelto: tiene su día. */
    Settled,

    /** Su fecha acordada ya pasó. */
    Overdue,

    /** Su fecha acordada es hoy o llega en los próximos días ([Loan.SOON_DAYS]). */
    Due,

    /** Le queda más, o no se acordó fecha. */
    Pending,
}

/** Un préstamo. [person] es solo un nombre escrito a mano: no es un usuario y no se le avisa. */
@Serializable
data class Loan(
    val id: String,
    @SerialName("household_id") val householdId: String,
    val direction: LoanDirection,
    val person: String,
    @SerialName("amount_minor") val amountMinor: Long,
    @SerialName("lent_on") val lentOn: String,
    @SerialName("due_on") val dueOn: String? = null,
    /** Avisar el día antes de la fecha acordada. */
    val remind: Boolean = false,
    /** Día en que se devolvió; nulo si sigue pendiente. */
    @SerialName("settled_on") val settledOn: String? = null,
    val note: String? = null,
    /** Versión de la fila: el `updated_at` del servidor tal cual llegó (como [Movement.updatedAt]). Se devuelve igual al cambiarla. */
    @SerialName("updated_at") val updatedAt: String? = null,
) {
    val trimmedPerson: String get() = person.trim()
    val lentDay: LocalDate get() = LocalDate.parse(lentOn.take(10))
    val dueDay: LocalDate? get() = dueOn?.let { LocalDate.parse(it.take(10)) }
    val settledDay: LocalDate? get() = settledOn?.let { LocalDate.parse(it.take(10)) }
    val isSettled: Boolean get() = settledOn != null

    /** Con signo, como un movimiento: lo que me deben entrará; lo que debo saldrá. */
    val signedAmount: Long get() = if (direction == LoanDirection.OwedToMe) amountMinor else -amountMinor

    fun status(today: LocalDate): LoanStatus {
        val due = dueDay
        return when {
            isSettled -> LoanStatus.Settled
            due == null -> LoanStatus.Pending
            due.isBefore(today) -> LoanStatus.Overdue
            due.isAfter(today.plusDays(SOON_DAYS)) -> LoanStatus.Pending
            else -> LoanStatus.Due
        }
    }

    /** Las reglas de la tabla, dichas antes de mandarla. */
    val issue: String? get() {
        val due = dueDay
        val settled = settledDay
        return when {
            amountMinor <= 0 -> "Escribe un importe mayor que cero."
            trimmedPerson.isEmpty() -> "Escribe el nombre de la persona."
            // Como `length` en el servidor: cuenta letras, no unidades UTF-16.
            trimmedPerson.codePointCount(0, trimmedPerson.length) > MAX_PERSON -> "El nombre puede tener como mucho $MAX_PERSON letras."
            due != null && due.isBefore(lentDay) -> "La fecha acordada no puede ser anterior a la del préstamo."
            settled != null && settled.isBefore(lentDay) -> "La fecha del préstamo no puede ser posterior al día en que se devolvió."
            remind && due == null -> "Para recordártelo hace falta una fecha acordada."
            note != null && note.codePointCount(0, note.length) > MAX_NOTE -> "La nota es demasiado larga."
            else -> null
        }
    }

    companion object {
        const val MAX_PERSON = 60
        const val MAX_NOTE = 200

        /** Hasta cuántos días antes la fecha acordada se da por cercana. */
        const val SOON_DAYS = 14L
    }
}

/** Un lado de Prestado, «Me deben» o «Debo»: lo pendiente, lo ya devuelto y sus totales. */
class LoanBook(loans: List<Loan>, val direction: LoanDirection, private val today: LocalDate) {
    /** Lo pendiente: primero lo que antes vence; lo que no tiene fecha, al final. */
    val open: List<Loan> = loans.filter { it.direction == direction && !it.isSettled }.sortedWith(
        compareBy<Loan> { it.dueDay == null }.thenBy { it.dueDay }.thenBy { it.lentDay }.thenBy { it.trimmedPerson }.thenBy { it.id },
    )

    /** Lo ya devuelto, lo último primero. */
    val settled: List<Loan> = loans.filter { it.direction == direction && it.isSettled }.sortedWith(
        compareByDescending<Loan> { it.settledDay }.thenByDescending { it.lentDay }.thenBy { it.trimmedPerson }.thenBy { it.id },
    )

    val overdue: List<Loan> = open.filter { it.status(today) == LoanStatus.Overdue }

    /** «La próxima»: la primera con fecha que aún no ha pasado. */
    val next: Loan? = open.firstOrNull { it.dueDay?.isBefore(today) == false }

    /** Las personas de lo pendiente, en su orden y sin repetir, dé igual cómo se escriban las mayúsculas. */
    val people: List<String> = open.map { it.trimmedPerson }.distinctBy { it.lowercase(Locale.ROOT) }

    /** Lo que suma lo pendiente, sin signo. */
    val total: Long = open.sumOf { it.amountMinor }

    /** Con signo, como [Loan.signedAmount]. */
    val signedTotal: Long = open.sumOf { it.signedAmount }
}

object LoanReminders {
    const val PREFIX = "stm.loan."

    /** El día antes de la fecha acordada, a las 9:00, de lo que sigue pendiente. */
    fun plan(loans: List<Loan>, today: LocalDate, horizonDays: Long = 45, limit: Int = 10, hour: Int = 9): List<PlannedReminder> {
        val end = today.plusDays(horizonDays)
        return loans.filter { it.remind && !it.isSettled }.mapNotNull { loan ->
            val due = loan.dueDay ?: return@mapNotNull null
            val fire = due.minusDays(1)
            if (fire.isBefore(today) || fire.isAfter(end)) return@mapNotNull null
            val day = "el ${due.dayOfMonth} de ${ReminderPlanner.MESES[due.monthValue - 1]}"
            val amount = Money.format(loan.amountMinor)
            val name = loan.trimmedPerson
            val (title, body) = if (loan.direction == LoanDirection.OwedToMe) {
                "Mañana: $name te devuelve" to "Quedasteis en que te devuelve $amount $day."
            } else {
                "Mañana: devolver a $name" to "Quedasteis en que devuelves $amount $day."
            }
            PlannedReminder("$PREFIX${loan.id}.$due", fire.toString(), hour, title, body)
        }.sortedWith(compareBy({ it.fireOn }, { it.id })).take(limit)
    }
}
