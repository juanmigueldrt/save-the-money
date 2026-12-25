package com.savethemoney.android.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Lo que cambia en los cargos al cambiar de día un pago que se repite (ORC-491), en este orden: [reopen] (ids de cargos
 * saltados que vuelven a pendientes) y [open] (días nuevos ya llegados, sin cargo, que se apuntan pendientes); después [days]
 * (días nuevos sin cargo que se apuntan y se saltan) y [charges] (ids de cargos pendientes que se saltan). Si se corta en medio,
 * sale un pago de más, nunca uno de menos.
 */
data class DayChangeSkips(
    val days: List<LocalDate> = emptyList(),
    val charges: List<String> = emptyList(),
    val reopen: List<String> = emptyList(),
    val open: List<LocalDate> = emptyList(),
) {
    val isEmpty: Boolean get() = days.isEmpty() && charges.isEmpty() && reopen.isEmpty() && open.isEmpty()
}

/** Cada periodo, un solo pago, y lo que estaba por pagar se muda a su día nuevo (docs/decisiones/pagos.md, `day_change.json`). */
object DayChange {
    /**
     * [before] pasa a [after] con los cargos [charges] (de todas las series), hoy [today]. Si cambia cómo se repite, o es de
     * una vez, no cambia nada. Los cargos viejos son los que no caen en un día de [after].
     */
    fun skips(before: RecurringSeries, after: RecurringSeries, charges: List<RecurringCharge>, today: LocalDate): DayChangeSkips {
        if (before.id != after.id || before.isOneOff || after.isOneOff) return DayChangeSkips()
        if (before.recurrence != after.recurrence || before.startDay == after.startDay) return DayChangeSkips()
        val own = charges.filter { it.seriesId == after.id }
        val byDay = own.associateBy { it.due }
        val status = own.associate { it.due to it.status }.toMutableMap()
        val unit = after.unit
        fun isNew(day: LocalDate) = after.occurrences(day, day).isNotEmpty()
        val old = own.filter { !isNew(it.due) }
        // Los días nuevos que tapa un cargo pagado: los de su periodo y, si se repite de lejos en lejos, el de justo antes.
        val covered = sortedSetOf<LocalDate>()
        for (paid in old.filter { it.status == ChargeStatus.Confirmed }) {
            val start = periodStart(paid.due, unit)
            covered += after.occurrences(start, periodEnd(start, unit))
            if (spaced(after.recurrence)) {
                covered += after.occurrences(after.recurrence.occurrence(-1, paid.due), paid.due.minusDays(1)).filter { closeBefore(it, paid.due, after.recurrence) }
            }
        }
        val paidPeriods = own.filter { it.status == ChargeStatus.Confirmed }.map { periodStart(it.due, unit) }.toSet()
        // Lo que estaba por pagar antes del cambio, con cargo o sin él. Sin pedir confirmar, lo ya pasado sale «Sin confirmar»:
        // también se muda, si es de los últimos días que se miran. Un pago archivado, antes o después del cambio, solo enseña
        // los cargos que ya tiene: sus días sin cargo no cuentan, hayan llegado o no.
        val upTo = after.recurrence.occurrence(2, today)
        val archived = before.isArchived || after.isArchived
        fun shown(day: LocalDate): Boolean {
            if (archived) return false
            return !day.isBefore(today) || PendingCharges.asks(before, day, today) ||
                (!before.createsPending && !day.isBefore(maxOf(before.startDay, today.minusDays(PendingCharges.LOOKBACK_DAYS))))
        }
        val pending = old.filter { it.isPending }.map { it.due } +
            before.occurrences(before.startDay, upTo).filter { it !in byDay && !isNew(it) && shown(it) }
        val skip = covered.filter { status[it] == ChargeStatus.Pending }.toMutableList()
        val reopen = mutableListOf<String>()
        val open = mutableListOf<LocalDate>()
        for (day in pending.sorted()) {
            if (periodStart(day, unit) in paidPeriods) {
                if (status[day] == ChargeStatus.Pending) skip += day
                continue
            }
            val target = target(after, day, covered) ?: continue
            // Archivado, nadie apunta el día nuevo al llegar: si aún no ha llegado y no tiene cargo, el viejo se queda donde está.
            if (after.isArchived && target.isAfter(today) && status[target] == null) continue
            // Su día nuevo tiene que quedar por pagar; solo después se salta el viejo.
            when {
                status[target] == ChargeStatus.Skipped -> {
                    reopen += byDay.getValue(target).id
                    status[target] = ChargeStatus.Pending
                }
                // Uno que ya ha llegado solo se apunta si la serie pide confirmarlo o el viejo ya tenía su cargo: si no, «Sin confirmar».
                status[target] == null && !target.isAfter(today) && (after.createsPending || status[day] == ChargeStatus.Pending) -> {
                    open += target
                    status[target] = ChargeStatus.Pending
                }
            }
            if (status[day] == ChargeStatus.Pending) skip += day
        }
        val days = covered.filter { status[it] == null }
        val skipped = skip.distinct().mapNotNull { byDay[it]?.id }
        return DayChangeSkips(days, skipped, reopen.distinct(), open.distinct())
    }

    /**
     * El día nuevo al que se muda lo que estaba por pagar el día [day]: el de su mismo periodo y, si ahí no hay y se repite de
     * lejos en lejos, el que cae a menos de medio intervalo, antes o después. Nunca uno tapado por uno pagado.
     */
    private fun target(after: RecurringSeries, day: LocalDate, covered: Set<LocalDate>): LocalDate? {
        val start = periodStart(day, after.unit)
        after.occurrences(start, periodEnd(start, after.unit)).firstOrNull { it !in covered }?.let { return it }
        if (!spaced(after.recurrence)) return null
        val r = after.recurrence
        return after.occurrences(r.occurrence(-1, day), r.occurrence(1, day))
            .firstOrNull { it !in covered && (closeBefore(it, day, r) || closeBefore(day, it, r)) }
    }

    /** Semana de lunes a domingo si se repite por semanas; mes natural si por meses o por años. */
    private fun periodStart(day: LocalDate, unit: RecurrenceUnit): LocalDate = when (unit) {
        RecurrenceUnit.Week -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        else -> day.withDayOfMonth(1)
    }

    private fun periodEnd(start: LocalDate, unit: RecurrenceUnit): LocalDate = when (unit) {
        RecurrenceUnit.Week -> start.plusDays(6)
        else -> start.withDayOfMonth(start.lengthOfMonth())
    }

    /** Cada 2 semanas, cada 2 meses, por años o más. */
    private fun spaced(r: Recurrence): Boolean = r.unit == RecurrenceUnit.Year || r.every >= 2

    /** [day] cae antes de [later] a menos de medio intervalo, contado de [day] al siguiente día de cargo. */
    private fun closeBefore(day: LocalDate, later: LocalDate, r: Recurrence): Boolean =
        day.isBefore(later) && 2 * ChronoUnit.DAYS.between(day, later) < ChronoUnit.DAYS.between(day, r.occurrence(1, day))
}
