import Foundation
import STMCore
import Supabase

/// Juntas de quien ha entrado y sus aportes (docs/decisiones/juntas.md).
extension SupabaseBackend: SavingsCircleService {
    private static let circleColumns = """
        id,household_id,name,kind,cadence,starts_on,my_target_minor,people,contribution_minor,turns,my_turn,payout_received_on,note,archived_at,updated_at
        """
    private static let circleContributionColumns = "id,household_id,circle_id,amount_minor,made_on"

    public func savingsCircles(in householdId: UUID) async throws -> [SavingsCircle] {
        try await allRows {
            client.from("savings_circles")
                .select(Self.circleColumns)
                .eq("household_id", value: householdId.uuidString)
                .order("name")
                .order("id")
        }
    }

    public func createSavingsCircle(_ circle: SavingsCircle) async throws -> SavingsCircle {
        if let issue = circle.issue { throw AppError.validation(.circle(issue)) }
        return try await saved(Self.createSavingsCircleCall(circle), columns: Self.circleColumns)
    }

    static func createSavingsCircleCall(_ circle: SavingsCircle) -> RpcCall {
        var params = circleParams(circle.clean)
        params["household"] = .uuid(circle.householdId)
        params["circle_kind"] = .string(circle.kind.rawValue)
        return RpcCall(function: "create_savings_circle", params: params)
    }

    public func updateSavingsCircle(_ circle: SavingsCircle) async throws -> SavingsCircle {
        if let issue = circle.issue { throw AppError.validation(.circle(issue)) }
        return try await saved(Self.updateSavingsCircleCall(circle), columns: Self.circleColumns)
    }

    /// El tipo no va: no cambia después de crearla.
    static func updateSavingsCircleCall(_ circle: SavingsCircle) -> RpcCall {
        var params = circleParams(circle.clean)
        params["seen"] = .text(circle.updatedAt)
        params["received"] = .day(circle.payoutReceivedOn)
        params["archived"] = .timestamp(circle.archivedAt)
        return RpcCall(function: "update_savings_circle", params: params)
    }

    /// Lo que comparten `create_savings_circle` y `update_savings_circle`.
    private static func circleParams(_ circle: SavingsCircle) -> [String: AnyJSON] {
        ["circle": .uuid(circle.id), "label": .string(circle.name), "cadence_kind": .string(circle.cadence.rawValue),
         "starts": .day(circle.startsOn), "my_target": .int(circle.myTarget?.minor), "people_count": .int(circle.people),
         "contribution": .int(circle.contribution?.minor), "turn_names": circle.turns.map { .array($0.map(AnyJSON.string)) } ?? .null,
         "mine": .int(circle.myTurn), "remark": .text(circle.note)]
    }

    public func deleteSavingsCircle(_ circleId: UUID) async throws {
        try await mapped {
            try await client.from("savings_circles").delete().eq("id", value: circleId.uuidString).execute()
        }
    }

    public func circleContributions(in householdId: UUID) async throws -> [CircleContribution] {
        try await allRows {
            client.from("savings_circle_contributions")
                .select(Self.circleContributionColumns)
                .eq("household_id", value: householdId.uuidString)
                .order("made_on")
                .order("id")
        }
    }

    public func createCircleContribution(_ contribution: CircleContribution) async throws -> CircleContribution {
        if let issue = contribution.issue { throw AppError.validation(.circleContribution(issue)) }
        return try await saved(Self.createCircleContributionCall(contribution), columns: Self.circleContributionColumns)
    }

    static func createCircleContributionCall(_ contribution: CircleContribution) -> RpcCall {
        RpcCall(function: "create_savings_circle_contribution", params: [
            "contribution": .uuid(contribution.id), "household": .uuid(contribution.householdId), "circle": .uuid(contribution.circleId),
            "amount": .integer(contribution.amount.minor), "made": .day(contribution.madeOn)
        ])
    }

    public func deleteCircleContribution(_ contributionId: UUID) async throws {
        try await mapped {
            try await client.from("savings_circle_contributions").delete().eq("id", value: contributionId.uuidString).execute()
        }
    }
}
