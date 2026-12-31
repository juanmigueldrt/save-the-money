import SwiftUI
import STMCore
import STMUI

/// Suscripciones, gastos esenciales e ingresos fijos del hogar, con los próximos cargos.
struct RecurringView: View {
    @Environment(PlanningModel.self) private var planning
    @Environment(FinanceModel.self) private var finance
    @State private var editing: RecurringSeries?
    @State private var adding = false
    @State private var search = ""

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s24) {
                if search.isEmpty {
                    totals.card()
                    upcomingCard.card()
                } else if found(planning.series).isEmpty {
                    EmptyHint(text: String(localized: "Ningún pago fijo se llama así.")).frame(maxWidth: .infinity, alignment: .leading)
                }
                ForEach(RecurringKind.allCases, id: \.self) { kind in
                    if search.isEmpty || !found(planning.series(of: kind)).isEmpty { kindCard(kind).card() }
                }
                let finished = found(planning.finishedSeries)
                if !finished.isEmpty {
                    VStack(alignment: .leading, spacing: Spacing.s16) {
                        WholeWordsText("Archivados y terminados")
                            .titleFont(.title2)
                            .foregroundStyle(Palette.label)
                        ForEach(finished) { item in
                            Button { editing = item } label: { RecurringRow(series: item) }
                                .buttonStyle(.plain)
                        }
                    }
                    .card()
                }
                ErrorText(message: planning.error)
            }
            .pageLayout()
        }
        .background(Palette.bgGrouped)
        .navigationTitle("Pagos fijos")
        #if os(iOS)
        .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Nombre del pago")
        #else
        .searchable(text: $search, prompt: "Nombre del pago")
        #endif
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button("Nuevo pago", systemImage: "plus") { adding = true }
            }
            ToolbarItem(placement: .primaryAction) {
                NavigationLink {
                    BillsReportView()
                } label: {
                    Label("PDF de pagos del mes", systemImage: "doc.richtext")
                }
            }
        }
        .refreshable { await planning.load() }
        .sheet(isPresented: $adding) { RecurringFormView(series: nil) }
        .sheet(item: $editing) { RecurringFormView(series: $0) }
    }

    private func found(_ series: [RecurringSeries]) -> [RecurringSeries] {
        search.isEmpty ? series : series.filter { $0.name.localizedStandardContains(search) }
    }

    private var totals: some View {
        VStack(alignment: .leading, spacing: Spacing.s16) {
            Eyebrow(String(localized: "Pagos fijos al mes"))
            let fixed = planning.monthlyTotal(of: .subscription) + planning.monthlyTotal(of: .essential)
            AmountText(fixed)
                .titleFont(.largeTitle)
                .foregroundStyle(Palette.label)
                .contentTransition(.numericText())
            Text("\(planning.yearlyFixedTotal.formatted()) en los próximos 12 meses")
                .font(Typography.subheadline)
                .foregroundStyle(Palette.labelSecondary)
            HStack(spacing: Spacing.s16) {
                ForEach(RecurringKind.allCases, id: \.self) { kind in
                    VStack(alignment: .leading, spacing: Spacing.s8) {
                        Text(kind.pluralTitle)
                            .font(Typography.footnote)
                            .foregroundStyle(Palette.labelSecondary)
                        AmountText(planning.monthlyTotal(of: kind))
                            .textStyle(.cuerpoFuerte)
                            .foregroundStyle(Palette.label)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var upcomingCard: some View {
        VStack(alignment: .leading, spacing: Spacing.s16) {
            WholeWordsText("Próximos 30 días")
                .titleFont(.title2)
                .foregroundStyle(Palette.label)
            if planning.upcoming.isEmpty {
                EmptyHint(text: planning.isLoading ? String(localized: "Cargando…") : String(localized: "No hay cargos en los próximos 30 días."))
            }
            ForEach(planning.upcoming.prefix(12)) { charge in
                HStack {
                    Label(charge.series.trimmedName, systemImage: finance.systemImage(charge.series))
                        .font(Typography.subheadlineEmphasis)
                        .foregroundStyle(Palette.label)
                    Spacer()
                    VStack(alignment: .trailing, spacing: Spacing.s8) {
                        AmountText(charge.signedAmount)
                            .textStyle(.cuerpoFuerte)
                            .foregroundStyle(Palette.label)
                        Text(charge.isIntro ? String(localized: "\(charge.due.shortText) · oferta") : charge.due.shortText)
                            .font(Typography.footnote)
                            .foregroundStyle(Palette.labelSecondary)
                    }
                }
                .accessibilityElement(children: .combine)
            }
        }
    }

    private func kindCard(_ kind: RecurringKind) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s16) {
            WholeWordsText(kind.pluralTitle)
                .titleFont(.title2)
                .foregroundStyle(Palette.label)
            let items = found(planning.series(of: kind))
            if items.isEmpty {
                EmptyHint(text: hint(for: kind))
            }
            ForEach(items) { item in
                Button { editing = item } label: { RecurringRow(series: item) }
                    .buttonStyle(.plain)
            }
        }
    }

    private func hint(for kind: RecurringKind) -> String {
        switch kind {
        case .subscription: String(localized: "Apunta tus suscripciones (música, vídeo, gimnasio...) para ver cuánto suman y recibir un aviso antes de cada cobro.")
        case .essential: String(localized: "Alquiler, luz, agua, internet o la compra del mes: lo que se paga sí o sí.")
        case .income: String(localized: "La nómina u otros ingresos que llegan cada mes.")
        }
    }
}

struct RecurringRow: View {
    let series: RecurringSeries
    @Environment(FinanceModel.self) private var finance

    var body: some View {
        HStack(spacing: Spacing.s16) {
            Image(systemName: finance.systemImage(series))
                .foregroundStyle(Palette.accentText)
                .frame(width: 28)
            VStack(alignment: .leading, spacing: Spacing.s8) {
                Text(series.trimmedName)
                    .font(Typography.headline)
                    .foregroundStyle(Palette.label)
                Text(detail)
                    .font(Typography.footnote)
                    .foregroundStyle(Palette.labelSecondary)
            }
            Spacer()
            VStack(alignment: .trailing, spacing: Spacing.s8) {
                AmountText(currentAmount)
                    .textStyle(.cuerpoFuerte)
                    .foregroundStyle(Palette.label)
                if currentAmount != series.amount {
                    Text("luego \(series.amount.formatted())")
                        .font(Typography.footnote)
                        .foregroundStyle(Palette.labelSecondary)
                }
            }
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }

    /// Lo que se paga en el próximo cargo: el precio de oferta mientras dure.
    private var currentAmount: Money {
        guard !series.isArchived, let next = series.nextDue(onOrAfter: CalendarDay()) else { return series.amount }
        return series.amount(on: next)
    }

    private var detail: String {
        var parts = [series.frequencyTitle]
        if !series.isArchived, let next = series.nextDue(onOrAfter: CalendarDay()) {
            parts.append(String(localized: "próximo: \(next.shortText)"))
            if series.isIntro(on: next), let end = series.introEndsOn {
                parts.append(String(localized: "oferta hasta \(end.shortText)"))
            }
        } else if !series.isArchived {
            parts.append(String(localized: "terminado"))
        }
        if series.remindDaysBefore != nil { parts.append(String(localized: "con aviso")) }
        return parts.joined(separator: " · ")
    }
}

/// Crear o editar un pago fijo.
struct RecurringFormView: View {
    let series: RecurringSeries?
    /// El tipo con el que sale uno nuevo.
    var initialKind = RecurringKind.subscription

    @Environment(PlanningModel.self) private var planning
    @Environment(FinanceModel.self) private var finance
    @Environment(UndoCenter.self) private var undo
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var kind: RecurringKind = .subscription
    @State private var amount = ""
    /// Nil: una sola vez.
    @State private var recurrence: Recurrence? = .monthly
    @State private var startsOn = Date()
    @State private var hasEnd = false
    @State private var endsOn = Date()
    @State private var accountId: UUID?
    @State private var categoryId: UUID?
    @State private var hasIntro = false
    @State private var introAmount = ""
    @State private var introCharges = 3
    @State private var reminds = true
    @State private var remindDays = 1
    @State private var createsPending = true
    @State private var icon: String?
    /// Lo ya guardado, si solo ha faltado el icono: al volver a guardar se sigue desde ahí.
    @State private var stored: RecurringSeries?
    /// Identificador del pago fijo nuevo, uno por formulario: reintentar el alta con el mismo no crea otro.
    @State private var newSeriesId = UUID()
    @State private var error: String?
    @State private var isWorking = false
    @State private var confirmingDelete = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Nombre, p. ej. Plataforma de música", text: $name)
                    Picker("Tipo", selection: $kind) {
                        ForEach(RecurringKind.allCases, id: \.self) { Label($0.title, systemImage: $0.systemImage).tag($0) }
                    }
                    TextField("Importe, p. ej. 9,99", text: $amount)
                        .decimalInput()
                    Picker("Frecuencia", selection: $recurrence) {
                        // Una suscripción siempre se repite.
                        if kind != .subscription { Text("Una vez").tag(Recurrence?.none) }
                        ForEach(recurrenceOptions, id: \.self) { Text($0.title).tag(Optional($0)) }
                    }
                    DatePicker(isOnce ? "Fecha" : series == nil ? "Primer cargo" : "Desde", selection: $startsOn, displayedComponents: .date)
                    if !isOnce {
                        Toggle("Tiene fecha de fin", isOn: $hasEnd)
                        if hasEnd {
                            DatePicker("Último cargo", selection: $endsOn, in: startsOn..., displayedComponents: .date)
                        }
                    }
                }
                if kind != .income, !isOnce {
                    Section {
                        Toggle("Precio de oferta al principio", isOn: $hasIntro)
                        if hasIntro {
                            TextField("Precio de oferta, p. ej. 6,99", text: $introAmount)
                                .decimalInput()
                            Stepper(introText, value: $introCharges, in: 1...36)
                        }
                    } footer: {
                        Text(hasIntro
                             ? "Los primeros cargos desde el primer cargo van con el precio de oferta; después, el importe de arriba."
                             : "Por ejemplo, 3 meses a 6,99 y luego 11,99.")
                    }
                }
                Section {
                    Picker("Cuenta", selection: $accountId) {
                        Text("Sin cuenta").tag(UUID?.none)
                        ForEach(finance.activeAccounts) { Text($0.name).tag(Optional($0.id)) }
                    }
                    Picker("Categoría", selection: $categoryId) {
                        Text("Sin categoría").tag(UUID?.none)
                        ForEach(finance.categories(for: kind == .income ? .income : .expense)) {
                            Text($0.name).tag(Optional($0.id))
                        }
                    }
                    // Uno que esta versión no conoce se ve como «Automático», pero no se pierde si no se toca.
                    Picker("Icono", selection: Binding { icon.flatMap(PaymentSymbol.init(rawValue:)) } set: { icon = $0?.rawValue }) {
                        Label("Automático", systemImage: finance.category(categoryId)?.icon ?? kind.systemImage).tag(PaymentSymbol?.none)
                        ForEach(PaymentSymbol.allCases) { Label($0.title, systemImage: $0.rawValue).tag(Optional($0)) }
                    }
                } footer: {
                    Text("Solo lo ves tú.")
                }
                Section {
                    Toggle("Avisarme antes del cargo", isOn: $reminds)
                    if reminds {
                        Stepper(RecurringSeries.reminderText(remindDays), value: $remindDays, in: 0...14)
                    }
                } footer: {
                    Text("El aviso lo lanza este dispositivo a las 9:00. Puedes apagar todos los avisos en Ajustes.")
                }
                Section {
                    Toggle("Apuntarlo como pendiente al llegar el día", isOn: $createsPending)
                } footer: {
                    Text("El día del cargo aparece en Movimientos para confirmarlo con el importe real. Hasta entonces no cuenta en saldos ni presupuesto. Si llega antes por CSV y está claro que es este pago, se empareja solo.")
                }
                if let series {
                    Section {
                        Button(series.isArchived ? "Reactivar" : "Archivar (ya no se paga)") { Task { await toggleArchive() } }
                        Button("Borrar", role: .destructive) { confirmingDelete = true }
                    }
                }
                if let error {
                    Section { ErrorText(message: error) }
                }
            }
            .formStyle(.grouped)
            .sheetBackground()
            .navigationTitle(series == nil ? "Nuevo pago" : "Editar pago fijo")
            .formToolbar(isWorking: isWorking, cancel: { dismiss() }, save: { await save() })
            .confirmationDialog("¿Qué quieres hacer con este pago fijo?", isPresented: $confirmingDelete, titleVisibility: .visible) {
                Button("Dejar de pagarlo desde hoy") { Task { await endToday() } }
                Button("Borrarlo con sus pendientes", role: .destructive) { Task { await delete() } }
            } message: {
                Text("Si dejas de pagarlo, se guarda con fecha de fin y no habrá más cargos ni avisos. Si lo borras, desaparece con sus cargos pendientes. Los movimientos ya apuntados no se tocan en ningún caso.")
            }
        }
        .frame(minWidth: 360, minHeight: 480)
        .onAppear(perform: fill)
        .onChange(of: kind) { _, newKind in
            if newKind == .subscription, isOnce { recurrence = .monthly }
            // Una categoría de gasto no vale para un ingreso, y al revés.
            let wanted: CategoryKind = newKind == .income ? .income : .expense
            if let categoryId, finance.category(categoryId)?.kind != wanted { self.categoryId = nil }
        }
        .asksBeforeLeaving(name, kind, FormAmount(amount), recurrence, startsOn, hasEnd, endsOn, accountId, categoryId, hasIntro, FormAmount(introAmount),
                           introCharges, reminds, remindDays, createsPending, icon)
    }

    private var isOnce: Bool { recurrence == nil }

    private var recurrenceOptions: [Recurrence] {
        guard let recurrence, !Recurrence.common.contains(recurrence) else { return Recurrence.common }
        return Recurrence.common + [recurrence]
    }

    private var introText: String {
        String(localized: "Durante \(introCharges) cargos")
    }

    private func fill() {
        guard let series else {
            kind = initialKind
            return
        }
        name = series.name
        kind = series.kind
        amount = series.amount.plainText
        recurrence = series.isOneOff && series.kind != .subscription ? nil : series.recurrence
        startsOn = series.startsOn.date()
        hasEnd = series.endsOn != nil && !isOnce
        endsOn = series.endsOn?.date() ?? Date()
        accountId = series.accountId
        reminds = series.remindDaysBefore != nil
        remindDays = series.remindDaysBefore ?? 1
        categoryId = series.categoryId
        hasIntro = series.hasIntro
        introAmount = series.introAmount?.plainText ?? ""
        introCharges = series.introCharges ?? 3
        createsPending = series.createsPending
        icon = series.icon
    }

    private func build() -> RecurringSeries? {
        guard let money = Money(entered: amount), money.minor > 0 else {
            error = String(localized: "El importe no es válido.")
            return nil
        }
        var item = stored ?? series ?? RecurringSeries(id: newSeriesId, householdId: planning.household.id, name: name, amount: money,
                                              startsOn: CalendarDay(startsOn))
        item.name = name
        item.kind = kind
        item.amount = money
        item.recurrence = recurrence ?? .monthly
        item.startsOn = CalendarDay(startsOn)
        item.endsOn = isOnce ? item.startsOn : hasEnd ? CalendarDay(endsOn) : nil
        // Con fecha pasada también se pide confirmarlo: si no, no habría forma de marcarlo.
        if isOnce { item.pendingFrom = min(item.pendingFrom ?? item.startsOn, item.startsOn) }
        item.accountId = accountId
        item.categoryId = categoryId
        item.remindDaysBefore = reminds ? remindDays : nil
        item.createsPending = createsPending
        item.icon = icon
        if hasIntro, kind != .income, !isOnce {
            guard let intro = Money(entered: introAmount), intro.minor > 0 else {
                error = String(localized: "El precio de oferta no es válido.")
                return nil
            }
            item.introAmount = intro
            item.introCharges = introCharges
        } else {
            item.introAmount = nil
            item.introCharges = nil
        }
        return item
    }

    private func save() async {
        guard let item = build() else { return }
        if let issue = item.issue { error = issue.text; return }
        isWorking = true
        defer { isWorking = false }
        let isSaved = await planning.save(item)
        if isSaved { undo.forget() }
        error = planning.error
        if isSaved, error == nil { return dismiss() }
        // Guardado sin su icono: el formulario sigue abierto para decirlo.
        if isSaved { stored = planning.series.first { $0.id == item.id } }
    }

    private func toggleArchive() async {
        guard let series else { return }
        let text = series.isArchived ? String(localized: "Pago fijo recuperado") : String(localized: "Pago fijo archivado")
        let saved = await undo.archive(series, !series.isArchived, text: text, save: planning.saved,
                                       read: { planning.series.first { $0.id == series.id } })
        if saved != nil { dismiss() } else { error = planning.error }
    }

    private func endToday() async {
        guard var item = series else { return }
        let today = planning.day
        item.endsOn = max(item.startsOn, today)
        if await planning.save(item) {
            undo.forget()
            dismiss()
        } else {
            error = planning.error
        }
    }

    private func delete() async {
        guard let series else { return }
        if await planning.delete(series) {
            undo.forget()
            dismiss()
        } else {
            error = planning.error
        }
    }
}

extension RecurringSeries {
    /// «El mismo día», «2 días antes».
    static func reminderText(_ days: Int) -> String {
        days == 0 ? String(localized: "El mismo día") : String(localized: "\(days) días antes")
    }
}
