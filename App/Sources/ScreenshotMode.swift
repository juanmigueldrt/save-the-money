#if DEBUG
import Foundation
import STMCore

/// Solo en compilaciones de depuración: arranca en modo demo, ya dentro de un
/// hogar con datos inventados y en la pantalla pedida, para hacer capturas sin
/// pulsar nada en el simulador. Nunca usa el servidor ni datos reales.
///
///     xcrun simctl launch booted <bundle id> -STMScreenshotSection budget
enum ScreenshotMode {
    /// La sección pedida con `-STMScreenshotSection <rawValue>`, o nil si no se pidió.
    static var section: AppSection? {
        UserDefaults.standard.string(forKey: "STMScreenshotSection").flatMap(AppSection.init(rawValue:))
    }

    static var isActive: Bool { section != nil }

    /// Un estado del panel: `-STMPanelEstado cargando`. Sin él, todo ha ido bien.
    private enum PanelState: String {
        /// Un panel sin tarjetas, o sin nada apuntado.
        case vacio, sinDatos
        /// Aún no llega nada, no llega nada, la última recarga falló o faltan las tablas de los paneles, la de los préstamos o las de las juntas.
        case cargando, error, sinConexion, sinTablas, sinPrestamos, sinJuntas
        /// Presupuesto pasado; tres tarjetas de crédito, una cerca del límite y otra sin configurar; ninguna configurada.
        case pasado, varias, sinConfigurar
        case edicion
        /// Comparar: menos de un mes de datos, o empiezan tarde para comparar con el mes pasado.
        case unMes, tarde
        /// Ahorro: ha llegado el turno propio de una junta.
        case cobro
        /// Suscripciones: solo una, que aún no ha empezado.
        case soloFuturas
    }

    private static var panelState: PanelState? {
        UserDefaults.standard.string(forKey: "STMPanelEstado").flatMap(PanelState.init(rawValue:))
    }

    /// Las tarjetas del panel: `-STMPanelTarjetas budget:2x2,cards:1x1`. Sin ellas, el de partida.
    private static var panelWidgets: [DashboardWidget] {
        (UserDefaults.standard.string(forKey: "STMPanelTarjetas") ?? "").split(separator: ",").compactMap { item in
            let parts = item.split(separator: ":").map(String.init)
            return parts.count == 2 ? WidgetSize(rawValue: parts[1]).map { DashboardWidget(kind: parts[0], size: $0) } : nil
        }
    }

    /// Crea una persona y un hogar de prueba con un mes de movimientos inventados.
    @MainActor
    static func prepare(_ session: SessionModel) async {
        let services = session.services
        do {
            _ = try await services.auth.signUp(username: try Username("demo"), password: "demo-capturas", displayName: "Demo")
            let household = try await services.households.createHousehold(name: "Hogar de prueba")
            // Otra pareja de colores: `-STMColorPair chicle`.
            if let pair = UserDefaults.standard.string(forKey: "STMColorPair") { try await services.colors.setColorPair(pair) }
            if panelState == .vacio || !panelWidgets.isEmpty {
                _ = try await services.dashboards.createDashboard(Dashboard(householdId: household.id, name: "Diario", widgets: panelWidgets))
                _ = try await services.dashboards.createDashboard(
                    Dashboard(householdId: household.id, name: "Casa", position: 1, widgets: DashboardModel.starterWidgets()))
            }
            guard panelState != .sinDatos else { return await session.start() }
            let account = try await services.finance.createAccount(
                AccountDraft(name: "Cuenta corriente", openingBalance: Money(minor: 250_000)), in: household.id)
            let categories = try await services.finance.categories(in: household.id)
            func first(_ kind: CategoryKind, _ group: BudgetGroup? = nil) -> UUID? {
                categories.first { $0.kind == kind && (group == nil || $0.budgetGroup == group) }?.id
            }
            let today = CalendarDay()
            func day(_ d: Int) -> CalendarDay {
                CalendarDay(year: today.year, month: today.month, day: min(d, today.day)) ?? today
            }
            let movements: [(Int, Int, UUID?, String)] = [
                (1, 210_000, first(.income), "Nómina"),
                (2, -75_000, first(.expense, .needs), "Alquiler"),
                (3, -8_450, first(.expense, .needs), "Supermercado"),
                (5, -3_990, first(.expense, .wants), "Cena fuera"),
                (8, -1_299, first(.expense, .wants), "Suscripción de música"),
                (10, -20_000, first(.expense, .savings), "Ahorro mensual"),
            ]
            let overspent = [(11, -65_000, first(.expense, .needs), "Reforma"), (12, -70_000, first(.expense, .wants), "Viaje")]
            for (d, amount, category, text) in movements + (panelState == .pasado ? overspent : []) {
                _ = try await services.finance.addMovement(
                    MovementDraft(accountId: account.id, categoryId: category, bookedOn: day(d),
                                  amount: Money(minor: amount), description: text),
                    in: household.id)
            }
            try await preparePast(services.finance, household: household.id, account: account.id, categories: categories, today: today)
            _ = try await services.budgets.saveBudget(
                Budget(householdId: household.id, month: MonthKey(today), expectedIncome: Money(minor: 210_000)))
            try await prepareInvestments(services.investments, household: household.id, account: account.id, today: today)
            if panelState != .unMes, panelState != .tarde {
                try await prepareCard(services, household: household.id, payFrom: account.id, shopping: first(.expense, .wants), today: today)
            }
            try await preparePayments(services.recurring, household: household.id, account: account.id, today: today)
            try await prepareLoans(services.loans, household: household.id, today: today)
            try await prepareSavings(services, household: household.id, today: today)
            try await preparePanel(services, household: household.id, today: today)
        } catch {
            // Si algo falla, la app queda en la pantalla de entrar, como sin este modo.
        }
        await session.start()
        await AIRehearsal.prepare(session.ai)
        await showPanelState(session)
    }

