import Foundation

// Pedir un archivo a la IA por tandas (ORC-518 y ORC-550), con la clave de la persona o con la compartida.

/// Por qué no ha salido lo que se ha pedido. Solo tipos: ni el mensaje, ni el cuerpo, ni las filas.
public enum AIProblem: Error, Hashable, Sendable {
    case offline
    /// Con la clave de la persona.
    case own(AIFailure)
    /// Con la compartida.
    case shared(SharedAIFailure)
}

/// Lo que ha salido de pedirlo. `answer` junta las tandas que han ido bien; `unseen` son las filas que no se han mirado.
public struct AIOutcome: Hashable, Sendable {
    public var answer: AIAnswer?
    public var problem: AIProblem?
    public var unseen: [Int]
    /// La persona la ha cortado; `answer` lleva lo mirado hasta entonces.
    public var wasCancelled = false

    public init(answer: AIAnswer?, problem: AIProblem?, unseen: [Int], wasCancelled: Bool = false) {
        self.answer = answer
        self.problem = problem
        self.unseen = unseen
        self.wasCancelled = wasCancelled
    }
}

enum AIBatchReply {
    case answer(AIAnswer)
    case failure(AIProblem, stops: Bool)
    /// Mandar la misma tanda dentro de estos segundos. No se ha cobrado.
    case wait(Int)
    /// Partirla en dos. No se ha cobrado.
    case split(AIProblem)
}

public enum AIRunner {
    public typealias Progress = @Sendable (_ batch: Int, _ of: Int) async -> Void
    public typealias Sleep = @Sendable (_ seconds: Int) async throws -> Void

    /// Esperas seguidas para una misma tanda antes de darla por perdida: que un servidor que siempre dice «espera» no la deje ahí.
    static let maxWaits = 10

    /// Manda las tandas una detrás de otra. `send` solo se llama otra vez con la misma tanda si ha dicho que espere.
    static func run(_ rows: [CSVImportRow], maxRows: Int, sleep: Sleep, progress: Progress,
                    send: ([CSVImportRow]) async throws -> AIBatchReply) async -> AIOutcome {
        var batches = AIRequest.chunks(rows, maxRows: maxRows)
        var answers: [AIAnswer] = []
        var unseen: [Int] = []
        var problem: AIProblem?
        var index = 0, waits = 0

        func outcome(cancelled: Bool = false) -> AIOutcome {
            AIOutcome(answer: answers.isEmpty ? nil : AIResponse.merge(answers), problem: problem,
                      unseen: (unseen + batches[min(index, batches.count)...].flatMap { $0.map(\.line) }).sorted(), wasCancelled: cancelled)
        }

        while index < batches.count {
            await progress(index, batches.count)
            do {
                try Task.checkCancellation()
                let reply = try await send(batches[index])
                switch reply {
                case .answer(let answer):
                    answers.append(answer)
                case .wait(let seconds) where waits < maxWaits:
                    waits += 1
                    try await sleep(seconds)
                    continue
                case .wait:
                    problem = .shared(.unavailable)
                    return outcome()
                case .split(let why):
                    let batch = batches[index]
                    if batch.count > 1 {
                        batches.replaceSubrange(index...index, with: [Array(batch[..<(batch.count / 2)]), Array(batch[(batch.count / 2)...])])
                        continue
                    }
                    problem = problem ?? why
                    unseen += batch.map(\.line)
                case .failure(let why, let stops):
                    // El que impide seguir manda sobre los de tandas sueltas: es el que hay que decir y resolver.
                    problem = stops ? why : problem ?? why
                    if stops { return outcome() }
                    unseen += batches[index].map(\.line)
                }
            } catch {
                // Lo que lanza `send` es solo que se ha cortado.
                return outcome(cancelled: true)
            }
            waits = 0
            index += 1
        }
        return outcome()
    }

    public static let realSleep: Sleep = { try await Task.sleep(for: .seconds($0)) }
}

// MARK: Con la clave de la persona

/// `POST /v1/messages` con la clave de la persona en su cabecera. Lanza si no hay red. No repite nada.
public protocol AITransport: Sendable {
    func send(key: String, body: Data) async throws -> AIHTTPReply
}

/// Lo que pasa al comprobar una clave.
public enum AIKeyCheck: Hashable, Sendable {
    case good
    /// La acepta, pero la cuenta no tiene saldo, o ha llegado a su tope de gasto.
    case noCredit, spendCap
    case bad
    /// No se ha podido saber: sin red o Anthropic ocupado. No se guarda.
    case unknown(AIProblem)

    /// Anthropic la acepta: se guarda.
    public var isAccepted: Bool { self == .good || self == .noCredit || self == .spendCap }
}

/// Las llamadas a Anthropic con la clave de la persona. Como `ClienteIa` en Android.
public struct OwnAIClient: Sendable {
    let transport: any AITransport

    public init(transport: any AITransport) { self.transport = transport }

    /// Una clave que se puede mandar en una cabecera: solo ASCII visible, sin espacios.
    public static func fitsHeader(_ key: String) -> Bool {
        !key.isEmpty && key.unicodeScalars.allSatisfy { (0x21...0x7E).contains($0.value) }
    }

