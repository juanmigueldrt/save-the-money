import XCTest
@testable import STMCore

/// La función `ia-importar` de mentira: contesta lo que se le diga, por orden, y apunta lo que recibe.
private actor ServidorIA: SharedAIService {
    enum Turno { case ok([Int]), error(String, String = "", http: Int = 400), http(Int, String), lanza(any Error) }

    private var turnos: [Turno]
    private(set) var cuerpos: [Data] = []
    private(set) var renovaciones = 0
    var falloAlRenovar: AppError?
    /// La persona para mientras esta llamada, o la renovación, está en vuelo; aun así contesta.
    private let paraEn: Int?, paraAlRenovar: Bool

    init(_ turnos: [Turno], falloAlRenovar: AppError? = nil, paraEn: Int? = nil, paraAlRenovar: Bool = false) {
        self.turnos = turnos
        self.paraEn = paraEn
        self.paraAlRenovar = paraAlRenovar
        self.falloAlRenovar = falloAlRenovar
    }

    /// Las filas de cada llamada, en orden.
    var tandas: [[Int]] {
        cuerpos.map { cuerpo in
            let raiz = try? JSONSerialization.jsonObject(with: cuerpo) as? [String: Any]
            return (raiz?["filas"] as? [[String: Any]])?.compactMap { $0["fila"] as? Int } ?? []
        }
    }

    func sendSharedAIBatch(_ body: Data) async throws -> AIHTTPReply {
        cuerpos.append(body)
        if cuerpos.count == paraEn { withUnsafeCurrentTask { $0?.cancel() } }
        switch turnos.isEmpty ? .ok([]) : turnos.removeFirst() {
        case .ok(let filas):
            let lista = filas.map { #"{"fila":\#($0),"tipo":"suscripcion","seguridad":"alta"}"# }.joined(separator: ",")
            return AIHTTPReply(status: 200, body: Data(#"{"entendida":true,"filas":[\#(lista)],"descartadas":0,"queda_centimos":1120}"#.utf8))
        case .error(let codigo, let datos, let http):
            return AIHTTPReply(status: http, body: Data(#"{"error":{"codigo":"\#(codigo)"\#(datos)}}"#.utf8))
        case .http(let estado, let cuerpo): return AIHTTPReply(status: estado, body: Data(cuerpo.utf8))
        case .lanza(let error): throw error
        }
    }

    func renewSession() async throws {
        renovaciones += 1
        if paraAlRenovar { withUnsafeCurrentTask { $0?.cancel() } }
        if let falloAlRenovar { throw falloAlRenovar }
    }

    func sharedAIStatus() async throws -> SharedAIStatus { .unauthorized }
    func sharedAIPanel() async throws -> SharedAIPanel { throw AppError.network }
    func grantSharedAI(to username: String, limitCents: Int) async throws -> SharedAIGrant { throw AppError.network }
    func setSharedAILimit(_ person: UUID, limitCents: Int) async throws {}
    func revokeSharedAI(_ person: UUID) async throws {}
    func setSharedAIActive(_ active: Bool) async throws -> Bool { active }
}

private actor Esperas {
    private(set) var segundos: [Int] = []
    func apunta(_ s: Int) { segundos.append(s) }
}

/// La IA con la clave compartida (ORC-550), contra docs/ia-en-el-servidor.md. Datos inventados.
final class IACompartidaTests: XCTestCase {
    private func filas(_ n: Int) -> [CSVImportRow] {
        (1...n).map { fila($0, "COMERCIO INVENTADO") }
    }

    private func fila(_ linea: Int, _ concepto: String, _ importe: Int = -1299) -> CSVImportRow {
        CSVImportRow(line: linea, draft: MovementDraft(accountId: UUID(), bookedOn: CalendarDay(iso: "2026-10-17")!,
                                                       amount: Money(minor: importe), description: concepto), issue: nil)
    }

    private func pide(_ servidor: ServidorIA, _ filas: [CSVImportRow], de tanda: Int = 2, esperas: Esperas = Esperas()) async -> AIOutcome {
        await SharedAIClient(service: servidor, sleep: { await esperas.apunta($0) })
            .ask(request: "Marca mis suscripciones", rows: filas, currency: "EUR", maxRows: tanda)
    }

    // MARK: Tras «Parar» no se manda nada más

    /// Lo pide en su propia tarea, que es la que se corta.
    private func trasParar(_ servidor: ServidorIA, sleep: @escaping AIRunner.Sleep = { _ in }) async -> (salida: AIOutcome, tandas: [[Int]]) {
        let filas = filas(6)
        let salida = await Task {
            await SharedAIClient(service: servidor, sleep: sleep).ask(request: "Marca mis suscripciones", rows: filas, currency: "EUR", maxRows: 4)
        }.value
        return (salida, await servidor.tandas)
    }

    func testTrasPararNoSaleLaSegundaMitadDeUnaTandaPartida() async {
        for (llamada, esperadas) in [(1, [[1, 2, 3, 4]]), (2, [[1, 2, 3, 4], [1, 2]])] {
            let (salida, tandas) = await trasParar(ServidorIA([.error("demasiado_grande", http: 413), .ok([1])], paraEn: llamada))
            XCTAssertEqual(tandas, esperadas)
            XCTAssertTrue(salida.wasCancelled)
            XCTAssertEqual(salida.answer?.picks.map(\.line), llamada == 2 ? [1] : nil)
        }
    }

    func testTrasPararNoSeRepiteLaTandaAlRenovarLaSesion() async {
        let mientrasRenueva = ServidorIA([.error("sin_sesion", http: 401)], paraAlRenovar: true)
        var (salida, tandas) = await trasParar(mientrasRenueva)
        XCTAssertEqual(tandas, [[1, 2, 3, 4]])
        XCTAssertTrue(salida.wasCancelled)
        let antes = ServidorIA([.error("sin_sesion", http: 401)], paraEn: 1)
        (salida, tandas) = await trasParar(antes)
        XCTAssertEqual(tandas, [[1, 2, 3, 4]])
        XCTAssertTrue(salida.wasCancelled)
        let renovaciones = await antes.renovaciones
        XCTAssertEqual(renovaciones, 0, "parada antes, ni se renueva")
    }

    func testTrasPararNoSeRepiteLaTandaAlAcabarLaEspera() async {
        // La espera acaba sin enterarse de que se ha parado.
        let (salida, tandas) = await trasParar(ServidorIA([.error("demasiadas_seguidas", #","reintentar_en":37"#, http: 429)])) { _ in
            withUnsafeCurrentTask { $0?.cancel() }
        }
        XCTAssertEqual(tandas, [[1, 2, 3, 4]])
        XCTAssertTrue(salida.wasCancelled)
    }

    // MARK: Lo que se manda

    func testElCuerpoLlevaSoloLasClavesDelContratoConLosNumerosTapados() throws {
        let cuerpo = SharedAIRequest.body(request: "  Busca la 4111 1111 1111 1111  ", rows: [fila(3, "PAGO 4111 1111 1111 1111 \"X\""), CSVImportRow(line: 4, draft: nil, issue: .invalidAmount)], currency: "EUR")
        let raiz = try XCTUnwrap(JSONSerialization.jsonObject(with: cuerpo) as? [String: Any])
        XCTAssertEqual(Set(raiz.keys), ["peticion", "moneda", "filas"])
        XCTAssertEqual(raiz["peticion"] as? String, "Busca la [tarjeta]")
        let filas = try XCTUnwrap(raiz["filas"] as? [[String: Any]])
        XCTAssertEqual(filas.count, 1)
        XCTAssertEqual(Set(filas[0].keys), ["fila", "fecha", "concepto", "importe"])
        XCTAssertEqual(filas[0]["concepto"] as? String, "PAGO [tarjeta] \"X\"")
        XCTAssertEqual(filas[0]["fecha"] as? String, "2026-10-17")
        XCTAssertTrue(try XCTUnwrap(String(bytes: cuerpo, encoding: .utf8)).contains(#""importe":-1299"#), "céntimos enteros")
    }

    func testUnConceptoOUnaPeticionLarguisimosSeCortanALoQueAdmiteElServidor() throws {
        let cuerpo = SharedAIRequest.body(request: String(repeating: "á", count: 3000), rows: [fila(1, String(repeating: "ñ", count: 900))], currency: "EUR")
        let raiz = try XCTUnwrap(JSONSerialization.jsonObject(with: cuerpo) as? [String: Any])
        XCTAssertEqual((raiz["peticion"] as? String)?.unicodeScalars.count, 500)
        XCTAssertEqual(((raiz["filas"] as? [[String: Any]])?[0]["concepto"] as? String)?.unicodeScalars.count, 300)
    }

    // MARK: Errores

    func testCadaCodigoDelContratoSeReconoceSeaCualSeaElEstadoHTTP() async {
        let limite = #","tope_centimos":2000,"queda_centimos":3,"coste_maximo_centimos":9,"mes":"2026-12","renueva":"2027-01-01T00:00:00Z""#
        let mes = SharedAIPeriod(month: "2026-12", renews: "2027-01-01T00:00:00Z")
        let casos = [
            ("sin_autorizar", "", SharedAIFailure.notAuthorized), ("ia_desactivada", "", .turnedOff),
            ("limite_persona", limite, .personLimit(limitCents: 2000, leftCents: 3, period: mes)), ("limite_total", limite, .totalLimit(period: mes)),
            ("demasiado_grande", "", .tooBig), ("peticion_no_valida", "", .invalidRequest), ("ia_no_disponible", "", .unavailable),
            ("ia_rechaza", "", .refused), ("respuesta_ilegible", "", .unreadable), ("uno_nuevo", "", .unknown)
        ]
        for (codigo, datos, esperado) in casos {
            for http in [200, 401, 500] {
                let salida = await pide(ServidorIA([.error(codigo, datos, http: http)]), filas(1))
                XCTAssertEqual(salida.problem, .shared(esperado), "\(codigo) \(http)")
                XCTAssertNil(salida.answer)
                XCTAssertEqual(salida.unseen, [1])
            }
        }
    }

    func testUnaRespuestaIncomprensibleNoRompeNada() async {
        for (estado, cuerpo, esperado) in [(200, "<html>", SharedAIFailure.unreadable), (200, "", .unreadable), (200, #"{"entendida":1,"filas":3}"#, .unreadable),
                                           (401, #"{"msg":"Invalid JWT"}"#, .unknown), (404, "", .unknown),
                                           (400, #"{"error":"texto"}"#, .unknown), (400, #"{"error":{"codigo":7}}"#, .unknown), (400, #"{"error":null}"#, .unknown)] {
            let salida = await pide(ServidorIA([.http(estado, cuerpo)]), filas(1))
            XCTAssertEqual(salida.problem, .shared(esperado), "\(estado) \(cuerpo)")
        }
    }

    /// Regla G: una página de error de algo que va por delante de la función, o un cuerpo vacío.
    func testUn5xxSinJSONEsQueLaIANoRespondeYPara() async {
        for (estado, cuerpo) in [(500, ""), (502, "<html><body>Bad gateway</body></html>"), (503, "Service Unavailable"), (504, "")] {
            let servidor = ServidorIA([.http(estado, cuerpo), .ok([3])])
            let salida = await pide(servidor, filas(4))
            XCTAssertEqual(salida.problem, .shared(.unavailable), "\(estado)")
            XCTAssertEqual(salida.unseen, [1, 2, 3, 4], "\(estado)")
        }
    }

    // MARK: A mitad de un archivo

    func testLosErroresQueParanDejanLoMiradoYNoLanzanMasTandas() async {
        for codigo in ["sin_autorizar", "ia_desactivada", "limite_persona", "limite_total", "ia_no_disponible", "peticion_no_valida", "uno_nuevo"] {
            let servidor = ServidorIA([.ok([1]), .error(codigo)])
            let salida = await pide(servidor, filas(6))
            XCTAssertEqual(salida.answer?.picks.map(\.line), [1], codigo)
            XCTAssertEqual(salida.unseen, [3, 4, 5, 6], codigo)
            let tandas = await servidor.tandas
            XCTAssertEqual(tandas, [[1, 2], [3, 4]], codigo)
        }
    }

    func testSiLaIARechazaONoSeLeeSeSigueConLasDemas() async {
        for codigo in ["ia_rechaza", "respuesta_ilegible"] {
            let salida = await pide(ServidorIA([.ok([1]), .error(codigo), .ok([5])]), filas(6))
            XCTAssertEqual(salida.answer?.picks.map(\.line), [1, 5], codigo)
            XCTAssertEqual(salida.unseen, [3, 4], codigo)
        }
    }

    /// Con una tanda suelta que falla y luego uno que impide seguir, se dice el que impide seguir.
    func testElFalloQueParaMandaSobreElDeUnaTandaSuelta() async {
        for (codigo, fallo) in [("sin_autorizar", SharedAIFailure.notAuthorized), ("ia_desactivada", .turnedOff), ("ia_no_disponible", .unavailable)] {
            let salida = await pide(ServidorIA([.error("ia_rechaza"), .ok([3]), .error(codigo)]), filas(6))
            XCTAssertEqual(salida.problem, .shared(fallo), codigo)
            XCTAssertEqual(salida.unseen, [1, 2, 5, 6], codigo)
        }
        let sueltos = await pide(ServidorIA([.error("ia_rechaza"), .error("respuesta_ilegible")]), filas(4))
        XCTAssertEqual(sueltos.problem, .shared(.refused), "si ninguno para, el primero")
    }

    func testUnaTandaDemasiadoGrandeSeParteEnDos() async {
        let servidor = ServidorIA([.error("demasiado_grande", http: 413), .ok([1]), .ok([3])])
        let salida = await pide(servidor, filas(4), de: 4)
        let tandas = await servidor.tandas
        XCTAssertEqual(tandas, [[1, 2, 3, 4], [1, 2], [3, 4]])
        XCTAssertEqual(salida, AIOutcome(answer: salida.answer, problem: nil, unseen: []))
        XCTAssertEqual(salida.answer?.picks.map(\.line), [1, 3])
    }

    func testDemasiadasSeguidasEsperaLoQueDiceElServidorYRepiteLaMismaTanda() async {
        let turnos: [ServidorIA.Turno] = (0..<10).map { .ok([$0 * 2 + 1]) } + [.error("demasiadas_seguidas", #","reintentar_en":37"#, http: 429), .ok([21])]
        let servidor = ServidorIA(turnos), esperas = Esperas()
        let salida = await pide(servidor, filas(24), esperas: esperas)
        let segundos = await esperas.segundos, tandas = await servidor.tandas
        XCTAssertEqual(segundos, [37])
        XCTAssertEqual(tandas.count, 13)
        XCTAssertEqual(tandas[10], tandas[11])
        XCTAssertNil(salida.problem)
        XCTAssertEqual(salida.unseen, [])
        XCTAssertEqual(salida.answer?.picks.count, 11)
    }

    func testCancelarDuranteLaEsperaDejaLoMirado() async {
        let servidor = ServidorIA([.ok([1]), .error("demasiadas_seguidas", #","reintentar_en":600"#)])
        let filas = filas(6)
        let (espera, avisa) = AsyncStream.makeStream(of: Void.self)
        let tarea = Task {
            await SharedAIClient(service: servidor, sleep: { segundos in
                avisa.yield()
                try await Task.sleep(for: .seconds(segundos))
            }).ask(request: "x", rows: filas, currency: "EUR", maxRows: 2)
        }
        for await _ in espera { break }
        tarea.cancel()
        let salida = await tarea.value
        XCTAssertTrue(salida.wasCancelled)
        XCTAssertEqual(salida.answer?.picks.map(\.line), [1])
        XCTAssertEqual(salida.unseen, [3, 4, 5, 6])
    }

    // MARK: No pagar dos veces

    func testAlRenovarLaSesionSoloSeRepiteLaTandaRechazada() async {
        let servidor = ServidorIA([.ok([1]), .error("sin_sesion", http: 401), .ok([3]), .ok([5])])
        let salida = await pide(servidor, filas(6))
        let tandas = await servidor.tandas, renovaciones = await servidor.renovaciones
        XCTAssertEqual(tandas, [[1, 2], [3, 4], [3, 4], [5, 6]])
        XCTAssertEqual(renovaciones, 1)
        XCTAssertNil(salida.problem)
    }

    func testSiTrasRenovarSigueSinSesionPara() async {
        let servidor = ServidorIA([.error("sin_sesion"), .error("sin_sesion"), .ok([1])])
        let salida = await pide(servidor, filas(4))
        let tandas = await servidor.tandas
        XCTAssertEqual(tandas.count, 2)
        XCTAssertEqual(salida.problem, .shared(.noSession))

        let caducada = ServidorIA([.error("sin_sesion")], falloAlRenovar: .notSignedIn)
        let otra = await pide(caducada, filas(4)), llamadas = await caducada.tandas
        XCTAssertEqual(llamadas.count, 1)
        XCTAssertEqual(otra.problem, .shared(.noSession))
    }

    func testTrasUnCorteNoSeRepiteLaTanda() async {
        for (error, esperado) in [(AppError.network as any Error, AIProblem.offline), (AppError.unknown("tiempo"), .shared(.unavailable)),
                                  (URLError(.badServerResponse), .shared(.unavailable))] {
            let servidor = ServidorIA([.ok([1]), .lanza(error), .ok([3])])
            let salida = await pide(servidor, filas(6))
            let tandas = await servidor.tandas
            XCTAssertEqual(tandas, [[1, 2], [3, 4]])
            XCTAssertEqual(salida.problem, esperado)
            XCTAssertEqual(salida.unseen, [3, 4, 5, 6])
        }
    }

    // MARK: El vector que comparte con Android

    private static func vector(_ parte: String) throws -> [[String: Any]] {
        var raiz = URL(fileURLWithPath: #filePath)
        for _ in 0..<5 { raiz.deleteLastPathComponent() }
        let datos = try Data(contentsOf: raiz.appendingPathComponent("testdata/vectors/ia_compartida.json"))
        let todo = try XCTUnwrap(JSONSerialization.jsonObject(with: datos) as? [String: Any])
        return try XCTUnwrap(todo[parte] as? [[String: Any]])
    }

    func testVectorPorDondeVaLoQueSePide() throws {
        let vias: [String: AIRoute] = ["propia": .own, "compartida": .shared, "poner_clave": .needsKey, "retirada": .withdrawn, "no_se_sabe": .unknown]
        for caso in try Self.vector("via") {
            let estado = (caso["estado"] as? String).map { SharedAIStatus(isAuthorized: $0 == "con_acceso", isActive: true) }
            let via = AIRoute(status: estado, hasOwnKey: try XCTUnwrap(caso["propia"] as? Bool), choseShared: (caso["eleccion"] as? String).map { $0 == "compartida" })
            XCTAssertEqual(via, vias[try XCTUnwrap(caso["via"] as? String)], "\(caso["caso"] ?? "")")
        }
    }

    /// Lo que hace el cliente con cada error en la primera de dos tandas: qué manda después, qué espera y si renueva la sesión.
    func testVectorQueSeHaceConCadaError() async throws {
        let codigos: [String: SharedAIFailure] = ["sin_sesion": .noSession, "sin_autorizar": .notAuthorized, "ia_desactivada": .turnedOff,
                                                  "demasiado_grande": .tooBig, "peticion_no_valida": .invalidRequest, "ia_no_disponible": .unavailable,
                                                  "ia_rechaza": .refused, "respuesta_ilegible": .unreadable, "desconocido": .unknown]
        let tandas: [String: [[Int]]] = ["para": [[1, 2]], "sigue": [[1, 2], [3, 4]], "espera": [[1, 2], [1, 2], [3, 4]],
                                         "renueva": [[1, 2], [1, 2], [3, 4]], "parte": [[1, 2], [1], [2], [3, 4]]]
        for caso in try Self.vector("errores") {
            let nombre = try XCTUnwrap(caso["caso"] as? String)
            let http = try XCTUnwrap(caso["http"] as? Int), cuerpo = try XCTUnwrap(caso["cuerpo"] as? String)
            let codigo = try XCTUnwrap(caso["codigo"] as? String), accion = try XCTUnwrap(caso["accion"] as? String)
            let periodo = SharedAIPeriod(month: "2026-12", renews: caso["renueva"] as? String)
            let esperado = switch codigo {
            case "limite_persona": SharedAIFailure.personLimit(limitCents: caso["tope_centimos"] as? Int, leftCents: try XCTUnwrap(caso["queda_centimos"] as? Int), period: periodo)
            case "limite_total": SharedAIFailure.totalLimit(period: periodo)
            case "demasiadas_seguidas": SharedAIFailure.tooMany(retryIn: try XCTUnwrap(caso["reintentar_en"] as? Int))
            default: try XCTUnwrap(codigos[codigo], nombre)
            }
            XCTAssertEqual(SharedAIFailure.read(AIHTTPReply(status: http, body: Data(cuerpo.utf8)), sent: [:]), .failure(esperado), nombre)

            let servidor = ServidorIA([.http(http, cuerpo)]), esperas = Esperas()
            _ = await pide(servidor, filas(4), esperas: esperas)
            let mandadas = await servidor.tandas, renovaciones = await servidor.renovaciones, segundos = await esperas.segundos
            XCTAssertEqual(mandadas, tandas[accion], nombre)
            XCTAssertEqual(renovaciones, accion == "renueva" ? 1 : 0, nombre)
            XCTAssertEqual(segundos, accion == "espera" ? [caso["reintentar_en"] as? Int ?? 0] : [], nombre)
        }
    }

    func testVectorComoSeLeenElEstadoYElPanel() throws {
        for caso in try Self.vector("estado") {
            let nombre = "\(caso["caso"] ?? "")", json = Data(try XCTUnwrap(caso["respuesta"] as? String).utf8)
            let estado = try? JSONDecoder().decode(SharedAIStatus.self, from: json)
            guard let lee = caso["lee"] as? String else { XCTAssertNil(estado, nombre); continue }
            guard lee == "con_acceso" else { XCTAssertEqual(estado, .unauthorized, nombre); continue }
            // `limita_todos` no se lee: ninguna pantalla lo usa.
            XCTAssertEqual(estado, SharedAIStatus(isAuthorized: true, isActive: try XCTUnwrap(caso["activa"] as? Bool), isOwner: try XCTUnwrap(caso["es_dueno"] as? Bool),
                                                  limitCents: caso["tope_centimos"] as? Int, spentCents: try XCTUnwrap(caso["gastado_centimos"] as? Int),
                                                  leftCents: try XCTUnwrap(caso["queda_centimos"] as? Int),
                                                  period: SharedAIPeriod(month: "2026-12", renews: "2027-01-01T00:00:00Z")), nombre)
        }
        for caso in try Self.vector("panel") {
            let nombre = "\(caso["caso"] ?? "")", json = Data(try XCTUnwrap(caso["respuesta"] as? String).utf8)
            let panel = try? JSONDecoder().decode(SharedAIPanel.self, from: json)
            guard caso["lee"] as? Bool == true else { XCTAssertNil(panel, nombre); continue }
            let personas = try XCTUnwrap(caso["personas"] as? [[String: Any]])
            XCTAssertEqual(panel?.people.map(\.username), personas.map { $0["usuario"] as? String }, nombre)
            XCTAssertEqual(panel?.people.map(\.name), personas.map { $0["nombre"] as? String }, nombre)
        }
    }

    func testVectorElLimiteQueSeEscribeYElDiaDeRenovacion() throws {
        for caso in try Self.vector("limite") {
            let escrito = try XCTUnwrap(caso["escrito"] as? String)
            XCTAssertEqual(SharedAILimit.cents(escrito), caso["centimos"] as? Int, "«\(escrito)»")
        }
        for caso in try Self.vector("renueva") {
            let zona = try XCTUnwrap(TimeZone(identifier: try XCTUnwrap(caso["zona"] as? String)))
            XCTAssertEqual(SharedAIPeriod(month: nil, renews: caso["renueva"] as? String).renewalDay(in: zona)?.iso, caso["dia_local"] as? String, "\(caso["caso"] ?? "")")
        }
    }

    // MARK: Lo que se lee del servidor

    private func lee<T: Decodable>(_ json: String, _ tipo: T.Type = T.self) throws -> T { try JSONDecoder().decode(T.self, from: Data(json.utf8)) }

    func testSinAccesoNoEsLoMismoQueNoPoderLeerlo() throws {
        XCTAssertEqual(try lee(#"{"autorizada":false}"#, SharedAIStatus.self), .unauthorized)
        XCTAssertThrowsError(try lee("{}", SharedAIStatus.self))
        XCTAssertThrowsError(try lee(#"{"autorizada":true}"#, SharedAIStatus.self))
    }

    func testElEstadoSeLeeEnCentimosEnterosYLosCamposDeMasNoEstorban() throws {
        let estado: SharedAIStatus = try lee(#"""
        {"autorizada":true,"activa":true,"es_dueno":false,"tope_centimos":2000,"gastado_centimos":880,"queda_centimos":1120,
         "limita":"persona","mes":"2026-12","renueva":"2027-01-01T00:00:00Z","nuevo":{"x":1}}
        """#)
        XCTAssertEqual(estado, SharedAIStatus(isAuthorized: true, isActive: true, limitCents: 2000, spentCents: 880, leftCents: 1120,
                                              period: SharedAIPeriod(month: 12, renews: Date(timeIntervalSince1970: 1_798_761_600))))
        XCTAssertThrowsError(try lee(#"{"autorizada":true,"activa":true,"gastado_centimos":8.5,"queda_centimos":1}"#, SharedAIStatus.self))
    }

    func testElMesYLaRenovacionSalenDelServidor() throws {
        let periodo = SharedAIPeriod(month: "2026-12", renews: "2027-01-01T00:00:00Z")
        XCTAssertEqual(periodo.month, 12)
        XCTAssertEqual(periodo.nextMonth, 1)
        XCTAssertEqual(periodo.renewalDay(in: TimeZone(identifier: "Europe/Madrid")!), CalendarDay(iso: "2027-01-01"))
        XCTAssertEqual(periodo.renewalDay(in: TimeZone(identifier: "Asia/Tokyo")!), CalendarDay(iso: "2027-01-01"))
        // El contrato lo pide así: el mismo instante, en la hora local, sin corregirlo.
        XCTAssertEqual(periodo.renewalDay(in: TimeZone(identifier: "America/Lima")!), CalendarDay(iso: "2026-12-31"))
        XCTAssertEqual(SharedAIPeriod(month: "2026-13", renews: "mañana"), SharedAIPeriod())
    }

    func testElPanelSeLeeConNombreSinElYConCamposDeMas() throws {
        let panel: SharedAIPanel = try lee(#"""
        {"activa":true,"clave_rechazada":false,"tope_total_centimos":10000,"gastado_total_centimos":3140,"queda_total_centimos":6860,
         "mes":"2026-12","renueva":"2027-01-01T00:00:00Z","otro":1,"personas":[
          {"id":"00000000-0000-0000-0000-000000000001","usuario":"marta","nombre":null,"es_dueno":true,"tope_centimos":null,"gastado_centimos":1260,"en_su_limite":false},
          {"id":"00000000-0000-0000-0000-000000000002","usuario":"ivan","nombre":"Iván","es_dueno":false,"tope_centimos":2000,"gastado_centimos":880,"en_su_limite":false,"mas":[]},
          {"id":"00000000-0000-0000-0000-000000000003","usuario":"nora","es_dueno":false,"tope_centimos":1000,"gastado_centimos":1000,"en_su_limite":true}]}
        """#)
        XCTAssertEqual(panel.people.map(\.displayName), ["marta", "Iván", "nora"])
        XCTAssertEqual(panel.people.map(\.limitCents), [nil, 2000, 1000])
    }

    func testElLimiteDeUnaPersonaVaDe1A100Dolares() {
        XCTAssertEqual(SharedAILimit.cents("20"), 2000)
        XCTAssertEqual(SharedAILimit.cents(" 1 "), 100)
        XCTAssertEqual(SharedAILimit.cents("12,50"), 1250)
        XCTAssertEqual(SharedAILimit.cents("100"), 10_000)
        for malo in ["", "0", "0,99", "100,01", "-5", "veinte"] { XCTAssertNil(SharedAILimit.cents(malo), malo) }
    }

    func testLaDescripcionDeUnaRespuestaNoLlevaElCuerpo() {
        let respuesta = AIHTTPReply(status: 502, body: Data("FARMACIA INVENTADA".utf8))
        var volcado = ""
        dump(respuesta, to: &volcado)
        for texto in ["\(respuesta)", String(reflecting: respuesta), volcado] {
            XCTAssertFalse(texto.contains("FARMACIA") || texto.contains("18 bytes"), texto)
        }
    }

    func testEnModoDemoNoSeLlamaANadie() async throws {
        let demo = InMemoryBackend()
        let estado = try await demo.sharedAIStatus()
        XCTAssertFalse(estado.isAuthorized)
        let salida = await SharedAIClient(service: demo).ask(request: "x", rows: filas(1), currency: "EUR")
        XCTAssertEqual(salida.problem, .offline)
        let clave = try await OwnAIClient(transport: NoAITransport()).check("clave-inventada")
        XCTAssertEqual(clave, .unknown(.offline))
    }
}

/// Anthropic de mentira.
private actor Anthropic: AITransport {
    private var turnos: [(Int, String)]
    private(set) var llamadas: [(clave: String, cuerpo: Data)] = []
    private let paraEn: Int?
    init(_ turnos: [(Int, String)], paraEn: Int? = nil) {
        self.turnos = turnos
        self.paraEn = paraEn
    }

    func send(key: String, body: Data) async throws -> AIHTTPReply {
        llamadas.append((key, body))
        if llamadas.count == paraEn { withUnsafeCurrentTask { $0?.cancel() } }
        guard !turnos.isEmpty else { throw URLError(.notConnectedToInternet) }
        let (estado, cuerpo) = turnos.removeFirst()
        return AIHTTPReply(status: estado, body: Data(cuerpo.utf8))
    }

    static func bien(_ fila: Int) -> (Int, String) {
        (200, #"{"stop_reason":"end_turn","content":[{"type":"text","text":"{\"entendida\":true,\"filas\":[{\"fila\":\#(fila),\"tipo\":\"impuesto\",\"seguridad\":\"alta\"}]}"}]}"#)
    }
}

/// La clave de la persona (ORC-518): lo mismo que `ClienteIaTest.kt`.
final class IAConClavePropiaTests: XCTestCase {
    private func filas(_ n: Int) -> [CSVImportRow] {
        (1...n).map { CSVImportRow(line: $0, draft: MovementDraft(accountId: UUID(), bookedOn: CalendarDay(iso: "2026-10-17")!, amount: Money(minor: -100),
                                                                  description: "COMERCIO INVENTADO"), issue: nil) }
    }

    /// Con la propia no se parte ni se repite nada: solo queda la tanda siguiente.
    func testTrasPararNoSaleOtraTanda() async {
        for primera in [Anthropic.bien(1), (529, ""), (500, "")] {
            let anthropic = Anthropic([primera, Anthropic.bien(3)], paraEn: 1), filas = filas(4)
            let salida = await Task { await OwnAIClient(transport: anthropic).ask(key: "clave-inventada", request: "x", rows: filas, currency: "EUR", maxRows: 2) }.value
            let llamadas = await anthropic.llamadas.count
            XCTAssertEqual(llamadas, 1, "\(primera.0)")
            XCTAssertTrue(salida.wasCancelled)
        }
    }

    func testComprobarUnaClave() async throws {
        let tope = #"{"error":{"details":{"error_code":"enforced_spend_limit_reached"}}}"#
        for (estado, cuerpo, esperado) in [(200, "{}", AIKeyCheck.good), (400, "{}", .good), (401, "", .bad), (403, "", .bad), (402, "", .noCredit),
                                           (429, tope, .spendCap), (529, "", .unknown(.own(.busy(retryAfter: nil))))] {
            let anthropic = Anthropic([(estado, cuerpo)])
            let resultado = try await OwnAIClient(transport: anthropic).check("clave-inventada")
            XCTAssertEqual(resultado, esperado, "\(estado)")
            let llamadas = await anthropic.llamadas
            let cuerpo = try XCTUnwrap(String(bytes: llamadas[0].cuerpo, encoding: .utf8))
            XCTAssertTrue(cuerpo.contains(#""max_tokens":1"#))
            XCTAssertFalse(cuerpo.contains("clave-inventada"), "la clave solo va en su cabecera")
        }
    }

    func testUnaClaveQueNoCabeEnLaCabeceraNoSaleALaRed() async throws {
        let anthropic = Anthropic([])
        for clave in ["", "con espacio", "“tipográfica”", "salto\nen medio", "ñ"] {
            let resultado = try await OwnAIClient(transport: anthropic).check(clave)
            XCTAssertEqual(resultado, .bad)
        }
        let llamadas = await anthropic.llamadas.count
        XCTAssertEqual(llamadas, 0)
    }

    func testConLaClaveMalaSinSaldoSinRedOConUn429Para() async {
        for estado in [401, 402, 429, 0] {
            let anthropic = Anthropic([Anthropic.bien(1)] + (estado == 0 ? [] : [(estado, "{}")]))
            let salida = await OwnAIClient(transport: anthropic).ask(key: "k", request: "x", rows: filas(6), currency: "EUR", maxRows: 2)
            let llamadas = await anthropic.llamadas.count
            XCTAssertEqual(llamadas, 2, "\(estado)")
            XCTAssertEqual(salida.unseen, [3, 4, 5, 6])
            XCTAssertEqual(salida.answer?.picks.count, 1)
        }
    }

    func testConUnFalloSueltoSigueConLasDemas() async {
        let anthropic = Anthropic([Anthropic.bien(1), (529, ""), Anthropic.bien(5)])
        let salida = await OwnAIClient(transport: anthropic).ask(key: "k", request: "x", rows: filas(6), currency: "EUR", maxRows: 2)
        XCTAssertEqual(salida.answer?.picks.map(\.line), [1, 5])
        XCTAssertEqual(salida.unseen, [3, 4])
    }
}