    /// Los meses anteriores, desde el principio del año pasado, y lo último de este, para Comparar.
    private static func preparePast(_ service: any FinanceService, household: UUID, account: UUID, categories: [BudgetCategory],
                                    today: CalendarDay) async throws {
        let expenses = categories.filter { $0.kind == .expense }, salary = categories.first { $0.kind == .income }?.id
        let amounts = [64_000, 9_300, 12_150, 4_600, 7_800, 3_150, 18_890, 5_200]
        let first = panelState == .tarde ? -1 : 1 - today.month - 12
        for index in (panelState == .unMes ? 0 : first)...0 {
            let start = MonthKey(today).adding(months: index).firstDay
            // Los que empiezan tarde: del 12 en adelante.
            let days = panelState == .tarde ? [11, 13, 15, 17, 19, 21, 23, 25] : [1, 4, 8, 12, 15, 18, 22, 26]
            for (offset, amount) in amounts.enumerated() where index < 0 || (offset > 3 && start.adding(days: days[offset]) <= today) {
                let vary = amount * (100 + (index * 7 + offset * 11) % 23) / 100
                _ = try await service.addMovement(MovementDraft(
                    accountId: account, categoryId: expenses[offset % expenses.count].id, bookedOn: start.adding(days: days[offset]),
                    amount: Money(minor: -vary), description: "Gasto de prueba"), in: household)
            }
            guard index < 0, panelState != .tarde else { continue }
            _ = try await service.addMovement(MovementDraft(
                accountId: account, categoryId: salary, bookedOn: start, amount: Money(minor: index < -10 ? 198_000 : 210_000), description: "Nómina"),
                in: household)
        }
    }

    /// Un pago fijo en cada estado: los que ya tienen su movimiento salen pagados; el resto, según su día.
    private static func preparePayments(_ service: any RecurringService, household: UUID, account: UUID, today: CalendarDay) async throws {
        let month = MonthKey(today).firstDay
        func add(_ name: String, _ kind: RecurringKind, _ amount: Int, _ start: CalendarDay, once: Bool = false, account: UUID? = account,
                 asks: Bool = true, icon: PaymentSymbol? = nil, every: Recurrence = .monthly, intro: Int? = nil) async throws {
            let series = try await service.createRecurring(RecurringSeries(
                householdId: household, name: name, kind: kind, amount: Money(minor: amount), accountId: account, recurrence: every, startsOn: start,
                endsOn: once ? start : nil, introAmount: intro.map { Money(minor: $0) }, introCharges: intro.map { _ in 3 }, createsPending: asks,
                pendingFrom: min(start, today)))
            if let icon { _ = try await service.setRecurringIcon(series, icon.rawValue) }
        }
        // Suscripciones: solo una, que empieza el mes que viene.
        if panelState == .soloFuturas {
            return try await add("Idiomas", .subscription, 990, month.adding(months: 1), icon: .other)
        }
        try await add("Nómina", .income, 210_000, month)
        try await add("Alquiler", .essential, 75_000, min(month.adding(days: 1), today))
        try await add("Suscripción de música", .subscription, 1_299, min(month.adding(days: 7), today), icon: .music)
        // Vencidos: uno del mes pasado y otro de hace unos días. De este último no se sabe: no pide confirmación.
        try await add("Seguro del coche", .essential, 18_000, month.adding(days: -6), once: true)
        try await add("Comunidad", .essential, 5_500, today.adding(days: -3))
        try await add("Nube", .subscription, 299, today.adding(days: -5), asks: false, icon: .cloud)
        try await add("Gimnasio", .subscription, 2_499, today, icon: .dumbbell)
        // Sin cuenta: al marcarlo se elige.
        try await add("Luz", .essential, 6_420, today.adding(days: 2), account: nil, icon: .bolt)
        try await add("Matrícula", .essential, 25_000, today.adding(days: 5), once: true)
        try await add("Clases particulares", .income, 12_000, today.adding(days: 6))
        try await add("Periódico", .subscription, 499, today.adding(days: 8), icon: .newspaper)
        guard panelState == .varias else { return }
        try await add("Dominio de la web", .subscription, 1_200, today.adding(days: -200), every: Recurrence(unit: .year))
        try await add("Cine", .subscription, 1_199, today.adding(days: -10), icon: .tv, intro: 699)
        try await add("Plataforma de cursos para toda la familia", .subscription, 123_456, today.adding(days: -40), every: Recurrence(every: 3))
        try await add("Idiomas", .subscription, 990, month.adding(months: 1))
    }

