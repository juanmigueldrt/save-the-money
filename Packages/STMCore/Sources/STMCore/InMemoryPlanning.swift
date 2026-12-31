import Foundation

extension InMemoryBackend: RecurringService, GoalService {
    @discardableResult
    private func requirePlanningMember(of householdId: UUID, _ operation: String = #function) throws -> UUID {
        let user = try requireUser(operation)
        guard isMember(user, of: householdId) else { throw AppError.unknown("no es miembro") }
        return user
    }

    /// Imita las claves foráneas compuestas y el RLS: cuenta y categoría tienen que ser del mismo hogar y propias.
    private func checkReferences(account: UUID?, category: UUID?, in householdId: UUID, by user: UUID) throws {
        if let account, !financeAccounts.contains(where: { $0.id == account && $0.householdId == householdId })
            || !isMine(account, in: householdId, user: user) {
            throw AppError.unknown("cuenta de otro hogar")
        }
        if let category, !financeCategories.contains(where: { $0.id == category && $0.householdId == householdId })
            || !isMine(category, in: householdId, user: user) {
            throw AppError.unknown("categoría de otro hogar")
        }
    }

    // MARK: RecurringService

    public func recurringSeries(in householdId: UUID) async throws -> [RecurringSeries] {
        let user = try requirePlanningMember(of: householdId)
        return recurring.filter { $0.householdId == householdId && isMine($0.id, in: householdId, user: user) }
            .sorted { $0.trimmedName.localizedStandardCompare($1.trimmedName) == .orderedAscending }
    }

    public func createRecurring(_ series: RecurringSeries) async throws -> RecurringSeries {
        let user = try requirePlanningMember(of: series.householdId)
        if let issue = series.issue { throw AppError.validation(.recurring(issue)) }
        try checkReferences(account: series.accountId, category: series.categoryId, in: series.householdId, by: user)
        // Repetir el alta solo vale con el mismo hogar, nombre, tipo, importe y primer día.
        if let stored = try replayed(recurring.first(where: { $0.id == series.id }), by: user, same: {
            $0.householdId == series.householdId && $0.name == series.trimmedName && $0.kind == series.kind
                && $0.amount.minor == series.amount.minor && $0.startsOn == series.startsOn
        }) { return stored }
        var saved = series
        saved.name = series.trimmedName
        saved.icon = nil
        saved.updatedAt = nextVersion()
        recurring.append(saved)
        creators[saved.id] = user
        return saved
    }

    public func updateRecurring(_ series: RecurringSeries) async throws -> RecurringSeries {
        if let issue = series.issue { throw AppError.validation(.recurring(issue)) }
        guard let index = recurring.firstIndex(where: { $0.id == series.id }) else { throw AppError.movementChanged }
        let householdId = recurring[index].householdId
        let user = try requireCurrent(series.id, seen: series.updatedAt, stored: recurring[index].updatedAt, in: householdId)
        try checkReferences(account: series.accountId, category: series.categoryId, in: householdId, by: user)
        var saved = series
        saved.householdId = householdId
        saved.name = series.trimmedName
        saved.icon = recurring[index].icon
        saved.updatedAt = nextVersion()
        recurring[index] = saved
        return saved
    }

    public func setRecurringIcon(_ series: RecurringSeries, _ icon: String?) async throws -> RecurringSeries {
        guard let index = recurring.firstIndex(where: { $0.id == series.id }) else { throw AppError.movementChanged }
        _ = try requireCurrent(series.id, seen: series.updatedAt, stored: recurring[index].updatedAt, in: recurring[index].householdId)
        recurring[index].icon = icon
        recurring[index].updatedAt = nextVersion()
        return recurring[index]
    }

    public func deleteRecurring(_ seriesId: UUID) async throws {
        guard let series = recurring.first(where: { $0.id == seriesId }) else { return }
        let user = try requirePlanningMember(of: series.householdId)
        guard isMine(seriesId, in: series.householdId, user: user) else { return }
        recurring.removeAll { $0.id == seriesId }
        chargeList.removeAll { $0.seriesId == seriesId }
    }

