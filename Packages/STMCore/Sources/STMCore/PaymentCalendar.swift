import Foundation

// MARK: Calendario de pagos

/// De dónde sale un pago del calendario.
public enum PaymentSource: String, Hashable, Sendable, CaseIterable {
    case subscription, essential, income, creditCard, investment

    public init(_ kind: RecurringKind) {
        switch kind {
        case .subscription: self = .subscription
        case .essential: self = .essential
        case .income: self = .income
        }
    }

    public var title: String {
        switch self {
        case .subscription: localized("Suscripción")
        case .essential: localized("Pago fijo")
        case .income: localized("Ingreso")
        case .creditCard: localized("Tarjeta de crédito")
        case .investment: localized("Inversión")
        }
    }
}

/// Un pago (o ingreso) previsto para un día concreto.
public struct CalendarPayment: Hashable, Sendable, Identifiable {
    public var day: CalendarDay
    public var title: String
    public var source: PaymentSource
    /// Negativo para gastos, positivo para ingresos.
    public var amount: Money
    /// Es una estimación (p. ej. el cargo de la tarjeta antes de cerrar el extracto).
    public var isEstimate: Bool
    /// Serie, tarjeta o plan del que sale, para abrirlo.
    public var originId: UUID

    public init(day: CalendarDay, title: String, source: PaymentSource, amount: Money,
                isEstimate: Bool = false, originId: UUID) {
        self.day = day
        self.title = title
        self.source = source
        self.amount = amount
        self.isEstimate = isEstimate
        self.originId = originId
    }

    public var id: String { "\(source.rawValue)-\(originId.uuidString)-\(day.iso)" }
}

/// Junta pagos fijos, suscripciones, cargos de tarjeta y aportaciones a inversiones
/// en un solo calendario. No guarda nada: se calcula con lo que ya hay.
public struct PaymentCalendar: Hashable, Sendable {
    /// Próximo cargo de una tarjeta, con el nombre de la tarjeta.
    public struct CardDue: Hashable, Sendable {
        public var name: String
        public var accountId: UUID
        public var payment: CardPayment

        public init(name: String, accountId: UUID, payment: CardPayment) {
            self.name = name
            self.accountId = accountId
            self.payment = payment
        }
    }

    /// Plan de inversión, con el nombre del activo.
    public struct PlanEntry: Hashable, Sendable {
        public var name: String
        public var plan: InvestmentPlan

        public init(name: String, plan: InvestmentPlan) {
            self.name = name
            self.plan = plan
        }
    }

    public var series: [RecurringSeries]
    /// Próximos cargos de cada tarjeta, con el nombre de la tarjeta.
    public var cardPayments: [CardDue]
    /// Planes de inversión, con el nombre del activo.
    public var plans: [PlanEntry]

    public init(series: [RecurringSeries] = [], cardPayments: [CardDue] = [], plans: [PlanEntry] = []) {
        self.series = series
        self.cardPayments = cardPayments
        self.plans = plans
    }

    /// Pagos entre dos días, ambos incluidos, ordenados por día y por nombre.
    public func payments(from start: CalendarDay, through end: CalendarDay) -> [CalendarPayment] {
        guard start <= end else { return [] }
        var result: [CalendarPayment] = []
        for item in series where !item.isArchived {
            for due in item.occurrences(from: start, through: end) {
                let charge = UpcomingCharge(series: item, due: due)
                result.append(CalendarPayment(day: due, title: item.trimmedName, source: PaymentSource(item.kind),
                                              amount: charge.signedAmount, originId: item.id))
            }
        }
        for card in cardPayments where card.payment.due >= start && card.payment.due <= end && card.payment.amount.minor > 0 {
            result.append(CalendarPayment(day: card.payment.due, title: card.name, source: .creditCard,
                                          amount: -card.payment.amount, isEstimate: card.payment.isEstimate,
                                          originId: card.accountId))
        }
        for entry in plans where !entry.plan.isPaused && !entry.plan.isArchived {
            for due in entry.plan.occurrences(from: start, through: end) {
                result.append(CalendarPayment(day: due, title: entry.name, source: .investment,
                                              amount: -entry.plan.amount, originId: entry.plan.id))
            }
        }
        return result.sorted { a, b in
            if a.day != b.day { return a.day < b.day }
            if a.title != b.title { return a.title.localizedCompare(b.title) == .orderedAscending }
            return a.source.rawValue < b.source.rawValue
        }
    }
}

