import Foundation

// MARK: - Patrimonio neto

/// Lo que se tiene menos lo que se debe, con las cuentas no archivadas.
/// Una cuenta con saldo negativo (tarjeta, préstamo, descubierto) cuenta como deuda.
/// Lo que se tiene incluye la cartera de inversiones (`investments`), si se le pasan los activos.
public struct NetWorthPoint: Hashable, Sendable, Identifiable {
    public var month: MonthKey
    /// Suma de los saldos positivos y de la cartera.
    public var assets: Money
    /// Suma de los saldos negativos, en positivo.
    public var liabilities: Money
    /// La parte de `assets` que es la cartera: el valor de los activos que cuentan.
    public var investments: Money

    public var net: Money { assets - liabilities }
    /// Lo que hay en las cuentas que suman, sin inversiones ni deudas: «Saldo total».
    public var inAccounts: Money { assets - investments }
    public var id: MonthKey { month }

    public init(month: MonthKey, assets: Money, liabilities: Money, investments: Money = .zero) {
        self.month = month
        self.assets = assets
        self.liabilities = liabilities
        self.investments = investments
    }

    public init(month: MonthKey, balances: [Money], investments: Money = .zero) {
        self.init(month: month,
                  assets: Money(minor: balances.filter { $0.minor > 0 }.reduce(0) { $0 + $1.minor } + investments.minor),
                  liabilities: Money(minor: balances.filter { $0.minor < 0 }.reduce(0) { $0 - $1.minor }),
                  investments: investments)
    }
}

extension Portfolio {
    /// Lo que el patrimonio necesita de la cartera para rehacerla en cualquier día.
    struct Inputs {
        var holdings: [Holding]
        var trades: [InvestmentTrade]
        var prices: [HoldingPrice]
    }
}

public enum NetWorth {
    /// Patrimonio de hoy con los saldos actuales y, si se pasan, los activos de la cartera.
    ///
    /// Regla del patrimonio con inversiones (la misma en Android, con vectores en `testdata/vectors/net_worth.json`;
    /// decisión en docs/decisiones/patrimonio-con-inversiones.md):
    /// - La cartera suma: valor de los activos no archivados con participaciones, al precio actual.
    /// - Un activo situado en una cuenta sin «Contar en el patrimonio» no suma.
    /// - El saldo de una cuenta de tipo «Inversión» no suma si su saldo lo incluye todo o está sin contestar,
    ///   y hay algún activo en esa cuenta o en «Ninguna cuenta». Con «solo efectivo» suma, como las demás.
    public static func current(accounts: [Account], balances: [UUID: Money], today: CalendarDay = CalendarDay(),
                               holdings: [Holding] = [], trades: [InvestmentTrade] = []) -> NetWorthPoint {
        let held = Valuation(accounts: accounts, holdings: holdings, trades: trades, through: nil)
        return NetWorthPoint(month: MonthKey(today), balances: accounts.filter(held.countsToday).map { balances[$0.id] ?? $0.openingBalance },
                             investments: held.value { $0.price })
    }

    /// Las cuentas que suman en `NetWorthPoint.inAccounts`, con su saldo: las que cuentan y están en positivo.
    public static func inAccounts(_ accounts: [Account], balances: [UUID: Money], holdings: [Holding],
                                  trades: [InvestmentTrade]) -> [(account: Account, balance: Money)] {
        let held = Valuation(accounts: accounts, holdings: holdings, trades: trades, through: nil)
        return accounts.filter(held.countsToday).map { (account: $0, balance: balances[$0.id] ?? $0.openingBalance) }
            .filter { $0.balance.minor > 0 }
    }

    /// Cuentas de tipo «Inversión» que hay que preguntar: sin contestar, activas, en el patrimonio y con algún
    /// activo en ellas o en «Ninguna cuenta». Una pregunta por cuenta, en el orden en que llegan.
    public static func unanswered(accounts: [Account], holdings: [Holding], trades: [InvestmentTrade]) -> [Account] {
        let held = Valuation(accounts: accounts, holdings: holdings, trades: trades, through: nil)
        return accounts.filter { account in
            account.kind == .investment && account.balanceIncludes == nil && !account.isArchived
                && account.includeInNetWorth && !held.balanceCounts(account)
        }
    }

