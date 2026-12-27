import SwiftUI
import XCTest
import STMCore
@testable import SaveTheMoney

final class AppConfigTests: XCTestCase {
    func testNingunaSeccionSeQuedaSinEntrada() {
        let phone = AppSection.phoneTabs + Array(AppSection.moreGroups.joined()) + AppSection.insideNetWorth + [.settings]
        let mac = AppSection.sidebar + AppSection.insideNetWorth + [.settings]
        XCTAssertEqual(phone.map(\.rawValue).sorted(), AppSection.allCases.map(\.rawValue).sorted())
        XCTAssertEqual(mac.map(\.rawValue).sorted(), AppSection.allCases.filter { $0 != .more }.map(\.rawValue).sorted())
    }

    #if os(iOS)
    /// El sitio de la barra se reserva en la pila de UIKit: si SwiftUI dejara de usarla, taparía el final de cada pantalla.
    @MainActor
    func testCadaPestanaReservaElSitioDeLaBarraYVuelveASuPrincipio() async throws {
        let stack = TabStack()
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: TabView {
            NavigationStack {
                Text(verbatim: "Principio").background(TabStackReader(stack: stack, bottomInset: TabBar.height))
            }
            .toolbar(.hidden, for: .tabBar)
        })
        window.isHidden = false
        defer { window.isHidden = true }
        for _ in 0..<50 where stack.controller == nil { try await Task.sleep(for: .milliseconds(50)) }
        let controller = try XCTUnwrap(stack.controller, "la pila de la pestaña ya no es de UIKit")
        XCTAssertEqual(controller.additionalSafeAreaInsets.bottom, TabBar.height)
        controller.pushViewController(UIViewController(), animated: false)
        XCTAssertEqual(controller.viewControllers.count, 2)
        // UIKit no atiende otro cambio hasta que ha colocado el anterior, y en un Mac lento eso tarda: se repite hasta que vuelve,
        // sin una espera fija (ORC-455).
        for _ in 0..<60 where controller.viewControllers.count > 1 {
            stack.popToRoot()
            try await Task.sleep(for: .milliseconds(50))
        }
        XCTAssertEqual(controller.viewControllers.count, 1)
    }
    #endif

    func testMissingOrPlaceholderKeyMeansDemo() {
        let url = URL(string: "http://127.0.0.1:54321")!
        XCTAssertTrue(AppConfig(supabaseURL: url, supabaseAnonKey: "").isMissingSupabaseKey)
        XCTAssertTrue(AppConfig(supabaseURL: url, supabaseAnonKey: "pega-aqui-la-clave-anon").isMissingSupabaseKey)
        XCTAssertFalse(AppConfig(supabaseURL: url, supabaseAnonKey: "clave-real").isMissingSupabaseKey)
    }

    func testReleaseExigeClaveYUrlHttps() {
        let https = "https://proyecto.supabase.co"
        XCTAssertNil(AppConfig.releaseProblem(rawURL: https, key: "clave-real"))
        XCTAssertNotNil(AppConfig.releaseProblem(rawURL: https, key: ""), "sin clave no arranca")
        XCTAssertNotNil(AppConfig.releaseProblem(rawURL: https, key: "pega-aqui-la-clave-anon"), "la clave de plantilla cuenta como falta")
        XCTAssertNotNil(AppConfig.releaseProblem(rawURL: "http://127.0.0.1:54321", key: "clave-real"), "http local no vale en Release")
        XCTAssertNotNil(AppConfig.releaseProblem(rawURL: "", key: "clave-real"), "una URL vacía no cae al local")
        XCTAssertNotNil(AppConfig.releaseProblem(rawURL: "no es una url", key: "clave-real"))
    }
}

