import Foundation
import Observation
import STMCore

/// Los préstamos de quien ha entrado (docs/decisiones/prestamos.md). Al cambiar se reprograman sus avisos.
@Observable
@MainActor
final class LoanModel: ServerModel {
    let household: Household
    private let service: any LoanService
    private let reminders: any ReminderScheduling
    private let today: () -> CalendarDay

    private(set) var loans: [Loan] = []
    /// Cuándo llegaron los que se ven; nil si aún no han llegado nunca.
    private(set) var loadedAt: Date?
    /// Por qué falló la última carga: lo que se ve es de antes, como en `FinanceModel`.
    private(set) var loadError: String?
    /// El servidor aún no tiene la tabla: no se puede apuntar nada, y lo demás sigue igual.
    private(set) var isMissing = false
    var isLoading = false
    var error: String?
    @ObservationIgnored var turns = ReadTurns()

    init(household: Household, service: any LoanService, reminders: any ReminderScheduling = NoReminders(),
         today: @escaping () -> CalendarDay = { CalendarDay() }) {
        self.household = household
        self.service = service
        self.reminders = reminders
        self.today = today
    }

    var isLoaded: Bool { loadedAt != nil }
    /// Hoy (fijo en las pruebas).
    var day: CalendarDay { today() }

    func loan(_ id: UUID) -> Loan? { loans.first { $0.id == id } }
    func book(_ direction: LoanDirection) -> LoanBook { LoanBook(loans, direction: direction, today: today()) }

    /// Si falla se quedan los que había, y sus avisos siguen como estaban.
    func load() async {
        let turn = nextTurn()
        beginLoad()
        defer { endLoad() }
        do {
            let rows = try await service.loans(in: household.id)
            store(nil, in: \.loadError, turn: turn)
            guard mayStore(\.loans, turn: turn) else { return }
            loans = rows
            loadedAt = Date()
            isMissing = false
            await reschedule()
        } catch {
            guard let message = Self.message(for: error), mayStore(\.loadError, turn: turn) else { return }
            Self.record(error, in: #function)
            loadError = message
            isMissing = (error as? AppError)?.isMissingOnServer == true
        }
    }

    /// También al volver a encender los avisos en Ajustes.
    func reschedule() async {
        await reminders.replace(with: LoanReminders.plan(loans, today: today()), prefix: LoanReminders.prefix)
    }

    /// Un préstamo sin versión (`updatedAt`) es un alta, con el id que le dio el formulario: guardarlo otra vez no crea otro.
    /// Con versión es un cambio sobre esa versión. Devuelve el guardado, o nil si falla (el error queda en `error`).
    @discardableResult
    func save(_ loan: Loan) async -> Loan? {
        if let issue = loan.issue {
            error = issue.text
            return nil
        }
        var saved: Loan?
        await perform {
            let stored = loan.updatedAt == nil ? try await create(loan) : try await service.updateLoan(loan)
            markChanged(\.loans)
            loans.removeAll { $0.id == stored.id }
            loans.append(stored)
            saved = stored
        }
        // Puede que otro dispositivo lo cambiara antes: se recarga para que se vea lo que hay detrás del aviso.
        if saved == nil {
            await reloadAfterSave {
                let turn = nextTurn()
                store(try await service.loans(in: household.id), in: \.loans, turn: turn)
            }
        }
        await reschedule()
        return saved
    }

    /// Repetir un alta devuelve lo guardado sin tocarlo: lo que se cambiara entre un intento y otro se guarda aparte.
    private func create(_ loan: Loan) async throws -> Loan {
        let stored = try await service.createLoan(loan)
        var wanted = stored
        wanted.dueOn = loan.dueOn
        wanted.remind = loan.remind
        wanted.note = loan.note
        return wanted == stored ? stored : try await service.updateLoan(wanted)
    }

    /// «Ya lo devolví» y «Ya me lo devolvió»: devuelto hoy. Uno con fecha posterior a hoy se da por devuelto ese día.
    @discardableResult
    func settle(_ loan: Loan) async -> Loan? {
        var settled = loan
        settled.settledOn = max(today(), loan.lentOn)
        return await save(settled)
    }

    /// Vuelve a estar pendiente.
    @discardableResult
    func reopen(_ loan: Loan) async -> Loan? {
        var open = loan
        open.settledOn = nil
        return await save(open)
    }

    /// «Deshacer» de un préstamo recién apuntado: se borra con su versión. Si ya se dio por devuelto o se editó, ha cambiado y
    /// no se toca (docs/decisiones/deshacer.md). Uno que ya no está cuenta como deshecho.
    func undoCreate(_ saved: Loan) async throws {
        do {
            guard let version = saved.updatedAt else { throw AppError.movementChanged }
            try await service.deleteLoan(saved.id, version: version)
        } catch {
            await reloadAfterSave {
                let turn = nextTurn()
                store(try await service.loans(in: household.id), in: \.loans, turn: turn)
            }
            throw error
        }
        markChanged(\.loans)
        loans.removeAll { $0.id == saved.id }
        await reschedule()
    }

    @discardableResult
    func delete(_ loan: Loan) async -> Bool {
        let ok = await perform {
            try await service.deleteLoan(loan.id)
            markChanged(\.loans)
            loans.removeAll { $0.id == loan.id }
        }
        if ok { await reschedule() }
        return ok
    }
}
