import Foundation

// Juntas: ahorro en grupo (docs/decisiones/juntas.md). Un apunte privado de quien lo escribe: la app no mueve dinero.

public enum CircleKind: String, Codable, CaseIterable, Sendable {
    /// Bote común: varias personas ahorran para un mismo objetivo. Aquí solo se lleva la parte propia.
    case pot
    /// Por turnos: cada persona pone lo mismo y cada vez cobra una.
    case rotating
}

/// Cada cuánto se aporta o cambia el turno.
public enum CircleCadence: String, Codable, CaseIterable, Sendable {
    case week
    /// «15 días»: cada dos semanas, para que caiga siempre el mismo día de la semana.
    case fortnight
    case month

    public var recurrence: Recurrence {
        switch self {
        case .week: Recurrence(every: 1, unit: .week)
        case .fortnight: Recurrence(every: 2, unit: .week)
        case .month: .monthly
        }
    }
}

/// Una junta. Los nombres de `turns` los escribe quien la crea: no son usuarios y no se les avisa.
public struct SavingsCircle: Identifiable, Hashable, Codable, Sendable {
    public let id: UUID
    public var householdId: UUID
    public var name: String
    /// No cambia después de crearla.
    public var kind: CircleKind
    public var cadence: CircleCadence
    /// Primer aporte previsto o primer turno.
    public var startsOn: CalendarDay
    /// Bote común: «Tu parte», lo que pone esta persona en total.
    public var myTarget: Money?
    /// Bote común: cuántas personas son, si se ha dicho.
    public var people: Int?
    /// Por turnos: lo que pone cada persona en cada turno.
    public var contribution: Money?
    /// Por turnos: los nombres en orden de cobro, también el hueco propio.
    public var turns: [String]?
    /// Por turnos: cuál es el propio, desde 1.
    public var myTurn: Int?
    /// Por turnos: el día en que se dijo «Ya lo he recibido».
    public var payoutReceivedOn: CalendarDay?
    public var note: String?
    public var archivedAt: Date?
    /// Versión de la fila: el `updated_at` del servidor tal cual llegó (como `Movement.updatedAt`). Se devuelve igual al cambiarla.
    public var updatedAt: String?

    public init(id: UUID = UUID(), householdId: UUID, name: String, kind: CircleKind, cadence: CircleCadence = .month, startsOn: CalendarDay,
                myTarget: Money? = nil, people: Int? = nil, contribution: Money? = nil, turns: [String]? = nil, myTurn: Int? = nil,
                payoutReceivedOn: CalendarDay? = nil, note: String? = nil, archivedAt: Date? = nil, updatedAt: String? = nil) {
        self.id = id
        self.householdId = householdId
        self.name = name
        self.kind = kind
        self.cadence = cadence
        self.startsOn = startsOn
        self.myTarget = myTarget
        self.people = people
        self.contribution = contribution
        self.turns = turns
        self.myTurn = myTurn
        self.payoutReceivedOn = payoutReceivedOn
        self.note = note
        self.archivedAt = archivedAt
        self.updatedAt = updatedAt
    }

    public static let maxNameLength = 60
    public static let maxPersonLength = 40
    public static let maxNoteLength = 500
    public static let peopleRange = 2...50

    public var trimmedName: String { Self.trimmed(name) }
    public var isArchived: Bool { archivedAt != nil }

    /// Cuántas personas son, en las dos formas.
    public var peopleCount: Int? { kind == .rotating ? turns?.count : people }

    /// Como se guarda: sin espacios de más y sin una nota vacía.
    public var clean: SavingsCircle {
        var circle = self
        circle.name = trimmedName
        circle.turns = turns?.map(Self.trimmed)
        circle.note = note.map(Self.trimmed).flatMap { $0.isEmpty ? nil : $0 }
        return circle
    }

    private static func trimmed(_ text: String) -> String { text.trimmingCharacters(in: .whitespacesAndNewlines) }

    public enum Issue: Equatable, Sendable {
        case nameMissing
        case nameTooLong
        case noteTooLong
        case targetNotPositive
        case wrongPeople
        case contributionNotPositive
        case personMissing
        case personTooLong
        case turnMissing
    }

    /// Las reglas de la tabla, dichas antes de mandarla.
    public var issue: Issue? {
        // Como `length` en el servidor: cuenta puntos de código, no letras compuestas.
        func length(_ text: String) -> Int { Self.trimmed(text).unicodeScalars.count }
        if trimmedName.isEmpty { return .nameMissing }
        if length(name) > Self.maxNameLength { return .nameTooLong }
        if let note, length(note) > Self.maxNoteLength { return .noteTooLong }
        switch kind {
        case .pot:
            if (myTarget?.minor ?? 0) <= 0 { return .targetNotPositive }
            if let people, !Self.peopleRange.contains(people) { return .wrongPeople }
        case .rotating:
            let names = turns ?? []
            if (contribution?.minor ?? 0) <= 0 { return .contributionNotPositive }
            if !Self.peopleRange.contains(names.count) { return .wrongPeople }
            if names.contains(where: { length($0) == 0 }) { return .personMissing }
            if names.contains(where: { length($0) > Self.maxPersonLength }) { return .personTooLong }
            if !(1...names.count).contains(myTurn ?? 0) { return .turnMissing }
        }
        return nil
    }
}

