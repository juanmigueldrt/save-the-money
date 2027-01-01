import SwiftUI
import STMCore
import STMUI

@main
struct SaveTheMoneyApp: App {
    @State private var session: SessionModel
    #if os(macOS)
    @NSApplicationDelegateAdaptor(QuitDelegate.self) private var quit
    #endif

    init() {
        // Antes de pintar nada, para que todo salga con la fuente del diseño.
        BrandFonts.register()
        // Lo exportado en una sesión anterior no debe seguir en la carpeta temporal.
        ExportFiles.clear()
        let config = AppConfig.fromBundle()
        var services = AppServices.make(config: config)
        #if DEBUG
        if ScreenshotMode.isActive { services = AIRehearsal.isActive ? AIRehearsal.services() : .demo() }
        #endif
        // En las capturas y en las pruebas, los gráficos salen ya dibujados.
        var drawsCharts = ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil
        #if DEBUG
        drawsCharts = drawsCharts && !ScreenshotMode.isActive
        #endif
        if drawsCharts { FirstTimeToday.app = FirstTimeToday() }
        _session = State(initialValue: SessionModel(services: services, clearLocalData: { await LocalAccountData.clear() },
                                                     clearVisible: { await LocalAccountData.clearVisible() }))
    }

    /// Fase de toda la app (no la de cada ventana), para el bloqueo.
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            AppRootView()
                .environment(session)
                // El tinte pinta también el texto de los botones del sistema, y el acento nunca es texto.
                .tint(Palette.texto)
                // La app está en español: fechas, meses de los gráficos y selectores, aunque el dispositivo no lo esté.
                .environment(\.locale, AppRegion.locale)
                .task {
                    #if os(macOS)
                    quit.session = session
                    #endif
                    #if DEBUG
                    if ScreenshotMode.isActive { await ScreenshotMode.prepare(session); return }
                    #endif
                    await session.start()
                }
                // Con la app bloqueada, el enlace espera a que se desbloquee.
                // Un formulario a medias pregunta antes de que el enlace lo cierre.
                .onOpenURL { url in AppLockModel.shared.whenUnlocked { LeaveGuard.app.leaveAll { session.handle(url: url) } } }
                .modifier(AppLockModifier(appPhase: scenePhase))
                .onChange(of: scenePhase) { _, phase in if phase == .active { session.refreshColors() } }
        }
        .commands { AppCommands() }
        #if os(macOS)
        .defaultSize(width: 1280, height: 800)
        .windowResizability(.contentMinSize)
        #endif
    }
}

#if os(macOS)
/// ⌘Q con el panel a medio editar: se guarda antes de cerrar, como «Listo».
@MainActor
final class QuitDelegate: NSObject, NSApplicationDelegate {
    weak var session: SessionModel?
    /// Volver a pedir cerrar. Las pruebas lo cambian para no cerrar la app de pruebas.
    var terminate: @MainActor (NSApplication) -> Void = { $0.terminate(nil) }

    func applicationShouldTerminate(_ sender: NSApplication) -> NSApplication.TerminateReply {
        // ⌘Q con un formulario a medias: pregunta antes, y con «Salir» se vuelve a pedir cerrar.
        if LeaveGuard.app.hasChanges {
            // Fuera de cualquier tarea: si «Salir» llega desde una, mientras macOS espera la respuesta de `terminateLater` no
            // corre ninguna otra, la respuesta no llega y la app ni se cierra ni atiende otro ⌘Q.
            LeaveGuard.app.leaveAll { [terminate] in RunLoop.main.perform { MainActor.assumeIsolated { terminate(sender) } } }
            return .terminateCancel
        }
        guard let dashboards = session?.models?.dashboards else { return .terminateNow }
        Task {
            await dashboards.saveOnLeave()
            sender.reply(toApplicationShouldTerminate: true)
        }
        // Sin conexión, cerrar no espera más: lo que no se haya guardado se pierde.
        Task {
            try? await Task.sleep(for: .seconds(5))
            sender.reply(toApplicationShouldTerminate: true)
        }
        return .terminateLater
    }
}
#endif

/// Elige la pantalla según el estado de la sesión.
struct AppRootView: View {
    @Environment(SessionModel.self) private var session

