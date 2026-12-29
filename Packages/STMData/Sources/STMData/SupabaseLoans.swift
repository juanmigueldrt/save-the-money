import Foundation
import STMCore
import Supabase

/// Préstamos de quien ha entrado (docs/decisiones/prestamos.md).
extension SupabaseBackend: LoanService {
    private static let loanColumns = "id,household_id,direction,person,amount_minor,lent_on,due_on,remind,settled_on,note,updated_at"

    public func loans(in householdId: UUID) async throws -> [Loan] {
        try await allRows {
            client.from("loans")
                .select(Self.loanColumns)
                .eq("household_id", value: householdId.uuidString)
                .order("lent_on")
                .order("id")
        }
    }

    public func createLoan(_ loan: Loan) async throws -> Loan {
        if let issue = loan.issue { throw AppError.validation(.loan(issue)) }
        return try await saved(Self.createLoanCall(loan), columns: Self.loanColumns)
    }

    static func createLoanCall(_ loan: Loan) -> RpcCall {
        var params = loanParams(loan)
        params["household"] = .uuid(loan.householdId)
        return RpcCall(function: "create_loan", params: params)
    }

    public func updateLoan(_ loan: Loan) async throws -> Loan {
        if let issue = loan.issue { throw AppError.validation(.loan(issue)) }
        return try await saved(Self.updateLoanCall(loan), columns: Self.loanColumns)
    }

    static func updateLoanCall(_ loan: Loan) -> RpcCall {
        var params = loanParams(loan)
        params["seen"] = .text(loan.updatedAt)
        params["settled"] = .day(loan.settledOn)
        return RpcCall(function: "update_loan", params: params)
    }

    /// Lo que comparten `create_loan` y `update_loan`.
    private static func loanParams(_ loan: Loan) -> [String: AnyJSON] {
        ["loan": .uuid(loan.id), "loan_direction": .string(loan.direction.rawValue), "person_name": .string(loan.trimmedPerson),
         "amount": .integer(loan.amount.minor), "lent": .day(loan.lentOn), "due": .day(loan.dueOn), "remind_me": .bool(loan.remind),
         "remark": .text(loan.note)]
    }

    public func deleteLoan(_ loanId: UUID) async throws {
        try await mapped {
            try await client.from("loans").delete().eq("id", value: loanId.uuidString).execute()
        }
    }

    public func deleteLoan(_ loanId: UUID, version: String) async throws {
        try await deleteUnchanged("loans", id: loanId, version: version)
    }
}
