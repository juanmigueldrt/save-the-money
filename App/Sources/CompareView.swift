import SwiftUI
import STMCore
import STMUI

/// Comparar: un tramo frente al anterior, o lo que entra frente a lo que sale (docs/decisiones/comparar.md).
struct CompareView: View {
    @Environment(TrackingModel.self) private var tracking
    @Environment(FinanceModel.self) private var finance
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var filter = ComparisonFilter.expense
    @State private var span = ComparisonSpan.month
    /// El grupo de barras elegido. En iPhone siempre hay uno; en Mac, al pasar o elegir.
    @State private var chosen: Int?
    @State private var addingMovement = false
    @State private var isReloading = false
    #if os(macOS)
    /// La fila de «Dónde cambia» que tiene el cursor encima.
    @State private var hovered: String?
    @State private var width: CGFloat = 0
    /// Con la ventana mínima, los filtros no caben en su barra y el sistema los escondería en un menú: van en el contenido.
    private var isNarrow: Bool { width < 760 }
    #endif

    var body: some View {
        let state = Comparison.state(tracking, finance: finance, span: span)
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                if let loadedAt = tracking.comparisonLoadedAt {
                    StaleDataNotice(error: finance.loadError ?? tracking.comparisonError, loadedAt: loadedAt, isWorking: isReloading, reload: retry)
                }
                content(state)
            }
            .pageLayout()
        }
        .background(Palette.fondo)
        .navigationTitle(AppSection.compare.title)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #else
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        #endif
        .toolbar { toolbar(state) }
        .refreshable { await reload() }
        .sheet(isPresented: $addingMovement) { MovementFormView(movement: nil, accountId: nil) }
        .onAppear {
            if let asked = tracking.compareOpening { filter = asked }
            tracking.compareOpening = nil
        }
        .task(id: tracking.comparisonSource(finance)) { await tracking.loadComparison(tracking.comparisonSource(finance), force: true) }
        .onChange(of: span) { chosen = nil }
    }

    // MARK: Cabecera

    @ToolbarContentBuilder
    private func toolbar(_ state: CardState<Comparison>) -> some ToolbarContent {
        if case .ready(let comparison) = state {
            #if os(macOS)
            // Aparte: el sistema no vuelve a medir uno que cambia de ancho.
            if !isNarrow {
                ToolbarItem(placement: .primaryAction) {
                    HStack(spacing: Spacing.s8) { filters(onBar: true) }.cristalGroup(spacing: Spacing.s8)
                }
                .withoutGlass()
            }
            ToolbarItem(placement: .primaryAction) { share(comparison).buttonStyle(CircleButtonStyle(glass: true)) }.withoutGlass()
            #else
            ToolbarItem(placement: .primaryAction) { share(comparison) }
            #endif
        }
    }

    #if os(macOS)
    /// En la barra (`onBar`), cada selector con su cápsula de cristal.
    @ViewBuilder private func filters(onBar: Bool) -> some View {
        ComparisonFilterChips(filter: $filter, onBar: onBar)
        spanPicker(onBar: onBar).frame(width: 220)
    }
    #endif

    /// Con los céntimos aunque no se vean; ocultos, también en el texto.
    private func share(_ comparison: Comparison) -> some View {
        let options = MoneyDisplayOptions(hidesAmounts: Money.display.hidesAmounts)
        return ShareLink(item: ComparisonTexts(comparison: comparison, filter: filter, options: options).shared) {
            Label("Compartir la comparación", systemImage: "square.and.arrow.up")
        }
    }

    @ViewBuilder private func spanPicker(onBar: Bool = false) -> some View {
        let glass = onBar && Cristal.isOn
        let picker = CapsuleSegmented(String(localized: "Periodo"), selection: $span, options: ComparisonSpan.allCases,
                                      minHeight: CircleButtonStyle.side, fillsTrack: !glass) { $0.title }
        if glass { picker.cristalSelector() } else { picker }
    }

    // MARK: Contenido

    @ViewBuilder
    private func content(_ state: CardState<Comparison>) -> some View {
        switch state {
        case .loading:
            CardSkeleton(context: Self.card, title: AppSection.compare.title, shape: .bars).frame(minHeight: 340)
        case .failed:
            message(String(localized: "No llega la comparación"), detail: String(localized: "Revisa la conexión."),
                    action: String(localized: "Reintentar"), isError: true, perform: retry)
        case .empty:
            message(String(localized: "Aún no hay qué comparar"), detail: missing, action: String(localized: "Añadir gasto")) { addingMovement = true }
        case .ready(let comparison):
            #if os(iOS)
            ComparisonFilterChips(filter: $filter)
            spanPicker()
            #else
            if isNarrow { HStack(spacing: Spacing.s8) { filters(onBar: false) } }
            #endif
            let texts = ComparisonTexts(comparison: comparison, filter: filter)
            chart(texts)
            if filter == .both { summary(texts) } else if texts.isCompared { changes(texts) }
        }
    }

    private static let card = CardContext(size: .large, tone: .normal, isFree: false)

    private func message(_ text: String, detail: String, action: String, isError: Bool = false, perform: @escaping () -> Void) -> some View {
        CardMessage(context: Self.card, kind: .compare, text: text, detail: detail, action: action, isError: isError, perform: perform)
            .frame(maxWidth: 560)
    }

    /// «Hace falta un mes completo de gastos. Llevas 9 días.», contados desde el primer día con datos.
    private var missing: String {
        let comparison = tracking.comparison(.month, categories: finance.categories)
        guard let first = comparison.firstDay else { return String(localized: "Hace falta un mes completo de gastos.") }
        return String(localized: "Hace falta un mes completo de gastos. Llevas \(first.days(until: comparison.today) + 1) días.")
    }

    private func chart(_ texts: ComparisonTexts) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s4) {
            WholeWordsText(texts.headline).textStyle(.encabezado).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
            Text(texts.line).textStyle(.detalle).foregroundStyle(Palette.texto2)
            #if os(iOS)
            ComparisonChart(texts: texts, chosen: Binding { chosen ?? texts.comparison.currentGroup } set: { chosen = $0 })
            #else
            ComparisonChart(texts: texts, chosen: $chosen).padding(.top, Spacing.s16)
            #endif
        }
        .card()
    }

    /// «Los dos»: lo que entra, lo que sale y lo que queda.
    private func summary(_ texts: ComparisonTexts) -> some View {
        let comparison = texts.comparison
        return VStack(alignment: .leading, spacing: 0) {
            title(texts.now.sentence)
            row(ComparisonFilter.income.title) { SignedAmount(amount: comparison.income.total, tone: .normal) }
            divider
            row(ComparisonFilter.expense.title) { SignedAmount(amount: -comparison.expense.total, tone: .normal) }
            divider
            row(String(localized: "Diferencia"), style: .cuerpoFuerte) { SignedAmount(amount: comparison.left, tone: .normal) }
        }
        .card()
    }

    private func title(_ text: String) -> some View {
        Text(text).textStyle(.cabecera).foregroundStyle(Palette.texto).padding(.bottom, Spacing.s4).accessibilityAddTraits(.isHeader)
    }

    private var divider: some View { Divider().overlay(Palette.borde) }

    /// Qué es a la izquierda y las cifras a la derecha o, con la letra grande, debajo.
    private func row(_ name: String, style: TextStyle = .cuerpo, minHeight: CGFloat = 44, @ViewBuilder figures: () -> some View) -> some View {
        let isLarge = typeSize >= .xxxLarge
        let layout = isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2)) : AnyLayout(HStackLayout(spacing: Spacing.s8))
        return layout {
            Text(name).textStyle(style).foregroundStyle(Palette.texto).frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: isLarge ? .leading : .trailing, spacing: 2, content: figures).layoutPriority(1)
        }
        .padding(.vertical, Spacing.s8)
        .frame(minHeight: minHeight)
        .accessibilityElement(children: .combine)
    }

    /// Las categorías que más cambian. Suman la diferencia del titular.
    @ViewBuilder
    private func changes(_ texts: ComparisonTexts) -> some View {
        let side = texts.comparison.side(filter), rows = side.rows(texts)
        if !rows.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                #if os(macOS)
                table(rows, texts)
                #else
                title(String(localized: "Dónde cambia"))
                ForEach(rows) { change in
                    if change.id != rows.first?.id { divider }
                    row(change.title, minHeight: 60) {
                        amount(change.amount)
                        Text(texts.change(change.difference)).textStyle(.detalle).foregroundStyle(Palette.texto2)
                    }
                }
                #endif
            }
            .card()
        }
    }

    private func amount(_ amount: Money) -> some View {
        SignedAmount(amount: filter == .expense ? -amount : amount, tone: .normal).minimumScaleFactor(0.5)
    }

    #if os(macOS)
    @ViewBuilder
    private func table(_ rows: [Comparison.Change], _ texts: ComparisonTexts) -> some View {
        let legend = texts.legend
        columns {
            Text("Dónde cambia").accessibilityAddTraits(.isHeader)
        } now: {
            Text(legend.right)
        } before: {
            Text(legend.left)
        } difference: {
            Text("Diferencia")
        }
        .textStyle(.detalle)
        .foregroundStyle(Palette.texto2)
        .padding(.bottom, Spacing.s8)
        divider
        ForEach(rows) { change in
            columns {
                Text(change.title).lineLimit(1)
            } now: {
                amount(change.amount).accessibilityElement(children: .combine).accessibilityHint(legend.right)
            } before: {
                amount(change.amount - change.difference).accessibilityElement(children: .combine).accessibilityHint(legend.left)
            } difference: {
                Text(texts.change(change.difference))
            }
            .textStyle(.cuerpo)
            .foregroundStyle(Palette.texto)
            .frame(minHeight: 44)
            .background {
                if hovered == change.id {
                    RoundedRectangle(cornerRadius: Radius.interior, style: .continuous).fill(Palette.relleno).padding(.horizontal, -Spacing.s8)
                }
            }
            .contentShape(Rectangle())
            .onHover { hovered = $0 ? change.id : hovered == change.id ? nil : hovered }
        }
    }

    private func columns(@ViewBuilder name: () -> some View, @ViewBuilder now: () -> some View, @ViewBuilder before: () -> some View,
                         @ViewBuilder difference: () -> some View) -> some View {
        HStack(spacing: Spacing.s12) {
            name().frame(maxWidth: .infinity, alignment: .leading)
            Group {
                now()
                before()
                difference()
            }
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .frame(width: 140, alignment: .trailing)
        }
    }
    #endif

    // MARK: Recargar

    private func retry() {
        Task {
            isReloading = true
            await reload()
            isReloading = false
        }
    }

    private func reload() async {
        let before = finance.loadedAt
        await finance.load()
        // Si han llegado las cuentas, ya la vuelve a leer `task(id:)`.
        if finance.loadedAt == before { await tracking.loadComparison(tracking.comparisonSource(finance), force: true) }
    }
}

/// «Gastos», «Ingresos» y «Los dos». Si no caben, se deslizan.
struct ComparisonFilterChips: View {
    @Binding var filter: ComparisonFilter
    /// En la barra de Mac: con cristal, la cápsula de fuera es de cristal y sólo la elegida va maciza.
    var onBar = false

    private var onGlass: Bool { onBar && Cristal.isOn }

    var body: some View {
        let fitted = ViewThatFits(in: .horizontal) {
            chips
            ScrollView(.horizontal) { chips }.scrollIndicators(.hidden)
        }
        if onGlass { fitted.padding(2).cristalSelector() } else { fitted }
    }

    private var chips: some View {
        HStack(spacing: Spacing.s8) {
            ForEach(ComparisonFilter.allCases, id: \.self) { option in
                Button(option.title) { filter = option }
                    .buttonStyle(ChipButtonStyle(isSelected: option == filter, onGlass: onGlass))
                    .accessibilityAddTraits(option == filter ? .isSelected : [])
                    .fixedSize()
            }
        }
    }
}
