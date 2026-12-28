import SwiftUI
import STMCore
import STMUI

/// Ahorro en el panel: en 1x1, una meta; en 2x1, dos; en 2x2, además la junta de bote común y lo próximo que toca.
struct SavingsPanelCard: View {
    let context: CardContext
    let retry: () -> Void
    @Environment(PlanningModel.self) private var planning
    @Environment(CircleModel.self) private var circles
    @State private var adding = false

    var body: some View {
        // La hoja cuelga de aquí y no del aviso: al guardar, el aviso desaparece y se la llevaría a medias.
        VStack(spacing: 0) { card }
            .sheet(isPresented: $adding) { GoalFormView(goal: nil) }
    }

    @ViewBuilder private var card: some View {
        switch SavingsCardData.state(planning, circles: circles) {
        case .loading:
            CardSkeleton(context: context, title: WidgetKind.savings.title)
        case .failed:
            CardMessage(context: context, kind: .savings, text: String(localized: "No llegan tus metas"), detail: String(localized: "Revisa la conexión."),
                        action: String(localized: "Reintentar"), isError: true, perform: retry)
        case .empty:
            CardMessage(context: context, kind: .savings, text: String(localized: "Sin metas"), detail: String(localized: "Pon un objetivo."),
                        action: String(localized: "Crear meta")) { adding = true }
        case .ready(let data):
            // Con una sola, su nombre es el título.
            if let goal = data.goals.first, context.isShort || (context.isFree && context.size != .large) {
                CardFrame(context: context, title: goal.goal.trimmedName, systemImage: goal.goal.systemImage) { single(goal) }
            } else {
                CardFrame(context: context, title: WidgetKind.savings.title) { list(data) }
            }
        }
    }

    @ViewBuilder private func single(_ item: GoalProgress) -> some View {
        Text("\(item.percent) %").numberStyle(context.isFree ? .encabezado : .cifra)
        Spacer(minLength: 0)
        BlockBar(fraction: item.fraction, count: 5, height: context.isFree ? 32 : 28)
        Text(item.saved.outOf(item.goal.target)).textStyle(.detalle).foregroundStyle(context.tone.text2).lineLimit(context.isFree ? nil : 1)
            .minimumScaleFactor(0.7)
    }

    @ViewBuilder private func list(_ data: SavingsCardData) -> some View {
        let isLarge = context.size == .large
        if !isLarge { Spacer(minLength: 0) }
        VStack(spacing: isLarge ? Spacing.s12 : Spacing.s8) { ForEach(data.goals.prefix(2), content: row) }
        if isLarge {
            if let pot = data.pot {
                CardDivider(tone: context.tone)
                Label("Junta · \(pot.circle.trimmedName)", systemImage: "person.2").textStyle(.cuerpoFuerte).lineLimit(context.isFree ? nil : 1)
                Text("Has puesto \(pot.put.outOf(pot.target))").textStyle(.detalle).foregroundStyle(context.tone.text2).lineLimit(context.isFree ? nil : 1)
                CardBar(fraction: pot.fraction, fill: Palette.lima, tone: context.tone)
            }
            Spacer(minLength: 0)
            if let next = data.pot?.nextText ?? monthlyText(data) { CardLine(systemImage: "calendar", text: next, context: context, isStrong: true) }
        }
    }

    private func monthlyText(_ data: SavingsCardData) -> String? {
        data.monthly.minor > 0 ? String(localized: "Aportas \(data.monthly.formatted()) al mes") : nil
    }

    private func row(_ item: GoalProgress) -> some View {
        let layout = context.isFree ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2)) : AnyLayout(HStackLayout(spacing: Spacing.s8))
        return VStack(alignment: .leading, spacing: Spacing.s4) {
            layout {
                Label(item.goal.trimmedName, systemImage: item.goal.systemImage).textStyle(.cuerpoFuerte).lineLimit(context.isFree ? nil : 1)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Text(item.saved.outOf(item.goal.target)).textStyle(.detalle).foregroundStyle(context.tone.text2).lineLimit(1).layoutPriority(1)
            }
            CardBar(fraction: item.fraction, fill: Palette.lima, tone: context.tone)
        }
    }
}

