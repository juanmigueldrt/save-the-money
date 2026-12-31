import Foundation
import STMCore

/// Dólares de la clave compartida, desde céntimos enteros: así cobra Anthropic. Sin coma flotante.
enum Dollars {
    /// «8,80 $».
    static func text(_ cents: Int) -> String { exact(cents) + "\u{00A0}$" }
    /// Un límite: «20 $», o «20,50 $» si no es redondo.
    static func short(_ cents: Int) -> String { rounded(cents) + "\u{00A0}$" }
    /// Lo que lee VoiceOver de un gasto: «8,80 dólares».
    static func spoken(_ cents: Int) -> String { inWords(exact(cents)) }
    /// Y de un límite: «20 dólares», «1 dólar».
    static func spokenShort(_ cents: Int) -> String { inWords(rounded(cents)) }
    private static func inWords(_ number: String) -> String {
        number == "1" ? String(localized: "1 dólar") : String(localized: "\(number) dólares")
    }
    /// Para el campo del límite: «20» o «20,50».
    static func rounded(_ cents: Int) -> String { cents % 100 == 0 ? String(exact(cents).dropLast(3)) : exact(cents) }

    /// «8,80», «1.234,50».
    private static func exact(_ cents: Int) -> String {
        let rest = abs(cents) % 100
        var whole = "\(abs(cents) / 100)"
        for place in stride(from: 3, to: 12, by: 4) where whole.count > place {
            whole.insert(".", at: whole.index(whole.endIndex, offsetBy: -place))
        }
        return "\(cents < 0 ? "−" : "")\(whole),\(rest < 10 ? "0" : "")\(rest)"
    }
}

/// El mes y la renovación del gasto, que manda el servidor.
extension SharedAIPeriod {
    private static func name(_ month: Int) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = AppRegion.locale
        return calendar.monthSymbols[month - 1]
    }

    /// «diciembre».
    var monthName: String? { month.map(Self.name) }
    var nextMonthName: String? { nextMonth.map(Self.name) }

    /// «1 de enero».
    func renewalText(in timeZone: TimeZone = .current) -> String? {
        renewalDay(in: timeZone).map { String(localized: "\($0.day) de \(Self.name($0.month))") }
    }

    /// « Se renueva el 1 de enero.», detrás de otra frase; nada si el servidor no lo dice.
    func renewalSentence(in timeZone: TimeZone = .current) -> String {
        renewalText(in: timeZone).map { " " + String(localized: "Se renueva el \($0).") } ?? ""
    }
}

/// Lo que se enseña cuando la IA no ha podido: título, detalle y qué se puede hacer. Uno por cada `codigo` del contrato
/// (docs/ia-en-el-servidor.md). Ninguno bloquea «Importar».
struct AINoticeText: Equatable {
    enum Tone { case plain, error }
    enum Action: Equatable {
        case retry
        /// Con la compartida: «Usar mi clave» si ya hay una guardada, «Usar mi propia clave» si no. Solo si la persona lo toca.
        case useOwnKey
        /// La misma, con el texto «Poner mi clave» cuando no hay ninguna.
        case putKey
        case changeKey
        case openLimits, openBilling

        /// Sirve para mirar lo que ha quedado sin mirar.
        var continues: Bool { self != .openLimits && self != .openBilling }

        func title(hasOwnKey: Bool) -> String {
            switch self {
            case .retry: String(localized: "Reintentar")
            case .useOwnKey where hasOwnKey, .putKey where hasOwnKey: String(localized: "Usar mi clave")
            case .useOwnKey: String(localized: "Usar mi propia clave")
            case .putKey: String(localized: "Poner mi clave")
            case .changeKey: String(localized: "Cambiar la clave")
            case .openLimits: String(localized: "Ver mi tope")
            case .openBilling: String(localized: "Añadir saldo")
            }
        }
    }

    var systemImage: String
    var title: String
    var detail: String
    /// Lo que lee VoiceOver: lo mismo, con «dólares» en vez de «$».
    var spokenTitle: String
    var spokenDetail: String
    var tone = Tone.plain
    var actions: [Action] = []

