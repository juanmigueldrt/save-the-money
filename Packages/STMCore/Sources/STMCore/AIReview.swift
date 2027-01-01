import Foundation

// La propuesta de la IA con lo que decide la persona (ORC-518). Es la regla de `PeticionIa.kt` en Android.

/// La categoría puesta en la hoja de un pago y la que tenía antes cada fila, para devolverla.
public struct ProposedCategory: Hashable, Sendable {
    public var id: UUID?
    /// La elegida a mano antes en cada fila; las que no están no tenían ninguna.
    public var before: [Int: UUID?]
}

/// Un pago de la propuesta con lo que ha decidido la persona.
public struct ProposedPayment: Hashable, Sendable, Identifiable {
    public var group: ProposalGroup
    public var kind: CSVImportPaymentKind
    public var recurrence: Recurrence?
    public var isMarked: Bool
    /// Lo ha cambiado o marcado la persona: una petición nueva no lo toca.
    public var isYours = false
    /// Va en «No lo tengo claro» hasta que la persona dice qué es.
    public var isDoubtful: Bool
    public var category: ProposedCategory?

    public init(_ group: ProposalGroup) {
        self.group = group
        kind = group.kind
        recurrence = group.recurrence
        isMarked = group.doubt == nil && !group.existing
        isDoubtful = group.doubt != nil
    }

    public var id: String { group.id }
    public var lines: [Int] { group.lines }
    /// Crea un pago al importar (si no, solo pone la categoría de impuestos o nada).
    public var createsPayment: Bool { isMarked && !group.existing && recurrence != nil }
    /// Un impuesto de una vez: solo lleva la categoría.
    public var isLooseTax: Bool { isMarked && !group.existing && kind == .tax && recurrence == nil }
    /// La frecuencia es una suposición y la persona aún no la ha dicho.
    public var asksRecurrence: Bool { group.recurrenceGuessed && !isYours }

    public mutating func mark(_ on: Bool) {
        isMarked = on
        isYours = true
    }

    /// «Listo» en su hoja: lo que era dudoso ya no lo es.
    public mutating func accept() {
        guard !group.existing, isDoubtful || !isMarked else { return }
        isDoubtful = false
        mark(true)
    }

    public mutating func setKind(_ new: CSVImportPaymentKind) {
        kind = new
        // Solo un impuesto puede ser de una vez.
        if new != .tax, recurrence == nil { recurrence = .monthly }
        isYours = true
    }

    public mutating func setRecurrence(_ new: Recurrence?) {
        recurrence = new ?? (kind == .tax ? nil : .monthly)
        isYours = true
    }

    /// Pone la categoría a sus filas y recuerda lo que había antes del primer cambio.
    public mutating func setCategory(_ id: UUID?, in review: inout CSVRowReview) {
        category = ProposedCategory(id: id, before: category?.before ?? review.categories.filter { lines.contains($0.key) })
        isYours = true
        for line in lines { review.categories[line] = .some(id) }
    }

    /// Sus filas vuelven a la categoría de antes de su hoja, salvo las que se hayan cambiado después a mano.
    func giveCategoryBack(to review: inout CSVRowReview) {
        guard let category else { return }
        for line in lines {
            if let now = review.categories[line], now == category.id { review.categories[line] = category.before[line] }
        }
    }

    /// Vuelve a poner la categoría de su hoja en las filas que siguen como antes de ella.
    func putCategoryAgain(in review: inout CSVRowReview) {
        guard let category else { return }
        for line in lines where review.categories[line] == category.before[line] { review.categories[line] = .some(category.id) }
    }