@MainActor
final class SessionModelTests: XCTestCase {
    func testSignUpCreateHouseholdAndSignOut() async throws {
        let session = SessionModel(services: .demo())
        await session.start()
        XCTAssertEqual(session.state, .signedOut)

        try await session.signUp(SignUpForm(username: "ana", displayName: "Ana",
                                            password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        guard case .needsHousehold(let profile) = session.state else {
            return XCTFail("tras crear la cuenta falta el hogar, no \(session.state)")
        }
        XCTAssertEqual(profile.name, "Ana")

        try await session.createHousehold(name: "Casa de prueba")
        guard case .ready(_, let home) = session.state else {
            return XCTFail("debería estar listo, no \(session.state)")
        }
        XCTAssertEqual(home.name, "Casa de prueba")

        await session.signOut()
        XCTAssertEqual(session.state, .signedOut)
    }

    func testArrancarSinRedConSesionMuestraSinConexionYReintenta() async throws {
        let services = AppServices.demo()
        let backend = try XCTUnwrap(services.auth as? InMemoryBackend)
        let first = SessionModel(services: services)
        try await first.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await first.createHousehold(name: "Casa de prueba")

        // La app vuelve a abrirse sin red: la sesión guardada sigue ahí, no se pide entrar otra vez.
        await backend.failCalls()
        let session = SessionModel(services: services)
        await session.start()
        XCTAssertEqual(session.state, .offline(AppError.network.errorDescription ?? ""))

        await backend.clearFailures()
        await session.start()
        guard case .ready(_, let home) = session.state else {
            return XCTFail("al volver la red debería entrar, no \(session.state)")
        }
        XCTAssertEqual(home.name, "Casa de prueba")
    }

    func testFalloAlCargarTrasCrearHogarSeAvisa() async throws {
        let services = AppServices.demo()
        let backend = try XCTUnwrap(services.auth as? InMemoryBackend)
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))

        // El hogar se crea, pero la carga posterior falla: se avisa y no vuelve a «Tu hogar».
        await backend.failCalls("myProfile()")
        do {
            try await session.createHousehold(name: "Casa de prueba")
            XCTFail("debería avisar del fallo")
        } catch {
            XCTAssertEqual(error as? AppError, .network)
        }
        XCTAssertEqual(session.state, .offline(AppError.network.errorDescription ?? ""))
    }

    func testFalloAlCargarTrasEntrarSeAvisa() async throws {
        let services = AppServices.demo()
        let backend = try XCTUnwrap(services.auth as? InMemoryBackend)
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        await session.signOut()

        await backend.failCalls("households()")
        do {
            try await session.signIn(username: "ana", password: "contrasena-de-prueba")
            XCTFail("debería avisar del fallo")
        } catch {
            XCTAssertEqual(error as? AppError, .network)
        }
        XCTAssertEqual(session.state, .offline(AppError.network.errorDescription ?? ""))
    }

    func testSesionRechazadaLlevaAlLogin() async throws {
        let services = AppServices.demo()
        let backend = try XCTUnwrap(services.auth as? InMemoryBackend)
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))

        await backend.failCalls(with: AppError.notSignedIn)
        try await session.refresh()
        XCTAssertEqual(session.state, .signedOut)
    }

    func testInviteLinkIsRemembered() {
        let session = SessionModel(services: .demo())
        session.handle(url: URL(string: "savethemoney://unirse/4K9Q2X")!)
        XCTAssertEqual(session.pendingInvite?.value, "4K9Q2X")
        session.handle(url: URL(string: "https://example.com")!)
        XCTAssertEqual(session.pendingInvite?.value, "4K9Q2X")
    }
}

@MainActor
final class FinanceModelTests: XCTestCase {
    func testAccountMovementAndImport() async throws {
        let services = AppServices.demo()
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await session.createHousehold(name: "Casa de prueba")
        guard case .ready(_, let home) = session.state else { return XCTFail("sin hogar") }

        let finance = FinanceModel(household: home, service: services.finance)
        await finance.load()
        XCTAssertEqual(finance.categories.count, 20)

        let created = await finance.createAccount(AccountDraft(name: "Corriente", openingBalance: Money(minor: 10_000)))
        XCTAssertTrue(created)
        let account = try XCTUnwrap(finance.activeAccounts.first)

        let day = try XCTUnwrap(CalendarDay(year: 2026, month: 10, day: 1))
        let added = await finance.add(MovementDraft(accountId: account.id, bookedOn: day, amount: Money(minor: -2_500), description: "Compra"))
        XCTAssertTrue(added)
        XCTAssertEqual(finance.balance(of: account).minor, 7_500)

        let table = CSVTable.parse("Fecha;Concepto;Importe\n02/10/2026;Café;-1,50")
        let mapping = try XCTUnwrap(CSVMapping.detect(in: table))
        let drafts = CSVImporter.rows(in: table, mapping: mapping, accountId: account.id).compactMap(\.draft)
        let first = await finance.importMovements(drafts)
        XCTAssertEqual(first?.inserted, 1)
        let again = await finance.importMovements(drafts)
        XCTAssertEqual(again?.duplicates, 1)
        XCTAssertEqual(finance.recent.count, 2)
        XCTAssertEqual(finance.balance(of: account).minor, 7_350)

        let failed = await finance.add(MovementDraft(accountId: account.id, bookedOn: day, amount: .zero, description: "Nada"))
        XCTAssertFalse(failed)
        XCTAssertEqual(finance.error, MovementDraft.Issue.amountZero.text)
    }
}

