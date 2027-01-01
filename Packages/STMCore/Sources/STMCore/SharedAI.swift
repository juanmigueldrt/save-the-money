import Foundation

// La IA con la clave del dueño, en el servidor (ORC-550): lo que se manda a la función `ia-importar`, lo que vuelve y el
// panel del dueño. El contrato es docs/ia-en-el-servidor.md. El dinero son céntimos de dólar enteros.

/// Lo que puede hacer esta cuenta con la clave compartida (`rpc/ia_estado`).
public struct SharedAIStatus: Hashable, Sendable, Decodable {
    public var isAuthorized: Bool
    public var isActive: Bool
    public var isOwner: Bool
    /// Nulo: sin límite propio (la cuenta del dueño).
    public var limitCents: Int?
    public var spentCents: Int
    public var leftCents: Int
    public var period: SharedAIPeriod

    public static let unauthorized = SharedAIStatus(isAuthorized: false)

    public init(isAuthorized: Bool, isActive: Bool = false, isOwner: Bool = false, limitCents: Int? = nil, spentCents: Int = 0,
                leftCents: Int = 0, period: SharedAIPeriod = SharedAIPeriod()) {
        self.isAuthorized = isAuthorized
        self.isActive = isActive
        self.isOwner = isOwner
        self.limitCents = limitCents
        self.spentCents = spentCents
        self.leftCents = leftCents
        self.period = period
    }

    enum CodingKeys: String, CodingKey {
        case isAuthorized = "autorizada", isActive = "activa", isOwner = "es_dueno"
        case limitCents = "tope_centimos", spentCents = "gastado_centimos", leftCents = "queda_centimos"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        // Sin «autorizada» no se sabe: falla la lectura, que no es lo mismo que no tener acceso.
        guard try c.decode(Bool.self, forKey: .isAuthorized) else { self = .unauthorized; return }
        self.init(isAuthorized: true, isActive: try c.decode(Bool.self, forKey: .isActive),
                  isOwner: try c.decodeIfPresent(Bool.self, forKey: .isOwner) ?? false,
                  limitCents: try c.decodeIfPresent(Int.self, forKey: .limitCents),
                  spentCents: try c.decode(Int.self, forKey: .spentCents), leftCents: try c.decode(Int.self, forKey: .leftCents),
                  period: try SharedAIPeriod(from: decoder))
    }
}

/// Con qué clave va lo que se pide, según el acceso, la clave guardada y lo elegido. Igual en Android (`Via`); vector
/// `ia_compartida.json`. Nunca se pasa sola a la clave de la persona: lo pagaría ella.
public enum AIRoute: Hashable, Sendable {
    case own, shared
    /// Sin acceso ni clave.
    case needsKey
    /// Había elegido la compartida y ya no tiene acceso. Tiene la suya, pero no se usa sin que lo diga.
    case withdrawn
    /// No se ha podido leer el acceso. No es lo mismo que no tenerlo.
    case unknown

    /// `status` nulo: no se sabe. `choseShared` nulo: aún no ha elegido, y sigue con la suya si la tiene.
    public init(status: SharedAIStatus?, hasOwnKey: Bool, choseShared: Bool?) {
        self = switch status?.isAuthorized {
        case _ where hasOwnKey && choseShared != true: .own
        case true?: .shared
        case false?: hasOwnKey ? .withdrawn : .needsKey
        case nil: .unknown
        }
    }
}

/// El mes del gasto y cuándo se renueva. Los dos salen del servidor: aquí no se mira el reloj.
public struct SharedAIPeriod: Hashable, Sendable, Decodable {
    /// 1...12, de «2026-12».
    public var month: Int?
    /// El instante en que se renueva; se enseña en la hora local (docs/ia-en-el-servidor.md).
    public var renews: Date?

    public init(month: Int? = nil, renews: Date? = nil) {
        self.month = month
        self.renews = renews
    }

    init(month: String?, renews: String?) {
        let parts = (month ?? "").split(separator: "-")
        self.month = parts.count == 2 ? Int(parts[1]).flatMap { (1...12).contains($0) ? $0 : nil } : nil
        self.renews = renews.flatMap { ISO8601DateFormatter().date(from: $0) }
    }

    enum CodingKeys: String, CodingKey { case month = "mes", renews = "renueva" }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.init(month: try c.decodeIfPresent(String.self, forKey: .month), renews: try c.decodeIfPresent(String.self, forKey: .renews))
    }

    /// El día en que se renueva, en la hora de `timeZone`.
    public func renewalDay(in timeZone: TimeZone = .current) -> CalendarDay? {
        guard let renews else { return nil }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let parts = calendar.dateComponents([.year, .month, .day], from: renews)
        return CalendarDay(year: parts.year ?? 0, month: parts.month ?? 0, day: parts.day ?? 0)
    }

    /// El mes siguiente al del gasto, 1...12.
    public var nextMonth: Int? { month.map { $0 % 12 + 1 } }
}

