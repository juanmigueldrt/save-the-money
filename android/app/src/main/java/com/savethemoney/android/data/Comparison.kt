package com.savethemoney.android.data

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

// Comparar: un tramo frente al anterior, o lo que entra frente a lo que sale (docs/decisiones/comparar.md).

/** El selector: decide el tramo y los grupos de barras. */
enum class ComparisonSpan(val period: ReportPeriod) { Month(ReportPeriod.ThisMonth), Quarter(ReportPeriod.Last3Months), Year(ReportPeriod.ThisYear) }

/** El filtro: decide qué barras lleva cada grupo. */
enum class ComparisonFilter { Expense, Income, Both }

/** Si hay con qué comparar, según el primer día con datos. */
enum class ComparisonData {
    Full,

    /** Los datos empiezan en los primeros días del tramo anterior ([Comparison.GRACE_DAYS]): se compara y se dice. */
    Partial,

    /** Empiezan más tarde: compararlo daría una subida falsa. */
    NotComparable,

    /** Hace menos de un mes que hay datos, o no hay. */
    Empty,
}

/** El titular de «Los dos». */
enum class ComparisonBalance { EveryMonthMoreIn, EveryMonthMoreOut, MoreIn, MoreOut, Same, NoIncome, Nothing }

/**
 * Las cifras son las de Informes: los tramos de [ReportPeriod] y [SpendingReport]. [olderData]: hay movimientos anteriores a los
 * que vienen en [movements], así que los datos no empiezan en el primero de ellos.
 */