    /// Patrimonio al final de cada uno de los últimos `months` meses (el último, el de `through`),
    /// rehecho a partir del saldo inicial de cada cuenta y sus movimientos.
    ///
    /// Reglas (las mismas en Android, con vectores en `testdata/vectors/net_worth.json`):
    /// - El saldo inicial cuenta desde el día de alta de la cuenta (`createdAt`), o desde su primer
    ///   movimiento si es anterior (movimientos importados): es el saldo de antes de todos sus movimientos.
    ///   Antes de eso la cuenta no existía y suma 0. Sin `createdAt` cuenta desde siempre.
    /// - Una cuenta archivada sigue en los meses que terminan antes del día en que se archivó.
    /// - La cartera, con la regla de `current`, mirada a fin de cada mes: participaciones de ese día por el último
    ///   precio conocido (`PriceHistory`). El mes `through` usa el precio actual de cada activo, como `current`.
    public static func history(accounts: [Account], movements: [Movement], months: Int = 12, through: MonthKey,
                               holdings: [Holding] = [], trades: [InvestmentTrade] = [],
                               prices: [HoldingPrice] = []) -> [NetWorthPoint] {
        rebuilt(accounts: accounts, movements: movements, months: months, through: through,
                portfolio: Portfolio.Inputs(holdings: holdings, trades: trades, prices: prices))
    }

    /// Lo mismo con los movimientos reducidos de `FinanceService.movementAmounts`.
    public static func history(accounts: [Account], amounts: [MovementAmount], months: Int = 12, through: MonthKey,
                               holdings: [Holding] = [], trades: [InvestmentTrade] = [],
                               prices: [HoldingPrice] = []) -> [NetWorthPoint] {
        rebuilt(accounts: accounts, movements: amounts, months: months, through: through,
                portfolio: Portfolio.Inputs(holdings: holdings, trades: trades, prices: prices))
    }

    private static func rebuilt<M: AccountAmount>(accounts: [Account], movements: [M], months: Int, through: MonthKey,
                                                  portfolio: Portfolio.Inputs) -> [NetWorthPoint] {
        let (holdings, trades) = (portfolio.holdings, portfolio.trades)
        let counted = accounts.filter(\.includeInNetWorth)
        let ids = Set(counted.map(\.id))
        let byAccount = Dictionary(grouping: movements.filter { ids.contains($0.accountId) }, by: \.accountId)
            .mapValues { $0.sorted { $0.bookedOn < $1.bookedOn } }
        let series = Dictionary(holdings.map { ($0.id, PriceHistory.points(for: $0, prices: portfolio.prices, trades: trades)) },
                                uniquingKeysWith: { first, _ in first })
        var points: [NetWorthPoint] = []
        for offset in stride(from: months - 1, through: 0, by: -1) {
            let month = through.adding(months: -offset)
            let lastDay = month.adding(months: 1).firstDay.adding(days: -1)
            let held = Valuation(accounts: accounts, holdings: holdings, trades: trades, through: lastDay)
            let balances = counted.compactMap { account -> Money? in
                if let archived = account.archivedAt, CalendarDay(archived) <= lastDay { return nil }
                guard held.balanceCounts(account) else { return nil }
                let done = (byAccount[account.id] ?? []).prefix { $0.bookedOn <= lastDay }
                let opened = account.createdAt.map { CalendarDay($0) <= lastDay } ?? true
                guard opened || !done.isEmpty else { return nil }
                let moved = done.reduce(0) { $0 + $1.amount.minor }
                return Money(minor: account.openingBalance.minor + moved, currency: account.currency)
            }
            let investments = held.value { holding in
                offset == 0 ? holding.price
                    : PriceHistory.price(on: lastDay, in: series[holding.id] ?? [], fallback: holding.price)
            }
            points.append(NetWorthPoint(month: month, balances: balances, investments: investments))
        }
        return points
    }

    /// Los activos con participaciones un día (o hoy) y qué saldos de cuentas de inversión dejan de sumar por ellos.
    struct Valuation {
        /// Activos no archivados con participaciones, con cuántas.
        var held: [(holding: Holding, quantity: Decimal)]
        /// Los que suman: no están en una cuenta sin «Contar en el patrimonio».
        var counted: [(holding: Holding, quantity: Decimal)]
        /// Dónde están los activos con participaciones; nil = en «Ninguna cuenta» (o en una cuenta que no se conoce).
        var locations: Set<UUID?>

