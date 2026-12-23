package com.savethemoney.android.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.YearMonth

// Juntas: ahorro en grupo (docs/decisiones/juntas.md). Un apunte privado de quien lo escribe: la app no mueve dinero.

@Serializable
enum class CircleKind {
    /** Bote común: varias personas ahorran para un mismo objetivo. Aquí solo se lleva la parte propia. */
    @SerialName("pot") Pot,

    /** Por turnos: cada persona pone lo mismo y cada vez cobra una. */
    @SerialName("rotating") Rotating,
}

/** Cada cuánto se aporta o cambia el turno. */
@Serializable
enum class CircleCadence(val recurrence: Recurrence) {
    @SerialName("week") Week(Recurrence(1, RecurrenceUnit.Week)),

    /** «15 días»: cada dos semanas, para que caiga siempre el mismo día de la semana. */
    @SerialName("fortnight") Fortnight(Recurrence(2, RecurrenceUnit.Week)),
    @SerialName("month") Month(Recurrence()),
}

/** Una junta. Los nombres de [turns] los escribe quien la crea: no son usuarios y no se les avisa. */
@Serializable
data class SavingsCircle(
    val id: String,
    @SerialName("household_id") val householdId: String,
    val name: String,
    /** No cambia después de crearla. */
    val kind: CircleKind,
    val cadence: CircleCadence = CircleCadence.Month,
    /** Primer aporte previsto o primer turno. */
    @SerialName("starts_on") val startsOn: String,
    /** Bote común: «Tu parte», lo que pone esta persona en total. */
    @SerialName("my_target_minor") val myTargetMinor: Long? = null,
    /** Bote común: cuántas personas son, si se ha dicho. */
    val people: Int? = null,
    /** Por turnos: lo que pone cada persona en cada turno. */
    @SerialName("contribution_minor") val contributionMinor: Long? = null,
    /** Por turnos: los nombres en orden de cobro, también el hueco propio. */
    val turns: List<String>? = null,
    /** Por turnos: cuál es el propio, desde 1. */
    @SerialName("my_turn") val myTurn: Int? = null,
    /** Por turnos: el día en que se dijo «Ya lo he recibido». */
    @SerialName("payout_received_on") val payoutReceivedOn: String? = null,
    val note: String? = null,
    @SerialName("archived_at") val archivedAt: String? = null,
    /** Versión de la fila: el `updated_at` del servidor tal cual llegó (como [Movement.updatedAt]). Se devuelve igual al cambiarla. */
    @SerialName("updated_at") val updatedAt: String? = null,
) {
    val trimmedName: String get() = name.trim()
    val startDay: LocalDate get() = LocalDate.parse(startsOn.take(10))
    val isArchived: Boolean get() = archivedAt != null
    val receivedDay: LocalDate? get() = payoutReceivedOn?.let { LocalDate.parse(it.take(10)) }

    /** Cuántas personas son, en las dos formas. */
    val peopleCount: Int? get() = if (kind == CircleKind.Rotating) turns?.size else people

    /** Como se guarda: sin espacios de más y sin una nota vacía. */
    val clean: SavingsCircle get() = copy(name = trimmedName, turns = turns?.map { it.trim() }, note = note?.trim()?.ifEmpty { null })

    /** Las reglas de la tabla, dichas antes de mandarla. */
    val issue: String? get() {
        val names = turns.orEmpty()
        return when {
            trimmedName.isEmpty() -> "Ponle un nombre a la junta."
            // Como `length` en el servidor: cuenta letras, no unidades UTF-16.
            trimmedName.letters > MAX_NAME -> "El nombre puede tener como mucho $MAX_NAME letras."
            (note?.trim()?.letters ?: 0) > MAX_NOTE -> "La nota puede tener como mucho $MAX_NOTE letras."
            kind == CircleKind.Pot && (myTargetMinor ?: 0) <= 0 -> "Indica cuánto pones tú en total."
            kind == CircleKind.Pot && people != null && people !in PEOPLE -> WRONG_PEOPLE
            kind == CircleKind.Pot -> null
            (contributionMinor ?: 0) <= 0 -> "Indica cuánto pone cada persona."
            names.size !in PEOPLE -> WRONG_PEOPLE
            names.any { it.isBlank() } -> "Falta el nombre de alguna persona."
            names.any { it.trim().letters > MAX_PERSON } -> "Cada nombre puede tener como mucho $MAX_PERSON letras."
            (myTurn ?: 0) !in 1..names.size -> "Indica cuál es tu turno."
            else -> null
        }
    }

    companion object {
        const val MAX_NAME = 60
        const val MAX_PERSON = 40
        const val MAX_NOTE = 500
        val PEOPLE = 2..50
        private const val WRONG_PEOPLE = "Una junta es de 2 a 50 personas."
        private val String.letters: Int get() = codePointCount(0, length)
    }
}

