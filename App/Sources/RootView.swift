import SwiftUI
import STMCore
import STMUI

/// Secciones de la app. En iPhone, cuatro son pestañas y el resto se abre desde Más; en Mac, la barra lateral.
enum AppSection: String, CaseIterable, Identifiable, Hashable {
    case summary, movements, creditCards, budget, cashFlow, netWorth, compare, reports, payments, subscriptions, loans, goals, investments, creditScore, household, settings
    /// Solo en iPhone: da paso a lo que no es pestaña.
    case more

    var id: String { rawValue }

    var title: String {
        switch self {
        case .summary: String(localized: "Panel")
        case .movements: String(localized: "Movimientos")
        case .creditCards: String(localized: "Tarjetas")
        case .budget: String(localized: "Presupuesto")
        case .cashFlow: String(localized: "Flujo de caja")
        case .netWorth: String(localized: "Patrimonio")
        case .compare: String(localized: "Comparar")
        case .reports: String(localized: "Informes")
        case .creditScore: String(localized: "Score crediticio")
        case .payments: String(localized: "Pagos")
        case .subscriptions: String(localized: "Suscripciones")
        case .loans: String(localized: "Prestado")
        case .goals: String(localized: "Ahorro")
        case .investments: String(localized: "Inversiones")
        case .household: String(localized: "Hogar")
        case .settings: String(localized: "Ajustes")
        case .more: String(localized: "Más")
        }
    }

    var systemImage: String {
        switch self {
        case .summary: "square.grid.2x2"
        case .movements: "arrow.left.arrow.right"
        case .creditCards: "creditcard"
        case .budget: "chart.pie"
        case .cashFlow: "arrow.up.arrow.down"
        case .netWorth: "chart.line.uptrend.xyaxis"
        case .compare: "chart.bar.xaxis"
        case .reports: "chart.bar.doc.horizontal"
        case .creditScore: "gauge.with.dots.needle.67percent"
        case .payments: "calendar.badge.checkmark"
        case .subscriptions: "repeat"
        case .loans: "eurosign.arrow.circlepath"
        case .goals: "flag"
        case .investments: "chart.line.uptrend.xyaxis.circle"
        case .household: "person.2"
        case .settings: "slider.horizontal.3"
        case .more: "ellipsis"
        }
    }

    /// Pestañas del iPhone.
    static let phoneTabs: [AppSection] = [.summary, .movements, .payments, .more]

    /// «Más» en iPhone, en sus dos tarjetas. Ajustes va en la cabecera.
    static let moreGroups: [[AppSection]] = [[.subscriptions, .loans, .goals, .compare, .cashFlow], [.budget, .creditCards, .netWorth, .household]]

    /// Se abren desde Patrimonio.
    static let insideNetWorth: [AppSection] = [.investments, .reports, .creditScore]

    /// Barra lateral de Mac. Ajustes va aparte, abajo.
    static let sidebar: [AppSection] = [.summary, .movements, .payments] + moreGroups.joined()
}

struct RootView: View {
    let profile: Profile
    let household: Household

    @Environment(SessionModel.self) private var session
    @State private var selection: AppSection = {
        #if DEBUG
        if let section = ScreenshotMode.section { return section }
        #endif
        return .summary
    }()
    @State private var finance: FinanceModel
    @State private var budgets: BudgetModel
    @State private var planning: PlanningModel
    @State private var tracking: TrackingModel
    @State private var investments: InvestmentModel
    @State private var cards: CreditCardModel
    @State private var dashboards: DashboardModel
    @State private var loans: LoanModel
    @State private var circles: CircleModel
    /// «Deshacer» de lo último y la ficha del dinero: son de este hogar y solo están en memoria.
    @State private var undo: UndoCenter
    @State private var flight = MoneyFlight()
    @State private var addingMovement = false
    /// Cambia en cada «Nuevo gasto» de Atajos para que el formulario salga siempre vacío.
    @State private var newMovementForm = UUID()
    @State private var router = QuickActionRouter.shared
    @State private var addingAccount = false
    @State private var importingCSV = false
    @State private var creatingPanel = false
    #if os(iOS)
    /// «Añadir», desde «+», y el formulario de lo elegido.
    @State private var adding: Adding?
    @State private var stacks = Dictionary(uniqueKeysWithValues: AppSection.phoneTabs.map { ($0, TabStack()) })
    #endif

