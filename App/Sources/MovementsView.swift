import SwiftUI
import Charts
import STMCore
import STMUI

/// Lista de movimientos agrupada por día (con lo que suma cada día), búsqueda por concepto o importe
/// y filtros de cuenta, tipo, categoría y fechas. Sin cuenta: todos los del hogar.
struct MovementsView: View {
    var account: Account?

    @Environment(UndoCenter.self) private var undo
    @Environment(FinanceModel.self) private var finance
    @Environment(PlanningModel.self) private var planning
    @State private var filter = MovementFilter()
    @State private var customFrom = CalendarDay.gregorian.date(byAdding: .month, value: -1, to: Date()) ?? Date()
    @State private var customThrough = Date()
    @State private var editing: Movement?
    /// Pata de transferencia que se va a borrar: antes se avisa de que se borran las dos.
    @State private var deletingTransfer: Movement?
    @State private var adding = false
    @State private var transferring = false
    /// Modo «Seleccionar»: tocar marca en vez de abrir, y abajo salen las acciones para todos.
    @State private var selecting = false
    @State private var selection = Set<UUID>()
    /// La primera que se apunta en una lista vacía, para su luz (A26).
    @State private var firstRow: UUID?
    @State private var wasEmpty = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var bulkEditing = false
    @State private var confirmingBulkDelete = false

    private var selectedMovements: [Movement] { filtered.filter { selection.contains($0.id) } }

    /// Las filas cargadas de esta lista (ORC-85). Si el modelo tiene abierta otra (la de otra cuenta), ninguna.
    private var source: [Movement] { isThisList ? finance.list.rows : [] }

    private var isThisList: Bool { finance.list.accountId == account?.id }

    /// La búsqueda la hace el servidor; lo demás se filtra aquí, sobre lo cargado.
    private var effectiveFilter: MovementFilter {
        var current = filter
        current.search = ""
        if let account { current.accountId = account.id }
        if current.dates == .custom {
            current.customFrom = CalendarDay(customFrom)
            current.customThrough = CalendarDay(customThrough)
        }
        return current
    }

    private var filtered: [Movement] {
        effectiveFilter.apply(to: source, categories: finance.categories, monthStartDay: finance.household.monthStartDay)
    }

    private var isFiltering: Bool {
        filter.activeCount > 0 || !filter.search.trimmingCharacters(in: .whitespaces).isEmpty
    }

