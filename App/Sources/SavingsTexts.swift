import SwiftUI
import STMCore

// Lo que se dice de las metas y de las juntas en sus pantallas y en las tarjetas del panel. Los mismos textos que en Android.

extension CircleModel {
    /// Por qué no se ven, cuando no han llegado nunca.
    var failure: (text: String, detail: String) {
        isMissing ? (String(localized: "Las juntas aún no están disponibles"), String(localized: "Vuelve a probar más adelante."))
                  : (String(localized: "No llegan tus juntas"), String(localized: "Revisa la conexión."))
    }
}

extension CircleKind {
    var title: String { self == .pot ? String(localized: "Bote común") : String(localized: "Por turnos") }
}

extension CircleCadence {
    var title: String {
        switch self {
        case .week: String(localized: "Semana")
        case .fortnight: String(localized: "15 días")
        case .month: String(localized: "Mes")
        }
    }
}

extension SavingsCircle {
    /// «Bote común · 4 personas»; sin decir cuántas, solo la forma.
    var summary: String { peopleCount.map { "\(kind.title) · " + String(localized: "\($0) personas") } ?? kind.title }

    var systemImage: String { savingsImage(for: trimmedName) ?? "person.2" }
}

extension Goal {
    var systemImage: String { icon ?? (kind == .savings ? savingsImage(for: trimmedName) : nil) ?? kind.systemImage }
}

/// El símbolo que sugiere el nombre de una meta o de una junta, si lo sugiere.
private func savingsImage(for name: String) -> String? {
    let images = ["vacacion": "beach.umbrella", "emergencia": "shield", "viaje": "airplane", "coche": "car", "casa": "house", "piso": "house",
                  "regalo": "gift", "oficina": "building.2", "trabajo": "building.2"]
    let words = name.lowercased()
    return images.keys.sorted().first(where: words.contains).flatMap { images[$0] }
}

extension GoalProgress {
    /// Cómo va, en una línea.
    var summary: String {
        if isReached { return goal.kind == .savings ? String(localized: "¡Meta conseguida!") : String(localized: "¡Deuda pagada!") }
        if let projectedMonth, let monthsLeft {
            if goal.kind == .debt { return String(localized: "Deuda · \(monthsLeft) cuotas") }
            return monthsLeft >= 12 ? String(localized: "A este ritmo, en \(projectedMonth.shortName) de \(String(projectedMonth.year))")
                                    : String(localized: "A este ritmo, en \(projectedMonth.shortName)")
        }
        if let date = goal.targetOn { return String(localized: "Para \(MonthKey(date).shortName) de \(String(date.year))") }
        return String(localized: "Faltan \(remaining.formatted())")
    }
}

extension CircleProgress {
    /// «Tú cobras en enero» o, si no cambia cada mes, «Tú cobras el 5 de enero». Si ya pasó, si se ha cobrado o no.
    var payoutText: String {
        guard let myDay else { return "" }
        if circle.payoutReceivedOn != nil { return String(localized: "Ya has cobrado") }
        if isMyTurn { return isThisMonth ? String(localized: "Este mes cobras tú") : String(localized: "Ahora cobras tú") }
        if awaitsPayout { return String(localized: "Te tocaba cobrar el \(myDay.longTitle)") }
        return circle.cadence == .month ? String(localized: "Tú cobras en \(MonthKey(myDay).shortName)") : String(localized: "Tú cobras el \(myDay.longTitle)")
    }

    /// «5 de enero. Es el turno 4 de 5.» o, una vez cobrado, el día en que llegó.
    var payoutDetail: String {
        guard let myDay else { return "" }
        if let received = circle.payoutReceivedOn { return String(localized: "Recibido: \(received.title(from: today).lowercased())") }
        return String(localized: "\(myDay.title(from: today)). Es el turno \(myTurn) de \(turnCount).")
    }

    var turnCount: Int { circle.turns?.count ?? 0 }

    /// «Turno 3 de 5.»
    var stage: String {
        if isFinished { return String(localized: "Ya han pasado todos los turnos.") }
        return currentTurn == 0 ? String(localized: "El primer turno es el \(turnDay(1).longTitle).") : String(localized: "Turno \(currentTurn) de \(turnCount).")
    }

    /// Quién cobra ahora, según el orden apuntado: la app no sabe si ha cobrado.
    var orderText: String {
        guard let collector else { return stage }
        if isMyTurn { return isThisMonth ? String(localized: "Según tu orden, este mes cobras tú.") : String(localized: "Según tu orden, ahora cobras tú.") }
        return isThisMonth ? String(localized: "Según tu orden, este mes cobra \(collector).") : String(localized: "Según tu orden, ahora cobra \(collector).")
    }

    /// «Próximo aporte: 25,00 € el 1 de enero»; el primero aún no tiene importe.
    var nextText: String? {
        guard let nextDay else { return nil }
        let when = nextDay == today ? String(localized: "hoy") : String(localized: "el \(nextDay.longTitle)")
        return suggested.map { String(localized: "Próximo aporte: \($0.formatted()) \(when)") } ?? String(localized: "Próximo aporte: \(when)")
    }

    /// «Aportar 25,00 €»: abre el formulario con ese importe ya escrito.
    var contributeTitle: String { suggested.map { String(localized: "Aportar \($0.formatted())") } ?? String(localized: "Aportar") }

    /// El aporte del turno en curso.
    var dueTitle: String {
        if isFinished { return String(localized: "Te falta por poner") }
        return circle.cadence == .month && currentTurn > 0 ? String(localized: "Tu aporte de \(MonthKey(turnDay(currentTurn)).shortName)")
                                                           : String(localized: "Tu aporte de este turno")
    }

    /// Debajo de `dueTitle`: hasta cuándo o lo que se arrastra. Al día, cuándo fue el último.
    var dueDetail: String? {
        if due.minor == 0 { return contributions.first.map { String(localized: "Último aporte: \($0.madeOn.title(from: today).lowercased())") } }
        if isFinished { return stage }
        if late.minor > 0 { return String(localized: "Incluye \(late.formatted()) de antes") }
        return turnEnds.map { String(localized: "Hasta el \($0.longTitle)") }
    }

    /// Lo que se enseña al lado de `dueTitle`: lo que se debe o, al día, el aporte de un turno.
    var dueAmount: Money { due.minor > 0 ? due : circle.contribution ?? .zero }
}

extension CalendarDay {
    /// «Hoy», «Ayer», «1 de diciembre» o, si es de otro año, «1 de diciembre de 2025».
    func title(from today: CalendarDay) -> String {
        if self == today { return String(localized: "Hoy") }
        if self == today.adding(days: -1) { return String(localized: "Ayer") }
        return year == today.year ? longTitle : "\(longTitle) de \(year)"
    }
}

extension Money {
    /// Sin céntimos si no los hay: «1.200 €».
    var short: String {
        let display = Money.display
        return formatted(options: MoneyDisplayOptions(hidesAmounts: display.hidesAmounts, roundsToUnits: display.roundsToUnits || minor % 100 == 0))
    }

    /// «684 de 1.200 €».
    func outOf(_ total: Money) -> String {
        let text = short
        return String(localized: "\(text.lastIndex(where: \.isWhitespace).map { String(text[..<$0]) } ?? text) de \(total.short)")
    }
}