@MainActor
final class BudgetModelTests: XCTestCase {
    func testProposalSaveAndReport() async throws {
        let services = AppServices.demo()
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await session.createHousehold(name: "Casa de prueba")
        guard case .ready(_, let home) = session.state else { return XCTFail("sin hogar") }

        let finance = FinanceModel(household: home, service: services.finance)
        await finance.load()
        _ = await finance.createAccount(AccountDraft(name: "Corriente"))
        let account = try XCTUnwrap(finance.activeAccounts.first)
        let rent = try XCTUnwrap(finance.categories.first { $0.name == "Vivienda" })
        let today = try XCTUnwrap(CalendarDay(year: 2026, month: 11, day: 10))
        _ = await finance.add(MovementDraft(accountId: account.id, categoryId: rent.id, bookedOn: today,
                                            amount: Money(minor: -70_000), description: "Alquiler"))

        let october = BudgetModel(household: home, service: services.budgets, today: { CalendarDay(year: 2026, month: 10, day: 5)! })
        await october.load()
        let savedOctober = await october.save(Budget(householdId: home.id, month: october.month, expectedIncome: Money(minor: 200_000)))
        XCTAssertTrue(savedOctober)

        let budgets = BudgetModel(household: home, service: services.budgets, today: { today })
        await budgets.load()
        XCTAssertNil(budgets.budget)
        XCTAssertEqual(budgets.proposal?.month, MonthKey(year: 2026, month: 10), "propone el del mes anterior")
        XCTAssertEqual(budgets.draft.month, MonthKey(year: 2026, month: 11))
        XCTAssertEqual(budgets.draft.expectedIncome.minor, 200_000)

        let savedNovember = await budgets.save(budgets.draft)
        XCTAssertTrue(savedNovember)
        let report = budgets.report(categories: finance.categories)
        XCTAssertEqual(report.groups.first?.allocated.minor, 100_000)
        XCTAssertEqual(report.groups.first?.spent.minor, 70_000)
        XCTAssertFalse(CashFlow(report: report).isEmpty)
    }
}

/// Guarda los avisos que se programarían, en vez de lanzarlos.
private actor RecordingReminders: ReminderScheduling {
    /// Los últimos avisos de pagos fijos (los de hábito van aparte, con su prefijo).
    private(set) var last: [PlannedReminder] = []
    private(set) var habits: [PlannedReminder] = []
    func replace(with reminders: [PlannedReminder], prefix: String) async {
        if prefix == HabitReminderPlanner.prefix { habits = reminders } else { last = reminders }
    }
}

@MainActor
final class PlanningModelTests: XCTestCase {
    func testRecurringRemindersAndGoalCompletion() async throws {
        let services = AppServices.demo()
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await session.createHousehold(name: "Casa de prueba")
        guard case .ready(_, let home) = session.state else { return XCTFail("sin hogar") }

        let today = try XCTUnwrap(CalendarDay(year: 2026, month: 11, day: 2))
        let reminders = RecordingReminders()
        let planning = PlanningModel(household: home, recurring: services.recurring, goals: services.goals,
                                     reminders: reminders, today: { today })
        await planning.load()

        let music = RecurringSeries(householdId: home.id, name: "Música", amount: Money(minor: 999),
                                    startsOn: try XCTUnwrap(CalendarDay(year: 2026, month: 11, day: 5)), remindDaysBefore: 2)
        let saved = await planning.save(music)
        XCTAssertTrue(saved)
        XCTAssertEqual(planning.upcoming.count, 1)
        // Empieza el 5 de este mes y hoy es el 2: ya cuenta en el total mensual.
        XCTAssertEqual(planning.monthlyTotal(of: .subscription).minor, 999)
        let planned = await reminders.last
        XCTAssertEqual(planned.first?.fireOn, CalendarDay(year: 2026, month: 11, day: 3))

        // Se archiva la que hay cargada (con su versión), como hace el formulario.
        var archived = try XCTUnwrap(planning.series.first)
        archived.archivedAt = Date()
        _ = await planning.save(archived)
        let afterArchive = await reminders.last
        XCTAssertTrue(afterArchive.isEmpty, "una serie archivada no avisa")

        let trip = Goal(householdId: home.id, name: "Viaje", target: Money(minor: 50_000))
        let goalSaved = await planning.save(trip)
        XCTAssertTrue(goalSaved)
        let contributed = await planning.contribute(Money(minor: 50_000), to: trip, on: today, note: "  ")
        XCTAssertTrue(contributed)
        XCTAssertNil(planning.contributions.first?.note, "una nota en blanco no se guarda")
        XCTAssertTrue(planning.progress(of: trip).isReached)
        XCTAssertNotNil(planning.goals.first?.completedAt, "al llegar al objetivo se marca como conseguida")
    }
}

