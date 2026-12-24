import Foundation
import Observation
import STMCore

/// Seguimiento: patrimonio neto con su historia, score crediticio e informes.
@Observable
@MainActor
final class TrackingModel: ServerModel {
    let household: Household
    private let finance: any FinanceService
    private let budgets: any BudgetService
    private let scores: any CreditScoreService
    private let today: () -> CalendarDay

    /// Todos los movimientos, sólo con cuenta, día e importe, para rehacer el patrimonio mes a mes.
    private(set) var amounts: [MovementAmount] = []
    /// Movimientos de los últimos seis meses: «Ingresos y gastos» y la categoría que más sube.
    private(set) var sixMonthMovements: [Movement] = []
    /// Día del movimiento más antiguo, calculado al cargar (lo usa el tramo «Todo»).
    private var firstMovement: CalendarDay?
    /// Patrimonio ya calculado, para no rehacerlo en cada pintado. Se vacía al cargar otros movimientos.
    @ObservationIgnored private var historyCache: [HistoryKey: [NetWorthPoint]] = [:]
    private(set) var creditScores: [CreditScore] = []
    private(set) var reportMovements: [Movement] = []
    var isLoading = false
    var error: String?
    @ObservationIgnored var turns = ReadTurns()

    var period: ReportPeriod = .thisMonth
    var kind: SpendingReport.Kind = .expense
    var categoryFilter: Set<UUID> = []

    init(household: Household, finance: any FinanceService, budgets: any BudgetService, scores: any CreditScoreService,
         today: @escaping () -> CalendarDay = { CalendarDay() }) {
        self.household = household
        self.finance = finance
        self.budgets = budgets
        self.scores = scores
        self.today = today
    }

    // MARK: Patrimonio

    private struct HistoryKey: Hashable {
        var accounts: [Account]
        var months: Int
        var through: MonthKey
    }

    func history(accounts: [Account], months: Int = 12) -> [NetWorthPoint] {
        let key = HistoryKey(accounts: accounts, months: months, through: MonthKey(today()))
        if let cached = historyCache[key] { return cached }
        let points = NetWorth.history(accounts: accounts, amounts: amounts, months: months, through: key.through)
        // Cambiar cuentas sin cambiar movimientos deja claves viejas: con esto no crece sin límite.
        if historyCache.count >= 16 { historyCache.removeAll() }
        historyCache[key] = points
        return points
    }

    /// Patrimonio del tramo elegido (1M, 6M, 1A o Todo), como en Android.
    func history(accounts: [Account], range: NetWorthRange) -> [NetWorthPoint] {
        let through = MonthKey(today())
        return history(accounts: accounts, months: range.months(firstMovement: firstMovement, through: through))
    }

    /// Se recarga con cada cambio (también los del otro miembro), pero si llega lo mismo no se recalcula nada.
    func loadHistory() async {
        let finance = finance, id = household.id, turn = nextTurn()
        await perform(turn: turn) {
            let list = try await finance.movementAmounts(in: id)
            // Una respuesta antigua no pisa una más nueva; y si llega lo mismo no se recalcula nada.
            guard mayStore(\.amounts, turn: turn), list != self.amounts else { return }
            self.amounts = list
            self.firstMovement = list.map(\.bookedOn).min()
            self.historyCache = [:]
        }
    }

    /// Sólo el tramo que pintan los informes de seis meses, no todos los movimientos (ORC-149).
    func loadSixMonths() async {
        let budgets = budgets, id = household.id, turn = nextTurn()
        let range = ReportPeriod.last6Months.range(today: today(), monthStartDay: household.monthStartDay)
        await perform(turn: turn) {
            let list = try await budgets.movements(in: id, from: range.lowerBound, through: range.upperBound)
            store(list, in: \.sixMonthMovements, turn: turn)
        }
    }

    // MARK: Comparar

    /// De qué sale lo que lee Comparar: si no cambia, no se vuelve a leer.
    struct ComparisonSource: Equatable {
        var recent: [Movement]
        var loadedAt: Date?
        var transferCategoryIds: Set<UUID>
        var today: CalendarDay
    }

    /// De qué sale una comparación ya calculada.
    private struct ComparisonKey: Equatable {
        var movements: [Movement]
        var categories: [BudgetCategory]
        var today: CalendarDay
        var hasOlder: Bool
    }

    /// Movimientos desde que empieza el año pasado, que es lo más atrás que mira Comparar.
    private(set) var comparisonMovements: [Movement] = []
    /// Hay movimientos anteriores: los datos no empiezan en el primero de `comparisonMovements`.
    private(set) var hasOlderMovements = false
    /// Cuándo llegó lo que se compara; nil si aún no ha llegado nunca.
    private(set) var comparisonLoadedAt: Date?
    /// Por qué falló la última lectura. Aparte de `error`, que también cambian el patrimonio, el score y los informes.
    private(set) var comparisonError: String?
    private var comparisonReads = 0
    var isLoadingComparison: Bool { comparisonReads > 0 }
    /// El filtro de la tarjeta de 2x2.
    var compareFilter = ComparisonFilter.expense
    /// El filtro con el que se abre la pantalla desde una tarjeta.
    var compareOpening: ComparisonFilter?
    @ObservationIgnored private var comparisonSource: ComparisonSource?
    @ObservationIgnored private var comparisons: [ComparisonSpan: (key: ComparisonKey, value: Comparison)] = [:]

