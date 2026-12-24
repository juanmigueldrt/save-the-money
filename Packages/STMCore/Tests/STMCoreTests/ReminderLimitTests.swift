import XCTest
@testable import STMCore

/// iOS guarda como mucho 64 avisos pendientes por app: entre todos los planificadores no deben pasar de ahí.
final class ReminderLimitTests: XCTestCase {
    let home = UUID()

    private func day(_ y: Int, _ m: Int, _ d: Int) -> CalendarDay { CalendarDay(year: y, month: m, day: d)! }

    func testTodosLosAvisosJuntosNoPasanDe64() {
        let today = day(2026, 11, 2)

        // 60 pagos semanales con aviso: muchos más de los que caben.
        let series = (0..<60).map { _ in
            RecurringSeries(householdId: home, name: "Pago de prueba", amount: Money(minor: 1_000),
                            recurrence: Recurrence(every: 1, unit: .week), startsOn: today, remindDaysBefore: 1)
        }
        let recurring = ReminderPlanner.plan(series, today: today)

        let holding = Holding(householdId: home, name: "Fondo de prueba", price: 10)
        let plans = (0..<20).map { _ in
            InvestmentPlan(householdId: home, holdingId: holding.id, amount: Money(minor: 5_000),
                           recurrence: Recurrence(every: 1, unit: .week), startsOn: today)
        }
        let investments = ReminderPlanner.plan(plans, holdings: [holding], today: today)

        let card = UUID()
        let terms = CreditCardTerms(accountId: card, householdId: home, creditLimit: Money(minor: 300_000))
        let purchase = Movement(householdId: home, accountId: card, bookedOn: day(2026, 10, 10),
                                amount: Money(minor: -50_000), description: "Compra de prueba")
        let base = CreditCardCalculator.summary(terms: terms, balance: purchase.amount, movements: [purchase],
                                                installments: [], transferCategories: [], today: today)
        let cards = (0..<20).map { _ in
            var summary = base
            summary.terms.accountId = UUID()
            return (summary: summary, name: "Tarjeta de prueba", payFromBalance: Money?.none)
        }
        let cardReminders = ReminderPlanner.plan(cards: cards, today: today)

        // Recordatorio diario para apuntar gastos y resumen de los lunes: el máximo de los hábitos.
        let habits = HabitReminderPlanner.logReminders(today: today, hour: 21, weekly: false)
            + HabitReminderPlanner.weeklySummary(today: today)

        let loans = LoanReminders.plan((0..<20).map { _ in
            Loan(householdId: home, direction: .iOwe, person: "Lucía", amount: Money(minor: 1_000), lentOn: today, dueOn: today.adding(days: 3), remind: true)
        }, today: today)

        XCTAssertEqual(investments.count, 10)
        XCTAssertEqual(cardReminders.count, 10)
        XCTAssertEqual(habits.count, 24)
        XCTAssertEqual(loans.count, 5)
        XCTAssertEqual(recurring.count, 15, "los pagos fijos se quedan con lo que dejan libre los demás")
        XCTAssertLessThanOrEqual(recurring.count + investments.count + cardReminders.count + loans.count + habits.count, 64)
    }

    // MARK: Con los importes ocultos (ORC-443)

    /// Tapar las cifras de un aviso ya escrito da el mismo texto que escribirlo con los importes ocultos.
    func testOcultarUnAvisoEscritoEsComoEscribirloOculto() {
        let today = day(2026, 11, 2), account = UUID()
        let oferta = RecurringSeries(householdId: home, name: "Pago de prueba", amount: Money(minor: 123_456), startsOn: day(2026, 11, 10),
                                     remindDaysBefore: 1, introAmount: Money(minor: 999), introCharges: 1)
        let holding = Holding(householdId: home, name: "Fondo de prueba", price: 10)
        let plan = InvestmentPlan(householdId: home, holdingId: holding.id, amount: Money(minor: 5_000), startsOn: day(2026, 11, 15))
        let loan = Loan(householdId: home, direction: .owedToMe, person: "Persona de prueba", amount: Money(minor: 7_550), lentOn: today,
                        dueOn: day(2026, 11, 20), remind: true)
        let purchase = Movement(householdId: home, accountId: account, bookedOn: day(2026, 10, 10), amount: Money(minor: -50_000), description: "Compra")
        let card = CreditCardCalculator.summary(terms: CreditCardTerms(accountId: account, householdId: home, creditLimit: Money(minor: 300_000)),
                                                balance: purchase.amount, movements: [purchase], installments: [], transferCategories: [], today: today)
        func avisos(_ display: MoneyDisplayOptions) -> [String] {
            let antes = Money.display
            Money.display = display
            defer { Money.display = antes }
            // En la cuenta de pago hay menos que el cargo, y en negativo: el texto lleva dos importes.
            let todos = ReminderPlanner.plan([oferta], today: today) + ReminderPlanner.plan([plan], holdings: [holding], today: today)
                + LoanReminders.plan([loan], today: today) + ReminderPlanner.plan(cards: [(card, "Tarjeta de prueba", Money(minor: -1_050))], today: today)
            return todos.map(\.body) + [Money(minor: 123_456, currency: "USD").formatted(), Money(minor: -500, currency: "CHF").formatted()]
        }
        for redondo in [false, true] {
            let escritos = avisos(MoneyDisplayOptions(roundsToUnits: redondo)), ocultos = avisos(MoneyDisplayOptions(hidesAmounts: true, roundsToUnits: redondo))
            XCTAssertGreaterThanOrEqual(escritos.count, 6)
            XCTAssertTrue(zip(escritos, ocultos).allSatisfy { $0 != $1 }, "todos llevan importe")
            XCTAssertEqual(escritos.map(Money.hidingAmounts), ocultos)
        }
    }

    func testOcultarSoloTocaLosImportes() {
        XCTAssertEqual(Money.hidingAmounts(in: "En 2 días: Piso 3. Se cobran 1.234,56\u{A0}€ el 3 de enero de 2027, el 80 %."),
                       "En 2 días: Piso 3. Se cobran •••• € el 3 de enero de 2027, el 80 %.")
        XCTAssertEqual(Money.hidingAmounts(in: "Hoy: Canal 24 HBO, 12,00\u{A0}CHF"), "Hoy: Canal 24 HBO, •••• CHF")
    }
}
