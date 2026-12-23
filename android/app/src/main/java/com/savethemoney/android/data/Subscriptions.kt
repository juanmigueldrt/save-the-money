package com.savethemoney.android.data

import java.text.Collator
import java.time.LocalDate

// Suscripciones: los pagos fijos de ese tipo, ordenados por lo que cuestan al mes (docs/decisiones/suscripciones.md).

enum class SubscriptionCycle { All, Monthly, Yearly }

/** Una suscripción en la lista: lo que supone al mes y su próximo cobro, si le queda alguno. */
data class Subscription(val series: RecurringSeries, val monthly: Long, val next: LocalDate?) {
    /** Se cobra una vez cada mes. */
    val isMonthly: Boolean get() = series.unit == RecurrenceUnit.Month && series.every == 1

    /** Se cobra una vez al año. */
    val isYearly: Boolean get() = (series.unit == RecurrenceUnit.Year && series.every == 1) || (series.unit == RecurrenceUnit.Month && series.every == 12)
}

/** Las suscripciones de [series] vistas el día [today]. Sin las archivadas ni las terminadas. */
class SubscriptionList(series: List<RecurringSeries>, today: LocalDate) {
    /** Las que cuentan en el total del mes ([monthlyTotal]), de más cara a más barata; a igual cuota, por nombre. */
    val ranking: List<Subscription>

    /** Las que empiezan después de este mes: aún no suman, pero están apuntadas. */
    val later: List<Subscription>

    init {
        val monthEnd = today.withDayOfMonth(today.lengthOfMonth())
        val collator = Collator.getInstance(Region.locale)
        val (future, current) = series
            .filter { it.kind == RecurringKind.Subscription && !it.isArchived && it.endDay?.isBefore(today) != true }
            .map { Subscription(it, it.monthlyAmount(today), it.nextDue(today)) }
            .partition { it.series.startDay.isAfter(monthEnd) }
        ranking = current.sortedWith(compareByDescending<Subscription> { it.monthly }.thenBy(collator) { it.series.trimmedName }.thenBy { it.series.id })
        later = future.sortedWith(compareBy<Subscription> { it.series.startDay }.thenBy(collator) { it.series.trimmedName }.thenBy { it.series.id })
    }

    val isEmpty: Boolean get() = ranking.isEmpty() && later.isEmpty()

    /** «Total al mes». */
    val monthly: Long = ranking.sumOf { it.monthly }

    /** «al año»: lo que cobrarán en los próximos 12 meses las de [ranking], las mismas que en [monthly]. */
    val yearly: Long = ranking.map { it.series }.yearlyTotal(setOf(RecurringKind.Subscription), today)

    /** La que se cobra antes. */
    val next: Subscription? = ranking.filter { it.next != null }.minByOrNull { it.next!! }

    fun ranking(cycle: SubscriptionCycle): List<Subscription> = when (cycle) {
        SubscriptionCycle.All -> ranking
        SubscriptionCycle.Monthly -> ranking.filter { it.isMonthly }
        SubscriptionCycle.Yearly -> ranking.filter { it.isYearly }
    }
}
