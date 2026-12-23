package com.savethemoney.android.ui.panel

import com.savethemoney.android.data.Account
import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.BudgetGroup
import com.savethemoney.android.data.BudgetReport
import com.savethemoney.android.data.CardPayment
import com.savethemoney.android.data.CircleKind
import com.savethemoney.android.data.CircleProgress
import com.savethemoney.android.data.CreditCardSummary
import com.savethemoney.android.data.GoalKind
import com.savethemoney.android.data.GoalProgress
import com.savethemoney.android.data.GroupProgress
import com.savethemoney.android.data.LoanBook
import com.savethemoney.android.data.LoanDirection
import com.savethemoney.android.data.MonthComparison
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.Payments
import com.savethemoney.android.data.PeriodInsights
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.ReportKind
import com.savethemoney.android.data.ReportPeriod
import com.savethemoney.android.data.ScheduledPayment
import com.savethemoney.android.data.SubscriptionList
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

/** Saldo total: lo que hay en las cuentas que suman ([accounts]), y lo que ha entrado y salido en el mes del hogar, sin transferencias. */
data class DatosSaldo(val total: Long, val income: Long, val spent: Long, val accounts: List<Pair<Account, Long>>) {
    val left: Long get() = income - spent
}

fun datosSaldo(finance: FinanceModel): EstadoTarjeta<DatosSaldo> {
    val total = finance.totalBalance
    // Sin cuentas no hay nada que esperar de las inversiones.
    val vacia = finance.loadedAt != null && finance.activeAccounts.isEmpty()
    return estado(vacia || total != null, finance.isLoading, vacia) {
        val month = ReportPeriod.ThisMonth.range(finance.today(), finance.household.monthStartDay)
        val report = BudgetReport(null, month, finance.categories, finance.recent)
        DatosSaldo(total ?: 0, report.income, report.totalSpent, finance.countedAccounts)
    }
}

/** Presupuesto del periodo en curso: lo que se puede gastar hoy, lo que queda y el reparto por grupos. */
data class DatosPresupuesto(
    val perDay: Long,
    /** Negativo si se ha pasado. */
    val left: Long,
    val daysToPayday: Int,
    /** Si no ha dicho cuándo cobra, los días son los que le quedan al mes. */
    val knowsPayday: Boolean,
    val groups: List<GroupProgress>,
) {
    val isOver: Boolean get() = left < 0
}

/** Cuánto se ha pasado el grupo; cero si no. Ahorrar más de lo previsto no es pasarse. */
val GroupProgress.over: Long get() = if (group == BudgetGroup.Savings) 0 else maxOf(0, spent - allocated)

val GroupProgress.fraction: Float get() = if (allocated > 0) (spent.toDouble() / allocated).coerceIn(0.0, 1.0).toFloat() else if (spent > 0) 1f else 0f

