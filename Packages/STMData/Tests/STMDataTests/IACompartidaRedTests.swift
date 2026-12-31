import Security
import Supabase
import XCTest
import STMCore
@testable import STMData

/// Contesta en lugar de la red y apunta cada petición que sale de verdad de `URLSession`.
private final class RedFalsa: URLProtocol, @unchecked Sendable {
    struct Salida { var peticion: URLRequest; var cuerpo: Data }
    nonisolated(unsafe) static var contesta: (URLRequest) -> Result<(Int, String), URLError> = { _ in .failure(URLError(.notConnectedToInternet)) }
    nonisolated(unsafe) private static var apuntadas: [Salida] = []
    private static let cerrojo = NSLock()

    static var salidas: [Salida] { cerrojo.withLock { apuntadas } }
    static func olvida() { cerrojo.withLock { apuntadas = [] } }

    override static func canInit(with request: URLRequest) -> Bool { true }
    override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}
    override func startLoading() {
        var cuerpo = request.httpBody ?? Data()
        if let flujo = request.httpBodyStream {
            flujo.open()
            var trozo = [UInt8](repeating: 0, count: 65_536)
            while case let n = flujo.read(&trozo, maxLength: trozo.count), n > 0 { cuerpo.append(contentsOf: trozo[..<n]) }
        }
        Self.cerrojo.withLock { Self.apuntadas.append(Salida(peticion: request, cuerpo: cuerpo)) }
        switch Self.contesta(request) {
        case .success(let (estado, texto)):
            let respuesta = HTTPURLResponse(url: request.url!, statusCode: estado, httpVersion: nil, headerFields: ["Content-Type": "application/json"])!
            client?.urlProtocol(self, didReceive: respuesta, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Data(texto.utf8))
            client?.urlProtocolDidFinishLoading(self)
        case .failure(let error): client?.urlProtocol(self, didFailWithError: error)
        }
    }

    static func sesion() -> URLSession {
        let ajustes = URLSessionConfiguration.ephemeral
        ajustes.protocolClasses = [RedFalsa.self]
        return URLSession(configuration: ajustes)
    }
}

private struct SinLlavero: AuthLocalStorage {
    func store(key: String, value: Data) throws {}
    func retrieve(key: String) throws -> Data? { nil }
    func remove(key: String) throws {}
}

/// Lo que sale de verdad por la red con la IA (ORC-550), con el SDK de Supabase y `URLSession`. Datos inventados.
final class IACompartidaRedTests: XCTestCase {
    private func servidor() -> SupabaseBackend {
        SupabaseBackend(client: SupabaseClient(
            supabaseURL: URL(string: "https://servidor.example")!, supabaseKey: "anon-inventada",
            options: SupabaseClientOptions(auth: .init(storage: SinLlavero(), autoRefreshToken: false, accessToken: { "token-inventado" }),
                                           global: .init(session: RedFalsa.sesion()))))
    }

    override func setUp() { RedFalsa.olvida() }

