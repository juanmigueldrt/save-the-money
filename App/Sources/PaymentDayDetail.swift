import SwiftUI
import STMCore
import STMUI

/// El desglose de un día: cada pago con sus acciones y, debajo, lo demás que se espera.
struct PaymentDayDetail: View {
    let day: CalendarDay
    let payments: Payments
    let others: [CalendarPayment]
    let actions: PaymentActions

    var body: some View {
        let mine = payments.on(day)
        WholeWordsText(day.weekdayTitle).textStyle(.encabezado).foregroundStyle(Palette.texto).padding(.horizontal, Spacing.s4)
            .accessibilityAddTraits(.isHeader)
        if mine.isEmpty, others.isEmpty { PaymentNote(text: String(localized: "Sin pagos este día")) }
        ForEach(mine) { PaymentCard(payment: $0, actions: actions) }
        if !others.isEmpty {
            PaymentSection(title: "También previsto") {
                ForEach(others) { item in
                    if item.id != others.first?.id { Divider().overlay(Palette.borde) }
                    ExpectedRow(payment: item, showsDay: false)
                }
            }
        }
    }
}

private struct PaymentCard: View {
    let payment: ScheduledPayment
    let actions: PaymentActions
    @Environment(FinanceModel.self) private var finance
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let isLarge = typeSize >= .xxxLarge
        VStack(alignment: .leading, spacing: Spacing.s12) {
            HStack(spacing: Spacing.s12) {
                PaymentIcon(series: payment.series, side: 48)
                VStack(alignment: .leading, spacing: 2) {
                    Text(payment.series.trimmedName).textStyle(.cuerpoFuerte)
                    Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
                }
                Spacer(minLength: 0)
                if !isLarge { status.fixedSize() }
            }
            if isLarge { status }
            SignedAmount(amount: payment.amount, tone: .normal, style: .cifraGrande, glyph: 13).minimumScaleFactor(0.4)
            if actions.canToggle(payment), payment.isOpen {
                Button { actions.toggle(payment) } label: {
                    Label(payment.isExpense ? "Marcar como pagado" : "Marcar como cobrado", systemImage: "checkmark")
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(actions.working != nil)
            } else if payment.status == .paid, let charge = payment.charge {
                PaidWithBox(text: PaidText(series: payment.series, charge: charge, today: actions.today),
                            movement: finance.recent.first { $0.id == charge.transactionId }) { actions.open(payment) }
            }
            ButtonPair {
                Button { actions.edit(payment.series) } label: { WholeWordsText(changeText) }.buttonStyle(SecondaryButtonStyle())
                if payment.isOpen { reminder }
            }
        }
        .foregroundStyle(Palette.texto)
        .card()
    }

    private var status: some View {
        PaymentStatusTag(status: payment.status, text: payment.isOpen ? payment.due.dueText(from: actions.today)
                            : payment.status == .paid && !payment.isExpense ? String(localized: "Cobrado") : nil)
    }

    /// Pagado, «Cambiar el pago» o «Cambiar el ingreso» (ORC-490).
    private var changeText: String {
        guard payment.status == .paid, let charge = payment.charge else { return String(localized: "Cambiar") }
        return PaidText(series: payment.series, charge: charge).change
    }

    /// «Cada mes · Cuenta nómina».
    private var detail: String {
        [payment.series.frequencyTitle, payment.series.accountId.flatMap { finance.account($0)?.name }].compactMap { $0 }.joined(separator: " · ")
    }

    private var reminder: some View {
        let current = payment.series.remindDaysBefore
        let options: [Int?] = [nil, 0, 1, 2, 3, 7]
        return Menu {
            Picker("Recordarme", selection: Binding { current } set: { actions.remind(payment.series, $0) }) {
                ForEach(options.contains(current) ? options : options + [current], id: \.self) { days in
                    Text(days.map(RecurringSeries.reminderText) ?? String(localized: "No avisarme")).tag(days)
                }
            }
            .pickerStyle(.inline)
        } label: {
            WholeWordsText("Recordarme")
        }
        .menuStyle(.button)
        .menuIndicator(.hidden)
        .buttonStyle(SecondaryButtonStyle())
        .disabled(actions.working != nil)
    }
}