/// Lo que esta persona ha puesto en una junta. No se cambia: se apunta o se borra.
public struct CircleContribution: Identifiable, Hashable, Codable, Sendable {
    public let id: UUID
    public var householdId: UUID
    public var circleId: UUID
    public var amount: Money
    public var madeOn: CalendarDay

    public init(id: UUID = UUID(), householdId: UUID, circleId: UUID, amount: Money, madeOn: CalendarDay) {
        self.id = id
        self.householdId = householdId
        self.circleId = circleId
        self.amount = amount
        self.madeOn = madeOn
    }

    public enum Issue: Equatable, Sendable {
        case amountNotPositive
    }

    public var issue: Issue? { amount.minor <= 0 ? .amountNotPositive : nil }
}

/// Cómo va una junta hoy: lo puesto, lo que falta y, por turnos, a quién le toca. Casos compartidos con Android:
/// `testdata/vectors/savings_circles.json`.
public struct CircleProgress: Identifiable, Hashable, Sendable {
    public let circle: SavingsCircle
    /// Los aportes propios, el último primero.
    public let contributions: [CircleContribution]
    public let put: Money
    public let today: CalendarDay

    public init(_ circle: SavingsCircle, contributions: [CircleContribution], today: CalendarDay) {
        self.circle = circle
        self.today = today
        self.contributions = contributions.filter { $0.circleId == circle.id }.sorted {
            $0.madeOn == $1.madeOn ? $0.id.uuidString < $1.id.uuidString : $0.madeOn > $1.madeOn
        }
        put = self.contributions.reduce(Money.zero) { $0 + $1.amount }
    }

    public var id: UUID { circle.id }
    private var names: [String] { circle.turns ?? [] }
    private var each: Int { circle.contribution?.minor ?? 0 }

    /// Lo que pone esta persona en total: «Tu parte» o su aporte en cada turno.
    public var target: Money { circle.kind == .pot ? circle.myTarget ?? .zero : Money(minor: each * names.count) }
    public var remaining: Money { Money(minor: max(0, target.minor - put.minor)) }
    public var isComplete: Bool { remaining.minor == 0 }
    public var fraction: Double { target.minor > 0 ? min(1, max(0, Double(put.minor) / Double(target.minor))) : 0 }
    /// Hacia abajo: 100 solo cuando está todo.
    public var percent: Int { target.minor > 0 ? min(100, put.minor * 100 / target.minor) : 0 }

    /// El día del turno o del aporte previsto número `n`, desde 1.
    public func turnDay(_ n: Int) -> CalendarDay { circle.cadence.recurrence.occurrence(n - 1, from: circle.startsOn) }

    // MARK: Bote común

    /// El próximo aporte previsto: el primero desde hoy, salvo que hoy ya se haya aportado. Nil si ya está todo.
    public var nextDay: CalendarDay? {
        guard circle.kind == .pot, !isComplete else { return nil }
        let first = contributions.first?.madeOn == today ? today.adding(days: 1) : today
        var n = 1
        while turnDay(n) < first { n += 1 }
        return turnDay(n)
    }

    // MARK: Por turnos

    /// Lo que cobra cada persona en su turno.
    public var payout: Money { Money(minor: each * names.count) }

    /// El turno en curso, desde 1; 0 si no ha empezado. Cada turno dura hasta el día antes del siguiente.
    public var currentTurn: Int { names.indices.filter { turnDay($0 + 1) <= today }.count }

    /// El último día del turno en curso.
    public var turnEnds: CalendarDay? { currentTurn == 0 ? nil : turnDay(currentTurn + 1).adding(days: -1) }

    /// Ya ha pasado el último turno.
    public var isFinished: Bool { circle.kind == .rotating && turnEnds.map { $0 < today } ?? false }

    /// Los turnos que caben, en su orden: el que está en curso siempre entre ellos.
    public func turns(fitting count: Int) -> Range<Int> {
        guard names.count > count else { return 1..<(names.count + 1) }
        let first = min(max(1, currentTurn - count / 2), names.count - count + 1)
        return first..<(first + count)
    }

    public var myTurn: Int { circle.myTurn ?? 0 }
    public var myDay: CalendarDay? { myTurn > 0 ? turnDay(myTurn) : nil }