    public func deleteRecurring(_ seriesId: UUID, version: String) async throws {
        guard let series = recurring.first(where: { $0.id == seriesId }) else { return }
        let user = try requirePlanningMember(of: series.householdId)
        guard isMine(seriesId, in: series.householdId, user: user) else { return }
        guard series.updatedAt == version else { throw AppError.movementChanged }
        try await deleteRecurring(seriesId)
    }

    public func recurringCharges(in householdId: UUID) async throws -> [RecurringCharge] {
        let user = try requirePlanningMember(of: householdId)
        return chargeList.filter { $0.householdId == householdId && isMine($0.id, in: householdId, user: user) }
    }

    public func createCharges(_ charges: [RecurringCharge]) async throws -> [RecurringCharge] {
        var created: [RecurringCharge] = []
        for charge in charges {
            let user = try requirePlanningMember(of: charge.householdId)
            guard recurring.contains(where: { $0.id == charge.seriesId && $0.householdId == charge.householdId }),
                  isMine(charge.seriesId, in: charge.householdId, user: user) else {
                throw AppError.unknown("serie de otro hogar")
            }
            if chargeList.contains(where: { $0.seriesId == charge.seriesId && $0.dueOn == charge.dueOn }) { continue }
            var saved = charge
            saved.updatedAt = nextVersion()
            // Como el servidor (ORC-465): al crearlo, el previsto es el que llega.
            saved.expected = charge.amount
            chargeList.append(saved)
            creators[saved.id] = user
            created.append(saved)
        }
        return created
    }

    public func confirmCharge(_ chargeId: UUID, with draft: MovementDraft) async throws -> Movement {
        guard let index = chargeList.firstIndex(where: { $0.id == chargeId }) else { throw AppError.unknown("no existe") }
        // Como el servidor: un cargo ajeno no se ve. Sin pasar por `requireUser`: los fallos
        // pedidos siguen saltando en `addMovement`, como antes.
        guard let user = currentUser, isMine(chargeId, in: chargeList[index].householdId, user: user) else {
            throw AppError.unknown("no existe")
        }
        guard chargeList[index].isPending else { throw AppError.invalidInput(localized("Ese cargo ya no está pendiente.")) }
        let movement = try await addMovement(draft, in: chargeList[index].householdId)
        chargeList[index].status = .confirmed
        chargeList[index].transactionId = movement.id
        chargeList[index].amount = movement.amount
        chargeList[index].movementOrigin = .created
        // Como el servidor: confirmarlo cambia la fila, y con ella su versión.
        chargeList[index].updatedAt = nextVersion()
        return movement
    }

    public func updateCharge(_ charge: RecurringCharge, status: ChargeStatus,
                             transactionId: UUID?) async throws -> RecurringCharge {
        guard let index = chargeList.firstIndex(where: { $0.id == charge.id }) else { throw AppError.movementChanged }
        _ = try requireCurrent(charge.id, seen: charge.updatedAt, stored: chargeList[index].updatedAt,
                               in: chargeList[index].householdId)
        let movement = status == .pending ? nil : transactionId
        chargeList[index].movementOrigin = try origin(linking: chargeList[index], to: movement)
        chargeList[index].status = status
        chargeList[index].transactionId = movement
        chargeList[index].updatedAt = nextVersion()
        return chargeList[index]
    }

    /// Como `private.charge_link` del servidor: un movimiento rechazado para ese pago no se une (STM09), y el origen lo pone la
    /// base: el mismo movimiento se queda con el suyo; el de otro cargo del mismo pago lo lleva; si no, emparejado.
    private func origin(linking charge: RecurringCharge, to movement: UUID?) throws -> MovementOrigin? {
        guard let movement else { return nil }
        if movement == charge.transactionId { return charge.movementOrigin }
        if let series = recurring.first(where: { $0.id == charge.seriesId }),
           rejectionList.contains(where: { $0.rejection.transactionId == movement && $0.rejection.applies(to: charge.dueOn, of: series) }) {
            throw AppError.notThisMovement
        }
        if let other = chargeList.first(where: { $0.transactionId == movement && $0.seriesId == charge.seriesId && $0.id != charge.id }) {
            return other.movementOrigin
        }
        return .matched
    }

