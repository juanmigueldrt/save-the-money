import Foundation
import STMCore

/// Una petición a medias: avisa de que ha llegado y no sigue hasta que se le diga.
actor Parada {
    private var haLlegado = false, abierta = false
    private var quienEspera: [CheckedContinuation<Void, Never>] = [], retenidas: [CheckedContinuation<Void, Never>] = []

    func pasa() async {
        haLlegado = true
        quienEspera.forEach { $0.resume() }
        quienEspera = []
        if !abierta { await withCheckedContinuation { retenidas.append($0) } }
    }

    func llega() async {
        if !haLlegado { await withCheckedContinuation { quienEspera.append($0) } }
    }

    /// Como `llega`, pero no espera más de `plazo`: false si no ha llegado, para que la prueba falle en vez de quedarse colgada.
    func llega(en plazo: Duration) async -> Bool {
        let hasta = ContinuousClock.now + plazo
        while !haLlegado, ContinuousClock.now < hasta { try? await Task.sleep(for: .milliseconds(10)) }
        return haLlegado
    }

    func sigue() {
        abierta = true
        retenidas.forEach { $0.resume() }
        retenidas = []
    }
}

/// Los pagos fijos del servidor en memoria, con la conexión cortada o parada donde se le diga.
actor ServidorCortado: RecurringService {
    enum Paso: Hashable {
        case leer, leerCargos, crear, cambiar, ponerIcono, crearCargo, confirmar, cambiarCargo(ChargeStatus), porPagar, deshacer, volverAPagar
        case leerRechazos, rechazar
    }

    enum Corte {
        /// La petición no llega.
        case antes(AppError)
        /// Llega y se hace, pero se pierde la respuesta.
        case despues

        static let sinRed = Corte.antes(.network)
    }

    let real: InMemoryBackend
    private var cortes: [Paso: Corte] = [:]
    private var paradas: [Paso: Parada] = [:]
    private(set) var veces: [Paso: Int] = [:]
    /// Como el servidor con la migración de ORC-447: al cambiar de día un pago de una vez, su cargo cambia con él.
    private var mueveCargos = false

    init(_ real: InMemoryBackend) { self.real = real }

    func corta(_ paso: Paso, _ corte: Corte?) { cortes[paso] = corte }
    /// Solo se para la primera vez: las siguientes pasan.
    func para(_ paso: Paso, en parada: Parada) { paradas[paso] = parada }
    func olvidaVeces() { veces = [:] }
    func mueveLosCargos() { mueveCargos = true }

    /// Una lectura se para con lo que ya ha leído; una escritura, antes de hacerse.
    private func pasa<Output: Sendable>(_ paso: Paso, _ llamada: @Sendable () async throws -> Output) async throws -> Output {
        veces[paso, default: 0] += 1
        if case .antes(let error) = cortes[paso] { throw error }
        let parada = paradas.removeValue(forKey: paso)
        if paso != .leer { await parada?.pasa() }
        let hecho = try await llamada()
        if paso == .leer { await parada?.pasa() }
        if case .despues = cortes[paso] { throw AppError.network }
        return hecho
    }

    func recurringSeries(in householdId: UUID) async throws -> [RecurringSeries] {
        try await pasa(.leer) { [real] in try await real.recurringSeries(in: householdId) }
    }
    func createRecurring(_ series: RecurringSeries) async throws -> RecurringSeries {
        try await pasa(.crear) { [real] in try await real.createRecurring(series) }
    }
    func updateRecurring(_ series: RecurringSeries) async throws -> RecurringSeries {
        try await pasa(.cambiar) { [real, mueveCargos] in
            let antes = try await real.recurringSeries(in: series.householdId).first { $0.id == series.id }
            let saved = try await real.updateRecurring(series)
            if mueveCargos, let antes, antes.isOneOff, saved.isOneOff, antes.startsOn != saved.startsOn {
                try await Self.mueve(saved, desde: antes.startsOn, en: real)
            }
            return saved
        }
    }
    private static func mueve(_ item: RecurringSeries, desde dia: CalendarDay, en real: InMemoryBackend) async throws {
        let cargos = try await real.recurringCharges(in: item.householdId).filter { $0.seriesId == item.id }
        guard let viejo = cargos.first(where: { $0.dueOn == dia && $0.status != .skipped }) else { return }
        if viejo.status == .confirmed {
            var nuevo = cargos.first { $0.dueOn == item.startsOn }
            if nuevo == nil {
                nuevo = try await real.createCharges([
                    RecurringCharge(householdId: item.householdId, seriesId: item.id, dueOn: item.startsOn, amount: viejo.amount)
                ]).first
            }
            if let nuevo { _ = try await real.updateCharge(nuevo, status: .confirmed, transactionId: viejo.transactionId) }
        }
        _ = try await real.updateCharge(viejo, status: .skipped, transactionId: nil)
    }
    func setRecurringIcon(_ series: RecurringSeries, _ icon: String?) async throws -> RecurringSeries {
        try await pasa(.ponerIcono) { [real] in try await real.setRecurringIcon(series, icon) }
    }
    func deleteRecurring(_ seriesId: UUID) async throws { try await real.deleteRecurring(seriesId) }
    func deleteRecurring(_ seriesId: UUID, version: String) async throws { try await real.deleteRecurring(seriesId, version: version) }
    func recurringCharges(in householdId: UUID) async throws -> [RecurringCharge] {
        try await pasa(.leerCargos) { [real] in try await real.recurringCharges(in: householdId) }
    }
    func createCharges(_ charges: [RecurringCharge]) async throws -> [RecurringCharge] {
        try await pasa(.crearCargo) { [real] in try await real.createCharges(charges) }
    }
    func confirmCharge(_ chargeId: UUID, with draft: MovementDraft) async throws -> Movement {
        try await pasa(.confirmar) { [real] in try await real.confirmCharge(chargeId, with: draft) }
    }
    func updateCharge(_ charge: RecurringCharge, status: ChargeStatus, transactionId: UUID?) async throws -> RecurringCharge {
        try await pasa(.cambiarCargo(status)) { [real] in try await real.updateCharge(charge, status: status, transactionId: transactionId) }
    }
    func deleteCharge(_ chargeId: UUID) async throws { try await real.deleteCharge(chargeId) }
    func unpayCharge(_ chargeId: UUID, movement: UUID?, seen: String?, origin: MovementOrigin?) async throws -> [RecurringCharge] {
        try await pasa(.porPagar) { [real] in try await real.unpayCharge(chargeId, movement: movement, seen: seen, origin: origin) }
    }
    func undoCharge(movement: UUID, seen: String?) async throws -> [RecurringCharge] {
        try await pasa(.deshacer) { [real] in try await real.undoCharge(movement: movement, seen: seen) }
    }
    func relinkCharge(_ chargeId: UUID, movement: UUID?, origin: MovementOrigin?, amount: Money?) async throws -> [RecurringCharge] {
        try await pasa(.volverAPagar) { [real] in try await real.relinkCharge(chargeId, movement: movement, origin: origin, amount: amount) }
    }
    func chargeRejections(in householdId: UUID, movement: UUID) async throws -> [ChargeRejection] {
        try await pasa(.leerRechazos) { [real] in try await real.chargeRejections(in: householdId, movement: movement) }
    }
    func addRejections(_ rejections: [ChargeRejection]) async throws {
        try await pasa(.rechazar) { [real] in try await real.addRejections(rejections) }
    }
}

