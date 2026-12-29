import SwiftUI
import STMCore
import STMUI

/// Los días de un mes o una semana con lo que pasa en cada uno: los usan Pagos y su tarjeta del panel. Sin `select` es un
/// dibujo y VoiceOver no lo lee. Los números no crecen más de lo que cabe en su círculo: lo que dicen está también, en letra
/// grande, en las listas.
struct PaymentDays: View {
    /// De lunes a domingo; nil en los huecos.
    let weeks: [[CalendarDay?]]
    let rowHeight: CGFloat
    let today: CalendarDay
    let tone: CardTone
    var selected: CalendarDay?
    var select: ((CalendarDay) -> Void)?
    let mark: (CalendarDay) -> DayMark

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                ForEach(["L", "M", "X", "J", "V", "S", "D"], id: \.self) { initial in
                    Text(verbatim: initial).textStyle(.micro).foregroundStyle(tone.text2).frame(maxWidth: .infinity)
                }
            }
            .accessibilityHidden(true)
            ForEach(Array(weeks.enumerated()), id: \.offset) { _, week in
                HStack(spacing: 0) {
                    ForEach(Array(week.enumerated()), id: \.offset) { _, day in
                        cell(day).frame(maxWidth: .infinity, minHeight: rowHeight, maxHeight: rowHeight)
                    }
                }
            }
        }
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        .accessibilityHidden(select == nil)
    }

    @ViewBuilder
    private func cell(_ day: CalendarDay?) -> some View {
        if let day {
            let mark = mark(day)
            let circle = DayCircle(day: day, mark: mark, isToday: day == today, isSelected: day == selected, tone: tone)
                .frame(width: min(rowHeight - 4, 36), height: min(rowHeight - 4, 36))
            if let select {
                Button { select(day) } label: {
                    circle.frame(maxWidth: .infinity, maxHeight: .infinity).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel([day.weekdayTitle, day == today ? String(localized: "hoy") : nil, mark.spoken].compactMap { $0 }.joined(separator: ", "))
                .accessibilityAddTraits(day == selected ? .isSelected : [])
            } else {
                circle
            }
        } else {
            Color.clear
        }
    }
}

private struct DayCircle: View {
    let day: CalendarDay
    let mark: DayMark
    let isToday: Bool
    let isSelected: Bool
    let tone: CardTone

    var body: some View {
        ZStack {
            Circle().fill(fill).strokeBorder(border.color, lineWidth: border.width)
            if mark == .paid, !isSelected {
                Image(systemName: "checkmark").font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.sobreLima)
            } else {
                Text(verbatim: "\(day.day)" + (mark == .overdue && !isSelected ? "!" : ""))
                    .numberStyle(isSelected || isToday || mark == .due || mark == .overdue ? .detalleFuerte : .detalle)
                    .foregroundStyle(text)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
            }
        }
        .overlay(alignment: .bottom) {
            if mark == .other { Circle().fill(text).frame(width: 4, height: 4).padding(.bottom, 3) }
        }
    }

    private var text: Color {
        if isSelected { return tone.fill }
        return switch mark {
        case .due: Palette.sobreAcento
        case .overdue: Palette.error
        default: tone.text
        }
    }

    private var fill: Color {
        if isSelected { return tone.text }
        return switch mark {
        case .paid: Palette.lima
        case .due: Palette.acento
        case .overdue: Palette.errorSuave
        case .none, .other: .clear
        }
    }

    private var border: (color: Color, width: CGFloat) {
        if isSelected { return (.clear, 0) }
        if mark == .overdue { return (Palette.error, 2) }
        if isToday { return (tone.text, 2) }
        return mark == .paid || mark == .due ? (tone.text, 1) : (.clear, 0)
    }
}

private extension DayMark {
    /// Lo que lee VoiceOver.
    var spoken: String? {
        switch self {
        case .none: nil
        case .other: String(localized: "hay algo previsto")
        case .paid: String(localized: "Pagado")
        case .due: String(localized: "Vence")
        case .overdue: String(localized: "Vencido")
        }
    }
}

extension CalendarDay {
    /// «Hoy», «Mañana», «En 5 días», «Venció ayer»…
    func dueText(from today: CalendarDay) -> String {
        switch today.days(until: self) {
        case 0: String(localized: "Hoy")
        case 1: String(localized: "Mañana")
        case -1: String(localized: "Venció ayer")
        case let days where days > 0: String(localized: "En \(days) días")
        case let days: String(localized: "Venció hace \(-days) días")
        }
    }
}
