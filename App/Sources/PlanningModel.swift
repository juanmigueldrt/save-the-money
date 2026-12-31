import Foundation
import Observation
import STMCore

/// Lo que deja `markPaid`, para poder deshacerlo.
struct PaidCharge: Hashable {
    let chargeId: UUID
    let movement: Movement
}

/// Un pago devuelto a «por pagar», tal como se veía pagado. `openId`: el que queda por pagar, en su día o en el nuevo. `signal`: el
/// de su aviso.
struct ReturnedPayment {
    let paid: ScheduledPayment
    let openId: String?
    let signal: UUID?

    /// Los que no salen por pagar mientras se ve el aviso: el que se veía pagado y el que queda por pagar.
    var ids: Set<String> { Set([paid.id, openId].compactMap { $0 }) }
}

/// Lo que pagaba un movimiento borrado (ORC-490).
struct DeletedPaid {
    let movement: UUID
    let charges: [RecurringCharge]
    let rejections: [ChargeRejection]
}

/// Un cambio de día a medias: el cargo del día viejo y si su guardado sigue en marcha. Cada guardado apunta uno nuevo.
private final class DayMove {
    let chargeId: UUID
    var isSaving = true

    init(chargeId: UUID) { self.chargeId = chargeId }
}

/// Pagos recurrentes y metas del hogar abierto. Al cambiar los pagos se
/// reprograman los avisos del dispositivo.
@Observable
@MainActor
final class PlanningModel: ServerModel {
    let household: Household
    private let recurringService: any RecurringService
    private let goalService: any GoalService
    private let reminders: any ReminderScheduling
    private let today: () -> CalendarDay

    private(set) var series: [RecurringSeries] = []
    private(set) var goals: [Goal] = []
    private(set) var contributions: [GoalContribution] = []
    /// Cargos de los pagos fijos (pendientes, confirmados y saltados).
    private(set) var charges: [RecurringCharge] = []
    /// Los últimos movimientos que se han visto, para emparejar los pendientes al recargar.
    private var knownMovements: [Movement] = []
    /// Movimientos que se están deshaciendo ahora mismo.
    @ObservationIgnored private var undoing: Set<UUID> = []
    /// La copia de un borrado cuyo «Deshacer» se cortó: apartada mientras su aviso ofrece «Reintentar» (`signal`), no después.
    @ObservationIgnored private var retrying: Retrying?
    private struct Retrying {
        let copy: UUID
        let signal: UUID?
        let undo: UndoCenter
    }
    /// Lo que no se empareja ahora: lo que se está deshaciendo y la copia que espera «Reintentar».
    private var setAsideNow: Set<UUID> {
        guard let retrying, retrying.undo.isPending, retrying.undo.signal == retrying.signal else { return undoing }
        return undoing.union([retrying.copy])
    }
    /// Pagos de una vez, con su cargo, que cambian de día, por serie, hasta que `finishMove` acabe.
    @ObservationIgnored private var moving: [UUID: DayMove] = [:]
    /// Pares cargo y movimiento que el servidor no acepta unir (STM09, ORC-490): no se vuelven a probar en esta sesión.
    @ObservationIgnored private var refused: Set<[UUID]> = []
    /// Lo que pagaba el último movimiento borrado, para volver a pagarlo con «Deshacer» (ORC-490).
    private(set) var lastDeletedPaid: DeletedPaid?
    /// El último pago devuelto a «por pagar»: mientras se ve su aviso, su fila no salta de «Pagado» (ORC-490, como Android).
    var returnedPayment: ReturnedPayment?
    /// `returnedPayment` mientras se ve su aviso, el de `signal`; después, nulo. Pagos y el panel lo enseñan igual.
    func returned(while signal: UUID?) -> ReturnedPayment? {
        guard let returnedPayment, returnedPayment.signal != nil, returnedPayment.signal == signal else { return nil }
        return returnedPayment
    }
    var isLoading = false
    /// Los pagos fijos y sus cargos han llegado alguna vez. Sin los cargos, algo ya pagado parecería vencido.
    private(set) var isLoaded = false
    /// Por qué falló la última carga: lo que se ve es de antes, como en `FinanceModel`.
    private(set) var loadError: String?
    var error: String?
    @ObservationIgnored var turns = ReadTurns()

    init(household: Household, recurring: any RecurringService, goals: any GoalService,
         reminders: any ReminderScheduling = NoReminders(), today: @escaping () -> CalendarDay = { CalendarDay() }) {
        self.household = household
        recurringService = recurring
        goalService = goals
        self.reminders = reminders
        self.today = today
    }

    var activeSeries: [RecurringSeries] { series.filter { !$0.isArchived } }
    /// Los archivados y los pagos de una vez que ya pasaron.
    var finishedSeries: [RecurringSeries] { series.filter(isFinished) }

    var subscriptions: SubscriptionList { SubscriptionList(series, today: day) }

    func series(of kind: RecurringKind) -> [RecurringSeries] { series.filter { $0.kind == kind && !isFinished($0) } }

    private func isFinished(_ item: RecurringSeries) -> Bool {
        item.isArchived || (item.isOneOff && item.nextDue(onOrAfter: day) == nil)
    }

