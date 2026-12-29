import Foundation
import Observation
import STMCore

/// Las juntas de quien ha entrado y lo que ha puesto en ellas (docs/decisiones/juntas.md).
@Observable
@MainActor
final class CircleModel: ServerModel {
    let household: Household
    private let service: any SavingsCircleService
    private let today: () -> CalendarDay

    private(set) var circles: [SavingsCircle] = []
    private(set) var contributions: [CircleContribution] = []
    /// Cuándo llegaron las que se ven; nil si aún no han llegado nunca.
    private(set) var loadedAt: Date?
    /// Por qué falló la última carga: lo que se ve es de antes, como en `FinanceModel`.
    private(set) var loadError: String?
    /// El servidor aún no tiene las tablas: no se puede apuntar nada, y lo demás sigue igual.
    private(set) var isMissing = false
    var isLoading = false
    var error: String?
    @ObservationIgnored var turns = ReadTurns()

    init(household: Household, service: any SavingsCircleService, today: @escaping () -> CalendarDay = { CalendarDay() }) {
        self.household = household
        self.service = service
        self.today = today
    }

    var isLoaded: Bool { loadedAt != nil }
    /// Hoy (fijo en las pruebas).
    var day: CalendarDay { today() }

    func circle(_ id: UUID) -> SavingsCircle? { circles.first { $0.id == id } }
    func progress(_ circle: SavingsCircle) -> CircleProgress { CircleProgress(circle, contributions: contributions, today: today()) }
    var active: [CircleProgress] { CircleProgress.active(circles, contributions: contributions, today: today()) }
    var archived: [CircleProgress] { CircleProgress.archived(circles, contributions: contributions, today: today()) }

    /// Si falla se quedan las que había.
    func load() async {
        let turn = nextTurn()
        beginLoad()
        defer { endLoad() }
        do {
            try await read(turn)
            store(nil, in: \.loadError, turn: turn)
        } catch {
            guard let message = Self.message(for: error), mayStore(\.loadError, turn: turn) else { return }
            Self.record(error, in: #function)
            loadError = message
            isMissing = (error as? AppError)?.isMissingOnServer == true
        }
    }

    /// Las dos listas o ninguna: una junta sin sus aportes diría que no se ha puesto nada.
    private func read(_ turn: Int) async throws {
        let service = service, id = household.id
        async let circles = service.savingsCircles(in: id)
        async let contributions = service.circleContributions(in: id)
        let rows = try await (circles, contributions)
        guard !Task.isCancelled else { return }
        store(rows.0, in: \.circles, turn: turn)
        store(rows.1, in: \.contributions, turn: turn)
        loadedAt = Date()
        isMissing = false
    }

    /// Una junta sin versión (`updatedAt`) es un alta, con el id que le dio el formulario: guardarla otra vez no crea otra.
    /// Con versión es un cambio sobre esa versión. Devuelve la guardada, o nil si falla (el error queda en `error`).
    @discardableResult
    func save(_ circle: SavingsCircle) async -> SavingsCircle? {
        if let issue = circle.issue {
            error = issue.text
            return nil
        }
        var saved: SavingsCircle?
        await perform {
            let stored = circle.updatedAt == nil ? try await create(circle.clean) : try await service.updateSavingsCircle(circle)
            markChanged(\.circles)
            circles.removeAll { $0.id == stored.id }
            circles.append(stored)
            saved = stored
        }
        if saved == nil { await reload() }
        return saved
    }

    /// Repetir un alta devuelve lo guardado sin tocarlo: lo que se cambiara entre un intento y otro se guarda aparte.
    private func create(_ circle: SavingsCircle) async throws -> SavingsCircle {
        let stored = try await service.createSavingsCircle(circle)
        var wanted = circle
        wanted.payoutReceivedOn = stored.payoutReceivedOn
        wanted.archivedAt = stored.archivedAt
        wanted.updatedAt = stored.updatedAt
        return wanted == stored ? stored : try await service.updateSavingsCircle(wanted)
    }

    /// «Ya lo he recibido» (hoy) o, si no, «Aún no me ha llegado».
    @discardableResult
    func setReceived(_ circle: SavingsCircle, _ received: Bool) async -> SavingsCircle? {
        var changed = circle
        changed.payoutReceivedOn = received ? today() : nil
        return await save(changed)
    }

    @discardableResult
    func setArchived(_ circle: SavingsCircle, _ archived: Bool) async -> SavingsCircle? {
        var changed = circle
        changed.archivedAt = archived ? Date() : nil
        return await save(changed)
    }

    @discardableResult
    func delete(_ circle: SavingsCircle) async -> Bool {
        await perform {
            try await service.deleteSavingsCircle(circle.id)
            markChanged(\.circles)
            markChanged(\.contributions)
            circles.removeAll { $0.id == circle.id }
            contributions.removeAll { $0.circleId == circle.id }
        }
    }

    /// `id` lo da el formulario, uno por formulario: apuntarlo otra vez con el mismo no lo duplica.
    @discardableResult
    func contribute(_ amount: Money, to circle: SavingsCircle, on day: CalendarDay, id: UUID) async -> Bool {
        await add(CircleContribution(id: id, householdId: household.id, circleId: circle.id, amount: amount, madeOn: day))
    }

    /// «Deshacer» de borrar un aporte: vuelve con su mismo id, así que repetirlo no lo duplica.
    @discardableResult
    func restore(_ contribution: CircleContribution) async -> Bool { await add(contribution) }

    private func add(_ item: CircleContribution) async -> Bool {
        if let issue = item.issue {
            error = issue.text
            return false
        }
        let ok = await perform {
            let saved = try await service.createCircleContribution(item)
            markChanged(\.contributions)
            contributions.removeAll { $0.id == saved.id }
            contributions.append(saved)
        }
        if !ok { await reload() }
        return ok
    }

    @discardableResult
    func delete(_ contribution: CircleContribution) async -> Bool {
        await perform {
            try await service.deleteCircleContribution(contribution.id)
            markChanged(\.contributions)
            contributions.removeAll { $0.id == contribution.id }
        }
    }

    /// «Deshacer» de un aporte recién apuntado. No se cambia, así que no tiene versión: basta con su id. Uno que ya no está
    /// cuenta como deshecho.
    func undoContribution(_ contribution: CircleContribution) async throws {
        try await service.deleteCircleContribution(contribution.id)
        markChanged(\.contributions)
        contributions.removeAll { $0.id == contribution.id }
    }

    /// «Deshacer» de «Ya lo he recibido»: vuelve a estar vacío, sobre la versión que dejó el guardado. Si falla se recarga, para
    /// saber si ya estaba deshecho o lo ha cambiado otro dispositivo.
    func undoReceived(_ saved: SavingsCircle) async throws {
        var changed = saved
        changed.payoutReceivedOn = nil
        do {
            let stored = try await service.updateSavingsCircle(changed)
            markChanged(\.circles)
            circles.removeAll { $0.id == stored.id }
            circles.append(stored)
        } catch {
            await reload()
            throw error
        }
    }

    /// Puede que otro dispositivo lo cambiara antes: se recarga para que se vea lo que hay detrás del aviso.
    private func reload() async {
        await reloadAfterSave { try await read(nextTurn()) }
    }
}