        init(accounts: [Account], holdings: [Holding], trades: [InvestmentTrade], through day: CalendarDay?) {
            let byId = Dictionary(accounts.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            held = holdings.filter { !$0.isArchived }
                .map { (holding: $0, quantity: Position.quantity(of: $0.id, in: trades, through: day)) }
                .filter { $0.quantity > 0 }
            // Un activo en otra moneda no se suma sin convertir (docs/decisiones/varias-monedas.md): se queda fuera.
            counted = held.filter { item in
                item.holding.currency == AppRegion.currency
                    && (item.holding.accountId.flatMap { byId[$0] }?.includeInNetWorth ?? true)
            }
            locations = Set(held.map { item in item.holding.accountId.flatMap { byId[$0] }?.id })
        }

        /// Si el saldo de la cuenta suma (regla 2 y 3 de la decisión).
        func balanceCounts(_ account: Account) -> Bool {
            guard account.kind == .investment, account.balanceIncludes != .cash else { return true }
            return !locations.contains(account.id) && !locations.contains(nil)
        }

        /// Si su saldo de hoy entra en el patrimonio.
        func countsToday(_ account: Account) -> Bool { !account.isArchived && account.includeInNetWorth && balanceCounts(account) }

        /// Valor de los activos que suman, con el precio que se elija para cada uno.
        func value(price: (Holding) -> Decimal) -> Money {
            Money(minor: counted.reduce(0) { $0 + Money(decimal: $1.quantity * price($1.holding)).minor })
        }
    }
}

/// Predicción del patrimonio hasta final de año: sigue el cambio medio mensual de los últimos meses.
public struct NetWorthProjection: Hashable, Sendable {
    public struct Point: Hashable, Sendable, Identifiable {
        public var month: MonthKey
        public var net: Money
        public var id: MonthKey { month }
    }

    /// Cambio medio al mes que se ha usado.
    public var monthlyChange: Money
    /// Un punto por mes, desde el último real (incluido) hasta diciembre.
    public var points: [Point]

    public var endOfYear: Money { points.last?.net ?? .zero }

    /// - Parameter history: patrimonio a final de cada mes, del más antiguo al actual (el último es el mes en curso).
    ///   Se usan como mucho los últimos 6 cambios. Hacen falta al menos 2 puntos, y no se predice en diciembre.
    public init?(history: [NetWorthPoint], maxChanges: Int = 6) {
        guard history.count >= 2, let last = history.last, last.month.month < 12 else { return nil }
        let recent = Array(history.suffix(maxChanges + 1))
        let changes = recent.count - 1
        let total = recent.last!.net.minor - recent.first!.net.minor
        let average = Int((Double(total) / Double(changes)).rounded())
        monthlyChange = Money(minor: average)
        var points = [Point(month: last.month, net: last.net)]
        var month = last.month
        var net = last.net.minor
        while month.month < 12 {
            month = month.adding(months: 1)
            net += average
            points.append(Point(month: month, net: Money(minor: net)))
        }
        self.points = points
    }
}

// MARK: - Score crediticio

/// Score crediticio apuntado a mano. Es personal: sólo lo ve quien lo apunta.
public struct CreditScore: Identifiable, Hashable, Codable, Sendable {
    public let id: UUID
    public var score: Int
    public var maxScore: Int
    public var provider: String?
    public var recordedOn: CalendarDay
    public var note: String?

    public init(id: UUID = UUID(), score: Int, maxScore: Int = 850, provider: String? = nil,
                recordedOn: CalendarDay = CalendarDay(), note: String? = nil) {
        self.id = id
        self.score = score
        self.maxScore = maxScore
        self.provider = provider
        self.recordedOn = recordedOn
        self.note = note
    }

    public enum Rating: String, Sendable, CaseIterable {
        case excellent, good, fair, poor

        public var title: String {
            switch self {
            case .excellent: localized("Excelente")
            case .good: localized("Bueno")
            case .fair: localized("Regular")
            case .poor: localized("Mejorable")
            }
        }
    }

    public var fraction: Double { maxScore > 0 ? min(1, max(0, Double(score) / Double(maxScore))) : 0 }

    /// Tramos orientativos sobre la escala del proveedor (en 850: 740, 670 y 580).
    public var rating: Rating {
        switch fraction {
        case 0.87...: .excellent
        case 0.79..<0.87: .good
        case 0.68..<0.79: .fair
        default: .poor
        }
    }

    public var trimmedProvider: String? {
        let text = provider?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return text.isEmpty ? nil : text
    }

    public enum Issue: Equatable, Sendable {
        case scaleOutOfRange
        /// Con el máximo de la escala.
        case scoreOutOfRange(max: Int)
        case providerTooLong
        case noteTooLong
    }

