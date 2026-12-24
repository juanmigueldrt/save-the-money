import XCTest
import STMCore
@testable import SaveTheMoney

/// Dónde se pinta cada tarjeta y a qué puesto va la que se arrastra. Los mismos casos que `RejillaTest` en Android.
final class PanelGeometryTests: XCTestCase {
    /// Celdas de 184 × 176, como el diseño.
    private let grid = PanelGeometry(width: 380, columns: 2)

    private func center(_ rect: CGRect) -> CGPoint { CGPoint(x: rect.midX, y: rect.midY) }

    func testLasMedidasSonLasDelDiseno() {
        XCTAssertEqual(grid.rects([.small, .small, .large]), [
            CGRect(x: 0, y: 0, width: 184, height: 176), CGRect(x: 196, y: 0, width: 184, height: 176), CGRect(x: 0, y: 188, width: 380, height: 364)
        ])
        XCTAssertEqual(PanelGeometry(width: 328, columns: 2).rects([.small]).first?.width, 158)
    }

    func testLasColumnasSalenDelAncho() {
        #if os(macOS)
        // Ventana mínima sin y con la biblioteca abierta, 1280 con y sin ella, y pantalla grande.
        XCTAssertEqual([640, 360, 740, 1020, 1160, 4000].map { PanelGeometry.columns(for: $0) }, [3, 2, 4, 5, 6, 6])
        #else
        XCTAssertEqual([343, 370, 408].map { PanelGeometry.columns(for: $0) }, [2, 2, 2])
        #endif
    }

    func testConLetraGrandeCadaUnaMideLoSuyo() {
        XCTAssertEqual(grid.rects([.small, .large], heights: [300, 500]), [
            CGRect(x: 0, y: 0, width: 380, height: 300), CGRect(x: 0, y: 312, width: 380, height: 500)
        ])
    }

    func testCambiaDePuestoAlPasarDeLaMitad() {
        let sizes: [WidgetSize] = [.wide, .wide, .wide]
        let home = center(grid.rects(sizes)[0])
        func target(_ dy: CGFloat, now: Int = 0) -> Int { grid.target(sizes, from: 0, now: now, center: CGPoint(x: home.x, y: home.y + dy)) }
        XCTAssertEqual(target(0), 0)
        XCTAssertEqual(target(90), 0)
        XCTAssertEqual(target(100), 1)
        XCTAssertEqual(target(400), 2)
        XCTAssertEqual(target(80, now: 1), 0, "de vuelta")
    }

    func testDos1x1SeCruzanEnLaMismaFila() {
        let sizes: [WidgetSize] = [.small, .small, .wide]
        let home = center(grid.rects(sizes)[0])
        XCTAssertEqual(grid.target(sizes, from: 0, now: 0, center: CGPoint(x: home.x + 150, y: home.y)), 1)
        XCTAssertEqual(grid.target(sizes, from: 0, now: 0, center: CGPoint(x: home.x + 60, y: home.y)), 0)
    }

    /// Una ancha entre dos 1x1 cae en la misma fila en dos puestos: gana el que no deja huecos, y quieta no se mueve sola.
    func testConDosPuestosIgualesNoDejaHuecos() {
        let second = CGPoint(x: 190, y: 188 + 88)
        XCTAssertEqual(grid.target([.wide, .small, .small], from: 0, now: 0, center: second), 2)
        XCTAssertEqual(grid.target([.small, .wide, .small], from: 1, now: 1, center: second), 1)
    }

    func testEnUnaColumnaCuentanLasAlturasDeCadaUna() {
        let sizes: [WidgetSize] = [.wide, .wide, .wide], heights: [CGFloat] = [100, 600, 200]
        XCTAssertEqual(grid.target(sizes, heights: heights, from: 0, now: 0, center: CGPoint(x: 190, y: 700)), 1)
        XCTAssertEqual(grid.target(sizes, heights: heights, from: 0, now: 0, center: CGPoint(x: 190, y: 200)), 0)
    }
}

/// Qué enseña cada tarjeta del panel en cada estado. Datos inventados.
@MainActor
final class PanelCardDataTests: XCTestCase {
    private struct Hogar {
        let backend: InMemoryBackend
        let finance: FinanceModel
        let budgets: BudgetModel
        let cards: CreditCardModel
        let investments: InvestmentModel
        let account: Account

        @MainActor
        func load() async {
            await finance.load()
            await investments.load()
            await budgets.load()
            await cards.load(accounts: finance.accounts, balances: finance.balances, categories: finance.categories)
        }
    }

    private let hoy = CalendarDay(year: 2026, month: 11, day: 20) ?? CalendarDay()

    private func hogar() async throws -> Hogar {
        let backend = InMemoryBackend()
        _ = try await backend.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        let home = try await backend.createHousehold(name: "Casa")
        let account = try await backend.createAccount(AccountDraft(name: "Corriente", openingBalance: Money(minor: 100_000)), in: home.id)
        let hoy = hoy
        return Hogar(backend: backend, finance: FinanceModel(household: home, service: backend),
                     budgets: BudgetModel(household: home, service: backend, today: { hoy }),
                     cards: CreditCardModel(household: home, service: backend, finance: backend, today: { hoy }),
                     investments: InvestmentModel(household: home, service: backend, households: backend, today: { hoy }), account: account)
    }

