import SwiftUI
import STMCore
import STMUI

/// Colores de una tarjeta: la normal o la de contraste.
enum CardTone {
    case normal, contrast

    var fill: Color { self == .normal ? Palette.superficie : Palette.contraste }
    /// Pistas y botones sobre la tarjeta.
    var inner: Color { self == .normal ? Palette.relleno : Palette.contrasteRelleno }
    var skeleton: Color { self == .normal ? Palette.rellenoFuerte : Palette.contrasteRelleno }
    var text: Color { self == .normal ? Palette.texto : Palette.sobreContraste }
    var text2: Color { self == .normal ? Palette.texto2 : Palette.sobreContraste2 }
    var expense: Color { self == .normal ? Palette.gasto : Palette.gastoContraste }
    var income: Color { self == .normal ? Palette.ingreso : Palette.ingresoContraste }
    /// Borde de una tarjeta que se puede mover o que tiene el cursor encima.
    var border: Color { self == .normal ? Palette.bordeControl : Palette.sobreContraste2 }
    var divider: Color { self == .normal ? Palette.borde : Palette.contrasteRelleno }

    /// El tono de cada tarjeta del panel: como mucho dos de contraste; la siguiente sale en blanco.
    static func tones(_ widgets: [DashboardWidget]) -> [UUID: CardTone] {
        let dark = widgets.filter { $0.known?.prefersContrast == true }.prefix(2)
        return Dictionary(uniqueKeysWithValues: dark.map { ($0.id, .contrast) })
    }
}

/// Lo fijo de cada tarjeta: cómo se llama, cómo sale en «Añadir widget» y qué abre. Lo que enseña está en `PanelCards.swift`.
extension WidgetKind {
    var title: String {
        switch self {
        case .totalBalance: String(localized: "Saldo total")
        case .payments: String(localized: "Pagos")
        case .budget: String(localized: "Presupuesto")
        case .cards: String(localized: "Tarjetas")
        case .loans: AppSection.loans.title
        case .compare: AppSection.compare.title
        case .savings: AppSection.goals.title
        case .savingsPot: String(localized: "Junta, bote común")
        case .savingsTurns: String(localized: "Junta por turnos")
        case .subscriptions: AppSection.subscriptions.title
        }
    }

    var detail: String {
        switch self {
        case .totalBalance: String(localized: "Tus cuentas y lo del mes")
        case .payments: String(localized: "Mes, semana o próximo pago")
        case .budget: String(localized: "Lo que queda")
        case .cards: String(localized: "Gasto y próximo cargo")
        case .loans: String(localized: "Me deben y debo")
        case .compare: String(localized: "Este mes y el anterior")
        case .savings: String(localized: "Metas y juntas")
        case .savingsPot: String(localized: "Tu parte y lo que queda")
        case .savingsTurns: String(localized: "A quién le toca y cuándo cobras")
        case .subscriptions: String(localized: "Por precio")
        }
    }

    var systemImage: String {
        switch self {
        case .totalBalance: "banknote"
        case .payments: AppSection.payments.systemImage
        case .budget: AppSection.budget.systemImage
        case .cards: AppSection.creditCards.systemImage
        case .loans: AppSection.loans.systemImage
        case .compare: AppSection.compare.systemImage
        case .savings: AppSection.goals.systemImage
        case .savingsPot, .savingsTurns: "person.2"
        case .subscriptions: AppSection.subscriptions.systemImage
        }
    }

    var section: AppSection {
        switch self {
        case .totalBalance: .netWorth
        case .payments: .payments
        case .budget: .budget
        case .cards: .creditCards
        case .loans: .loans
        case .compare: .compare
        case .savings, .savingsPot, .savingsTurns: .goals
        case .subscriptions: .subscriptions
        }
    }

    var skeleton: SkeletonShape {
        switch self {
        case .payments: .days
        case .compare: .bars
        case .totalBalance, .budget, .cards, .loans, .savings, .savingsPot, .savingsTurns, .subscriptions: .figures
        }
    }

    var prefersContrast: Bool { self == .payments || self == .budget }
}

extension WidgetSize {
    /// «2 × 1», como en el diseño.
    var label: String { "\(columns) × \(rows)" }

    /// Lo que lee VoiceOver: «×» no siempre se lee.
    var spokenLabel: String {
        switch self {
        case .small: String(localized: "Uno por uno")
        case .wide: String(localized: "Dos por uno")
        case .large: String(localized: "Dos por dos")
        }
    }
}

/// Las curvas del diseño para el panel.
extension Animation {
    static let panelLift = Animation.interpolatingSpring(stiffness: 500, damping: 32)
    static let panelReflow = Animation.interpolatingSpring(stiffness: 300, damping: 30)
    static let panelDrop = Animation.interpolatingSpring(stiffness: 380, damping: 27)
}