    public var issue: Issue? {
        if !(100...1000).contains(maxScore) { return .scaleOutOfRange }
        if score < 0 || score > maxScore { return .scoreOutOfRange(max: maxScore) }
        if let provider = trimmedProvider, provider.count > 60 { return .providerTooLong }
        if let note, note.count > 200 { return .noteTooLong }
        return nil
    }

    enum CodingKeys: String, CodingKey {
        case id, score, provider, note
        case maxScore = "max_score"
        case recordedOn = "recorded_on"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(UUID.self, forKey: .id)
        score = try c.decode(Int.self, forKey: .score)
        maxScore = try c.decode(Int.self, forKey: .maxScore)
        provider = try c.decodeIfPresent(String.self, forKey: .provider)
        recordedOn = try c.decode(CalendarDay.self, forKey: .recordedOn)
        note = try c.decodeIfPresent(String.self, forKey: .note)
    }

    /// Codifica todas las columnas que lee `init(from:)`, para guardarlas y volver a leerlas igual.
    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(score, forKey: .score)
        try c.encode(maxScore, forKey: .maxScore)
        try c.encode(provider, forKey: .provider)
        try c.encode(recordedOn, forKey: .recordedOn)
        try c.encode(note, forKey: .note)
    }
}

// MARK: - Informes

/// Informe de gastos o ingresos de un periodo, por categoría y por mes.
public struct SpendingReport: Hashable, Sendable {
    public enum Kind: String, CaseIterable, Sendable {
        case expense, income

        public var title: String {
            switch self {
            case .expense: localized("Gastos")
            case .income: localized("Ingresos")
            }
        }
    }

    public struct Row: Hashable, Sendable, Identifiable {
        public var id: String
        public var title: String
        public var icon: String?
        public var amount: Money
        public var count: Int
        /// Parte del total, entre 0 y 1.
        public var share: Double
    }

    public struct MonthTotal: Hashable, Sendable, Identifiable {
        public var month: MonthKey
        public var amount: Money
        public var id: MonthKey { month }
    }

    public var kind: Kind
    public var range: ClosedRange<CalendarDay>
    public var total: Money
    public var byCategory: [Row]
    public var byMonth: [MonthTotal]
    /// Lo de cada día que tiene algo; sumados dan `total`.
    public var byDay: [CalendarDay: Money]

    /// Días que abarca el informe (los dos extremos incluidos).
    public var dayCount: Int { range.lowerBound.days(until: range.upperBound) + 1 }

    /// Media por día del periodo, redondeada al céntimo.
    public var averagePerDay: Money {
        let days = max(1, dayCount)
        return Money(minor: Int((Double(total.minor) / Double(days)).rounded()))
    }

    /// Cambio frente a otro informe (normalmente el del periodo anterior): diferencia y porcentaje.
    /// El porcentaje es nil si antes no había nada con qué comparar.
    public func change(from previous: SpendingReport) -> (difference: Money, percent: Int?) {
        let difference = total - previous.total
        guard previous.total.minor > 0 else { return (difference, nil) }
        let percent = (Double(difference.minor) / Double(previous.total.minor) * 100).rounded()
        return (difference, Int(percent))
    }

    public var averagePerMonth: Money {
        byMonth.isEmpty ? .zero : Money(minor: (total.minor + byMonth.count / 2) / byMonth.count)
    }

