import Foundation

// Pagos fijos que se apuntan solos: al llegar el día de un cargo se crea un «pendiente»
// que no cuenta en saldos ni presupuesto hasta que lo confirmas. Si el cargo llega antes
// por CSV (o lo apuntas a mano), se empareja con ese movimiento y no se duplica.

public enum ChargeStatus: String, Codable, Sendable, CaseIterable {
    case pending, confirmed, skipped
}

/// De dónde salió el movimiento que paga un cargo (ORC-490). Lo pone el servidor; las apps lo leen y no lo escriben.
public enum MovementOrigin: String, Codable, Sendable {
    /// Lo apuntó la app al marcar el pago: «No está pagado» lo borra.
    case created
    /// Ya estaba (del CSV o a mano) y se emparejó: «No es este movimiento» lo deja en su sitio.
    case matched
}

/// Un movimiento que una persona ha dicho que no es del cargo de ese día (ORC-490, `recurring_charge_rejections`). El servidor no
/// acepta volver a unirlos: falla con `AppError.notThisMovement`.
public struct ChargeRejection: Hashable, Codable, Sendable {
    public var householdId: UUID
    public var seriesId: UUID
    public var dueOn: CalendarDay
    public var transactionId: UUID

    public init(householdId: UUID, seriesId: UUID, dueOn: CalendarDay, transactionId: UUID) {
        self.householdId = householdId
        self.seriesId = seriesId
        self.dueOn = dueOn
        self.transactionId = transactionId
    }

    enum CodingKeys: String, CodingKey {
        case householdId = "household_id"
        case seriesId = "series_id"
        case dueOn = "due_on"
        case transactionId = "transaction_id"
    }

    /// Si vale para el cargo del día `due` de `series`: en un pago de una vez, siempre; si no, si caen en el mismo periodo (semana
    /// de lunes a domingo, o mes) o a menos de medio intervalo. Como `private.rejection_applies` del servidor.
    public func applies(to due: CalendarDay, of series: RecurringSeries) -> Bool {
        guard series.id == seriesId else { return false }
        if series.isOneOff { return true }
        let unit = series.recurrence.unit
        func start(_ day: CalendarDay) -> CalendarDay {
            unit == .week ? day.adding(days: -day.weekdayIndex) : day.adding(days: 1 - day.day)
        }
        func closeBefore(_ day: CalendarDay, _ later: CalendarDay) -> Bool {
            let every = series.recurrence.every
            let next = switch unit {
            case .week: day.adding(days: 7 * every)
            case .month: day.adding(months: every)
            case .year: day.adding(months: 12 * every)
            }
            return day < later && 2 * day.days(until: later) < day.days(until: next)
        }
        return start(dueOn) == start(due) || closeBefore(dueOn, due) || closeBefore(due, dueOn)
    }
}

/// Un cargo concreto de un pago fijo.
public struct RecurringCharge: Identifiable, Hashable, Codable, Sendable {
    public let id: UUID
    public var householdId: UUID
    public var seriesId: UUID
    public var dueOn: CalendarDay
    /// Con signo, como los movimientos: negativo es un gasto.
    public var amount: Money
    public var status: ChargeStatus
    /// El movimiento que lo confirma.
    public var transactionId: UUID?
    /// Versión de la fila: el `updated_at` del servidor tal cual llegó (como `Movement.updatedAt`). Se devuelve igual al cambiarlo.
    public var updatedAt: String?
    /// De dónde salió su movimiento. Nulo sin movimiento, o pagado antes de ORC-490, cuando no se guardaba.
    public var movementOrigin: MovementOrigin?
    /// El importe previsto (ORC-465): el que vuelve a tener al pasar a «por pagar». Nulo si el servidor no lo ha dicho.
    public var expected: Money?

    /// Lo que se esperaba pagar: el previsto, o su importe si no se sabe.
    public var planned: Money { expected ?? amount }

    public init(id: UUID = UUID(), householdId: UUID, seriesId: UUID, dueOn: CalendarDay, amount: Money,
                status: ChargeStatus = .pending, transactionId: UUID? = nil, updatedAt: String? = nil,
                movementOrigin: MovementOrigin? = nil, expected: Money? = nil) {
        self.updatedAt = updatedAt
        self.movementOrigin = movementOrigin
        self.expected = expected
        self.id = id
        self.householdId = householdId
        self.seriesId = seriesId
        self.dueOn = dueOn
        self.amount = amount
        self.status = status
        self.transactionId = transactionId
    }