class Comparison(
    private val movements: List<Movement>, private val categories: List<BudgetCategory>, val today: LocalDate, val span: ComparisonSpan,
    val monthStartDay: Int = 1, olderData: Boolean = false,
) {
    /** Un grupo de barras. [start] y [end] son del tramo de ahora, enteros aunque aún no haya acabado; [months], los que abarca. */
    data class Group(val start: LocalDate, val end: LocalDate, val months: List<YearMonth>, val previousMonths: List<YearMonth>, internal val previous: ClosedRange<LocalDate>)

    /** Una categoría que cambia: lo de ahora y cuánto más (o menos) que antes. */
    data class Change(val id: String, val category: BudgetCategory?, val title: String, val amount: Long, val difference: Long)

    /** Las que no caben, sumadas. */
    data class Others(val count: Int, val amount: Long, val difference: Long)

    /** Gastos o ingresos. [current] y [previous] van por grupos; el actual es nulo si el grupo no ha llegado. */
    class Side(
        val kind: ReportKind, val total: Long, val previousTotal: Long, val current: List<Long?>, val previous: List<Long>,
        val changes: List<Change>, val others: Others?,
    ) {
        val difference: Long get() = total - previousTotal

        /** Cuánto cambia en porcentaje, sin signo y redondeado al entero. Nulo si antes no había nada. */
        val percent: Long? get() = if (previousTotal <= 0) null else (abs(difference) * 200 + previousTotal) / (2 * previousTotal)
    }

    val month: YearMonth = monthContaining(today, monthStartDay)
    val range: ClosedRange<LocalDate> = span.period.range(today, monthStartDay)
    val previousRange: ClosedRange<LocalDate> = span.period.previousRange(today, monthStartDay)
    val groups: List<Group> = when (span) {
        ComparisonSpan.Month -> weeks(month).zip(weeks(month.minusMonths(1))) { now, then ->
            Group(now.start, now.endInclusive, listOf(month), listOf(month.minusMonths(1)), then)
        }
        ComparisonSpan.Quarter -> (2L downTo 0L).map { group(listOf(month.minusMonths(it)), 3) }
        ComparisonSpan.Year -> (0..3).map { i -> group((1..3).map { YearMonth.of(month.year, i * 3 + it) }, 12) }
    }

    /** El grupo de hoy. */
    val currentGroup: Int = groups.indexOfLast { !it.start.isAfter(today) }

    val expense: Side by lazy { side(ReportKind.Expense) }
    val income: Side by lazy { side(ReportKind.Income) }

    fun side(filter: ComparisonFilter): Side = if (filter == ComparisonFilter.Income) income else expense

    /** El día del movimiento más antiguo, sin excluidos ni traspasos ni lo apuntado para más adelante. */
    val firstDay: LocalDate? = firstDay()

    val data: ComparisonData = when {
        olderData -> ComparisonData.Full
        firstDay == null || firstDay.isAfter(ReportPeriod.ThisMonth.previousRange(today, monthStartDay).endInclusive) -> ComparisonData.Empty
        !firstDay.isAfter(previousRange.start) -> ComparisonData.Full
        !firstDay.isAfter(minOf(previousRange.start.plusDays(GRACE_DAYS - 1), previousRange.endInclusive)) -> ComparisonData.Partial
        else -> ComparisonData.NotComparable
    }

    /** Ingresos menos gastos del tramo de ahora. */
    val left: Long get() = income.total - expense.total

    val balance: ComparisonBalance by lazy {
        val pairs = income.current.filterNotNull().zip(expense.current.filterNotNull())
        when {
            income.total == 0L -> if (expense.total == 0L) ComparisonBalance.Nothing else ComparisonBalance.NoIncome
            span == ComparisonSpan.Quarter && pairs.all { (entra, sale) -> entra > sale } -> ComparisonBalance.EveryMonthMoreIn
            span == ComparisonSpan.Quarter && pairs.all { (entra, sale) -> entra < sale } -> ComparisonBalance.EveryMonthMoreOut
            left > 0 -> ComparisonBalance.MoreIn
            left < 0 -> ComparisonBalance.MoreOut
            else -> ComparisonBalance.Same
        }
    }

    /** Los grupos terminados en los que sale más de lo que entra, si hay que nombrarlos. El de hoy no: aún puede llegar la nómina. */
    val moreOutGroups: List<Int> by lazy {
        if (span == ComparisonSpan.Month || balance !in setOf(ComparisonBalance.MoreIn, ComparisonBalance.MoreOut, ComparisonBalance.Same)) emptyList()
        else groups.indices.filter { groups[it].end.isBefore(today) && (expense.current[it] ?: 0) > (income.current[it] ?: 0) }
    }

    /** Días 1 a 7, 8 a 14, 15 a 21 y del 22 al final, contados desde que empieza el mes del hogar. */
    private fun weeks(month: YearMonth): List<ClosedRange<LocalDate>> {
        val whole = month.period(monthStartDay)
        return (0L..3L).map { whole.start.plusDays(it * 7).let { start -> start..if (it == 3L) whole.endInclusive else start.plusDays(6) } }
    }

    private fun group(months: List<YearMonth>, shift: Long): Group {
        fun whole(m: List<YearMonth>) = m.first().period(monthStartDay).start..m.last().period(monthStartDay).endInclusive
        val before = months.map { it.minusMonths(shift) }
        return Group(whole(months).start, whole(months).endInclusive, months, before, whole(before))
    }

    private fun side(kind: ReportKind): Side {
        fun report(range: ClosedRange<LocalDate>) = SpendingReport(movements, categories, range, kind, monthStartDay = monthStartDay)
        val now = report(range)
        val then = report(previousRange)
        // Lo empezado sale de los dos tramos, así las barras suman sus cifras; lo que no ha llegado enseña entero el de antes.
        val current = groups.map { g -> if (g.start.isAfter(today)) null else now.between(g.start..g.end) }
        val previous = groups.map { g -> if (g.start.isAfter(today)) report(g.previous).total else then.between(g.previous) }

        val before = then.byCategory.associateBy { it.id }
        val after = now.byCategory.associateBy { it.id }
        val changed = (after.keys + before.keys).map { id ->
            val row = after[id] ?: before.getValue(id)
            val amount = after[id]?.amount ?: 0
            Change(id, row.category, row.title, amount, amount - (before[id]?.amount ?: 0))
        }.filter { it.difference != 0L }.sortedWith(compareByDescending<Change> { abs(it.difference) }.thenBy { it.title })
        val shown = if (changed.size > MAX_ROWS) changed.take(MAX_ROWS - 1) else changed
        val rest = changed.drop(shown.size)
        return Side(
            kind, now.total, then.total, current, previous,
            // Ya van de más a menos: primero lo que sube y después lo que baja.
            shown.sortedBy { it.difference < 0 },
            if (rest.isEmpty()) null else Others(rest.size, rest.sumOf { it.amount }, rest.sumOf { it.difference }),
        )
    }

    private fun SpendingReport.between(range: ClosedRange<LocalDate>): Long = byDay.filterKeys { it in range }.values.sum()

    private fun firstDay(): LocalDate? {
        val own = movements.filter { !it.excluded && !it.day.isAfter(today) }
        val byId = categories.associateBy { it.id }
        val transfers = uncategorizedTransferIds(own, byId.keys)
        return own.filter { byId[it.categoryId]?.kind != CategoryKind.Transfer && it.id !in transfers }.minOfOrNull { it.day }
    }

    companion object {
        /** Filas de «Dónde cambia», con «Otras» si hace falta. */
        const val MAX_ROWS = 6

        /** Primeros días del tramo anterior, sin pasar de su final, en los que pueden empezar los datos sin que deje de compararse. */
        const val GRACE_DAYS = 7L
    }
}