    init(profile: Profile, household: Household, finance: FinanceModel, budgets: BudgetModel, planning: PlanningModel,
         tracking: TrackingModel, investments: InvestmentModel, cards: CreditCardModel, dashboards: DashboardModel, loans: LoanModel,
         circles: CircleModel, gate: NoticeGate) {
        self.profile = profile
        self.household = household
        _finance = State(initialValue: finance)
        _budgets = State(initialValue: budgets)
        _planning = State(initialValue: planning)
        _tracking = State(initialValue: tracking)
        _investments = State(initialValue: investments)
        _cards = State(initialValue: cards)
        _dashboards = State(initialValue: dashboards)
        _loans = State(initialValue: loans)
        _circles = State(initialValue: circles)
        _undo = State(initialValue: UndoCenter(gate: gate))
    }

    var body: some View {
        VStack(spacing: 0) {
            #if os(iOS)
            if session.isDemo { DemoBanner() }
            #endif
            // Modo incógnito y sin céntimos: al cambiar se vuelve a pintar el contenido (los modelos se conservan).
            content.modifier(MoneyDisplayModifier())
                .overlay(alignment: .bottom) { UndoNotice(undo: undo, flight: flight).padding(.bottom, undoInset) }
                .overlay { MoneyLayer(flight: flight) }
            // En Mac va abajo: arriba empujaba la ventana por debajo de su barra y tapaba el principio de cada sección.
            #if os(macOS)
            if session.isDemo { DemoBanner() }
            #endif
        }
        #if os(macOS)
        .frame(minWidth: 900, minHeight: 600)
        #endif
        // Otra sección: lo que estaba en el aire era de la anterior (como `cambiaLaPantalla` de Android).
        .onChange(of: selection) { flight.screenChanged() }
        // Un guardado nuevo sustituye al aviso del movimiento borrado: nunca hay dos (regla 7). El error de otro guardado, no.
        .onChange(of: undo.signal) { if undo.hasDone { finance.lastDeleted = nil } }
        // Las hojas de los menús van dentro de los .environment para recibir los modelos.
        .sheet(isPresented: $addingMovement) { MovementFormView(movement: nil, accountId: nil).id(newMovementForm) }
        .sheet(isPresented: $addingAccount) { AccountFormView(account: nil) }
        .sheet(isPresented: $creatingPanel) { NewPanelView() }
        .sheet(isPresented: $importingCSV) {
            NavigationStack {
                CSVImportView()
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) { Button("Cerrar") { LeaveGuard.app.leaveAll { importingCSV = false } } }
                    }
            }
            #if os(macOS)
            .frame(minWidth: 560, minHeight: 520)
            #endif
        }
        // Atajos, Siri o un enlace savethemoney://nuevo-gasto: también si llegó antes de que
        // esta pantalla estuviera lista (app cerrada o cargando la sesión).
        .onChange(of: router.request, initial: true) { _, _ in handleQuickAction() }
        .focusedSceneValue(\.appActions, actions)
        .environment(finance)
        .environment(budgets)
        .environment(planning)
        .environment(tracking)
        .environment(investments)
        .environment(cards)
        .environment(dashboards)
        .environment(loans)
        .environment(circles)
        .environment(undo)
        .environment(flight)
        .task { await finance.load() }
        // Aparte: que falten los paneles, los préstamos o las juntas no toca los datos, ni al revés.
        .task { await dashboards.load() }
        .task { await loans.load() }
        .task { await circles.load() }
        // También reprograma los avisos de pagos cada vez que se abre la app.
        .task { await planning.load() }
        // Reprograma también los avisos de las aportaciones automáticas.
        .task { await investments.load() }
        // El presupuesto y el flujo se recalculan cuando cambian los movimientos, las cuentas o sus saldos
        // (la tarjeta guarda su copia de las cuentas) y avisa si algún límite del mes llega al 80 % o se pasa.
        // Hasta que termina la primera carga de las cuentas no se pide nada: así, al arrancar, cada lista se pide una vez.
        .task(id: CreditCardModel.Inputs(finance: finance)) {
            guard finance.hasLoaded else { return }
            await budgets.load()
            await budgets.checkAlerts(categories: finance.categories)
            // Las tarjetas: próximo cargo, avisos antes del cargo y del límite.
            await cards.load(accounts: finance.accounts, balances: finance.balances, categories: finance.categories)
            // Pagos fijos: apunta los cargos que han llegado y empareja los que ya entraron por CSV. Se vuelven a leer, porque el
            // servidor cambia el cargo de un movimiento que se edita o se borra (ORC-465).
            await planning.syncCharges(movements: finance.recent, reread: true)
        }
    }

    private func handleQuickAction() {
        guard let action = router.take() else { return }
        // Un formulario a medias pregunta antes de que se cierre.
        LeaveGuard.app.leaveAll { open(action) }
    }

    private func open(_ action: QuickAction) {
        switch action {
        case .newExpense:
            // Cierra las otras hojas de esta pantalla y abre el formulario vacío, como gasto.
            addingAccount = false
            importingCSV = false
            #if os(iOS)
            adding = nil
            #endif
            newMovementForm = UUID()
            addingMovement = true
        }
    }

    /// Otra sección: en Mac, la de antes se cierra con lo que tenga abierto.
    private var leavingSelection: Binding<AppSection> {
        Binding { selection } set: { section in
            guard section != selection else { return }
            LeaveGuard.app.leaveAll { selection = section }
        }
    }

    /// El aviso va encima de la barra de abajo.
    private var undoInset: CGFloat {
        #if os(iOS)
        dashboards.isEditing ? 0 : TabBar.height
        #else
        0
        #endif
    }

    private var householdReload: HouseholdReload {
        HouseholdReload(finance: finance, budgets: budgets, planning: planning, investments: investments,
                        cards: cards, tracking: tracking, dashboards: dashboards, loans: loans, circles: circles)
    }

    /// Los menús y atajos de teclado llevan a otra parte: con un formulario a medias, preguntan antes.
    private var actions: AppActions {
        unguardedActions.leavingForms(.app)
    }

    private var unguardedActions: AppActions {
        AppActions(
            newMovement: { addingMovement = true },
            newAccount: { addingAccount = true },
            importCSV: { importingCSV = true },
            refresh: {
                Task { await householdReload.reload() }
            },
            show: { section in
                #if os(iOS)
                // En iPhone solo se puede saltar a las pestañas; lo demás está dentro de Más.
                selection = AppSection.phoneTabs.contains(section) ? section : .more
                #else
                selection = section
                #endif
            }
        )
    }

    @ViewBuilder
    private var content: some View {
        #if os(iOS)
        #if DEBUG
        // Capturas de una pantalla que no es pestaña (p. ej. inversiones): se abre sola.
        if AIRehearsal.isActive {
            NavigationStack { AIRehearsalView() }
        } else if let section = ScreenshotMode.section, !AppSection.phoneTabs.contains(section) {
            NavigationStack { screen(for: section) }
        } else {
            tabs
        }
        #else
        tabs
        #endif
        #else
        NavigationSplitView {
            Sidebar(selection: leavingSelection) { creatingPanel = true }
                // Con cristal flota, a 8 del borde y con 208 de ancho (CRISTAL.md); el sistema pone la separación y el radio.
                .navigationSplitViewColumnWidth(min: 200, ideal: Cristal.isOn ? 208 : 220)
        } detail: {
            NavigationStack {
                screen(for: selection)
            }
            .id(selection)
            // B4 en Mac: la sección nueva se funde, sin deslizarse.
            .tabFade(isSelected: true)
        }
        #endif
    }

    #if os(iOS)
    /// La barra del sistema se esconde: la del diseño flota encima y está también en lo que se abre desde cada pestaña.
    private var tabs: some View {
        TabView(selection: $selection) {
            ForEach(AppSection.phoneTabs) { section in
                NavigationStack {
                    screen(for: section).background(TabStackReader(stack: stacks[section], bottomInset: dashboards.isEditing ? 0 : TabBar.height))
                }
                .tabFade(isSelected: selection == section)
                .toolbar(.hidden, for: .tabBar)
                .tag(section)
            }
        }
        .overlay(alignment: .bottom) {
            if !dashboards.isEditing {
                TabBar(selection: selection, hasPending: !planning.pending.isEmpty, isAdding: adding != nil, select: select, add: { adding = .menu })
                    // Al escribir se queda detrás del teclado, como la del sistema.
                    .ignoresSafeArea(.keyboard, edges: .bottom)
            }
        }
        .sheet(item: $adding) { AddingSheet(adding: $adding, step: $0) }
    }

    private func select(_ section: AppSection) {
        // Volver al principio de la pestaña o ir a otra cierra lo que haya abierto en ella.
        LeaveGuard.app.leaveAll {
            if section == selection { stacks[section]?.popToRoot() } else { selection = section }
        }
    }
    #endif

    @ViewBuilder
    private func screen(for section: AppSection) -> some View {
        switch section {
        case .summary:
            PanelView(show: { selection = $0 }, reload: { await householdReload.reload() })
        case .movements:
            MovementsView()
        case .creditCards:
            CreditCardsView()
        case .budget:
            BudgetView()
        case .cashFlow:
            CashFlowView()
        case .netWorth:
            NetWorthView()
        case .compare:
            CompareView()
        case .reports:
            ReportsView()
        case .creditScore:
            CreditScoreView()
        case .payments:
            PaymentsView()
        case .subscriptions:
            SubscriptionsView()
        case .loans:
            LoansView()
        case .goals:
            SavingsView()
        case .investments:
            InvestmentsView()
        case .household:
            HouseholdView(profile: profile, household: household)
        case .settings:
            SettingsView(profile: profile, household: household)
        case .more:
            #if os(iOS)
            MoreView(profile: profile, household: household)
            #else
            SettingsView(profile: profile, household: household)
            #endif
        }
    }
}