    /// Sin las filas de `out` (marcadas o quitadas a mano); nil si no le queda ninguna. El nombre y el importe pasan a ser los de la
    /// última que queda, y la frecuencia se vuelve a calcular si la persona no la ha dicho.
    func without(_ out: Set<Int>, drafts: [Int: MovementDraft]) -> ProposedPayment? {
        guard lines.contains(where: out.contains) else { return self }
        let left = lines.filter { !out.contains($0) }
        guard let last = left.last.flatMap({ drafts[$0] }) else { return nil }
        let days = Array(Set(left.compactMap { drafts[$0]?.bookedOn }))
        let detected = days.count > 1 ? AIProposal.recurrence(days) : nil
        let monthDays = Set(days.map(\.day))
        var copy = self
        copy.group.lines = left
        copy.group.name = CSVImportPlan.seriesName(last.description)
        copy.group.amount = Money(minor: -last.amount.minor, currency: last.amount.currency)
        copy.group.recurrenceGuessed = detected == nil
        copy.group.reason.dayOfMonth = days.count > 1 && monthDays.count == 1 ? monthDays.first : nil
        if !isYours {
            // Un impuesto de una sola fila es de una vez; lo demás sigue como estaba y se pregunta.
            copy.recurrence = detected ?? (kind == .tax && days.count == 1 ? nil : recurrence ?? .monthly)
        }
        return copy
    }
}

/// La propuesta entera: los pagos, por orden de su primera fila.
public struct AIReviewedProposal: Hashable, Sendable {
    public var payments: [ProposedPayment]

    public init(_ payments: [ProposedPayment]) { self.payments = payments }

    /// Los pagos de la persona y los nuevos de la IA, sin ids repetidos: la hoja, «Quitar» y cada cambio buscan el pago por su id. Uno
    /// nuevo con el id de otro (el mismo recibo, con otras filas) lleva también su primera fila, igual que `Propuesta.con` en Android.
    init(yours: [ProposedPayment], new: [ProposalGroup]) {
        var used = Set(yours.map(\.id))
        payments = yours + new.map { group in
            var copy = group, tries = 1
            while used.contains(copy.id) {
                copy.id = "\(group.id) #\(group.lines.first ?? 0)"
                tries += 1
                if tries > 2 { copy.id += "·\(tries)" }
            }
            used.insert(copy.id)
            return ProposedPayment(copy)
        }
    }

    public var created: [ProposedPayment] { payments.filter(\.createsPayment) }
    public var createdRows: Int { created.reduce(0) { $0 + $1.lines.count } }
    public var looseTaxes: Int { payments.filter(\.isLooseTax).count }
    public var lines: Set<Int> { Set(payments.flatMap(\.lines)) }

    public struct OnImport: Hashable, Sendable {
        public var lines: [Int: CSVImportPayment] = [:]
        /// Los pagos que crearían uno y no tienen ninguna fila que lo lleve: se dicen.
        public var withoutRow: [ProposedPayment] = []
    }

    /// Lo que crea cada fila al importar `rows` (las que entran, ya revisadas): el pago va en la última fila que se importa como
    /// gasto y no es una compra con tarjeta; las demás de un impuesto llevan solo su categoría.
    public func onImport(rows: [CSVImportRow], marks: [Int: CSVRowMark]) -> OnImport {
        let valid = Set(rows.filter { $0.draft?.amount.isNegative == true }.map(\.line))
        var result = OnImport()
        for payment in payments where payment.isMarked && !payment.group.existing {
            let usable = payment.lines.filter { line in
                if case .creditCard = marks[line] ?? .none { return false }
                return valid.contains(line)
            }
            guard let last = usable.last else {
                if payment.createsPayment { result.withoutRow.append(payment) }
                continue
            }
            if payment.kind == .tax { for line in usable { result.lines[line] = CSVImportPayment(kind: .tax, recurrence: nil) } }
            result.lines[last] = CSVImportPayment(kind: payment.kind, recurrence: payment.recurrence)
        }
        return result
    }

    /// Los nombres de los pagos marcados que no se han creado ni salen en `plan.skipped`. Ninguno se pierde sin decirlo.
    public func notCreated(_ onImport: OnImport, rows: [CSVImportRow], plan: CSVImportPlan) -> [String] {
        let made = Set(plan.newSeries.map { CSVImportPlan.seriesKey($0.name) }), skipped = Set(plan.skipped.map(\.line))
        let drafts = rows.drafts
        let lost = created.compactMap { payment -> String? in
            guard let line = payment.lines.last(where: { onImport.lines[$0]?.recurrence != nil }) else { return nil }
            let key = drafts[line].map { CSVImportPlan.seriesKey($0.description) } ?? ""
            return skipped.contains(line) || (!key.isEmpty && made.contains(key)) ? nil : payment.group.name
        }
        return onImport.withoutRow.map(\.group.name) + lost
    }
}

