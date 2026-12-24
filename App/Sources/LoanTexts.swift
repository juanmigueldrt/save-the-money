import SwiftUI
import STMCore
import STMUI

// Lo que se dice de los préstamos en la pantalla, en la tarjeta del panel y en Más. Los mismos textos que en Android.

extension LoanDirection {
    var title: String { self == .owedToMe ? String(localized: "Me deben") : String(localized: "Debo") }
}

extension LoanModel {
    /// Por qué no se ven, cuando no han llegado nunca.
    var failure: (text: String, detail: String) {
        isMissing ? (String(localized: "Prestado aún no está disponible"), String(localized: "Vuelve a probar más adelante."))
                  : (String(localized: "No llegan tus préstamos"), String(localized: "Revisa la conexión."))
    }

    /// La línea de «Más»: lo vencido o, si no hay, lo pendiente.
    var detail: String {
        let books = LoanDirection.allCases.map(book)
        let overdue = books.reduce(0) { $0 + $1.overdue.count }, open = books.reduce(0) { $0 + $1.open.count }
        if overdue > 0 { return String(localized: "\(overdue) préstamos vencidos") }
        return open > 0 ? String(localized: "\(open) préstamos pendientes") : WidgetKind.loans.detail
    }
}

extension LoanBook {
    /// «De 2 personas. La próxima, Marta, el 31 de diciembre.»
    var summary: String {
        guard !open.isEmpty else { return String(localized: "Nada pendiente.") }
        let count = people.count
        let who = direction == .owedToMe ? String(localized: "De \(count) personas.") : String(localized: "A \(count) personas.")
        return [who, urgent].compactMap { $0 }.joined(separator: " ")
    }

    /// Lo vencido o, si no hay, lo próximo.
    private var urgent: String? {
        let isOnly = open.count == 1, overdue = overdue
        if overdue.count > 1 { return String(localized: "Hay \(overdue.count) vencidos.") }
        if let late = overdue.first, let when = late.dueOn?.dueText(from: today) {
            return isOnly ? "\(when)." : String(localized: "El de \(late.trimmedPerson) \(when.lowercased()).")
        }
        guard let next, let due = next.dueOn else { return nil }
        if due == today { return isOnly ? String(localized: "Acordasteis hoy.") : String(localized: "La próxima, \(next.trimmedPerson), hoy.") }
        return isOnly ? String(localized: "Acordasteis el \(due.longTitle).")
                      : String(localized: "La próxima, \(next.trimmedPerson), el \(due.longTitle).")
    }

    /// «Marta e Iván», «Marta y 2 más» o «Lucía · venció ayer».
    var who: String {
        let people = people, overdue = overdue
        guard let first = people.first else { return "" }
        let names = switch people.count {
        case 1: first
        case 2 where people[1].startsWithI: String(localized: "\(first) e \(people[1])")
        case 2: String(localized: "\(first) y \(people[1])")
        default: String(localized: "\(first) y \(people.count - 1) más")
        }
        if overdue.isEmpty { return names }
        let only = open.count == 1 ? overdue.first?.dueOn?.dueText(from: today).lowercased() : nil
        return "\(names) · \(only ?? String(localized: "\(overdue.count) vencidos"))"
    }
}

extension Loan {
    /// «Prestado el 12 nov» o «Te lo dejó el 28 nov».
    func lentText(_ today: CalendarDay) -> String {
        let day = lentOn.nearText(from: today)
        return direction == .owedToMe ? String(localized: "Prestado el \(day)") : String(localized: "Te lo dejó el \(day)")
    }

    /// «Acordado: 31 dic», «Devuelto el 1 dic» o «Sin fecha acordada».
    func termText(_ today: CalendarDay) -> String {
        if let settledOn { return String(localized: "Devuelto el \(settledOn.nearText(from: today))") }
        return dueOn.map { String(localized: "Acordado: \($0.nearText(from: today))") } ?? String(localized: "Sin fecha acordada")
    }

    var settleTitle: String { direction == .owedToMe ? String(localized: "Ya me lo devolvió") : String(localized: "Ya lo devolví") }
    var dateTitle: String { dueOn == nil ? String(localized: "Poner fecha") : String(localized: "Cambiar fecha") }
}

extension CalendarDay {
    /// «31 dic»; con el año si queda a once meses o más, cuando el mes solo ya no dice cuál es.
    func nearText(from today: CalendarDay) -> String {
        self >= today.adding(months: 11) || self <= today.adding(months: -11) ? "\(shortText) \(year)" : shortText
    }
}

extension String {
    /// Delante va «e» en vez de «y»: Iván, Hilda; pero no con «Ia…» ni «Hie…».
    var startsWithI: Bool { range(of: "^h?[ií](?![aeoáéó])", options: [.regularExpression, .caseInsensitive]) != nil }
}

/// La inicial de la persona en su círculo.
struct LoanAvatar: View {
    let loan: Loan
    let side: CGFloat

    var body: some View {
        Text(loan.trimmedPerson.prefix(1).uppercased())
            .font(.system(size: side * 0.34, weight: .semibold))
            .foregroundStyle(Palette.texto)
            .frame(width: side, height: side)
            .background(Palette.relleno, in: Circle())
            .accessibilityHidden(true)
    }
}