    /// Hoy (fijo en el modo de capturas).
    var day: CalendarDay { today() }

    var upcoming: [UpcomingCharge] {
        let settled = settled
        return series.upcoming(from: today(), days: 30).filter { !settled.contains(ReminderPlanner.id($0.series.id, due: $0.due)) }
    }

    /// Los avisos de los cargos ya confirmados o saltados, también antes de su día.
    private var settled: Set<String> { Set(charges.filter { !$0.isPending }.map { ReminderPlanner.id($0.seriesId, due: $0.dueOn) }) }

    /// Los pagos fijos con su estado, para el calendario.
    var schedule: PaymentSchedule { PaymentSchedule(series: series, charges: charges, today: today()) }

    /// Cargos que han llegado y esperan que los confirmes.
    var pending: [PendingCharge] { PendingCharges.pending(charges: charges, series: series).filter { $0.charge.dueOn <= today() } }

    func monthlyTotal(of kind: RecurringKind) -> Money { series.monthlyTotal(of: kind, on: today()) }

    /// Pagos fijos y suscripciones de los próximos 12 meses.
    var yearlyFixedTotal: Money { series.yearlyTotal(of: [.subscription, .essential], from: today()) }

    var progress: [GoalProgress] {
        let day = today()
        return goals.filter { !$0.isArchived }.map { GoalProgress(goal: $0, contributions: contributions, today: day) }
    }

    func progress(of goal: Goal) -> GoalProgress {
        GoalProgress(goal: goal, contributions: contributions, today: today())
    }

    func contributions(of goal: Goal) -> [GoalContribution] { contributions.filter { $0.goalId == goal.id } }

    func load() async {
        beginLoad()
        defer { endLoad() }
        let recurringService = recurringService, goalService = goalService, id = household.id, turn = nextTurn()
        // Con el guardado en marcha, esta lectura puede traer aún el día viejo: ese cambio no se olvida.
        let moves = moving.filter { !$0.value.isSaving }
        let loaded = await perform(turn: turn) {
            async let series = recurringService.recurringSeries(in: id)
            async let goals = goalService.goals(in: id)
            async let contributions = goalService.contributions(in: id)
            async let charges = recurringService.recurringCharges(in: id)
            let list = try await (series, goals, contributions, charges)
            store(list.0, in: \.series, turn: turn)
            store(list.1, in: \.goals, turn: turn)
            store(list.2, in: \.contributions, turn: turn)
            store(list.3, in: \.charges, turn: turn)
            store(true, in: \.isLoaded, turn: turn)
            // Si sigue en su día, aquel guardado no llegó. Si se ha vuelto a guardar mientras tanto, es otro.
            for (id, move) in moves where moving[id] === move { forgetSettled(id, in: list.0) }
        }
        store(loaded ? nil : error, in: \.loadError, turn: turn)
        // Cancelada, no sigue: ni apunta cargos ni toca los avisos.
        guard !Task.isCancelled else { return }
        await syncCharges(movements: knownMovements)
        // Si la carga falla, los avisos ya programados se quedan como estaban.
        if loaded { await reschedule() }
    }

    // MARK: Cargos pendientes

    /// Apunta los cargos que han llegado y empareja los pendientes con movimientos ya apuntados
    /// (del CSV o a mano), para que no se dupliquen. Con `reread`, porque han cambiado los movimientos, antes se vuelven a leer
    /// los cargos y después se programan otra vez sus avisos: el servidor cambia el cargo de un movimiento que se edita o se borra
    /// (ORC-465), y sin leerlo Pagos seguiría con el importe de antes y «Deshacer» diría que ha cambiado en otro dispositivo.
    func syncCharges(movements: [Movement], reread: Bool = false) async {
        knownMovements = movements
        guard !series.isEmpty, !Task.isCancelled else { return }
        if reread { await reloadCharges() }
        // Antes de crear o emparejar nada: el cargo del día nuevo parecería por pagar.
        for id in moving.keys { _ = try? await finishPendingMove(id) }
        let missing = PendingCharges.missing(series: series, existing: charges, today: today())
        if !missing.isEmpty, let created = try? await recurringService.createCharges(missing) {
            markChanged(\.charges)
            charges.append(contentsOf: created)
            // Si otro dispositivo los creó a la vez, se vuelven a leer.
            let turn = nextTurn()
            if created.count < missing.count, let all = try? await recurringService.recurringCharges(in: household.id) {
                store(all, in: \.charges, turn: turn)
            }
        }
        var stale = false
        // Se apartan antes de emparejar, no después: si no, tapan a un movimiento que sí es del otro pago (ORC-456). Lo que se está
        // deshaciendo no se empareja, porque su movimiento está a punto de borrarse.
        // Un par que el servidor no acepta (alguien dijo «No es este movimiento», ORC-490) se aparta y se prueba con el siguiente.
        var newlyRefused: Bool
        repeat {
            newlyRefused = false
            let aside = setAsideNow
            let pairs = PendingCharges.matches(charges: charges, series: series, movements: movements) { [refused] charge, movement in
                !aside.contains(movement) && !refused.contains([charge, movement])
            }
            for match in pairs {
                // Mientras se unían los otros se ha podido tocar «Deshacer».
                guard !setAsideNow.contains(match.movement), let charge = charges.first(where: { $0.id == match.charge }) else { continue }
                do {
                    try await change(charge, to: .confirmed, movement: match.movement)
                } catch AppError.notThisMovement {
                    refused.insert([match.charge, match.movement])
                    newlyRefused = true
                } catch {
                    stale = true
                }
            }
        } while newlyRefused
        // Si alguno no se pudo enlazar (por ejemplo, otro dispositivo lo cambió antes), se vuelven a leer.
        if stale { await reloadCharges() }
        await repairMoved()
        if reread { await reschedule() }
    }