/// Una línea con su icono delante.
private struct CardLine: View {
    let systemImage: String
    let text: String
    let context: CardContext
    var isStrong = false

    var body: some View {
        HStack(spacing: Spacing.s8) {
            Image(systemName: systemImage).frame(width: 20).accessibilityHidden(true)
            Text(text).lineLimit(context.isFree ? nil : 1).minimumScaleFactor(context.isFree ? 1 : 0.8)
        }
        .textStyle(isStrong ? .detalleFuerte : .detalle)
        .frame(minHeight: 28)
    }
}

/// Una junta en el panel: en un bote común, la parte propia, nunca el bote entero; por turnos, cuándo se cobra y por dónde va.
/// En 2x2, además, el aporte que toca.
struct CirclePanelCard: View {
    let kind: CircleKind
    let context: CardContext
    let retry: () -> Void
    @Environment(CircleModel.self) private var circles
    @State private var adding = false
    @State private var contributing: SavingsCircle?

    private var widget: WidgetKind { kind == .pot ? .savingsPot : .savingsTurns }

    var body: some View {
        VStack(spacing: 0) { card }
            .sheet(isPresented: $adding) { CircleFormView(circle: nil, kind: kind) }
            .sheet(item: $contributing) { CircleContributionView(circle: $0) }
    }

    @ViewBuilder private var card: some View {
        switch CircleProgress.state(circles, kind: kind) {
        case .loading:
            CardSkeleton(context: context, title: widget.title)
        case .failed:
            CardMessage(context: context, kind: widget, text: circles.failure.text, detail: circles.failure.detail,
                        action: String(localized: "Reintentar"), isError: true, perform: retry)
        case .empty:
            CardMessage(context: context, kind: widget, text: String(localized: "Sin juntas"),
                        detail: kind == .pot ? String(localized: "Apunta lo que pones.") : String(localized: "Cada mes cobra una persona."),
                        action: String(localized: "Crear junta")) { adding = true }
        case .ready(let item):
            let canContribute = context.size == .large && (kind == .pot ? !item.isComplete : item.due.minor > 0)
            CardFrame(context: context, title: item.circle.trimmedName, systemImage: context.isShort ? item.circle.systemImage : nil) {
                if kind == .pot { pot(item) } else { turns(item) }
                if canContribute {
                    // El sitio del botón de encima.
                    contributeLabel(item).textStyle(.detalleFuerte).padding(.horizontal, Spacing.s16).frame(minHeight: ControlSize.hitTarget).hidden()
                }
            }
            // Encima y no dentro: toda la tarjeta es un botón.
            .overlay(alignment: .bottom) {
                if canContribute {
                    Button { contributing = item.circle } label: { contributeLabel(item) }
                        .buttonStyle(PillButtonStyle.secondary)
                        .disabled(context.isEditing)
                        .padding(Spacing.s16)
                }
            }
        }
    }

    private func contributeLabel(_ item: CircleProgress) -> some View { Text(item.contributeTitle).frame(maxWidth: .infinity) }

    private func detail(_ text: String) -> some View {
        Text(text).textStyle(.detalle).foregroundStyle(context.tone.text2).lineLimit(context.isFree ? nil : 1).minimumScaleFactor(context.isFree ? 1 : 0.8)
    }

    // MARK: Bote común

