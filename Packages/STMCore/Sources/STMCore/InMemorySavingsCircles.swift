import Foundation

/// Juntas en memoria, con las mismas reglas que las funciones del servidor.
extension InMemoryBackend: SavingsCircleService {
    public func savingsCircles(in householdId: UUID) async throws -> [SavingsCircle] {
        let user = try requireUser()
        return circleList.filter { $0.householdId == householdId && isMine($0.id, in: householdId, user: user) }
    }

    public func createSavingsCircle(_ circle: SavingsCircle) async throws -> SavingsCircle {
        let user = try requireUser()
        guard isMember(user, of: circle.householdId) else { throw AppError.unknown("no es miembro") }
        if let issue = circle.issue { throw AppError.validation(.circle(issue)) }
        var created = circle.clean
        if let stored = try replayed(circleList.first(where: { $0.id == circle.id }), by: user, same: {
            $0.householdId == created.householdId && $0.name == created.name && $0.kind == created.kind
        }) { return stored }
        // Como `create_savings_circle`: nace sin cobrar y sin archivar.
        created.payoutReceivedOn = nil
        created.archivedAt = nil
        created.updatedAt = nextVersion()
        circleList.append(created)
        creators[created.id] = user
        return created
    }

    public func updateSavingsCircle(_ circle: SavingsCircle) async throws -> SavingsCircle {
        if let issue = circle.issue { throw AppError.validation(.circle(issue)) }
        guard let index = circleList.firstIndex(where: { $0.id == circle.id }) else { throw AppError.movementChanged }
        let stored = circleList[index]
        _ = try requireCurrent(circle.id, seen: circle.updatedAt, stored: stored.updatedAt, in: stored.householdId)
        var saved = circle.clean
        saved.householdId = stored.householdId
        saved.kind = stored.kind
        saved.updatedAt = nextVersion()
        circleList[index] = saved
        return saved
    }

    public func deleteSavingsCircle(_ circleId: UUID) async throws {
        let user = try requireUser()
        guard let circle = circleList.first(where: { $0.id == circleId }), isMine(circleId, in: circle.householdId, user: user) else { return }
        circleList.removeAll { $0.id == circleId }
        circleContributionList.removeAll { $0.circleId == circleId }
    }

    public func circleContributions(in householdId: UUID) async throws -> [CircleContribution] {
        let user = try requireUser()
        return circleContributionList.filter { $0.householdId == householdId && isMine($0.id, in: householdId, user: user) }
    }

    public func createCircleContribution(_ contribution: CircleContribution) async throws -> CircleContribution {
        let user = try requireUser()
        if let issue = contribution.issue { throw AppError.validation(.circleContribution(issue)) }
        guard circleList.contains(where: { $0.id == contribution.circleId && $0.householdId == contribution.householdId }),
              isMine(contribution.circleId, in: contribution.householdId, user: user) else { throw AppError.unknown("junta de otra persona") }
        if let stored = try replayed(circleContributionList.first(where: { $0.id == contribution.id }), by: user, same: {
            $0.circleId == contribution.circleId && $0.amount.minor == contribution.amount.minor && $0.madeOn == contribution.madeOn
        }) { return stored }
        circleContributionList.append(contribution)
        creators[contribution.id] = user
        return contribution
    }

    public func deleteCircleContribution(_ contributionId: UUID) async throws {
        let user = try requireUser()
        circleContributionList.removeAll { $0.id == contributionId && isMine($0.id, in: $0.householdId, user: user) }
    }
}
