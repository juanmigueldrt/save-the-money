import Foundation

/// Presupuesto de una persona para un periodo (de un cobro al siguiente): ingresos previstos,
/// reparto por grupos (50/30/20 por defecto) y, si se quiere, un límite por categoría de gasto.
public struct Budget: Hashable, Sendable {
    public var householdId: UUID
    public var period: BudgetPeriod
    public var expectedIncome: Money
    public var template: BudgetTemplate
    /// Límite por categoría de gasto, en positivo.
    public var limits: [UUID: Money]
    /// Pasar lo que sobra (o lo que te pasas) de cada categoría al periodo siguiente.
    public var carryOver: Bool
    /// % del límite a partir del que avisa (el 100 % avisa siempre).
    public var warnPercent: Int

    public init(householdId: UUID, period: BudgetPeriod, expectedIncome: Money = .zero,
                template: BudgetTemplate = .fiftyThirtyTwenty, limits: [UUID: Money] = [:],
                carryOver: Bool = false, warnPercent: Int = 80) {
        self.householdId = householdId
        self.period = period
        self.expectedIncome = expectedIncome
        self.template = template
        self.limits = limits
        self.carryOver = carryOver
        self.warnPercent = warnPercent
    }

    /// Presupuesto del mes natural.
    public init(householdId: UUID, month: MonthKey, expectedIncome: Money = .zero,
                template: BudgetTemplate = .fiftyThirtyTwenty, limits: [UUID: Money] = [:]) {
        self.init(householdId: householdId, period: BudgetPeriod(month: month), expectedIncome: expectedIncome,
                  template: template, limits: limits)
    }

    /// El mes al que se asocia (el del último día del periodo).
    public var month: MonthKey { period.month }

    /// El mismo presupuesto para otro periodo, para proponer el anterior como punto de partida.
    public func copied(to period: BudgetPeriod) -> Budget {
        var copy = self
        copy.period = period
        return copy
    }

    public func copied(to month: MonthKey) -> Budget { copied(to: BudgetPeriod(month: month)) }

    /// «Vaciar plan»: sin límites por categoría (el reparto y los ingresos se quedan).
    public func cleared() -> Budget {
        var copy = self
        copy.limits = [:]
        return copy
    }

    public enum Issue: Equatable, Sendable {
        case negativeIncome
        case negativeLimit
        case warnPercentOutOfRange
    }

    public var issue: Issue? {
        if expectedIncome.isNegative { return .negativeIncome }
        if limits.values.contains(where: \.isNegative) { return .negativeLimit }
        if !(50...100).contains(warnPercent) { return .warnPercentOutOfRange }
        return nil
    }
}

/// Año y mes, sin día.
public struct MonthKey: Hashable, Comparable, Sendable, Codable {
    /// Nombres de los meses en minúscula, para títulos ("5 de noviembre", "Noviembre de 2026").
    static let nombres = ["enero", "febrero", "marzo", "abril", "mayo", "junio", "julio",
                          "agosto", "septiembre", "octubre", "noviembre", "diciembre"]

    public let year: Int
    public let month: Int

    public init(year: Int, month: Int) {
        precondition((1...12).contains(month), "Mes fuera de rango")
        self.year = year
        self.month = month
    }

    public init(_ day: CalendarDay) {
        self.init(year: day.year, month: day.month)
    }

    public var firstDay: CalendarDay { CalendarDay(year: year, month: month, day: 1)! }

    public func adding(months: Int) -> MonthKey {
        let index = year * 12 + (month - 1) + months
        return MonthKey(year: index / 12, month: index % 12 + 1)
    }

    /// "noviembre".
    public var name: String { MonthKey.nombres[month - 1] }

    /// "Noviembre de 2026".
    public var title: String {
        return "\(MonthKey.nombres[month - 1].capitalized) de \(year)"
    }

    /// Días que cuenta como "este mes" un hogar cuyo mes empieza el día `startDay`
    /// (p. ej. el día de cobro). Con 25: del 25 del mes anterior al 24 de este.
    public func period(startDay: Int = 1) -> ClosedRange<CalendarDay> {
        let day = min(max(startDay, 1), 28)
        guard day > 1 else {
            let last = CalendarDay.daysIn(month: month, year: year)
            return firstDay...CalendarDay(year: year, month: month, day: last)!
        }
        let previous = adding(months: -1)
        let start = CalendarDay(year: previous.year, month: previous.month, day: day)!
        let end = CalendarDay(year: year, month: month, day: day - 1)!
        return start...end
    }

    /// Mes al que pertenece un día con ese día de inicio.
    public static func containing(_ day: CalendarDay, startDay: Int = 1) -> MonthKey {
        let start = min(max(startDay, 1), 28)
        let key = MonthKey(day)
        return start > 1 && day.day >= start ? key.adding(months: 1) : key
    }

