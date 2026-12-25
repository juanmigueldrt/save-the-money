import XCTest
@testable import STMCore

/// Cuentas, activos, operaciones y precios de `net_worth.json`, con los identificadores por su clave.
private struct NetWorthInput: Decodable {
    struct Acc: Decodable {
        var key: String; var opening: Int?; var balance: Int?; var kind: String?; var balanceIncludes: String?
        var createdAt: String?; var archivedAt: String?; var archived: Bool?; var includeInNetWorth: Bool?
    }
    struct Move: Decodable { var account: String; var day: String; var amount: Int }
    struct Hold: Decodable {
        var key: String; var account: String?; var currency: String?; var price: String; var priceOn: String?; var archived: Bool?
    }
    struct Trade: Decodable { var holding: String; var day: String; var side: String; var quantity: String; var price: String }
    struct Price: Decodable { var holding: String; var day: String; var price: String }
    var accounts: [Acc]; var movements: [Move]?; var holdings: [Hold]?; var trades: [Trade]?; var prices: [Price]?
}

/// Vectores de `testdata/vectors/`, compartidos con Android (SharedVectorsTest.kt).
/// Si uno falla aquí y no allí (o al revés), iOS y Android ya no calculan lo mismo.
final class SharedVectorsTests: XCTestCase {
    /// La raíz del repo desde este archivo, para que funcione igual en macOS y en Linux.
    private static let directory = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("testdata/vectors")

    private func load<T: Decodable>(_ name: String, as type: T.Type = T.self) throws -> T {
        try JSONDecoder().decode(T.self, from: Data(contentsOf: Self.directory.appendingPathComponent(name)))
    }

    private func day(_ iso: String) -> CalendarDay {
        let p = iso.split(separator: "-").compactMap { Int($0) }
        return CalendarDay(year: p[0], month: p[1], day: p[2])!
    }

