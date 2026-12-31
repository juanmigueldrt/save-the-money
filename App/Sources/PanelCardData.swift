import Foundation
import STMCore

// Lo que enseñan las tarjetas del panel, calculado con lo que la app ya carga. Sin pantalla, para poder probarlo.

/// Qué puede enseñar una tarjeta. Si ya hubo datos se enseñan, aunque la última recarga fallara: el aviso va arriba.
enum CardState<Content> {
    case loading, empty, failed
    case ready(Content)
}

/// Saldo total: lo que hay en las cuentas que suman, sin inversiones ni deudas (`NetWorthPoint.inAccounts`), y lo que ha entrado y
/// salido en el mes del hogar.
struct BalanceCardData {
    var total: Money
    var income: Money
    var spent: Money
    var accounts: [(account: Account, balance: Money)]
    var month: MonthKey

    var left: Money { income - spent }

    @MainActor
    static func state(_ finance: FinanceModel, investments: InvestmentModel, today: CalendarDay = CalendarDay()) -> CardState<BalanceCardData> {
        guard finance.loadedAt != nil else { return finance.isLoading || !finance.hasLoaded ? .loading : .failed }
        guard !finance.activeAccounts.isEmpty else { return .empty }
        guard investments.isLoaded else { return investments.error == nil || investments.isLoading ? .loading : .failed }
        let startDay = finance.household.monthStartDay
        let month = ReportPeriod.thisMonth.range(today: today, monthStartDay: startDay)
        // Las mismas reglas que el presupuesto: sin transferencias ni excluidos.
        let report = BudgetReport(budget: nil, period: BudgetPeriod(start: month.lowerBound, end: month.upperBound),
                                  categories: finance.categories, movements: finance.recent)
        let accounts = NetWorth.inAccounts(finance.accounts, balances: finance.balances, holdings: investments.holdings, trades: investments.trades)
        return .ready(BalanceCardData(total: accounts.reduce(.zero) { $0 + $1.balance }, income: report.income, spent: report.totalSpent,
                                      accounts: accounts, month: .containing(today, startDay: startDay)))
    }
}

/// Presupuesto del periodo en curso: lo que se puede gastar hoy, lo que queda y el reparto por grupos.
struct BudgetCardData {
    var perDay: Money
    var left: Money
    var daysToPayday: Int
    /// false: aún no ha dicho cuándo cobra, y el periodo es el mes.
    var hasPayday: Bool
    var groups: [GroupProgress]

    @MainActor
    static func state(_ budgets: BudgetModel, finance: FinanceModel) -> CardState<BudgetCardData> {
        // El reparto sale de las categorías y los movimientos.
        guard finance.loadedAt != nil else { return finance.isLoading || !finance.hasLoaded ? .loading : .failed }
        // Presupuesto comparte el modelo y puede haber dejado otro periodo a la vista: aquí solo vale el actual.
        guard budgets.isLoaded, budgets.isCurrentPeriod else {
            return budgets.error == nil || budgets.isLoading || finance.isLoading ? .loading : .failed
        }
        guard budgets.budget != nil else { return .empty }
        let insights = budgets.insights(categories: finance.categories)
        return .ready(BudgetCardData(perDay: insights.perDay, left: insights.left, daysToPayday: insights.daysToPayday,
                                     hasPayday: budgets.hasOwnSchedule, groups: budgets.report(categories: finance.categories).groups))
    }
}

/// Tarjetas de crédito: el próximo cargo de cada una y cuánto queda de su límite.
struct CardsCardData {
    struct Row: Identifiable {
        var account: Account
        /// Nil: le faltan el límite y la forma de pago, y no se puede calcular nada.
        var summary: CreditCardSummary?

        var id: UUID { account.id }
        var charge: CardPayment? { summary?.next.flatMap { $0.amount.minor > 0 ? $0 : nil } }
        var isNearLimit: Bool { summary?.isOverAlert == true }
    }

    /// Por fecha de cargo; al final, las que no tienen cargo y las que están sin configurar.
    var rows: [Row]
    /// La suma de los próximos cargos.
    var total: Money

    var charges: [Row] { rows.filter { $0.charge != nil } }
    var configured: [Row] { rows.filter { $0.summary != nil } }
    var nearLimit: Row? { rows.first(where: \.isNearLimit) }
    var available: Money { configured.reduce(.zero) { $0 + ($1.summary?.available ?? .zero) } }

    /// En 2x2 caben tres. Con más, salen dos, primero las que avisan, y cuántas quedan.
    var shown: (rows: [Row], more: Int) {
        guard rows.count > 3 else { return (rows, 0) }
        return (Array((rows.filter(\.isNearLimit) + rows.filter { !$0.isNearLimit }).prefix(2)), rows.count - 2)
    }

    init(rows: [Row], total: Money) {
        func order(_ row: Row) -> Int { row.charge?.due.ordinal ?? (row.summary == nil ? .max : .max - 1) }
        self.rows = rows.enumerated().sorted { (order($0.element), $0.offset) < (order($1.element), $1.offset) }.map(\.element)
        self.total = total
    }

