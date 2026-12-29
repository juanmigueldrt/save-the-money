import Foundation

/// Préstamos en memoria, con las mismas reglas que las funciones del servidor.
extension InMemoryBackend: LoanService {
    public func loans(in householdId: UUID) async throws -> [Loan] {
        let user = try requireUser()
        return loanList.filter { $0.householdId == householdId && isMine($0.id, in: householdId, user: user) }
    }

    public func createLoan(_ loan: Loan) async throws -> Loan {
        let user = try requireUser()
        guard isMember(user, of: loan.householdId) else { throw AppError.unknown("no es miembro") }
        if let issue = loan.issue { throw AppError.validation(.loan(issue)) }
        if let stored = try replayed(loanList.first(where: { $0.id == loan.id }), by: user, same: {
            $0.householdId == loan.householdId && $0.direction == loan.direction && $0.person == loan.trimmedPerson
                && $0.amount.minor == loan.amount.minor && $0.lentOn == loan.lentOn
        }) { return stored }
        var created = loan
        created.person = loan.trimmedPerson
        // `create_loan` no recibe el día de devolución: un préstamo nace pendiente.
        created.settledOn = nil
        created.updatedAt = nextVersion()
        loanList.append(created)
        creators[created.id] = user
        return created
    }

    public func updateLoan(_ loan: Loan) async throws -> Loan {
        if let issue = loan.issue { throw AppError.validation(.loan(issue)) }
        guard let index = loanList.firstIndex(where: { $0.id == loan.id }) else { throw AppError.movementChanged }
        let householdId = loanList[index].householdId
        _ = try requireCurrent(loan.id, seen: loan.updatedAt, stored: loanList[index].updatedAt, in: householdId)
        var saved = loan
        saved.householdId = householdId
        saved.person = loan.trimmedPerson
        saved.updatedAt = nextVersion()
        loanList[index] = saved
        return saved
    }

    public func deleteLoan(_ loanId: UUID) async throws {
        let user = try requireUser()
        loanList.removeAll { $0.id == loanId && isMine($0.id, in: $0.householdId, user: user) }
    }

    public func deleteLoan(_ loanId: UUID, version: String) async throws {
        let user = try requireUser()
        guard let loan = loanList.first(where: { $0.id == loanId }), isMine(loanId, in: loan.householdId, user: user) else { return }
        guard loan.updatedAt == version else { throw AppError.movementChanged }
        loanList.removeAll { $0.id == loanId }
    }
}
