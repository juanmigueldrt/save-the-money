import SwiftUI
import STMCore
import STMUI

/// Tarjeta de una meta: barra de progreso y proyección.
struct GoalCard: View {
    let progress: GoalProgress

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            HStack {
                Label(progress.goal.trimmedName, systemImage: progress.goal.systemImage)
                    .font(Typography.headline)
                    .foregroundStyle(Palette.label)
                Spacer()
                Text("\(progress.percent) %")
                    .numberStyle(.cuerpoFuerte)
                    .foregroundStyle(progress.isReached ? Palette.positiveText : Palette.labelSecondary)
            }
            // D5: la barra y lo que llevas cambian cuando llega la ficha.
            WhenArrived(value: progress.fraction, figuresOnly: true) { ProgressBar(fraction: $0) }
                .animation(Motion.normal, value: progress.fraction)
            WhenArrived(value: GoalText.amounts(progress), figuresOnly: true) { text in
                Text(text)
                    .font(Typography.subheadline)
                    .foregroundStyle(Palette.label)
                    .rollingNumber(Double(progress.saved.minor), text: text)
            }
            .moneySpot(MoneyKeys.goal(progress.goal.id))
            Text(GoalText.projection(progress))
                .font(Typography.footnote)
                .foregroundStyle(progress.isOnTrack == false ? Palette.negativeText : Palette.labelSecondary)
        }
        .card()
        .accessibilityElement(children: .combine)
    }
}

struct ProgressBar: View {
    let fraction: Double

    var body: some View {
        GeometryReader { proxy in
            ZStack(alignment: .leading) {
                Capsule().fill(Palette.bgGrouped)
                Capsule().fill(Palette.accent)
                    .frame(width: max(0, proxy.size.width * fraction))
            }
        }
        .frame(height: 8)
        .accessibilityHidden(true)
    }
}

/// Textos de las metas, en un solo sitio para la tarjeta y el detalle.
enum GoalText {
    static func amounts(_ progress: GoalProgress) -> String {
        switch progress.goal.kind {
        case .savings: String(localized: "\(progress.saved.formatted()) de \(progress.goal.target.formatted())")
        case .debt: String(localized: "Pagado \(progress.saved.formatted()) de \(progress.goal.target.formatted())")
        }
    }

    static func projection(_ progress: GoalProgress) -> String {
        if progress.isReached { return progress.goal.kind == .savings ? String(localized: "¡Meta conseguida!") : String(localized: "¡Deuda pagada!") }
        var parts: [String] = []
        if let pace = progress.monthlyPace, let month = progress.projectedMonth {
            parts.append(String(localized: "A \(pace.formatted()) al mes, la alcanzas en \(month.title.lowercased())"))
        } else {
            parts.append(String(localized: "Faltan \(progress.remaining.formatted()). Añade una aportación o un plan mensual para ver cuándo llegarás"))
        }
        if let needed = progress.neededMonthly, let date = progress.goal.targetOn {
            let verdict = progress.isOnTrack == true ? String(localized: "vas bien") : String(localized: "necesitas \(needed.formatted()) al mes")
            parts.append(String(localized: "Para el \(date.longTitle) de \(String(date.year)), \(verdict)"))
        }
        return parts.joined(separator: ". ") + "."
    }
}

/// Detalle de una meta: progreso, aportaciones y botón para aportar.
struct GoalDetailView: View {
    @Environment(UndoCenter.self) private var undo
    let goalId: UUID

    @Environment(PlanningModel.self) private var planning
    @State private var editing = false
    @State private var contributing = false
    @State private var deletingContribution: GoalContribution?

    private var goal: Goal? { planning.goals.first { $0.id == goalId } }

    var body: some View {
        Group {
            if let goal {
                content(goal)
            } else {
                EmptyHint(text: String(localized: "Esta meta ya no existe."))
                    .padding(Spacing.s16)
            }
        }
        .background(Palette.bgGrouped)
    }