/// Los movimientos del servidor en memoria, con la red cortada al borrar cuando se le diga.
actor FinanzasCortadas: FinanceService {
    let real: InMemoryBackend
    private var sinRedAlBorrar = false

    init(_ real: InMemoryBackend) { self.real = real }

    func cortaAlBorrar(_ cortado: Bool) { sinRedAlBorrar = cortado }

    func deleteMovement(_ movementId: UUID) async throws {
        if sinRedAlBorrar { throw AppError.network }
        try await real.deleteMovement(movementId)
    }

    func movements(in householdId: UUID, accountId: UUID?, search: MovementSearch?, after: Movement?,
                   limit: Int) async throws -> [Movement] {
        try await real.movements(in: householdId, accountId: accountId, search: search, after: after, limit: limit)
    }
    func accounts(in householdId: UUID) async throws -> [Account] { try await real.accounts(in: householdId) }
    func balances(in householdId: UUID) async throws -> [UUID: Money] { try await real.balances(in: householdId) }
    func createAccount(_ draft: AccountDraft, in householdId: UUID) async throws -> Account {
        try await real.createAccount(draft, in: householdId)
    }
    func updateAccount(_ account: Account) async throws -> Account { try await real.updateAccount(account) }
    func deleteAccount(_ accountId: UUID) async throws { try await real.deleteAccount(accountId) }
    func categories(in householdId: UUID) async throws -> [BudgetCategory] { try await real.categories(in: householdId) }
    func createCategory(_ category: BudgetCategory) async throws -> BudgetCategory { try await real.createCategory(category) }
    func updateCategory(_ category: BudgetCategory) async throws -> BudgetCategory { try await real.updateCategory(category) }
    func deleteCategory(_ categoryId: UUID) async throws { try await real.deleteCategory(categoryId) }
    func resetHousehold(_ householdId: UUID) async throws { try await real.resetHousehold(householdId) }
    func movements(in householdId: UUID, accountId: UUID?, limit: Int) async throws -> [Movement] {
        try await real.movements(in: householdId, accountId: accountId, limit: limit)
    }
    func movements(in householdId: UUID, ids: [UUID]) async throws -> [Movement] { try await real.movements(in: householdId, ids: ids) }
    func movements(in householdId: UUID, accountId: UUID, since: CalendarDay, limit: Int) async throws -> [Movement] {
        try await real.movements(in: householdId, accountId: accountId, since: since, limit: limit)
    }
    func allMovements(in householdId: UUID) async throws -> [Movement] { try await real.allMovements(in: householdId) }
    func addMovement(_ draft: MovementDraft, in householdId: UUID) async throws -> Movement {
        try await real.addMovement(draft, in: householdId)
    }
    func addTransfer(_ transfer: TransferDraft, in householdId: UUID) async throws -> [Movement] {
        try await real.addTransfer(transfer, in: householdId)
    }
    func updateMovement(_ movement: Movement) async throws -> Movement { try await real.updateMovement(movement) }
    func deleteTransfer(_ transferId: UUID) async throws { try await real.deleteTransfer(transferId) }
    func deleteMovement(_ movementId: UUID, version: String) async throws { try await real.deleteMovement(movementId, version: version) }
    func importMovements(_ drafts: [MovementDraft], in householdId: UUID) async throws -> ImportResult {
        try await real.importMovements(drafts, in: householdId)
    }
}