    /// Al llegar se lee entero, sin mover el foco.
    var announcement: String { "\(spokenTitle). \(spokenDetail)" }

    init(_ systemImage: String, _ title: String, _ detail: String, tone: Tone = .plain, actions: [Action] = []) {
        self.systemImage = systemImage
        self.title = title
        self.detail = detail
        spokenTitle = title
        spokenDetail = detail
        self.tone = tone
        self.actions = actions
    }

    /// `hasOwnKey`: hay una clave propia guardada en este dispositivo.
    init(_ problem: AIProblem, hasOwnKey: Bool = false, timeZone: TimeZone = .current) {
        switch problem {
        case .offline:
            self.init("wifi.slash", String(localized: "Sin conexión"), String(localized: "Tu petición sigue aquí y no se ha cambiado ninguna fila."),
                      tone: .error, actions: [.retry])
        case .own(let failure): self.init(own: failure)
        case .shared(let failure): self.init(shared: failure, hasOwnKey: hasOwnKey, timeZone: timeZone)
        }
    }

    private static var notWell: AINoticeText {
        AINoticeText("info.circle", String(localized: "No ha salido bien"),
                     String(localized: "Anthropic no ha contestado algo que se pueda usar. Prueba con otras palabras o sigue a mano."))
    }

    private init(own failure: AIFailure) {
        switch failure {
        case .busy(let retryAfter):
            self.init("clock", String(localized: "Demasiadas peticiones"), Self.wait(retryAfter), actions: [.retry])
        case .spendCap:
            self.init("exclamationmark.triangle", String(localized: "Has llegado a tu tope de gasto"),
                      String(localized: "Es el que tiene tu cuenta de Anthropic. Hasta que lo subas o se renueve, sigue a mano."), actions: [.openLimits])
        case .noCredit:
            self.init("exclamationmark.triangle", String(localized: "Tu cuenta de Anthropic no tiene saldo"),
                      String(localized: "Añade saldo y vuelve a pedirlo, o sigue a mano."), actions: [.retry, .openBilling])
        case .invalidKey:
            self.init("exclamationmark.circle", String(localized: "Anthropic ya no acepta tu clave"),
                      String(localized: "Puede que la hayas borrado allí. Pon otra o sigue a mano."), tone: .error, actions: [.changeKey])
        case .rejected, .refused, .badAnswer: self = Self.notWell
        }
    }

    private init(shared failure: SharedAIFailure, hasOwnKey: Bool, timeZone: TimeZone) {
        switch failure {
        case .noSession:
            self.init("person.crop.circle.badge.exclamationmark", String(localized: "Tu sesión ha caducado"),
                      String(localized: "Vuelve a iniciar sesión para usar la IA, o sigue a mano."))
        case .notAuthorized:
            self.init("lock", String(localized: "Ya no tienes acceso a la IA"),
                      hasOwnKey ? String(localized: "Puedes usar tu clave o seguir a mano.")
                          : String(localized: "Para seguir usándola, pon tu propia clave. También puedes seguir a mano."), actions: [.putKey])
        case .turnedOff:
            self.init("info.circle", String(localized: "La IA está apagada por ahora"),
                      String(localized: "Tu petición sigue aquí. Mientras, sigue a mano."), actions: [.useOwnKey])
        case .personLimit(let limit, let left, let period):
            let day = period.renewalText(in: timeZone)
            let shown = Self.personLimit(limit.map(Dollars.short), left > 0 ? Dollars.text(left) : nil, day)
            self.init("exclamationmark.triangle", shown.title, shown.detail, actions: [.useOwnKey])
            (spokenTitle, spokenDetail) = Self.personLimit(limit.map(Dollars.spokenShort), left > 0 ? Dollars.spoken(left) : nil, day)
        case .totalLimit(let period):
            let back = period.renewalText(in: timeZone).map { " " + String(localized: "Vuelve el \($0).") } ?? ""
            self.init("exclamationmark.triangle", String(localized: "La IA ha llegado a su límite de este mes"),
                      String(localized: "Es el límite entre todos los que la usan.") + back + " " + String(localized: "Mientras, sigue a mano."),
                      actions: [.useOwnKey])
        case .tooBig:
            self.init("info.circle", String(localized: "No ha salido bien"), String(localized: "Hay filas demasiado largas para la IA. Márcalas a mano."))
        case .invalidRequest:
            self.init("info.circle", String(localized: "No ha salido bien"),
                      String(localized: "Es un fallo de la app, no tuyo. Tu petición sigue aquí. Mientras, sigue a mano."))
        case .refused, .unreadable, .unknown: self = Self.notWell
        // `tooMany` se espera sin decir nada; si llega aquí es que el servidor no deja de pedirlo.
        case .unavailable, .tooMany:
            self.init("icloud.slash", String(localized: "La IA no responde"),
                      String(localized: "No es tu conexión. Tu petición sigue aquí y no se ha cambiado ninguna fila."), tone: .error, actions: [.retry])
        }
    }