    /// Con la llamada más pequeña posible: una palabra, y una de respuesta. Lanza solo si se ha cortado.
    public func check(_ key: String) async throws -> AIKeyCheck {
        // Comillas tipográficas, tildes o un salto en medio: no se puede mandar y saldría «sin conexión».
        guard Self.fitsHeader(key) else { return .bad }
        let body = Data(#"{"max_tokens":1,"messages":[{"content":"Hola","role":"user"}],"model":"\#(AIRequest.model)"}"#.utf8)
        guard let reply = try await send(key, body) else { return .unknown(.offline) }
        if (200..<300).contains(reply.status) { return .good }
        switch AIResponse.failure(status: reply.status, body: reply.text, retryAfter: reply.retryAfter) {
        case .invalidKey: return .bad
        case .noCredit: return .noCredit
        case .spendCap: return .spendCap
        // Otro 4xx llega ya autenticado: la clave vale.
        case .rejected: return .good
        case let other: return .unknown(.own(other))
        }
    }

    public func ask(key: String, request: String, rows: [CSVImportRow], currency: String, maxRows: Int = AIRequest.maxRows,
                    progress: @escaping AIRunner.Progress = { _, _ in }) async -> AIOutcome {
        guard Self.fitsHeader(key) else {
            return AIOutcome(answer: nil, problem: .own(.invalidKey), unseen: rows.filter { $0.draft != nil }.map(\.line))
        }
        return await AIRunner.run(rows, maxRows: maxRows, sleep: AIRunner.realSleep, progress: progress) { batch in
            guard let reply = try await send(key, AIRequest.body(request: request, rows: batch, currency: currency)) else {
                return .failure(.offline, stops: true)
            }
            guard (200..<300).contains(reply.status) else {
                let failure = AIResponse.failure(status: reply.status, body: reply.text, retryAfter: reply.retryAfter)
                // Tras un 429 las siguientes solo traerían más 429. Con un 5xx suelto se sigue.
                let stops = reply.status == 429 || [.invalidKey, .noCredit, .spendCap].contains(failure)
                return .failure(.own(failure), stops: stops)
            }
            switch AIResponse.text(reply.text).flatMap({ AIResponse.answer($0, sent: batch.amounts) }) {
            case .success(let answer): return .answer(answer)
            case .failure(let failure): return .failure(.own(failure), stops: false)
            }
        }
    }

    /// Nulo sin red. Lanza solo si se ha cortado.
    private func send(_ key: String, _ body: Data) async throws -> AIHTTPReply? {
        do {
            return try await transport.send(key: key, body: body)
        } catch {
            try Task.checkCancellation()
            if error is CancellationError { throw error }
            return nil
        }
    }
}

// MARK: Con la compartida

/// Las tandas por la función del servidor. Una tanda solo se manda otra vez si el servidor ha dicho que no la ha mirado: con la
/// sesión caducada (una vez, tras renovarla) o por ir demasiado seguidas. Tras un corte no se repite: pudo cobrarse.
public struct SharedAIClient: Sendable {
    let service: any SharedAIService
    let sleep: AIRunner.Sleep

    public init(service: any SharedAIService, sleep: @escaping AIRunner.Sleep = AIRunner.realSleep) {
        self.service = service
        self.sleep = sleep
    }

    public func ask(request: String, rows: [CSVImportRow], currency: String, maxRows: Int = AIRequest.maxRows,
                    progress: @escaping AIRunner.Progress = { _, _ in }) async -> AIOutcome {
        await AIRunner.run(rows, maxRows: maxRows, sleep: sleep, progress: progress) { batch in
            let body = SharedAIRequest.body(request: request, rows: batch, currency: currency)
            var result = try await send(body, batch)
            if result == .failure(.shared(.noSession)) {
                try Task.checkCancellation()
                do {
                    try await service.renewSession()
                } catch {
                    try Task.checkCancellation()
                    return .failure(Self.problem(error), stops: true)
                }
                try Task.checkCancellation()
                result = try await send(body, batch)
            }
            switch result {
            case .success(let answer): return .answer(answer)
            case .failure(.shared(.tooMany(let seconds))): return .wait(seconds)
            case .failure(.shared(.tooBig)): return .split(.shared(.tooBig))
            case .failure(.shared(let failure)): return .failure(.shared(failure), stops: failure.stops)
            case .failure(let problem): return .failure(problem, stops: true)
            }
        }
    }

    private func send(_ body: Data, _ batch: [CSVImportRow]) async throws -> Result<AIAnswer, AIProblem> {
        do {
            let reply = try await service.sendSharedAIBatch(body)
            return SharedAIFailure.read(reply, sent: batch.amounts).mapError(AIProblem.shared)
        } catch {
            try Task.checkCancellation()
            if error is CancellationError { throw error }
            return .failure(Self.problem(error))
        }
    }

    private static func problem(_ error: any Error) -> AIProblem {
        switch error as? AppError {
        case .network: .offline
        case .notSignedIn: .shared(.noSession)
        default: .shared(.unavailable)
        }
    }
}

private extension [CSVImportRow] {
    /// Número de fila → importe.
    var amounts: [Int: Int] {
        Dictionary(compactMap { row in row.draft.map { (row.line, $0.amount.minor) } }, uniquingKeysWith: { first, _ in first })
    }
}