@MainActor
final class MoreOptionsModelTests: XCTestCase {
    private func readyHome() async throws -> (AppServices, SessionModel, Household) {
        let services = AppServices.demo()
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await session.createHousehold(name: "Casa de prueba")
        guard case .ready(_, let home) = session.state else { throw AppError.unknown("sin hogar") }
        return (services, session, home)
    }

    func testThemeIsSavedInProfile() async throws {
        let (_, session, _) = try await readyHome()
        XCTAssertEqual(session.theme, .system)
        try await session.setTheme(.dark)
        XCTAssertEqual(session.theme, .dark)
        guard case .ready(let profile, _) = session.state else { return XCTFail("sin sesión") }
        XCTAssertEqual(profile.theme, .dark)
        XCTAssertEqual(AppTheme.dark.colorScheme, .dark)
        XCTAssertNil(AppTheme.system.colorScheme)
    }

    func testCategoriesExportAndReset() async throws {
        let (services, _, home) = try await readyHome()
        let finance = FinanceModel(household: home, service: services.finance)
        await finance.load()
        let start = finance.categories.count

        let pets = BudgetCategory(householdId: home.id, name: "Mascotas", kind: .expense, budgetGroup: .needs, icon: "pawprint")
        let saved = await finance.save(pets)
        XCTAssertTrue(saved)
        XCTAssertEqual(finance.categories.count, start + 1)
        let repeated = await finance.save(BudgetCategory(householdId: home.id, name: "mascotas"))
        XCTAssertFalse(repeated)
        XCTAssertNotNil(finance.error)

        _ = await finance.createAccount(AccountDraft(name: "Cuenta común"))
        let account = try XCTUnwrap(finance.accounts.first)
        _ = await finance.add(MovementDraft(accountId: account.id, bookedOn: try XCTUnwrap(CalendarDay(year: 2026, month: 11, day: 1)),
                                            amount: Money(minor: -1_500), description: "Pienso"))
        let exported = await finance.exportCSV()
        let csv = try XCTUnwrap(exported)
        let text = try XCTUnwrap(String(data: csv.dropFirst(3), encoding: .utf8))
        XCTAssertTrue(text.contains("01/11/2026;Cuenta común;;Pienso;-15,00;EUR;"))

        let reset = await finance.resetHousehold()
        XCTAssertTrue(reset)
        XCTAssertTrue(finance.accounts.isEmpty)
        XCTAssertTrue(finance.recent.isEmpty)
        XCTAssertEqual(finance.categories.count, start)
    }
}