    public static func < (lhs: MonthKey, rhs: MonthKey) -> Bool { (lhs.year, lhs.month) < (rhs.year, rhs.month) }
}

extension Movement {
    /// Ids de los movimientos sin categoría (o con una que no está en `categoryIds`) que son traspasos entre
    /// cuentas propias, para que no cuenten como ingreso ni como gasto. Lo son las patas con `transferId` y, entre
    /// los demás, cada salida emparejada con una entrada del mismo hogar, día e importe opuesto en otra cuenta,
    /// de una en una: si sobra una, cuenta como siempre. Sólo cambia los totales; siguen en las listas de movimientos.
    /// Un ingreso y un gasto reales sin categoría así también se ocultan hasta que se categorice uno.
    /// Mismo criterio que `uncategorizedTransferIds` en Android (Budget.kt).
    public static func uncategorizedTransferIds(in movements: [Movement], categoryIds: Set<UUID>) -> Set<UUID> {
        struct PairKey: Hashable { var householdId: UUID; var bookedOn: CalendarDay; var magnitude: Int }
        let loose = movements.filter { movement in movement.categoryId.map { !categoryIds.contains($0) } ?? true }
        var ids = Set(loose.filter { $0.transferId != nil }.map(\.id))
        let candidates = loose.filter { $0.transferId == nil && $0.amount.minor != 0 }
        let groups = Dictionary(grouping: candidates) {
            PairKey(householdId: $0.householdId, bookedOn: $0.bookedOn, magnitude: abs($0.amount.minor))
        }
        for group in groups.values {
            var incoming = group.filter { $0.amount.minor > 0 }
            // shortcut: la primera entrada de otra cuenta, no el emparejamiento máximo; con 4+ del mismo importe y día
            // en 3+ cuentas puede quedar un par sin emparejar (cuenta como antes). Cambiar si aparece en la práctica.
            for outgoing in group where outgoing.amount.minor < 0 {
                guard let index = incoming.firstIndex(where: { $0.accountId != outgoing.accountId }) else { continue }
                ids.insert(outgoing.id)
                ids.insert(incoming.remove(at: index).id)
            }
        }
        return ids
    }
}

/// Lo que se ha gastado frente a lo previsto en un mes. Se calcula siempre a partir
/// de los movimientos; no se guarda en el servidor.
public struct BudgetReport: Hashable, Sendable {
    public struct CategoryLine: Hashable, Sendable, Identifiable {
        public var category: BudgetCategory
        public var limit: Money?
        public var spent: Money
        /// Lo que viene arrastrado del periodo anterior (positivo sobró, negativo te pasaste).
        public var carried: Money = .zero

        public var id: UUID { category.id }

        /// Límite más arrastre: lo que de verdad hay para gastar este periodo.
        public var available: Money? { limit.map { Money(minor: max(0, $0.minor + carried.minor)) } }

        /// Fracción gastada de lo disponible, entre 0 y 1; nil si no tiene límite.
        public var fraction: Double? {
            guard let available, available.minor > 0 else { return limit == nil ? nil : (spent.minor > 0 ? 1 : 0) }
            return min(1, max(0, Double(spent.minor) / Double(available.minor)))
        }

        public var isOver: Bool { available.map { spent.minor > $0.minor } ?? false }
    }

    public var month: MonthKey
    public var period: ClosedRange<CalendarDay>
    /// Ingresos reales del periodo (sin transferencias entre cuentas).
    public var income: Money
    /// Lo que se reparte: los ingresos previstos si los hay; si no, los reales.
    public var base: Money
    public var groups: [GroupProgress]
    /// Categorías de gasto con límite o con gasto este mes, por grupo y nombre.
    public var lines: [CategoryLine]
    /// Gastos sin categoría.
    public var uncategorized: Money
    /// De dónde vienen los ingresos: nombre de la categoría (o "Sin categoría") e importe.
    public var incomeSources: [IncomeSource]
    /// Lo neto de cada fuente de ingreso, también las que quedan en negativo porque se devolvió más de lo que entró (el río).
    public var incomeTotals: [IncomeSource] = []
    /// Arrastre del periodo anterior por categoría (vacío si el presupuesto no arrastra).
    public var carried: [UUID: Money] = [:]
    /// % a partir del que avisa.
    public var warnPercent: Int = 80

    /// Un origen de ingresos del periodo: categoría (o "Sin categoría") e importe.
    public struct IncomeSource: Hashable, Sendable {
        public var title: String
        public var amount: Money
    }