    /// - Parameter categoryIds: si no está vacío, sólo esas categorías.
    /// - Parameter accountIds: si no está vacío, sólo esas cuentas.
    /// - Parameter monthStartDay: día en que empieza el mes del hogar; los meses de `byMonth` son esos periodos.
    public init(movements: [Movement], categories: [BudgetCategory], range: ClosedRange<CalendarDay>,
                kind: Kind = .expense, categoryIds: Set<UUID> = [], accountIds: Set<UUID> = [], monthStartDay: Int = 1) {
        self.kind = kind
        self.range = range
        let byId = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })

        var totals: [String: (title: String, icon: String?, minor: Int, count: Int)] = [:]
        var months: [MonthKey: Int] = [:]
        var days: [CalendarDay: Money] = [:]
        var total = 0
        let inRange = movements.filter { !$0.excluded && range.contains($0.bookedOn) }
        // Antes del filtro de cuentas: la otra pata de un traspaso puede estar en una cuenta que no se mira.
        let transfers = Movement.uncategorizedTransferIds(in: inRange, categoryIds: Set(byId.keys))
        for movement in inRange {
            if !accountIds.isEmpty && !accountIds.contains(movement.accountId) { continue }
            let category = movement.categoryId.flatMap { byId[$0] }
            if category?.kind == .transfer || transfers.contains(movement.id) { continue }
            let matches: Bool
            switch kind {
            case .expense: matches = category.map { $0.kind == .expense } ?? movement.amount.isNegative
            case .income: matches = category.map { $0.kind == .income } ?? !movement.amount.isNegative
            }
            guard matches else { continue }
            if !categoryIds.isEmpty && !(category.map { categoryIds.contains($0.id) } ?? false) { continue }
            // Gastos en positivo; una devolución dentro de una categoría de gasto lo resta.
            let value = kind == .expense ? -movement.amount.minor : movement.amount.minor
            let key = category?.id.uuidString ?? "sin-categoria"
            var entry = totals[key] ?? (title: category?.name ?? localized("Sin categoría"), icon: category?.icon, minor: 0, count: 0)
            entry.minor += value
            entry.count += 1
            totals[key] = entry
            months[MonthKey.containing(movement.bookedOn, startDay: monthStartDay), default: 0] += value
            days[movement.bookedOn, default: .zero].minor += value
            total += value
        }
        self.total = Money(minor: total)
        byDay = days
        byCategory = totals.map { key, entry in
            Row(id: key, title: entry.title, icon: entry.icon, amount: Money(minor: entry.minor), count: entry.count,
                share: total > 0 ? max(0, Double(entry.minor) / Double(total)) : 0)
        }
        .sorted { $0.amount.minor != $1.amount.minor ? $0.amount.minor > $1.amount.minor : $0.title < $1.title }

        var monthList: [MonthTotal] = []
        var month = MonthKey.containing(range.lowerBound, startDay: monthStartDay)
        let last = MonthKey.containing(range.upperBound, startDay: monthStartDay)
        while month <= last {
            monthList.append(MonthTotal(month: month, amount: Money(minor: months[month] ?? 0)))
            month = month.adding(months: 1)
        }
        byMonth = monthList
    }
}

/// Periodos rápidos para los informes.
public enum ReportPeriod: String, CaseIterable, Sendable, Identifiable {
    case thisMonth, lastMonth, last3Months, last6Months, thisYear, last12Months

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .thisMonth: localized("Este mes")
        case .lastMonth: localized("El mes pasado")
        case .last3Months: localized("Últimos 3 meses")
        case .last6Months: localized("Últimos 6 meses")
        case .thisYear: localized("Este año")
        case .last12Months: localized("Últimos 12 meses")
        }
    }

    /// El mismo tramo justo antes, para comparar: este mes hasta hoy frente al mes pasado hasta el mismo día,
    /// los últimos 3 meses frente a los 3 anteriores, este año hasta hoy frente al año pasado hasta el mismo día.
    public func previousRange(today: CalendarDay = CalendarDay(), monthStartDay: Int = 1) -> ClosedRange<CalendarDay> {
        let current = range(today: today, monthStartDay: monthStartDay)
        let shift: Int
        switch self {
        case .thisMonth, .lastMonth: shift = 1
        case .last3Months: shift = 3
        case .last6Months: shift = 6
        case .thisYear, .last12Months: shift = 12
        }
        let start = Self.shifted(current.lowerBound, months: -shift, startDay: monthStartDay)
        // Un mes completo se compara con el periodo anterior completo (31 de marzo → 28 de febrero, no 3 de marzo).
        let end = self == .lastMonth
            ? MonthKey.containing(start, startDay: monthStartDay).period(startDay: monthStartDay).upperBound
            : Self.shifted(current.upperBound, months: -shift, startDay: monthStartDay)
        return start...max(start, end)
    }

    /// Mismo día dentro de su periodo del hogar, [months] meses antes; sin pasarse del final de ese periodo.
    private static func shifted(_ day: CalendarDay, months: Int, startDay: Int) -> CalendarDay {
        let key = MonthKey.containing(day, startDay: startDay)
        let offset = key.period(startDay: startDay).lowerBound.days(until: day)
        let target = key.adding(months: months).period(startDay: startDay)
        return min(target.upperBound, target.lowerBound.adding(days: offset))
    }

    /// "el mes pasado", "los 3 meses anteriores"… para la frase de la comparación.
    public var previousTitle: String {
        switch self {
        case .thisMonth: localized("el mes pasado a estas alturas")
        case .lastMonth: localized("el mes anterior")
        case .last3Months: localized("los 3 meses anteriores")
        case .last6Months: localized("los 6 meses anteriores")
        case .thisYear: localized("el año pasado a estas alturas")
        case .last12Months: localized("los 12 meses anteriores")
        }
    }

    /// Periodos del hogar: empiezan el día `monthStartDay`, como el presupuesto. "Este año" son los periodos
    /// del año del mes en curso (con inicio 25, el primero es del 25 de diciembre anterior).
    public func range(today: CalendarDay = CalendarDay(), monthStartDay: Int = 1) -> ClosedRange<CalendarDay> {
        let month = MonthKey.containing(today, startDay: monthStartDay)
        switch self {
        case .thisMonth: return month.period(startDay: monthStartDay).lowerBound...today
        case .lastMonth: return month.adding(months: -1).period(startDay: monthStartDay)
        case .last3Months: return month.adding(months: -2).period(startDay: monthStartDay).lowerBound...today
        case .last6Months: return month.adding(months: -5).period(startDay: monthStartDay).lowerBound...today
        case .thisYear: return MonthKey(year: month.year, month: 1).period(startDay: monthStartDay).lowerBound...today
        case .last12Months: return month.adding(months: -11).period(startDay: monthStartDay).lowerBound...today
        }
    }
}