    public var isPending: Bool { status == .pending }

    enum CodingKeys: String, CodingKey {
        case id, status
        case householdId = "household_id"
        case seriesId = "series_id"
        case dueOn = "due_on"
        case amountMinor = "amount_minor"
        case transactionId = "transaction_id"
        case updatedAt = "updated_at"
        case movementOrigin = "movement_origin"
        case expectedMinor = "expected_minor"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(UUID.self, forKey: .id)
        householdId = try c.decode(UUID.self, forKey: .householdId)
        seriesId = try c.decode(UUID.self, forKey: .seriesId)
        dueOn = try c.decode(CalendarDay.self, forKey: .dueOn)
        amount = Money(minor: try c.decode(Int.self, forKey: .amountMinor))
        status = try c.decode(ChargeStatus.self, forKey: .status)
        transactionId = try c.decodeIfPresent(UUID.self, forKey: .transactionId)
        updatedAt = try c.decodeIfPresent(String.self, forKey: .updatedAt)
        movementOrigin = try c.decodeIfPresent(MovementOrigin.self, forKey: .movementOrigin)
        expected = try c.decodeIfPresent(Int.self, forKey: .expectedMinor).map { Money(minor: $0) }
    }

    /// Codifica todas las columnas que lee `init(from:)`, para guardarlas y volver a leerlas igual.
    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(householdId, forKey: .householdId)
        try c.encode(seriesId, forKey: .seriesId)
        try c.encode(dueOn, forKey: .dueOn)
        try c.encode(amount.minor, forKey: .amountMinor)
        try c.encode(status, forKey: .status)
        try c.encode(transactionId, forKey: .transactionId)
        try c.encodeIfPresent(updatedAt, forKey: .updatedAt)
        try c.encodeIfPresent(movementOrigin, forKey: .movementOrigin)
        try c.encodeIfPresent(expected?.minor, forKey: .expectedMinor)
    }
}

/// Un pendiente listo para enseñar: el cargo con su pago fijo.
public struct PendingCharge: Identifiable, Hashable, Sendable {
    public var charge: RecurringCharge
    public var series: RecurringSeries

    public init(charge: RecurringCharge, series: RecurringSeries) {
        self.charge = charge
        self.series = series
    }

    public var id: UUID { charge.id }
}

public enum PendingCharges {
    /// Cuántos días hacia atrás se miran como mucho, para no llenar la lista de cargos viejos.
    public static let lookbackDays = 62
    /// Margen de días entre el cargo previsto y el movimiento real para emparejarlos.
    public static let matchWindowDays = 5

    /// El primer día desde el que un pago fijo pide confirmar sus cargos.
    private static func firstAsked(_ item: RecurringSeries, today: CalendarDay) -> CalendarDay {
        max(item.startsOn, item.pendingFrom ?? today, today.adding(days: -lookbackDays))
    }

    /// Si el cargo de ese día, sin apuntar todavía, tiene que confirmarse.
    static func asks(_ item: RecurringSeries, due: CalendarDay, today: CalendarDay) -> Bool {
        !item.isArchived && item.createsPending && due >= firstAsked(item, today: today)
    }

    /// Los cargos que han llegado (hasta hoy) y aún no están apuntados.
    public static func missing(series: [RecurringSeries], existing: [RecurringCharge],
                               today: CalendarDay) -> [RecurringCharge] {
        let known = Set(existing.map { "\($0.seriesId.uuidString)|\($0.dueOn.iso)" })
        var result: [RecurringCharge] = []
        for item in series where !item.isArchived && item.createsPending {
            for due in item.occurrences(from: firstAsked(item, today: today), through: today)
            where !known.contains("\(item.id.uuidString)|\(due.iso)") {
                let amount = item.amount(on: due)
                result.append(RecurringCharge(householdId: item.householdId, seriesId: item.id, dueOn: due,
                                              amount: item.kind == .income ? amount : -amount))
            }
        }
        return result.sorted { $0.dueOn != $1.dueOn ? $0.dueOn < $1.dueOn : $0.seriesId.uuidString < $1.seriesId.uuidString }
    }