    /// Un `finishMove` cortado a la mitad, si además se cierra la app, deja el mismo movimiento en el cargo del día nuevo y en el
    /// del anterior: se salta el que no es del día de su pago de una vez. Nunca falla.
    private func repairMoved() async {
        for item in series where item.isOneOff {
            let paid = charges.filter { $0.seriesId == item.id && $0.status == .confirmed && $0.transactionId != nil }
            guard let current = paid.first(where: { $0.dueOn == item.startsOn }) else { continue }
            for old in paid where old.id != current.id && old.transactionId == current.transactionId {
                try? await change(old, to: .skipped)
            }
        }
    }

    private func readCharges() async throws {
        let turn = nextTurn()
        store(try await recurringService.recurringCharges(in: household.id), in: \.charges, turn: turn)
    }

    /// Nunca falla: si no se pueden leer, se quedan los que había.
    func reloadCharges() async { try? await readCharges() }

    private func change(_ charge: RecurringCharge, to status: ChargeStatus, movement: UUID? = nil) async throws {
        let saved = try await recurringService.updateCharge(charge, status: status, transactionId: movement)
        markChanged(\.charges)
        charges = charges.map { $0.id == saved.id ? saved : $0 }
    }

    /// Crea el movimiento del cargo. Devuelve false si falla (el error queda en `error`).
    @discardableResult
    func confirm(_ item: PendingCharge, with draft: MovementDraft, finance: FinanceModel, undo: UndoCenter? = nil) async -> Bool {
        var movement: Movement?
        let ok = await perform {
            // Ya estaba pagado en otro día: al acabar el cambio, este cargo queda pagado con aquel movimiento.
            if try await finishPendingMove(item.series.id), charges.contains(where: { $0.id == item.id && $0.status == .confirmed }) { return }
            movement = try await confirm(item.charge.id, with: draft, finance: finance)
        }
        // Como en Android: «Deshacer» de lo que ha pagado este guardado; si lo pagó otro, no hay nada que deshacer.
        if ok, let undo {
            if let movement {
                offer(PaidCharge(chargeId: item.charge.id, movement: movement), name: item.series.trimmedName,
                      isIncome: item.series.kind == .income, finance: finance, undo: undo)
            } else {
                undo.forget()
            }
        }
        return ok
    }

    private func confirm(_ chargeId: UUID, with draft: MovementDraft, finance: FinanceModel) async throws -> Movement {
        let movement: Movement
        do {
            movement = try await recurringService.confirmCharge(chargeId, with: draft)
        } catch {
            // Pudo llegar y perderse la respuesta: si el cargo tiene justo ese movimiento, está hecho.
            await reloadCharges()
            guard let id = charges.first(where: { $0.id == chargeId && $0.status == .confirmed })?.transactionId,
                  let stored = try? await finance.movement(id), isOwn(stored, draft) else { throw error }
            return stored
        }
        markChanged(\.charges)
        if let index = charges.firstIndex(where: { $0.id == chargeId }) {
            charges[index].status = .confirmed
            charges[index].transactionId = movement.id
            charges[index].amount = movement.amount
        }
        // Confirmarlo cambia su versión en el servidor: se vuelven a leer.
        await reloadCharges()
        return movement
    }