    @ViewBuilder private func pot(_ item: CircleProgress) -> some View {
        let put = item.put.formatted(), partOf = String(localized: "tu parte, de \(item.target.short)")
        switch context.size {
        case .large:
            detail(String(localized: "Tu parte"))
            Text(put).textStyle(context.isFree ? .encabezado : .cifraGrande).lineLimit(1).minimumScaleFactor(0.4)
            BlockBar(fraction: item.fraction, height: 28)
            detail(item.isComplete ? String(localized: "Ya has puesto tu parte")
                                   : String(localized: "Te quedan \(item.remaining.formatted()) de \(item.target.formatted())"))
            CardDivider(tone: context.tone)
            if let last = item.contributions.first {
                CardLine(systemImage: "checkmark.circle", text: String(localized: "Tu último aporte: \(last.amount.formatted()) el \(last.madeOn.nearText(from: item.today))"),
                         context: context)
            }
            if let next = item.nextText { CardLine(systemImage: "calendar", text: next, context: context, isStrong: true) }
            Spacer(minLength: 0)
        case .small, .wide:
            if !context.isShort, !context.isFree { Spacer(minLength: 0) }
            Text(put).textStyle(context.isFree ? .encabezado : .cifra).lineLimit(1).minimumScaleFactor(0.4)
            if context.isShort || context.isFree {
                detail(partOf)
                Spacer(minLength: 0)
                BlockBar(fraction: item.fraction, count: 5, height: 28)
            } else {
                BlockBar(fraction: item.fraction, height: 28)
                HStack(spacing: Spacing.s8) {
                    detail(partOf).frame(maxWidth: .infinity, alignment: .leading)
                    Text("\(item.percent) %").numberStyle(.detalleFuerte)
                }
            }
        }
    }

    // MARK: Por turnos

    @ViewBuilder private func turns(_ item: CircleProgress) -> some View {
        switch context.size {
        case .large:
            detail(item.stage)
            TurnRow(item: item, fitting: context.isFree ? 3 : 5, side: 40)
            CardDivider(tone: context.tone)
            fact(item.payoutText, item.circle.payoutReceivedOn.map { String(localized: "Recibido: \($0.title(from: item.today).lowercased())") }
                 ?? item.myDay.map { String(localized: "El \($0.longTitle)") }) { SignedAmount(amount: item.payout, tone: context.tone, style: .cifra, glyph: 11) }
            if item.currentTurn > 0, !item.isComplete {
                CardDivider(tone: context.tone)
                fact(item.dueTitle, dueState(item)) { SignedAmount(amount: -item.dueAmount, tone: context.tone) }
            }
            Spacer(minLength: 0)
        case .small, .wide:
            if context.isShort || context.isFree {
                detail(item.payoutText)
                SignedAmount(amount: item.payout, tone: context.tone, style: context.isFree ? .encabezado : .cifra, glyph: 11).minimumScaleFactor(0.4)
                Spacer(minLength: 0)
                // Con la letra grande los círculos no caben: lo mismo va en palabras.
                if context.isFree { detail(item.stage) } else { TurnRow(item: item, side: 24, caption: .none) }
            } else {
                Spacer(minLength: 0)
                TurnRow(item: item)
                Spacer(minLength: 0)
                HStack(spacing: Spacing.s8) {
                    Text(item.payoutText).textStyle(.detalleFuerte).lineLimit(1).minimumScaleFactor(0.8).frame(maxWidth: .infinity, alignment: .leading)
                    SignedAmount(amount: item.payout, tone: context.tone).layoutPriority(1)
                }
            }
        }
    }

    private func dueState(_ item: CircleProgress) -> String? {
        if item.due.minor == 0 { return String(localized: "Aportado") }
        return item.late.minor > 0 ? String(localized: "Atrasado") : item.dueDetail
    }

    private func fact(_ title: String, _ text: String?, @ViewBuilder amount: () -> some View) -> some View {
        let layout = context.isFree ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2)) : AnyLayout(HStackLayout(spacing: Spacing.s8))
        return layout {
            VStack(alignment: .leading, spacing: 0) {
                Text(title).textStyle(.cuerpoFuerte).lineLimit(context.isFree ? nil : 1).minimumScaleFactor(context.isFree ? 1 : 0.8)
                if let text { detail(text) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            amount().minimumScaleFactor(0.5).layoutPriority(1)
        }
        .frame(minHeight: 40)
    }
}