    private func apunta(_ hogar: Hogar, _ minor: Int, _ kind: CategoryKind, _ group: BudgetGroup? = nil, account: Account? = nil) async throws {
        let account = account ?? hogar.account
        let categories = try await hogar.backend.categories(in: account.householdId)
        let category = categories.first { $0.kind == kind && $0.budgetGroup == group }
        _ = try await hogar.backend.addMovement(
            MovementDraft(accountId: account.id, categoryId: category?.id, bookedOn: hoy, amount: Money(minor: minor), description: "Prueba"),
            in: account.householdId)
    }

    private func ready<Content>(_ state: CardState<Content>) throws -> Content {
        guard case .ready(let content) = state else { throw AppError.unknown("no hay datos: \(state)") }
        return content
    }

    func testElSaldoSumaLoQueCuentaYLoDelMes() async throws {
        let hogar = try await hogar()
        try await apunta(hogar, 200_000, .income)
        try await apunta(hogar, -50_000, .expense, .needs)
        try await apunta(hogar, -30_000, .transfer)
        // Una cuenta que no cuenta en el patrimonio no suma, como en Android.
        var aparte = try await hogar.backend.createAccount(AccountDraft(name: "Aparte", openingBalance: Money(minor: 9_900)), in: hogar.account.householdId)
        aparte.includeInNetWorth = false
        _ = try await hogar.backend.updateAccount(aparte)
        await hogar.load()
        let data = try ready(BalanceCardData.state(hogar.finance, investments: hogar.investments, today: hoy))
        XCTAssertEqual(data.total, Money(minor: 220_000))
        XCTAssertEqual(data.income, Money(minor: 200_000))
        XCTAssertEqual(data.spent, Money(minor: 50_000), "las transferencias no son gasto")
        XCTAssertEqual(data.left, Money(minor: 150_000))
        XCTAssertEqual(data.accounts.map(\.account.name), ["Corriente"])
    }

    /// El caso «maestro» de `net_worth.json`: ni la deuda de la tarjeta resta ni el bróker sin contestar suma su cartera.
    func testElSaldoNoRestaDeudasNiSumaInversiones() async throws {
        let hogar = try await hogar(), home = hogar.account.householdId
        let broker = try await hogar.backend.createAccount(AccountDraft(name: "Bróker", kind: .investment, openingBalance: Money(minor: 315_000)), in: home)
        let card = try await hogar.backend.createAccount(AccountDraft(name: "Tarjeta", kind: .creditCard), in: home)
        try await apunta(hogar, -24_110, .expense, .needs, account: card)
        await hogar.finance.load()
        guard case .loading = BalanceCardData.state(hogar.finance, investments: hogar.investments) else {
            return XCTFail("sin los activos no se sabe si el bróker suma")
        }
        await hogar.load()
        XCTAssertEqual(try ready(BalanceCardData.state(hogar.finance, investments: hogar.investments, today: hoy)).total, Money(minor: 415_000),
                       "sin activos, su saldo es dinero como otro")
        let fund = try await hogar.backend.createHolding(Holding(householdId: home, name: "Fondo", kind: .fund, accountId: broker.id))
        _ = try await hogar.backend.addTrade(InvestmentTrade(householdId: home, holdingId: fund.id, tradedOn: hoy, side: .buy, quantity: 100, price: 30))
        await hogar.load()
        let data = try ready(BalanceCardData.state(hogar.finance, investments: hogar.investments, today: hoy))
        XCTAssertEqual(data.total, Money(minor: 100_000))
        XCTAssertEqual(data.accounts.map(\.account.name), ["Corriente"], "solo las que suman")
    }

    /// Si los activos no llegan se dice, no se queda cargando.
    func testSinLosActivosElSaldoEsUnError() async throws {
        let hogar = try await hogar()
        await hogar.backend.failCalls("holdings(in:)")
        await hogar.load()
        guard case .failed = BalanceCardData.state(hogar.finance, investments: hogar.investments) else { return XCTFail("los activos no llegan") }
        await hogar.backend.clearFailures()
        await hogar.load()
        _ = try ready(BalanceCardData.state(hogar.finance, investments: hogar.investments, today: hoy))
    }

    func testConVoiceOverElAvisoDuraMas() {
        XCTAssertEqual(Snackbar.duration(voiceOver: false), .seconds(6))
        XCTAssertEqual(Snackbar.duration(voiceOver: true), .seconds(30))
    }

