import SwiftUI
import STMCore

// Lo que se dice de las suscripciones en su pantalla, en Más opciones y en la tarjeta del panel. Los mismos textos que en Android.

extension SubscriptionCycle {
    var title: String {
        switch self {
        case .all: String(localized: "Todas")
        case .monthly: String(localized: "Mensuales")
        case .yearly: String(localized: "Anuales")
        }
    }

    /// Lo que se dice si con ese filtro no queda ninguna.
    var nothing: String { self == .yearly ? String(localized: "Ninguna se paga una vez al año.") : String(localized: "Ninguna se paga cada mes.") }
}

extension Subscription {
    /// «Mensual», «Anual» o «Cada 3 meses».
    var cycleTitle: String { isMonthly ? String(localized: "Mensual") : isYearly ? String(localized: "Anual") : series.recurrence.title }

    /// «Mensual · día 30», «Anual · 4 mar» y, si aún va a precio de oferta, lo dice.
    func detail(on today: CalendarDay) -> String {
        guard let next else { return "\(cycleTitle) · " + String(localized: "Sin más cobros") }
        let charge = isMonthly ? String(localized: "día \(next.day)") : next.nearText(from: today)
        return ([cycleTitle, charge] + (series.isIntro(on: next) ? [String(localized: "de oferta")] : [])).joined(separator: " · ")
    }

    func startText(on today: CalendarDay) -> String { String(localized: "Empieza el \(series.startsOn.nearText(from: today))") }
}

extension SubscriptionList {
    /// «5, la próxima el 28 dic», en Más opciones.
    func summary(on today: CalendarDay) -> String {
        guard let next, let day = next.next else { return WidgetKind.subscriptions.detail }
        return day == today ? String(localized: "\(ranking.count), la próxima hoy") : String(localized: "\(ranking.count), la próxima el \(day.nearText(from: today))")
    }
}

/// Los iconos que se pueden poner a un pago fijo. `rawValue` es lo que se guarda (docs/decisiones/suscripciones.md).
enum PaymentSymbol: String, CaseIterable, Identifiable {
    case tv, music = "music.note", dumbbell, newspaper, cloud, wifi, house, bolt, drop, car, bus, cart, food = "fork.knife", heart, shield, briefcase
    case gift, other = "repeat"

    var id: Self { self }

    var title: String {
        switch self {
        case .tv: String(localized: "Televisión")
        case .music: String(localized: "Música")
        case .dumbbell: String(localized: "Gimnasio")
        case .newspaper: String(localized: "Prensa")
        case .cloud: String(localized: "Nube")
        case .wifi: String(localized: "Internet")
        case .house: String(localized: "Casa")
        case .bolt: String(localized: "Luz")
        case .drop: String(localized: "Agua")
        case .car: String(localized: "Coche")
        case .bus: String(localized: "Transporte")
        case .cart: String(localized: "Compra")
        case .food: String(localized: "Comida")
        case .heart: String(localized: "Salud")
        case .shield: String(localized: "Seguro")
        case .briefcase: String(localized: "Trabajo")
        case .gift: String(localized: "Regalo")
        case .other: String(localized: "Otro")
        }
    }
}

extension RecurringSeries {
    /// El icono elegido, si esta versión lo conoce; si no, el de su categoría y, sin ella, el de su tipo.
    func systemImage(_ category: BudgetCategory?) -> String {
        icon.flatMap(PaymentSymbol.init(rawValue:))?.rawValue ?? category?.icon ?? kind.systemImage
    }
}

extension FinanceModel {
    func systemImage(_ series: RecurringSeries) -> String { series.systemImage(category(series.categoryId)) }
}