// MARK: Marcas al importar un CSV

/// Cómo se marca una fila del CSV antes de importarla.
public enum CSVRowMark: Hashable, Sendable {
    case none
    /// Crea un pago recurrente mensual desde ese día (suscripción, recibo, cuota...).
    case recurring
    /// Crea una suscripción mensual desde ese día.
    case subscription
    /// Guarda el movimiento en esa tarjeta de crédito en vez de en la cuenta del CSV.
    case creditCard(accountId: UUID)

    public var title: String {
        switch self {
        case .none: localized("Sin marcar")
        case .recurring: localized("Recurrente")
        case .subscription: localized("Suscripción")
        case .creditCard: localized("Compra con tarjeta")
        }
    }

    /// Tipo del pago que se crea; se puede cambiar después en Pagos fijos.
    public var recurringKind: RecurringKind? {
        switch self {
        case .recurring: .essential
        case .subscription: .subscription
        case .none, .creditCard: nil
        }
    }
}

/// Qué pago fijo crea una fila al importarla (Android: `ImportPaymentKind`).
public enum CSVImportPaymentKind: String, Hashable, Sendable {
    case subscription, recurring, tax
}

/// El pago que crea una fila marcada. Con `recurrence` nil, solo un impuesto tiene sentido: es de una vez y no crea
/// pago, solo pone la categoría de impuestos al movimiento. Una suscripción o un recurrente sin frecuencia son mensuales.
public struct CSVImportPayment: Hashable, Sendable {
    public var kind: CSVImportPaymentKind
    public var recurrence: Recurrence?

    public init(kind: CSVImportPaymentKind, recurrence: Recurrence? = .monthly) {
        self.kind = kind
        self.recurrence = recurrence
    }
}

/// Los pagos que crean las filas además de sus marcas (los de la propuesta de la IA) y la categoría de impuestos.
public struct CSVImportPayments: Hashable, Sendable {
    /// Por número de fila.
    public var lines: [Int: CSVImportPayment]
    /// La categoría «Impuestos» del hogar, si la hay: la llevan los movimientos y pagos que son un impuesto.
    public var taxCategoryId: UUID?

    public init(lines: [Int: CSVImportPayment] = [:], taxCategoryId: UUID? = nil) {
        self.lines = lines
        self.taxCategoryId = taxCategoryId
    }
}

/// Un pago fijo que la importación no crea porque su nombre ya está ocupado; `takenBy` es el nombre que lo ocupa.
public struct CSVImportSkippedSeries: Hashable, Sendable {
    public enum Reason: String, Hashable, Sendable {
        /// Ya hay un pago fijo activo con ese nombre.
        case alreadyExists
        /// Otra fila de este archivo crea antes uno con ese nombre.
        case repeatedInFile
    }

    public var line: Int
    public var name: String
    public var reason: Reason
    public var takenBy: String
}

/// Lo que hay que guardar al importar con marcas.
public struct CSVImportPlan: Hashable, Sendable {
    public var drafts: [MovementDraft]
    public var newSeries: [RecurringSeries]
    /// Los pagos fijos que no se crean porque su nombre ya está ocupado: se dicen en vez de perderlos en silencio.
    public var skipped: [CSVImportSkippedSeries]

