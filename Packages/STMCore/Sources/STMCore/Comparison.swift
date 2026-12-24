import Foundation

// Comparar: un tramo frente al anterior, o lo que entra frente a lo que sale (docs/decisiones/comparar.md).

/// El selector: decide el tramo y los grupos de barras.
public enum ComparisonSpan: String, CaseIterable, Sendable {
    case month, quarter, year

    public var period: ReportPeriod {
        switch self {
        case .month: .thisMonth
        case .quarter: .last3Months
        case .year: .thisYear
        }
    }
}

/// El filtro: decide qué barras lleva cada grupo.
public enum ComparisonFilter: String, CaseIterable, Sendable {
    case expense, income, both
}

/// Si hay con qué comparar, según el primer día con datos.
public enum ComparisonData: String, Sendable {
    case full
    /// Los datos empiezan en los primeros días del tramo anterior (`Comparison.graceDays`): se compara y se dice.
    case partial
    /// Empiezan más tarde: compararlo daría una subida falsa.
    case notComparable
    /// Hace menos de un mes que hay datos, o no hay.
    case empty
}

/// El titular de «Los dos».
public enum ComparisonBalance: String, Sendable {
    case everyMonthMoreIn, everyMonthMoreOut, moreIn, moreOut, same, noIncome, nothing
}

/// Las cifras son las de Informes: los tramos de `ReportPeriod` y `SpendingReport`. Mismos vectores que en Android
/// (`testdata/vectors/comparison.json`).
public struct Comparison: Sendable {
    /// Un grupo de barras. `days` son los del tramo de ahora, enteros aunque aún no haya acabado; `months`, los que abarca.
    public struct Group: Hashable, Sendable {
        public var days: ClosedRange<CalendarDay>
        public var months: [MonthKey]
        public var previousMonths: [MonthKey]
        var previousDays: ClosedRange<CalendarDay>
    }

    /// Una categoría que cambia: lo de ahora y cuánto más (o menos) que antes.
    public struct Change: Hashable, Sendable, Identifiable {
        public var id: String
        public var title: String
        public var amount: Money
        public var difference: Money

        public init(id: String, title: String, amount: Money, difference: Money) {
            self.id = id
            self.title = title
            self.amount = amount
            self.difference = difference
        }
    }

    /// Las que no caben, sumadas.
    public struct Others: Hashable, Sendable {
        public var count: Int
        public var amount: Money
        public var difference: Money
    }

    /// Gastos o ingresos. `current` y `previous` van por grupos; el actual es nil si el grupo no ha llegado.
    public struct Side: Hashable, Sendable {
        public var kind: SpendingReport.Kind
        public var total: Money
        public var previousTotal: Money
        public var current: [Money?]
        public var previous: [Money]
        public var changes: [Change]
        public var others: Others?

        public var difference: Money { total - previousTotal }

        /// Cuánto cambia en porcentaje, sin signo y redondeado al entero. Nil si antes no había nada.
        public var percent: Int? {
            let before = previousTotal.minor
            return before > 0 ? (abs(difference.minor) * 200 + before) / (2 * before) : nil
        }
    }

    public let today: CalendarDay
    public let span: ComparisonSpan
    public let monthStartDay: Int
    public let month: MonthKey
    public let range: ClosedRange<CalendarDay>
    public let previousRange: ClosedRange<CalendarDay>
    public let groups: [Group]
    /// El grupo de hoy.
    public let currentGroup: Int
    public let expense: Side
    public let income: Side
    /// El día del movimiento más antiguo, sin excluidos ni traspasos ni lo apuntado para más adelante.
    public let firstDay: CalendarDay?
    public let data: ComparisonData

    /// Filas de «Dónde cambia», con «Otras» si hace falta.
    static let maxRows = 6
    /// Primeros días del tramo anterior, sin pasar de su final, en los que pueden empezar los datos sin que deje de compararse.
    static let graceDays = 7

    /// - Parameter hasOlderData: hay movimientos anteriores a los que vienen en `movements`, así que los datos no empiezan en
    ///   el primero de ellos.
    public init(movements: [Movement], categories: [BudgetCategory], today: CalendarDay, span: ComparisonSpan, monthStartDay: Int = 1,
                hasOlderData: Bool = false) {
        let month = MonthKey.containing(today, startDay: monthStartDay)
        let range = span.period.range(today: today, monthStartDay: monthStartDay)
        let previousRange = span.period.previousRange(today: today, monthStartDay: monthStartDay)
        let groups = Self.groups(span, month: month, startDay: monthStartDay)
        self.today = today
        self.span = span
        self.monthStartDay = monthStartDay
        self.month = month
        self.range = range
        self.previousRange = previousRange
        self.groups = groups
        currentGroup = groups.lastIndex { $0.days.lowerBound <= today } ?? 0

        func side(_ kind: SpendingReport.Kind) -> Side {
            func report(_ days: ClosedRange<CalendarDay>) -> SpendingReport {
                SpendingReport(movements: movements, categories: categories, range: days, kind: kind, monthStartDay: monthStartDay)
            }
            let now = report(range), then = report(previousRange)
            // Lo empezado sale de los dos tramos, así las barras suman sus cifras; lo que no ha llegado enseña entero el de antes.
            return Side(now, then, current: groups.map { $0.days.lowerBound > today ? nil : now.total(in: $0.days) },
                        previous: groups.map { $0.days.lowerBound > today ? report($0.previousDays).total : then.total(in: $0.previousDays) })
        }
        expense = side(.expense)
        income = side(.income)

        let own = movements.filter { !$0.excluded && $0.bookedOn <= today }
        let transferCategories = Set(categories.filter { $0.kind == .transfer }.map(\.id))
        let transfers = Movement.uncategorizedTransferIds(in: own, categoryIds: Set(categories.map(\.id)))
        let firstDay = own.lazy.filter { movement in
            !transfers.contains(movement.id) && !(movement.categoryId.map(transferCategories.contains) ?? false)
        }.map(\.bookedOn).min()
        self.firstDay = firstDay

        let lastMonth = ReportPeriod.thisMonth.previousRange(today: today, monthStartDay: monthStartDay)
        let graceEnd = min(previousRange.lowerBound.adding(days: Self.graceDays - 1), previousRange.upperBound)
        data = switch firstDay {
        case _ where hasOlderData: .full
        case let day? where day <= previousRange.lowerBound: .full
        case let day? where day > lastMonth.upperBound: .empty
        case let day?: day <= graceEnd ? .partial : .notComparable
        case nil: .empty
        }
    }

