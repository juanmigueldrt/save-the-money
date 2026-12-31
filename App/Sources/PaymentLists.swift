import SwiftUI
import STMCore
import STMUI

extension Payments {
    /// Como se veían antes de devolver `returned` a «por pagar»: mientras se ve su aviso, sigue pagado en Pagos y en el panel, y no
    /// sale por pagar ni en su día ni en el nuevo (ORC-490).
    func holding(_ returned: ReturnedPayment?) -> Payments {
        guard let returned, all.contains(where: { returned.ids.contains($0.id) }) else { return self }
        var held = self
        held.all.removeAll { returned.ids.contains($0.id) }
        held.all.insert(returned.paid, at: held.all.firstIndex { $0.due > returned.paid.due } ?? held.all.endIndex)
        return held
    }
}

/// «Por pagar» y «Pagado» del mes y, aparte, lo que saldrá de tarjetas e inversiones: también es dinero que sale.
struct PaymentTotals: View {
    let payments: Payments
    let others: [CalendarPayment]
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let layout = typeSize >= .xxxLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: Spacing.s8)) : AnyLayout(HStackLayout(spacing: Spacing.s8))
        let out = others.reduce(Money.zero) { $0 + $1.amount }
        VStack(alignment: .leading, spacing: Spacing.s12) {
            layout {
                total("Por pagar", payments.openTotal).moneySpot(MoneyKeys.toPay)
                total("Pagado", payments.paidTotal).moneySpot(MoneyKeys.paid)
            }
            if out.minor != 0 {
                HStack(spacing: Spacing.s8) {
                    WholeWordsText("Aparte, tarjetas e inversiones").textStyle(.detalle).foregroundStyle(Palette.texto2)
                    Spacer(minLength: 0)
                    SignedAmount(amount: out, tone: .normal).layoutPriority(1)
                }
                .accessibilityElement(children: .combine)
            }
        }
        .padding(.horizontal, Spacing.s4)
    }

    private func total(_ label: LocalizedStringKey, _ amount: Money) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).textStyle(.detalle).foregroundStyle(Palette.texto2)
            SignedAmount(amount: amount, tone: .normal, style: .cifra, glyph: 11).minimumScaleFactor(0.5).rollingNumber(amount)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }
}

/// Lo que queda por pagar, lo demás que se espera y lo pagado.
struct PaymentLists: View {
    let payments: Payments
    let others: [CalendarPayment]
    /// El que se acaba de marcar: sigue entre los que quedan por pagar, aunque al pagarlo ya no sea de este mes.
    let recent: ScheduledPayment?
    /// El que se acaba de devolver a «por pagar»: sigue en «Pagado» mientras se ve su aviso (ORC-490).
    var returned: ReturnedPayment?
    let actions: PaymentActions
    let openDay: (CalendarDay) -> Void
    /// En Mac, el pago elegido con el ratón o las flechas.
    @State private var chosen: String?
    @FocusState private var isFocused: Bool

    var body: some View {
        #if os(macOS)
        VStack(alignment: .leading, spacing: Spacing.s12) {
            lists
            if !pending.isEmpty || !paid.isEmpty { PaymentNote(text: String(localized: "Espacio marca o desmarca el pago elegido. ⌘Z lo deshace.")) }
        }
        // Las listas son una sola parada del tabulador: con el foco, espacio marca o desmarca el elegido, Intro lo abre (como
        // dos clics) y las flechas pasan al de al lado.
        .focusable()
        .focused($isFocused)
        .focusEffectDisabled()
        .onChange(of: isFocused) { if isFocused, chosen == nil { chosen = pending.first?.id ?? paid.first?.id } }
        .onKeyPress(keys: [.space, .return, .upArrow, .downArrow], action: press)
        #else
        lists
        #endif
    }

    private var pending: [ScheduledPayment] { Self.split(payments, recent: recent, returned: returned).pending }

    private var paid: [ScheduledPayment] { Self.split(payments, recent: recent, returned: returned).paid }

