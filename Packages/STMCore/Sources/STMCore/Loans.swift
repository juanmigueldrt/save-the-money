import Foundation

// Dinero prestado: «Me deben» y «Debo» (docs/decisiones/prestamos.md). Un apunte privado de quien lo escribe.

public enum LoanDirection: String, Codable, CaseIterable, Sendable {
    /// Me deben: presté yo.
    case owedToMe = "owed_to_me"
    /// Debo: me prestaron.
    case iOwe = "i_owe"
}

public enum LoanStatus: String, Sendable {
    /// Devuelto: tiene su día.
    case settled
    /// Su fecha acordada ya pasó.
    case overdue
    /// Su fecha acordada es hoy o llega en los próximos días (`Loan.soonDays`).
    case due
    /// Le queda más, o no se acordó fecha.
    case pending
}

/// Un préstamo. `person` es solo un nombre escrito a mano: no es un usuario y no se le avisa.
public struct Loan: Identifiable, Hashable, Codable, Sendable {
    public let id: UUID
    public var householdId: UUID
    public var direction: LoanDirection
    public var person: String
    /// Siempre en positivo; `signedAmount` le pone el signo.
    public var amount: Money
    public var lentOn: CalendarDay
    public var dueOn: CalendarDay?
    /// Avisar el día antes de la fecha acordada.
    public var remind: Bool
    /// Día en que se devolvió; nil si sigue pendiente.
    public var settledOn: CalendarDay?
    public var note: String?
    /// Versión de la fila: el `updated_at` del servidor tal cual llegó (como `Movement.updatedAt`). Se devuelve igual al cambiarla.
    public var updatedAt: String?

    public init(id: UUID = UUID(), householdId: UUID, direction: LoanDirection, person: String, amount: Money, lentOn: CalendarDay,
                dueOn: CalendarDay? = nil, remind: Bool = false, settledOn: CalendarDay? = nil, note: String? = nil,
                updatedAt: String? = nil) {
        self.id = id
        self.householdId = householdId
        self.direction = direction
        self.person = person
        self.amount = amount
        self.lentOn = lentOn
        self.dueOn = dueOn
        self.remind = remind
        self.settledOn = settledOn
        self.note = note
        self.updatedAt = updatedAt
    }

    public static let maxPersonLength = 60
    public static let maxNoteLength = 200
    /// Hasta cuántos días antes la fecha acordada se da por cercana.
    public static let soonDays = 14

    public var trimmedPerson: String { person.trimmingCharacters(in: .whitespacesAndNewlines) }
    public var isSettled: Bool { settledOn != nil }

    /// Con signo, como un movimiento: lo que me deben entrará; lo que debo saldrá.
    public var signedAmount: Money { direction == .owedToMe ? amount : -amount }

    public func status(on today: CalendarDay) -> LoanStatus {
        if isSettled { return .settled }
        guard let dueOn else { return .pending }
        if dueOn < today { return .overdue }
        return today.days(until: dueOn) > Self.soonDays ? .pending : .due
    }

    public enum Issue: Equatable, Sendable {
        case amountNotPositive
        case personMissing
        case personTooLong
        case dueBeforeLent
        case settledBeforeLent
        case reminderWithoutDue
        case noteTooLong
    }

    /// Las reglas de la tabla, dichas antes de mandarla.
    public var issue: Issue? {
        if amount.minor <= 0 { return .amountNotPositive }
        if trimmedPerson.isEmpty { return .personMissing }
        // Como `length` en el servidor: cuenta puntos de código, no letras compuestas.
        if trimmedPerson.unicodeScalars.count > Self.maxPersonLength { return .personTooLong }
        if let dueOn, dueOn < lentOn { return .dueBeforeLent }
        if let settledOn, settledOn < lentOn { return .settledBeforeLent }
        if remind, dueOn == nil { return .reminderWithoutDue }
        if let note, note.unicodeScalars.count > Self.maxNoteLength { return .noteTooLong }
        return nil
    }
}

