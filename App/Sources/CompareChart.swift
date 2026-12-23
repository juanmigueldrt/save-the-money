import SwiftUI
import STMCore
import STMUI

/// Una barra de Comparar: de qué es y cuánto. Sin importe aún no ha llegado y queda en una raya.
struct ComparedBar {
    enum Kind {
        case previous, income, expense

        var fill: Color {
            switch self {
            case .previous: Palette.relleno
            case .income: Palette.lima
            case .expense: Palette.acento
            }
        }

        /// Ni el relleno ni la lima llegan a 3:1 sobre la tarjeta: llevan borde.
        var border: Color {
            switch self {
            case .previous: Palette.bordeControl
            case .income: Palette.texto
            case .expense: .clear
            }
        }
    }

    let kind: Kind
    let amount: Money?
}

/// Un grupo de barras con su rótulo.
struct ComparedGroup {
    let label: String
    let bars: [ComparedBar]
}

extension ComparisonTexts {
    /// Las barras de cada grupo; si no se puede comparar, solo las de ahora.
    var groups: [ComparedGroup] {
        let side = comparison.side(filter), kind: ComparedBar.Kind = filter == .income ? .income : .expense
        return comparison.groups.indices.map { index in
            let now = ComparedBar(kind: kind, amount: side.current[index])
            let before = filter == .both ? ComparedBar(kind: .income, amount: comparison.income.current[index])
                                         : ComparedBar(kind: .previous, amount: side.previous[index])
            return ComparedGroup(label: label(index), bars: filter == .both || isCompared ? [before, now] : [now])
        }
    }
}

/// Barras comparadas, todas con la misma escala. No se leen ni se tocan: eso lo pone quien las usa. No van con Swift Charts: su
/// marca de barra no lleva borde, y lo que se le pone encima pierde su tamaño al animar el gráfico.
struct ComparisonBars: View {
    let groups: [ComparedGroup]
    let today: CalendarDay
    /// Dónde están, para que la entrada de la tarjeta no gaste la de la pantalla.
    let place: String
    /// El grupo elegido, con el rótulo en negrita.
    let chosen: Int?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// El último día que se vieron crecer: solo lo hacen la primera vez de cada día.
    @AppStorage private var grownOn: String
    @State private var isGrown = false

    #if os(macOS)
    static let gap: CGFloat = 20
    #else
    static let gap: CGFloat = 12
    #endif

    /// Lo que ocupa el rótulo debajo de las barras, con su espacio.
    static let labelHeight: CGFloat = 20

    init(groups: [ComparedGroup], today: CalendarDay, place: String, chosen: Int? = nil) {
        self.groups = groups
        self.today = today
        self.place = place
        self.chosen = chosen
        _grownOn = AppStorage(wrappedValue: "", "stm.compare.grown.\(place)")
    }

    var body: some View {
        let top = max(1, groups.flatMap(\.bars).compactMap { $0.amount?.minor }.max() ?? 1)
        VStack(spacing: Spacing.s4) {
            GeometryReader { proxy in
                HStack(alignment: .bottom, spacing: Self.gap) {
                    ForEach(groups.indices, id: \.self) { index in
                        HStack(alignment: .bottom, spacing: 3) {
                            ForEach(groups[index].bars.indices, id: \.self) { position in
                                let bar = groups[index].bars[position]
                                // Nunca menos de 2 puntos: una barra a cero, o por debajo si ganan las devoluciones, también está.
                                shape(bar, order: index * 2 + position)
                                    .frame(height: max(2, proxy.size.height * CGFloat(bar.amount?.minor ?? 0) / CGFloat(top)))
                            }
                        }
                    }
                }
                .frame(maxHeight: .infinity, alignment: .bottom)
            }
            HStack(spacing: 4) {
                ForEach(groups.indices, id: \.self) { index in
                    Text(groups[index].label)
                        .textStyle(index == chosen ? .detalleFuerte : .micro)
                        .lineLimit(1)
                        .minimumScaleFactor(0.5)
                        .frame(maxWidth: .infinity)
                }
            }
            // Cada rótulo coge también parte del hueco entre grupos.
            .padding(.horizontal, 2 - Self.gap / 2)
        }
        // Con la letra más grande no cabrían los rótulos unos al lado de otros; lo que dicen está también en el detalle.
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        .accessibilityHidden(true)
        .onAppear(perform: grow)
    }