    /// Si es el movimiento que iba a crear `draft`. El importe del cargo no lo dice: al emparejarlo con uno importado no cambia.
    private func isOwn(_ movement: Movement, _ draft: MovementDraft) -> Bool {
        movement.importHash == nil && movement.accountId == draft.accountId && movement.bookedOn == draft.bookedOn
            && movement.amount == draft.amount && movement.description == draft.description.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// El cargo de ese día, que se apunta si aún no lo está.
    private func charge(of item: RecurringSeries, on day: CalendarDay, amount: Money) async throws -> RecurringCharge? {
        func stored() -> RecurringCharge? { charges.first { $0.seriesId == item.id && $0.dueOn == day } }
        if stored() == nil {
            let created = try await recurringService.createCharges([
                RecurringCharge(householdId: item.householdId, seriesId: item.id, dueOn: day, amount: amount)
            ])
            markChanged(\.charges)
            charges += created
            // Vacío: otro dispositivo lo creó antes, y hay que leer el suyo.
            if created.isEmpty { await reloadCharges() }
        }
        return stored()
    }

    /// Marca un pago como pagado (o cobrado) desde esa cuenta, con el importe previsto, y recarga saldos y movimientos. Si aún
    /// no había llegado su día, se apunta ahora su cargo y el movimiento lleva la fecha de hoy; si ya había pasado, la suya.
    /// Nil sin error: ya estaba pagado en otro día, y no hay nada que deshacer.
    func markPaid(_ payment: ScheduledPayment, from accountId: UUID, finance: FinanceModel) async -> PaidCharge? {
        let item = payment.series
        var paid: PaidCharge?
        await perform {
            if try await finishPendingMove(item.id),
               charges.contains(where: { $0.seriesId == item.id && $0.dueOn == payment.due && $0.status == .confirmed }) { return }
            guard let charge = try await charge(of: item, on: payment.due, amount: payment.amount), charge.isPending else {
                throw AppError.movementChanged
            }
            let movement = try await confirm(charge.id, with: MovementDraft(
                accountId: accountId, categoryId: item.categoryId, bookedOn: min(payment.due, today()), amount: payment.amount,
                description: item.trimmedName), finance: finance)
            paid = PaidCharge(chargeId: charge.id, movement: movement)
        }
        // Puede que otro dispositivo lo confirmara: se ve lo que hay.
        if paid == nil { await reloadCharges() }
        await finance.load()
        await reschedule()
        return paid
    }

    /// Deshace `markPaid` en un solo paso del servidor (`undo_recurring_charge`), como Android: el cargo vuelve a «por pagar» y se
    /// borra su movimiento, o no cambia nada. El cargo se busca por el movimiento: si el pago ha cambiado de día, es otro. Si se
    /// perdió la respuesta, repetirlo no hace nada más y se vuelven a leer los cargos.
    func undoPaid(_ paid: PaidCharge, finance: FinanceModel) async -> Bool {
        let time = BackgroundTime()
        defer { time.end() }
        undoing.insert(paid.movement.id)
        defer { undoing.remove(paid.movement.id) }
        let ok = await perform {
            // Con un cambio de día a medias, el movimiento puede estar en los dos cargos: primero se acaba.
            if let seriesId = charges.first(where: { $0.transactionId == paid.movement.id || $0.id == paid.chargeId })?.seriesId {
                _ = try await finishPendingMove(seriesId)
            }
            let changed: [RecurringCharge]
            do {
                changed = try await recurringService.undoCharge(movement: paid.movement.id, seen: paid.movement.updatedAt)
            } catch AppError.movementChanged {
                await reloadCharges()
                throw AppError.movementChanged
            }
            // Vacío: el movimiento ya no está, y su cargo lo dice el servidor.
            if changed.isEmpty { try await readCharges() } else { put(changed) }
        }
        // El servidor ha borrado el movimiento: saldos y listas se vuelven a leer.
        if ok { await finance.load() }
        await reschedule()
        return ok
    }

    // MARK: Devolver a «por pagar» (ORC-490, docs/decisiones/pagos.md)

    /// El cargo tal como está ahora.
    func current(_ charge: RecurringCharge) -> RecurringCharge { charges.first { $0.id == charge.id } ?? charge }

    /// Los cargos pagados con ese movimiento.
    func paidWith(_ movementId: UUID) -> [RecurringCharge] { charges.filter { $0.transactionId == movementId } }

    /// Si `movement`, leído ahora del servidor, ya paga el mismo pago que `charge`: la recarga lo ha unido al de su día nuevo. No vale
    /// el de otra semana u otro mes de la serie (`samePayment`): ese lo pagaría por error, y serían dos gastos.
    func pays(_ movement: UUID, samePaymentAs charge: RecurringCharge) async throws -> Bool {
        try await readCharges()
        guard let item = series.first(where: { $0.id == charge.seriesId }) else { return false }
        return paidWith(movement).contains {
            $0.seriesId == charge.seriesId && $0.status == .confirmed && item.samePayment($0.dueOn, charge.dueOn)
        }
    }

    /// Devuelve a «por pagar» `charge`, visto pagado con `movement` (nil: sin movimiento, o sin cargar si `charge` lo tiene). El
    /// servidor borra el movimiento si lo apuntó la app; si no, lo deja y no se vuelven a unir. Lanza el fallo tal cual.
    func unpay(_ charge: RecurringCharge, movement: Movement?) async throws {
        let changed: [RecurringCharge]
        do {
            changed = try await recurringService.unpayCharge(charge.id, movement: charge.transactionId, seen: movement?.updatedAt,
                                                             origin: charge.movementOrigin)
        } catch AppError.movementChanged {
            await reloadCharges()
            throw AppError.movementChanged
        }
        if let id = charge.transactionId, charge.movementOrigin != .created { refused.insert([charge.id, id]) }
        put(changed)
        await reschedule()
    }

    /// «Deshacer» de `unpay` o de borrar el movimiento: vuelve a pagar `charge` con `movement` y el origen que tenía.
    func relink(_ charge: RecurringCharge, movement: UUID?) async throws {
        do {
            put(try await recurringService.relinkCharge(charge.id, movement: movement, origin: charge.movementOrigin,
                                                         amount: movement == nil ? charge.amount : nil))
        } catch AppError.movementChanged {
            await reloadCharges()
            throw AppError.movementChanged
        }
        if let movement { refused.remove([charge.id, movement]) }
        await reschedule()
    }

    private func put(_ changed: [RecurringCharge]) {
        markChanged(\.charges)
        for charge in changed {
            if let index = charges.firstIndex(where: { $0.id == charge.id }) { charges[index] = charge } else { charges.append(charge) }
        }
    }

    /// Borra un movimiento que no es de una transferencia. Si pagaba algo, el servidor lo devuelve a «por pagar»; se apunta qué
    /// era, con sus rechazos, para que «Deshacer» lo deje como estaba.
    func delete(_ movement: Movement, finance: FinanceModel) async -> Bool {
        // Leídos ahora, como Android: con los de memoria, viejos, «Deshacer» no volvería a pagar lo que pagaba. Si no llegan, no se
        // borra, que «Deshacer» los perdería.
        let paid: [RecurringCharge], rejections: [ChargeRejection]
        do {
            try await readCharges()
            paid = paidWith(movement.id)
            rejections = try await recurringService.chargeRejections(in: household.id, movement: movement.id)
        } catch {
            finance.error = (error as? AppError)?.text ?? AppError.network.text
            return false
        }
        guard await finance.delete(movement) else { return false }
        lastDeletedPaid = movement.transferId == nil ? DeletedPaid(movement: movement.id, charges: paid, rejections: rejections) : nil
        if !paid.isEmpty { await reloadCharges() }
        await reschedule()
        return true
    }

    /// Borra varios a la vez, sin «Deshacer» (la pregunta lo dice). Los pagos que pagaban vuelven a «por pagar» en el servidor.
    func delete(_ movements: [Movement], finance: FinanceModel) async -> Bool {
        let paid = movements.contains { !paidWith($0.id).isEmpty || $0.transferId != nil }
        guard await finance.delete(movements) else { return false }
        if paid { await reloadCharges() }
        await reschedule()
        return true
    }

    /// «Deshacer» del borrado: vuelve a apuntar el movimiento (con otro id), con sus rechazos y pagando lo que pagaba, como
    /// `vuelveAApuntar` en Android. Sin conexión a medias, el aviso ofrece «Reintentar», que sigue con la misma copia: cada paso se
    /// puede repetir sin apuntarlo dos veces. Mientras tanto la copia se aparta, para que la recarga no la una a otro pago.
    func undoDelete(finance: FinanceModel, undo: UndoCenter) async {
        guard let movement = finance.lastDeleted else { return }
        let deleted = lastDeletedPaid?.movement == movement.id ? lastDeletedPaid : nil
        lastDeletedPaid = nil
        guard let deleted, !deleted.charges.isEmpty || !deleted.rejections.isEmpty else { return await finance.undoDelete() }
        finance.lastDeleted = nil
        let copy = FinanceModel.copy(of: movement)
        let again = { [self] in try await setAside(copy.id) { try await relinkAgain(copy, deleted, finance: finance) } }
        do {
            try await again()
        } catch AppError.network {
            undo.offerRetry(String(localized: "No se ha deshecho. Revisa la conexión."), retry: again)
            retrying = Retrying(copy: copy.id, signal: undo.signal, undo: undo)
        } catch {
            undo.cannot((error as? AppError)?.text ?? AppError.unknown("undoDelete").text ?? "")
        }
    }

    private func relinkAgain(_ copy: MovementDraft, _ deleted: DeletedPaid, finance: FinanceModel) async throws {
        guard let again = await finance.addMovement(copy) else { throw AppError.network }
        do {
            try await recurringService.addRejections(deleted.rejections.map { var r = $0; r.transactionId = again.id; return r })
        } catch AppError.network {
            throw AppError.network
        } catch is AppError {
            // El pago del que se rechazó ya no existe: no hay nada que apartar.
        }
        for charge in deleted.charges {
            do {
                try await relink(charge, movement: again.id)
            } catch AppError.movementChanged {
                // Otro dispositivo ya lo ha pagado: el movimiento vuelve igual, que es lo que se había borrado.
            }
        }
        await reloadCharges()
    }

    /// Falla con `movementChanged` si `charge`, leído ahora del servidor, ya está pagado con otro movimiento que `movement`: apuntar
    /// otra vez el que se borró lo cobraría dos veces (`requireFree` en Android).
    func requireFree(_ charge: RecurringCharge, movement: UUID) async throws {
        try await readCharges()
        guard let now = charges.first(where: { $0.id == charge.id }) else { throw AppError.movementChanged }
        if now.status == .confirmed, now.transactionId != movement { throw AppError.movementChanged }
    }

    /// Aparta `movement` mientras dura `work`: la recarga no lo empareja con un pago.
    func setAside<T>(_ movement: UUID, _ work: () async throws -> T) async rethrows -> T {
        undoing.insert(movement)
        defer { undoing.remove(movement) }
        return try await work()
    }

    /// Si «Deshacer» ese pago aún puede servir. No, si otro dispositivo ya lo cambió.
    func canUndo(_ paid: PaidCharge) -> Bool { charge(undoing: paid) != nil }

    /// El cargo que tiene ese movimiento. No siempre es el que se marcó: el pago puede haber cambiado de día.
    private func charge(undoing paid: PaidCharge) -> RecurringCharge? {
        charges.first { $0.transactionId == paid.movement.id }
    }

    /// Ese cargo no se ha cobrado (o no se va a cobrar).
    @discardableResult
    func skip(_ item: PendingCharge) async -> Bool {
        let ok = await perform { try await change(item.charge, to: .skipped) }
        // Si otro dispositivo lo cambió antes, se recarga para que se vea lo nuevo detrás del aviso.
        if !ok { await reloadCharges() }
        return ok
    }

    // MARK: Pagos recurrentes

    /// Un pago fijo sin versión (`updatedAt`) aún no se ha leído del servidor: es un alta, con el id que le dio el
    /// formulario, y guardarlo otra vez con el mismo no crea otro. Con versión es un cambio sobre esa versión.
    /// Si solo falla el icono, devuelve true y `error` lo dice.
    @discardableResult
    func save(_ item: RecurringSeries) async -> Bool {
        if let issue = item.issue { error = issue.text; return false }
        let time = BackgroundTime()
        defer { time.end() }
        // Un cambio de día anterior se acaba antes de hacer otro.
        _ = try? await finishPendingMove(item.id)
        let isNew = item.updatedAt == nil
        let before = series.first { $0.id == item.id }
        // Puede estar pagado sin que se sepa aquí (otro dispositivo, o una respuesta perdida): sin mirarlo, en el día nuevo se
        // pagaría otra vez.
        if let before, before.isOneOff, before.startsOn != item.startsOn {
            guard await perform({ try await readCharges() }) else { return false }
        }
        let move = rememberMove(from: before, to: item)
        let ok = await perform {
            let stored = isNew ? try await recurringService.createRecurring(item) : try await recurringService.updateRecurring(item)
            let saved = await withIcon(stored, item.icon)
            markChanged(\.series)
            series.removeAll { $0.id == item.id || $0.id == saved.id }
            series.append(saved)
            series.sort { $0.trimmedName.localizedStandardCompare($1.trimmedName) == .orderedAscending }
        }
        // Si otro dispositivo lo cambió antes, se recarga para que se vea lo nuevo detrás del aviso.
        if !ok {
            await reloadAfterSave {
                let turn = nextTurn()
                store(try await recurringService.recurringSeries(in: household.id), in: \.series, turn: turn)
            }
        }
        // También si ha fallado: puede haber llegado, y entonces ya se ve en el día nuevo.
        if let before, let saved = series.first(where: { $0.id == item.id }), saved.isOneOff, saved.startsOn != before.startsOn {
            // El servidor puede haber movido ya el cargo al guardar (ORC-447).
            await reloadCharges()
            await moveCharges(of: saved)
        } else if let before, let saved = series.first(where: { $0.id == item.id }), saved.startsOn != before.startsOn {
            // Uno que se repite: los cargos los pone al día el servidor al guardar (ORC-497). Solo hay que leerlos.
            await reloadCharges()
        }
        move?.isSaving = false
        // Si se corta sigue apuntado: se acaba al volver a cargar y, hasta entonces, el día nuevo no se puede pagar.
        try? await finishMove(item.id)
        if ok { forgetSettled(item.id, in: series) }
        await reschedule()
        return ok
    }

    /// Pone el icono, que se guarda aparte, si es otro. Si falla no se pierde lo demás, que ya está guardado.
    private func withIcon(_ saved: RecurringSeries, _ icon: String?) async -> RecurringSeries {
        guard saved.icon != icon else { return saved }
        do {
            return try await recurringService.setRecurringIcon(saved, icon)
        } catch {
            // Pudo llegar y perderse la respuesta: lo guardado lo dice, y sin su versión el siguiente cambio chocaría con este.
            let stored = (try? await recurringService.recurringSeries(in: household.id))?.first { $0.id == saved.id } ?? saved
            guard stored.icon != icon else { return stored }
            Self.record(error, in: #function)
            self.error = (error as? AppError)?.isMissingOnServer == true
                ? String(localized: "El pago se ha guardado, pero todavía no se puede elegir su icono. Vuelve a probar más adelante.")
                : String(localized: "El pago se ha guardado, pero su icono no. Vuelve a elegirlo.")
            return stored
        }
    }

    /// Un pago de una vez cambia de día: el cargo que esperaba en el anterior se salta, para que no salga dos veces. Nunca falla.
    private func moveCharges(of item: RecurringSeries) async {
        for charge in charges where charge.seriesId == item.id {
            if charge.isPending, charge.dueOn != item.startsOn {
                try? await change(charge, to: .skipped)
            } else if charge.status == .skipped, charge.dueOn == item.startsOn {
                try? await change(charge, to: .pending)
            }
        }
    }

    /// Si `item` va a cambiar de día un pago de una vez que ya tiene su cargo, pagado o esperando, lo apunta en `moving`. Antes de
    /// guardar: puede llegar y perderse la respuesta. Lo que se pagó cuando se repetía no cuenta.
    private func rememberMove(from before: RecurringSeries?, to item: RecurringSeries) -> DayMove? {
        guard let before else { return nil }
        var chargeId = moving[before.id]?.chargeId
        if chargeId == nil, before.isOneOff, before.startsOn != item.startsOn {
            chargeId = charges.first { $0.seriesId == before.id && $0.dueOn == before.startsOn && $0.status != .skipped }?.id
        }
        let move = chargeId.map(DayMove.init)
        moving[before.id] = move
        return move
    }

    /// Si el pago de una vez que cambia de día ya estaba pagado, lo sigue estando en el nuevo, con su mismo movimiento; si no, su
    /// cargo del día viejo se salta. Si falla a mitad, lanza y sigue en `moving`: cada paso se puede repetir.
    private func finishMove(_ seriesId: UUID) async throws {
        guard let move = moving[seriesId] else { return }
        guard let item = series.first(where: { $0.id == seriesId }), item.isOneOff,
              let paid = charges.first(where: { $0.id == move.chargeId }), paid.status != .skipped else {
            moving[seriesId] = nil
            return
        }
        // Ya está en su día, o el cambio llegó y aún no se ha leído: lo quita `forgetSettled`.
        guard paid.dueOn != item.startsOn else { return }
        if paid.isPending {
            await moveCharges(of: item)
            if charges.contains(where: { $0.id == paid.id && $0.isPending }) { throw AppError.network }
            moving[seriesId] = nil
            return
        }
        guard let moved = try await charge(of: item, on: item.startsOn, amount: paid.amount) else { throw AppError.network }
        if moved.status != .confirmed { try await change(moved, to: .confirmed, movement: paid.transactionId) }
        try await change(paid, to: .skipped)
        moving[seriesId] = nil
    }

    /// Acaba el cambio de día que esa serie tuviera a medias. Lanza si no puede. False si no había. Se vuelve a leer todo: si se
    /// perdió la respuesta, aquí la serie sigue en el día viejo.
    private func finishPendingMove(_ seriesId: UUID) async throws -> Bool {
        guard moving[seriesId] != nil else { return false }
        let turn = nextTurn()
        store(try await recurringService.recurringSeries(in: household.id), in: \.series, turn: turn)
        await reloadCharges()
        try await finishMove(seriesId)
        return true
    }

    /// Quita de `moving` un pago que sigue en el día de su cargo pagado. `series`, recién leída o guardada.
    private func forgetSettled(_ seriesId: UUID, in series: [RecurringSeries]) {
        guard let move = moving[seriesId], let paid = charges.first(where: { $0.id == move.chargeId }),
              series.contains(where: { $0.id == seriesId && $0.startsOn == paid.dueOn }) else { return }
        moving[seriesId] = nil
    }

    @discardableResult
    func delete(_ item: RecurringSeries) async -> Bool {
        let ok = await perform {
            try await recurringService.deleteRecurring(item.id)
            moving[item.id] = nil
            markChanged(\.series)
            markChanged(\.charges)
            series.removeAll { $0.id == item.id }
            charges.removeAll { $0.seriesId == item.id }
        }
        if ok { await reschedule() }
        return ok
    }

    func reschedule() async {
        // De lo que ya se pagó antes de su día no se avisa.
        let settled = settled
        let plan = ReminderPlanner.plan(series, today: today()).filter { !settled.contains($0.id) }
        await reminders.replace(with: plan, prefix: ReminderPlanner.prefix)
        await rescheduleHabits()
    }

    /// Recordatorio para apuntar gastos y aviso del resumen semanal, según Ajustes.
    func rescheduleHabits() async {
        let settings = HabitSettings.current
        var plan: [PlannedReminder] = []
        if settings.logReminder != .off {
            plan += HabitReminderPlanner.logReminders(today: today(), hour: settings.logHour,
                                                      weekly: settings.logReminder == .weekly)
        }
        if settings.weeklySummary {
            plan += HabitReminderPlanner.weeklySummary(today: today())
        }
        await reminders.replace(with: plan, prefix: HabitReminderPlanner.prefix)
    }

    // MARK: Metas

    /// Una meta sin versión (`updatedAt`) aún no se ha leído del servidor: es un alta, con el id que le dio el
    /// formulario, y guardarla otra vez con el mismo no crea otra. Con versión es un cambio sobre esa versión.
    @discardableResult
    func save(_ goal: Goal) async -> Bool {
        if let issue = goal.issue { error = issue.text; return false }
        let isNew = goal.updatedAt == nil
        let ok = await perform {
            let saved = isNew ? try await goalService.createGoal(goal) : try await goalService.updateGoal(goal)
            markChanged(\.goals)
            if let index = goals.firstIndex(where: { $0.id == goal.id || $0.id == saved.id }) {
                goals[index] = saved
            } else {
                goals.append(saved)
            }
        }
        // Si otro dispositivo la cambió antes, se recarga para que se vea lo nuevo detrás del aviso.
        if !ok { await reloadAfterSave(reloadGoals) }
        return ok
    }

    private func reloadGoals() async throws {
        let turn = nextTurn()
        async let goals = goalService.goals(in: household.id)
        async let contributions = goalService.contributions(in: household.id)
        let loaded = try await (goals, contributions)
        store(loaded.0, in: \.goals, turn: turn)
        store(loaded.1, in: \.contributions, turn: turn)
    }

    @discardableResult
    func delete(_ goal: Goal) async -> Bool {
        await perform {
            try await goalService.deleteGoal(goal.id)
            markChanged(\.goals)
            markChanged(\.contributions)
            goals.removeAll { $0.id == goal.id }
            contributions.removeAll { $0.goalId == goal.id }
        }
    }

    /// `id` lo da el formulario, uno por formulario: apuntarla otra vez con el mismo no la duplica.
    @discardableResult
    func contribute(_ amount: Money, to goal: Goal, on day: CalendarDay, note: String?, id: UUID = UUID()) async -> Bool {
        let trimmed = note?.trimmingCharacters(in: .whitespacesAndNewlines)
        let item = GoalContribution(id: id, householdId: household.id, goalId: goal.id, amount: amount, madeOn: day,
                                    note: trimmed?.isEmpty == false ? trimmed : nil)
        if let issue = item.issue { error = issue.text; return false }
        let ok = await perform {
            let saved = try await goalService.addContribution(item)
            markChanged(\.contributions)
            contributions.removeAll { $0.id == saved.id }
            contributions.insert(saved, at: 0)
            contributions.sort { $0.madeOn > $1.madeOn }
        }
        // Puede que ya estuviera guardada con otros datos: se recarga para que se vea detrás del aviso.
        if !ok { await reloadAfterSave(reloadGoals) }
        // Al llegar al objetivo, se marca como conseguida. Sobre la meta que hay cargada ahora, no la del formulario:
        // solo se le pone la fecha, así que no pisa nada de lo que otro dispositivo haya cambiado.
        if ok, let current = goals.first(where: { $0.id == goal.id }) ?? Optional(goal),
           progress(of: current).isReached, current.completedAt == nil {
            var done = current
            done.completedAt = Date()
            await save(done)
        }
        return ok
    }

    /// «Deshacer» de una aportación recién apuntada: se borra y, si la marca de conseguida la puso ese guardado y sin ella ya no
    /// llega, se quita sobre la meta recién leída (docs/decisiones/deshacer.md). Una que ya no está cuenta como deshecha.
    func undoContribution(_ contribution: GoalContribution, mark: Date?) async throws {
        try await goalService.deleteContribution(contribution.id)
        markChanged(\.contributions)
        contributions.removeAll { $0.id == contribution.id }
        guard let mark else { return }
        try await reloadGoals()
        guard var goal = goals.first(where: { $0.id == contribution.goalId }), goal.completedAt == mark,
              !progress(of: goal).isReached else { return }
        goal.completedAt = nil
        let saved: Goal
        do {
            saved = try await goalService.updateGoal(goal)
        } catch AppError.movementChanged {
            // La aportación ya se ha borrado: lo que no se ha podido es quitar la marca, porque la meta ha cambiado.
            try? await reloadGoals()
            throw UndoPartial()
        }
        markChanged(\.goals)
        if let index = goals.firstIndex(where: { $0.id == saved.id }) { goals[index] = saved }
    }

    func goal(_ id: UUID) -> Goal? { goals.first { $0.id == id } }

    /// `save` que devuelve lo guardado, para «Deshacer» al archivar. Nil si falla.
    func saved(_ goal: Goal) async -> Goal? { await save(goal) ? self.goal(goal.id) : nil }
    func saved(_ item: RecurringSeries) async -> RecurringSeries? { await save(item) ? series.first { $0.id == item.id } : nil }

    // MARK: «Deshacer» de una compra que se repite (docs/decisiones/deshacer.md)

    /// Los cargos ya cerrados (pagados o saltados) del pago fijo `seriesId`, con su movimiento.
    func settledCharges(_ seriesId: UUID) -> [UUID: UUID?] {
        Dictionary(uniqueKeysWithValues: charges.filter { $0.seriesId == seriesId && !$0.isPending }.map { ($0.id, $0.transactionId) })
    }

    /// Falla si `saved` ha cambiado desde que se guardó, o si después se ha pagado o saltado alguno de sus cargos. `settled`, los
    /// que ya estaban cerrados al guardar: los emparejó la propia app y no son un cambio.
    func requireUnchanged(_ saved: RecurringSeries, settled: [UUID: UUID?]) async throws {
        let turn = nextTurn()
        store(try await recurringService.recurringSeries(in: household.id), in: \.series, turn: turn)
        try await readCharges()
        let now = series.first { $0.id == saved.id }
        if UndoStep.created(saved: saved.updatedAt, exists: now != nil, now: now?.updatedAt) == .changed { throw AppError.movementChanged }
        if settledCharges(saved.id).contains(where: { id, movement in settled[id] != .some(movement) }) { throw AppError.movementChanged }
    }

    /// Quita el pago fijo recién creado, con sus cargos. Si ya no está, está hecho.
    func undo(_ saved: RecurringSeries) async throws {
        guard let version = saved.updatedAt else { throw AppError.movementChanged }
        try await recurringService.deleteRecurring(saved.id, version: version)
        moving[saved.id] = nil
        markChanged(\.series)
        markChanged(\.charges)
        series.removeAll { $0.id == saved.id }
        charges.removeAll { $0.seriesId == saved.id }
        await reschedule()
    }

    @discardableResult
    func delete(_ contribution: GoalContribution) async -> Bool {
        await perform {
            try await goalService.deleteContribution(contribution.id)
            markChanged(\.contributions)
            contributions.removeAll { $0.id == contribution.id }
        }
    }
}
