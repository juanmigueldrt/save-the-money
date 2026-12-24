import Foundation

// Suscripciones: los pagos fijos de ese tipo, por lo que cuestan al mes (docs/decisiones/suscripciones.md). Casos compartidos con
// Android: `testdata/vectors/subscriptions.json`.

public enum SubscriptionCycle: CaseIterable, Sendable {
    case all, monthly, yearly
}

/// Una suscripción en la lista: lo que supone al mes, lo que cobrará en 12 meses y su próximo cobro, si le queda alguno.
public struct Subscription: Identifiable, Hashable, Sendable {
    public let series: RecurringSeries
    public let monthly: Money
    public let yearly: Money
    public let next: CalendarDay?

    public var id: UUID { series.id }

    init(_ series: RecurringSeries, today: CalendarDay) {
        self.series = series
        monthly = series.monthlyAmount(on: today)
        yearly = [series].yearlyTotal(of: [.subscription], from: today)
        next = series.nextDue(onOrAfter: today)
    }

    /// Se cobra una vez cada mes.
    public var isMonthly: Bool { series.recurrence == .monthly }

    /// Se cobra una vez al año.
    public var isYearly: Bool {
        let (every, unit) = (series.recurrence.every, series.recurrence.unit)
        return (unit == .year && every == 1) || (unit == .month && every == 12)
    }
}

/// Las suscripciones vistas un día. Sin las archivadas ni las terminadas.
public struct SubscriptionList: Hashable, Sendable {
    /// Las que cuentan en el total del mes (`monthlyTotal`), de más cara a más barata; a igual cuota, por nombre.
    public let ranking: [Subscription]
    /// Las que empiezan después de este mes: aún no suman, pero están apuntadas.
    public let later: [Subscription]

    public init(_ series: [RecurringSeries], today: CalendarDay) {
        let all = series
            .filter { $0.kind == .subscription && !$0.isArchived && ($0.endsOn.map { $0 >= today } ?? true) }
            .map { Subscription($0, today: today) }
        func isBefore(_ a: Subscription, _ b: Subscription) -> Bool {
            let names = a.series.trimmedName.localizedStandardCompare(b.series.trimmedName)
            return names == .orderedSame ? a.id.uuidString < b.id.uuidString : names == .orderedAscending
        }
        let month = MonthKey(today)
        ranking = all.filter { MonthKey($0.series.startsOn) <= month }.sorted { $0.monthly == $1.monthly ? isBefore($0, $1) : $0.monthly > $1.monthly }
        later = all.filter { MonthKey($0.series.startsOn) > month }
            .sorted { $0.series.startsOn == $1.series.startsOn ? isBefore($0, $1) : $0.series.startsOn < $1.series.startsOn }
    }

    public var isEmpty: Bool { ranking.isEmpty && later.isEmpty }

    /// «Total al mes».
    public var monthly: Money { ranking.reduce(.zero) { $0 + $1.monthly } }

    /// «Total al año»: lo que cobrarán en los próximos 12 meses las mismas que suman al mes.
    public var yearly: Money { ranking.reduce(.zero) { $0 + $1.yearly } }

    /// La que se cobra antes.
    public var next: Subscription? {
        ranking.filter { $0.next != nil }.min { ($0.next ?? $0.series.startsOn) < ($1.next ?? $1.series.startsOn) }
    }

    public func ranking(_ cycle: SubscriptionCycle) -> [Subscription] {
        switch cycle {
        case .all: ranking
        case .monthly: ranking.filter(\.isMonthly)
        case .yearly: ranking.filter(\.isYearly)
        }
    }
}
