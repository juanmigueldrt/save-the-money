import SwiftUI
import STMCore
import STMUI

/// La pantalla de inicio: el panel de tarjetas de cada persona, para verlo y para editarlo.
struct PanelView: View {
    /// En Mac, una tarjeta abre su sección de la barra lateral.
    let show: (AppSection) -> Void
    let reload: () async -> Void

    /// Lo que hay abierto encima del panel.
    enum Sheet: Identifiable, Hashable {
        case panels, add, new
        case widget(UUID)
        case destination(UUID)
        case rename(UUID)

        var id: Self { self }
    }

    @Environment(DashboardModel.self) private var dashboards
    @Environment(BudgetModel.self) private var budgets
    @Environment(TrackingModel.self) private var tracking
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var sheet: Sheet?
    /// En iPhone, la sección que se abre encima: «Atrás» vuelve al panel, donde estaba.
    @State private var opened: AppSection?
    @State private var isDragging = false
    @State private var isWorking = false
    @State private var addingMovement = false
    /// La tarjeta que se acaba de añadir, para bajar a verla.
    @State private var added: UUID?
    @FocusState private var focused: UUID?

    var body: some View {
        content
            .navigationDestination(item: $opened) { section in
                switch section {
                case .payments: PaymentsView()
                case .loans: LoansView()
                case .compare: CompareView()
                case .budget: BudgetView()
                case .creditCards: CreditCardsView()
                default: NetWorthView()
                }
            }
            .sheet(item: $sheet) { sheetContent($0) }
            .sheet(isPresented: $addingMovement) { MovementFormView(movement: nil, accountId: nil) }
            .overlay(alignment: .bottom) {
                if let notice = dashboards.notice { Snackbar(text: notice) { dashboards.notice = nil } }
            }
            // Presupuesto comparte su modelo: si se quedó en otro periodo, aquí hace falta el de hoy.
            .task { if !budgets.isCurrentPeriod { await budgets.showCurrent() } }
            // Salir del panel sin pulsar «Listo» guarda igual.
            .onDisappear { if dashboards.isEditing { Task { await dashboards.finishEditing() } } }
    }

    // MARK: Marco de cada plataforma

    #if os(macOS)
    private var content: some View {
        HStack(spacing: 0) {
            scroll
            if dashboards.isEditing { WidgetLibrary(added: Set(visible.compactMap(\.known)), add: add) }
        }
        .toolbar { PanelToolbar(sheet: $sheet, addingMovement: $addingMovement) }
        .panelWindowTitle(dashboards.current.name)
    }
    #else
    private var content: some View {
        scroll
            .refreshable { await reload() }
            .safeAreaInset(edge: .top, spacing: 0) {
                PanelHeader(sheet: $sheet, addingMovement: $addingMovement).background(Palette.fondo)
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                if dashboards.isEditing { PanelEditBar { sheet = .add }.background(Palette.fondo) }
            }
            // Solo sale en el botón «Atrás» de lo que se abre.
            .navigationTitle(dashboards.current.name)
            .toolbar(.hidden, for: .navigationBar)
            .toolbar(dashboards.isEditing ? .hidden : .automatic, for: .tabBar)
    }
    #endif