@MainActor
final class TrackingModelTests: XCTestCase {
    func testNetWorthScoresAndReports() async throws {
        let services = AppServices.demo()
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await session.createHousehold(name: "Casa de prueba")
        guard case .ready(_, let home) = session.state else { return XCTFail("sin hogar") }
        let today = try XCTUnwrap(CalendarDay(year: 2026, month: 11, day: 20))

        let finance = FinanceModel(household: home, service: services.finance)
        await finance.load()
        _ = await finance.createAccount(AccountDraft(name: "Cuenta común", openingBalance: Money(minor: 100_000)))
        let account = try XCTUnwrap(finance.accounts.first)
        let food = try XCTUnwrap(finance.categories.first { $0.name == "Supermercado" })
        _ = await finance.add(MovementDraft(accountId: account.id, categoryId: food.id,
                                            bookedOn: try XCTUnwrap(CalendarDay(year: 2026, month: 11, day: 3)),
                                            amount: Money(minor: -4_000), description: "Compra"))

        let tracking = TrackingModel(household: home, finance: services.finance, budgets: services.budgets,
                                     scores: services.creditScores, today: { today })
        await tracking.loadHistory()
        let history = tracking.history(accounts: finance.accounts, months: 2)
        XCTAssertEqual(history.map(\.net.minor), [100_000, 96_000])

        let added = await tracking.add(CreditScore(score: 720, recordedOn: today))
        XCTAssertTrue(added)
        XCTAssertEqual(tracking.latestScore?.score, 720)
        let invalid = await tracking.add(CreditScore(score: 2_000))
        XCTAssertFalse(invalid)

        tracking.period = .thisMonth
        await tracking.loadReport()
        let report = tracking.report(categories: finance.categories)
        XCTAssertEqual(report.total, Money(minor: 4_000))
        XCTAssertEqual(report.byCategory.first?.title, "Supermercado")
    }
}

private actor RecordingAlerts: BudgetAlerting {
    private(set) var sent: [BudgetAlert] = []
    func notify(_ alerts: [BudgetAlert]) async { sent += alerts }
}

@MainActor
final class CreditCardModelTests: XCTestCase {
    func testCardSummaryRemindersAndInstallment() async throws {
        let services = AppServices.demo()
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await session.createHousehold(name: "Casa de prueba")
        guard case .ready(_, let home) = session.state else { return XCTFail("sin hogar") }
        let today = try XCTUnwrap(CalendarDay(year: 2026, month: 11, day: 4))

        let finance = FinanceModel(household: home, service: services.finance)
        await finance.load()
        _ = await finance.createAccount(AccountDraft(name: "Cuenta común", openingBalance: Money(minor: 10_000)))
        _ = await finance.createAccount(AccountDraft(name: "Tarjeta", kind: .creditCard))
        let checking = try XCTUnwrap(finance.accounts.first { $0.kind == .checking })
        let card = try XCTUnwrap(finance.accounts.first { $0.kind == .creditCard })
        _ = await finance.add(MovementDraft(accountId: card.id, bookedOn: try XCTUnwrap(CalendarDay(year: 2026, month: 10, day: 10)),
                                            amount: Money(minor: -250_000), description: "Compra grande"))
        _ = await finance.add(MovementDraft(accountId: card.id, bookedOn: try XCTUnwrap(CalendarDay(year: 2026, month: 11, day: 2)),
                                            amount: Money(minor: -6_000), description: "Compra a plazos"))

        let reminders = RecordingReminders()
        let alerts = RecordingAlerts()
        let cards = CreditCardModel(household: home, service: services.creditCards, finance: services.finance,
                                    reminders: reminders, alerts: alerts, today: { today })
        await cards.load(accounts: finance.accounts, balances: finance.balances, categories: finance.categories)
        XCTAssertNil(cards.summary(for: card), "sin condiciones no hay cálculo")

        let saved = await cards.save(CreditCardTerms(accountId: card.id, householdId: home.id, creditLimit: Money(minor: 300_000),
                                                     payFromAccountId: checking.id))
        XCTAssertTrue(saved)
        let summary = try XCTUnwrap(cards.summary(for: card))
        XCTAssertEqual(summary.next?.amount, Money(minor: 250_000))
        XCTAssertTrue(summary.isOverAlert)
        let sentAlerts = await alerts.sent
        XCTAssertEqual(sentAlerts.count, 1)
        let planned = await reminders.last
        XCTAssertTrue(planned.contains { $0.body.contains("sólo hay") }, "avisa si la cuenta de pago no llega")

        let purchase = try XCTUnwrap(cards.deferrable(in: card).first)
        let deferred = await cards.deferPurchase(purchase, months: 3, in: card)
        XCTAssertTrue(deferred)
        XCTAssertTrue(cards.deferrable(in: card).isEmpty)
        XCTAssertEqual(cards.summary(for: card)?.spentThisCycle, .zero)
        XCTAssertGreaterThan(cards.summary(for: card)?.payments[1].installments.minor ?? 0, 2_000)

        let invalid = await cards.save(CreditCardTerms(accountId: card.id, householdId: home.id, creditLimit: .zero))
        XCTAssertFalse(invalid)
    }