    /// Lo que va en cada lista. El recién marcado no salta a «Pagado», ni el recién devuelto a «Por pagar», mientras se ve su aviso.
    static func split(_ payments: Payments, recent: ScheduledPayment?,
                      returned: ReturnedPayment?) -> (pending: [ScheduledPayment], paid: [ScheduledPayment]) {
        let order: (ScheduledPayment, ScheduledPayment) -> Bool = { ($0.due, $0.amount.minor) < ($1.due, $1.amount.minor) }
        let payments = payments.holding(returned)
        let kept = recent.map { $0.isExpense ? [$0] : [] } ?? []
        let pending = (payments.open + kept).sorted(by: order)
        let paid = payments.paid.filter { $0.id != recent?.id }
        return (pending, paid.sorted(by: order))
    }

    @ViewBuilder private var lists: some View {
        let pending = pending, paid = paid
        let expected = payments.income.map {
            CalendarPayment(day: $0.due, title: $0.series.trimmedName, source: .income, amount: $0.amount, originId: $0.series.id)
        } + others
        if pending.isEmpty, paid.isEmpty {
            PaymentNote(text: String(localized: "Sin pagos este mes"))
        } else {
            section("Por pagar") {
                if pending.isEmpty { Text("Nada por pagar").textStyle(.cuerpo).foregroundStyle(Palette.texto2).padding(.bottom, Spacing.s8) }
                rows(pending)
            }
        }
        if !expected.isEmpty {
            section("También previsto") {
                let sorted = expected.sorted { $0.day < $1.day }
                ForEach(sorted) { item in
                    if item.id != sorted.first?.id { Divider().overlay(Palette.borde) }
                    Button { openDay(item.day) } label: { ExpectedRow(payment: item, showsDay: true) }.buttonStyle(.plain)
                }
            }
        }
        if !paid.isEmpty { section("Pagado") { rows(paid) } }
    }

    private func rows(_ list: [ScheduledPayment]) -> some View {
        ForEach(list) { payment in
            if payment.id != list.first?.id { Divider().overlay(Palette.borde) }
            PaymentRow(payment: payment, actions: actions)
                #if os(macOS)
                .modifier(ChosenRow(isChosen: chosen == payment.id, isFocused: isFocused))
                .onTapGesture {
                    chosen = payment.id
                    // Pulsar ya da el foco; ponerlo dos veces lo quita.
                    if !isFocused { isFocused = true }
                }
                .simultaneousGesture(TapGesture(count: 2).onEnded { actions.open(payment) })
                #endif
        }
    }

    #if os(macOS)
    private func press(_ press: KeyPress) -> KeyPress.Result {
        let list = pending + paid
        guard let index = list.firstIndex(where: { $0.id == chosen }) else { return .ignored }
        switch press.key {
        case .space: if actions.canToggle(list[index]) { actions.toggle(list[index]) }
        case .return: actions.open(list[index])
        default:
            let next = index + (press.key == .upArrow ? -1 : 1)
            guard list.indices.contains(next) else { return .ignored }
            chosen = list[next].id
        }
        return .handled
    }
    #endif

    private func section(_ title: LocalizedStringKey, @ViewBuilder content: () -> some View) -> some View {
        PaymentSection(title: title, content: content)
    }
}

/// Una lista con su título dentro de una tarjeta.
struct PaymentSection<Content: View>: View {
    let title: LocalizedStringKey
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title).textStyle(.cabecera).padding(.bottom, Spacing.s4).accessibilityAddTraits(.isHeader)
            content
        }
        .foregroundStyle(Palette.texto)
        .card()
    }
}

struct PaymentNote: View {
    let text: String

    var body: some View {
        Text(text).textStyle(.detalle).foregroundStyle(Palette.texto2).padding(.horizontal, Spacing.s4)
    }
}

