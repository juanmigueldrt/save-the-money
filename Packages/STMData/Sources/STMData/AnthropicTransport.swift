import Foundation
import STMCore

/// `POST /v1/messages` con la clave de la persona, que va solo en su cabecera. Sin caché, sin cookies y sin registros. Cancelar la
/// tarea corta la llamada.
public struct AnthropicTransport: AITransport {
    private let session: URLSession

    public init() {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.urlCache = nil
        configuration.httpCookieStorage = nil
        self.init(session: URLSession(configuration: configuration, delegate: NoRedirects(), delegateQueue: nil))
    }

    init(session: URLSession) { self.session = session }

    public func send(key: String, body: Data) async throws -> AIHTTPReply {
        var request = URLRequest(url: AIRequest.url, timeoutInterval: 120)
        request.httpMethod = "POST"
        request.httpBody = body
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(AIRequest.version, forHTTPHeaderField: "anthropic-version")
        request.setValue(key, forHTTPHeaderField: "x-api-key")
        do {
            let (data, response) = try await session.data(for: request)
            guard let response = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
            return AIHTTPReply(status: response.statusCode, body: data, retryAfter: response.value(forHTTPHeaderField: "retry-after"))
        } catch {
            if !Task.isCancelled { ErrorLog.record(error, in: "anthropic") }
            throw error
        }
    }
}

/// La clave y las filas no se mandan a otra dirección aunque la respuesta lo pida.
private final class NoRedirects: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest) async -> URLRequest? { nil }
}