/// Los modelos del hogar abierto que se recargan juntos.
struct HouseholdReload {
    let finance: FinanceModel
    let budgets: BudgetModel
    let planning: PlanningModel
    let investments: InvestmentModel
    let cards: CreditCardModel
    let tracking: TrackingModel
    let dashboards: DashboardModel
    let loans: LoanModel
    let circles: CircleModel

    /// Recarga todo lo del hogar: lo que usan ⌘R («Actualizar») y «Empezar de cero». Sigue el orden de la carga
    /// de arranque: primero las cuentas y los movimientos, y después lo que depende de ellos.
    /// No se puede confiar en el cambio de `CreditCardModel.Inputs`: si la recarga no cambia nada, no se dispara.
    @MainActor
    func reload() async {
        async let panels: Void = dashboards.load()
        async let lent: Void = loans.load()
        async let shared: Void = circles.load()
        await finance.load()
        await budgets.load()
        await budgets.checkAlerts(categories: finance.categories)
        await cards.load(accounts: finance.accounts, balances: finance.balances, categories: finance.categories)
        await planning.load()
        await planning.syncCharges(movements: finance.recent)
        await investments.load()
        // El seguimiento (patrimonio, informes e historial de crédito) lo cargan las vistas al cambiar sus datos.
        await tracking.loadHistory()
        await tracking.loadSixMonths()
        await tracking.loadScores()
        await tracking.loadReport()
        await panels
        await lent
        await shared
    }

