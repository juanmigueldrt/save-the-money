import Foundation
import STMCore
import Supabase

/// La IA con la clave del dueño (ORC-550): la función `ia-importar` y las del acceso. Contrato: docs/ia-en-el-servidor.md.
extension SupabaseBackend: SharedAIService {
    /// Lo que se espera a una tanda. La función puede tardar hasta 150 s: cortar antes sería pagar sin ver la respuesta.
    static let batchTimeout: TimeInterval = 160

    public func sharedAIStatus() async throws -> SharedAIStatus {
        _ = try await userId()
        return try await mapped { try await client.rpc("ia_estado").execute().value }
    }

    /// Una sola llamada: ni `FunctionsClient` ni `URLSession` repiten un POST. Los fallos con cuerpo vuelven como respuesta, porque
    /// quien decide es su `codigo`.
    public func sendSharedAIBatch(_ body: Data) async throws -> AIHTTPReply {
        let options = FunctionInvokeOptions(headers: ["Content-Type": "application/json"], body: body, timeoutInterval: Self.batchTimeout)
        do {
            return try await client.functions.invoke("ia-importar", options: options) { AIHTTPReply(status: $1.statusCode, body: $0) }
        } catch FunctionsError.httpError(let code, let data) {
            return AIHTTPReply(status: code, body: data)
        } catch {
            try Task.checkCancellation()
            ErrorLog.record(error, in: #function)
            // Sin respuesta a tiempo hay red: es la IA la que no contesta.
            guard let error = error as? URLError, error.code != .timedOut else { throw AppError.unknown("ia") }
            throw AppError.network
        }
    }

    public func renewSession() async throws {
        do {
            _ = try await client.auth.refreshSession()
        } catch {
            try Task.checkCancellation()
            guard client.auth.currentSession != nil else { throw AppError.notSignedIn }
            ErrorLog.record(error, in: #function)
            throw error is URLError ? AppError.network : AppError.unknown("auth")
        }
    }

    public func sharedAIPanel() async throws -> SharedAIPanel {
        try await mapped { try await client.rpc("ia_panel").execute().value }
    }

    public func grantSharedAI(to username: String, limitCents: Int) async throws -> SharedAIGrant {
        let answer = try await panelCall("ia_dar_acceso", ["p_usuario": .string(username), "p_tope_centimos": .integer(limitCents)])
        guard let id = answer.id else { throw AppError.unknown("ia_dar_acceso") }
        return SharedAIGrant(id: id, username: answer.usuario ?? username, name: answer.nombre)
    }

    public func setSharedAILimit(_ person: UUID, limitCents: Int) async throws {
        _ = try await panelCall("ia_cambiar_limite", ["p_id": .string(person.uuidString), "p_tope_centimos": .integer(limitCents)])
    }

    public func revokeSharedAI(_ person: UUID) async throws {
        _ = try await panelCall("ia_quitar_acceso", ["p_id": .string(person.uuidString)])
    }

    public func setSharedAIActive(_ active: Bool) async throws -> Bool {
        guard let now = try await panelCall("ia_interruptor", ["p_activa": .bool(active)]).activa else { throw AppError.unknown("ia_interruptor") }
        return now
    }

    private struct PanelAnswer: Decodable, Sendable {
        var error: String?, id: UUID?, usuario: String?, nombre: String?, activa: Bool?
    }

    private func panelCall(_ function: String, _ params: [String: AnyJSON]) async throws -> PanelAnswer {
        let answer: PanelAnswer = try await mapped(function) { try await client.rpc(function, params: params).execute().value }
        if let code = answer.error { throw SharedAIPanelError(rawValue: code) ?? .unknown }
        return answer
    }
}
