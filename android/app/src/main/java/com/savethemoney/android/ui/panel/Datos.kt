package com.savethemoney.android.ui.panel

import com.savethemoney.android.data.Account
import com.savethemoney.android.data.BudgetReport
import com.savethemoney.android.data.CardPayment
import com.savethemoney.android.data.CreditCardSummary
import com.savethemoney.android.data.GroupProgress
import com.savethemoney.android.data.Payments
import com.savethemoney.android.data.PeriodInsights
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.ReportPeriod
import com.savethemoney.android.data.ScheduledPayment
import com.savethemoney.android.data.startOfWeek
import com.savethemoney.android.ui.FinanceModel
import java.time.LocalDate
import java.time.YearMonth

// Lo que enseñan las tarjetas, calculado con lo que la app ya carga. Sin pantalla, para poder probarlo.

/** Qué puede enseñar una tarjeta. Si ya hubo datos se enseñan, aunque la última recarga fallara: el aviso va arriba. */
sealed interface EstadoTarjeta<out T> {
    data object Cargando : EstadoTarjeta<Nothing>
    data object Vacia : EstadoTarjeta<Nothing>
    data object Error : EstadoTarjeta<Nothing>
    data class Lista<T>(val datos: T) : EstadoTarjeta<T>
}

private fun <T> estado(loaded: Boolean, loading: Boolean, empty: Boolean, data: () -> T): EstadoTarjeta<T> = when {
    !loaded -> if (loading) EstadoTarjeta.Cargando else EstadoTarjeta.Error
    empty -> EstadoTarjeta.Vacia
    else -> EstadoTarjeta.Lista(data())
}

/** Saldo total: el de las cuentas que cuentan en el patrimonio, y lo que ha entrado y salido en el mes del hogar, sin transferencias. */
data class DatosSaldo(val total: Long, val income: Long, val spent: Long, val accounts: List<Pair<Account, Long>>) {
    val left: Long get() = income - spent
}

fun datosSaldo(finance: FinanceModel): EstadoTarjeta<DatosSaldo> =
    estado(finance.loadedAt != null, finance.isLoading, finance.activeAccounts.isEmpty()) {
        val month = ReportPeriod.ThisMonth.range(finance.today(), finance.household.monthStartDay)
        val report = BudgetReport(null, month, finance.categories, finance.recent)
        val accounts = finance.activeAccounts.filter { it.includeInNetWorth }.map { it to finance.balance(it) }
        DatosSaldo(finance.totalBalance, report.income, report.totalSpent, accounts)
    }

/** Presupuesto del periodo en curso: lo que se puede gastar hoy, lo que queda y el reparto por grupos. */
data class DatosPresupuesto(val perDay: Long, val left: Long, val daysToPayday: Int, val groups: List<GroupProgress>)

fun datosPresupuesto(finance: FinanceModel): EstadoTarjeta<DatosPresupuesto> {
    val budgets = finance.budgets
    // Presupuesto comparte el modelo y puede haber dejado otro periodo a la vista: aquí solo vale el actual.
    val loaded = budgets.isLoaded && budgets.isCurrentPeriod
    return estado(loaded, finance.isLoading || (budgets.error == null && finance.loadedAt != null), budgets.budget == null) {
        val report = budgets.report(finance.categories)
        val insights = PeriodInsights(report, budgets.budget, finance.today())
        DatosPresupuesto(insights.perDay, insights.left, insights.daysToPayday, report.groups)
    }
}

/** Pagos fijos: el mes y la semana en curso, lo próximo por pagar y cuánto hay vencido. */
data class DatosPagos(val today: LocalDate, val month: Payments, val week: Payments, val next: ScheduledPayment?, val overdue: Int)

fun datosPagos(finance: FinanceModel): EstadoTarjeta<DatosPagos> {
    val planning = finance.planning
    val today = finance.today()
    val schedule = planning.schedule
    val month = schedule.month(YearMonth.from(today))
    return estado(planning.hasPayments, finance.isLoading, planning.activeSeries.none { it.kind != RecurringKind.Income } && month.open.isEmpty() && month.paid.isEmpty()) {
        DatosPagos(today, month, schedule.week(today.startOfWeek), schedule.next, schedule.overdue.size)
    }
}

/** Una tarjeta de crédito. Sin [summary], le faltan el límite y la forma de pago, y no se puede calcular nada. */
data class DatosUnaTarjeta(val account: Account, val summary: CreditCardSummary?)

data class DatosTarjetas(val cards: List<DatosUnaTarjeta>, val nextTotal: Long) {
    /** El cargo que llega antes, con su tarjeta. */
    val first: Pair<Account, CardPayment>? get() =
        cards.mapNotNull { c -> c.summary?.next?.takeIf { it.amount > 0 }?.let { c.account to it } }.minByOrNull { it.second.due }
}

fun datosTarjetas(finance: FinanceModel): EstadoTarjeta<DatosTarjetas> {
    val cards = finance.cards
    return estado(cards.isLoaded, finance.isLoading, cards.cardAccounts.isEmpty()) {
        DatosTarjetas(cards.cardAccounts.map { DatosUnaTarjeta(it, cards.summary(it)) }, cards.nextPaymentsTotal)
    }
}