    private func content(_ goal: Goal) -> some View {
        let progress = planning.progress(of: goal)
        let coins = GoalCoins(goal: goal, contributions: planning.contributions(of: goal))
        let today = CalendarDay()
        return List {
            Section {
                GoalCoinsCard(goal: goal, coins: coins, today: today)
                    .moneySpot(MoneyKeys.goal(goal.id))
                    .listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
            }
            Section {
                if coins.isReached {
                    if !goal.isArchived { Button("Archivar", systemImage: "archivebox") { Task { await archive(goal) } } }
                } else {
                    Button(goal.kind == .savings ? "Añadir aportación" : "Apuntar un pago", systemImage: "plus") {
                        contributing = true
                    }
                }
            }
            if !coins.isReached {
                Section {
                    row(String(localized: "Te falta"), AmountText(Money(minor: coins.missing)))
                    if let pace = progress.monthlyPace {
                        row(String(localized: "Aportas cada mes"), AmountText(pace))
                    } else {
                        Button { editing = true } label: { row(String(localized: "Aportar cada mes"), Text("Elegir")) }
                    }
                    if let limit = progress.goal.targetOn {
                        let late = limit < today
                        let state = late ? String(localized: "Ya ha pasado")
                            : progress.isOnTrack == true ? String(localized: "Vas bien")
                            : String(localized: "Necesitas \((progress.neededMonthly ?? progress.remaining).formatted()) al mes")
                        row(String(localized: "Para el \(GoalCoinsCard.date(limit, today: today))"), Text(state),
                            color: late || progress.isOnTrack != true ? Palette.negativeText : Palette.label)
                    }
                    if let month = progress.projectedMonth {
                        row(String(localized: "A este ritmo, acabas en"), Text(verbatim: "\(month.name) de \(String(month.year))"))
                    }
                }
            }
            Section("Tus aportaciones") {
                let items = planning.contributions(of: goal)
                if items.isEmpty {
                    Text("Todavía no hay aportaciones.")
                        .foregroundStyle(Palette.labelSecondary)
                }
                ForEach(items) { item in
                    BesideOrBelow {
                        HStack {
                            VStack(alignment: .leading, spacing: Spacing.s8) {
                                Text(item.madeOn.shortText)
                                    .font(Typography.subheadlineEmphasis)
                                if let note = item.note {
                                    Text(note)
                                        .font(Typography.footnote)
                                        .foregroundStyle(Palette.labelSecondary)
                                }
                            }
                        }
                        AmountText(item.amount)
                            .textStyle(.cuerpoFuerte)
                            .foregroundStyle(item.amount.isNegative ? Palette.negativeText : Palette.label)
                    }
                    .swipeActions {
                        Button("Borrar", role: .destructive) { deletingContribution = item }
                    }
                    .contextMenu {
                        Button("Borrar", role: .destructive) { deletingContribution = item }
                    }
                }
            }
            if let error = planning.error {
                Section { ErrorText(message: error) }
            }
        }
        .brandBackground()
        .navigationTitle(goal.trimmedName)
        .toolbar {
            ToolbarItem(placement: .primaryAction) { Button("Editar") { editing = true } }
        }
        .sheet(isPresented: $editing) { GoalFormView(goal: goal) }
        .sheet(isPresented: $contributing) { ContributionFormView(goal: goal) }
        .confirmationDialog("¿Borrar esta aportación?",
                            isPresented: Binding(get: { deletingContribution != nil }, set: { if !$0 { deletingContribution = nil } }),
                            titleVisibility: .visible, presenting: deletingContribution) { item in
            Button("Borrar aportación", role: .destructive) { Task { if await planning.delete(item) { undo.forget() } } }
        } message: { _ in
            Text("La meta bajará en lo que sumaba esta aportación. No se puede deshacer.")
        }
    }

    /// Una fila de dato: el nombre y, a su lado o debajo, su valor.
    private func row(_ name: String, _ value: some View, color: Color = Palette.label) -> some View {
        BesideOrBelow {
            Text(name).foregroundStyle(Palette.label)
            value.textStyle(.cuerpoFuerte).foregroundStyle(color)
        }
        .accessibilityElement(children: .combine)
    }