// MARK: - Presupuesto flexible

/// Presupuesto flexible: de lo que entra se apartan los pagos fijos y el ahorro,
/// y lo que queda es un solo número para todo lo demás.
public struct FlexBudget: Hashable, Sendable {
    public var income: Money
    /// Pagos fijos previstos del mes (suscripciones y gastos esenciales).
    public var fixed: Money
    /// Ahorro previsto según el reparto del presupuesto.
    public var savings: Money
    /// Lo gastado en categorías de pagos fijos.
    public var fixedSpent: Money
    /// Lo gastado en todo lo demás (incluido lo que no tiene categoría).
    public var flexibleSpent: Money
    public var daysLeft: Int

    /// Lo que se puede gastar en lo flexible este mes.
    public var flexible: Money { income - fixed - savings }
    public var remaining: Money { flexible - flexibleSpent }
    public var fraction: Double {
        guard flexible.minor > 0 else { return flexibleSpent.minor > 0 ? 1 : 0 }
        return min(1, max(0, Double(flexibleSpent.minor) / Double(flexible.minor)))
    }
    public var isOver: Bool { remaining.isNegative }
    /// Lo que se puede gastar al día hasta final de mes.
    public var perDay: Money? {
        guard daysLeft > 0, remaining.minor > 0 else { return nil }
        return Money(minor: remaining.minor / daysLeft)
    }

    public init(report: BudgetReport, series: [RecurringSeries], today: CalendarDay) {
        income = report.base
        savings = report.groups.first { $0.group == .savings }?.allocated ?? .zero
        let start = report.period.lowerBound
        let active = series.filter { !$0.isArchived && $0.kind != .income }
        fixed = active.monthlyTotal(of: .subscription, on: start) + active.monthlyTotal(of: .essential, on: start)
        let fixedCategories = Set(active.compactMap(\.categoryId))
        var fixedSpent = 0, flexibleSpent = report.uncategorized.minor
        for line in report.lines {
            if fixedCategories.contains(line.category.id) {
                fixedSpent += line.spent.minor
            } else if line.category.budgetGroup == .savings || line.category.budgetGroup == nil {
                // El ahorro va aparte; las categorías sin grupo ya están en uncategorized.
                continue
            } else {
                flexibleSpent += line.spent.minor
            }
        }
        self.fixedSpent = Money(minor: fixedSpent)
        self.flexibleSpent = Money(minor: flexibleSpent)
        daysLeft = report.period.contains(today) ? today.days(until: report.period.upperBound) + 1 : 0
    }
}

// MARK: - Avisos de límites

/// Avisos de que una categoría o un grupo del presupuesto llega al 80 % o se pasa.
public struct BudgetAlert: Hashable, Sendable, Identifiable {
    /// Estable por mes, categoría y umbral: así cada aviso sale una sola vez.
    public var id: String
    public var title: String
    public var body: String
}

public enum BudgetAlertPlanner {
    public static let prefix = "stm.budget."
    public static let thresholds = [80, 100]