fun datosPresupuesto(finance: FinanceModel): EstadoTarjeta<DatosPresupuesto> {
    val budgets = finance.budgets
    // Presupuesto comparte el modelo y puede haber dejado otro periodo a la vista: aquí solo vale el actual.
    val loaded = budgets.isLoaded && budgets.isCurrentPeriod
    return estado(loaded, finance.isLoading || (budgets.error == null && finance.loadedAt != null), budgets.budget == null) {
        val report = budgets.report(finance.categories)
        val insights = PeriodInsights(report, budgets.budget, finance.today())
        DatosPresupuesto(insights.perDay, insights.left, insights.daysToPayday, budgets.hasOwnSchedule, report.groups)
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

/** Dinero prestado: los dos lados, con lo pendiente de cada uno. */
data class DatosPrestado(val today: LocalDate, val owedToMe: LoanBook, val iOwe: LoanBook)

fun datosPrestado(finance: FinanceModel): EstadoTarjeta<DatosPrestado> {
    val loans = finance.loans
    val owedToMe = loans.book(LoanDirection.OwedToMe)
    val iOwe = loans.book(LoanDirection.IOwe)
    return estado(loans.isLoaded, loans.isLoading || finance.isLoading, owedToMe.open.isEmpty() && iOwe.open.isEmpty()) {
        DatosPrestado(finance.today(), owedToMe, iOwe)
    }
}

/** Suscripciones: la lista y el día que es. Con las que empiezan más adelante no está vacía, aunque aún no sumen. */
data class DatosSuscripciones(val today: LocalDate, val list: SubscriptionList)

fun datosSuscripciones(finance: FinanceModel): EstadoTarjeta<DatosSuscripciones> {
    val list = finance.planning.subscriptions
    return estado(finance.planning.seriesLoaded, finance.isLoading, list.isEmpty) { DatosSuscripciones(finance.today(), list) }
}

/** Ahorro: las metas, primero las que siguen abiertas, y la junta de bote común que se enseña debajo, si hay. */
data class DatosAhorro(val today: LocalDate, val goals: List<GoalProgress>, val pot: CircleProgress?)

fun datosAhorro(finance: FinanceModel): EstadoTarjeta<DatosAhorro> {
    val goals = finance.planning.progress.filter { it.goal.kind == GoalKind.Savings }.sortedBy { it.isReached }
    return estado(finance.planning.seriesLoaded, finance.isLoading, goals.isEmpty()) {
        DatosAhorro(finance.today(), goals, finance.circles.active.firstOrNull { it.circle.kind == CircleKind.Pot && !it.isComplete })
    }
}

/** La junta de esa forma que enseña su tarjeta: la primera de la lista, con las que siguen en marcha delante. */
fun datosJunta(finance: FinanceModel, kind: CircleKind): EstadoTarjeta<CircleProgress> {
    val junta = finance.circles.active.firstOrNull { it.circle.kind == kind }
    return estado(finance.circles.isLoaded, finance.circles.isLoading || finance.isLoading, junta == null) { junta!! }
}

/** Comparar: de qué se hacen las cuentas, que se hacen al pintarlas ([mes]) y no en cada recomposición. */
data class DatosComparar(val movements: List<Movement>, val categories: List<BudgetCategory>, val today: LocalDate, val monthStartDay: Int) {
    fun mes(kind: ReportKind) = MonthComparison(movements, categories, today, kind, monthStartDay)
}

/** Vacía mientras no haya nada apuntado antes de este mes: no hay con qué comparar. */
fun datosComparar(finance: FinanceModel): EstadoTarjeta<DatosComparar> {
    val tracking = finance.tracking
    val today = finance.today()
    val startDay = finance.household.monthStartDay
    val start = ReportPeriod.ThisMonth.range(today, startDay).start
    // Los movimientos se piden al abrir la pantalla: sin error, es que están de camino.
    return estado(tracking.reportsLoaded, finance.isLoading || tracking.error == null, tracking.reportMovements.none { it.day.isBefore(start) }) {
        DatosComparar(tracking.reportMovements, finance.categories, today, startDay)
    }
}

/** Una tarjeta de crédito. Sin [summary], le faltan el límite y la forma de pago, y no se puede calcular nada. */
data class DatosUnaTarjeta(val account: Account, val summary: CreditCardSummary?) {
    val charge: CardPayment? get() = summary?.next?.takeIf { it.amount > 0 }

    /** Ha llegado al aviso que la persona puso en ella. */
    val isNearLimit: Boolean get() = summary?.isOverAlert == true
}

/** Las tarjetas, primero las que avisan y luego por fecha de cargo; las que no tienen cargo o están sin configurar, al final. */
class DatosTarjetas(cards: List<DatosUnaTarjeta>) {
    val cards: List<DatosUnaTarjeta> = cards.sortedWith(
        compareBy<DatosUnaTarjeta> { !it.isNearLimit }.thenBy { it.summary == null }.thenBy { it.charge == null }.thenBy { it.charge?.due },
    )
    private val charged = this.cards.filter { it.charge != null }

    /** Lo que suman los próximos cargos. */
    val nextTotal: Long = charged.sumOf { it.charge?.amount ?: 0 }
    val hasSeveralCharges: Boolean = charged.size > 1

    /** La del cargo que llega antes; si no hay cargos, la primera configurada. */
    val first: DatosUnaTarjeta? = charged.minByOrNull { it.charge!!.due } ?: this.cards.firstOrNull { it.summary != null }

    /** La que más se acerca a su límite, si alguna avisa. */
    val nearLimit: DatosUnaTarjeta? = this.cards.filter { it.isNearLimit }.maxByOrNull { it.summary!!.usedFraction }
    val available: Long = this.cards.sumOf { it.summary?.available ?: 0 }

    /** Sin el límite de ninguna no hay nada que calcular: «0,00 €» sería falso. */
    val isUnconfigured: Boolean = this.cards.all { it.summary == null }
}

fun datosTarjetas(finance: FinanceModel): EstadoTarjeta<DatosTarjetas> {
    val cards = finance.cards
    return estado(cards.isLoaded, finance.isLoading, cards.cardAccounts.isEmpty()) {
        DatosTarjetas(cards.cardAccounts.map { DatosUnaTarjeta(it, cards.summary(it)) })
    }
}