    /// El límite de la persona, con los importes ya escritos: con «$» para verlo y con «dólares» para leerlo. `left`: solo si queda algo.
    private static func personLimit(_ limit: String?, _ left: String?, _ day: String?) -> (title: String, detail: String) {
        let byHand = String(localized: "Mientras, sigue a mano.")
        if let left {
            return (String(localized: "Te quedan \(left) y esta petición puede costar más"),
                    (day.map { String(localized: "Se renueva el \($0).") + " " } ?? "") + byHand)
        }
        let sentence = switch (limit, day) {
        case (let limit?, let day?): String(localized: "Son \(limit) y se renueva el \(day).") + " "
        case (nil, let day?): String(localized: "Se renueva el \(day).") + " "
        case (let limit?, nil): String(localized: "Son \(limit).") + " "
        case (nil, nil): ""
        }
        return (String(localized: "Has llegado a tu límite de este mes"), sentence + byHand)
    }

    /// Hasta 90 segundos, en segundos; más, en minutos hacia arriba. Si Anthropic no lo dice, «un minuto».
    private static func wait(_ seconds: Int?) -> String {
        guard let seconds, seconds > 0 else {
            return String(localized: "Anthropic está ocupado ahora mismo. Prueba en un minuto o sigue a mano.")
        }
        if seconds <= 90 { return String(localized: "Anthropic está ocupado ahora mismo. Prueba en \(seconds) segundos o sigue a mano.") }
        let minutes = (seconds + 59) / 60
        return String(localized: "Anthropic está ocupado ahora mismo. Prueba en \(minutes) minutos o sigue a mano.")
    }
}

/// Páginas de la consola de Anthropic. Redirigen a la página actual si cambia.
enum AnthropicConsole {
    static let keys = URL(string: "https://platform.claude.com/settings/keys")!
    static let billing = URL(string: "https://platform.claude.com/settings/billing")!
    static let usage = URL(string: "https://platform.claude.com/usage")!
    static let limits = URL(string: "https://platform.claude.com/settings/limits")!
}

extension ProposedPayment {
    /// «Cada mes · 3 filas», o por qué es dudoso.
    var detail: String {
        let rows = String(localized: "\(lines.count) filas")
        if isDoubtful { return "\(rows). \(doubt(inSheet: false))" }
        if group.existing { return String(localized: "Ya lo tienes en Pagos · \(rows)") }
        guard let recurrence else { return String(localized: "Una vez · Solo la categoría") }
        return asksRecurrence ? String(localized: "¿\(recurrence.title)? Solo hay 1 fila") : "\(recurrence.title) · \(rows)"
    }

    func doubt(inSheet: Bool) -> String {
        switch group.doubt {
        case .irregular: String(localized: "Las fechas no siguen un ritmo fijo.")
        case .nameClash: String(localized: "Se llama igual que otro pago: solo se creará uno.")
        case .otherNumbers where inSheet: String(localized: "Hay un recibo parecido con otro número. Puede ser otro pago.")
        case .otherNumbers: String(localized: "Hay un recibo parecido con otro número.")
        case .existingOtherNumber: String(localized: "Se parece a «\(group.existingName ?? "")», que ya tienes en Pagos.")
        case .existingUnclear: String(localized: "Ya tienes «\(group.existingName ?? "")» en Pagos: puede ser este recibo.")
        case .lowConfidence where lines.count == 1, nil where lines.count == 1: String(localized: "Puede ser una compra suelta.")
        case .lowConfidence, nil: String(localized: "El concepto no dice qué es.")
        }
    }

