package com.savethemoney.android.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Lo que se salta al cambiar de día un pago que se repite (ORC-491). [days]: días nuevos sin cargo, que se apuntan y se saltan.
 * [charges]: ids de cargos pendientes que se saltan.
 */
data class DayChangeSkips(val days: List<LocalDate> = emptyList(), val charges: List<String> = emptyList()) {
    val isEmpty: Boolean get() = days.isEmpty() && charges.isEmpty()
}

/** Cada periodo, un solo pago (docs/decisiones/pagos.md, `testdata/vectors/day_change.json`). */
object DayChange {
    /**
     * [before] pasa a [after] con los cargos [charges] (de todas las series). Si cambia cómo se repite, o es de una vez, no se
     * salta nada. Los cargos viejos son los que no caen en un día de [after].
     */
    fun skips(before: RecurringSeries, after: RecurringSeries, charges: List<RecurringCharge>): DayChangeSkips {
        if (before.id != after.id || before.isOneOff || after.isOneOff) return DayChangeSkips()
        if (before.recurrence != after.recurrence || before.startDay == after.startDay) return DayChangeSkips()
        val own = charges.filter { it.seriesId == after.id }
        val byDay = own.associateBy { it.due }
        val old = own.filter { after.occurrences(it.due, it.due).isEmpty() }
        val unit = after.unit
        // Los días nuevos que tapa un cargo pagado: los de su periodo y, si se repite de lejos en lejos, el de justo antes.
        val covered = sortedSetOf<LocalDate>()
        for (paid in old.filter { it.status == ChargeStatus.Confirmed }) {
            val start = periodStart(paid.due, unit)
            covered += after.occurrences(start, periodEnd(start, unit))
            if (spaced(after.recurrence)) {
                covered += after.occurrences(before(paid.due, after.recurrence), paid.due.minusDays(1)).filter { closeBefore(it, paid.due, after.recurrence) }
            }
        }
        val days = covered.filter { byDay[it] == null }
        val skipped = covered.mapNotNull { day -> byDay[day]?.takeIf { it.isPending }?.id }.toMutableList()
        // Sin nada pagado en el periodo: el viejo pendiente se salta y queda el nuevo, si hay uno que no esté tapado.
        for ((start, inPeriod) in old.groupBy { periodStart(it.due, unit) }) {
            if (inPeriod.any { it.status == ChargeStatus.Confirmed }) continue
            if (after.occurrences(start, periodEnd(start, unit)).none { it !in covered }) continue
            skipped += inPeriod.filter { it.isPending }.map { it.id }
        }
        return DayChangeSkips(days, skipped.distinct())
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

    /** Un intervalo antes de [day]: más atrás no puede haber un día nuevo a menos de medio intervalo. */
    private fun before(day: LocalDate, r: Recurrence): LocalDate = when (r.unit) {
        RecurrenceUnit.Week -> day.minusDays(7L * r.every)
        RecurrenceUnit.Month -> day.minusMonths(r.every.toLong())
        RecurrenceUnit.Year -> day.minusYears(r.every.toLong())
    }

    /** [day] cae antes de [paid] a menos de medio intervalo, contado de [day] al siguiente día de cargo. */
    private fun closeBefore(day: LocalDate, paid: LocalDate, r: Recurrence): Boolean =
        2 * ChronoUnit.DAYS.between(day, paid) < ChronoUnit.DAYS.between(day, r.occurrence(1, day))
}
