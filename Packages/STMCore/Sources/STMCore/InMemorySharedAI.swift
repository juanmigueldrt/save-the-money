import Foundation

/// En modo demo no hay clave compartida ni servidor: nadie tiene acceso y nada se manda (ORC-550).
extension InMemoryBackend: SharedAIService {
    public func sharedAIStatus() async throws -> SharedAIStatus { .unauthorized }
    public func sendSharedAIBatch(_ body: Data) async throws -> AIHTTPReply { throw AppError.network }
    public func renewSession() async throws {}
    public func sharedAIPanel() async throws -> SharedAIPanel { throw AppError.unknown("42501") }
    public func grantSharedAI(to username: String, limitCents: Int) async throws -> SharedAIGrant { throw AppError.unknown("42501") }
    public func setSharedAILimit(_ person: UUID, limitCents: Int) async throws { throw AppError.unknown("42501") }
    public func revokeSharedAI(_ person: UUID) async throws { throw AppError.unknown("42501") }
    public func setSharedAIActive(_ active: Bool) async throws -> Bool { throw AppError.unknown("42501") }
}

/// Para el modo demo: nunca llama a Anthropic.
public struct NoAITransport: AITransport {
    public init() {}
    public func send(key: String, body: Data) async throws -> AIHTTPReply { throw AppError.network }
}