    func testSinDatosNoSeConfundeConVacio() async throws {
        let hogar = try await hogar()
        guard case .loading = BalanceCardData.state(hogar.finance, investments: hogar.investments) else { return XCTFail("antes de cargar") }
        await hogar.backend.failCalls()
        await hogar.load()
        guard case .failed = BalanceCardData.state(hogar.finance, investments: hogar.investments), case .failed = BudgetCardData.state(hogar.budgets, finance: hogar.finance),
              case .failed = CardsCardData.state(hogar.cards, finance: hogar.finance) else { return XCTFail("si no llegan, es un error") }
        await hogar.backend.clearFailures()
        await hogar.load()
        guard case .ready = BalanceCardData.state(hogar.finance, investments: hogar.investments), case .empty = BudgetCardData.state(hogar.budgets, finance: hogar.finance),
              case .empty = CardsCardData.state(hogar.cards, finance: hogar.finance) else { return XCTFail("hay cuenta, sin presupuesto ni tarjetas") }

        // Con datos, un fallo posterior los deja a la vista y dice de cuándo son.
        await hogar.backend.failCalls()
        await hogar.finance.load()
        guard case .ready = BalanceCardData.state(hogar.finance, investments: hogar.investments) else { return XCTFail("lo que ya había se sigue viendo") }
        XCTAssertEqual(hogar.finance.loadError, AppError.network.text)
        XCTAssertNotNil(hogar.finance.loadedAt)
    }

    func testElPresupuestoSoloEnsenaElPeriodoDeHoy() async throws {
        let hogar = try await hogar()
        try await apunta(hogar, -50_000, .expense, .needs)
        _ = try await hogar.backend.saveBudget(Budget(householdId: hogar.account.householdId, month: MonthKey(hoy), expectedIncome: Money(minor: 100_000)))
        await hogar.load()
        let data = try ready(BudgetCardData.state(hogar.budgets, finance: hogar.finance))
        XCTAssertEqual(data.left, Money(minor: 30_000), "necesidades y deseos, 800 €, menos 500")
        XCTAssertEqual(data.daysToPayday, 11)
        XCTAssertFalse(data.hasPayday)
        XCTAssertEqual(data.groups.map(\.group), [.needs, .wants, .savings])
        await hogar.budgets.showPrevious()
        guard case .loading = BudgetCardData.state(hogar.budgets, finance: hogar.finance) else { return XCTFail("otro periodo no vale") }
        await hogar.budgets.showCurrent()
        _ = try ready(BudgetCardData.state(hogar.budgets, finance: hogar.finance))
    }

    func testLasTarjetasVanPorFechaDeCargoYConMasDeTresPrimeroLasQueAvisan() throws {
        func row(_ name: String, day: Int?, used: Int = 0, configured: Bool = true) -> CardsCardData.Row {
            let account = Account(householdId: UUID(), name: name, kind: .creditCard)
            guard configured else { return .init(account: account, summary: nil) }
            let terms = CreditCardTerms(accountId: account.id, householdId: account.householdId, creditLimit: Money(minor: 100_000))
            var summary = CreditCardCalculator.summary(terms: terms, balance: Money(minor: -used), movements: [], installments: [],
                                                       transferCategories: [], today: hoy)
            var charge = summary.payments[0]
            charge.due = day.flatMap { CalendarDay(year: 2026, month: 12, day: $0) } ?? charge.due
            charge.amount = Money(minor: day == nil ? 0 : 5_000)
            summary.payments = [charge]
            return .init(account: account, summary: summary)
        }
        let rows = [row("Viajes", day: nil, configured: false), row("Sin cargo", day: nil), row("Compras", day: 5, used: 90_000), row("Diario", day: 1)]
        let data = CardsCardData(rows: rows, total: Money(minor: 10_000))
        XCTAssertEqual(data.rows.map(\.account.name), ["Diario", "Compras", "Sin cargo", "Viajes"])
        XCTAssertEqual(data.charges.map(\.account.name), ["Diario", "Compras"])
        XCTAssertEqual(data.nearLimit?.account.name, "Compras")
        XCTAssertEqual(data.available, Money(minor: 210_000))
        XCTAssertEqual(data.shown.rows.map(\.account.name), ["Compras", "Diario"])
        XCTAssertEqual(data.shown.more, 2)
        XCTAssertEqual(CardsCardData(rows: Array(rows.prefix(3)), total: .zero).shown.rows.map(\.account.name), ["Compras", "Sin cargo", "Viajes"])
    }

    func testComoMuchoDosTarjetasDeContraste() {
        let widgets = [DashboardWidget(.budget, .wide), DashboardWidget(.cards, .wide), DashboardWidget(.payments, .small), DashboardWidget(.budget, .large)]
        let tones = CardTone.tones(widgets)
        XCTAssertEqual(widgets.map { tones[$0.id] ?? .normal }, [.contrast, .normal, .contrast, .normal])
    }

    func testLaPrimeraCifraVaSinSimboloTambienOculta() {
        XCTAssertEqual(Money(minor: 151_710).withoutSymbol, "1517,10")
        Money.display = MoneyDisplayOptions(hidesAmounts: true)
        defer { Money.display = .standard }
        XCTAssertEqual(Money(minor: 51_710).withoutSymbol, "••••")
    }
}