/** Lo que esta persona ha puesto en una junta. No se cambia: se apunta o se borra. */
@Serializable
data class CircleContribution(
    val id: String,
    @SerialName("household_id") val householdId: String,
    @SerialName("circle_id") val circleId: String,
    @SerialName("amount_minor") val amountMinor: Long,
    @SerialName("made_on") val madeOn: String,
) {
    val day: LocalDate get() = LocalDate.parse(madeOn.take(10))
    val issue: String? get() = if (amountMinor <= 0) "Escribe un importe mayor que cero." else null
}

/** Cómo va una junta hoy: lo puesto, lo que falta y, por turnos, a quién le toca. */
class CircleProgress(val circle: SavingsCircle, contributions: List<CircleContribution>, private val today: LocalDate) {
    /** Los aportes propios, el último primero. */
    val contributions: List<CircleContribution> = contributions.filter { it.circleId == circle.id }
        .sortedWith(compareByDescending<CircleContribution> { it.day }.thenBy { it.id })
    val put: Long = this.contributions.sumOf { it.amountMinor }

    private val names = circle.turns.orEmpty()
    private val each = circle.contributionMinor ?: 0

    /** Lo que pone esta persona en total: «Tu parte» o su aporte en cada turno. */
    val target: Long = if (circle.kind == CircleKind.Pot) circle.myTargetMinor ?: 0 else each * names.size
    val remaining: Long = maxOf(0, target - put)
    val isComplete: Boolean = remaining == 0L

    val fraction: Float = if (target > 0) (put.toDouble() / target).coerceIn(0.0, 1.0).toFloat() else 0f

    /** Hacia abajo: 100 solo cuando está todo. */
    val percent: Int = if (target > 0) minOf(100, put * 100 / target).toInt() else 0

    /** El día del turno o del aporte previsto número [n], desde 1. */
    fun turnDay(n: Int): LocalDate = circle.cadence.recurrence.occurrence(n - 1, circle.startDay)

    // Bote común.

    /** El próximo aporte previsto: el primero desde hoy, salvo que hoy ya se haya aportado. Nulo si ya está todo. */
    val nextDay: LocalDate? = if (circle.kind != CircleKind.Pot || isComplete) null else {
        val last = this.contributions.firstOrNull()?.day
        generateSequence(1) { it + 1 }.map(::turnDay).first { !it.isBefore(today) && !(it == today && last == today) }
    }

    // Por turnos.

    /** Lo que cobra cada persona en su turno. */
    val payout: Long = each * names.size

    /** El turno en curso, desde 1; 0 si no ha empezado. Cada turno dura hasta el día antes del siguiente. */
    val currentTurn: Int = (1..names.size).count { !turnDay(it).isAfter(today) }

    /** El último día del turno en curso. */
    val turnEnds: LocalDate? = if (currentTurn == 0) null else turnDay(currentTurn + 1).minusDays(1)

    /** Ya ha pasado el último turno. */
    val isFinished: Boolean = circle.kind == CircleKind.Rotating && names.isNotEmpty() && turnEnds?.isBefore(today) == true

    val myTurn: Int = circle.myTurn ?: 0
    val myDay: LocalDate? = if (myTurn > 0) turnDay(myTurn) else null

    /** Quién cobra ahora, según el orden apuntado. */
    val collector: String? = if (currentTurn == 0 || isFinished) null else names[currentTurn - 1].trim()

    /** El turno en curso es el de este mes, para poder decir «este mes». */
    val isThisMonth: Boolean = circle.cadence == CircleCadence.Month && currentTurn > 0 && YearMonth.from(turnDay(currentTurn)) == YearMonth.from(today)
    val isMyTurn: Boolean = !isFinished && currentTurn > 0 && currentTurn == myTurn

    /** Ha llegado el turno propio y aún no se ha dicho que se recibió. */
    val awaitsPayout: Boolean = myDay?.isAfter(today) == false && circle.payoutReceivedOn == null

    /** Lo que debería estar puesto ya y no lo está, contando el turno en curso. */
    val due: Long = maxOf(0, each * currentTurn - put)

    /** Lo que falta de turnos anteriores al que está en curso. */
    val late: Long = maxOf(0, each * (if (isFinished) names.size else maxOf(0, currentTurn - 1)) - put)

    /**
     * Lo que se propone aportar. Bote común: lo mismo que la última vez, sin pasarse de lo que falta (nulo si es la primera).
     * Por turnos: lo que se debe ya o, si está al día, el aporte de un turno. Nulo si ya está todo.
     */
    val suggested: Long? = when {
        isComplete -> null
        circle.kind == CircleKind.Pot -> this.contributions.firstOrNull()?.let { minOf(it.amountMinor, remaining) }
        else -> minOf(if (due > 0) due else each, remaining)
    }
}

/** Las juntas sin archivar, en el orden en que se enseñan: primero las que siguen en marcha, y luego por nombre. */
fun List<SavingsCircle>.active(contributions: List<CircleContribution>, today: LocalDate): List<CircleProgress> =
    filter { !it.isArchived }.map { CircleProgress(it, contributions, today) }.sortedWith(
        compareBy<CircleProgress> { if (it.circle.kind == CircleKind.Pot) it.isComplete else it.isFinished && !it.awaitsPayout }
            .thenBy { it.circle.trimmedName.lowercase() }.thenBy { it.circle.id },
    )