    @MainActor
    static func state(_ cards: CreditCardModel, finance: FinanceModel) -> CardState<CardsCardData> {
        guard finance.loadedAt != nil else { return finance.isLoading || !finance.hasLoaded ? .loading : .failed }
        guard cards.isLoaded else { return cards.error == nil || cards.isLoading || finance.isLoading ? .loading : .failed }
        guard !cards.cardAccounts.isEmpty else { return .empty }
        return .ready(CardsCardData(rows: cards.cardAccounts.map { Row(account: $0, summary: cards.summary(for: $0)) },
                                    total: cards.nextPaymentsTotal))
    }
}

/// Pagos fijos: el mes y la semana en curso, lo próximo por pagar y cuánto hay vencido.
struct PaymentsCardData {
    var today: CalendarDay
    var month: Payments
    var week: Payments
    var next: ScheduledPayment?
    var overdue: Int

    /// Lo que queda por pagar esta semana: desde hoy o, si no, lo vencido.
    var nextThisWeek: ScheduledPayment? { week.open.first { $0.due >= today } ?? week.open.first }

    @MainActor
    static func state(_ planning: PlanningModel, returned: ReturnedPayment? = nil) -> CardState<PaymentsCardData> {
        guard planning.isLoaded else { return planning.loadError == nil || planning.isLoading ? .loading : .failed }
        let today = planning.day, schedule = planning.schedule
        // Lo mismo que Pagos: el devuelto a «por pagar» sigue pagado mientras se ve su aviso.
        let month = schedule.month(MonthKey(today)).holding(returned)
        guard planning.activeSeries.contains(where: { $0.kind != .income }) || !month.open.isEmpty || !month.paid.isEmpty else { return .empty }
        let back = returned?.ids ?? []
        let next = returned == nil ? schedule.next
            : schedule.payments(from: today, through: today.adding(months: 12)).first { $0.isExpense && $0.isOpen && !back.contains($0.id) }
        return .ready(PaymentsCardData(today: today, month: month, week: schedule.week(today.startOfWeek).holding(returned), next: next,
                                       overdue: schedule.overdue.filter { !back.contains($0.id) }.count))
    }
}

/// Dinero prestado: los dos lados, con lo pendiente de cada uno.
struct LoansCardData {
    var owedToMe: LoanBook
    var iOwe: LoanBook

    @MainActor
    static func state(_ loans: LoanModel) -> CardState<LoansCardData> {
        guard loans.isLoaded else { return loans.loadError == nil || loans.isLoading ? .loading : .failed }
        let data = LoansCardData(owedToMe: loans.book(.owedToMe), iOwe: loans.book(.iOwe))
        return data.owedToMe.open.isEmpty && data.iOwe.open.isEmpty ? .empty : .ready(data)
    }
}

/// Ahorro: las metas de ahorro, primero las que siguen abiertas, y la junta de bote común que se enseña debajo, si hay.
struct SavingsCardData {
    var today: CalendarDay
    var goals: [GoalProgress]
    var pot: CircleProgress?

    /// Lo que se ha previsto aportar cada mes a las que siguen abiertas.
    var monthly: Money { goals.monthlyPlan }

    @MainActor
    static func state(_ planning: PlanningModel, circles: CircleModel) -> CardState<SavingsCardData> {
        guard planning.isLoaded else { return planning.loadError == nil || planning.isLoading ? .loading : .failed }
        let goals = planning.progress.filter { $0.goal.kind == .savings }
        guard !goals.isEmpty else { return .empty }
        return .ready(SavingsCardData(today: planning.day, goals: goals.filter { !$0.isReached } + goals.filter(\.isReached),
                                      pot: circles.active.first { $0.circle.kind == .pot && !$0.isComplete }))
    }
}

extension [GoalProgress] {
    var monthlyPlan: Money { filter { !$0.isReached }.reduce(.zero) { $0 + ($1.goal.monthlyPlan ?? .zero) } }
}

extension CircleProgress {
    /// La junta de esa forma que enseña su tarjeta: la primera de la lista, con las que siguen en marcha delante.
    @MainActor
    static func state(_ circles: CircleModel, kind: CircleKind) -> CardState<CircleProgress> {
        guard circles.isLoaded else { return circles.loadError == nil || circles.isLoading ? .loading : .failed }
        return circles.active.first { $0.circle.kind == kind }.map { .ready($0) } ?? .empty
    }
}

extension SubscriptionList {
    /// Con las que empiezan más adelante no está vacía, aunque aún no sumen.
    @MainActor
    static func state(_ planning: PlanningModel) -> CardState<SubscriptionList> {
        guard planning.isLoaded else { return planning.loadError == nil || planning.isLoading ? .loading : .failed }
        let list = planning.subscriptions
        return list.isEmpty ? .empty : .ready(list)
    }
}

extension Comparison {
    /// Vacía con menos de un mes de datos: no hay con qué comparar.
    @MainActor
    static func state(_ tracking: TrackingModel, finance: FinanceModel, span: ComparisonSpan = .month) -> CardState<Comparison> {
        // Sin las categorías no se sabe qué cuenta.
        guard finance.loadedAt != nil else { return finance.isLoading || !finance.hasLoaded ? .loading : .failed }
        // Los movimientos se piden al abrir: sin error, es que están de camino.
        guard tracking.comparisonLoadedAt != nil else { return tracking.comparisonError == nil || tracking.isLoadingComparison ? .loading : .failed }
        let comparison = tracking.comparison(span, categories: finance.categories)
        return comparison.data == .empty ? .empty : .ready(comparison)
    }
}