/// Una persona con acceso a la clave del dueño.
public struct SharedAIPerson: Hashable, Sendable, Identifiable, Decodable {
    public var id: UUID
    public var username: String
    /// El nombre visible; nulo si no lo tiene puesto (o si el servidor aún no lo manda).
    public var name: String?
    public var isOwner: Bool
    public var limitCents: Int?
    public var spentCents: Int
    public var isAtLimit: Bool

    public init(id: UUID = UUID(), username: String, name: String? = nil, isOwner: Bool = false, limitCents: Int? = nil,
                spentCents: Int = 0, isAtLimit: Bool = false) {
        self.id = id
        self.username = username
        self.name = name
        self.isOwner = isOwner
        self.limitCents = limitCents
        self.spentCents = spentCents
        self.isAtLimit = isAtLimit
    }

    enum CodingKeys: String, CodingKey {
        case id, username = "usuario", name = "nombre", isOwner = "es_dueno"
        case limitCents = "tope_centimos", spentCents = "gastado_centimos", isAtLimit = "en_su_limite"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.init(id: try c.decode(UUID.self, forKey: .id), username: try c.decode(String.self, forKey: .username),
                  name: try c.decodeIfPresent(String.self, forKey: .name).flatMap(Self.visible),
                  isOwner: try c.decode(Bool.self, forKey: .isOwner), limitCents: try c.decodeIfPresent(Int.self, forKey: .limitCents),
                  spentCents: try c.decode(Int.self, forKey: .spentCents), isAtLimit: try c.decode(Bool.self, forKey: .isAtLimit))
    }

    /// Un nombre de solo espacios es como no tenerlo.
    static func visible(_ name: String) -> String? {
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        return name.isEmpty ? nil : name
    }

    public var displayName: String { name ?? username }
}

/// El panel del dueño (`rpc/ia_panel`).
public struct SharedAIPanel: Hashable, Sendable, Decodable {
    public var isActive: Bool
    /// Anthropic no acepta la clave del servidor. Solo lo sabe el dueño.
    public var isKeyRejected: Bool
    public var limitCents: Int
    public var spentCents: Int
    public var leftCents: Int
    public var period: SharedAIPeriod
    public var people: [SharedAIPerson]

    public init(isActive: Bool, isKeyRejected: Bool = false, limitCents: Int, spentCents: Int, leftCents: Int,
                period: SharedAIPeriod = SharedAIPeriod(), people: [SharedAIPerson]) {
        self.isActive = isActive
        self.isKeyRejected = isKeyRejected
        self.limitCents = limitCents
        self.spentCents = spentCents
        self.leftCents = leftCents
        self.period = period
        self.people = people
    }

    enum CodingKeys: String, CodingKey {
        case isActive = "activa", isKeyRejected = "clave_rechazada", people = "personas"
        case limitCents = "tope_total_centimos", spentCents = "gastado_total_centimos", leftCents = "queda_total_centimos"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.init(isActive: try c.decode(Bool.self, forKey: .isActive), isKeyRejected: try c.decode(Bool.self, forKey: .isKeyRejected),
                  limitCents: try c.decode(Int.self, forKey: .limitCents), spentCents: try c.decode(Int.self, forKey: .spentCents),
                  leftCents: try c.decode(Int.self, forKey: .leftCents), period: try SharedAIPeriod(from: decoder),
                  people: try c.decode([SharedAIPerson].self, forKey: .people))
    }
}

/// Lo que contesta el servidor al cambiar los accesos.
public enum SharedAIPanelError: String, Error, Hashable, Sendable {
    case notFound = "no_existe", alreadyHasAccess = "ya_tiene_acceso", invalidAmount = "cantidad_no_valida", isOwner = "es_dueno"
    /// Un código que esta versión no conoce.
    case unknown
}

/// A quién se ha dado acceso, para comprobar que es quien se quería.
public struct SharedAIGrant: Hashable, Sendable {
    public var id: UUID
    public var username: String
    public var name: String?

    public init(id: UUID, username: String, name: String? = nil) {
        self.id = id
        self.username = username
        self.name = name.flatMap(SharedAIPerson.visible)
    }
}

/// El límite al mes de una persona, escrito en dólares.
public enum SharedAILimit {
    public static let defaultDollars = 20

    /// Céntimos, o nulo si no es una cantidad entre 1 y 100 dólares. Sin coma flotante.
    public static func cents(_ text: String) -> Int? {
        guard let cents = Money(entered: text.trimmingCharacters(in: .whitespacesAndNewlines))?.minor, (100...10_000).contains(cents) else { return nil }
        return cents
    }
}

/// Lo que ha llegado de una llamada HTTP. Su descripción no lleva el cuerpo: puede tener conceptos del banco.
public struct AIHTTPReply: Sendable, CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    public var status: Int
    public var body: Data
    public var retryAfter: String?

    public init(status: Int, body: Data, retryAfter: String? = nil) {
        self.status = status
        self.body = body
        self.retryAfter = retryAfter
    }

    var text: String { String(bytes: body, encoding: .utf8) ?? "" }
    public var description: String { "AIHTTPReply(\(status))" }
    public var debugDescription: String { description }
    public var customMirror: Mirror { Mirror(self, children: ["status": status]) }
}

