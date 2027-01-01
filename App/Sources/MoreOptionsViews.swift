import SwiftUI
import STMCore
import STMUI

#if os(iOS)
/// «Más»: las secciones que no están en la barra de navegación. Los ajustes, en el botón de arriba.
struct MoreView: View {
    let profile: Profile
    let household: Household

    @Environment(FinanceModel.self) private var finance
    @Environment(PlanningModel.self) private var planning
    @Environment(LoanModel.self) private var loans
    @Environment(CircleModel.self) private var circles
    @Environment(TrackingModel.self) private var tracking

    var body: some View {
        ScrollView {
            VStack(spacing: Spacing.s12) {
                ForEach(AppSection.moreGroups, id: \.self) { SectionLinks(sections: $0, detail: detail, destination: screen) }
            }
            .pageLayout()
        }
        .background(Palette.fondo)
        .safeAreaInset(edge: .top, spacing: 0) { header }
        // Solo sale en el botón «Atrás» de lo que se abre.
        .navigationTitle(AppSection.more.title)
        .toolbar(.hidden, for: .navigationBar)
        .task(id: tracking.comparisonSource(finance)) { await tracking.loadComparison(tracking.comparisonSource(finance)) }
    }

    private var header: some View {
        HStack(spacing: Spacing.s8) {
            WholeWordsText(AppSection.more.title).textStyle(.titulo).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
            Spacer(minLength: Spacing.s8)
            NavigationLink { screen(for: .settings) } label: { Label(AppSection.settings.title, systemImage: AppSection.settings.systemImage) }
                .buttonStyle(CircleButtonStyle())
        }
        .padding(.horizontal, Spacing.s16)
        .padding(.top, Spacing.s8)
        .frame(minHeight: 56)
        .background(Palette.fondo)
    }

    private func detail(_ section: AppSection) -> String {
        switch section {
        case .subscriptions: planning.subscriptions.summary(on: planning.day)
        case .loans: loans.detail
        case .goals: savings
        case .compare: comparison
        case .cashFlow: String(localized: "De dónde viene y a dónde va")
        case .budget: String(localized: "Por categorías")
        case .creditCards: String(localized: "Límites y próximos cargos")
        case .netWorth: String(localized: "Lo que tienes y lo que debes")
        case .household: String(localized: "Miembros e invitaciones")
        default: ""
        }
    }

    /// «2 metas · 2 juntas».
    private var savings: String {
        let goals = planning.goals.filter { !$0.isArchived }.count, shared = circles.active.count
        let parts = [goals > 0 ? String(localized: "\(goals) metas") : nil, shared > 0 ? String(localized: "\(shared) juntas") : nil].compactMap { $0 }
        return parts.isEmpty ? WidgetKind.savings.detail : parts.joined(separator: " · ")
    }

    /// «5 % más que en noviembre», si ya hay con qué comparar.
    private var comparison: String {
        guard case .ready(let comparison) = Comparison.state(tracking, finance: finance) else { return WidgetKind.compare.detail }
        let short = ComparisonTexts(comparison: comparison, filter: .expense).short
        return "\(short.amount) \(short.what)"
    }

    @ViewBuilder
    private func screen(for section: AppSection) -> some View {
        switch section {
        case .subscriptions: SubscriptionsView()
        case .loans: LoansView()
        case .goals: SavingsView()
        case .compare: CompareView()
        case .cashFlow: CashFlowView()
        case .budget: BudgetView()
        case .creditCards: CreditCardsView()
        case .netWorth: NetWorthView()
        case .household: HouseholdView(profile: profile, household: household)
        default: SettingsView(profile: profile, household: household)
        }
    }
}
#endif

/// Ajustes: apariencia, avisos, categorías, datos y sesión.
struct SettingsView: View {
    let profile: Profile
    let household: Household