/// Un pago con su casilla. Con letra grande, el importe y el estado bajan para no cortar el nombre.
struct PaymentRow: View {
    let payment: ScheduledPayment
    let actions: PaymentActions
    @Environment(FinanceModel.self) private var finance
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        HStack(spacing: Spacing.s4) {
            PaidCheck(payment: payment, isWorking: actions.working == payment.id,
                      toggle: actions.canToggle(payment) ? { actions.toggle(payment) } : nil)
            #if os(macOS)
            info
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isButton)
                .accessibilityAction { actions.open(payment) }
            #else
            Button { actions.open(payment) } label: { info }.buttonStyle(.plain)
            #endif
        }
        .frame(minHeight: 60)
    }

    private var info: some View {
        let isLarge = typeSize >= .xxxLarge
        return HStack(spacing: Spacing.s8) {
            #if os(macOS)
            PaymentIcon(series: payment.series, side: 36)
            #endif
            VStack(alignment: .leading, spacing: 2) {
                Text(payment.series.trimmedName).textStyle(.cuerpoFuerte).lineLimit(isLarge ? nil : 1)
                Text(dayText).textStyle(.detalle).foregroundStyle(Palette.texto2)
                if isLarge {
                    SignedAmount(amount: payment.amount, tone: .normal).minimumScaleFactor(0.5)
                    PaymentStatusTag(status: payment.status, text: statusText)
                }
            }
            Spacer(minLength: 0)
            if !isLarge { trailing.fixedSize() }
        }
        .padding(.vertical, Spacing.s8)
        .contentShape(Rectangle())
    }

    private var trailing: some View {
        #if os(macOS)
        HStack(spacing: Spacing.s12) {
            PaymentStatusTag(status: payment.status, text: statusText)
            SignedAmount(amount: payment.amount, tone: .normal).frame(minWidth: 88, alignment: .trailing)
        }
        #else
        VStack(alignment: .trailing, spacing: Spacing.s4) {
            SignedAmount(amount: payment.amount, tone: .normal)
            PaymentStatusTag(status: payment.status, text: statusText)
        }
        #endif
    }

    /// «Cobrado» en un ingreso ya cobrado.
    private var statusText: String? { payment.status == .paid && !payment.isExpense ? String(localized: "Cobrado") : nil }

    /// "Miércoles 23" o, si no es de este mes, "18 de noviembre". Pagado, con qué: "Viernes 18 · con Floristería El Patio" (ORC-490).
    private var dayText: String {
        let due = payment.due
        let day = MonthKey(due) == MonthKey(actions.today) ? due.weekdayTitle
            : due.year == actions.today.year ? due.longTitle : "\(due.longTitle) de \(due.year)"
        guard payment.status == .paid, let charge = payment.charge else { return day }
        return PaidText(series: payment.series, charge: charge, today: actions.today)
            .row(day: day, movement: finance.recent.first { $0.id == charge.transactionId })
    }
}

#if os(macOS)
/// La fila elegida en Mac: relleno y, si el teclado está en la lista, el anillo de foco.
struct ChosenRow: ViewModifier {
    let isChosen: Bool
    let isFocused: Bool

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: Radius.interior, style: .continuous)
        content
            .background {
                if isChosen { shape.fill(Palette.relleno).strokeBorder(isFocused ? Palette.foco : .clear, lineWidth: 2).padding(.horizontal, -Spacing.s8) }
            }
            .contentShape(shape)
    }
}
#endif

/// Un ingreso, un cargo de tarjeta o una aportación: aquí no se marca.
struct ExpectedRow: View {
    let payment: CalendarPayment
    let showsDay: Bool
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let isLarge = typeSize >= .xxxLarge
        HStack(spacing: Spacing.s8) {
            VStack(alignment: .leading, spacing: 2) {
                Text(payment.title).textStyle(.cuerpoFuerte)
                Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
                if isLarge { SignedAmount(amount: payment.amount, tone: .normal).minimumScaleFactor(0.5) }
            }
            Spacer(minLength: 0)
            if !isLarge { SignedAmount(amount: payment.amount, tone: .normal).layoutPriority(1) }
        }
        .foregroundStyle(Palette.texto)
        .padding(.vertical, Spacing.s8)
        .frame(minHeight: 52)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }

    private var detail: String {
        [showsDay ? payment.day.weekdayTitle : nil, payment.source.title, payment.isEstimate ? String(localized: "estimado") : nil]
            .compactMap { $0 }.joined(separator: " · ")
    }
}