    public var totalSpent: Money { groups.reduce(Money.zero) { $0 + $1.spent } + uncategorized }
    /// «Te queda»: los ingresos previstos (o, sin ellos, los cobrados; `base`) menos lo gastado. Negativo es que se ha gastado
    /// más. Decisión del dueño del 28-dic-2026, igual en las tres apps; casos en `testdata/vectors/te_queda.json`. En Flujo de
    /// caja «Te queda» sale de lo que ha entrado y salido de verdad (`River`).
    public var remaining: Money { base - totalSpent }

    public func lines(in group: BudgetGroup) -> [CategoryLine] {
        lines.filter { $0.category.budgetGroup == group }
    }

    public init(budget: Budget?, month: MonthKey, startDay: Int = 1,
                categories: [BudgetCategory], movements: [Movement]) {
        let range = month.period(startDay: startDay)
        self.init(budget: budget, period: BudgetPeriod(start: range.lowerBound, end: range.upperBound),
                  categories: categories, movements: movements)
        self.month = month
    }

    /// - Parameter carried: arrastre por categoría (``BudgetCarryOver/amounts(previous:)``); sólo cuenta si el presupuesto arrastra.
    public init(budget: Budget?, period budgetPeriod: BudgetPeriod, categories: [BudgetCategory],
                movements: [Movement], carried: [UUID: Money] = [:]) {
        self.month = budgetPeriod.month
        period = budgetPeriod.range
        let carriedByCategory = budget?.carryOver == true ? carried : [:]
        self.carried = carriedByCategory
        warnPercent = budget?.warnPercent ?? 80
        let range = period
        let inPeriod = movements.filter { !$0.excluded && range.contains($0.bookedOn) }
        let byId = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })

        var income = 0
        var incomeByTitle: [String: Int] = [:]
        var spentByCategory: [UUID: Int] = [:]
        var uncategorized = 0
        let transfers = Movement.uncategorizedTransferIds(in: inPeriod, categoryIds: Set(byId.keys))
        for movement in inPeriod {
            let category = movement.categoryId.flatMap { byId[$0] }
            switch category?.kind {
            case .transfer:
                continue
            case nil where transfers.contains(movement.id):
                continue
            case .income:
                income += movement.amount.minor
                incomeByTitle[category!.name, default: 0] += movement.amount.minor
            case .expense:
                spentByCategory[category!.id, default: 0] -= movement.amount.minor
            case nil:
                if movement.amount.minor > 0 {
                    income += movement.amount.minor
                    incomeByTitle[localized("Sin categoría"), default: 0] += movement.amount.minor
                } else {
                    uncategorized -= movement.amount.minor
                }
            }
        }

        // Las categorías de gasto sin grupo cuentan como gasto sin clasificar.
        for category in categories where category.kind == .expense && category.budgetGroup == nil {
            uncategorized += spentByCategory[category.id] ?? 0
        }
        self.income = Money(minor: income)
        incomeSources = incomeByTitle.filter { $0.value > 0 }
            .sorted { $0.value != $1.value ? $0.value > $1.value : $0.key < $1.key }
            .map { IncomeSource(title: $0.key, amount: Money(minor: $0.value)) }
        incomeTotals = incomeByTitle.filter { $0.value != 0 }.sorted { $0.key < $1.key }
            .map { IncomeSource(title: $0.key, amount: Money(minor: $0.value)) }
        self.uncategorized = Money(minor: uncategorized)
        let template = budget?.template ?? .fiftyThirtyTwenty
        let expected = budget?.expectedIncome ?? .zero
        base = expected.minor > 0 ? expected : Money(minor: max(income, 0))
        let allocation = template.allocate(base)

        groups = BudgetGroup.allCases.map { group in
            let spent = categories.filter { $0.budgetGroup == group }.reduce(0) { $0 + (spentByCategory[$1.id] ?? 0) }
            return GroupProgress(group: group, allocated: allocation[group] ?? .zero, spent: Money(minor: spent))
        }

        let order = Dictionary(uniqueKeysWithValues: BudgetGroup.allCases.enumerated().map { ($1, $0) })
        lines = categories
            .filter { $0.kind == .expense }
            .compactMap { category -> CategoryLine? in
                let limit = budget?.limits[category.id]
                let spent = spentByCategory[category.id] ?? 0
                guard limit != nil || spent != 0 else { return nil }
                return CategoryLine(category: category, limit: limit, spent: Money(minor: spent),
                                    carried: limit == nil ? .zero : (carriedByCategory[category.id] ?? .zero))
            }
            .sorted {
                let a = order[$0.category.budgetGroup ?? .wants] ?? 3, b = order[$1.category.budgetGroup ?? .wants] ?? 3
                return a != b ? a < b : $0.category.name.localizedStandardCompare($1.category.name) == .orderedAscending
            }
    }
}
