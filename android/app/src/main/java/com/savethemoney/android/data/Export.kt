package com.savethemoney.android.data

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs

// Export.swift de STMCore.

/** Movimientos en un CSV que Excel en español abre bien: ";", coma decimal, dd/mm/aaaa, CRLF y BOM UTF-8. */
object MovementsCsv {
    private val HEADER = listOf("Fecha", "Cuenta", "Categoría", "Descripción", "Importe", "Moneda", "Notas")

    fun text(movements: List<Movement>, accounts: List<Account>, categories: List<BudgetCategory>): String {
        val cuentas = accounts.associate { it.id to it.name }
        val nombres = categories.associate { it.id to it.name }
        val filas = movements.sortedWith(compareBy({ it.bookedOn }, { it.description })).map { m ->
            listOf(
                field(dayText(m.day)), field(cuentas[m.accountId] ?: ""), field(nombres[m.categoryId] ?: ""),
                field(m.description), amountText(m.amountMinor), "EUR", field(m.notes ?: ""),
            ).joinToString(";")
        }
        return (listOf(HEADER.joinToString(";", transform = ::field)) + filas).joinToString("\r\n") + "\r\n"
    }

    fun bytes(movements: List<Movement>, accounts: List<Account>, categories: List<BudgetCategory>): ByteArray =
        byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text(movements, accounts, categories).toByteArray()

    fun fileName(day: LocalDate) = "movimientos-$day.csv"

    /** "1234,56" o "-12,05": sin miles, para que Excel lo tome como número. */
    fun amountText(minor: Long): String =
        (if (minor < 0) "-" else "") + "${abs(minor) / 100}," + (abs(minor) % 100).toString().padStart(2, '0')

    fun dayText(d: LocalDate) = String.format(Locale.ROOT, "%02d/%02d/%04d", d.dayOfMonth, d.monthValue, d.year)

    /** Entrecomilla si hace falta y desactiva fórmulas: un texto que empieza por "=", "+", "-" o "@" Excel lo ejecutaría. */
    fun field(value: String): String {
        val text = if (value.firstOrNull()?.let { it in "=+-@\t\r" } == true) "'$value" else value
        if (text.none { it == ';' || it == '"' || it == '\n' || it == '\r' }) return text
        return "\"" + text.replace("\"", "\"\"") + "\""
    }
}

/**
 * Los gastos de un mes para el PDF: los mismos que enseña Pagos ([PaymentSchedule.month]), con lo que arrastra el mes en curso.
 * Los importes van en positivo.
 */
class MonthlyBills(schedule: PaymentSchedule, val month: YearMonth, accounts: List<Account> = emptyList()) {
    data class Line(val name: String, val kind: RecurringKind, val due: LocalDate, val amount: Long, val accountName: String?, val seriesId: String, val status: PaymentStatus)

    private val payments = schedule.month(month)

    val lines: List<Line> = payments.all.filter { it.isExpense }.map { p ->
        Line(p.series.trimmedName, p.series.kind, p.due, -p.amount, accounts.firstOrNull { it.id == p.series.accountId }?.name, p.series.id, p.status)
    }

    val total: Long get() = lines.sumOf { it.amount }
    fun total(kind: RecurringKind): Long = lines.filter { it.kind == kind }.sumOf { it.amount }

    /** Lo que queda por pagar; nunca más que [total]. */
    val open: Long get() = -payments.openTotal
    val fileName: String get() = "pagos-$month.pdf"
}