    /// Pendientes con su serie, del más antiguo al más nuevo.
    public static func pending(charges: [RecurringCharge], series: [RecurringSeries]) -> [PendingCharge] {
        let byId = Dictionary(series.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        return charges.filter(\.isPending)
            .compactMap { charge in byId[charge.seriesId].map { PendingCharge(charge: charge, series: $0) } }
            .sorted { $0.charge.dueOn != $1.charge.dueOn ? $0.charge.dueOn < $1.charge.dueOn : $0.series.trimmedName < $1.series.trimmedName }
    }

    /// Empareja cada pendiente con un movimiento que ya está apuntado: misma cuenta (si la serie tiene cuenta), mismo signo y como
    /// mucho a `matchWindowDays` días. Además se mira a qué pagos nombra el movimiento (`namedBy`):
    ///  - el mismo importe vale, salvo que nombre a otro pago de importe parecido y no a este;
    ///  - un importe parecido (±25 %) solo vale si nombra a este pago y a ningún otro.
    ///
    /// Si valen varios, gana el que nombra al pago, después el del día más cercano y después el anterior. Primero se reparten los
    /// importes exactos de todos los pagos y después los parecidos; dentro de cada vuelta, en el orden de `pending`. Con la duda
    /// no se empareja y sigue en «Por confirmar» (ORC-457, `testdata/vectors/charge_matches.json`). Cada movimiento sirve para un
    /// solo cargo, y los que ya confirman otro cargo no cuentan. Devuelve (cargo, movimiento).
    ///
    /// `allowed`: si ese cargo se puede unir con ese movimiento. No, por ejemplo, si el movimiento es de otro cargo a medio
    /// deshacer (ORC-456). Se mira antes de elegir, para que el apartado no tape a otro movimiento que sí vale.
    public static func matches(charges: [RecurringCharge], series: [RecurringSeries], movements: [Movement],
                               allowed: (_ charge: UUID, _ movement: UUID) -> Bool = { _, _ in true })
        -> [(charge: UUID, movement: UUID)] {
        let names = Dictionary(series.map { ($0.id, significantWords($0.trimmedName)) }, uniquingKeysWith: { first, _ in first })
        var used = Set(charges.compactMap(\.transactionId))
        var result: [(charge: UUID, movement: UUID)] = []
        let open = pending(charges: charges, series: series)
        for exact in [true, false] {
            let paired = Set(result.map(\.charge))
            for item in open where !paired.contains(item.id) {
                let charge = item.charge
                func distance(_ m: Movement) -> Int { abs(charge.dueOn.days(until: m.bookedOn)) }
                let fitting: [(movement: Movement, named: Bool)] = movements.compactMap { m in
                    let amountFits = exact ? m.amount.minor == charge.amount.minor : similar(charge.amount.minor, m.amount.minor)
                    guard amountFits, !used.contains(m.id), distance(m) <= matchWindowDays,
                          m.amount.isNegative == charge.amount.isNegative else { return nil }
                    if let account = item.series.accountId, m.accountId != account { return nil }
                    guard allowed(charge.id, m.id) else { return nil }
                    let named = namedBy(m, charge: charge, series: series, open: open, names: names)
                    let isNamed = named.series.contains(item.series.id)
                    let fits = exact ? isNamed || !named.similarAmount : isNamed && named.series.count == 1
                    return fits ? (m, isNamed) : nil
                }
                let best = fitting.min { a, b in
                    if a.named != b.named { return a.named }
                    if distance(a.movement) != distance(b.movement) { return distance(a.movement) < distance(b.movement) }
                    return a.movement.bookedOn < b.movement.bookedOn
                }
                guard let best else { continue }
                used.insert(best.movement.id)
                result.append((charge.id, best.movement.id))
            }
        }
        return result
    }

    /// Los pagos de los que `movement` lleva más palabras y, a igualdad, los de importe parecido (`similarAmount`). Se miran los no
    /// archivados que no hayan terminado más de `matchWindowDays` días antes, tengan o no cargo pendiente; los archivados con un
    /// cargo de `open` a esos días o menos, que el movimiento aún podría pagar, y siempre el de `charge`, con el importe de ese cargo.
    private static func namedBy(_ movement: Movement, charge: RecurringCharge, series: [RecurringSeries], open: [PendingCharge],
                                names: [UUID: [String]]) -> (series: Set<UUID>, similarAmount: Bool) {
        let text = splitWords(movement.description + " " + (movement.payee ?? "")).filter { $0.count >= 3 }
        let oldestEnd = movement.bookedOn.adding(days: -matchWindowDays)
        let near = Set(open.filter { abs($0.charge.dueOn.days(until: movement.bookedOn)) <= matchWindowDays }.map(\.series.id))
        let found: [NamedSeries] = series.compactMap { item in
            let own = item.id == charge.seriesId
            if !own, !near.contains(item.id), item.isArchived || (item.endsOn.map { $0 < oldestEnd } ?? false) { return nil }
            let count = (names[item.id] ?? []).filter { word in text.contains { sameWord(word, $0) } }.count
            guard count > 0 else { return nil }
            let expected = own ? charge.amount.minor : (item.kind == .income ? 1 : -1) * item.amount(on: movement.bookedOn).minor
            return NamedSeries(id: item.id, count: count, close: similar(expected, movement.amount.minor))
        }
        let most = found.map(\.count).max()
        let top = found.filter { $0.count == most }
        let close = top.filter(\.close)
        return (Set((close.isEmpty ? top : close).map(\.id)), !close.isEmpty)
    }

    /// Un pago al que nombra un movimiento: cuántas palabras suyas lleva y si el importe se parece.
    private struct NamedSeries { let id: UUID, count: Int, close: Bool }

    /// Mismo signo y como mucho un 25 % de diferencia.
    private static func similar(_ expected: Int, _ real: Int) -> Bool {
        expected != 0 && (expected < 0) == (real < 0) && abs(real - expected) * 4 <= abs(expected)
    }

    /// Palabras del nombre que sirven para reconocerlo: de 3 letras o más, que no sean solo números ni estén en `ignoredWords`.
    static func significantWords(_ name: String) -> [String] {
        var seen = Set<String>()
        return splitWords(name).filter { word in
            word.count >= 3 && !word.allSatisfy(\.isNumber) && !ignoredWords.contains(word) && seen.insert(word).inserted
        }
    }

    /// El texto plegado como la huella de importación (`CSVMapping.normalize`, igual que en Android), en palabras.
    private static func splitWords(_ text: String) -> [String] {
        CSVMapping.normalize(text).split { !$0.isLetter && !$0.isNumber }.map(String.init)
    }

    /// La misma palabra, una el plural de la otra o, desde 6 letras, la del pago seguida de algo más: «Disney+» y «DISNEYPLUS».
    private static func sameWord(_ word: String, _ text: String) -> Bool {
        [word, word + "s", word + "es"].contains(text) || [text + "s", text + "es"].contains(word)
            || (word.count >= 6 && text.hasPrefix(word))
    }

    /// No distinguen un pago de otro: artículos, preposiciones y lo que lleva casi cualquier recibo. Sin tildes. La misma lista que
    /// `ignoredWords` de `testdata/vectors/charge_matches.json`.
    static let ignoredWords: Set<String> = [
        "del", "las", "los", "una", "unas", "unos", "con", "por", "para", "sin", "que", "desde", "hasta", "entre", "sobre",
        "recibo", "recibos", "pago", "pagos", "cuota", "cuotas", "cargo", "cargos", "factura", "facturas", "adeudo", "adeudos",
        "domiciliacion", "domiciliaciones", "mensual", "mensuales", "mensualidad", "mensualidades", "anual", "anuales",
        "compra", "compras", "tarjeta", "tarjetas", "transferencia", "transferencias", "bizum",
        "enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "setiembre", "octubre", "noviembre",
        "diciembre", "ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "sept", "oct", "nov", "dic",
        "mes", "meses", "ano", "anos", "trimestre", "trimestres", "trimestral", "trimestrales",
        "semestre", "semestres", "semestral", "semestrales", "anualidad", "anualidades",
        "movil", "moviles", "tarj", "transf", "internet", "online", "com", "www"
    ]
}