    /// Devolver a «por pagar» (ORC-490), como `unpay_recurring_charge`. Si el pago cambió de día después de pagarse, vuelve en su
    /// día nuevo y el viejo se salta (ORC-497 para un cargo, `UnpaidDay`). Los que cambian a la vez llevan la misma versión.
    public func unpayCharge(_ chargeId: UUID, movement: UUID?, seen: String?, origin: MovementOrigin?) async throws -> [RecurringCharge] {
        guard let index = chargeList.firstIndex(where: { $0.id == chargeId }) else { throw AppError.unknown("P0002") }
        let charge = chargeList[index]
        let user = try requirePlanningMember(of: charge.householdId)
        guard isMine(chargeId, in: charge.householdId, user: user) else { throw AppError.unknown("P0002") }
        // Repetir la llamada ya hecha devuelve lo mismo que la primera vez: también el del día nuevo, que cambió con él.
        if charge.status != .confirmed, charge.transactionId == nil, unpaid.contains(chargeId) {
            return chargeList.filter { $0.id == chargeId || ($0.seriesId == charge.seriesId && $0.isPending && $0.updatedAt == charge.updatedAt) }
                .sorted { $0.dueOn < $1.dueOn }
        }
        let stored = movement.flatMap { id in financeMovements.first { $0.id == id } }
        // Como el servidor: la versión solo se mira con movimiento, y un movimiento que ya no está también es un cambio.
        guard charge.status == .confirmed, charge.transactionId == movement, charge.movementOrigin == origin,
              movement == nil || (stored != nil && stored?.updatedAt == seen) else { throw AppError.movementChanged }
        let version = nextVersion()
        chargeList[index].status = .pending
        chargeList[index].transactionId = nil
        chargeList[index].movementOrigin = nil
        chargeList[index].amount = charge.planned
        chargeList[index].updatedAt = version
        unpaid.insert(chargeId)
        let changed = toNewDay(index, version: version, by: user)
        if let stored {
            if origin == .created {
                financeMovements.removeAll { $0.id == stored.id }
                installmentList.removeAll { $0.movementId == stored.id }
            } else {
                let rejection = ChargeRejection(householdId: charge.householdId, seriesId: charge.seriesId, dueOn: charge.dueOn,
                                                transactionId: stored.id)
                rejectionList.append((rejection, user))
            }
        }
        return changed.sorted { $0.dueOn < $1.dueOn }
    }

    /// Como `undo_recurring_charge`: `unpayCharge` con el cargo que tiene ese movimiento (el de antes, si hay dos) y su origen.
    public func undoCharge(movement: UUID, seen: String?) async throws -> [RecurringCharge] {
        guard let stored = financeMovements.first(where: { $0.id == movement }) else { return [] }
        _ = try requirePlanningMember(of: stored.householdId)
        guard let charge = chargeList.filter({ $0.transactionId == movement }).min(by: { $0.dueOn < $1.dueOn }) else {
            throw AppError.movementChanged
        }
        return try await unpayCharge(charge.id, movement: movement, seen: seen, origin: charge.movementOrigin)
    }

    /// Como `private.charge_to_new_day`: el cargo de `index`, ya por pagar, cae en un día que el pago ya no tiene: sale por pagar en
    /// su día nuevo y el viejo se salta. Devuelve los que cambian, con la versión `version`.
    func toNewDay(_ index: Int, version: String, by user: UUID) -> [RecurringCharge] {
        let charge = chargeList[index]
        guard let series = recurring.first(where: { $0.id == charge.seriesId }) else { return [charge] }
        let others = chargeList.filter { $0.seriesId == series.id && $0.id != charge.id }
        switch UnpaidDay.of(charge, series: series, others: others, today: CalendarDay()) {
        case .stays: return [charge]
        case .covered:
            chargeList[index].status = .skipped
            return [chargeList[index]]
        case .moves(let day):
            chargeList[index].status = .skipped
            var changed = [chargeList[index]]
            if let there = chargeList.firstIndex(where: { $0.seriesId == series.id && $0.dueOn == day }) {
                if chargeList[there].status == .skipped {
                    chargeList[there].status = .pending
                    chargeList[there].transactionId = nil
                    chargeList[there].amount = chargeList[there].planned
                    chargeList[there].updatedAt = version
                }
                changed.append(chargeList[there])
            } else if day <= CalendarDay() {
                let amount = series.amount(on: day)
                var opened = RecurringCharge(householdId: series.householdId, seriesId: series.id, dueOn: day,
                                             amount: series.kind == .income ? amount : -amount)
                opened.expected = opened.amount
                opened.updatedAt = version
                chargeList.append(opened)
                creators[opened.id] = creators[charge.id] ?? user
                changed.append(opened)
            }
            return changed
        }
    }

