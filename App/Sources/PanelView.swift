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
        case delete(Dashboard)

        var id: Self { self }
    }

    /// Lo que se acaba de hacer, para decirlo abajo.
    private struct Done {
        let id = UUID()
        let text: String
        var undo: (() -> Void)?
    }

    /// Una tarjeta quitada sin entrar en la edición (en Mac): a ella apunta el «Deshacer» de la ventana, que no la retiene.
    private final class Removed {
        let widget: DashboardWidget
        let index: Int

        init(_ widget: DashboardWidget, at index: Int) {
            self.widget = widget
            self.index = index
        }
    }

    @Environment(DashboardModel.self) private var dashboards
    @Environment(BudgetModel.self) private var budgets
    @Environment(FinanceModel.self) private var finance
    @Environment(TrackingModel.self) private var tracking
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var sheet: Sheet?
    /// En iPhone, la tarjeta cuya sección se abre encima: «Atrás» vuelve al panel, donde estaba.
    @State private var opened: WidgetKind?
    @State private var isDragging = false
    @State private var isWorking = false
    /// La tarjeta que se acaba de añadir, para bajar a verla.
    @State private var added: UUID?
    @State private var done: Done?
    #if os(macOS)
    @State private var addingMovement = false
    @Environment(\.undoManager) private var undoManager
    /// Las que se pueden devolver al panel que se ve.
    @State private var removed: [Removed] = []
    #else
    @Environment(\.scenePhase) private var scenePhase
    @State private var leaving = UIBackgroundTaskIdentifier.invalid
    #endif
    @FocusState private var focused: UUID?

    var body: some View {
        content
            .navigationDestination(item: $opened) { kind in
                switch kind {
                case .payments: PaymentsView()
                case .loans: LoansView()
                case .compare: CompareView()
                case .budget: BudgetView()
                case .cards: CreditCardsView()
                case .savings: SavingsView(tab: .goals)
                case .subscriptions: SubscriptionsView()
                case .savingsPot, .savingsTurns: SavingsView(tab: .circles)
                case .totalBalance: NetWorthView()
                }
            }
            .sheet(item: $sheet) { sheetContent($0) }
            .overlay(alignment: .bottom) {
                if let notice = dashboards.notice {
                    Snackbar(text: notice) { dashboards.notice = nil }
                } else if let done {
                    Snackbar(text: done.text, isDone: true, undo: done.undo) { self.done = nil }.id(done.id)
                }
            }
            // Presupuesto comparte su modelo: si se quedó en otro periodo, aquí hace falta el de hoy.
            .task { if !budgets.isCurrentPeriod { await budgets.showCurrent() } }
            // Salir del panel sin pulsar «Listo» guarda igual.
            .onDisappear { if dashboards.isEditing { Task { await dashboards.finishEditing() } } }
            #if os(macOS)
            .sheet(isPresented: $addingMovement) { MovementFormView(movement: nil, accountId: nil) }
            // Lo quitado vuelve a su panel: en otro no hay nada que deshacer.
            .onChange(of: dashboards.current.id) { forgetRemoved() }
            // Si no, «Deshacer» seguiría en el menú Edición sin nada que hacer.
            .onChange(of: removed.isEmpty) { if removed.isEmpty { undoManager?.removeAllActions() } }
            .onDisappear {
                forgetRemoved()
                undoManager?.removeAllActions()
            }
            #else
            .onChange(of: scenePhase) { if scenePhase == .background { saveOnLeave() } }
            #endif
    }

    #if os(iOS)
    /// En segundo plano el sistema puede cerrar la app: se guarda ya, con el tiempo que da para terminar.
    private func saveOnLeave() {
        guard leaving == .invalid else { return }
        leaving = UIApplication.shared.beginBackgroundTask { endLeaving() }
        Task {
            await dashboards.saveOnLeave()
            endLeaving()
        }
    }

    private func endLeaving() {
        guard leaving != .invalid else { return }
        UIApplication.shared.endBackgroundTask(leaving)
        leaving = .invalid
    }
    #endif

    // MARK: Marco de cada plataforma

    #if os(macOS)
    private var content: some View {
        HStack(spacing: 0) {
            scroll
            if dashboards.isEditing {
                WidgetLibrary(added: Set(visible.compactMap(\.known)), add: add).transition(.swapsInPlace(reduceMotion: reduceMotion))
            }
        }
        .toolbar { PanelToolbar(sheet: $sheet, addingMovement: $addingMovement) }
        .panelWindowTitle(dashboards.current.name)
    }
    #else
    private var content: some View {
        scroll
            .refreshable { await reload() }
            // Fija arriba; con cristal, sin banda (CRISTAL.md).
            .cristalBar(.top, solid: Palette.fondo) {
                ZStack {
                    PanelHeader(sheet: $sheet).id(phase).transition(.swapsInPlace(reduceMotion: reduceMotion))
                }
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                if dashboards.isEditing {
                    // La zona del botón fijo de abajo: cristal con tinte `cristalFondo`.
                    PanelEditBar { sheet = .add }.cristal(Palette.cristalFondo, solid: Palette.fondo, in: Rectangle())
                        .transition(.swapsInPlace(reduceMotion: reduceMotion))
                }
            }
            // Solo sale en el botón «Atrás» de lo que se abre.
            .navigationTitle(dashboards.current.name)
            .toolbar(.hidden, for: .navigationBar)
    }
    #endif

    private var scroll: some View {
        ScrollViewReader { proxy in
            ScrollView {
                // Editar el panel (A15) y cambiar de panel (A4): el nuevo se funde con el viejo, cada uno en su sitio. Nada se
                // anima en el contenedor, así que ninguna tarjeta se desliza aunque la pista de edición no mida lo que los avisos.
                ZStack(alignment: .top) {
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
                    // Un aviso abre su hueco arriba y lo de abajo se aparta; al volver la conexión, se cierra (A25). Sin movimiento,
                    // el hueco se abre de golpe y el aviso solo se funde.
                    .animation(Motion.recorrido(Motion.reacomodo, reduceMotion: reduceMotion), value: noticeKey)
                    .id(phase)
                    .transition(.swapsInPlace(reduceMotion: reduceMotion))
                }
            }
            .background(Palette.fondo)
            .onChange(of: added) { _, id in
                guard let id else { return }
                // El panel baja a enseñarla (A18). La luz lima ya se ha apagado cuando se olvida.
                withAnimation(Motion.recorrido(Motion.reacomodo, reduceMotion: reduceMotion)) { proxy.scrollTo(id, anchor: .bottom) }
                Task {
                    try? await Task.sleep(for: .seconds(1.5))
                    if added == id { added = nil }
                }
            }
        }
    }

    /// El panel que se ve y si se edita: al cambiar, lo de antes se funde con lo nuevo.
    private var phase: [AnyHashable] { [dashboards.current.id, dashboards.isEditing] }

    /// Lo que decide qué avisos salen arriba.
    private var noticeKey: [String?] {
        [finance.loadError, dashboards.status == .failed ? dashboards.loadError : nil, dashboards.unsaved?.reason]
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
            // La que se acaba de añadir lleva la luz lima (A18).
            .limeGlow(widget.id == added ? added : nil, onTop: true)
            .modifier(WidgetAccess(actions: actions, isEditing: isEditing, isLifted: isLifted, canEdit: dashboards.canEdit,
                                    focused: $focused, open: context.open, openOptions: openOptions))
    }

    private func open(_ kind: WidgetKind, _ size: WidgetSize) {
        // Solo el 2x2 deja elegir el filtro; las demás son de gastos.
        if kind == .compare { tracking.compareOpening = size == .large ? tracking.compareFilter : .expense }
        #if os(macOS)
        show(kind.section)
        #else
        opened = kind
        #endif
    }

    // MARK: Cambios

    /// Un cambio de una tarjeta. Editando, va al borrador; si no (menú y teclado en Mac), se guarda ya.
    private func apply(_ change: WidgetActions.Change, _ id: UUID) {
        if case .transfer(let target) = change {
            work { if !(await dashboards.moveWidget(id, toPanel: target)) { dashboards.notice = dashboards.error } }
            return
        }
        #if os(macOS)
        // Editando ya lo deshace el «Deshacer» de la edición.
        if case .remove = change, !dashboards.isEditing { offerUndo(id) }
        #endif
        edit {
            switch change {
            case .move(let index): dashboards.move(id, to: index)
            case .resize(let size): dashboards.resize(id, to: size)
            case .remove: dashboards.remove(id)
            case .transfer: break
            }
        }
        if case .move = change, let index = visible.firstIndex(where: { $0.id == id }) {
            AccessibilityNotification.Announcement(String(localized: "Tarjeta \(index + 1) de \(visible.count)")).post()
        }
    }

    private func edit(_ change: () -> Void) {
        let wasEditing = dashboards.isEditing
        var changed: UUID?
        withAnimation(reduceMotion ? nil : Motion.reacomodo) {
            dashboards.startEditing()
            change()
            // En la misma pasada, para que no llegue a verse el modo edición.
            if !wasEditing { changed = dashboards.closeDraft() }
        }
        if let changed { Task { await dashboards.retry(changed) } }
    }

    #if os(macOS)
    /// Un aviso con «Deshacer», y ⌘Z.
    private func offerUndo(_ id: UUID) {
        let widgets = dashboards.current.widgets
        guard dashboards.canEdit, let index = widgets.firstIndex(where: { $0.id == id }), let kind = widgets[index].known else { return }
        let mark = Removed(widgets[index], at: index)
        removed.append(mark)
        done = Done(text: String(localized: "Quitado del panel: \(kind.title)")) { restore(mark) }
        undoManager?.registerUndo(withTarget: mark) { mark in MainActor.assumeIsolated { restore(mark) } }
        undoManager?.setActionName(String(localized: "Quitar del panel"))
    }

    private func restore(_ mark: Removed) {
        edit { dashboards.restore(mark.widget, at: mark.index) }
        undoManager?.removeAllActions(withTarget: mark)
        removed.removeAll { $0 === mark }
        done = nil
    }

    private func forgetRemoved() {
        removed = []
        if done?.undo != nil { done = nil }
    }
    #endif

    private func add(_ kind: WidgetKind, at index: Int?) {
        // Si la app pasó a segundo plano con la hoja abierta, la edición ya se guardó: se sigue.
        dashboards.startEditing()
        let card = withAnimation(reduceMotion ? nil : Motion.reacomodo) { dashboards.addCard(kind, at: index) }
        if let card { added = card }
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
        case .delete(let panel): DeletePanelSheet(panel: panel) { done = Done(text: $0) }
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