    private func shape(_ bar: ComparedBar, order: Int) -> some View {
        let hasArrived = bar.amount != nil
        let curve = Animation.timingCurve(0.2, 0.8, 0.2, 1, duration: 0.6).delay(Double(order) * 0.04)
        return UnevenRoundedRectangle(topLeadingRadius: Radius.grafico, topTrailingRadius: Radius.grafico)
            .fill(hasArrived ? bar.kind.fill : Palette.bordeControl)
            .strokeBorder(hasArrived ? bar.kind.border : .clear, lineWidth: 1)
            .scaleEffect(y: isGrown || reduceMotion ? 1 : 0, anchor: .bottom)
            .opacity(isGrown || !reduceMotion ? 1 : 0)
            .animation(reduceMotion ? .easeOut(duration: 0.1) : curve, value: isGrown)
    }

    private func grow() {
        guard !isGrown else { return }
        var instant = Transaction()
        instant.disablesAnimations = grownOn == today.iso
        withTransaction(instant) { isGrown = true }
        grownOn = today.iso
    }
}

/// Qué es cada color, debajo de las barras. No se lee: cada grupo ya lo dice.
struct ComparisonLegend: View {
    let texts: ComparisonTexts

    var body: some View {
        let legend = texts.legend, bars = texts.groups.first?.bars ?? []
        let names = bars.count == 2 ? [legend.left, legend.right] : [legend.right]
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Spacing.s16) { items(bars, names) }
            VStack(alignment: .leading, spacing: Spacing.s4) { items(bars, names) }
        }
        .accessibilityHidden(true)
    }

    private func items(_ bars: [ComparedBar], _ names: [String]) -> some View {
        ForEach(bars.indices, id: \.self) { index in
            HStack(spacing: Spacing.s4) {
                RoundedRectangle(cornerRadius: 3)
                    .fill(bars[index].kind.fill)
                    .strokeBorder(bars[index].kind.border, lineWidth: 1)
                    .frame(width: 10, height: 10)
                Text(names[index]).textStyle(.micro).foregroundStyle(Palette.texto)
            }
        }
    }
}

/// El gráfico de la pantalla: se elige un grupo tocándolo, con el cursor o con las flechas, y una etiqueta dice sus cifras. En
/// iPhone la etiqueta tiene su sitio encima de las barras; en Mac flota sobre su grupo.
struct ComparisonChart: View {
    let texts: ComparisonTexts
    @Binding var chosen: Int?
    @State private var hovered: Int?
    @FocusState private var isFocused: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// Con el foco siempre hay uno: por él empiezan las flechas.
    private var shown: Int? { hovered ?? chosen ?? (isFocused ? texts.comparison.currentGroup : nil) }

    var body: some View {
        let groups = texts.groups
        VStack(alignment: .leading, spacing: Spacing.s8) {
            #if os(iOS)
            if let shown { ComparisonTip(texts: texts, index: shown).padding(.top, Spacing.s4) }
            #endif
            ComparisonBars(groups: groups, today: texts.comparison.today, place: "screen", chosen: shown)
                .foregroundStyle(Palette.texto2)
                .overlay { targets(groups.count) }
                #if os(macOS)
                .overlay(alignment: .topLeading) { tip(groups) }
                .focusable()
                .focused($isFocused)
                .focusEffectDisabled()
                .onKeyPress(keys: [.leftArrow, .rightArrow, .escape], action: press)
                #endif
                .chartHeight(152)
            ComparisonLegend(texts: texts)
        }
    }

    /// Una zona por grupo, de arriba abajo, con lo que lee VoiceOver.
    private func targets(_ count: Int) -> some View {
        HStack(spacing: ComparisonBars.gap) {
            ForEach(0..<count, id: \.self) { index in
                Button { touch(index) } label: {
                    Color.clear
                        .contentShape(Rectangle().inset(by: -ComparisonBars.gap / 2))
                        .overlay {
                            if isFocused, index == chosen ?? texts.comparison.currentGroup {
                                RoundedRectangle(cornerRadius: Radius.grafico + 4, style: .continuous).strokeBorder(Palette.foco, lineWidth: 2).padding(-4)
                            }
                        }
                }
                .buttonStyle(.plain)
                .onHover { isInside in withAnimation(tipAnimation) { hovered = isInside ? index : hovered == index ? nil : hovered } }
                .accessibilityLabel(texts.spoken(index))
                .accessibilityAddTraits(index == shown ? .isSelected : [])
            }
        }
    }

    private var tipAnimation: Animation? { reduceMotion ? nil : .easeOut(duration: 0.16) }