    /// Quién cobra ahora, según el orden apuntado.
    public var collector: String? { currentTurn == 0 || isFinished ? nil : names[currentTurn - 1] }

    /// El turno en curso es el de este mes, para poder decir «este mes».
    public var isThisMonth: Bool { circle.cadence == .month && currentTurn > 0 && MonthKey(turnDay(currentTurn)) == MonthKey(today) }
    public var isMyTurn: Bool { !isFinished && currentTurn > 0 && currentTurn == myTurn }

    /// Ha llegado el turno propio y aún no se ha dicho que se recibió.
    public var awaitsPayout: Bool { circle.payoutReceivedOn == nil && myDay.map { $0 <= today } ?? false }

    /// Lo que debería estar puesto ya y no lo está, contando el turno en curso.
    public var due: Money { Money(minor: max(0, each * currentTurn - put.minor)) }

    /// Lo que falta de turnos anteriores al que está en curso.
    public var late: Money { Money(minor: max(0, each * (isFinished ? names.count : max(0, currentTurn - 1)) - put.minor)) }

    /// Lo que se propone aportar. Bote común: lo mismo que la última vez, sin pasarse de lo que falta (nil si es la primera).
    /// Por turnos: lo que se debe ya o, si está al día, el aporte de un turno. Nil si ya está todo.
    public var suggested: Money? {
        guard !isComplete else { return nil }
        switch circle.kind {
        case .pot: return contributions.first.map { Money(minor: min($0.amount.minor, remaining.minor)) }
        case .rotating: return Money(minor: min(due.minor > 0 ? due.minor : each, remaining.minor))
        }
    }

    /// Las juntas sin archivar, en el orden en que se enseñan: primero las que siguen en marcha, y luego por nombre.
    public static func active(_ circles: [SavingsCircle], contributions: [CircleContribution], today: CalendarDay) -> [CircleProgress] {
        func isOver(_ item: CircleProgress) -> Bool { item.circle.kind == .pot ? item.isComplete : item.isFinished && !item.awaitsPayout }
        let all = byName(circles.filter { !$0.isArchived }, contributions: contributions, today: today)
        return all.filter { !isOver($0) } + all.filter(isOver)
    }

    public static func archived(_ circles: [SavingsCircle], contributions: [CircleContribution], today: CalendarDay) -> [CircleProgress] {
        byName(circles.filter(\.isArchived), contributions: contributions, today: today)
    }

    private static func byName(_ circles: [SavingsCircle], contributions: [CircleContribution], today: CalendarDay) -> [CircleProgress] {
        circles.sorted { ($0.trimmedName.lowercased(), $0.id.uuidString) < ($1.trimmedName.lowercased(), $1.id.uuidString) }
            .map { CircleProgress($0, contributions: contributions, today: today) }
    }
}

/// Las juntas de quien ha entrado. Nadie más las ve, tampoco el resto del hogar.
public protocol SavingsCircleService: Sendable {
    /// También las archivadas.
    func savingsCircles(in householdId: UUID) async throws -> [SavingsCircle]
    /// Crea una junta, que nace sin cobrar y sin archivar. Repetirlo devuelve la guardada sin tocarla si coinciden hogar, nombre y
    /// tipo; si no, falla con `TransferDraft.storedWithOtherData`.
    func createSavingsCircle(_ circle: SavingsCircle) async throws -> SavingsCircle
    /// Cambia la junta, menos su tipo, si sigue en la versión leída; si no, `AppError.movementChanged`.
    func updateSavingsCircle(_ circle: SavingsCircle) async throws -> SavingsCircle
    /// Se lleva sus aportes. Repetirlo no falla.
    func deleteSavingsCircle(_ circleId: UUID) async throws
    /// Los aportes propios a todas las juntas del hogar.
    func circleContributions(in householdId: UUID) async throws -> [CircleContribution]
    /// Repetirlo devuelve el guardado si coinciden junta, importe y día; si no, falla con `TransferDraft.storedWithOtherData`.
    func createCircleContribution(_ contribution: CircleContribution) async throws -> CircleContribution
    /// Repetirlo no falla.
    func deleteCircleContribution(_ contributionId: UUID) async throws
}

/// Las juntas y sus aportes en un CSV, con el mismo formato que `MovementsCSV`: una fila por aporte, y una por cada junta sin ellos.
public enum SavingsCirclesCSV {
    public static let header = ["Junta", "Tipo", "Tu parte", "Aporte por turno", "Turnos", "Tu turno", "Empieza", "Cobrado el", "Nota",
                                "Fecha del aporte", "Importe", "Moneda"]