    /// Conseguida, «Archivar» la quita de la lista; sigue en las archivadas.
    private func archive(_ goal: Goal) async {
        _ = await undo.archive(goal, true, text: String(localized: "Meta archivada"), save: planning.saved, read: { planning.goal(goal.id) })
    }
}

/// Crear o editar una meta.
struct GoalFormView: View {
    let goal: Goal?

    @Environment(PlanningModel.self) private var planning
    @Environment(FinanceModel.self) private var finance
    @Environment(UndoCenter.self) private var undo
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var kind: GoalKind = .savings
    @State private var target = ""
    @State private var starting = ""
    @State private var monthlyPlan = ""
    @State private var hasDate = false
    @State private var targetOn = CalendarDay.gregorian.date(byAdding: .year, value: 1, to: Date()) ?? Date()
    @State private var accountId: UUID?
    /// Identificador de la meta nueva, uno por formulario: reintentar el alta con el mismo no crea otra.
    @State private var newGoalId = UUID()
    @State private var error: String?
    @State private var isWorking = false
    @State private var confirmingDelete = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("Tipo", selection: $kind) {
                        ForEach(GoalKind.allCases, id: \.self) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    TextField(kind == .savings ? "Nombre, p. ej. Viaje de verano" : "Nombre, p. ej. Préstamo del coche", text: $name)
                    TextField(kind == .savings ? "Cuánto quieres juntar" : "Cuánto se debía al empezar", text: $target)
                        .decimalInput()
                    TextField(kind == .savings ? "Lo que ya tienes ahorrado (opcional)" : "Lo que ya has pagado (opcional)", text: $starting)
                        .decimalInput()
                }
                Section {
                    TextField("Aportación mensual prevista (opcional)", text: $monthlyPlan)
                        .decimalInput()
                    Toggle("Tiene fecha objetivo", isOn: $hasDate)
                    if hasDate {
                        DatePicker("Fecha objetivo", selection: $targetOn, in: Date()..., displayedComponents: .date)
                    }
                    Picker("Cuenta asociada", selection: $accountId) {
                        Text("Ninguna").tag(UUID?.none)
                        ForEach(finance.activeAccounts) { Text($0.name).tag(Optional($0.id)) }
                    }
                } footer: {
                    Text("Sin aportación prevista, la proyección usa la media de tus aportaciones de los últimos 3 meses. Solo tú ves esta meta.")
                }
                if let goal {
                    Section {
                        Button(goal.isArchived ? "Desarchivar" : "Archivar") { Task { await toggleArchive() } }
                        Button("Borrar meta y aportaciones", role: .destructive) { confirmingDelete = true }
                    }
                }
                if let error {
                    Section { ErrorText(message: error) }
                }
            }
            .formStyle(.grouped)
            .sheetBackground()
            .navigationTitle(goal == nil ? "Nueva meta" : "Editar meta")
            .formToolbar(isWorking: isWorking, cancel: { dismiss() }, save: { await save() })
            .confirmationDialog("¿Borrar esta meta?", isPresented: $confirmingDelete, titleVisibility: .visible) {
                Button("Borrar meta", role: .destructive) { Task { await delete() } }
            } message: {
                Text("Se borran también sus aportaciones. No se puede deshacer.")
            }
        }
        .frame(minWidth: 360, minHeight: 460)
        .onAppear(perform: fill)
        .asksBeforeLeaving(name, kind, FormAmount(target), FormAmount(starting, blankIsZero: true), FormAmount(monthlyPlan), hasDate, targetOn, accountId)
    }

    private func fill() {
        guard let goal else { return }
        name = goal.name
        kind = goal.kind
        target = goal.target.plainText
        starting = goal.starting.minor == 0 ? "" : goal.starting.plainText
        monthlyPlan = goal.monthlyPlan.map(\.plainText) ?? ""
        hasDate = goal.targetOn != nil
        if let date = goal.targetOn?.date() { targetOn = date }
        accountId = goal.accountId
    }

    /// Un campo vacío es cero (o nada); si no se entiende, devuelve nil.
    private func amount(_ text: String) -> Money?? {
        let trimmed = text.trimmingCharacters(in: .whitespaces)
        if trimmed.isEmpty { return .some(nil) }
        return Money(entered: trimmed).map { .some($0) }
    }

    private func save() async {
        guard let targetMoney = Money(entered: target), targetMoney.minor > 0 else {
            error = kind == .savings ? String(localized: "Indica cuánto quieres juntar.") : String(localized: "Indica cuánto se debía.")
            return
        }
        guard let startingMoney = amount(starting), let plan = amount(monthlyPlan) else {
            error = String(localized: "Algún importe no es válido.")
            return
        }
        var item = goal ?? Goal(id: newGoalId, householdId: planning.household.id, name: name, target: targetMoney)
        item.name = name
        item.kind = kind
        item.target = targetMoney
        item.starting = startingMoney ?? .zero
        item.monthlyPlan = plan
        item.targetOn = hasDate ? CalendarDay(targetOn) : nil
        item.accountId = accountId
        if let issue = item.issue { error = issue.text; return }
        isWorking = true
        defer { isWorking = false }
        if await planning.save(item) {
            undo.forget()
            dismiss()
        } else {
            error = planning.error
        }
    }

    private func toggleArchive() async {
        guard let goal else { return }
        let text = goal.isArchived ? String(localized: "Meta recuperada") : String(localized: "Meta archivada")
        let saved = await undo.archive(goal, !goal.isArchived, text: text, save: planning.saved, read: { planning.goal(goal.id) })
        if saved != nil { dismiss() } else { error = planning.error }
    }

    private func delete() async {
        guard let goal else { return }
        if await planning.delete(goal) {
            undo.forget()
            dismiss()
        } else {
            error = planning.error
        }
    }
}