    func testMonthlyTotalStartsAndEnds() throws {
        struct File: Decodable { var vectors: [Vector] }
        struct Vector: Decodable { var name: String; var day: String; var series: [Serie]; var expected: Int }
        struct Serie: Decodable { var amount: Int; var startsOn: String; var endsOn: String? }
        let file: File = try load("monthly_total.json")
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            let series = v.series.map { s in
                RecurringSeries(householdId: UUID(), name: "Serie", kind: .subscription, amount: Money(minor: s.amount),
                                startsOn: day(s.startsOn), endsOn: s.endsOn.map { day($0) })
            }
            XCTAssertEqual(series.monthlyTotal(of: .subscription, on: day(v.day)).minor, v.expected, v.name)
        }
    }

    func testSubscriptions() throws {
        struct File: Decodable { var today: String; var series: [Serie]; var vectors: [Vector] }
        struct Serie: Decodable {
            var id: String, name: String, kind: String?, amount: Int, every: Int?, unit: String?, startsOn: String, endsOn: String?
            var introAmount: Int?, introCharges: Int?, archived: Bool?
        }
        struct Row: Decodable, Equatable {
            var id: String, monthly: Int

            init(id: String, monthly: Int) { (self.id, self.monthly) = (id, monthly) }

            init(from decoder: Decoder) throws {
                var c = try decoder.unkeyedContainer()
                id = try c.decode(String.self)
                monthly = try c.decode(Int.self)
            }
        }
        struct Vector: Decodable {
            var name: String, ranking: [Row], monthlyOnly: [String], yearlyOnly: [String], later: [String], monthly: Int, yearly: Int, next: String
        }
        let file: File = try load("subscriptions.json")
        XCTAssertFalse(file.vectors.isEmpty)
        let ids = Dictionary(uniqueKeysWithValues: file.series.map { ($0.id, UUID()) }), names = Dictionary(uniqueKeysWithValues: ids.map { ($1, $0) })
        let series = try file.series.map { s in
            RecurringSeries(id: ids[s.id]!, householdId: UUID(), name: s.name, kind: try XCTUnwrap(RecurringKind(rawValue: s.kind ?? "subscription")),
                            amount: Money(minor: s.amount),
                            recurrence: Recurrence(every: s.every ?? 1, unit: try XCTUnwrap(RecurrenceUnit(rawValue: s.unit ?? "month"))),
                            startsOn: day(s.startsOn), endsOn: s.endsOn.map(day), archivedAt: s.archived == true ? Date() : nil,
                            introAmount: s.introAmount.map { Money(minor: $0) }, introCharges: s.introCharges)
        }
        let list = SubscriptionList(series, today: day(file.today))
        func found(_ rows: [Subscription]) -> [String] { rows.compactMap { names[$0.id] } }
        for v in file.vectors {
            XCTAssertEqual(list.ranking.map { Row(id: names[$0.id]!, monthly: $0.monthly.minor) }, v.ranking, v.name)
            XCTAssertEqual(found(list.ranking(.monthly)), v.monthlyOnly, v.name)
            XCTAssertEqual(found(list.ranking(.yearly)), v.yearlyOnly, v.name)
            XCTAssertEqual(found(list.later), v.later, v.name)
            XCTAssertEqual(list.monthly.minor, v.monthly, v.name)
            XCTAssertEqual(list.monthly, series.monthlyTotal(of: .subscription, on: day(file.today)), "el mismo total que en Pagos fijos")
            XCTAssertEqual(list.yearly.minor, v.yearly, v.name)
            XCTAssertEqual(list.next.flatMap { names[$0.id] }, v.next, v.name)
        }
    }

    func testMoneyParsing() throws {
        struct File: Decodable { var vectors: [V] }
        struct V: Decodable { var input: String; var minor: Int? }
        let file: File = try load("money_parse.json")
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            XCTAssertEqual(Money(parsing: v.input)?.minor, v.minor, "«\(v.input)»")
        }
    }

    func testDecimalParsing() throws {
        struct File: Decodable { var vectors: [Vector] }
        struct Vector: Decodable { var input: String; var maxFractionDigits: Int; var value: String? }
        let file: File = try load("decimal_parse.json")
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            let expected = try v.value.map { try XCTUnwrap(Decimal(string: $0, locale: Locale(identifier: "en_US_POSIX"))) }
            XCTAssertEqual(Decimal(parsing: v.input, maxFractionDigits: v.maxFractionDigits), expected,
                           "«\(v.input)» con \(v.maxFractionDigits) decimales")
        }
    }

    private struct NetWorthData {
        var accounts: [Account] = []
        var balances: [UUID: Money] = [:]
        var movements: [Movement] = []
        var holdings: [Holding] = []
        var trades: [InvestmentTrade] = []
        var prices: [HoldingPrice] = []
        var ids: [String: UUID] = [:]
    }

    private func netWorthData(_ v: NetWorthInput) throws -> NetWorthData {
        let home = UUID()
        func instant(_ text: String?) throws -> Date? { try text.map { try XCTUnwrap(ISO8601DateFormatter().date(from: $0)) } }
        func decimal(_ text: String) throws -> Decimal { try XCTUnwrap(Decimal(string: text, locale: Locale(identifier: "en_US_POSIX"))) }
        var d = NetWorthData()
        d.accounts = try v.accounts.map { a -> Account in
            let archived = try instant(a.archivedAt) ?? (a.archived == true ? Date(timeIntervalSince1970: 0) : nil)
            let account = Account(householdId: home, name: a.key, kind: try a.kind.map { try XCTUnwrap(AccountKind(rawValue: $0)) } ?? .checking,
                                  openingBalance: Money(minor: a.opening ?? 0), archivedAt: archived,
                                  includeInNetWorth: a.includeInNetWorth ?? true, createdAt: try instant(a.createdAt),
                                  balanceIncludes: try a.balanceIncludes.map { try XCTUnwrap(InvestmentBalance(rawValue: $0)) })
            d.ids[a.key] = account.id
            if let balance = a.balance { d.balances[account.id] = Money(minor: balance) }
            return account
        }
        d.movements = try (v.movements ?? []).map {
            Movement(householdId: home, accountId: try XCTUnwrap(d.ids[$0.account]), categoryId: nil,
                     bookedOn: day($0.day), amount: Money(minor: $0.amount), description: "Movimiento")
        }
        d.holdings = try (v.holdings ?? []).map { h -> Holding in
            let holding = Holding(householdId: home, name: h.key, currency: h.currency ?? AppRegion.currency, accountId: try h.account.map { try XCTUnwrap(d.ids[$0]) },
                                  price: try decimal(h.price), priceOn: h.priceOn.map(day),
                                  archivedAt: h.archived == true ? Date(timeIntervalSince1970: 0) : nil)
            d.ids[h.key] = holding.id
            return holding
        }
        d.trades = try (v.trades ?? []).map {
            InvestmentTrade(householdId: home, holdingId: try XCTUnwrap(d.ids[$0.holding]), tradedOn: day($0.day),
                            side: try XCTUnwrap(TradeSide(rawValue: $0.side)), quantity: try decimal($0.quantity),
                            price: try decimal($0.price))
        }
        d.prices = try (v.prices ?? []).map {
            HoldingPrice(householdId: home, holdingId: try XCTUnwrap(d.ids[$0.holding]), pricedOn: day($0.day),
                         price: try decimal($0.price))
        }
        return d
    }

    func testNetWorthHistory() throws {
        struct File: Decodable { var cases: [Case] }
        struct Case: Decodable {
            var name: String; var through: String; var months: Int
            var assets: [Int]; var liabilities: [Int]; var net: [Int]; var investments: [Int]?
        }
        struct Inputs: Decodable { var cases: [NetWorthInput] }
        let file: File = try load("net_worth.json")
        let inputs: Inputs = try load("net_worth.json")
        XCTAssertFalse(file.cases.isEmpty)
        for (v, input) in zip(file.cases, inputs.cases) {
            let d = try netWorthData(input)
            let through = day(v.through + "-01")
            let month = MonthKey(year: through.year, month: through.month)
            let history = NetWorth.history(accounts: d.accounts, movements: d.movements, months: v.months, through: month,
                                           holdings: d.holdings, trades: d.trades, prices: d.prices)
            XCTAssertEqual(history.map(\.assets.minor), v.assets, v.name)
            XCTAssertEqual(history.map(\.liabilities.minor), v.liabilities, v.name)
            XCTAssertEqual(history.map(\.net.minor), v.net, v.name)
            XCTAssertEqual(history.map(\.investments.minor), v.investments ?? Array(repeating: 0, count: v.months), v.name)
            // ORC-149: con los movimientos reducidos sale el mismo patrimonio.
            XCTAssertEqual(NetWorth.history(accounts: d.accounts, amounts: d.movements.map(MovementAmount.init), months: v.months,
                                            through: month, holdings: d.holdings, trades: d.trades, prices: d.prices),
                           history, v.name)
        }
    }

    func testNetWorthToday() throws {
        struct File: Decodable { var current: [Case] }
        struct Case: Decodable {
            var name: String; var assets: Int; var liabilities: Int; var investments: Int; var net: Int; var unanswered: [String]
            var inAccounts: Int?
        }
        struct Inputs: Decodable { var current: [NetWorthInput] }
        let file: File = try load("net_worth.json")
        let inputs: Inputs = try load("net_worth.json")
        XCTAssertFalse(file.current.isEmpty)
        for (v, input) in zip(file.current, inputs.current) {
            let d = try netWorthData(input)
            let point = NetWorth.current(accounts: d.accounts, balances: d.balances, today: day("2026-12-21"),
                                         holdings: d.holdings, trades: d.trades)
            XCTAssertEqual(point.assets.minor, v.assets, v.name)
            XCTAssertEqual(point.liabilities.minor, v.liabilities, v.name)
            XCTAssertEqual(point.investments.minor, v.investments, v.name)
            XCTAssertEqual(point.net.minor, v.net, v.name)
            // «Saldo total», y las cuentas que enseña debajo: suman lo mismo.
            if let inAccounts = v.inAccounts { XCTAssertEqual(point.inAccounts.minor, inAccounts, v.name) }
            let counted = NetWorth.inAccounts(d.accounts, balances: d.balances, holdings: d.holdings, trades: d.trades)
            XCTAssertEqual(counted.reduce(Money.zero) { $0 + $1.balance }, point.inAccounts, v.name)
            XCTAssertEqual(NetWorth.unanswered(accounts: d.accounts, holdings: d.holdings, trades: d.trades).map(\.name),
                           v.unanswered, v.name)
        }
    }

    func testGoalProgress() throws {
        struct File: Decodable { var vectors: [Case] }
        struct Case: Decodable { var name: String; var target: Int; var starting: Int; var contributions: [Int]; var saved: Int; var percent: Int }
        let file: File = try load("goal_progress.json"), home = UUID()
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            let goal = Goal(householdId: home, name: v.name, target: Money(minor: v.target), starting: Money(minor: v.starting))
            let puts = v.contributions.map { GoalContribution(householdId: home, goalId: goal.id, amount: Money(minor: $0), madeOn: day("2026-12-01")) }
            let progress = GoalProgress(goal: goal, contributions: puts, today: day("2026-12-21"))
            XCTAssertEqual(progress.saved.minor, v.saved, v.name)
            XCTAssertEqual(progress.percent, v.percent, v.name)
        }
    }

    func testNetWorthMonthChange() throws {
        struct File: Decodable { var monthChange: [Case] }
        struct Case: Decodable { var name: String; var today: String; var monthStartDay: Int; var change: Int }
        struct Inputs: Decodable { var monthChange: [NetWorthInput] }
        let file: File = try load("net_worth.json")
        let inputs: Inputs = try load("net_worth.json")
        XCTAssertFalse(file.monthChange.isEmpty)
        for (v, input) in zip(file.monthChange, inputs.monthChange) {
            let d = try netWorthData(input)
            let change = MonthSummary.netWorthChange(accounts: d.accounts, movements: d.movements, today: day(v.today),
                                                     monthStartDay: v.monthStartDay, holdings: d.holdings,
                                                     trades: d.trades, prices: d.prices)
            XCTAssertEqual(change.minor, v.change, v.name)
        }
    }

    func testCardInstallmentsAndStatementDates() throws {
        struct File: Decodable { var installments: [I]; var statementDates: [S] }
        struct I: Decodable { var principal: Int; var months: Int; var rate: Decimal; var payment: Int }
        struct S: Decodable {
            var statementDay: Int; var paymentDay: Int; var paymentDelayMonths: Int
            var purchase: String; var closing: String; var payment: String; var cycleStart: String
        }
        let file: File = try load("card_installments.json")
        XCTAssertFalse(file.installments.isEmpty)
        for v in file.installments {
            let quota = CardInstallment.payment(principal: Money(minor: v.principal), months: v.months, rate: v.rate)
            XCTAssertEqual(quota.minor, v.payment, "\(v.principal) en \(v.months) meses al \(v.rate) %")
        }
        for v in file.statementDates {
            let terms = CreditCardTerms(accountId: UUID(), householdId: UUID(), creditLimit: Money(minor: 100_000),
                                        statementDay: v.statementDay, paymentDay: v.paymentDay,
                                        paymentDelayMonths: v.paymentDelayMonths)
            let closing = terms.statementClosing(for: day(v.purchase))
            XCTAssertEqual(closing.iso, v.closing, "compra \(v.purchase)")
            XCTAssertEqual(terms.paymentDate(forStatement: closing).iso, v.payment, "compra \(v.purchase)")
            XCTAssertEqual(terms.cycleStart(forStatement: closing).iso, v.cycleStart, "compra \(v.purchase)")
        }
    }

    /// ORC-96: intereses, cuotas, mensualidades y proyecciones con decimales exactos, al céntimo.
    func testInterestIsExactToTheCent() throws {
        struct File: Decodable {
            var installments: [Quota]; var monthlyInterest: [Interest]; var recurringMonthly: [Monthly]; var projection: [Projection]
        }
        struct Quota: Decodable { var principal: Int; var months: Int; var rate: Decimal; var payment: Int }
        struct Interest: Decodable { var capital: Int; var rate: Decimal; var interest: Int }
        struct Monthly: Decodable { var amount: Int; var every: Int; var unit: RecurrenceUnit; var monthly: Int }
        struct Projection: Decodable { var monthly: Int; var rate: Decimal; var months: Int; var value: Int }
        let file: File = try load("interest.json")
        // Como `decodeNumeric`: un número JSON puede llegar con ruido de coma flotante (14.99 → 14.990000000000002).
        func rate(_ value: Decimal) -> Decimal { value.rounded(scale: 8) }
        XCTAssertFalse(file.installments.isEmpty)
        for v in file.installments {
            let quota = CardInstallment.payment(principal: Money(minor: v.principal), months: v.months, rate: rate(v.rate))
            XCTAssertEqual(quota.minor, v.payment, "\(v.principal) en \(v.months) meses al \(v.rate) %")
        }
        XCTAssertFalse(file.monthlyInterest.isEmpty)
        for v in file.monthlyInterest {
            XCTAssertEqual(CreditCardCalculator.monthlyInterest(v.capital, rate: rate(v.rate)), v.interest, "\(v.capital) al \(v.rate) %")
        }
        XCTAssertFalse(file.recurringMonthly.isEmpty)
        for v in file.recurringMonthly {
            XCTAssertEqual(Recurrence(every: v.every, unit: v.unit).monthly(v.amount), v.monthly, "\(v.amount) cada \(v.every) \(v.unit)")
        }
        XCTAssertFalse(file.projection.isEmpty)
        for v in file.projection {
            let plan = InvestmentPlan(householdId: UUID(), holdingId: UUID(), amount: Money(minor: v.monthly),
                                      startsOn: day("2026-01-01"), expectedAnnualReturn: rate(v.rate))
            XCTAssertEqual(plan.projectedValue(months: v.months).minor, v.value, "\(v.monthly) al \(v.rate) % en \(v.months) meses")
        }
    }

    /// ORC-132: desde qué día hay que cargar los movimientos de la tarjeta.
    func testCardUnpaidStatements() throws {
        struct File: Decodable { var unpaidStatements: [Unpaid] }
        struct Unpaid: Decodable {
            var statementDay: Int; var paymentDay: Int; var paymentDelayMonths: Int
            var today: String; var firstUnpaid: String; var since: String
        }
        let file: File = try load("card_installments.json")
        XCTAssertFalse(file.unpaidStatements.isEmpty)
        for v in file.unpaidStatements {
            let terms = CreditCardTerms(accountId: UUID(), householdId: UUID(), creditLimit: Money(minor: 100_000),
                                        statementDay: v.statementDay, paymentDay: v.paymentDay,
                                        paymentDelayMonths: v.paymentDelayMonths)
            let first = CreditCardCalculator.firstUnpaidStatement(terms: terms, today: day(v.today))
            XCTAssertEqual(first.iso, v.firstUnpaid, "hoy \(v.today)")
            XCTAssertEqual(terms.cycleStart(forStatement: first).iso, v.since, "hoy \(v.today)")
        }
    }

    func testCardSummaries() throws {
        struct File: Decodable { var summaries: [Case] }
        struct Case: Decodable {
            var name: String; var today: String; var statementDay: Int; var paymentDay: Int; var paymentDelayMonths: Int
            var balance: Int; var movements: [Move]; var installments: [Plan]
            var used: Int; var revolvingBalance: Int; var unresolved: Int; var uncategorized: Int; var payments: [Charge]
        }
        struct Move: Decodable { var key: String; var day: String; var amount: Int; var payment: Bool?; var refund: Bool? }
        struct Plan: Decodable { var movement: String; var months: Int; var rate: Decimal }
        struct Charge: Decodable, Equatable {
            var due: String; var amount: Int; var purchases: Int; var installments: Int; var interest: Int
        }
        let file: File = try load("card_installments.json")
        XCTAssertFalse(file.summaries.isEmpty)
        let home = UUID(), card = UUID(), transfer = UUID(), shopping = UUID()
        for v in file.summaries {
            let terms = CreditCardTerms(accountId: card, householdId: home, creditLimit: Money(minor: 300_000),
                                        statementDay: v.statementDay, paymentDay: v.paymentDay,
                                        paymentDelayMonths: v.paymentDelayMonths)
            var ids: [String: UUID] = [:]
            let movements = v.movements.map { m -> Movement in
                let movement = Movement(householdId: home, accountId: card, categoryId: m.payment == true ? transfer : m.refund == true ? shopping : nil,
                                        bookedOn: day(m.day), amount: Money(minor: m.amount), description: m.key)
                ids[m.key] = movement.id
                return movement
            }
            // Un aplazado cuya compra no está en la lista apunta a un movimiento que no se ha cargado.
            let plans = v.installments.map {
                CardInstallment(householdId: home, accountId: card, movementId: ids[$0.movement] ?? UUID(),
                                months: $0.months, rate: $0.rate)
            }
            let s = CreditCardCalculator.summary(terms: terms, balance: Money(minor: v.balance), movements: movements,
                                                 installments: plans, transferCategories: [transfer], today: day(v.today))
            XCTAssertEqual(s.used.minor, v.used, v.name)
            XCTAssertEqual(s.revolvingBalance.minor, v.revolvingBalance, v.name)
            XCTAssertEqual(s.unresolvedInstallments.count, v.unresolved, v.name)
            XCTAssertEqual(s.uncategorizedCredits.count, v.uncategorized, v.name)
            let got = s.payments.map {
                Charge(due: $0.due.iso, amount: $0.amount.minor, purchases: $0.purchases.minor,
                       installments: $0.installments.minor, interest: $0.interest.minor)
            }
            XCTAssertEqual(got, v.payments, v.name)
        }
    }

    func testPaymentCalendar() throws {
        struct File: Decodable { var vectors: [V] }
        struct V: Decodable { var name: String; var series: S; var from: String; var through: String; var payments: [P] }
        struct S: Decodable {
            var kind: String; var amount: Int; var every: Int; var unit: String; var startsOn: String
            var endsOn: String?; var introAmount: Int?; var introCharges: Int?
        }
        struct P: Decodable, Equatable { var day: String; var amount: Int }
        let file: File = try load("payment_calendar.json")
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            let s = v.series
            let series = RecurringSeries(householdId: UUID(), name: "Serie", kind: RecurringKind(rawValue: s.kind)!,
                                         amount: Money(minor: s.amount),
                                         recurrence: Recurrence(every: s.every, unit: RecurrenceUnit(rawValue: s.unit)!),
                                         startsOn: day(s.startsOn), endsOn: s.endsOn.map(day),
                                         introAmount: s.introAmount.map { Money(minor: $0) }, introCharges: s.introCharges)
            let got = PaymentCalendar(series: [series]).payments(from: day(v.from), through: day(v.through))
                .map { P(day: $0.day.iso, amount: $0.amount.minor) }
            XCTAssertEqual(got, v.payments, v.name)
        }
    }

    private struct Serie: Decodable {
        var id: String; var kind: String; var amount: Int; var every: Int; var unit: String; var startsOn: String
        var endsOn: String?; var pendingFrom: String?; var createsPending: Bool?; var archived: Bool?
    }
    private struct Charge: Decodable { var series: String; var due: String; var amount: Int; var status: String }
    /// ["luz", "2026-11-23", -6420, "overdue"]
    private struct Payment: Decodable, Equatable {
        var series: String, due: String, amount: Int, status: String

        init(series: String, due: String, amount: Int, status: String) {
            (self.series, self.due, self.amount, self.status) = (series, due, amount, status)
        }
        init(from decoder: Decoder) throws {
            var c = try decoder.unkeyedContainer()
            series = try c.decode(String.self)
            due = try c.decode(String.self)
            amount = try c.decode(Int.self)
            status = try c.decode(String.self)
        }
    }

    private func schedule(_ series: [Serie], _ charges: [Charge], today: String) -> PaymentSchedule {
        let home = UUID(), ids = Dictionary(uniqueKeysWithValues: series.map { ($0.id, UUID()) })
        return PaymentSchedule(series: series.map { s in
            RecurringSeries(id: ids[s.id]!, householdId: home, name: s.id, kind: RecurringKind(rawValue: s.kind)!, amount: Money(minor: s.amount),
                            recurrence: Recurrence(every: s.every, unit: RecurrenceUnit(rawValue: s.unit)!), startsOn: day(s.startsOn),
                            endsOn: s.endsOn.map(day), archivedAt: s.archived == true ? Date() : nil,
                            createsPending: s.createsPending ?? true, pendingFrom: s.pendingFrom.map(day))
        }, charges: charges.map {
            RecurringCharge(householdId: home, seriesId: ids[$0.series]!, dueOn: day($0.due), amount: Money(minor: $0.amount),
                            status: ChargeStatus(rawValue: $0.status)!)
        }, today: day(today))
    }

    func testMonthlyBills() throws {
        struct File: Decodable { var today: String; var series: [Serie]; var charges: [Charge]; var vectors: [Case] }
        struct Case: Decodable {
            var name: String; var month: String; var lines: [Payment]; var total: Int; var open: Int; var subscriptions: Int; var essentials: Int
        }
        let file: File = try load("monthly_bills.json")
        XCTAssertFalse(file.vectors.isEmpty)
        let schedule = schedule(file.series, file.charges, today: file.today)
        for v in file.vectors {
            let bills = MonthlyBills(schedule: schedule, month: MonthKey(day(v.month + "-01")))
            XCTAssertEqual(bills.lines.map { Payment(series: $0.name, due: $0.due.iso, amount: $0.amount.minor, status: $0.status.rawValue) }, v.lines, v.name)
            XCTAssertEqual(bills.total.minor, v.total, v.name)
            XCTAssertEqual(bills.open.minor, v.open, v.name)
            XCTAssertEqual(bills.total(of: .subscription).minor, v.subscriptions, v.name)
            XCTAssertEqual(bills.total(of: .essential).minor, v.essentials, v.name)
        }
    }

    func testPaymentStatus() throws {
        struct File: Decodable { var today: String; var month: String; var vectors: [Case] }
        struct Case: Decodable {
            var name: String; var series: [Serie]; var charges: [Charge]; var payments: [Payment]
            var openTotal: Int; var paidTotal: Int; var next: [String]?; var marks: [String: String]
        }
        let file: File = try load("payment_status.json")
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            let schedule = schedule(v.series, v.charges, today: file.today)
            let got = schedule.month(MonthKey(day(file.month + "-01")))
            XCTAssertEqual(got.all.map { Payment(series: $0.series.name, due: $0.due.iso, amount: $0.amount.minor, status: $0.status.rawValue) }, v.payments, v.name)
            XCTAssertEqual(got.openTotal.minor, v.openTotal, v.name)
            XCTAssertEqual(got.paidTotal.minor, v.paidTotal, v.name)
            // El próximo, aunque sea de otro mes.
            XCTAssertEqual(schedule.next.map { [$0.series.name, $0.due.iso] }, v.next, v.name)
            for (marked, mark) in v.marks {
                XCTAssertEqual(got.mark(day(marked)).rawValue, mark, "\(v.name): \(marked)")
            }
        }
    }

    func testBudgetPeriods() throws {
        struct File: Decodable { var vectors: [V] }
        struct V: Decodable {
            var frequency: String; var day1: Int; var day2: Int?; var anchor: String?
            var day: String; var start: String; var end: String
        }
        let file: File = try load("budget_periods.json")
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            let schedule = PaySchedule(frequency: PayFrequency(rawValue: v.frequency)!, day1: v.day1, day2: v.day2,
                                       anchor: v.anchor.map(day))
            let period = schedule.period(containing: day(v.day))
            XCTAssertEqual("\(period.start.iso)..\(period.end.iso)", "\(v.start)..\(v.end)", "\(v.frequency) \(v.day1) el \(v.day)")
        }
    }

    func testReportPeriods() throws {
        struct File: Decodable { var monthStartDay: Int; var today: String; var movements: [Apunte]; var vectors: [Caso] }
        struct Apunte: Decodable { var day: String; var minor: Int }
        struct Caso: Decodable {
            var preset: String; var range: [String]; var total: Int; var months: [Month]
            var previousRange: [String]; var previousTotal: Int
        }
        struct Month: Decodable { var month: String; var minor: Int }
        let file: File = try load("report_periods.json")
        XCTAssertFalse(file.vectors.isEmpty)
        let home = UUID(), account = UUID()
        let movements = file.movements.map {
            Movement(householdId: home, accountId: account, categoryId: nil, bookedOn: day($0.day),
                     amount: Money(minor: $0.minor), description: "Gasto")
        }
        let today = day(file.today)
        for v in file.vectors {
            let preset = try XCTUnwrap(ReportPeriod(rawValue: v.preset), v.preset)
            let range = preset.range(today: today, monthStartDay: file.monthStartDay)
            XCTAssertEqual("\(range.lowerBound.iso)..\(range.upperBound.iso)", v.range.joined(separator: ".."), v.preset)
            let report = SpendingReport(movements: movements, categories: [], range: range, monthStartDay: file.monthStartDay)
            XCTAssertEqual(report.total.minor, v.total, v.preset)
            let months = report.byMonth.map { String(format: "%04ld-%02ld=%ld", $0.month.year, $0.month.month, $0.amount.minor) }
            XCTAssertEqual(months, v.months.map { "\($0.month)=\($0.minor)" }, v.preset)

            let previous = preset.previousRange(today: today, monthStartDay: file.monthStartDay)
            XCTAssertEqual("\(previous.lowerBound.iso)..\(previous.upperBound.iso)", v.previousRange.joined(separator: ".."), v.preset)
            let previousReport = SpendingReport(movements: movements, categories: [], range: previous,
                                                monthStartDay: file.monthStartDay)
            XCTAssertEqual(previousReport.total.minor, v.previousTotal, v.preset)
        }
    }

    func testComparison() throws {
        struct File: Decodable { var categories: [Categoria]; var vectors: [Caso] }
        struct Categoria: Decodable { var id: String; var kind: CategoryKind }
        struct Apunte: Decodable {
            var day: String; var minor: Int; var category: String?; var account: String?; var transfer: String?; var excluded: Bool?
        }
        struct Grupo: Decodable { var range: [String]; var expense: Int?; var previousExpense: Int; var income: Int?; var previousIncome: Int }
        struct Cambio: Decodable, Equatable { var category: String?; var minor: Int; var difference: Int }
        struct Resto: Decodable, Equatable { var count: Int; var minor: Int; var difference: Int }
        struct Lado: Decodable { var total: Int; var previousTotal: Int; var percent: Int?; var changes: [Cambio]; var others: Resto? }
        struct Caso: Decodable {
            var name: String; var span: String; var monthStartDay: Int; var today: String; var olderData: Bool?; var movements: [Apunte]
            var range: [String]; var previousRange: [String]; var groups: [Grupo]; var expense: Lado; var income: Lado
            var firstDay: String?; var data: String; var balance: String; var moreOutGroups: [Int]
        }
        let file: File = try load("comparison.json")
        XCTAssertFalse(file.vectors.isEmpty)
        let home = UUID()
        let categories = file.categories.map { BudgetCategory(householdId: home, name: $0.id, kind: $0.kind) }
        let names = Dictionary(uniqueKeysWithValues: categories.map { ($0.id.uuidString, $0.name) })
        var ids: [String: UUID] = Dictionary(uniqueKeysWithValues: categories.map { ($0.name, $0.id) })
        func id(_ key: String) -> UUID {
            let known = ids[key] ?? UUID()
            ids[key] = known
            return known
        }
        func text(_ days: ClosedRange<CalendarDay>) -> [String] { [days.lowerBound.iso, days.upperBound.iso] }
        for v in file.vectors {
            let movements = v.movements.map { m in
                Movement(householdId: home, accountId: id("cuenta/\(m.account ?? "")"), categoryId: m.category.map(id), bookedOn: day(m.day),
                         amount: Money(minor: m.minor), description: "Movimiento", excluded: m.excluded ?? false, transferId: m.transfer.map(id))
            }
            let c = Comparison(movements: movements, categories: categories, today: day(v.today), span: try XCTUnwrap(ComparisonSpan(rawValue: v.span)),
                               monthStartDay: v.monthStartDay, hasOlderData: v.olderData ?? false)
            XCTAssertEqual(text(c.range), v.range, v.name)
            XCTAssertEqual(text(c.previousRange), v.previousRange, v.name)
            XCTAssertEqual(c.groups.map { text($0.days) }, v.groups.map(\.range), v.name)
            func check(_ side: Comparison.Side, _ expected: Lado, _ current: [Int?], _ previous: [Int]) {
                let name = "\(v.name), \(side.kind)"
                XCTAssertEqual(side.current.map { $0?.minor }, current, name)
                XCTAssertEqual(side.previous.map(\.minor), previous, name)
                XCTAssertEqual(side.total.minor, expected.total, name)
                XCTAssertEqual(side.previousTotal.minor, expected.previousTotal, name)
                XCTAssertEqual(side.percent, expected.percent, name)
                XCTAssertEqual(side.changes.map { Cambio(category: names[$0.id], minor: $0.amount.minor, difference: $0.difference.minor) },
                               expected.changes, name)
                XCTAssertEqual(side.others.map { Resto(count: $0.count, minor: $0.amount.minor, difference: $0.difference.minor) }, expected.others, name)
            }
            check(c.expense, v.expense, v.groups.map(\.expense), v.groups.map(\.previousExpense))
            check(c.income, v.income, v.groups.map(\.income), v.groups.map(\.previousIncome))
            XCTAssertEqual(c.firstDay?.iso, v.firstDay, v.name)
            XCTAssertEqual(c.data.rawValue, v.data, v.name)
            XCTAssertEqual(c.balance.rawValue, v.balance, v.name)
            XCTAssertEqual(c.moreOutGroups, v.moreOutGroups, v.name)
        }
    }

    /// ORC-80: los traspasos sin categoría no cuentan en el presupuesto ni en los informes.
    func testUncategorizedTransfers() throws {
        struct File: Decodable { var vectors: [Caso] }
        struct Caso: Decodable {
            var name: String; var movements: [Apunte]; var transfers: [String]
            var budgetIncome: Int; var budgetSpent: Int; var reportExpense: Int; var reportIncome: Int
        }
        struct Apunte: Decodable {
            var key: String; var account: String; var day: String; var amount: Int
            var category: String?; var transfer: String?; var household: String?; var excluded: Bool?
        }
        let file: File = try load("uncategorized_transfers.json")
        XCTAssertFalse(file.vectors.isEmpty)
        let home = UUID()
        let categories = [BudgetCategory(householdId: home, name: "comida", kind: .expense, budgetGroup: .needs),
                          BudgetCategory(householdId: home, name: "nomina", kind: .income),
                          BudgetCategory(householdId: home, name: "traspaso", kind: .transfer)]
        var ids: [String: UUID] = Dictionary(uniqueKeysWithValues: categories.map { ($0.name, $0.id) })
        func id(_ key: String) -> UUID {
            if let known = ids[key] { return known }
            let new = UUID()
            ids[key] = new
            return new
        }
        let range = day("2026-11-01")...day("2026-11-30")
        for v in file.vectors {
            let movements = v.movements.map { m in
                Movement(id: id("\(v.name)/\(m.key)"), householdId: m.household.map(id) ?? home, accountId: id(m.account),
                         categoryId: m.category.map(id), bookedOn: day(m.day), amount: Money(minor: m.amount),
                         description: m.key, excluded: m.excluded ?? false, transferId: m.transfer.map(id))
            }
            let found = Movement.uncategorizedTransferIds(in: movements.filter { !$0.excluded },
                                                          categoryIds: Set(categories.map(\.id)))
            XCTAssertEqual(v.movements.filter { found.contains(id("\(v.name)/\($0.key)")) }.map(\.key), v.transfers, v.name)
            let budget = BudgetReport(budget: nil, month: MonthKey(year: 2026, month: 11), categories: categories,
                                      movements: movements)
            XCTAssertEqual(budget.income.minor, v.budgetIncome, v.name)
            XCTAssertEqual(budget.totalSpent.minor, v.budgetSpent, v.name)
            XCTAssertEqual(SpendingReport(movements: movements, categories: categories, range: range, kind: .expense).total.minor,
                           v.reportExpense, v.name)
            XCTAssertEqual(SpendingReport(movements: movements, categories: categories, range: range, kind: .income).total.minor,
                           v.reportIncome, v.name)
        }
    }

    func testHouseholdMonth() throws {
        struct File: Decodable {
            var today: String; var categories: [Categoria]; var movements: [Apunte]
            var spent: [Gasto]; var rise: [Subida]; var filters: [Filtro]
        }
        struct Categoria: Decodable { var id: String; var name: String; var kind: String }
        struct Apunte: Decodable { var id: String; var day: String; var category: String; var minor: Int }
        struct Gasto: Decodable { var monthStartDay: Int; var minor: Int }
        struct Subida: Decodable { var monthStartDay: Int; var title: String?; var percent: Int?; var previous: String? }
        struct Filtro: Decodable { var dates: String; var monthStartDay: Int; var ids: [String] }
        let file: File = try load("household_month.json")
        let home = UUID(), account = UUID()
        var categoryIds: [String: UUID] = [:]
        var categories: [BudgetCategory] = []
        for c in file.categories {
            let id = UUID()
            categoryIds[c.id] = id
            categories.append(BudgetCategory(id: id, householdId: home, name: c.name,
                                             kind: try XCTUnwrap(CategoryKind(rawValue: c.kind))))
        }
        var names: [UUID: String] = [:]
        let movements = file.movements.map { m -> Movement in
            let id = UUID()
            names[id] = m.id
            return Movement(id: id, householdId: home, accountId: account, categoryId: categoryIds[m.category],
                            bookedOn: day(m.day), amount: Money(minor: m.minor), description: m.id)
        }
        let today = day(file.today)
        for g in file.spent {
            let spent = MonthSummary.spent(movements: movements, categories: categories, today: today,
                                           monthStartDay: g.monthStartDay)
            XCTAssertEqual(spent.minor, g.minor, "inicio \(g.monthStartDay)")
        }
        for s in file.rise {
            let month = MonthKey.containing(today, startDay: s.monthStartDay)
            let rise = BiggestRise.find(movements: movements, categories: categories, month: month,
                                        monthStartDay: s.monthStartDay)
            XCTAssertEqual(rise?.title, s.title, "inicio \(s.monthStartDay)")
            XCTAssertEqual(rise?.percent, s.percent, "inicio \(s.monthStartDay)")
            XCTAssertEqual(rise.map { String(format: "%04ld-%02ld", $0.previous.year, $0.previous.month) }, s.previous,
                           "inicio \(s.monthStartDay)")
        }
        for f in file.filters {
            let filter = MovementFilter(dates: try XCTUnwrap(MovementDateFilter(rawValue: f.dates), f.dates))
            let kept = filter.apply(to: movements, categories: categories, today: today, monthStartDay: f.monthStartDay)
            XCTAssertEqual(kept.compactMap { names[$0.id] }, f.ids, "\(f.dates) inicio \(f.monthStartDay)")
        }
    }

    func testImportFingerprint() throws {
        struct File: Decodable { var vectors: [Vector] }
        struct Vector: Decodable { var name: String; var csv: String; var rows: [Row] }
        struct Row: Decodable { var hashInput: String?; var importHash: String? }
        let file: File = try load("import_fingerprint.json")
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            let table = CSVTable.parse(v.csv)
            let mapping = try XCTUnwrap(CSVMapping.detect(in: table), v.name)
            let hashes = CSVImporter.rows(in: table, mapping: mapping, accountId: UUID()).map { $0.draft?.importHash }
            XCTAssertEqual(hashes, v.rows.map(\.importHash), v.name)
        }
    }

    func testTradeTimeline() throws {
        struct File: Decodable { var vectors: [Vector] }
        struct Vector: Decodable { var name: String; var trades: [Entry]; var oversold: Bool }
        struct Entry: Decodable { var day: String; var side: TradeSide; var quantity: String }
        let file: File = try load("trade_timeline.json")
        XCTAssertFalse(file.vectors.isEmpty)
        let holding = UUID()
        for v in file.vectors {
            let trades = try v.trades.map {
                InvestmentTrade(householdId: UUID(), holdingId: holding, tradedOn: day($0.day), side: $0.side,
                                quantity: try XCTUnwrap(Decimal(string: $0.quantity, locale: Locale(identifier: "en_US_POSIX"))),
                                price: 10)
            }
            XCTAssertEqual(Position.isOversold(holding, in: trades), v.oversold, v.name)
        }
    }

    func testSHA256() throws {
        struct File: Decodable { var vectors: [V] }
        struct V: Decodable { var text: String; var `repeat`: Int; var utf8Bytes: Int; var sha256: String }
        let file: File = try load("sha256.json")
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            let input = String(repeating: v.text, count: v.repeat)
            XCTAssertEqual(input.utf8.count, v.utf8Bytes)
            XCTAssertEqual(SHA256.hex(input), v.sha256, "«\(v.text)» × \(v.repeat)")
        }
    }

    func testUsernameRules() throws {
        struct File: Decodable { var vectors: [Caso] }
        struct Caso: Decodable { var validation: String; var input: String; var normalized: String?; var error: String? }
        let file: File = try load("username.json")
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            // "both" aplica a las dos validaciones; "signUp" y "signIn" solo a la suya.
            for forSignIn in [false, true] where v.validation == "both" || v.validation == (forSignIn ? "signIn" : "signUp") {
                do {
                    let user = try Username(v.input, forSignIn: forSignIn)
                    XCTAssertNil(v.error, "\(v.validation) «\(v.input)»")
                    XCTAssertEqual(user.value, v.normalized, "\(v.validation) «\(v.input)»")
                } catch {
                    XCTAssertEqual("\(error)", v.error, "\(v.validation) «\(v.input)»")
                }
            }
        }
    }

    func testChangePasswordFormRules() throws {
        struct File: Decodable { var vectors: [Caso] }
        struct Caso: Decodable { var current: String; var new: String; var confirmation: String; var issue: String? }
        let file: File = try load("change_password_form.json")
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            let form = ChangePasswordForm(currentPassword: v.current, newPassword: v.new, newPasswordConfirmation: v.confirmation)
            XCTAssertEqual(form.firstIssue?.message, v.issue, "«\(v.current)» «\(v.new)» «\(v.confirmation)»")
        }
    }

    func testMoneyOfSeveralCurrencies() throws {
        struct File: Decodable { var totals: [Total]; var conversions: [Conversion] }
        struct Amount: Decodable { var minor: Int; var currency: String }
        struct Total: Decodable { var name: String; var amounts: [Amount]; var expected: Amount? }
        struct Conversion: Decodable { var minor: Int; var rate: String; var expected: Int }
        let file: File = try load("money_currencies.json")
        XCTAssertFalse(file.totals.isEmpty)
        XCTAssertFalse(file.conversions.isEmpty)
        for v in file.totals {
            let total = v.amounts.map { Money(minor: $0.minor, currency: $0.currency) }.reduce(Money.zero, +)
            XCTAssertEqual(total, v.expected.map { Money(minor: $0.minor, currency: $0.currency) } ?? .mixed, v.name)
        }
        for v in file.conversions {
            let rate = try XCTUnwrap(Decimal(string: v.rate, locale: Locale(identifier: "en_US_POSIX")))
            XCTAssertEqual(Money(minor: v.minor, currency: "USD").converted(to: "EUR", rate: rate),
                           Money(minor: v.expected), "\(v.minor) × \(v.rate)")
        }
    }
}