/// La función `ia-importar` y las funciones del acceso. Cada llamada lanza `AppError.network` sin red, `AppError.notSignedIn` sin
/// sesión y otro `AppError` si falla otra cosa; nunca con lo que se ha mandado ni recibido.
public protocol SharedAIService: Sendable {
    func sharedAIStatus() async throws -> SharedAIStatus
    /// Una tanda, con el cuerpo de `SharedAIRequest.body`. No se repite nunca sola: cada llamada puede costar dinero.
    func sendSharedAIBatch(_ body: Data) async throws -> AIHTTPReply
    /// Pide otro token para la sesión de ahora.
    func renewSession() async throws

    func sharedAIPanel() async throws -> SharedAIPanel
    /// Lanza `SharedAIPanelError` si el servidor no lo acepta. Igual en los de abajo.
    func grantSharedAI(to username: String, limitCents: Int) async throws -> SharedAIGrant
    func setSharedAILimit(_ person: UUID, limitCents: Int) async throws
    func revokeSharedAI(_ person: UUID) async throws
    func setSharedAIActive(_ active: Bool) async throws -> Bool
}

public enum SharedAIRequest {
    /// Lo más largo que admite el servidor en un concepto, en puntos de código.
    static let maxConcept = 300

    private struct Row: Encodable { var fila: Int, fecha: String, concepto: String, importe: Int }
    private struct Body: Encodable { var peticion: String, moneda: String, filas: [Row] }

    /// El cuerpo de una tanda. Los números van tapados ya desde aquí (el servidor los vuelve a tapar) y se cortan después: el corte
    /// no puede dejar medio número a la vista.
    public static func body(request: String, rows: [CSVImportRow], currency: String) -> Data {
        func cut(_ text: String, _ count: Int) -> String {
            String(String.UnicodeScalarView(ConceptMask.mask(text).unicodeScalars.prefix(count)))
        }
        let filas = rows.compactMap { row in
            row.draft.map { Row(fila: row.line, fecha: $0.bookedOn.iso, concepto: cut($0.description, maxConcept), importe: $0.amount.minor) }
        }
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        let body = Body(peticion: cut(request.trimmingCharacters(in: .whitespacesAndNewlines), AIRequest.maxRequest), moneda: currency, filas: filas)
        return (try? encoder.encode(body)) ?? Data()
    }
}

/// Por qué no ha servido una tanda con la clave compartida. Lo decide `codigo`, nunca el estado HTTP.
public enum SharedAIFailure: Error, Hashable, Sendable {
    case noSession
    case notAuthorized
    case turnedOff
    case personLimit(limitCents: Int?, leftCents: Int, period: SharedAIPeriod)
    case totalLimit(period: SharedAIPeriod)
    /// Se espera y se manda la misma tanda: no es un error para la persona.
    case tooMany(retryIn: Int)
    case tooBig
    case invalidRequest
    case unavailable
    /// Un código que esta versión no conoce, o una respuesta sin código que no es un fallo del servidor.
    case unknown
    case refused
    case unreadable

    /// No se lanzan las tandas siguientes.
    public var stops: Bool {
        switch self {
        case .tooBig, .refused, .unreadable: false
        default: true
        }
    }

    init(code: String?, data: JSONValue) {
        func int(_ key: String) -> Int? {
            if case .int(let n) = data[key] ?? .null { return n }
            return nil
        }
        let period = SharedAIPeriod(month: data["mes"]?.string, renews: data["renueva"]?.string)
        self = switch code {
        case "sin_sesion": .noSession
        case "sin_autorizar": .notAuthorized
        case "ia_desactivada": .turnedOff
        case "limite_persona": .personLimit(limitCents: int("tope_centimos"), leftCents: max(0, int("queda_centimos") ?? 0), period: period)
        case "limite_total": .totalLimit(period: period)
        case "demasiadas_seguidas": .tooMany(retryIn: min(max(int("reintentar_en") ?? 60, 1), 3600))
        case "demasiado_grande": .tooBig
        case "peticion_no_valida": .invalidRequest
        case "ia_rechaza": .refused
        case "respuesta_ilegible": .unreadable
        case "ia_no_disponible": .unavailable
        default: .unknown
        }
    }

    /// Lee la respuesta a una tanda. `sent`: número de fila → importe, como en `AIResponse.answer`.
    public static func read(_ reply: AIHTTPReply, sent: [Int: Int]) -> Result<AIAnswer, SharedAIFailure> {
        if let error = JSONValue.parse(reply.text)?["error"] { return .failure(SharedAIFailure(code: error["codigo"]?.string, data: error)) }
        // Sin código no hay contrato que leer: un 5xx es de algo que va por delante de la función, y la IA no responde.
        guard (200..<300).contains(reply.status) else { return .failure((500..<600).contains(reply.status) ? .unavailable : .unknown) }
        return AIResponse.answer(reply.text, sent: sent).mapError { _ in .unreadable }
    }
}