    /// Borra la cuenta y recarga lo que la usaba (ver `reloadReferences`).
    @MainActor
    func deleteAccount(_ account: Account) async -> Bool {
        guard await finance.deleteAccount(account) else { return false }
        await reloadReferences()
        return true
    }

    /// Borra la categoría y recarga lo que la usaba (ver `reloadReferences`).
    @MainActor
    func delete(_ category: BudgetCategory) async -> Bool {
        guard await finance.delete(category) else { return false }
        await reloadReferences()
        return true
    }

    /// Tras borrar una cuenta o una categoría. El servidor deja sin ella (`on delete set null`, con versión nueva) los
    /// pagos fijos, las metas, las inversiones, sus aportaciones y las tarjetas que la usaban, y el presupuesto pierde
    /// su límite. Se recargan para que la siguiente edición no dé un falso «ha cambiado en otro dispositivo».
    @MainActor
    private func reloadReferences() async {
        await budgets.load()
        await cards.load(accounts: finance.accounts, balances: finance.balances, categories: finance.categories)
        await planning.load()
        await investments.load()
    }
}

#Preview {
    let services = AppServices.demo()
    let household = Household(name: "Casa de prueba")
    return RootView(profile: Profile(username: "ana"), household: household,
                    finance: FinanceModel(household: household, service: services.finance),
                    budgets: BudgetModel(household: household, service: services.budgets),
                    planning: PlanningModel(household: household, recurring: services.recurring, goals: services.goals),
                    tracking: TrackingModel(household: household, finance: services.finance, budgets: services.budgets,
                                            scores: services.creditScores),
                    investments: InvestmentModel(household: household, service: services.investments),
                    cards: CreditCardModel(household: household, service: services.creditCards, finance: services.finance),
                    dashboards: DashboardModel(household: household, service: services.dashboards),
                    loans: LoanModel(household: household, service: services.loans),
                    circles: CircleModel(household: household, service: services.circles), gate: NoticeGate())
        .environment(SessionModel(services: services))
}
