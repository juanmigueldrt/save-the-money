import SwiftUI
import STMCore
import STMUI

/// Comparar en el panel, siempre por meses: cuánto cambia el gasto (1x1), sus semanas (2x1) o lo que se elija (2x2).
struct ComparePanelCard: View {
    let context: CardContext
    let retry: () -> Void
    @Environment(TrackingModel.self) private var tracking
    @Environment(FinanceModel.self) private var finance
    @State private var adding = false

    var body: some View {
        // La hoja cuelga de aquí y no del aviso: al guardar, el aviso desaparece y se la llevaría a medias.
        VStack(spacing: 0) { card }
            .sheet(isPresented: $adding) { MovementFormView(movement: nil, accountId: nil) }
            // Necesita más movimientos que las demás: solo se piden si la tarjeta está puesta.
            .task(id: tracking.comparisonSource(finance)) { await tracking.loadComparison(tracking.comparisonSource(finance)) }
    }

    @ViewBuilder private var card: some View {
        switch Comparison.state(tracking, finance: finance) {
        case .loading:
            CardSkeleton(context: context, title: WidgetKind.compare.title, shape: .bars)
        case .failed:
            CardMessage(context: context, kind: .compare, text: String(localized: "No llega la comparación"), detail: String(localized: "Revisa la conexión."),
                        action: String(localized: "Reintentar"), isError: true, perform: retry)
        case .empty:
            CardMessage(context: context, kind: .compare, text: String(localized: "Aún no hay qué comparar"),
                        detail: String(localized: "Hace falta un mes completo de gastos."), action: String(localized: "Añadir gasto")) { adding = true }
        case .ready(let comparison):
            let texts = ComparisonTexts(comparison: comparison, filter: context.size == .large ? tracking.compareFilter : .expense)
            CardFrame(context: context, title: title) { content(texts) }
                // Encima y no dentro: toda la tarjeta es un botón.
                .overlayPreferenceValue(ChipsPlace.self) { place in
                    GeometryReader { proxy in
                        if let place {
                            let frame = proxy[place]
                            chips.frame(width: frame.width, height: frame.height, alignment: .leading).offset(x: frame.minX, y: frame.minY)
                        }
                    }
                }
        }
    }

    private var title: String {
        if context.isShort { return String(localized: "Gasto") }
        return context.size == .wide && !context.isFree ? String(localized: "Gasto por semana") : WidgetKind.compare.title
    }

    private var chips: some View {
        ComparisonFilterChips(filter: Binding { tracking.compareFilter } set: { tracking.compareFilter = $0 }).disabled(context.isEditing)
    }

    @ViewBuilder
    private func content(_ texts: ComparisonTexts) -> some View {
        if context.size == .large {
            // El sitio de los botones de verdad.
            chips.hidden().frame(maxWidth: .infinity, alignment: .leading).anchorPreference(key: ChipsPlace.self, value: .bounds) { $0 }
            sentence(texts, isWhole: !texts.isCompared).padding(.top, Spacing.s4)
            bars(texts, height: 160)
        } else if context.isFree {
            sentence(texts, isWhole: true)
        } else if context.isShort {
            let short = texts.short
            // Sin comparar es solo el total: un importe suelto. Comparado es una frase («5 % más»).
            if texts.isCompared { MainFigure(text: short.amount, context: context) } else { MainFigure(amount: texts.side.total, context: context) }
            Text(short.what).textStyle(.detalle).foregroundStyle(context.tone.text2).lineLimit(1).minimumScaleFactor(0.8)
            // Una barra por tramo. La frase ya dice lo que cuentan.
            ComparisonBars(groups: totals(texts), today: texts.comparison.today, place: "card")
                .foregroundStyle(context.tone.text2)
        } else {
            bars(texts, height: nil)
        }
    }

    private func sentence(_ texts: ComparisonTexts, isWhole: Bool) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(texts.headline).textStyle(.cuerpoFuerte)
            Text(isWhole ? texts.line : texts.ranges).textStyle(.detalle).foregroundStyle(context.tone.text2)
        }
        .lineLimit(context.isFree ? nil : 2)
        .multilineTextAlignment(.leading)
    }

    @ViewBuilder
    private func bars(_ texts: ComparisonTexts, height: CGFloat?) -> some View {
        ComparisonBars(groups: texts.groups, today: texts.comparison.today, place: "card")
            .foregroundStyle(context.tone.text2)
            .frame(height: context.isFree ? height : nil)
            .padding(.top, Spacing.s4)
            .overlay { spokenGroups(texts) }
        ComparisonLegend(texts: texts)
    }

    /// Las barras son un dibujo: esto es lo que lee VoiceOver de cada grupo.
    private func spokenGroups(_ texts: ComparisonTexts) -> some View {
        HStack(spacing: 0) {
            ForEach(texts.comparison.groups.indices, id: \.self) { Color.clear.accessibilityElement().accessibilityLabel(texts.spoken($0)) }
        }
    }

    private func totals(_ texts: ComparisonTexts) -> [ComparedGroup] {
        let side = texts.comparison.expense, legend = texts.legend
        let now = ComparedGroup(label: String(legend.right.prefix(3)), bars: [ComparedBar(kind: .expense, amount: side.total)])
        guard texts.isCompared else { return [now] }
        return [ComparedGroup(label: String(legend.left.prefix(3)), bars: [ComparedBar(kind: .previous, amount: side.previousTotal)]), now]
    }
}

/// Dónde van los botones del filtro dentro de la tarjeta.
private struct ChipsPlace: PreferenceKey {
    static let defaultValue: Anchor<CGRect>? = nil

    static func reduce(value: inout Anchor<CGRect>?, nextValue: () -> Anchor<CGRect>?) { value = value ?? nextValue() }
}
