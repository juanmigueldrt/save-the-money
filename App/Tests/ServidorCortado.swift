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

    func sigue() {
        abierta = true
        retenidas.forEach { $0.resume() }
        retenidas = []
    }
}

/// Los pagos fijos del servidor en memoria, con la conexión cortada o parada donde se le diga.
actor ServidorCortado: RecurringService {
    enum Paso: Hashable {
        case leer, leerCargos, cambiar, ponerIcono, crearCargo, confirmar, cambiarCargo(ChargeStatus)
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

    init(_ real: InMemoryBackend) { self.real = real }

    func corta(_ paso: Paso, _ corte: Corte?) { cortes[paso] = corte }
    /// Solo se para la primera vez: las siguientes pasan.
    func para(_ paso: Paso, en parada: Parada) { paradas[paso] = parada }
    func olvidaVeces() { veces = [:] }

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
    func createRecurring(_ series: RecurringSeries) async throws -> RecurringSeries { try await real.createRecurring(series) }
    func updateRecurring(_ series: RecurringSeries) async throws -> RecurringSeries {
        try await pasa(.cambiar) { [real] in try await real.updateRecurring(series) }
    }
    func setRecurringIcon(_ series: RecurringSeries, _ icon: String?) async throws -> RecurringSeries {
        try await pasa(.ponerIcono) { [real] in try await real.setRecurringIcon(series, icon) }
    }
    func deleteRecurring(_ seriesId: UUID) async throws { try await real.deleteRecurring(seriesId) }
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
}