    var body: some View {
        let days = MovementDay.group(filtered, categories: finance.categories)
        List {
            // Buscando, filtrando o eligiendo varios, estorban.
            if account == nil, !isFiltering, !selecting {
                if !planning.pending.isEmpty { Section { PendingChargesCard() } }
                Section { WeeklySummaryCard() }
            }
            if filter.dates == .custom {
                Section {
                    DatePicker("Desde", selection: $customFrom, displayedComponents: .date)
                    DatePicker("Hasta", selection: $customThrough, displayedComponents: .date)
                }
                .environment(\.locale, AppRegion.locale)
            }
            if source.isEmpty {
                if finance.listError == nil {
                    // A24 y A26: «Cargando…» no sale los primeros 300 ms; el mensaje se apaga al llegar la lista.
                    if finance.isLoading || finance.isLoadingList || !isThisList {
                        EmptyHint(text: String(localized: "Cargando…")).appearsAfterQuiet()
                    } else {
                        EmptyHint(text: emptyText).transition(.opacity.animation(Motion.tinta(Motion.toque, reduceMotion: reduceMotion)))
                            .onAppear { wasEmpty = !isFiltering }
                    }
                }
            } else if isFiltering {
                Section {
                    filterSummary
                }
            }
            ForEach(days) { day in
                Section {
                    ForEach(day.movements) { movement in
                        Button {
                            if selecting { toggleSelection(movement) } else { editing = movement }
                        } label: {
                            HStack(spacing: Spacing.s12) {
                                if selecting {
                                    Image(systemName: selection.contains(movement.id) ? "checkmark.circle.fill" : "circle")
                                        .font(Typography.headline)
                                        .foregroundStyle(selection.contains(movement.id) ? Palette.accent : Palette.labelSecondary)
                                        .accessibilityHidden(true)
                                }
                                MovementRow(movement: movement, showsAccount: account == nil, showsDate: false)
                                    .limeGlow(firstRow == movement.id ? firstRow : nil)
                            }
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(selecting && selection.contains(movement.id) ? .isSelected : [])
                        .swipeActions(edge: .leading) {
                            Button(movement.isReviewed ? "Sin revisar" : "Revisado",
                                   systemImage: movement.isReviewed ? "circle" : "checkmark.circle") {
                                Task { await update(MovementBulkEdit(reviewed: !movement.isReviewed).changes(for: [movement])) }
                            }
                            .tint(Palette.positive)
                        }
                        .swipeActions {
                            Button("Borrar", systemImage: "trash", role: .destructive) {
                                Task { await delete(movement) }
                            }
                            // Duplicar una pata apuntaría solo un lado de la transferencia.
                            if movement.transferId == nil {
                                Button("Duplicar", systemImage: "plus.square.on.square") {
                                    Task { await duplicate(movement) }
                                }
                            }
                        }
                        .contextMenu {
                            Button("Editar", systemImage: "pencil") { editing = movement }
                            Button(movement.isReviewed ? "Marcar sin revisar" : "Marcar revisado",
                                   systemImage: movement.isReviewed ? "circle" : "checkmark.circle") {
                                Task { await update(MovementBulkEdit(reviewed: !movement.isReviewed).changes(for: [movement])) }
                            }
                            Button(movement.excluded ? "Volver a contar en el presupuesto" : "Excluir del presupuesto",
                                   systemImage: movement.excluded ? "eye" : "eye.slash") {
                                Task { await update(MovementBulkEdit(excluded: !movement.excluded).changes(for: [movement])) }
                            }
                            // Duplicar una pata apuntaría solo un lado de la transferencia.
                            if movement.transferId == nil {
                                Button("Duplicar", systemImage: "plus.square.on.square") {
                                    Task { await duplicate(movement) }
                                }
                            }
                            Divider()
                            Button("Borrar", systemImage: "trash", role: .destructive) {
                                Task { await delete(movement) }
                            }
                        }
                    }
                } header: {
                    HStack {
                        Text(day.day.dayHeader)
                        Spacer()
                        if day.total.minor != 0 {
                            AmountText(day.total, signed: true)
                                .monospacedDigit()
                        }
                    }
                    .accessibilityElement(children: .combine)
                }
            }
            if isThisList { listFooter }
        }
        // A26: el mensaje y la lista se funden; la primera fila lleva su luz.
        .animation(Motion.tinta(Motion.normal, reduceMotion: reduceMotion), value: source.isEmpty)
        .onChange(of: source.isEmpty) { _, isEmpty in
            guard !isEmpty else { return }
            // Solo la primera que se apunta con el mensaje a la vista, no lo que llega al cargar.
            if wasEmpty, isThisList { firstRow = source.first?.id }
            wasEmpty = false
        }
        .searchable(text: $filter.search, prompt: "Buscar concepto, beneficiario, #etiqueta o importe")
        .brandBackground()
        .navigationTitle(account?.name ?? String(localized: "Movimientos"))
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button("Nuevo movimiento", systemImage: "plus") { adding = true }
                    .disabled(finance.activeAccounts.isEmpty)
            }
            ToolbarItem(placement: .secondaryAction) {
                Button("Transferencia", systemImage: "arrow.left.arrow.right") { transferring = true }
                    .disabled(finance.activeAccounts.count < 2)
            }
            ToolbarItem(placement: .secondaryAction) { filterMenu }
            ToolbarItem(placement: .secondaryAction) {
                Button(selecting ? "Terminar selección" : "Seleccionar",
                       systemImage: selecting ? "checkmark.circle.badge.xmark" : "checkmark.circle") {
                    selecting.toggle()
                    selection = []
                }
                .disabled(source.isEmpty)
            }
        }
        .safeAreaInset(edge: .bottom) { selecting ? AnyView(selectionBar) : AnyView(undoBar) }
        .sheet(isPresented: $bulkEditing) {
            BulkEditView(movements: selectedMovements) { selection = []; selecting = false }
        }
        .confirmationDialog("¿Borrar \(selection.count) movimientos?",
                            isPresented: $confirmingBulkDelete, titleVisibility: .visible) {
            Button("Borrar", role: .destructive) {
                Task {
                    if await planning.delete(selectedMovements, finance: finance) {
                        undo.forget()
                        selection = []
                        selecting = false
                    }
                }
            }
        } message: {
            Text(deleteWarning(selectedMovements, before: selectedMovements.contains { $0.transferId != nil }
                 ? String(localized: "Las transferencias se borran con sus dos movimientos, el de cada cuenta.") : nil))
        }
        .confirmationDialog("¿Borrar la transferencia?",
                            isPresented: Binding(get: { deletingTransfer != nil }, set: { if !$0 { deletingTransfer = nil } }),
                            titleVisibility: .visible, presenting: deletingTransfer) { movement in
            Button("Borrar los dos movimientos", role: .destructive) {
                Task { if await planning.delete(movement, finance: finance) { undo.forget() } }
            }
        } message: { movement in
            Text(deleteWarning([movement], before: TransferDraft.deletesBoth))
        }
        .task(id: ListKey(accountId: account?.id, search: filter.search)) {
            // Al escribir, espera a que se pare un momento antes de preguntar al servidor.
            if finance.list.search != filter.search { try? await Task.sleep(for: .milliseconds(300)) }
            guard !Task.isCancelled else { return }
            await finance.showList(accountId: account?.id, search: filter.search)
        }
        .refreshable { await finance.load() }
        .sheet(item: $editing) { MovementFormView(movement: $0, accountId: nil) }
        .sheet(isPresented: $adding) { MovementFormView(movement: nil, accountId: account?.id) }
        .sheet(isPresented: $transferring) { TransferFormView(fromId: account?.id) }
    }

    /// "12 movimientos · −340,20 € gastos · +1.200,00 € ingresos" de lo filtrado.
    private var filterSummary: some View {
        let report = filtered
        let transfers = Set(finance.categories(for: .transfer).map(\.id))
        let counted = report.filter { !($0.categoryId.map(transfers.contains) ?? false) }
        let spent = Money(minor: counted.filter(\.amount.isNegative).reduce(0) { $0 + $1.amount.minor })
        let earned = Money(minor: counted.filter { !$0.amount.isNegative }.reduce(0) { $0 + $1.amount.minor })
        return VStack(alignment: .leading, spacing: Spacing.s4) {
            Text(report.count == 1 ? "1 movimiento" : "\(report.count) movimientos")
                .font(Typography.subheadlineEmphasis)
                .foregroundStyle(Palette.label)
            let totals = Group {
                AmountText(.text(String(localized: "Gastos ")) + spent.signedWritten())
                AmountText(.text(String(localized: "Ingresos ")) + earned.signedWritten())
            }
            // Uno al lado del otro si caben; si no, uno debajo del otro.
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Spacing.s16) { totals }
                VStack(alignment: .leading, spacing: Spacing.s4) { totals }
            }
            .textStyle(.detalle)
            .foregroundStyle(Palette.labelSecondary)
            Button("Quitar filtros") {
                filter = MovementFilter()
            }
            .font(Typography.footnote)
        }
        .accessibilityElement(children: .contain)
    }

    private var filterMenu: some View {
        Menu {
            if account == nil {
                Picker("Cuenta", selection: $filter.accountId) {
                    Text("Todas las cuentas").tag(UUID?.none)
                    ForEach(finance.accounts) { Text($0.name).tag(Optional($0.id)) }
                }
            }
            Picker("Tipo", selection: $filter.kind) {
                ForEach(MovementKindFilter.allCases) { Text($0.title).tag($0) }
            }
            Picker("Categoría", selection: $filter.categoryId) {
                Text("Todas las categorías").tag(UUID?.none)
                ForEach(finance.categories) { Text($0.name).tag(Optional($0.id)) }
            }
            Picker("Fechas", selection: $filter.dates) {
                ForEach(MovementDateFilter.allCases) { Text($0.title).tag($0) }
            }
            Picker("Estado", selection: $filter.status) {
                ForEach(MovementStatusFilter.allCases) { Text($0.title).tag($0) }
            }
            let tags = MovementTags.all(in: source)
            if !tags.isEmpty || filter.tag != nil {
                Picker("Etiqueta", selection: $filter.tag) {
                    Text("Todas las etiquetas").tag(String?.none)
                    ForEach(tags, id: \.self) { Text("#" + $0).tag(Optional($0)) }
                }
            }
            if filter.activeCount > 0 {
                Divider()
                Button("Quitar filtros", systemImage: "xmark.circle") {
                    let search = filter.search
                    filter = MovementFilter(search: search)
                }
            }
        } label: {
            Label(filter.activeCount == 0 ? "Filtrar" : "Filtros (\(filter.activeCount))",
                  systemImage: filter.activeCount == 0 ? "line.3.horizontal.decrease.circle" : "line.3.horizontal.decrease.circle.fill")
        }
    }

    /// «Movimiento eliminado · Deshacer», como el aviso de Android.
    @ViewBuilder
    private var undoBar: some View {
        // Mientras se ve el error de otro guardado, este espera: nunca hay dos avisos. Al volver, tiene otra vez su tiempo.
        if finance.lastDeleted != nil, !undo.showsSaveError {
            HStack {
                Text(deletedText)
                    .font(Typography.subheadline)
                Spacer()
                Button("Deshacer") { Task { await planning.undoDelete(finance: finance, undo: undo) } }
                    .font(Typography.subheadlineEmphasis)
                Button("Cerrar", systemImage: "xmark") { finance.lastDeleted = nil }
                    .labelStyle(.iconOnly)
                    .foregroundStyle(Palette.sobreContraste2)
            }
            .foregroundStyle(Palette.sobreContraste)
            .tint(Palette.sobreContraste)
            .padding(Spacing.s16)
            // Los avisos no son cristal: negros y macizos (CRISTAL.md).
            .background(Palette.contraste, in: RoundedRectangle(cornerRadius: Radius.card))
            .padding(Spacing.s16)
            .transition(.move(edge: .bottom).combined(with: .opacity))
            .task(id: finance.lastDeleted?.id) {
                try? await Task.sleep(for: .seconds(6))
                if !Task.isCancelled { finance.lastDeleted = nil }
            }
        }
    }

    /// Si pagaba algo, el aviso dice que vuelve a «por pagar» o que ya tiene otro pago (ORC-490).
    private var deletedText: String {
        guard let deleted = planning.lastDeletedPaid, deleted.movement == finance.lastDeleted?.id,
              let text = planning.deletedText(deleted) else { return String(localized: "Movimiento eliminado") }
        return text
    }

    /// La pregunta de borrar: `before`, qué pagos vuelven a «Por pagar» y que no se puede deshacer (ORC-490).
    private func deleteWarning(_ movements: [Movement], before: String?) -> String {
        DeleteWarning.text(before: before, returning: planning.returning(movements, loaded: finance.recent + finance.list.rows))
    }

    private func toggleSelection(_ movement: Movement) {
        if selection.contains(movement.id) { selection.remove(movement.id) } else { selection.insert(movement.id) }
    }

    /// Abajo, en modo «Seleccionar»: cuántos hay y qué hacer con todos.
    private var selectionBar: some View {
        let chosen = selectedMovements
        return VStack(spacing: Spacing.s8) {
            // En una fila si caben enteros; si no, el botón debajo.
            ViewThatFits(in: .horizontal) {
                HStack { selectionCount(chosen); Spacer(); selectAll(chosen) }
                VStack(alignment: .leading, spacing: Spacing.s8) { selectionCount(chosen); selectAll(chosen) }
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            SelectionActions(review: { Task { await update(MovementBulkEdit(reviewed: true).changes(for: chosen)) } },
                             edit: { bulkEditing = true }, delete: { confirmingBulkDelete = true })
                .font(Typography.subheadline)
                .disabled(chosen.isEmpty)
        }
        .padding(Spacing.s16)
        #if os(macOS)
        // En Mac sigue negra y maciza (CRISTAL.md).
        .foregroundStyle(Palette.sobreContraste)
        .tint(Palette.sobreContraste)
        .background(Palette.contraste, in: RoundedRectangle(cornerRadius: Radius.card))
        #else
        // En iPhone, como la barra de abajo: Liquid Glass con tinte `liquido`.
        .cristal(Palette.liquido, solid: Palette.superficie, in: RoundedRectangle(cornerRadius: Radius.card), shadow: true)
        #endif
        .padding(Spacing.s16)
    }

    private func selectionCount(_ chosen: [Movement]) -> some View {
        WholeWordsText("\(chosen.count) seleccionados")
            .font(Typography.subheadlineEmphasis)
            #if os(iOS)
            .foregroundStyle(Palette.label)
            #endif
    }

    private func selectAll(_ chosen: [Movement]) -> some View {
        Button(chosen.count == filtered.count && !filtered.isEmpty ? "Ninguno" : "Todos") {
            selection = chosen.count == filtered.count ? [] : Set(filtered.map(\.id))
        }
        .font(Typography.subheadline)
    }

    private struct ListKey: Hashable {
        var accountId: UUID?
        var search: String
    }

    private var emptyText: String {
        filter.search.trimmingCharacters(in: .whitespaces).isEmpty
            ? String(localized: "No hay movimientos. Apunta uno con + o importa un CSV desde Ajustes.")
            : String(localized: "Nada coincide con la búsqueda.")
    }

    /// Al final de la lista: la página siguiente se pide al llegar aquí (y con el botón, si no se ha pedido sola).
    /// Si falla, el aviso y «Reintentar»: nunca parece que la lista se ha acabado.
    @ViewBuilder
    private var listFooter: some View {
        if let listError = finance.listError {
            Section {
                ErrorText(message: listError)
                Button(finance.isLoadingList ? "Cargando…" : "Reintentar") { Task { await finance.retryList() } }
                    .disabled(finance.isLoadingList)
            }
        } else if finance.list.hasMore {
            Button(finance.isLoadingList ? "Cargando…" : "Cargar más movimientos") {
                Task { await finance.loadMoreList() }
            }
            .disabled(finance.isLoadingList)
            .onAppear { Task { await finance.loadMoreList() } }
        }
    }

    private func delete(_ movement: Movement) async {
        if movement.transferId != nil {
            deletingTransfer = movement
        } else if await planning.delete(movement, finance: finance) {
            // Su aviso es el de «Movimiento eliminado»: el de antes ya no es de lo último.
            undo.forget()
        }
    }

    /// Un cambio no se deshace: el aviso de antes ya no es de lo último (regla 7).
    private func update(_ changed: [Movement]) async {
        if await finance.update(changed) { undo.forget() }
    }

    /// Copia el movimiento tal cual (sin la huella del CSV, para que no cuente como importado), como en Android.
    private func duplicate(_ movement: Movement) async {
        let draft = MovementDraft(accountId: movement.accountId, categoryId: movement.categoryId,
                                  bookedOn: movement.bookedOn, amount: movement.amount,
                                  description: movement.description, notes: movement.notes,
                                  excluded: movement.excluded, payee: movement.payee, tags: movement.tags)
        // Duplicar se deshace como un gasto o un ingreso (docs/decisiones/deshacer.md).
        guard let created = await finance.addMovement(draft) else { return }
        undo.offer(created.amount.isNegative ? String(localized: "Gasto apuntado") : String(localized: "Ingreso apuntado")) { [finance] in
            try await finance.removeSaved([created])
        }
    }
}

/// «Revisado», «Editar» y «Borrar» de la barra de selección: con su nombre si caben enteros en una fila; si no (letra de
/// accesibilidad), sólo el icono, que VoiceOver lee con el nombre. Ninguno se parte dentro de una palabra (ORC-530).
struct SelectionActions: View {
    let review: () -> Void
    let edit: () -> Void
    let delete: () -> Void

    var body: some View {
        ViewThatFits(in: .horizontal) {
            row.labelStyle(.titleAndIcon)
            row.labelStyle(.iconOnly)
        }
    }

    private var row: some View {
        HStack(spacing: Spacing.s16) {
            Button("Revisado", systemImage: "checkmark.circle", action: review)
            Button("Editar", systemImage: "slider.horizontal.3", action: edit)
            Spacer(minLength: 0)
            // Sin rojo: sobre `liquido` (y en Mac sobre `contraste`) no llega al contraste. `texto` con su icono en iPhone y
            // `sobreContraste` en Mac, como el resto; la confirmación de después ya avisa, como en Android.
            Button("Borrar", systemImage: "trash", action: delete)
                #if os(iOS)
                .foregroundStyle(Palette.texto)
                #endif
        }
    }
}