    @Environment(SessionModel.self) private var session
    @Environment(FinanceModel.self) private var finance
    @Environment(PlanningModel.self) private var planning
    @Environment(InvestmentModel.self) private var investments
    @Environment(CreditCardModel.self) private var cards
    @Environment(LoanModel.self) private var loans
    @AppStorage(LocalReminders.enabledKey) private var remindersEnabled = true
    @AppStorage(LocalBudgetAlerts.enabledKey) private var budgetAlertsEnabled = true
    @AppStorage(HabitSettings.logReminderKey) private var logReminder: HabitSettings.LogReminder = .off
    @AppStorage(HabitSettings.logHourKey) private var logHour = 21
    @AppStorage(HabitSettings.weeklySummaryKey) private var weeklySummary = true
    @State private var themeError: String?
    @State private var csvFile: URL?
    @State private var isExporting = false
    @State private var exportError: String?
    @State private var resetting = false
    @State private var choosingColors = false

    /// La pareja de colores: en iPhone abre «Colores»; en Mac, su hoja.
    @ViewBuilder private var colorsRow: some View {
        let label = LabeledContent {
            Text(verbatim: "\(session.colors.pair.title) · \(session.colors.pair.detail)")
        } label: {
            Text("Colores")
        }
        #if os(iOS)
        NavigationLink { ColorsView() } label: { label }
        #else
        Button { choosingColors = true } label: { HStack { label; Image(systemName: "chevron.right").accessibilityHidden(true) } }
            .buttonStyle(.plain)
            .sheet(isPresented: $choosingColors) { ColorsView(isSheet: true).environment(session).frame(width: 520) }
        #endif
    }