    /// Un préstamo en cada estado, por los dos lados.
    private static func prepareLoans(_ service: any LoanService, household: UUID, today: CalendarDay) async throws {
        func add(_ direction: LoanDirection, _ person: String, _ amount: Int, lent: Int, due: Int? = nil, settled: Int? = nil) async throws {
            var loan = try await service.createLoan(Loan(
                householdId: household, direction: direction, person: person, amount: Money(minor: amount), lentOn: today.adding(days: -lent),
                dueOn: due.map { today.adding(days: $0) }, remind: due != nil))
            guard let settled else { return }
            loan.settledOn = today.adding(days: -settled)
            _ = try await service.updateLoan(loan)
        }
        try await add(.owedToMe, "Marta", 8_000, lent: 39, due: 10)
        try await add(.owedToMe, "Iván", 4_000, lent: 19, due: 25)
        try await add(.owedToMe, "Pablo", 2_500, lent: 79, due: 21, settled: 20)
        try await add(.iOwe, "Lucía", 4_500, lent: 23, due: -1)
        guard panelState == .varias else { return }
        try await add(.owedToMe, "Maximiliano Fernández de la Vega", 123_456_78, lent: 400, due: -3)
        try await add(.owedToMe, "Nora", 1_250, lent: 5)
        try await add(.iOwe, "Bruno", 300, lent: 11, due: 0)
        try await add(.iOwe, "Hilda", 6_000, lent: 200, due: 400)
    }