/// «Marcar como pagado»: 32 a la vista y 44 de zona táctil. Al marcarla, la lima crece desde el centro.
private struct PaidCheck: View {
    let payment: ScheduledPayment
    let isWorking: Bool
    /// Nil si no se puede marcar ni desmarcar.
    let toggle: (() -> Void)?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        if let toggle {
            Button(action: toggle) { circle }
                .buttonStyle(.plain)
                .accessibilityLabel(isPaid ? "Desmarcar \(name)" : "Marcar \(name) como pagado")
        } else {
            circle.accessibilityHidden(true)
        }
    }

    private var isPaid: Bool { payment.status == .paid }
    private var name: String { payment.series.trimmedName }

    private var circle: some View {
        ZStack {
            Circle().fill(Palette.lima).scaleEffect(isPaid ? 1 : 0)
            Circle().strokeBorder(isPaid ? Palette.texto : Palette.bordeControl, lineWidth: 1.5)
            if isWorking {
                ProgressView().controlSize(.small)
            } else if isPaid {
                Image(systemName: "checkmark").font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.sobreLima)
            }
        }
        .frame(width: 32, height: 32)
        .frame(width: ControlSize.hitTarget, height: ControlSize.hitTarget)
        .contentShape(Rectangle())
        .animation(reduceMotion ? nil : .easeOut(duration: 0.22), value: isPaid)
    }
}

/// El estado de un pago: icono y palabra, el color solo acompaña. `text` cambia la palabra.
struct PaymentStatusTag: View {
    let status: PaymentStatus
    var text: String?

    var body: some View {
        StatusTag(systemImage: systemImage, text: text ?? title, foreground: foreground, fill: fill, hasBorder: status == .paid)
    }

    private var title: String {
        switch status {
        case .paid: String(localized: "Pagado")
        case .due: String(localized: "Vence")
        case .overdue: String(localized: "Vencido")
        case .scheduled: String(localized: "Programado")
        case .past: String(localized: "Sin confirmar")
        }
    }

    private var systemImage: String {
        switch status {
        case .paid: "checkmark"
        case .due: "clock"
        case .overdue: "exclamationmark.circle"
        case .scheduled, .past: "calendar"
        }
    }

    private var foreground: Color {
        switch status {
        case .paid: Palette.sobreLima
        case .overdue: Palette.error
        case .due, .scheduled, .past: Palette.texto
        }
    }

    private var fill: Color {
        switch status {
        case .paid: Palette.lima
        case .due: Palette.acentoSuave
        case .overdue: Palette.errorSuave
        case .scheduled, .past: Palette.relleno
        }
    }
}

/// Una etiqueta de estado. La lima no llega a 3:1 sobre blanco: lleva borde.
struct StatusTag: View {
    let systemImage: String
    let text: String
    let foreground: Color
    let fill: Color
    var hasBorder = false

    var body: some View {
        HStack(spacing: Spacing.s4) {
            Image(systemName: systemImage).accessibilityHidden(true)
            Text(text)
        }
        .textStyle(.detalleFuerte)
        .foregroundStyle(foreground)
        .padding(.horizontal, Spacing.s8)
        .padding(.vertical, Spacing.s4)
        .background(fill, in: Capsule())
        .overlay { if hasBorder { Capsule().strokeBorder(Palette.texto, lineWidth: 1) } }
    }
}

/// El icono de un pago fijo en su círculo.
struct PaymentIcon: View {
    let series: RecurringSeries
    let side: CGFloat
    @Environment(FinanceModel.self) private var finance

    var body: some View {
        Image(systemName: finance.systemImage(series))
            .font(.system(size: side * 0.42))
            .foregroundStyle(Palette.texto)
            .frame(width: side, height: side)
            .background(Palette.relleno, in: Circle())
            .accessibilityHidden(true)
    }
}