/// Apuntar una aportación (o un pago de la deuda). Con "Sacar dinero", resta.
struct ContributionFormView: View {
    let goal: Goal

    @Environment(PlanningModel.self) private var planning
    @Environment(UndoCenter.self) private var undo
    @Environment(MoneyFlight.self) private var flight
    @Environment(\.dismiss) private var dismiss
    @State private var amount = ""
    @State private var isWithdrawal = false
    @State private var madeOn = Date()
    @State private var note = ""
    /// Identificador de la aportación, uno por formulario: reintentarla con el mismo no la apunta dos veces.
    @State private var contributionId = UUID()
    @State private var error: String?
    @State private var isWorking = false
    @State private var isDone = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Importe, p. ej. 100", text: $amount)
                        .decimalInput()
                        .moneySpot(MoneyTrip.written)
                    if goal.kind == .savings {
                        Toggle("Sacar dinero de la meta", isOn: $isWithdrawal)
                    }
                    DatePicker("Fecha", selection: $madeOn, displayedComponents: .date)
                    TextField("Nota (opcional)", text: $note)
                }
                if let error {
                    Section { ErrorText(message: error) }
                }
            }
            .formStyle(.grouped)
            .sheetBackground()
            .navigationTitle(goal.kind == .savings ? "Aportación" : "Pago de la deuda")
            .formToolbar(isWorking: isWorking, isDone: isDone, cancel: { dismiss() }, save: { await save() })
        }
        .frame(minWidth: 340, minHeight: 300)
        .asksBeforeLeaving(FormAmount(amount), isWithdrawal, madeOn, note, saved: isDone)
    }

    private func save() async {
        guard let money = Money(entered: amount), money.minor > 0 else {
            error = String(localized: "El importe no es válido.")
            return
        }
        isWorking = true
        defer { isWorking = false }
        let signed = isWithdrawal ? -money : money
        // D5: la ficha sale de lo escrito, mientras la hoja se cierra, y llega a la meta.
        let saved = await flight.still {
            // Guardada, se cierra aunque no se encuentre después: entonces no hay «Deshacer».
            let item = GoalContribution(id: contributionId, householdId: goal.householdId, goalId: goal.id, amount: signed,
                                        madeOn: CalendarDay(madeOn), note: note)
            guard await planning.contribute(item, to: goal, undo: undo) else {
                return false
            }
            await flight.close(showing: $isDone, trip: .toGoal(signed, goal: goal.id), undo: undo, dismiss: { dismiss() })
            return true
        }
        if !saved { error = planning.error }
    }
}