    /// Dos metas de ahorro, una deuda y una junta de cada forma, con algún aporte.
    private static func prepareSavings(_ services: AppServices, household: UUID, today: CalendarDay) async throws {
        func goal(_ name: String, _ saved: Int, of target: Int, monthly: Int? = nil, kind: GoalKind = .savings) async throws {
            _ = try await services.goals.createGoal(Goal(householdId: household, name: name, kind: kind, target: Money(minor: target),
                                                         starting: Money(minor: saved), monthlyPlan: monthly.map { Money(minor: $0) }))
        }
        try await goal("Vacaciones", 68_400, of: 120_000, monthly: 10_000)
        try await goal("Emergencias", 210_000, of: 300_000, monthly: 15_000)
        try await goal("Préstamo del coche", 250_000, of: 600_000, monthly: 20_000, kind: .debt)

        let start = MonthKey(today).adding(months: -2).firstDay
        let pot = try await services.circles.createSavingsCircle(SavingsCircle(
            householdId: household, name: "Viaje de marzo", kind: .pot, startsOn: start, myTarget: Money(minor: 20_000), people: 4,
            note: "Con Nora, Iván y Sara. Salimos el 13 de marzo."))
        let mine = panelState == .cobro ? 3 : 4
        var names = ["Iván", "Sara", "Nora", "Pablo"]
        names.insert("Tú", at: mine - 1)
        let turns = try await services.circles.createSavingsCircle(SavingsCircle(
            householdId: household, name: "Junta de la oficina", kind: .rotating, startsOn: start, contribution: Money(minor: 5_000), turns: names,
            myTurn: mine, note: "Pablo recoge el dinero en la oficina."))
        for (circle, month, amount) in [(pot, 0, 5_000), (pot, 1, 5_000), (pot, 2, 2_500), (turns, 0, 5_000), (turns, 1, 5_000)] {
            _ = try await services.circles.createCircleContribution(CircleContribution(
                householdId: household, circleId: circle.id, amount: Money(minor: amount), madeOn: start.adding(months: month)))
        }
        guard panelState == .varias else { return }
        // Muchas personas y nombres largos; una sin empezar; una completa y otra archivada.
        _ = try await services.circles.createSavingsCircle(SavingsCircle(
            householdId: household, name: "Junta de las familias del equipo de baloncesto", kind: .rotating, cadence: .fortnight,
            startsOn: today.adding(days: -100), contribution: Money(minor: 123_456), turns: (1...12).map { "Maximiliano \($0)" }, myTurn: 10))
        _ = try await services.circles.createSavingsCircle(SavingsCircle(
            householdId: household, name: "Amigos", kind: .rotating, cadence: .week, startsOn: today.adding(days: 5), contribution: Money(minor: 1_000),
            turns: ["Tú", "Nora"], myTurn: 1))
        let gift = try await services.circles.createSavingsCircle(SavingsCircle(
            householdId: household, name: "Regalo de Marta", kind: .pot, startsOn: today, myTarget: Money(minor: 3_000)))
        _ = try await services.circles.createCircleContribution(CircleContribution(
            householdId: household, circleId: gift.id, amount: Money(minor: 3_000), madeOn: today))
        var old = try await services.circles.createSavingsCircle(SavingsCircle(
            householdId: household, name: "Casa rural", kind: .pot, startsOn: start, myTarget: Money(minor: 9_000)))
        old.archivedAt = Date()
        _ = try await services.circles.updateSavingsCircle(old)
        try await goal("Regalo de Navidad", 10_000, of: 10_000)
    }

    private static func preparePanel(_ services: AppServices, household: UUID, today: CalendarDay) async throws {
        switch panelState {
        case .varias:
            let card = try await services.finance.createAccount(AccountDraft(name: "Tarjeta de compras", kind: .creditCard), in: household)
            _ = try await services.creditCards.saveCreditCard(
                CreditCardTerms(accountId: card.id, householdId: household, creditLimit: Money(minor: 100_000), paymentDay: 5))
            _ = try await services.finance.addMovement(
                MovementDraft(accountId: card.id, bookedOn: MonthKey(today).adding(months: -1).firstDay.adding(days: 6), amount: Money(minor: -90_000),
                              description: "Muebles"), in: household)
            _ = try await services.finance.createAccount(AccountDraft(name: "Tarjeta de viajes", kind: .creditCard), in: household)
        case .sinConfigurar:
            for account in try await services.finance.accounts(in: household) where account.kind == .creditCard {
                try await services.finance.deleteAccount(account.id)
            }
            _ = try await services.finance.createAccount(AccountDraft(name: "Tarjeta de viajes", kind: .creditCard), in: household)
        default: break
        }
        guard let backend = services.finance as? InMemoryBackend else { return }
        switch panelState {
        // Una lectura cancelada no es un fallo: se queda cargando.
        case .cargando:
            await backend.failCalls("dashboards(in:)", with: CancellationError())
            await backend.failCalls("recurringSeries(in:)", with: CancellationError())
            await backend.failCalls("loans(in:)", with: CancellationError())
            await backend.failCalls("savingsCircles(in:)", with: CancellationError())
            await backend.failCalls("movements(in:from:through:)", with: CancellationError())
        case .error:
            await backend.failCalls("accounts(in:)")
            await backend.failCalls("recurringCharges(in:)")
            await backend.failCalls("loans(in:)")
            await backend.failCalls("savingsCircles(in:)")
            await backend.failCalls("movements(in:from:through:)")
        case .sinTablas: await backend.failCalls("dashboards(in:)", with: AppError.unknown("PGRST205"))
        case .sinPrestamos: await backend.failCalls("loans(in:)", with: AppError.unknown("PGRST205"))
        case .sinJuntas: await backend.failCalls("savingsCircles(in:)", with: AppError.unknown("PGRST205"))
        default: break
        }
    }

    /// Los estados a los que solo se llega con la app ya abierta.
    @MainActor
    private static func showPanelState(_ session: SessionModel) async {
        guard panelState == .edicion || panelState == .sinConexion else { return }
        try? await Task.sleep(for: .seconds(1))
        if panelState == .edicion {
            session.models?.dashboards.startEditing()
        } else {
            await (session.services.finance as? InMemoryBackend)?.failCalls()
            await session.models?.finance.load()
            await session.models?.loans.load()
            await session.models?.planning.load()
            await session.models?.circles.load()
        }
    }

