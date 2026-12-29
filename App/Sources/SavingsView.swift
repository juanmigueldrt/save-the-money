import SwiftUI
import STMCore
import STMUI

/// Las dos partes de Ahorro. En iPhone se ve una cada vez; en Mac, las dos en columnas.
enum SavingsTab: CaseIterable, Hashable {
    case goals, circles

    var title: String { self == .goals ? String(localized: "Metas") : String(localized: "Juntas") }
}

/// Ahorro: las metas del hogar y las juntas de quien ha entrado (docs/decisiones/juntas.md).
struct SavingsView: View {
    private enum Sheet: Identifiable, Hashable {
        case goal, circle
        case contribute(SavingsCircle), order(SavingsCircle)

        var id: Self { self }
    }

    private enum Opened: Hashable {
        case goal(UUID), circle(UUID)
    }

    @Environment(PlanningModel.self) private var planning
    @Environment(CircleModel.self) private var circles
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var tab: SavingsTab
    @State private var sheet: Sheet?
    @State private var opened: Opened?
    @State private var width: CGFloat = 0

    init(tab: SavingsTab = .goals) { _tab = State(initialValue: tab) }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                #if os(iOS)
                CapsuleSegmented(AppSection.goals.title, selection: $tab, options: SavingsTab.allCases) { $0.title }
                #endif
                notice
                content
            }
            .pageLayout()
        }
        .background(Palette.fondo)
        .navigationTitle(AppSection.goals.title)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .toolbar { toolbar }
        .refreshable { await load() }
        .navigationDestination(item: $opened) { opened in
            switch opened {
            case .goal(let id): GoalDetailView(goalId: id)
            case .circle(let id): CircleView(circleId: id)
            }
        }
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .goal: GoalFormView(goal: nil)
            // La recién creada se abre: lo siguiente es apuntar el primer aporte.
            case .circle: CircleFormView(circle: nil) { opened = .circle($0.id) }
            case .contribute(let circle): CircleContributionView(circle: circle)
            case .order(let circle): CircleFormView(circle: circle, isOrder: true)
            }
        }
    }

    // MARK: Cabecera

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        #if os(macOS)
        ToolbarItem(placement: .primaryAction) {
            // Liquid Glass desde macOS 26: los botones seguidos comparten una pieza.
            HStack(spacing: Spacing.s8) {
                Button("Crear junta") { sheet = .circle }
                    .buttonStyle(PillButtonStyle(fill: Palette.superficie, foreground: Palette.texto, minHeight: STMUI.ControlSize.small,
                                                 glass: Palette.liquido))
                    .disabled(!circles.isLoaded)
                Button { sheet = .goal } label: { Label("Crear meta", systemImage: "plus").labelStyle(.titleAndIcon) }
                    .buttonStyle(PillButtonStyle(fill: Palette.acento, foreground: Palette.sobreAcento, minHeight: STMUI.ControlSize.small,
                                                 glass: Palette.liquidoAcento))
                    .disabled(!planning.isLoaded)
            }
            .cristalGroup(spacing: Spacing.s8)
        }
        .withoutGlass()
        #else
        ToolbarItem(placement: .primaryAction) {
            if tab == .goals {
                Button("Crear meta", systemImage: "plus") { sheet = .goal }.disabled(!planning.isLoaded)
            } else {
                Button("Crear junta", systemImage: "plus") { sheet = .circle }.disabled(!circles.isLoaded)
            }
        }
        #endif
    }

    private func shows(_ part: SavingsTab) -> Bool {
        #if os(macOS)
        true
        #else
        tab == part
        #endif
    }

    /// Uno solo aunque fallen las dos: la causa suele ser la misma.
    @ViewBuilder private var notice: some View {
        if shows(.goals), planning.isLoaded, let error = planning.loadError {
            StaleDataNotice(error: error, isWorking: planning.isLoading, reload: reload)
        } else if shows(.circles), let loadedAt = circles.loadedAt {
            StaleDataNotice(error: circles.loadError, loadedAt: loadedAt, isWorking: circles.isLoading, reload: reload)
        }
    }

    private func load() async {
        async let goals: Void = planning.load()
        await circles.load()
        await goals
    }

    private func reload() { Task { await load() } }

    // MARK: Contenido

    @ViewBuilder private var content: some View {
        #if os(macOS)
        let layout = width >= 760 ? AnyLayout(HStackLayout(alignment: .top, spacing: Spacing.s12)) : AnyLayout(VStackLayout(spacing: Spacing.s12))
        // Las de bote común van con las metas, que se parecen; si no hay de las otras, se quedan solas a su lado.
        let pots = circles.active.filter { $0.circle.kind == .pot }, turns = circles.active.filter { $0.circle.kind == .rotating }
        layout {
            column {
                goalsPart
                if !turns.isEmpty { group("Juntas de bote común", pots, card: circleCard) }
            }
            column {
                circlesPart {
                    if turns.isEmpty { group("Juntas de bote común", pots, card: circleCard) }
                    group("Juntas por turnos", turns, card: circleCard)
                }
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        #else
        if tab == .goals {
            goalsPart
        } else {
            circlesPart {
                ForEach(circles.active, content: circleCard)
                Button { sheet = .circle } label: { Label("Crear junta", systemImage: "plus") }.buttonStyle(SecondaryButtonStyle())
            }
        }
        #endif
    }

    private func column(@ViewBuilder content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s12, content: content).frame(maxWidth: .infinity, alignment: .topLeading)
    }

    @ViewBuilder private func group<Item: Identifiable>(_ title: LocalizedStringKey, _ items: [Item], card: @escaping (Item) -> some View) -> some View {
        if !items.isEmpty {
            Text(title).textStyle(.cabecera).foregroundStyle(Palette.texto).padding(.horizontal, Spacing.s4).padding(.top, Spacing.s4)
                .accessibilityAddTraits(.isHeader)
            ForEach(items, content: card)
        }
    }

    private func skeleton(_ title: String) -> some View {
        CardSkeleton(context: CardContext(size: .large, tone: .normal, isFree: false), title: title).frame(maxWidth: 560, minHeight: 340)
    }

    private func message(_ part: SavingsTab, _ text: String, detail: String, action: String, isError: Bool = false,
                         perform: @escaping () -> Void) -> some View {
        CardMessage(context: CardContext(size: .large, tone: .normal, isFree: false), kind: part == .goals ? .savings : .savingsPot, text: text,
                    detail: detail, action: action, isError: isError, title: part.title, perform: perform)
            .frame(maxWidth: 560)
    }

    // MARK: Metas

    @ViewBuilder private var goalsPart: some View {
        if !planning.isLoaded {
            if planning.loadError == nil || planning.isLoading {
                skeleton(SavingsTab.goals.title)
            } else {
                message(.goals, String(localized: "No llegan tus metas"), detail: String(localized: "Revisa la conexión."),
                        action: String(localized: "Reintentar"), isError: true, perform: reload)
            }
        } else if planning.goals.isEmpty {
            message(.goals, String(localized: "Sin metas todavía"), detail: String(localized: "Pon un objetivo y ve llenándolo poco a poco."),
                    action: String(localized: "Crear meta")) { sheet = .goal }
        } else {
            let all = planning.progress, savings = all.filter { $0.goal.kind == .savings }
            #if os(iOS)
            if !savings.isEmpty { total(savings) }
            ForEach(savings.filter { !$0.isReached }, content: goalCard)
            #else
            group("Metas", savings.filter { !$0.isReached }, card: goalCard)
            #endif
            group("Deudas", all.filter { $0.goal.kind == .debt && !$0.isReached }, card: goalCard)
            group("Completadas", all.filter(\.isReached), card: goalCard)
            #if os(iOS)
            Button { sheet = .goal } label: { Label("Crear meta", systemImage: "plus") }.buttonStyle(SecondaryButtonStyle())
            #endif
            group("Archivadas", planning.goals.filter(\.isArchived).map(planning.progress(of:)), card: goalCard)
        }
    }

    /// Lo que suman las metas de ahorro, con lo que se ha previsto aportar cada mes.
    private func total(_ goals: [GoalProgress]) -> some View {
        let saved = goals.reduce(Money.zero) { $0 + $1.saved }, monthly = goals.monthlyPlan
        return VStack(alignment: .leading, spacing: Spacing.s4) {
            Text("Llevas ahorrado").textStyle(.detalle).foregroundStyle(Palette.sobreContraste2)
            AmountText(saved).textStyle(.cifraGrande)
            if monthly.minor > 0 { Text("Aportas \(monthly.formatted()) al mes").textStyle(.detalle).foregroundStyle(Palette.sobreContraste2) }
        }
        .foregroundStyle(Palette.sobreContraste)
        .padding(Spacing.s16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Palette.contraste, in: CardShape.shape)
        .accessibilityElement(children: .combine)
    }

    private func goalCard(_ item: GoalProgress) -> some View {
        SavingsCard(systemImage: item.goal.systemImage, title: item.goal.trimmedName, detail: item.summary, percent: item.percent) {
            opened = .goal(item.goal.id)
        } content: {
            progress(item.fraction, put: item.saved.formatted(), of: item.goal.target)
        }
    }

    @ViewBuilder private func progress(_ fraction: Double, put: String, of total: Money, spot: String? = nil) -> some View {
        BlockBar(fraction: fraction)
        PairRow {
            if let spot { Text(put).textStyle(.detalleFuerte).moneySpot(spot) } else { Text(put).textStyle(.detalleFuerte) }
        } trailing: {
            AmountText(.template(String(localized: "de %@"), total.written())).textStyle(.detalle).foregroundStyle(Palette.texto2)
        }
    }

    // MARK: Juntas

    /// `list`, si hay alguna en marcha, y las archivadas.
    @ViewBuilder private func circlesPart(@ViewBuilder list: () -> some View) -> some View {
        if case .loading = CircleProgress.state(circles, kind: .pot) {
            skeleton(SavingsTab.circles.title)
        } else if !circles.isLoaded {
            message(.circles, circles.failure.text, detail: circles.failure.detail, action: String(localized: "Reintentar"), isError: true, perform: reload)
        } else if circles.circles.isEmpty {
            message(.circles, String(localized: "Sin juntas todavía"), detail: String(localized: "Apunta lo que pones en un bote común o por turnos."),
                    action: String(localized: "Crear junta")) { sheet = .circle }
        } else {
            list()
            group("Archivadas", circles.archived, card: circleCard)
        }
    }

    @ViewBuilder private func circleCard(_ item: CircleProgress) -> some View {
        let circle = item.circle, isPot = circle.kind == .pot
        SavingsCard(systemImage: circle.systemImage, title: circle.trimmedName, detail: circle.summary, percent: isPot ? item.percent : nil,
                    action: action(item)) {
            opened = .circle(circle.id)
        } content: {
            if isPot {
                // D6: la ficha de un aporte llega aquí si la junta se ve en la lista.
                progress(item.fraction, put: String(localized: "Tu parte: \(item.put.formatted())"), of: item.target,
                         spot: MoneyKeys.circleCard(circle.id))
            } else {
                TurnRow(item: item, fitting: typeSize >= .xxxLarge ? 3 : 5, side: 40)
                PairRow { Text(item.payoutText).textStyle(.detalleFuerte) } trailing: { SignedAmount(amount: item.payout, tone: .normal) }
            }
        }
    }

    /// En Mac, lo que más se hace con cada una va a la vista.
    private func action(_ item: CircleProgress) -> SavingsCardAction? {
        #if os(macOS)
        let circle = item.circle
        if circle.isArchived || (circle.kind == .pot ? item.isComplete : item.isFinished) { return nil }
        if circle.kind == .rotating { return SavingsCardAction(title: String(localized: "Cambiar el orden"), isAccent: false) { sheet = .order(circle) } }
        return SavingsCardAction(title: item.contributeTitle, isAccent: true) { sheet = .contribute(circle) }
        #else
        return nil
        #endif
    }
}