    public static func alerts(for report: BudgetReport) -> [BudgetAlert] {
        // Por periodo: el id lleva el primer día, para que cada periodo avise una vez.
        let month = report.period.lowerBound.day == 1
            ? String(format: "%04d-%02d", report.month.year, report.month.month)
            : report.period.lowerBound.iso
        let thresholds = [min(max(report.warnPercent, 50), 100), 100]
        var alerts: [BudgetAlert] = []
        for line in report.lines {
            guard let limit = line.limit, limit.minor > 0 else { continue }
            if let alert = alert(id: "\(prefix)\(month).\(line.category.id.uuidString)", name: line.category.name,
                                 spent: line.spent, limit: line.available ?? limit, thresholds: thresholds) {
                alerts.append(alert)
            }
        }
        for group in report.groups where group.allocated.minor > 0 && group.group != .savings {
            if let alert = alert(id: "\(prefix)\(month).\(group.group.rawValue)", name: group.group.title,
                                 spent: group.spent, limit: group.allocated, thresholds: thresholds) {
                alerts.append(alert)
            }
        }
        return alerts
    }

    private static func alert(id: String, name: String, spent: Money, limit: Money,
                              thresholds: [Int] = BudgetAlertPlanner.thresholds) -> BudgetAlert? {
        guard limit.minor > 0 else { return nil }
        let percent = spent.minor * 100 / limit.minor
        guard let reached = thresholds.last(where: { percent >= $0 }) else { return nil }
        if reached >= 100 {
            let title = spent.minor > limit.minor ? localized("Te has pasado en \(name)") : localized("Has llegado al límite en \(name)")
            return BudgetAlert(id: "\(id).\(reached)", title: title,
                               body: localized("Llevas \(spent.formatted()) de \(limit.formatted()) en este periodo."))
        }
        return BudgetAlert(id: "\(id).\(reached)", title: localized("\(name): ya llevas el \(percent) %"),
                           body: localized("Has gastado \(spent.formatted()) de \(limit.formatted()). Quedan \((limit - spent).formatted())."))
    }
}

// MARK: - Tramos del patrimonio (igual que en Android)

/// Tramo del gráfico de patrimonio: 1M, 6M, 1A o Todo.
public enum NetWorthRange: String, CaseIterable, Sendable, Identifiable {
    case oneMonth, sixMonths, oneYear, all

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .oneMonth: localized("1M")
        case .sixMonths: localized("6M")
        case .oneYear: localized("1A")
        case .all: localized("Todo")
        }
    }

    /// Para la frase del cambio: "+120 € en 6 meses".
    public var caption: String {
        switch self {
        case .oneMonth: localized("en 1 mes")
        case .sixMonths: localized("en 6 meses")
        case .oneYear: localized("en 1 año")
        case .all: localized("desde el principio")
        }
    }

    /// Puntos del gráfico (final de cada mes); el primero es el punto de partida.
    /// "Todo" va desde el mes del primer movimiento, y siempre hay al menos 2.
    public func months(firstMovement: CalendarDay?, through: MonthKey) -> Int {
        switch self {
        case .oneMonth: return 2
        case .sixMonths: return 7
        case .oneYear: return 13
        case .all:
            guard let first = firstMovement.map(MonthKey.init) else { return 2 }
            let span = (through.year - first.year) * 12 + (through.month - first.month) + 1
            return max(2, span)
        }
    }

    /// Cuánto ha cambiado el patrimonio entre el primer y el último punto.
    public static func change(_ history: [NetWorthPoint]) -> Money {
        guard let first = history.first, let last = history.last else { return .zero }
        return last.net - first.net
    }
}

// MARK: - Resumen del mes (igual que en Android)

public enum MonthSummary {
    /// Lo gastado en el mes del hogar de `today` hasta hoy. Los traspasos no cuentan; una devolución resta.
    public static func spent(movements: [Movement], categories: [BudgetCategory],
                             today: CalendarDay = CalendarDay(), monthStartDay: Int = 1) -> Money {
        SpendingReport(movements: movements, categories: categories,
                       range: ReportPeriod.thisMonth.range(today: today, monthStartDay: monthStartDay),
                       kind: .expense, monthStartDay: monthStartDay).total
    }

