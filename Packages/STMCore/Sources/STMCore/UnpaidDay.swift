import Foundation

/// Dónde queda un cargo que deja de estar pagado (ORC-490): la regla de ORC-497 para un solo cargo, como
/// `private.charge_to_new_day` del servidor y `DayChange.unpaid` de Android (docs/decisiones/pagos.md).
public enum UnpaidDay: Equatable, Sendable {
    /// En su día.
    case stays
    /// En ninguno: su periodo ya lo cubre otro pagado.
    case covered
    /// En el día nuevo del pago, porque el suyo ya no lo es.
    case moves(CalendarDay)

    /// Dónde queda `charge` de `series` al dejar de estar pagado, con los `others` de la misma serie.
    public static func of(_ charge: RecurringCharge, series: RecurringSeries, others: [RecurringCharge], today: CalendarDay) -> UnpaidDay {
        if series.isOneOff || series.isDay(charge.dueOn) { return .stays }
        let paid = others.filter { $0.status == .confirmed }
        if paid.contains(where: { series.periodStart($0.dueOn) == series.periodStart(charge.dueOn) }) { return .covered }
        guard let target = series.target(from: charge.dueOn, covered: series.covered(by: paid.filter { !series.isDay($0.dueOn) })) else {
            return .stays
        }
        let there = others.first { $0.dueOn == target }
        if there?.status == .confirmed { return .covered }
        // Archivado, nadie apunta el día nuevo al llegar.
        if series.archivedAt != nil, there == nil, target > today { return .stays }
        return .moves(target)
    }
}

extension RecurringSeries {
    /// Si los días `a` y `b` son el mismo pago: caen en su mismo periodo o a menos de medio intervalo. Un pago de una vez es siempre
    /// el mismo.
    public func samePayment(_ a: CalendarDay, _ b: CalendarDay) -> Bool {
        isOneOff || periodStart(a) == periodStart(b) || closeBefore(a, b) || closeBefore(b, a)
    }

    func isDay(_ day: CalendarDay) -> Bool { !occurrences(from: day, through: day).isEmpty }

    /// Semana de lunes a domingo si se repite por semanas; mes natural si por meses o por años.
    func periodStart(_ day: CalendarDay) -> CalendarDay {
        recurrence.unit == .week ? day.adding(days: -day.weekdayIndex) : day.adding(days: 1 - day.day)
    }

    private func periodEnd(_ start: CalendarDay) -> CalendarDay {
        recurrence.unit == .week ? start.adding(days: 6) : start.adding(months: 1).adding(days: -1)
    }

    /// Cada 2 semanas, cada 2 meses, por años o más.
    private var isSpaced: Bool { recurrence.unit == .year || recurrence.every >= 2 }

    /// `day` cae antes de `later` a menos de medio intervalo, contado de `day` al siguiente día de cargo.
    func closeBefore(_ day: CalendarDay, _ later: CalendarDay) -> Bool {
        day < later && 2 * day.days(until: later) < day.days(until: recurrence.occurrence(1, from: day))
    }

    /// Los días que tapan los cargos pagados `paid`: los de su periodo y, si se repite de lejos en lejos, el de justo antes.
    func covered(by paid: [RecurringCharge]) -> Set<CalendarDay> {
        var covered: Set<CalendarDay> = []
        for charge in paid {
            let start = periodStart(charge.dueOn)
            covered.formUnion(occurrences(from: start, through: periodEnd(start)))
            if isSpaced {
                covered.formUnion(occurrences(from: recurrence.occurrence(-1, from: charge.dueOn), through: charge.dueOn.adding(days: -1))
                    .filter { closeBefore($0, charge.dueOn) })
            }
        }
        return covered
    }

    /// El día nuevo de lo que estaba por pagar el día `day`: el de su mismo periodo y, si ahí no hay y se repite de lejos en lejos,
    /// el que cae a menos de medio intervalo, antes o después. Nunca uno tapado por uno pagado.
    func target(from day: CalendarDay, covered: Set<CalendarDay>) -> CalendarDay? {
        let start = periodStart(day)
        if let same = occurrences(from: start, through: periodEnd(start)).first(where: { !covered.contains($0) }) { return same }
        guard isSpaced else { return nil }
        return occurrences(from: recurrence.occurrence(-1, from: day), through: recurrence.occurrence(1, from: day))
            .first { !covered.contains($0) && (closeBefore($0, day) || closeBefore(day, $0)) }
    }
}