    /// Como `relink_recurring_charge`: quita el rechazo y vuelve a pagar el cargo con ese movimiento y su origen.
    public func relinkCharge(_ chargeId: UUID, movement: UUID?, origin: MovementOrigin?, amount: Money?) async throws -> [RecurringCharge] {
        guard let index = chargeList.firstIndex(where: { $0.id == chargeId }) else { throw AppError.unknown("P0002") }
        let charge = chargeList[index]
        let user = try requirePlanningMember(of: charge.householdId)
        guard isMine(chargeId, in: charge.householdId, user: user) else { throw AppError.unknown("P0002") }
        let stored = movement.flatMap { id in financeMovements.first { $0.id == id && isMine(id, in: charge.householdId, user: user) } }
        if movement != nil, stored == nil { throw AppError.unknown("P0002") }
        if origin == .created, stored?.importHash != nil { throw AppError.unknown("22023") }
        if movement == nil, amount == nil { throw AppError.unknown("22023") }
        // Ya pagado con ese mismo movimiento (otro dispositivo lo emparejó): solo se pone el origen.
        if let movement, charge.status == .confirmed, charge.transactionId == movement {
            chargeList[index].movementOrigin = origin
            return [chargeList[index]]
        }
        guard charge.transactionId == nil, charge.status != .confirmed else { throw AppError.movementChanged }
        // Pagado en un día que el pago ya no tiene, tapa los nuevos de su periodo: se saltan otra vez.
        let series = recurring.first { $0.id == charge.seriesId && !$0.isOneOff && !$0.isDay(charge.dueOn) }
        let days = series.map { $0.covered(by: [charge]) } ?? []
        let there = chargeList.indices.filter { chargeList[$0].seriesId == charge.seriesId && $0 != index && days.contains(chargeList[$0].dueOn) }
        if there.contains(where: { chargeList[$0].status == .confirmed }) { throw AppError.movementChanged }
        if let movement {
            rejectionList.removeAll { $0.by == user && $0.rejection.seriesId == charge.seriesId && $0.rejection.transactionId == movement }
        }
        chargeList[index].status = .confirmed
        chargeList[index].transactionId = movement
        chargeList[index].movementOrigin = movement == nil ? nil : origin
        chargeList[index].amount = stored?.amount ?? amount ?? charge.amount
        chargeList[index].updatedAt = nextVersion()
        unpaid.remove(chargeId)
        var changed = [chargeList[index]]
        for other in there where chargeList[other].isPending {
            chargeList[other].status = .skipped
            chargeList[other].updatedAt = nextVersion()
            changed.append(chargeList[other])
        }
        return changed
    }

    public func chargeRejections(in householdId: UUID, movement: UUID) async throws -> [ChargeRejection] {
        let user = try requirePlanningMember(of: householdId)
        return rejectionList.filter { $0.by == user && $0.rejection.householdId == householdId && $0.rejection.transactionId == movement }
            .map(\.rejection)
    }

    public func addRejections(_ rejections: [ChargeRejection]) async throws {
        for rejection in rejections {
            let user = try requirePlanningMember(of: rejection.householdId)
            // Como el RLS: solo para una serie y un movimiento propios del mismo hogar.
            guard recurring.contains(where: { $0.id == rejection.seriesId && $0.householdId == rejection.householdId }),
                  financeMovements.contains(where: { $0.id == rejection.transactionId && $0.householdId == rejection.householdId }),
                  isMine(rejection.seriesId, in: rejection.householdId, user: user) else { throw AppError.unknown("42501") }
            if !rejectionList.contains(where: { $0.rejection == rejection }) { rejectionList.append((rejection, user)) }
        }
    }