    func testLaTandaVaALaFuncionConLaSesionYEsperaAlMenos150Segundos() async throws {
        RedFalsa.contesta = { _ in .success((200, #"{"entendida":true,"filas":[],"descartadas":0,"queda_centimos":1}"#)) }
        let cuerpo = Data(#"{"filas":[]}"#.utf8)
        let respuesta = try await servidor().sendSharedAIBatch(cuerpo)
        XCTAssertEqual(respuesta.status, 200)
        let salida = try XCTUnwrap(RedFalsa.salidas.first)
        XCTAssertEqual(salida.peticion.url?.absoluteString, "https://servidor.example/functions/v1/ia-importar")
        XCTAssertEqual(salida.peticion.httpMethod, "POST")
        XCTAssertEqual(salida.peticion.value(forHTTPHeaderField: "Authorization"), "Bearer token-inventado")
        XCTAssertEqual(salida.peticion.value(forHTTPHeaderField: "Content-Type"), "application/json")
        XCTAssertNil(salida.peticion.value(forHTTPHeaderField: "x-api-key"))
        XCTAssertGreaterThanOrEqual(salida.peticion.timeoutInterval, 150)
        XCTAssertEqual(salida.cuerpo, cuerpo)
    }

    func testNiElSDKNiURLSessionRepitenElPOST() async {
        for (fallo, esperado) in [(URLError.Code.timedOut, AppError.unknown("ia")), (.networkConnectionLost, .network), (.notConnectedToInternet, .network)] {
            RedFalsa.olvida()
            RedFalsa.contesta = { _ in .failure(URLError(fallo)) }
            do {
                _ = try await servidor().sendSharedAIBatch(Data("{}".utf8))
                XCTFail("tenía que fallar")
            } catch { XCTAssertEqual(error as? AppError, esperado) }
            XCTAssertEqual(RedFalsa.salidas.count, 1, "\(fallo)")
        }
        for estado in [429, 500, 502, 503, 504, 520] {
            RedFalsa.olvida()
            RedFalsa.contesta = { _ in .success((estado, #"{"error":{"codigo":"ia_no_disponible"}}"#)) }
            let respuesta = try? await servidor().sendSharedAIBatch(Data("{}".utf8))
            XCTAssertEqual(respuesta?.status, estado, "vuelve con su cuerpo para leer el código")
            XCTAssertEqual(RedFalsa.salidas.count, 1, "\(estado)")
        }
    }

    /// Sin JSON se decide por el estado HTTP: tiene que llegar por el camino de verdad, SDK incluido.
    func testElEstadoHTTPLlegaPorElSDKYDecideSiNoHayJSON() async {
        let filas = CSVImporter.rows(in: CSVTable(rows: [["2026-10-17", "COMERCIO INVENTADO", "-12,99"]], delimiter: ";"),
                                     mapping: CSVMapping(headerRow: nil, date: 0, description: 1, amount: .signed(2)), accountId: UUID())
        for (estado, cuerpo, esperado) in [(502, "<html><body>Bad gateway</body></html>", SharedAIFailure.unavailable), (500, "", .unavailable),
                                           (504, "Gateway Timeout", .unavailable), (404, "Not Found", .unknown),
                                           (503, #"{"error":{"codigo":"ia_desactivada"}}"#, .turnedOff)] {
            RedFalsa.olvida()
            RedFalsa.contesta = { _ in .success((estado, cuerpo)) }
            let salida = await SharedAIClient(service: servidor()).ask(request: "x", rows: filas, currency: "EUR")
            XCTAssertEqual(salida.problem, .shared(esperado), "\(estado)")
            XCTAssertEqual(RedFalsa.salidas.count, 1, "\(estado)")
        }
    }

    func testElPanelLlamaACadaFuncionConSusArgumentos() async throws {
        let persona = UUID()
        RedFalsa.contesta = { peticion in
            .success((200, peticion.url!.lastPathComponent == "ia_interruptor" ? #"{"activa":false}"#
                        : #"{"id":"\#(persona)","usuario":"lucia","nombre":"Lucía","mas":1}"#))
        }
        let servidor = servidor()
        let acceso = try await servidor.grantSharedAI(to: "lucia", limitCents: 2000)
        XCTAssertEqual(acceso, SharedAIGrant(id: persona, username: "lucia", name: "Lucía"))
        try await servidor.setSharedAILimit(persona, limitCents: 1250)
        try await servidor.revokeSharedAI(persona)
        let activa = try await servidor.setSharedAIActive(false)
        XCTAssertFalse(activa)
        let llamadas = RedFalsa.salidas.map { ($0.peticion.url!.path, (try? JSONSerialization.jsonObject(with: $0.cuerpo)) as? NSDictionary) }
        XCTAssertEqual(llamadas.map(\.0), ["ia_dar_acceso", "ia_cambiar_limite", "ia_quitar_acceso", "ia_interruptor"].map { "/rest/v1/rpc/" + $0 })
        XCTAssertEqual(llamadas.map(\.1), [["p_usuario": "lucia", "p_tope_centimos": 2000], ["p_id": persona.uuidString, "p_tope_centimos": 1250],
                                           ["p_id": persona.uuidString], ["p_activa": false]])
    }

    func testLosErroresDelPanelLleganPorSuCodigo() async {
        for (codigo, esperado) in [("no_existe", SharedAIPanelError.notFound), ("ya_tiene_acceso", .alreadyHasAccess), ("cantidad_no_valida", .invalidAmount),
                                   ("es_dueno", .isOwner), ("otro", .unknown)] {
            RedFalsa.contesta = { _ in .success((200, #"{"error":"\#(codigo)"}"#)) }
            do {
                _ = try await servidor().grantSharedAI(to: "lucia", limitCents: 2000)
                XCTFail(codigo)
            } catch { XCTAssertEqual(error as? SharedAIPanelError, esperado) }
        }
    }

    func testLaClavePropiaVaSoloEnSuCabeceraYNoSeRepiteLaLlamada() async throws {
        RedFalsa.contesta = { _ in .success((529, "{}")) }
        let respuesta = try await AnthropicTransport(session: RedFalsa.sesion()).send(key: "clave-inventada", body: Data("{}".utf8))
        XCTAssertEqual(respuesta.status, 529)
        XCTAssertEqual(RedFalsa.salidas.count, 1)
        let salida = try XCTUnwrap(RedFalsa.salidas.first)
        XCTAssertEqual(salida.peticion.url, AIRequest.url)
        XCTAssertEqual(salida.peticion.value(forHTTPHeaderField: "x-api-key"), "clave-inventada")
        XCTAssertNil(salida.peticion.value(forHTTPHeaderField: "Authorization"))
        XCTAssertEqual(salida.cuerpo, Data("{}".utf8))
    }

    func testElRegistroNoLlevaNiLasFilasNiLaClave() {
        let error = FunctionsError.httpError(code: 500, data: Data("FARMACIA INVENTADA clave-inventada".utf8))
        XCTAssertEqual(ErrorLog.line(operation: "sendSharedAIBatch(_:)", error: error), "operacion=sendSharedAIBatch(_:) tipo=FunctionsError")
        let clave = StoredAIKey(key: "clave-inventada", account: UUID(), checkedOn: CalendarDay(iso: "2026-12-31")!)
        var volcado = ""
        dump(clave, to: &volcado)
        for texto in ["\(clave)", String(reflecting: clave), volcado] { XCTAssertFalse(texto.contains("inventada"), texto) }
    }

    func testLaClaveSeGuardaSoloEnEsteDispositivoYDesbloqueado() {
        let busca = KeychainAIKeyStore.query(service: "pruebas", dataProtection: true)
        XCTAssertEqual(busca[kSecClass] as? String, kSecClassGenericPassword as String)
        XCTAssertEqual(busca[kSecAttrSynchronizable] as? Bool, false)
        XCTAssertEqual(KeychainAIKeyStore.attributes(Data())[kSecAttrAccessible] as? String,
                       kSecAttrAccessibleWhenUnlockedThisDeviceOnly as String)
    }
}