/// Un lado de Prestado, «Me deben» o «Debo»: lo pendiente, lo ya devuelto y sus totales. Casos compartidos con Android:
/// `testdata/vectors/loans.json`.
public struct LoanBook: Sendable {
    public let direction: LoanDirection
    public let today: CalendarDay
    /// Lo pendiente: primero lo que antes vence; lo que no tiene fecha, al final.
    public let open: [Loan]
    /// Lo ya devuelto, lo último primero.
    public let settled: [Loan]

    public init(_ loans: [Loan], direction: LoanDirection, today: CalendarDay) {
        self.direction = direction
        self.today = today
        let mine = loans.filter { $0.direction == direction }
        func tie(_ a: Loan, _ b: Loan) -> Bool { (a.trimmedPerson, a.id.uuidString) < (b.trimmedPerson, b.id.uuidString) }
        open = mine.filter { !$0.isSettled }.sorted { a, b in
            let (x, y) = (a.dueOn?.ordinal ?? .max, b.dueOn?.ordinal ?? .max)
            return (x, a.lentOn) == (y, b.lentOn) ? tie(a, b) : (x, a.lentOn) < (y, b.lentOn)
        }
        settled = mine.filter(\.isSettled).sorted { a, b in
            let (x, y) = (a.settledOn?.ordinal ?? 0, b.settledOn?.ordinal ?? 0)
            return (x, a.lentOn) == (y, b.lentOn) ? tie(a, b) : (x, a.lentOn) > (y, b.lentOn)
        }
    }

    public var overdue: [Loan] { open.filter { $0.status(on: today) == .overdue } }

    /// «La próxima»: la primera con fecha que aún no ha pasado.
    public var next: Loan? { open.first { $0.dueOn.map { $0 >= today } ?? false } }

    /// Las personas de lo pendiente, en su orden y sin repetir, dé igual cómo se escriban las mayúsculas.
    public var people: [String] {
        var seen = Set<String>()
        return open.map(\.trimmedPerson).filter { seen.insert($0.lowercased()).inserted }
    }

    /// Lo que suma lo pendiente, con signo, como `Loan.signedAmount`.
    public var signedTotal: Money { open.reduce(Money.zero) { $0 + $1.signedAmount } }
}

/// Los préstamos de quien ha entrado. Nadie más los ve, tampoco el resto del hogar.
public protocol LoanService: Sendable {
    /// Pendientes y devueltos.
    func loans(in householdId: UUID) async throws -> [Loan]
    /// Apunta un préstamo, que nace pendiente. Repetirlo devuelve el guardado sin tocarlo si coinciden hogar, tipo, persona,
    /// importe y fecha; si no, falla con `TransferDraft.storedWithOtherData`.
    func createLoan(_ loan: Loan) async throws -> Loan
    /// Cambia el préstamo, también para marcarlo como devuelto, si sigue en la versión leída; si no, `AppError.movementChanged`.
    func updateLoan(_ loan: Loan) async throws -> Loan
    /// Repetirlo no falla.
    func deleteLoan(_ loanId: UUID) async throws
    /// «Deshacer» de un préstamo recién apuntado: lo borra solo si sigue en la versión `version`. Si ya no está, no hace nada;
    /// si se ha dado por devuelto o se ha editado, no borra nada y falla con `AppError.movementChanged`.
    func deleteLoan(_ loanId: UUID, version: String) async throws
}

public enum LoanReminders {
    public static let prefix = "stm.loan."