    /// ORC-78: la compra aplazada ya no está entre los 500 movimientos más recientes de la tarjeta.
    /// Mismos números que `summaries` de testdata/vectors/card_installments.json.
    func testInstallmentOlderThanTheRecentMovements() async throws {
        let services = AppServices.demo()
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await session.createHousehold(name: "Casa de prueba")
        guard case .ready(_, let home) = session.state else { return XCTFail("sin hogar") }
        func day(_ y: Int, _ m: Int, _ d: Int) throws -> CalendarDay { try XCTUnwrap(CalendarDay(year: y, month: m, day: d)) }
        let today = try day(2026, 11, 20)

        let service = services.finance
        let card = try await service.createAccount(AccountDraft(name: "Tarjeta", kind: .creditCard), in: home.id)
        let categories = try await service.categories(in: home.id)
        let transfer = try XCTUnwrap(categories.first { $0.kind == .transfer })
        func add(_ minor: Int, on date: CalendarDay, payment: Bool = false) async throws -> Movement {
            try await service.addMovement(
                MovementDraft(accountId: card.id, categoryId: payment ? transfer.id : nil, bookedOn: date,
                              amount: Money(minor: minor), description: payment ? "Pago de la tarjeta" : "Compra de prueba"),
                in: home.id)
        }
        let purchase = try await add(-120_000, on: try day(2025, 10, 15))
        _ = try await services.creditCards.saveCreditCard(
            CreditCardTerms(accountId: card.id, householdId: home.id, creditLimit: Money(minor: 300_000)))
        let plan = try await services.creditCards.saveInstallment(
            CardInstallment(householdId: home.id, accountId: card.id, movementId: purchase.id, months: 24, rate: 14))
        // 520 movimientos posteriores a la compra, en extractos ya pagados, y las 12 cuotas ya cobradas.
        for _ in 0..<260 {
            _ = try await add(-1_000, on: try day(2026, 3, 10))
            _ = try await add(1_000, on: try day(2026, 4, 1), payment: true)
        }
        _ = try await add(55_835, on: try day(2026, 11, 1), payment: true)
        _ = try await add(-30_000, on: try day(2026, 10, 10))
        _ = try await add(-5_000, on: try day(2026, 11, 5))

        let finance = FinanceModel(household: home, service: service)
        await finance.load()
        let recent = try await service.movements(in: home.id, accountId: card.id, limit: FinanceModel.recentLimit)
        XCTAssertFalse(recent.contains { $0.id == purchase.id }, "la compra queda fuera de los recientes")

        let cards = CreditCardModel(household: home, service: services.creditCards, finance: service, today: { today })
        await cards.load(accounts: finance.accounts, balances: finance.balances, categories: finance.categories)
        XCTAssertNil(cards.error)
        let summary = try XCTUnwrap(cards.summary(for: card))
        XCTAssertEqual(summary.used, Money(minor: 99_165))
        XCTAssertEqual(summary.unresolvedInstallments, [])
        XCTAssertEqual(summary.revolvingBalance, Money(minor: 30_000))
        XCTAssertEqual(summary.payments.map(\.installments.minor), [5_762, 5_762, 5_762, 5_762, 5_762, 5_762])
        XCTAssertEqual(summary.payments.map(\.amount.minor), [35_762, 10_762, 5_762, 5_762, 5_762, 5_762])
        XCTAssertEqual(summary.payments.map(\.interest.minor), [749, 690, 631, 571, 511, 449])
        XCTAssertTrue(cards.movements(of: card).contains { $0.id == purchase.id }, "la pantalla también encuentra la compra")

        // Si no se puede traer la compra, no se calla: hay error y el resumen dice qué aplazado falta.
        let backend = try XCTUnwrap(service as? InMemoryBackend)
        await backend.failCalls("movements(in:ids:)")
        let offline = CreditCardModel(household: home, service: services.creditCards, finance: service, today: { today })
        await offline.load(accounts: finance.accounts, balances: finance.balances, categories: finance.categories)
        XCTAssertNotNil(offline.error)
        XCTAssertEqual(offline.summary(for: card)?.unresolvedInstallments, [plan.id])
    }
}