extension [BudgetCategory] {
    /// La categoría de gasto «Impuestos» del hogar, si la tiene: la llevan las filas que son un impuesto.
    public var taxes: BudgetCategory? { first { $0.kind == .expense && CSVMapping.normalize($0.name) == "impuestos" } }
}

extension [CSVImportRow] {
    /// El borrador de cada fila, por su número.
    public var drafts: [Int: MovementDraft] {
        Dictionary(compactMap { row in row.draft.map { (row.line, $0) } }, uniquingKeysWith: { first, _ in first })
    }
}

/// La propuesta de una importación y lo que se ha deshecho de ella. Nada se guarda hasta «Importar».
public struct AIReviewState: Hashable, Sendable {
    public struct Removed: Hashable, Sendable {
        public var payment: ProposedPayment
        public var index: Int
    }

    public private(set) var proposal: AIReviewedProposal?
    /// La que se acaba de deshacer, para «Recuperar».
    public private(set) var undone: AIReviewedProposal?
    /// El pago que se acaba de quitar, para «Deshacer».
    public private(set) var removed: Removed?

    public init() {}

    /// Pone lo que ha contestado la IA, sin las filas de `byHand` ni las de los pagos que ya son de la persona. False si no hay
    /// ningún pago: entonces todo sigue como estaba.
    public mutating func apply(_ answer: AIAnswer, rows: [CSVImportRow], existing: [RecurringSeries], byHand: Set<Int>) -> Bool {
        let yours = proposal?.payments.filter(\.isYours) ?? []
        let groups = AIProposal.build(rows: rows, picks: answer.picks, existing: existing, skipLines: byHand.union(yours.flatMap(\.lines)))
        guard !groups.isEmpty else { return false }
        proposal = AIReviewedProposal(yours: yours, new: groups)
        forgetNotices()
        return true
    }

    public mutating func change(_ id: String, _ change: (inout ProposedPayment) -> Void) {
        guard let index = proposal?.payments.firstIndex(where: { $0.id == id }) else { return }
        change(&proposal!.payments[index])
    }

    /// Las filas vuelven a como estaban antes de pedirlo, también su categoría.
    public mutating func undoAll(_ review: inout CSVRowReview) {
        undone = proposal
        proposal = nil
        removed = nil
        undone?.payments.forEach { $0.giveCategoryBack(to: &review) }
    }

    /// Trae la propuesta deshecha sin las filas marcadas o quitadas a mano entre medias.
    public mutating func recover(_ review: inout CSVRowReview, byHand: Set<Int>, rows: [CSVImportRow]) {
        guard let undone else { return }
        self.undone = nil
        let drafts = rows.drafts
        let payments = undone.payments.compactMap { $0.without(byHand, drafts: drafts) }
        proposal = payments.isEmpty ? nil : AIReviewedProposal(payments)
        payments.forEach { $0.putCategoryAgain(in: &review) }
    }

    /// Quita un pago: sus filas se importan como movimientos normales.
    public mutating func remove(_ id: String, _ review: inout CSVRowReview) {
        guard var payments = proposal?.payments, let index = payments.firstIndex(where: { $0.id == id }) else { return }
        let payment = payments.remove(at: index)
        removed = Removed(payment: payment, index: index)
        proposal = payments.isEmpty ? nil : AIReviewedProposal(payments)
        payment.giveCategoryBack(to: &review)
    }

    /// Repone el pago quitado en su sitio, sin tocar lo cambiado en los demás.
    public mutating func undoRemove(_ review: inout CSVRowReview, byHand: Set<Int>, rows: [CSVImportRow]) {
        guard let removed else { return }
        self.removed = nil
        guard let payment = removed.payment.without(byHand, drafts: rows.drafts) else { return }
        var payments = (proposal?.payments ?? []).filter { $0.id != payment.id }
        payments.insert(payment, at: min(removed.index, payments.count))
        proposal = AIReviewedProposal(payments)
        payment.putCategoryAgain(in: &review)
    }

    public mutating func forgetNotices() {
        undone = nil
        removed = nil
    }
}