    private func touch(_ index: Int) {
        #if os(macOS)
        // Pulsar da el foco, para seguir con las flechas; pulsar el elegido lo suelta. Ponerlo dos veces lo quita.
        let picked = index == chosen ? nil : index
        if isFocused != (picked != nil) { isFocused.toggle() }
        choose(picked)
        #else
        choose(index)
        #endif
    }

    private func choose(_ index: Int?) {
        withAnimation(tipAnimation) {
            chosen = index
            // Las flechas mandan aunque el cursor se haya quedado encima de otro.
            hovered = nil
        }
    }

    #if os(macOS)
    @ViewBuilder
    private func tip(_ groups: [ComparedGroup]) -> some View {
        if let shown {
            let heights = groups.map { group in group.bars.compactMap { $0.amount?.minor }.max() ?? 0 }
            ComparisonTip(texts: texts, index: shown, height: Double(heights[shown]) / Double(max(1, heights.max() ?? 1)))
                .shadow(color: Palette.sombraFuerte, radius: 16, y: 12)
                .allowsHitTesting(false)
                .transition(reduceMotion ? .identity : .opacity.combined(with: .offset(y: 4)))
        }
    }

    private func press(_ press: KeyPress) -> KeyPress.Result {
        guard press.key != .escape else {
            isFocused = false
            choose(nil)
            return .handled
        }
        let next = (chosen ?? texts.comparison.currentGroup) + (press.key == .leftArrow ? -1 : 1)
        guard texts.comparison.groups.indices.contains(next) else { return .ignored }
        choose(next)
        return .handled
    }
    #endif
}

/// «Etiqueta emergente»: las cifras de un grupo, centradas sobre él y sin salirse de los lados. Mide siempre lo que la más alta,
/// para que las barras no se muevan al elegir otro. VoiceOver ya lo lee en cada grupo.
struct ComparisonTip: View {
    let texts: ComparisonTexts
    let index: Int
    /// Si flota, hasta dónde llega la barra más alta de su grupo, de 0 a 1.
    var height: Double?
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let count = texts.comparison.groups.count
        TipLayout(center: (CGFloat(index) + 0.5) / CGFloat(count), height: height) {
            content(index)
                .background(Palette.contraste, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            if height == nil { ForEach(0..<count, id: \.self) { content($0).hidden() } }
        }
        .accessibilityHidden(true)
    }

    private func content(_ index: Int) -> some View {
        let layout = typeSize >= .xxxLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0)) : AnyLayout(HStackLayout(spacing: Spacing.s8))
        return VStack(alignment: .leading, spacing: 2) {
            Text(texts.name(index)).textStyle(.micro).foregroundStyle(Palette.sobreContraste2)
            if !texts.hasArrived(index) { Text("Aún no ha llegado").textStyle(.detalleFuerte).foregroundStyle(Palette.sobreContraste) }
            ForEach(texts.figures(index), id: \.what) { figure in
                layout {
                    SignedAmount(amount: figure.amount, tone: .contrast, style: .detalleFuerte).layoutPriority(1)
                    Text(figure.what).textStyle(.micro).foregroundStyle(Palette.sobreContraste2)
                }
            }
        }
        .padding(.horizontal, Spacing.s12)
        .padding(.vertical, Spacing.s8)
    }
}

/// Coloca la primera vista sobre `center`, de 0 a 1. Las demás solo cuentan para el alto.
private struct TipLayout: Layout {
    let center: CGFloat
    let height: Double?

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let tips = subviews.map { $0.sizeThatFits(ProposedViewSize(width: proposal.width, height: nil)) }
        let tallest = tips.map(\.height).max() ?? 0
        return CGSize(width: proposal.width ?? tips.first?.width ?? 0, height: height == nil ? tallest : proposal.height ?? tallest)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (index, view) in subviews.enumerated() {
            let size = view.sizeThatFits(ProposedViewSize(width: bounds.width, height: nil))
            let gap = ComparisonBars.gap, middle = (bounds.width + gap) * center - gap / 2
            let left = min(max(0, middle - size.width / 2), max(0, bounds.width - size.width))
            // Debajo de las barras va su rótulo.
            let bars: CGFloat = height.map { (bounds.height - ComparisonBars.labelHeight) * (1 - CGFloat($0)) - Spacing.s8 } ?? bounds.height
            view.place(at: CGPoint(x: bounds.minX + (index == 0 ? left : 0), y: bounds.minY + max(0, bars - size.height)), proposal: ProposedViewSize(width: bounds.width, height: nil))
        }
    }
}
