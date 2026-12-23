import Foundation

// Qué pasa con cada pago fijo de un mes o una semana: pagado, por pagar o vencido (docs/decisiones/pagos.md).

public enum PaymentStatus: String, Sendable {
    /// Confirmado: tiene su movimiento.
    case paid
    /// Vence hoy o en los próximos días (`PaymentSchedule.soonDays`).
    case due
    /// Vence más adelante.
    case scheduled
    /// Su día pasó y nadie lo ha confirmado.
    case overdue
    /// Su día pasó, pero no se le pide confirmación: no se sabe si se pagó.
    case past
}

/// Lo que se marca en un día del calendario.
public enum DayMark: String, Sendable {
    case none, other, paid, due, overdue
}

/// Un cargo de un pago fijo en su día.
public struct ScheduledPayment: Identifiable, Hashable, Sendable {
    public var series: RecurringSeries
    public var due: CalendarDay
    /// Con signo: negativo si sale dinero.
    public var amount: Money
    public var status: PaymentStatus
    /// Su fila en el servidor, si ya la tiene.
    public var charge: RecurringCharge?

    public var id: String { "\(series.id.uuidString)|\(due.iso)" }
    public var isExpense: Bool { series.kind != .income }
    /// Se puede marcar como pagado (o cobrado).
    public var isOpen: Bool { [.due, .scheduled, .overdue].contains(status) }
}

public struct PaymentSchedule {
    /// Hasta cuántos días antes un pago deja de ser «Programado» y pasa a «Vence».
    public static let soonDays = 6

    private struct Key: Hashable {
        var series: UUID
        var due: CalendarDay
    }

    private let series: [RecurringSeries]
    private let charges: [RecurringCharge]
    private let today: CalendarDay
    private let byId: [UUID: RecurringSeries]
    private let stored: Set<Key>

    public init(series: [RecurringSeries], charges: [RecurringCharge], today: CalendarDay) {
        self.series = series
        self.charges = charges
        self.today = today
        byId = Dictionary(series.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        stored = Set(charges.map { Key(series: $0.seriesId, due: $0.dueOn) })
    }

    /// Los cargos entre dos fechas, ambas incluidas, por día, de mayor a menor gasto y por nombre. Un cargo ya apuntado
    /// manda sobre lo previsto: vale su importe y sale aunque el pago fijo se archivara o cambiara después. Los saltados
    /// no salen.
    public func payments(from start: CalendarDay, through end: CalendarDay) -> [ScheduledPayment] {
        let known = charges.compactMap { charge -> ScheduledPayment? in
            guard charge.status != .skipped, charge.dueOn >= start, charge.dueOn <= end, let item = byId[charge.seriesId] else { return nil }
            return ScheduledPayment(series: item, due: charge.dueOn, amount: charge.amount, status: status(item, charge.dueOn, charge), charge: charge)
        }
        let expected = series.filter { !$0.isArchived }.flatMap { item in
            item.occurrences(from: start, through: end).filter { !stored.contains(Key(series: item.id, due: $0)) }.map { due in
                ScheduledPayment(series: item, due: due, amount: UpcomingCharge(series: item, due: due).signedAmount, status: status(item, due, nil))
            }
        }
        return (known + expected).sorted {
            ($0.due, $0.amount.minor, $0.series.trimmedName) < ($1.due, $1.amount.minor, $1.series.trimmedName)
        }
    }

    private func status(_ item: RecurringSeries, _ due: CalendarDay, _ charge: RecurringCharge?) -> PaymentStatus {
        if charge?.status == .confirmed { return .paid }
        if due < today { return charge != nil || PendingCharges.asks(item, due: due, today: today) ? .overdue : .past }
        return due > today.adding(days: Self.soonDays) ? .scheduled : .due
    }

    /// Los gastos vencidos de antes de `day`.
    private func overdue(before day: CalendarDay) -> [ScheduledPayment] {
        let first = charges.filter(\.isPending).map(\.dueOn).min() ?? day
        return payments(from: min(first, today.adding(days: -PendingCharges.lookbackDays)), through: day.adding(days: -1))
            .filter { $0.isExpense && $0.status == .overdue }
    }

    /// Todo lo vencido hasta hoy.
    public var overdue: [ScheduledPayment] { overdue(before: today) }

    /// El próximo gasto por pagar, desde hoy y hasta dentro de un año.
    public var next: ScheduledPayment? {
        payments(from: today, through: today.adding(months: 12)).first { $0.isExpense && $0.isOpen }
    }

    /// Un mes entero. El mes en curso arrastra lo que venció antes y sigue sin pagar.
    public func month(_ month: MonthKey) -> Payments {
        let days = month.period()
        let carried = month == MonthKey(today) ? overdue(before: days.lowerBound) : []
        return Payments(all: carried + payments(from: days.lowerBound, through: days.upperBound))
    }

    public func week(_ monday: CalendarDay) -> Payments {
        Payments(all: payments(from: monday, through: monday.adding(days: 6)))
    }
}

/// Los pagos de un periodo, en orden. Los totales son de gastos y van en negativo.
public struct Payments: Hashable, Sendable {
    public var all: [ScheduledPayment]

    public var open: [ScheduledPayment] { all.filter { $0.isExpense && $0.isOpen } }
    public var paid: [ScheduledPayment] { all.filter { $0.isExpense && $0.status == .paid } }
    public var income: [ScheduledPayment] { all.filter { !$0.isExpense } }
    public var openTotal: Money { open.reduce(.zero) { $0 + $1.amount } }
    public var paidTotal: Money { paid.reduce(.zero) { $0 + $1.amount } }

    public func on(_ day: CalendarDay) -> [ScheduledPayment] { all.filter { $0.due == day } }

    /// La marca del día: gana lo que más urge. Un ingreso, o un gasto que no se sabe si se pagó, solo lleva un punto.
    public func mark(_ day: CalendarDay) -> DayMark {
        let payments = on(day), expenses = payments.filter(\.isExpense)
        if expenses.contains(where: { $0.status == .overdue }) { return .overdue }
        if expenses.contains(where: \.isOpen) { return .due }
        if expenses.contains(where: { $0.status == .paid }) { return .paid }
        return payments.isEmpty ? .none : .other
    }
}

extension MonthKey {
    /// Las semanas del mes para una cuadrícula, de lunes a domingo; nil en los huecos.
    public var weeks: [[CalendarDay?]] {
        let days = CalendarDay.daysIn(month: month, year: year)
        var cells: [CalendarDay?] = Array(repeating: nil, count: firstDay.weekdayIndex)
        cells += (0..<days).map { firstDay.adding(days: $0) }
        while cells.count % 7 != 0 { cells.append(nil) }
        return stride(from: 0, to: cells.count, by: 7).map { Array(cells[$0..<($0 + 7)]) }
    }
}

extension CalendarDay {
    /// "Miércoles 23".
    public var weekdayTitle: String { "\(weekdayName.capitalized) \(day)" }

    /// La semana que empieza este lunes: "21 a 27 dic" o "28 dic a 3 ene".
    public var weekTitle: String {
        let sunday = adding(days: 6)
        return "\(month == sunday.month ? "\(day)" : dayMonthText) a \(sunday.dayMonthText)"
    }
}