    var body: some View {
        List {
            Section {
                Picker("Tema", selection: themeBinding) {
                    ForEach(AppTheme.allCases, id: \.self) { Text($0.title).tag($0) }
                }
                .pickerStyle(.segmented)
                ErrorText(message: themeError)
                colorsRow
            } header: {
                Text("Apariencia")
            } footer: {
                Text("Se guarda en tu perfil. «Automático» sigue el modo claro u oscuro del dispositivo.")
            }

            DisplayOptionsSection()

            AppLockSection()

            ChangePasswordSection()

            if !session.removedHouseholds.isEmpty {
                Section("Hogares anteriores") { RemovedHouseholdRows() }
            }

            Section {
                Toggle("Avisos de pagos fijos", isOn: $remindersEnabled)
                    .onChange(of: remindersEnabled) { _, _ in
                        // Apaga (o vuelve a encender) todos: pagos fijos, tarjetas, aportaciones y préstamos.
                        Task {
                            await planning.reschedule()
                            await investments.reschedule()
                            await cards.reschedule()
                            await loans.reschedule()
                        }
                    }
                Toggle("Avisos de límites del presupuesto", isOn: $budgetAlertsEnabled)
            } header: {
                Text("Avisos")
            } footer: {
                Text("Los lanza este dispositivo: antes de cada pago fijo, cargo de tarjeta, aportación o devolución de un préstamo, y cuando una categoría o grupo del presupuesto llega al 80 % o se pasa.")
            }

            Section {
                Picker("Recordarme apuntar gastos", selection: $logReminder) {
                    ForEach(HabitSettings.LogReminder.allCases) { Text($0.title).tag($0) }
                }
                if logReminder != .off {
                    Stepper("A las \(logHour):00", value: $logHour, in: 6...23)
                }
                Toggle("Resumen semanal los lunes", isOn: $weeklySummary)
            } header: {
                Text("Recordatorios")
            } footer: {
                Text("Un aviso para no olvidar apuntar lo gastado y, cada lunes a las 9:00, otro con el resumen de la semana anterior.")
            }
            .onChange(of: logReminder) { _, _ in Task { await planning.rescheduleHabits() } }
            .onChange(of: logHour) { _, _ in Task { await planning.rescheduleHabits() } }
            .onChange(of: weeklySummary) { _, _ in Task { await planning.rescheduleHabits() } }

            Section("Categorías") {
                NavigationLink {
                    CategoriesView()
                } label: {
                    Label("Tus categorías", systemImage: "tag")
                }
            }

            Section("IA") {
                NavigationLink { AISettingsView() } label: {
                    Label {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("IA")
                            if let detail = aiDetail { Text(detail).font(Typography.footnote).foregroundStyle(Palette.labelSecondary) }
                        }
                    } icon: {
                        Image(systemName: "sparkles")
                    }
                }
            }

            Section {
                NavigationLink {
                    CSVImportView(pushed: true)
                } label: {
                    Label("Importar CSV del banco", systemImage: "square.and.arrow.down")
                }
                exportRow
                NavigationLink {
                    BillsReportView()
                } label: {
                    Label("PDF de pagos del mes", systemImage: "doc.richtext")
                }
                ErrorText(message: exportError)
            } header: {
                Text("Datos")
            } footer: {
                Text("Los ficheros se crean en este dispositivo y sólo salen de él si tú los compartes.")
            }

            Section {
                Button(role: .destructive) { resetting = true } label: {
                    Label("Borrar datos y empezar de cero", systemImage: "trash")
                        .foregroundStyle(Palette.negativeText)
                }
            } footer: {
                Text("Borra lo que creaste tú: cuentas, tarjetas, movimientos, presupuestos, pagos fijos, metas, inversiones, préstamos y juntas. Lo que crearon otros miembros se queda, salvo lo que cuelga de algo tuyo.")
            }

            Section {
                Button { Task { await session.signOut() } } label: {
                    Label("Cerrar sesión", systemImage: "rectangle.portrait.and.arrow.right")
                }
            } footer: {
                Text("Sesión iniciada como \(profile.name).")
            }

            DeleteAccountSection()
        }
        .brandBackground()
        .navigationTitle("Ajustes")
        .sheet(isPresented: $resetting) { ResetHouseholdView(household: household) }
    }

    /// Sin saber aún si puede usarla, no se dice nada.
    private var aiDetail: String? {
        if session.ai.source == .shared, session.ai.status?.isActive == false { return String(localized: "La IA está apagada por ahora") }
        if session.ai.source != nil { return String(localized: "Lista para usar al importar") }
        return session.ai.isUnknown ? nil : String(localized: "Para usarla al importar, pon tu clave")
    }

    private var themeBinding: Binding<AppTheme> {
        Binding(get: { session.theme }, set: { newTheme in
            Task {
                do {
                    themeError = nil
                    try await session.setTheme(newTheme)
                } catch {
                    themeError = (error as? AppError)?.text ?? AppError.unknown("").errorDescription
                }
            }
        })
    }

    @ViewBuilder
    private var exportRow: some View {
        if let csvFile {
            ShareLink(item: csvFile) {
                Label("Compartir \(csvFile.lastPathComponent)", systemImage: "square.and.arrow.up")
            }
        } else {
            Button {
                Task { await exportCSV() }
            } label: {
                HStack {
                    Label("Exportar CSV para Excel", systemImage: "tablecells")
                    Spacer()
                    if isExporting { ProgressView() }
                }
            }
            .disabled(isExporting)
        }
    }

    private func exportCSV() async {
        isExporting = true
        defer { isExporting = false }
        exportError = nil
        guard let data = await finance.exportCSV() else {
            exportError = finance.error
            return
        }
        // Ha llegado con la sesión ya acabada: no deja un fichero de esa cuenta.
        guard session.models?.finance === finance else { return }
        do {
            csvFile = try ExportFiles.write(data, named: MovementsCSV.fileName())
        } catch {
            exportError = String(localized: "No se ha podido crear el fichero.")
        }
    }
}

/// Ficheros exportados: van a la carpeta temporal de la app. La carpeta se vacía al arrancar, al cerrar
/// sesión y antes de cada exportación, así no quedan datos de una exportación anterior.
enum ExportFiles {
    static var folder: URL { FileManager.default.temporaryDirectory.appendingPathComponent("exportar", isDirectory: true) }

    static func clear() {
        try? FileManager.default.removeItem(at: folder)
    }

    /// `keeping`: no borra lo que ya hay, para exportar dos ficheros a la vez.
    static func write(_ data: Data, named name: String, keeping: Bool = false) throws -> URL {
        if !keeping { clear() }
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let url = folder.appendingPathComponent(name)
        // En macOS escribir con protección completa falla (EPERM); allí sólo queda el borrado de la carpeta.
        #if os(iOS)
        let options: Data.WritingOptions = [.atomic, .completeFileProtection]
        #else
        let options: Data.WritingOptions = [.atomic]
        #endif
        try data.write(to: url, options: options)
        return url
    }
}