    public func side(_ filter: ComparisonFilter) -> Side { filter == .income ? income : expense }

    /// Ingresos menos gastos del tramo de ahora.
    public var left: Money { income.total - expense.total }

    public var balance: ComparisonBalance {
        let pairs = zip(income.current.compactMap { $0 }, expense.current.compactMap { $0 })
        if income.total.minor == 0 { return expense.total.minor == 0 ? .nothing : .noIncome }
        if span == .quarter, pairs.allSatisfy({ $0 > $1 }) { return .everyMonthMoreIn }
        if span == .quarter, pairs.allSatisfy({ $0 < $1 }) { return .everyMonthMoreOut }
        return left.minor > 0 ? .moreIn : left.minor < 0 ? .moreOut : .same
    }

    /// Los grupos terminados en los que sale más de lo que entra, si hay que nombrarlos. El de hoy no: aún puede llegar la nómina.
    public var moreOutGroups: [Int] {
        guard span != .month, [.moreIn, .moreOut, .same].contains(balance) else { return [] }
        return groups.indices.filter { index in
            guard groups[index].days.upperBound < today, let out = expense.current[index], let entered = income.current[index] else { return false }
            return out > entered
        }
    }

    private static func groups(_ span: ComparisonSpan, month: MonthKey, startDay: Int) -> [Group] {
        /// Días 1 a 7, 8 a 14, 15 a 21 y del 22 al final, contados desde que empieza el mes del hogar.
        func weeks(_ month: MonthKey) -> [ClosedRange<CalendarDay>] {
            let whole = month.period(startDay: startDay)
            return (0..<4).map { week in
                let start = whole.lowerBound.adding(days: week * 7)
                return start...(week == 3 ? whole.upperBound : start.adding(days: 6))
            }
        }
        /// Meses seguidos, frente a los mismos `shift` meses antes.
        func group(_ first: MonthKey, count: Int, shift: Int) -> Group {
            func days(_ first: MonthKey) -> ClosedRange<CalendarDay> {
                first.period(startDay: startDay).lowerBound...first.adding(months: count - 1).period(startDay: startDay).upperBound
            }
            let months = (0..<count).map { first.adding(months: $0) }, before = first.adding(months: -shift)
            return Group(days: days(first), months: months, previousMonths: months.map { $0.adding(months: -shift) }, previousDays: days(before))
        }
        switch span {
        case .month:
            let before = month.adding(months: -1)
            return zip(weeks(month), weeks(before)).map { Group(days: $0, months: [month], previousMonths: [before], previousDays: $1) }
        case .quarter: return (-2...0).map { group(month.adding(months: $0), count: 1, shift: 3) }
        case .year: return (0..<4).map { group(MonthKey(year: month.year, month: $0 * 3 + 1), count: 3, shift: 12) }
        }
    }
}

private extension Comparison.Side {
    init(_ now: SpendingReport, _ then: SpendingReport, current: [Money?], previous: [Money]) {
        let after = Dictionary(now.byCategory.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let before = Dictionary(then.byCategory.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let changed = after.merging(before, uniquingKeysWith: { row, _ in row }).values.map { row in
            let amount = after[row.id]?.amount ?? .zero
            return Comparison.Change(id: row.id, title: row.title, amount: amount, difference: amount - (before[row.id]?.amount ?? .zero))
        }
        .filter { $0.difference.minor != 0 }
        .sorted { (abs($1.difference.minor), $0.title) < (abs($0.difference.minor), $1.title) }
        let shown = changed.prefix(changed.count > Comparison.maxRows ? Comparison.maxRows - 1 : changed.count)
        let rest = changed.dropFirst(shown.count)
        self.init(kind: now.kind, total: now.total, previousTotal: then.total, current: current, previous: previous,
                  // Ya van de más a menos: primero lo que sube y después lo que baja.
                  changes: shown.filter { !$0.difference.isNegative } + shown.filter(\.difference.isNegative),
                  others: rest.isEmpty ? nil : Comparison.Others(count: rest.count, amount: rest.reduce(.zero) { $0 + $1.amount },
                                                                 difference: rest.reduce(.zero) { $0 + $1.difference }))
    }
}

private extension SpendingReport {
    func total(in days: ClosedRange<CalendarDay>) -> Money {
        byDay.reduce(.zero) { days.contains($1.key) ? $0 + $1.value : $0 }
    }
}