    /// Aplica las marcas a las filas válidas: cambia la cuenta de las compras con tarjeta, pone la categoría
    /// `payments.taxCategoryId` a los impuestos y prepara un pago por cada fila marcada como recurrente, suscripción o impuesto
    /// periódico, con su frecuencia. Una marca de `payments.lines` manda sobre la de `marks`, salvo en una compra con tarjeta.
    /// Sólo los gastos crean pagos. No se crea uno cuyo nombre (`seriesKey`) ya tenga un pago activo o lo haya cogido
    /// antes otra fila del archivo: va a `skipped`. Mismo resultado que `ImportMarks` en Android (`import_marks.json`).
    public static func make(rows: [CSVImportRow], marks: [Int: CSVRowMark], householdId: UUID,
                            existing: [RecurringSeries], payments: CSVImportPayments = .init()) -> CSVImportPlan {
        let taxCategoryId = payments.taxCategoryId
        var active: [String: String] = [:]
        for series in existing where !series.isArchived {
            let key = seriesKey(series.name)
            if active[key] == nil { active[key] = seriesName(series.name) }
        }
        var created: [String: String] = [:]
        var drafts: [MovementDraft] = []
        var series: [RecurringSeries] = []
        var skipped: [CSVImportSkippedSeries] = []
        for row in rows {
            guard var draft = row.draft else { continue }
            let mark = marks[row.line] ?? .none
            if draft.amount.isNegative, case .creditCard(let card) = mark { draft.accountId = card }
            let payment = Self.payment(for: mark, line: row.line, in: payments.lines)
            if payment?.kind == .tax, let taxCategoryId { draft.categoryId = taxCategoryId }
            drafts.append(draft)
            guard let payment, draft.amount.isNegative else { continue }
            guard let recurrence = payment.recurrence ?? (payment.kind == .tax ? nil : .monthly) else { continue }
            let name = seriesName(draft.description)
            let key = seriesKey(name)
            guard !key.isEmpty else { continue }
            if let taken = active[key] {
                skipped.append(CSVImportSkippedSeries(line: row.line, name: name, reason: .alreadyExists, takenBy: taken))
                continue
            }
            if let taken = created[key] {
                skipped.append(CSVImportSkippedSeries(line: row.line, name: name, reason: .repeatedInFile, takenBy: taken))
                continue
            }
            created[key] = name
            series.append(RecurringSeries(householdId: householdId, name: name,
                                          kind: payment.kind == .subscription ? .subscription : .essential,
                                          amount: Money(minor: abs(draft.amount.minor), currency: draft.amount.currency),
                                          accountId: draft.accountId,
                                          categoryId: draft.categoryId,
                                          recurrence: recurrence, startsOn: draft.bookedOn, remindDaysBefore: 1))
        }
        return CSVImportPlan(drafts: drafts, newSeries: series, skipped: skipped)
    }

    private static func payment(for mark: CSVRowMark, line: Int, in payments: [Int: CSVImportPayment]) -> CSVImportPayment? {
        if case .creditCard = mark { return nil }
        if let payment = payments[line] { return payment }
        switch mark {
        case .recurring: return CSVImportPayment(kind: .recurring)
        case .subscription: return CSVImportPayment(kind: .subscription)
        case .none, .creditCard: return nil
        }
    }

    /// Nombre con el que se guarda un pago fijo sacado de un concepto: los espacios seguidos (White_Space de Unicode)
    /// quedan en uno, sin espacios en los extremos, y como mucho 60 puntos de código (lo que admite la base de datos).
    public static func seriesName(_ text: String) -> String {
        var words: [String.UnicodeScalarView] = []
        var current = String.UnicodeScalarView()
        for scalar in text.unicodeScalars {
            if scalar.properties.isWhitespace {
                if !current.isEmpty { words.append(current); current = String.UnicodeScalarView() }
            } else {
                current.append(scalar)
            }
        }
        if !current.isEmpty { words.append(current) }
        var joined = String.UnicodeScalarView()
        for (index, word) in words.enumerated() {
            if index > 0 { joined.append(" ") }
            joined.append(contentsOf: word)
        }
        var cut = String.UnicodeScalarView(joined.prefix(60))
        while cut.last?.properties.isWhitespace == true { cut.removeLast() }
        return String(cut)
    }

    /// Clave para saber si dos pagos fijos son el mismo: el nombre como se guardaría (`seriesName`), plegado como la
    /// huella de importación (`CSVMapping.normalize`) y sin ningún espacio. «Netflix com» y «NETFLIXCOM» son el mismo.
    public static func seriesKey(_ name: String) -> String {
        String(String.UnicodeScalarView(CSVMapping.normalize(seriesName(name)).unicodeScalars.filter { !$0.properties.isWhitespace }))
    }
}