    public func deleteCharge(_ chargeId: UUID) async throws {
        guard let charge = chargeList.first(where: { $0.id == chargeId }) else { return }
        let user = try requirePlanningMember(of: charge.householdId)
        guard isMine(chargeId, in: charge.householdId, user: user) else { return }
        chargeList.removeAll { $0.id == chargeId }
    }

    // MARK: GoalService

    public func goals(in householdId: UUID) async throws -> [Goal] {
        let user = try requirePlanningMember(of: householdId)
        return goalList.filter { $0.householdId == householdId && isMine($0.id, in: householdId, user: user) }
    }

    public func createGoal(_ goal: Goal) async throws -> Goal {
        let user = try requirePlanningMember(of: goal.householdId)
        if let issue = goal.issue { throw AppError.validation(.goal(issue)) }
        try checkReferences(account: goal.accountId, category: nil, in: goal.householdId, by: user)
        // Repetir el alta solo vale con el mismo hogar, nombre, tipo y objetivo.
        if let stored = try replayed(goalList.first(where: { $0.id == goal.id }), by: user, same: {
            $0.householdId == goal.householdId && $0.name == goal.trimmedName && $0.kind == goal.kind
                && $0.target.minor == goal.target.minor
        }) { return stored }
        var saved = goal
        saved.name = goal.trimmedName
        saved.updatedAt = nextVersion()
        goalList.append(saved)
        creators[saved.id] = user
        return saved
    }

    public func updateGoal(_ goal: Goal) async throws -> Goal {
        if let issue = goal.issue { throw AppError.validation(.goal(issue)) }
        guard let index = goalList.firstIndex(where: { $0.id == goal.id }) else { throw AppError.movementChanged }
        let householdId = goalList[index].householdId
        let user = try requireCurrent(goal.id, seen: goal.updatedAt, stored: goalList[index].updatedAt, in: householdId)
        try checkReferences(account: goal.accountId, category: nil, in: householdId, by: user)
        var saved = goal
        saved.householdId = householdId
        saved.name = goal.trimmedName
        saved.updatedAt = nextVersion()
        goalList[index] = saved
        return saved
    }

    public func deleteGoal(_ goalId: UUID) async throws {
        guard let goal = goalList.first(where: { $0.id == goalId }) else { return }
        let user = try requirePlanningMember(of: goal.householdId)
        guard isMine(goalId, in: goal.householdId, user: user) else { return }
        goalList.removeAll { $0.id == goalId }
        goalContributions.removeAll { $0.goalId == goalId }
    }

    public func contributions(in householdId: UUID) async throws -> [GoalContribution] {
        let user = try requirePlanningMember(of: householdId)
        return goalContributions.filter { $0.householdId == householdId && isMine($0.id, in: householdId, user: user) }.sorted { $0.madeOn > $1.madeOn }
    }

    public func addContribution(_ contribution: GoalContribution) async throws -> GoalContribution {
        let user = try requirePlanningMember(of: contribution.householdId)
        if let issue = contribution.issue { throw AppError.validation(.contribution(issue)) }
        guard goalList.contains(where: { $0.id == contribution.goalId && $0.householdId == contribution.householdId }),
              isMine(contribution.goalId, in: contribution.householdId, user: user) else {
            throw AppError.unknown("meta de otro hogar")
        }
        // Repetir la aportación solo vale con la misma meta, importe y día.
        if let stored = try replayed(goalContributions.first(where: { $0.id == contribution.id }), by: user, same: {
            $0.goalId == contribution.goalId && $0.amount.minor == contribution.amount.minor && $0.madeOn == contribution.madeOn
        }) { return stored }
        goalContributions.append(contribution)
        creators[contribution.id] = user
        return contribution
    }

    public func deleteContribution(_ contributionId: UUID) async throws {
        guard let item = goalContributions.first(where: { $0.id == contributionId }) else { return }
        let user = try requirePlanningMember(of: item.householdId)
        guard isMine(contributionId, in: item.householdId, user: user) else { return }
        goalContributions.removeAll { $0.id == contributionId }
    }
}