    private var scroll: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: Spacing.s12) {
                    if dashboards.isEditing {
                        hint
                    } else {
                        PanelNotices(isWorking: isWorking, reload: retry) { work { await dashboards.retry() } }
                    }
                    if visible.isEmpty, !dashboards.isEditing {
                        EmptyPanel(add: startAdding, useTemplate: fillFromTemplate)
                    } else {
                        grid
                    }
                }
                .pageLayout()
            }
            .background(Palette.fondo)
            .onChange(of: added) { _, id in
                guard let id else { return }
                withAnimation(reduceMotion ? nil : .default) { proxy.scrollTo(id, anchor: .bottom) }
            }
        }
    }

    private var hint: some View {
        Label {
            // Los dos ocupan lo mismo: si no, la rejilla saltaría al empezar a arrastrar.
            ZStack(alignment: .topLeading) {
                Text(Self.dragHint).opacity(isDragging ? 0 : 1).accessibilityHidden(isDragging)
                Text("Suelta la tarjeta en el hueco.").opacity(isDragging ? 1 : 0).accessibilityHidden(!isDragging)
            }
        } icon: {
            Image(systemName: "info.circle")
        }
        .textStyle(.detalle)
        .foregroundStyle(Palette.texto2)
    }

    #if os(macOS)
    private static let dragHint = String(localized: "Arrastra una tarjeta para moverla. También puedes con «···».")
    #else
    private static let dragHint = String(localized: "Mantén pulsada una tarjeta para moverla. También puedes con «···».")
    #endif

    // MARK: Tarjetas

    private var visible: [DashboardWidget] { dashboards.current.visible }

    private var grid: some View {
        let widgets = visible, tones = CardTone.tones(widgets)
        let move: ((UUID, Int) -> Void)? = dashboards.isEditing ? { dashboards.move($0, to: $1) } : nil
        return PanelGrid(widgets: widgets, onMove: move, isDragging: $isDragging) { widget, isFree, isLifted in
            if let kind = widget.known {
                card(widget, kind, tone: tones[widget.id] ?? .normal, isFree: isFree, isLifted: isLifted)
            }
        }
        #if os(macOS)
        .modifier(LibraryDrop(isEnabled: dashboards.isEditing, widgets: widgets, add: add))
        #endif
    }

    private func card(_ widget: DashboardWidget, _ kind: WidgetKind, tone: CardTone, isFree: Bool, isLifted: Bool) -> some View {
        let isEditing = dashboards.isEditing, panel = dashboards.current
        let actions = WidgetActions(widget: widget, title: kind.title, index: visible.firstIndex(of: widget) ?? 0, count: visible.count,
                                    others: dashboards.all.filter { $0.id != panel.id }, apply: apply)
        let openOptions = { sheet = .widget(widget.id) }
        let controls = CardControls(actions: actions, tone: tone, openSheet: openOptions)
        let context = CardContext(size: widget.size, tone: tone, isFree: isFree, isEditing: isEditing, isLifted: isLifted,
                                  open: { open(kind, widget.size) }, controls: AnyView(controls))
        return PanelCard(kind: kind, context: context, isLoadingPanels: dashboards.status == .loading, retry: retry)
            .modifier(WidgetAccess(actions: actions, isEditing: isEditing, isLifted: isLifted, canEdit: dashboards.canEdit,
                                    focused: $focused, open: context.open, openOptions: openOptions))
    }

    private func open(_ kind: WidgetKind, _ size: WidgetSize) {
        // Solo el 2x2 deja elegir el filtro; las demás son de gastos.
        if kind == .compare { tracking.compareOpening = size == .large ? tracking.compareFilter : .expense }
        #if os(macOS)
        show(kind.section)
        #else
        opened = kind.section
        #endif
    }

    // MARK: Cambios

    /// Un cambio de una tarjeta. Editando, va al borrador; si no (menú y teclado en Mac), se guarda ya.
    private func apply(_ change: WidgetActions.Change, _ id: UUID) {
        if case .transfer(let target) = change {
            work { if !(await dashboards.moveWidget(id, toPanel: target)) { dashboards.notice = dashboards.error } }
            return
        }
        let wasEditing = dashboards.isEditing
        var changed: UUID?
        withAnimation(reduceMotion ? nil : .panelReflow) {
            dashboards.startEditing()
            switch change {
            case .move(let index): dashboards.move(id, to: index)
            case .resize(let size): dashboards.resize(id, to: size)
            case .remove: dashboards.remove(id)
            case .transfer: break
            }
            // En la misma pasada, para que no llegue a verse el modo edición.
            if !wasEditing { changed = dashboards.closeDraft() }
        }
        if case .move = change, let index = visible.firstIndex(where: { $0.id == id }) {
            AccessibilityNotification.Announcement(String(localized: "Tarjeta \(index + 1) de \(visible.count)")).post()
        }
        if let changed { Task { await dashboards.retry(changed) } }
    }

    private func add(_ kind: WidgetKind, at index: Int?) {
        withAnimation(reduceMotion ? nil : .panelReflow) {
            if !dashboards.add(kind, at: index) { dashboards.notice = Dashboard.Issue.tooManyWidgets.text }
        }
        if index == nil { added = visible.last?.id }
    }

    private func startAdding() {
        dashboards.startEditing()
        #if os(iOS)
        sheet = .add
        #endif
    }

    private func fillFromTemplate() {
        dashboards.startEditing()
        dashboards.fill(DashboardModel.starterWidgets())
    }

    private func retry() { work(reload) }

    private func work(_ operation: @escaping () async -> Void) {
        Task {
            isWorking = true
            await operation()
            isWorking = false
        }
    }

    // MARK: Hojas

    @ViewBuilder
    private func sheetContent(_ sheet: Sheet) -> some View {
        switch sheet {
        case .panels: PanelsSheet(sheet: $sheet)
        case .new: NewPanelView()
        case .add: AddWidgetSheet(added: Set(visible.compactMap(\.known))) { add($0, at: nil) }
        case .rename(let id): RenamePanelSheet(panelId: id)
        case .widget(let id):
            if let index = visible.firstIndex(where: { $0.id == id }) {
                WidgetSheet(widget: visible[index], index: index, count: visible.count, hasOtherPanels: dashboards.all.count > 1,
                            choosePanel: { self.sheet = .destination(id) }, apply: { apply($0, id) })
            }
        case .destination(let id):
            DestinationSheet(panels: dashboards.all.filter { $0.id != dashboards.current.id }) { apply(.transfer($0.id), id) }
        }
    }
}
