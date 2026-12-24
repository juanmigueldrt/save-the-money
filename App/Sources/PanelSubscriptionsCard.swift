import SwiftUI
import STMCore
import STMUI

/// Suscripciones en el panel: en 1x1, el total y la más cara; en 2x1, las tres primeras; en 2x2, cinco con su cobro y el total.
struct SubscriptionsPanelCard: View {
    let context: CardContext
    let retry: () -> Void
    @Environment(PlanningModel.self) private var planning
    @Environment(FinanceModel.self) private var finance
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var adding = false

    var body: some View {
        // La hoja cuelga de aquí y no del aviso: al guardar, el aviso desaparece y se la llevaría a medias.
        VStack(spacing: 0) { card }
            .sheet(isPresented: $adding) { RecurringFormView(series: nil, initialKind: .subscription) }
    }

    @ViewBuilder private var card: some View {
        let title = WidgetKind.subscriptions.title
        switch SubscriptionList.state(planning) {
        case .loading:
            CardSkeleton(context: context, title: title)
        case .failed:
            CardMessage(context: context, kind: .subscriptions, text: String(localized: "No llegan tus suscripciones"),
                        detail: String(localized: "Revisa la conexión."), action: String(localized: "Reintentar"), isError: true, perform: retry)
        case .empty:
            CardMessage(context: context, kind: .subscriptions, text: String(localized: "Sin suscripciones"),
                        detail: String(localized: "Añade una y verás el total."), action: String(localized: "Añadir")) { adding = true }
        case .ready(let list):
            let isWide = context.size == .wide && !context.isFree && !list.ranking.isEmpty
            CardFrame(context: context, title: title, amount: isWide ? -list.monthly : nil) {
                if list.ranking.isEmpty {
                    startingLater(list.later)
                } else if context.isShort || context.isFree {
                    dearest(list)
                } else {
                    ranking(list)
                }
            }
        }
    }

    /// Solo hay de las que aún no han empezado: la primera, qué día empieza y cuántas más hay.
    @ViewBuilder private func startingLater(_ later: [Subscription]) -> some View {
        Spacer(minLength: 0)
        if let first = later.first {
            Text(first.series.trimmedName).textStyle(context.isShort ? .cuerpoFuerte : .encabezado).lineLimit(context.isFree ? nil : 2)
            Text(first.startText(on: planning.day)).textStyle(.detalle).foregroundStyle(context.tone.text2)
            if later.count > 1 { Text("y \(later.count - 1) más").textStyle(.detalle).foregroundStyle(context.tone.text2) }
        }
    }

    @ViewBuilder private func dearest(_ list: SubscriptionList) -> some View {
        SignedAmount(amount: -list.monthly, tone: context.tone, style: context.isFree ? .encabezado : .cifra, glyph: 11).minimumScaleFactor(0.4)
        Text("al mes · son \(list.ranking.count)").textStyle(.detalle).foregroundStyle(context.tone.text2)
        Spacer(minLength: 0)
        if let first = list.ranking.first {
            Text("La más cara").textStyle(.micro).foregroundStyle(context.tone.text2)
            let layout = context.isFree ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2)) : AnyLayout(HStackLayout(spacing: Spacing.s4))
            layout {
                Text(first.series.trimmedName).textStyle(.detalleFuerte).lineLimit(context.isFree ? nil : 1).frame(maxWidth: .infinity, alignment: .leading)
                SignedAmount(amount: -first.monthly, tone: context.tone, style: .detalleFuerte, glyph: 8).minimumScaleFactor(0.6).layoutPriority(1)
            }
        }
    }

    @ViewBuilder private func ranking(_ list: SubscriptionList) -> some View {
        let isLarge = context.size == .large
        // Con la letra algo más grande cabe una fila menos.
        let fitting = (isLarge ? 5 : 3) - (typeSize > .large ? 1 : 0)
        Spacer(minLength: 0)
        ForEach(Array(list.ranking.prefix(fitting).enumerated()), id: \.element.id) { row($1, position: $0 + 1, isLarge: isLarge) }
        if isLarge {
            Spacer(minLength: 0)
            CardDivider(tone: context.tone)
            HStack(spacing: Spacing.s8) {
                // El total suma también las que no caben.
                let more = list.ranking.count - fitting
                Text(more > 0 ? String(localized: "Total al mes") + " · " + String(localized: "y \(more) más") : String(localized: "Total al mes"))
                    .textStyle(.cuerpo).lineLimit(1).minimumScaleFactor(0.8).frame(maxWidth: .infinity, alignment: .leading)
                SignedAmount(amount: -list.monthly, tone: context.tone, style: .cifra, glyph: 11).minimumScaleFactor(0.5).layoutPriority(1)
            }
        }
    }

    private func row(_ item: Subscription, position: Int, isLarge: Bool) -> some View {
        HStack(spacing: Spacing.s8) {
            Text("\(position)").textStyle(.detalleFuerte).frame(width: 24, height: 24).background(context.tone.inner, in: Circle())
            if isLarge { Image(systemName: finance.systemImage(item.series)).font(.system(size: 16)).frame(width: 24).accessibilityHidden(true) }
            VStack(alignment: .leading, spacing: 0) {
                Text(item.series.trimmedName).textStyle(isLarge ? .cuerpoFuerte : .cuerpo)
                if isLarge { Text(item.detail(on: planning.day)).textStyle(.detalle).foregroundStyle(context.tone.text2) }
            }
            .lineLimit(1)
            .frame(maxWidth: .infinity, alignment: .leading)
            SignedAmount(amount: -item.monthly, tone: context.tone).minimumScaleFactor(0.5).layoutPriority(1)
        }
        .frame(minHeight: isLarge ? 40 : 28)
    }
}
