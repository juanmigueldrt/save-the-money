package com.savethemoney.android.data

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

// Comparar: lo gastado (o ingresado) este mes frente al anterior (docs/decisiones/comparar.md).

/**
 * El mes del hogar hasta hoy frente al anterior hasta el mismo día, con las cifras de Informes ([SpendingReport] y
 * [ReportPeriod.previousRange]), y los dos por semanas.
 */
class MonthComparison(movements: List<Movement>, categories: List<BudgetCategory>, today: LocalDate, val kind: ReportKind, monthStartDay: Int = 1) {
    /**
     * Una semana del mes: los días 1 a 7, 8 a 14, 15 a 21 y desde el 22 hasta que acaba, contados desde que empieza el mes del
     * hogar. [start] y [end] son del mes en curso. [previous] es la semana entera del anterior; [current], lo que va, o nulo si
     * aún no ha empezado.
     */
    data class Week(val start: LocalDate, val end: LocalDate, val previous: Long, val current: Long?)

    /** Una categoría que cambia: lo de este mes y cuánto más (o menos) que en el anterior. */
    data class Change(val id: String, val category: BudgetCategory?, val title: String, val amount: Long, val difference: Long)

    val month: YearMonth = monthContaining(today, monthStartDay)
    val previousMonth: YearMonth = month.minusMonths(1)

    private val current = report(movements, categories, ReportPeriod.ThisMonth.range(today, monthStartDay), monthStartDay)
    private val previous = report(movements, categories, ReportPeriod.ThisMonth.previousRange(today, monthStartDay), monthStartDay)

    val range: ClosedRange<LocalDate> get() = current.range
    val previousRange: ClosedRange<LocalDate> get() = previous.range
    val total: Long get() = current.total
    val previousTotal: Long get() = previous.total
    val difference: Long get() = current.change(previous).first

    /** Nulo si en el anterior no había nada con lo que comparar. */
    val percent: Long? get() = current.change(previous).second

    val weeks: List<Week>

    /** Las [MAX_CHANGES] categorías que más cambian, hacia arriba o hacia abajo, de la que más sube a la que más baja. */
    val changes: List<Change>

    init {
        val now = month.period(monthStartDay)
        val before = previousMonth.period(monthStartDay)
        val whole = report(movements, categories, before, monthStartDay)
        weeks = (0L until WEEKS).map { i ->
            val last = i == WEEKS - 1
            val start = now.start.plusDays(i * 7)
            val end = if (last) now.endInclusive else start.plusDays(6)
            val from = before.start.plusDays(i * 7)
            val through = if (last) before.endInclusive else from.plusDays(6)
            Week(start, end, whole.between(from, through), if (start.isAfter(today)) null else current.between(start, end))
        }

        val then = previous.byCategory.associateBy { it.id }
        val here = current.byCategory.associateBy { it.id }
        changes = (here.keys + then.keys).map { id ->
            val row = here[id] ?: then.getValue(id)
            val amount = here[id]?.amount ?: 0
            Change(id, row.category, row.title, amount, amount - (then[id]?.amount ?: 0))
        }.filter { it.difference != 0L }
            .sortedWith(compareByDescending<Change> { abs(it.difference) }.thenBy { it.title }).take(MAX_CHANGES)
            .sortedWith(compareByDescending<Change> { it.difference }.thenBy { it.title })
    }

    private fun report(movements: List<Movement>, categories: List<BudgetCategory>, range: ClosedRange<LocalDate>, monthStartDay: Int) =
        SpendingReport(movements, categories, range, kind, monthStartDay = monthStartDay)

    private fun SpendingReport.between(from: LocalDate, through: LocalDate): Long = byDay.filterKeys { it in from..through }.values.sum()

    companion object {
        const val WEEKS = 4L
        const val MAX_CHANGES = 3
    }
}
