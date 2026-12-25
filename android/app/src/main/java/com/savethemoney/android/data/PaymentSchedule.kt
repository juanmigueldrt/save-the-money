package com.savethemoney.android.data

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

// Qué pasa con cada pago fijo de un mes o una semana: pagado, por pagar o vencido (docs/decisiones/pagos.md).

enum class PaymentStatus {
    /** Confirmado: tiene su movimiento. */
    Paid,

    /** Vence hoy o en los próximos días ([PaymentSchedule.SOON_DAYS]). */
    Due,

    /** Vence más adelante. */
    Scheduled,

    /** Su día pasó y nadie lo ha confirmado. */
    Overdue,

    /** Su día pasó, pero no se le pide confirmación: no se sabe si se pagó. */
    Past,
}

/** Lo que se marca en un día del calendario. */
enum class DayMark { None, Other, Paid, Due, Overdue }

/** Un cargo de un pago fijo en su día. [amount] con signo: negativo si sale dinero. [charge]: su fila en el servidor, si ya la tiene. */
data class ScheduledPayment(
    val series: RecurringSeries,
    val due: LocalDate,
    val amount: Long,
    val status: PaymentStatus,
    val charge: RecurringCharge? = null,
) {
    val id: String get() = "${series.id}|$due"
    val isExpense: Boolean get() = series.kind != RecurringKind.Income

    /** Se puede marcar como pagado (o cobrado). */
    val isOpen: Boolean get() = status == PaymentStatus.Due || status == PaymentStatus.Scheduled || status == PaymentStatus.Overdue
}

class PaymentSchedule(private val series: List<RecurringSeries>, private val charges: List<RecurringCharge>, private val today: LocalDate) {
    private val byId = series.associateBy { it.id }
    private val byDay = charges.associateBy { it.seriesId to it.due }

    /**
     * Los cargos entre dos fechas, ambas incluidas, por día, de mayor a menor gasto y por nombre. Un cargo ya apuntado manda sobre
     * lo previsto: vale su importe y sale aunque el pago fijo se archivara o cambiara después. Los saltados no salen.
     */
    fun between(from: LocalDate, through: LocalDate): List<ScheduledPayment> {
        val known = charges.filter { it.status != ChargeStatus.Skipped && !it.due.isBefore(from) && !it.due.isAfter(through) }
            .mapNotNull { c -> byId[c.seriesId]?.let { ScheduledPayment(it, c.due, c.amountMinor, status(it, c.due, c), c) } }
        val expected = series.filter { !it.isArchived }.flatMap { s ->
            s.occurrences(from, through).filter { (s.id to it) !in byDay }.map { due ->
                val amount = s.amountOn(due)
                ScheduledPayment(s, due, if (s.kind == RecurringKind.Income) amount else -amount, status(s, due, null))
            }
        }
        return (known + expected).sortedWith(compareBy({ it.due }, { it.amount }, { it.series.trimmedName }))
    }

    private fun status(s: RecurringSeries, due: LocalDate, charge: RecurringCharge?): PaymentStatus = when {
        charge?.status == ChargeStatus.Confirmed -> PaymentStatus.Paid
        due.isBefore(today) -> if (charge != null || PendingCharges.asks(s, due, today)) PaymentStatus.Overdue else PaymentStatus.Past
        due.isAfter(today.plusDays(SOON_DAYS)) -> PaymentStatus.Scheduled
        else -> PaymentStatus.Due
    }

    /** Los gastos vencidos de antes de [day]. */
    private fun overdueBefore(day: LocalDate): List<ScheduledPayment> {
        val first = charges.filter { it.isPending }.minOfOrNull { it.due } ?: day
        val from = minOf(first, today.minusDays(PendingCharges.LOOKBACK_DAYS))
        return between(from, day.minusDays(1)).filter { it.isExpense && it.status == PaymentStatus.Overdue }
    }

    /** Todo lo vencido hasta hoy. */
    val overdue: List<ScheduledPayment> get() = overdueBefore(today)

    /**
     * El próximo cargo de [item] sin pagar ni saltar, desde hoy; nulo si no le queda ninguno. Es la única cuenta de «el siguiente»:
     * [RecurringSeries.nextDue] solo mira el calendario, y con ella sale lo ya pagado (ORC-513).
     */
    fun nextDue(item: RecurringSeries): LocalDate? {
        // Un cargo pendiente cuenta aunque su día ya no sea de la serie.
        val stored = charges.filter { it.seriesId == item.id && it.isPending && !it.due.isBefore(today) }.minOfOrNull { it.due }
        var due = if (item.isArchived) null else item.nextDue(today)
        while (due != null && (item.id to due) in byDay) due = item.nextDue(due.plusDays(1))
        return listOfNotNull(stored, due).minOrNull()
    }

    /** El próximo gasto por pagar, desde hoy y hasta dentro de un año. */
    val next: ScheduledPayment? get() {
        val first = series.filter { it.kind != RecurringKind.Income }.mapNotNull(::nextDue).minOrNull()?.takeIf { !it.isAfter(today.plusYears(1)) }
        return first?.let { day -> between(day, day).firstOrNull { it.isExpense && it.isOpen } }
    }

    /** Lo que suman al mes las series de ese tipo ([monthlyTotal]), con la oferta si el próximo cargo por pagar aún la lleva. */
    fun monthlyTotal(kind: RecurringKind): Long = series.monthlyTotal(kind, today, ::nextDue)

    /** Lo que queda por pagar (o cobrar) en los próximos 12 meses de las series activas de esos tipos, cada cargo con su precio. */
    fun yearlyTotal(kinds: Set<RecurringKind>): Long =
        between(today, today.plusMonths(12).minusDays(1)).filter { it.isOpen && !it.series.isArchived && it.series.kind in kinds }.sumOf { abs(it.amount) }

    /** Un mes entero. El mes en curso arrastra lo que venció antes y sigue sin pagar. */
    fun month(month: YearMonth): Payments {
        val own = between(month.atDay(1), month.atEndOfMonth())
        return Payments((if (month == YearMonth.from(today)) overdueBefore(month.atDay(1)) else emptyList()) + own)
    }

    fun week(monday: LocalDate) = Payments(between(monday, monday.plusDays(6)))

    companion object {
        /** Hasta cuántos días antes un pago deja de ser «Programado» y pasa a «Vence». */
        const val SOON_DAYS = 6L
    }
}

/** Los pagos de un periodo, en orden. Los totales son de gastos y van en negativo. */
data class Payments(val all: List<ScheduledPayment>) {
    val open: List<ScheduledPayment> get() = all.filter { it.isExpense && it.isOpen }
    val paid: List<ScheduledPayment> get() = all.filter { it.isExpense && it.status == PaymentStatus.Paid }
    val income: List<ScheduledPayment> get() = all.filter { !it.isExpense }
    val openTotal: Long get() = open.sumOf { it.amount }
    val paidTotal: Long get() = paid.sumOf { it.amount }

    fun on(day: LocalDate): List<ScheduledPayment> = all.filter { it.due == day }

    /** La marca del día: gana lo que más urge. Un ingreso, o un gasto que no se sabe si se pagó, solo lleva un punto. */
    fun mark(day: LocalDate): DayMark {
        val today = on(day)
        val expenses = today.filter { it.isExpense }
        return when {
            expenses.any { it.status == PaymentStatus.Overdue } -> DayMark.Overdue
            expenses.any { it.isOpen } -> DayMark.Due
            expenses.any { it.status == PaymentStatus.Paid } -> DayMark.Paid
            today.isNotEmpty() -> DayMark.Other
            else -> DayMark.None
        }
    }
}