    public static func data(_ circles: [SavingsCircle], contributions: [CircleContribution]) -> Data {
        let rows = circles.sorted { ($0.trimmedName, $0.id.uuidString) < ($1.trimmedName, $1.id.uuidString) }.flatMap { circle -> [[String]] in
            let info = [MovementsCSV.field(circle.trimmedName), circle.kind == .pot ? "Bote común" : "Por turnos",
                        circle.myTarget.map(MovementsCSV.amountText) ?? "", circle.contribution.map(MovementsCSV.amountText) ?? "",
                        MovementsCSV.field((circle.turns ?? []).joined(separator: ", ")), circle.myTurn.map(String.init) ?? "",
                        MovementsCSV.dayText(circle.startsOn), circle.payoutReceivedOn.map(MovementsCSV.dayText) ?? "", MovementsCSV.field(circle.note ?? "")]
            let own = contributions.filter { $0.circleId == circle.id }.sorted { ($0.madeOn, $0.id.uuidString) < ($1.madeOn, $1.id.uuidString) }
            guard !own.isEmpty else { return [info + ["", "", ""]] }
            return own.map { info + [MovementsCSV.dayText($0.madeOn), MovementsCSV.amountText($0.amount), MovementsCSV.field($0.amount.currency)] }
        }
        return MovementsCSV.data(rows: [header] + rows)
    }

    public static func fileName(on day: CalendarDay = CalendarDay()) -> String { "juntas-\(day.iso).csv" }
}

// MARK: Columnas de Supabase

extension SavingsCircle {
    enum CodingKeys: String, CodingKey {
        case id, name, kind, cadence, people, turns, note
        case householdId = "household_id"
        case startsOn = "starts_on"
        case myTargetMinor = "my_target_minor"
        case contributionMinor = "contribution_minor"
        case myTurn = "my_turn"
        case payoutReceivedOn = "payout_received_on"
        case archivedAt = "archived_at"
        case updatedAt = "updated_at"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(UUID.self, forKey: .id)
        householdId = try c.decode(UUID.self, forKey: .householdId)
        name = try c.decode(String.self, forKey: .name)
        kind = try c.decode(CircleKind.self, forKey: .kind)
        cadence = try c.decode(CircleCadence.self, forKey: .cadence)
        startsOn = try c.decode(CalendarDay.self, forKey: .startsOn)
        myTarget = try c.decodeIfPresent(Int.self, forKey: .myTargetMinor).map { Money(minor: $0) }
        people = try c.decodeIfPresent(Int.self, forKey: .people)
        contribution = try c.decodeIfPresent(Int.self, forKey: .contributionMinor).map { Money(minor: $0) }
        turns = try c.decodeIfPresent([String].self, forKey: .turns)
        myTurn = try c.decodeIfPresent(Int.self, forKey: .myTurn)
        payoutReceivedOn = try c.decodeIfPresent(CalendarDay.self, forKey: .payoutReceivedOn)
        note = try c.decodeIfPresent(String.self, forKey: .note)
        archivedAt = try c.decodeIfPresent(ServerDate.self, forKey: .archivedAt)?.date
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
    }

    /// Codifica todas las columnas que lee `init(from:)`, para guardarlas y volver a leerlas igual.
    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(householdId, forKey: .householdId)
        try c.encode(name, forKey: .name)
        try c.encode(kind, forKey: .kind)
        try c.encode(cadence, forKey: .cadence)
        try c.encode(startsOn, forKey: .startsOn)
        try c.encode(myTarget?.minor, forKey: .myTargetMinor)
        try c.encode(people, forKey: .people)
        try c.encode(contribution?.minor, forKey: .contributionMinor)
        try c.encode(turns, forKey: .turns)
        try c.encode(myTurn, forKey: .myTurn)
        try c.encode(payoutReceivedOn, forKey: .payoutReceivedOn)
        try c.encode(note, forKey: .note)
        try c.encode(archivedAt.map(ServerDate.init), forKey: .archivedAt)
        try c.encodeIfPresent(updatedAt, forKey: .updatedAt)
    }
}

extension CircleContribution {
    enum CodingKeys: String, CodingKey {
        case id
        case householdId = "household_id"
        case circleId = "circle_id"
        case amountMinor = "amount_minor"
        case madeOn = "made_on"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(UUID.self, forKey: .id)
        householdId = try c.decode(UUID.self, forKey: .householdId)
        circleId = try c.decode(UUID.self, forKey: .circleId)
        amount = Money(minor: try c.decode(Int.self, forKey: .amountMinor))
        madeOn = try c.decode(CalendarDay.self, forKey: .madeOn)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(householdId, forKey: .householdId)
        try c.encode(circleId, forKey: .circleId)
        try c.encode(amount.minor, forKey: .amountMinor)
        try c.encode(madeOn, forKey: .madeOn)
    }
}