    /// Una tarjeta inventada con el mes pasado por pagar, compras de este mes y una compra aplazada.
    private static func prepareCard(_ services: AppServices, household: UUID, payFrom: UUID, shopping: UUID?,
                                    today: CalendarDay) async throws {
        let card = try await services.finance.createAccount(AccountDraft(name: "Tarjeta de crédito", kind: .creditCard),
                                                            in: household)
        _ = try await services.creditCards.saveCreditCard(
            CreditCardTerms(accountId: card.id, householdId: household, creditLimit: Money(minor: 300_000),
                            payFromAccountId: payFrom))
        let lastMonth = MonthKey(today).adding(months: -1).firstDay
        let thisMonth = MonthKey(today).firstDay
        let purchases: [(CalendarDay, Int, String)] = [
            (lastMonth.adding(days: 4), -6_480, "Gasolinera"),
            (lastMonth.adding(days: 11), -12_990, "Tienda de deportes"),
            (lastMonth.adding(days: 19), -4_250, "Restaurante"),
            (thisMonth, -3_120, "Supermercado"),
            (thisMonth, -45_000, "Ordenador portátil"),
        ]
        var laptop: Movement?
        for (day, amount, text) in purchases {
            let movement = try await services.finance.addMovement(
                MovementDraft(accountId: card.id, categoryId: shopping, bookedOn: min(day, today), amount: Money(minor: amount),
                              description: text), in: household)
            if amount == -45_000 { laptop = movement }
        }
        if let laptop {
            _ = try await services.creditCards.saveInstallment(
                CardInstallment(householdId: household, accountId: card.id, movementId: laptop.id, months: 6))
        }
    }

    /// Dos fondos inventados con unos meses de compras y precios, y dos planes (uno en pausa).
    private static func prepareInvestments(_ service: any InvestmentService, household: UUID, account: UUID,
                                           today: CalendarDay) async throws {
        let world = try await service.createHolding(Holding(householdId: household, name: "Fondo indexado mundial",
                                                            kind: .fund, feeRate: Decimal(string: "0.1")!))
        let bonds = try await service.createHolding(Holding(householdId: household, name: "Fondo de renta fija",
                                                            kind: .bond))
        let coin = try await service.createHolding(Holding(householdId: household, name: "Moneda digital", symbol: "MD",
                                                           kind: .crypto, feeRate: 1))
        let buys: [(Holding, Int, String, String)] = [
            (world, -6, "20", "10.00"), (world, -4, "15", "10.80"), (world, -2, "15", "11.40"),
            (bonds, -5, "100", "5.00"), (coin, -3, "0.5", "180.00"),
            // Compras de los planes, después de que empezaran.
            (world, -1, "13", "11.90"), (bonds, 0, "12", "5.06"),
        ]
        for (holding, months, quantity, price) in buys {
            _ = try await service.addTrade(InvestmentTrade(householdId: household, holdingId: holding.id,
                                                           tradedOn: today.adding(months: months),
                                                           quantity: Decimal(string: quantity)!, price: Decimal(string: price)!))
        }
        let prices: [(Holding, Int, String)] = [
            (world, -75, "11.20"), (world, -40, "11.60"), (world, -15, "12.05"), (world, 0, "12.35"),
            (bonds, -60, "5.02"), (bonds, 0, "5.06"),
            (coin, -45, "205.00"), (coin, -15, "170.00"), (coin, 0, "196.00"),
        ]
        for (holding, days, price) in prices {
            _ = try await service.recordPrice(Decimal(string: price)!, on: today.adding(days: days), for: holding.id)
        }
        _ = try await service.createPlan(InvestmentPlan(householdId: household, holdingId: world.id, accountId: account,
                                                        amount: Money(minor: 15_000), startsOn: today.adding(months: -5)))
        _ = try await service.createPlan(InvestmentPlan(householdId: household, holdingId: bonds.id, accountId: account,
                                                        amount: Money(minor: 6_000), recurrence: Recurrence(every: 2, unit: .week),
                                                        startsOn: today.adding(days: -9)))
        _ = try await service.createPlan(InvestmentPlan(householdId: household, holdingId: coin.id, amount: Money(minor: 2_500),
                                                        startsOn: today.adding(months: -2), pausedAt: Date()))
    }
}
#endif