    /// Cuánto ha cambiado el patrimonio en el mes del hogar de `today` hasta hoy: la suma de los movimientos
    /// de las cuentas que cuentan. Una cuenta archivada cuenta hasta el día en que se archivó (como `NetWorth.history`).
    /// Los traspasos entre cuentas propias se anulan solos.
    ///
    /// Con los activos, también el cambio de valor de la cartera desde el día antes de empezar el mes (si no,
    /// comprar un fondo parecería una pérdida), y sin los movimientos de las cuentas de inversión cuyo saldo no
    /// suma hoy o no sumaba al empezar el mes (regla de `NetWorth.current`); la que cambia entra o sale con su saldo. Mismos vectores que en Android (`net_worth.json`, `monthChange`).
    public static func netWorthChange(accounts: [Account], movements: [Movement],
                                      today: CalendarDay = CalendarDay(), monthStartDay: Int = 1,
                                      holdings: [Holding] = [], trades: [InvestmentTrade] = [],
                                      prices: [HoldingPrice] = []) -> Money {
        let now = NetWorth.Valuation(accounts: accounts, holdings: holdings, trades: trades, through: nil)
        let start = MonthKey.containing(today, startDay: monthStartDay).period(startDay: monthStartDay).lowerBound
        let before = start.adding(days: -1)
        let then = NetWorth.Valuation(accounts: accounts, holdings: holdings, trades: trades, through: before)
        // Cuentas que suman hoy y también sumaban el día antes de empezar el mes: cuentan sus movimientos del mes.
        let counted = Dictionary(accounts.filter { $0.includeInNetWorth && now.balanceCounts($0) && then.balanceCounts($0) }
                                     .map { ($0.id, $0) },
                                 uniquingKeysWith: { first, _ in first })
        let series = Dictionary(holdings.map { ($0.id, PriceHistory.points(for: $0, prices: prices, trades: trades)) },
                                uniquingKeysWith: { first, _ in first })
        let portfolio = now.value { $0.price }.minor
            - then.value { PriceHistory.price(on: before, in: series[$0.id] ?? [], fallback: $0.price) }.minor
        // Una cuenta de inversión que empieza o deja de sumar dentro del mes (porque aparece o se vacía un activo):
        // entra o sale con su saldo entero, como en `NetWorth.history`. Si no, «Este mes» no cuadraría con la evolución.
        let switched = accounts.filter { account in
            account.includeInNetWorth && account.archivedAt == nil && now.balanceCounts(account) != then.balanceCounts(account)
        }.reduce(0) { sum, account in
            let own = movements.filter { $0.accountId == account.id }
            func balance(through day: CalendarDay) -> Int {
                let done = own.filter { $0.bookedOn <= day }
                let opened = account.createdAt.map { CalendarDay($0) <= day } ?? true
                guard opened || !done.isEmpty else { return 0 }
                return account.openingBalance.minor + done.reduce(0) { $0 + $1.amount.minor }
            }
            return now.balanceCounts(account) ? sum + balance(through: today) : sum - balance(through: before)
        }
        return Money(minor: portfolio + switched + movements
            .filter { movement in
                guard let account = counted[movement.accountId], movement.bookedOn >= start, movement.bookedOn <= today else {
                    return false
                }
                return account.archivedAt.map { movement.bookedOn < CalendarDay($0) } ?? true
            }
            .reduce(0) { $0 + $1.amount.minor })
    }
}

// MARK: - Categoría que más sube (igual que en Android)

/// La categoría de gasto que más sube de un mes al anterior.
public struct BiggestRise: Hashable, Sendable {
    public var title: String
    public var icon: String?
    /// Subida en %, o nil si el mes anterior no se gastó nada en ella.
    public var percent: Int?
    public var previous: MonthKey

    /// - Parameter month: mes del hogar (con `MonthKey.containing`); cada mes abarca su `MonthKey.period`.
    public static func find(movements: [Movement], categories: [BudgetCategory], month: MonthKey,
                            monthStartDay: Int = 1) -> BiggestRise? {
        func rows(_ m: MonthKey) -> [String: SpendingReport.Row] {
            let report = SpendingReport(movements: movements, categories: categories, range: m.period(startDay: monthStartDay),
                                        kind: .expense)
            return Dictionary(report.byCategory.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        }
        let previous = month.adding(months: -1)
        let before = rows(previous)
        let rises = rows(month).values
            .map { ($0, $0.amount.minor - (before[$0.id]?.amount.minor ?? 0)) }
            .filter { $0.1 > 0 }
        guard let best = rises.max(by: { $0.1 != $1.1 ? $0.1 < $1.1 : $0.0.title > $1.0.title }) else { return nil }
        let old = before[best.0.id]?.amount.minor ?? 0
        return BiggestRise(title: best.0.title, icon: best.0.icon,
                           percent: old > 0 ? best.1 * 100 / old : nil, previous: previous)
    }
}
