import SwiftUI
import STMCore
import STMUI

/// Pagos en el panel: el mes (2x2), la semana (2x1) o el próximo pago (1x1). Los círculos no crecen con la letra: con letra
/// grande, el próximo pago va en palabras.
struct PaymentsPanelCard: View {
    let context: CardContext
    let retry: () -> Void
    @Environment(PlanningModel.self) private var planning
    @Environment(UndoCenter.self) private var undo
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var adding = false

    var body: some View {
        VStack(spacing: 0) { card }
            .sheet(isPresented: $adding) { RecurringFormView(series: nil, initialKind: .essential) }
    }

    @ViewBuilder private var card: some View {
        switch PaymentsCardData.state(planning, returned: planning.returned(while: undo.signal)) {
        case .loading:
            CardSkeleton(context: context, title: WidgetKind.payments.title, shape: .days)
        case .failed:
            CardMessage(context: context, kind: .payments, text: String(localized: "No llegan tus pagos"),
                        detail: String(localized: "Revisa la conexión."), action: String(localized: "Reintentar"), isError: true, perform: retry)
        case .empty:
            CardMessage(context: context, kind: .payments, text: String(localized: "Sin pagos este mes"),
                        detail: String(localized: "Apunta el primero."), action: String(localized: "Añadir pago")) { adding = true }
        case .ready(let data) where context.isShort || context.isFree:
            CardFrame(context: context, title: String(localized: "Próximo pago")) { next(data) }
        case .ready(let data) where context.size == .large:
            CardFrame(context: context, title: WidgetKind.payments.title, detail: MonthKey(data.today).shortName.capitalized) { month(data) }
        case .ready(let data):
            CardFrame(context: context, title: String(localized: "Pagos de esta semana")) { week(data) }
        }
    }

    @ViewBuilder
    private func next(_ data: PaymentsCardData) -> some View {
        if let next = data.next {
            SignedAmount(amount: next.amount, tone: context.tone, style: context.isFree ? .encabezado : .cifra, glyph: 11).minimumScaleFactor(0.4)
            Text(verbatim: "\(next.series.trimmedName) · \(next.due.dueText(from: data.today).lowercased())")
                .textStyle(.detalle)
                .foregroundStyle(context.tone.text2)
                .lineLimit(context.isFree ? nil : 2)
        } else {
            Text("Nada por pagar").textStyle(.cuerpoFuerte)
        }
        Spacer(minLength: context.isFree ? Spacing.s8 : 0)
        if data.overdue > 0 { CardNote(systemImage: "exclamationmark.circle", text: String(localized: "\(data.overdue) vencidos")) }
        if context.isFree { total(data) }
    }

    @ViewBuilder
    private func week(_ data: PaymentsCardData) -> some View {
        let monday = data.today.startOfWeek
        PaymentDays(weeks: [(0..<7).map { monday.adding(days: $0) }], rowHeight: 38, today: data.today, tone: context.tone, mark: data.week.mark)
        Spacer(minLength: 0)
        HStack(spacing: Spacing.s8) {
            if let next = data.nextThisWeek {
                Text(verbatim: "\(next.series.trimmedName) · \(next.due.weekdayTitle.lowercased())").textStyle(.detalleFuerte).lineLimit(1)
                Spacer(minLength: 0)
                SignedAmount(amount: next.amount, tone: context.tone).layoutPriority(1)
            } else {
                Text("Nada por pagar esta semana").textStyle(.detalleFuerte)
            }
        }
    }

    @ViewBuilder
    private func month(_ data: PaymentsCardData) -> some View {
        let weeks = MonthKey(data.today).weeks
        let isTight = typeSize > .large
        PaymentDays(weeks: weeks, rowHeight: weeks.count > 5 ? (isTight ? 30 : 33) : (isTight ? 36 : 40), today: data.today, tone: context.tone,
                    mark: data.month.mark)
        Spacer(minLength: 0)
        PaymentLegend(tone: context.tone)
        total(data)
    }

    private func total(_ data: PaymentsCardData) -> some View {
        HStack(spacing: Spacing.s8) {
            Text("Por pagar").textStyle(.detalle).foregroundStyle(context.tone.text2)
            Spacer(minLength: 0)
            SignedAmount(amount: data.month.openTotal, tone: context.tone)
        }
    }
}

/// Qué quiere decir cada marca del mes.
private struct PaymentLegend: View {
    let tone: CardTone

    var body: some View {
        HStack(spacing: Spacing.s12) {
            item("Pagado") { Image(systemName: "checkmark").font(.system(size: 11, weight: .semibold)) }
            item("Vence") { Circle().fill(Palette.acento).frame(width: 10, height: 10) }
            item("Vencido") { Text(verbatim: "!").textStyle(.detalleFuerte) }
            item("Hoy") { Circle().strokeBorder(tone.text, lineWidth: 1.5).frame(width: 10, height: 10) }
        }
        .foregroundStyle(tone.text)
        .lineLimit(1)
        .minimumScaleFactor(0.8)
        .accessibilityHidden(true)
    }

    private func item(_ title: LocalizedStringKey, @ViewBuilder mark: () -> some View) -> some View {
        HStack(spacing: Spacing.s4) {
            mark()
            Text(title).textStyle(.micro)
        }
    }
}