    /// El día antes de la fecha acordada, a las 9:00, de lo que sigue pendiente. El límite, en `ReminderPlanner.plan`.
    public static func plan(_ loans: [Loan], today: CalendarDay, horizonDays: Int = 45, limit: Int = 5, hour: Int = 9) -> [PlannedReminder] {
        let planned = loans.filter { $0.remind && !$0.isSettled }.compactMap { loan -> PlannedReminder? in
            guard let due = loan.dueOn else { return nil }
            let fire = due.adding(days: -1)
            guard fire >= today, fire <= today.adding(days: horizonDays) else { return nil }
            let amount = loan.amount.formatted()
            let owed = loan.direction == .owedToMe
            return PlannedReminder(
                id: "\(prefix)\(loan.id.uuidString).\(due.iso)", fireOn: fire, hour: hour,
                title: owed ? localized("Mañana: \(loan.trimmedPerson) te devuelve") : localized("Mañana: devolver a \(loan.trimmedPerson)"),
                body: owed ? localized("Quedasteis en que te devuelve \(amount) el \(due.longTitle).")
                           : localized("Quedasteis en que devuelves \(amount) el \(due.longTitle)."))
        }
        return Array(planned.sorted { $0.fireOn != $1.fireOn ? $0.fireOn < $1.fireOn : $0.id < $1.id }.prefix(limit))
    }
}

/// Los préstamos en un CSV, con el mismo formato que `MovementsCSV`.
public enum LoansCSV {
    public static let header = ["Tipo", "Persona", "Importe", "Moneda", "Fecha del préstamo", "Fecha acordada", "Devuelto el", "Nota"]

    public static func data(_ loans: [Loan]) -> Data {
        let rows = loans.sorted { ($0.lentOn, $0.trimmedPerson) < ($1.lentOn, $1.trimmedPerson) }.map { loan in
            [loan.direction == .owedToMe ? "Me deben" : "Debo", MovementsCSV.field(loan.trimmedPerson), MovementsCSV.amountText(loan.amount),
             MovementsCSV.field(loan.amount.currency), MovementsCSV.dayText(loan.lentOn), loan.dueOn.map(MovementsCSV.dayText) ?? "",
             loan.settledOn.map(MovementsCSV.dayText) ?? "", MovementsCSV.field(loan.note ?? "")]
        }
        return MovementsCSV.data(rows: [header] + rows)
    }

    public static func fileName(on day: CalendarDay = CalendarDay()) -> String { "prestamos-\(day.iso).csv" }
}

// MARK: Columnas de Supabase

extension Loan {
    enum CodingKeys: String, CodingKey {
        case id, direction, person, remind, note
        case householdId = "household_id"
        case amountMinor = "amount_minor"
        case lentOn = "lent_on"
        case dueOn = "due_on"
        case settledOn = "settled_on"
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(UUID.self, forKey: .id)
        householdId = try c.decode(UUID.self, forKey: .householdId)
        direction = try c.decode(LoanDirection.self, forKey: .direction)
        person = try c.decode(String.self, forKey: .person)
        amount = Money(minor: try c.decode(Int.self, forKey: .amountMinor))
        lentOn = try c.decode(CalendarDay.self, forKey: .lentOn)
        dueOn = try c.decodeIfPresent(CalendarDay.self, forKey: .dueOn)
        remind = try c.decode(Bool.self, forKey: .remind)
        settledOn = try c.decodeIfPresent(CalendarDay.self, forKey: .settledOn)
        note = try c.decodeIfPresent(String.self, forKey: .note)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }

    /// Codifica todas las columnas que lee `init(from:)`, para guardarlas y volver a leerlas igual.
    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(householdId, forKey: .householdId)
        try c.encode(direction, forKey: .direction)
        try c.encode(person, forKey: .person)
        try c.encode(amount.minor, forKey: .amountMinor)
        try c.encode(lentOn, forKey: .lentOn)
        try c.encode(dueOn, forKey: .dueOn)
        try c.encode(remind, forKey: .remind)
        try c.encode(settledOn, forKey: .settledOn)
        try c.encode(note, forKey: .note)
        try c.encodeIfPresent(updatedAt, forKey: .updatedAt)
    }
}