    var body: some View {
        Group {
            switch session.state {
            case .loading:
                ProgressView()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Palette.bgGrouped)
            case .signedOut:
                AuthFlowView()
            case .offline(let message):
                OfflineView(message: message)
            case .needsHousehold(let profile):
                HouseholdOnboardingView(profile: profile)
            case .ready(let profile, let household):
                // `models` existe siempre en `.ready` (lo crea la sesión al entrar en el hogar).
                if let models = session.models {
                    RootView(profile: profile, household: household,
                             finance: models.finance, budgets: models.budgets, planning: models.planning,
                             tracking: models.tracking, investments: models.investments, cards: models.cards,
                             dashboards: models.dashboards, loans: models.loans, circles: models.circles,
                             gate: models.gate)
                        .environment(models.household)
                        // Otro hogar u otro día de inicio del mes: modelos nuevos, así que todo se vuelve a cargar.
                        .id("\(household.id)-\(household.monthStartDay)")
                        // Fuera del .id: un enlace de invitación con un hogar abierto pide confirmación.
                        .modifier(JoinFromLinkModifier(household: household))
                }
            }
        }
        .animation(.default, value: session.state)
        .preferredColorScheme(session.theme.colorScheme)
        // Aquí y no en la escena: un modificador más en el contenido de WindowGroup cambia la identidad de la ventana
        // que macOS guarda, y tras un cierre forzado la app arrancaba sin ventana.
        .toggleStyle(AccentToggleStyle())
        // Figtree también en lo que no pide un estilo: formularios, listas y barra lateral.
        .font(TextStyle.cuerpo.font)
    }
}

/// Los modelos de un hogar abierto. Los crea `SessionModel` una sola vez al entrar en el hogar.
@MainActor
struct HouseholdModels {
    let householdId: UUID
    /// Con el que se crearon: si cambia, `SessionModel` los rehace.
    let monthStartDay: Int
    /// Mientras estos modelos sean los abiertos, sus avisos valen; al dejarlos, `SessionModel` la cierra.
    let gate = NoticeGate()
    let finance: FinanceModel
    let budgets: BudgetModel
    let planning: PlanningModel
    let tracking: TrackingModel
    let investments: InvestmentModel
    let cards: CreditCardModel
    let dashboards: DashboardModel
    let loans: LoanModel
    let circles: CircleModel
    let household: HouseholdModel

    init(household: Household, userId: UUID, services: AppServices) {
        householdId = household.id
        monthStartDay = household.monthStartDay
        finance = FinanceModel(household: household, service: services.finance)
        budgets = BudgetModel(household: household, service: services.budgets,
                              alerts: services.isDemo ? NoBudgetAlerts() : LocalBudgetAlerts(gate: gate))
        planning = PlanningModel(household: household, recurring: services.recurring, goals: services.goals,
                                 reminders: services.isDemo ? NoReminders() : LocalReminders(gate: gate))
        tracking = TrackingModel(household: household, finance: services.finance,
                                 budgets: services.budgets, scores: services.creditScores)
        investments = InvestmentModel(household: household, service: services.investments,
                                      reminders: services.isDemo ? NoReminders() : LocalReminders(gate: gate))
        cards = CreditCardModel(household: household, service: services.creditCards, finance: services.finance,
                                reminders: services.isDemo ? NoReminders() : LocalReminders(gate: gate),
                                alerts: services.isDemo ? NoBudgetAlerts() : LocalBudgetAlerts(gate: gate))
        dashboards = DashboardModel(household: household, service: services.dashboards,
                                    openKey: LocalAccountData.openPanelPrefix + "\(userId.uuidString).\(household.id.uuidString)")
        loans = LoanModel(household: household, service: services.loans,
                          reminders: services.isDemo ? NoReminders() : LocalReminders(gate: gate))
        circles = CircleModel(household: household, service: services.circles)
        self.household = HouseholdModel(householdId: household.id, service: services.households)
    }

    /// Vuelve a escribir los avisos con lo ya cargado. Lo que no ha llegado no se toca: sus avisos se perderían.
    func rescheduleLoaded() async {
        if planning.isLoaded { await planning.reschedule() }
        if investments.isLoaded { await investments.reschedule() }
        if cards.isLoaded { await cards.reschedule() }
        if loans.isLoaded { await loans.reschedule() }
    }
}

/// Hay sesión guardada pero no se ha podido cargar: aviso y «Reintentar», sin pedir entrar otra vez.
struct OfflineView: View {
    let message: String
    @Environment(SessionModel.self) private var session
    @State private var isWorking = false

    var body: some View {
        VStack(spacing: Spacing.s16) {
            Text(message)
                .font(Typography.body)
                .foregroundStyle(Palette.label)
                .multilineTextAlignment(.center)
            Button("Reintentar") {
                isWorking = true
                Task {
                    await session.start()
                    isWorking = false
                }
            }
            .buttonStyle(PrimaryButtonStyle())
            .disabled(isWorking)
            // Salida por si el fallo no se arregla reintentando.
            Button("Cerrar sesión") { Task { await session.signOut() } }
                .font(Typography.subheadlineEmphasis)
                .foregroundStyle(Palette.labelSecondary)
                .buttonStyle(.plain)
        }
        .padding(Spacing.s24)
        .formWidth()
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Palette.bgGrouped)
    }
}

extension AppTheme {
    /// nil = lo que diga el sistema.
    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }
}