    func comparisonSource(_ finance: FinanceModel) -> ComparisonSource {
        ComparisonSource(recent: finance.recent, loadedAt: finance.loadedAt, transferCategoryIds: Set(finance.categories(for: .transfer).map(\.id)),
                         today: today())
    }

    /// El panel y «Más» lo piden cada vez que se abren: solo lee si ha cambiado `source`. La pantalla, siempre (`force`), porque un
    /// cambio en un movimiento antiguo no se nota en `source`.
    func loadComparison(_ source: ComparisonSource, force: Bool = false) async {
        guard source.loadedAt != nil, force || source != comparisonSource else { return }
        let budgets = budgets, finance = finance, id = household.id, turn = nextTurn()
        let from = ReportPeriod.thisYear.previousRange(today: source.today, monthStartDay: household.monthStartDay).lowerBound
        comparisonReads += 1
        defer { comparisonReads -= 1 }
        do {
            async let movements = budgets.movements(in: id, from: from, through: source.today)
            async let hasOlder = finance.hasMovements(in: id, before: from, transferCategoryIds: source.transferCategoryIds)
            let loaded = try await (movements, hasOlder)
            store(nil, in: \.comparisonError, turn: turn)
            guard mayStore(\.comparisonMovements, turn: turn) else { return }
            comparisonMovements = loaded.0
            hasOlderMovements = loaded.1
            comparisonLoadedAt = Date()
            comparisonSource = source
        } catch {
            guard let message = Self.message(for: error) else { return }
            Self.record(error, in: #function)
            store(message, in: \.comparisonError, turn: turn)
        }
    }

    /// La comparación de ese tramo. Recorre todos los movimientos: solo se rehace si cambia algo de lo que depende.
    func comparison(_ span: ComparisonSpan, categories: [BudgetCategory]) -> Comparison {
        let key = ComparisonKey(movements: comparisonMovements, categories: categories, today: today(), hasOlder: hasOlderMovements)
        if let saved = comparisons[span], saved.key == key { return saved.value }
        let value = Comparison(movements: key.movements, categories: categories, today: key.today, span: span, monthStartDay: household.monthStartDay,
                               hasOlderData: key.hasOlder)
        comparisons[span] = (key, value)
        return value
    }

    // MARK: Score

    var latestScore: CreditScore? { creditScores.first }

    func loadScores() async {
        let scores = scores, turn = nextTurn()
        await perform(turn: turn) { store(try await scores.creditScores(), in: \.creditScores, turn: turn) }
    }

    @discardableResult
    func add(_ score: CreditScore) async -> Bool {
        if let issue = score.issue { error = issue.text; return false }
        return await perform {
            let saved = try await scores.addCreditScore(score)
            // Se ve ya, aunque falle la recarga: así no se vuelve a apuntar.
            markChanged(\.creditScores)
            creditScores.append(saved)
            creditScores.sort { $0.recordedOn > $1.recordedOn }
            await reloadAfterSave {
                let turn = nextTurn()
                store(try await scores.creditScores(), in: \.creditScores, turn: turn)
            }
        }
    }

    @discardableResult
    func delete(_ score: CreditScore) async -> Bool {
        await perform {
            try await scores.deleteCreditScore(score.id)
            markChanged(\.creditScores)
            creditScores.removeAll { $0.id == score.id }
        }
    }

    // MARK: Informes

    /// Los periodos de los informes empiezan el día de inicio de mes del hogar, como el presupuesto.
    var reportRange: ClosedRange<CalendarDay> { period.range(today: today(), monthStartDay: household.monthStartDay) }

    var previousRange: ClosedRange<CalendarDay> {
        period.previousRange(today: today(), monthStartDay: household.monthStartDay)
    }

    func report(categories: [BudgetCategory]) -> SpendingReport {
        SpendingReport(movements: reportMovements, categories: categories, range: reportRange, kind: kind,
                       categoryIds: categoryFilter, monthStartDay: household.monthStartDay)
    }

    /// El mismo informe del periodo anterior, para comparar.
    func previousReport(categories: [BudgetCategory]) -> SpendingReport {
        SpendingReport(movements: reportMovements, categories: categories, range: previousRange, kind: kind,
                       categoryIds: categoryFilter, monthStartDay: household.monthStartDay)
    }

    func loadReport() async {
        let budgets = budgets, id = household.id, range = reportRange, turn = nextTurn()
        // Se carga desde el principio del periodo anterior para poder comparar.
        let from = min(previousRange.lowerBound, range.lowerBound)
        beginLoad()
        defer { endLoad() }
        await perform(turn: turn) {
            let list = try await budgets.movements(in: id, from: from, through: range.upperBound)
            // Si se cambió de periodo mientras cargaba, no se pisa.
            if range == self.reportRange { store(list, in: \.reportMovements, turn: turn) }
        }
    }
}