    /// Por qué la app ha juntado sus filas. Lo calcula la app; no lo escribe la IA.
    var reason: String {
        if lines.count == 1 { return String(localized: "Solo hay 1 fila. Comprueba si se repite.") }
        let day = recurrence == .monthly ? group.reason.dayOfMonth : nil
        switch (group.reason.sameConcept, group.reason.sameAmount, day) {
        case (true, true, let day?): return String(localized: "Tiene el mismo concepto y el mismo importe el \(day) de cada mes.")
        case (true, true, nil): return String(localized: "Tiene el mismo concepto y el mismo importe.")
        case (true, false, let day?): return String(localized: "Tiene el mismo concepto el \(day) de cada mes. El importe cambia.")
        case (true, false, nil): return String(localized: "Tiene el mismo concepto. El importe cambia.")
        case (false, true, let day?): return String(localized: "Tiene el mismo importe el \(day) de cada mes. El concepto cambia.")
        case (false, true, nil): return String(localized: "Tiene el mismo importe. El concepto cambia.")
        case (false, false, let day?): return String(localized: "Es el mismo recibo el \(day) de cada mes. Cambian el concepto y el importe.")
        case (false, false, nil): return String(localized: "Es el mismo recibo, aunque cambien el concepto y el importe.")
        }
    }
}

/// Lo que dice el resultado de una importación con propuesta: de qué tipo es cada pago creado y cuáles no se han creado.
enum AIImportResult {
    /// «Se han creado 6 pagos: 3 suscripciones, 2 recurrentes y 1 impuesto.»
    static func created(_ series: [RecurringSeries], taxCategoryId: UUID?) -> String? {
        let total = series.count
        guard total > 0 else { return nil }
        let subscriptions = series.filter { $0.kind == .subscription }.count
        let taxes = series.filter { $0.kind != .subscription && taxCategoryId != nil && $0.categoryId == taxCategoryId }.count
        let recurring = total - subscriptions - taxes
        // De un solo tipo, sin repetir «1 pago: 1 suscripción».
        if subscriptions == total { return String(localized: "Se han creado \(total) suscripciones.") }
        if recurring == total { return String(localized: "Se han creado \(total) pagos recurrentes.") }
        if taxes == total { return String(localized: "Se han creado \(total) pagos de impuestos.") }
        let parts = [subscriptions > 0 ? String(localized: "\(subscriptions) suscripciones") : nil,
                     recurring > 0 ? String(localized: "\(recurring) recurrentes") : nil,
                     taxes > 0 ? String(localized: "\(taxes) impuestos") : nil].compactMap { $0 }
        let list = parts.dropLast().joined(separator: ", ") + " " + String(localized: "y \(parts.last ?? "")")
        return String(localized: "Se han creado \(total) pagos") + ": " + list + "."
    }

    /// Una línea por nombre de los pagos que no se han creado, y cuántos son. Nulo si se han creado todos.
    static func notCreated(_ skipped: [CSVImportSkippedSeries], others: [String]) -> (title: String, lines: [String])? {
        let count = skipped.count + others.count
        guard count > 0 else { return nil }
        let all = skipped.map { item in
            switch item.reason {
            case .alreadyExists: String(localized: "Ya tenías «\(item.takenBy)» en Pagos.")
            case .repeatedInFile: String(localized: "Hay varios «\(item.name)» en el archivo: solo se ha creado el primero.")
            }
        } + others.map { String(localized: "No se ha podido crear «\($0)». Puedes añadirlo en Pagos.") }
        var seen = Set<String>()
        return (String(localized: "\(count) pagos no se han creado"), all.filter { seen.insert($0).inserted })
    }
}
