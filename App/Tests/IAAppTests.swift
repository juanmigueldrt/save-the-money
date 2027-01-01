import XCTest
import SwiftUI
@testable import SaveTheMoney
import STMCore

/// Lo común a las pruebas de la IA en la app. Datos inventados.
@MainActor
class IACaso: XCTestCase {
    let ana = UUID(), luis = UUID()
    var defaults: UserDefaults!
    var llaves: MemoryAIKeyStore!
    var anthropic: AnthropicFalso!
    private let suite = "ia-app-tests"

    override func setUp() async throws {
        defaults = UserDefaults(suiteName: suite)
        defaults.removePersistentDomain(forName: suite)
        llaves = MemoryAIKeyStore()
        anthropic = AnthropicFalso()
    }

    override func tearDown() async throws { defaults.removePersistentDomain(forName: suite) }

    func modelo(_ servidor: ServidorIAFalso, sleep: @escaping AIRunner.Sleep = { _ in }) -> AIModel {
        AIModel(services: IAMuestras.servicios(servidor, anthropic, llaves: llaves), defaults: defaults, sleep: sleep)
    }

    func abre(_ ia: AIModel, _ cuenta: UUID) async {
        ia.open(cuenta)
        await ia.lee()
    }

    func pide(_ peticion: AIRequestModel, _ ia: AIModel, _ clave: AIModel.Source = .shared, filas: [CSVImportRow] = IAMuestras.filas,
              permiso: Bool = true, sigue: Bool = false, aMano: @escaping @MainActor () -> Set<Int> = { [] }) {
        if permiso { ia.setPermission(true, for: clave) }
        peticion.text = "Marca mis suscripciones"
        peticion.ask(ia, with: clave, rows: filas, existing: [], continuing: sigue, byHand: aMano)
    }

    func espera(_ motivo: String = "no llega", _ condicion: @MainActor () async -> Bool) async {
        for _ in 0..<600 {
            if await condicion() { return }
            try? await Task.sleep(for: .milliseconds(5))
        }
        XCTFail(motivo)
    }

    /// 320 filas: tres tandas, de 150, 150 y 20.
    var largo: [CSVImportRow] {
        (1...320).map { IAMuestras.fila($0, "2026-\($0 <= 150 ? "10" : $0 <= 300 ? "11" : "12")-05", "MUSICA INVENTADA \($0 % 150)", -999) }
    }
}

/// La IA al importar en la app (ORC-550): con qué clave se pide, los permisos, lo que se dice y lo que no se pisa. Datos inventados.
@MainActor
final class IAAppTests: IACaso {
    // MARK: Regla 1: nunca cambia de clave sola

    func testSiLaCompartidaFallaNoSePasaSolaALaClaveDeLaPersona() async {
        llaves = MemoryAIKeyStore(IAMuestras.clave(ana, permiso: true))
        for codigo in ["limite_persona", "limite_total", "ia_desactivada", "sin_autorizar", "ia_no_disponible", "sin_sesion"] {
            let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: Array(repeating: ServidorIAFalso.error(codigo), count: 2))
            let ia = modelo(servidor), peticion = AIRequestModel()
            await abre(ia, ana)
            ia.choose(.shared)
            pide(peticion, ia)
            await espera { !peticion.isThinking }
            guard case .failed = peticion.phase else { XCTFail(codigo); continue }
            XCTAssertEqual(ia.source, .shared, codigo)
            let llamadas = await anthropic.llamadas
            XCTAssertEqual(llamadas, 0, codigo)
        }
    }

    func testQuienYaTeniaSuClaveSigueConEllaHastaQueElige() async {
        llaves = MemoryAIKeyStore(IAMuestras.clave(ana))
        let ia = modelo(ServidorIAFalso(estado: IAMuestras.conAcceso))
        await abre(ia, ana)
        XCTAssertEqual(ia.source, .own)
        XCTAssertTrue(ia.offersShared)
        ia.dismissOffer()
        XCTAssertFalse(ia.offersShared, "el aviso sale hasta que se cierra la pantalla")
        XCTAssertEqual(ia.source, .own)
        ia.choose(.shared)
        XCTAssertEqual(ia.source, .shared)
    }

    func testSinAccesoYaNoSeMandanLasFilas() async {
        let servidor = ServidorIAFalso(estado: .unauthorized), ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        pide(peticion, ia)
        await espera { !peticion.isThinking }
        XCTAssertEqual(peticion.phase, .failed(.shared(.notAuthorized)))
        let tandas = await servidor.tandas
        XCTAssertEqual(tandas, 0)
    }

    // MARK: Regla 2: un permiso por clave y por cuenta

    func testElPermisoDeLaCompartidaVaAparteYConLaCuenta() async {
        llaves = MemoryAIKeyStore(IAMuestras.clave(ana, permiso: true))
        let ia = modelo(ServidorIAFalso(estado: IAMuestras.conAcceso))
        await abre(ia, ana)
        XCTAssertTrue(ia.hasPermission(.own))
        XCTAssertFalse(ia.hasPermission(.shared), "a quien ya aceptó con su clave también se le pide")
        ia.setPermission(true, for: .shared)
        XCTAssertTrue(ia.hasPermission(.shared))

        // Caduca la sesión y entra otra persona en el mismo dispositivo.
        ia.sessionEnded()
        await abre(ia, luis)
        XCTAssertFalse(ia.hasPermission(.shared))
        XCTAssertFalse(ia.hasPermission(.own))
        ia.sessionEnded()
        await abre(ia, ana)
        XCTAssertTrue(ia.hasPermission(.shared), "va con la cuenta")
        ia.signOut()
        await abre(ia, ana)
        XCTAssertFalse(ia.hasPermission(.shared), "al cerrar sesión no queda")
    }

    // MARK: Regla 3: la clave propia

    func testLaClaveSeBorraAlCerrarSesionYAlBorrarLaCuenta() async throws {
        for borra in [false, true] {
            var servicios = AppServices.demo()
            servicios.aiKeys = llaves
            let session = SessionModel(services: servicios, defaults: defaults), clave = "contrasena-de-prueba"
            try await session.signUp(SignUpForm(username: "ana", password: clave, passwordConfirmation: clave))
            try await session.createHousehold(name: "Casa")
            let cuenta = try XCTUnwrap(session.ai.account)
            _ = llaves.save(IAMuestras.clave(cuenta))
            if borra { try await session.deleteAccount(currentPassword: clave) } else { await session.signOut() }
            XCTAssertNil(llaves.load(), "borra la cuenta: \(borra)")
            XCTAssertNil(session.ai.ownKey)
            XCTAssertNil(session.ai.account)
        }
    }

    func testLaClaveDeOtraCuentaNoValeNiSeEnsena() async {
        llaves = MemoryAIKeyStore(IAMuestras.clave(ana))
        let ia = modelo(ServidorIAFalso(estado: .unauthorized))
        await abre(ia, luis)
        XCTAssertNil(ia.ownKey)
        XCTAssertNil(ia.source)
        XCTAssertNil(llaves.load())
    }

    func testSoloSeGuardaUnaClaveQueAnthropicAcepta() async {
        let ia = modelo(ServidorIAFalso(estado: IAMuestras.conAcceso))
        await abre(ia, ana)
        let nueva = IAMuestras.clave(ana).key
        await anthropic.pon(estado: 401)
        let mala = await ia.saveKey(nueva)
        XCTAssertEqual(mala, .bad)
        XCTAssertNil(llaves.load())
        await anthropic.pon(estado: 529)
        let ocupado = await ia.saveKey(nueva)
        XCTAssertEqual(ocupado, .busy)
        XCTAssertNil(llaves.load())
        await anthropic.pon(estado: 200)
        let buena = await ia.saveKey(" \(nueva)\n")
        XCTAssertEqual(buena, .saved)
        XCTAssertEqual(llaves.load()?.key, nueva)
        XCTAssertEqual(ia.ownKey?.ending, "k7Qm")
        XCTAssertEqual(ia.source, .own, "al guardarla se pasa a usar la suya")
        XCTAssertFalse(ia.offersShared)
        ia.removeKey()
        XCTAssertNil(llaves.load())
        XCTAssertEqual(ia.source, .shared)
    }

    func testQuitarLaClaveMientrasSeCompruebaNoLaDevuelve() async {
        llaves = MemoryAIKeyStore(IAMuestras.clave(ana))
        let ia = modelo(ServidorIAFalso(estado: .unauthorized))
        await abre(ia, ana)
        await anthropic.retiene(true)
        let comprueba = Task { await ia.checkAgain() }
        await espera { await anthropic.llamadas == 1 }
        ia.removeKey()
        await anthropic.retiene(false)
        let resultado = await comprueba.value
        XCTAssertNil(resultado)
        XCTAssertNil(llaves.load())
        XCTAssertNil(ia.ownKey)
    }

    // MARK: Reglas 4 y 5: sin acceso y sin saberlo

    func testSinAccesoNingunaPistaDeQueOtrosLoTienen() async throws {
        let ia = modelo(ServidorIAFalso(estado: .unauthorized, panel: IAMuestras.panel))
        await abre(ia, ana)
        await ia.loadPanel()
        XCTAssertNil(ia.source)
        XCTAssertFalse(ia.isUnknown)
        XCTAssertFalse(ia.offersShared)
        XCTAssertNil(ia.panel)
        // Lo que ve quien no tiene acceso sale solo de `AIKeyView`: sus textos no hablan de nadie más.
        let vista = try Self.trozo("AISettingsView.swift", desde: "struct AIKeyView: View", hasta: nil)
        for palabra in ["ompartida", "otras personas", "acceso", "servidor", "dueño"] { XCTAssertFalse(vista.contains(palabra), palabra) }
    }

    func testNoPoderLeerElEstadoNoEsNoTenerAcceso() async {
        let servidor = ServidorIAFalso(), ia = modelo(servidor)
        await abre(ia, ana)
        XCTAssertTrue(ia.isUnknown)
        XCTAssertTrue(ia.statusFailed)
        await servidor.pon(estado: IAMuestras.conAcceso)
        await ia.lee()
        XCTAssertFalse(ia.statusFailed)
        XCTAssertEqual(ia.source, .shared)
        // Una recarga que falla no quita el acceso que ya se sabía.
        await servidor.pon(estado: nil)
        await ia.lee()
        XCTAssertTrue(ia.statusFailed)
        XCTAssertEqual(ia.source, .shared)
    }

    // MARK: Regla 6: cada código tiene su aviso

    func testCadaCodigoDelContratoTieneSuAviso() {
        let madrid = TimeZone(identifier: "Europe/Madrid")!, periodo = IAMuestras.periodo
        func aviso(_ fallo: SharedAIFailure) -> AINoticeText { AINoticeText(.shared(fallo), timeZone: madrid) }
        let limite = aviso(.personLimit(limitCents: 2000, leftCents: 0, period: periodo))
        XCTAssertEqual(limite.title, "Has llegado a tu límite de este mes")
        XCTAssertEqual(limite.detail, "Son 20\u{A0}$ y se renueva el 1 de enero. Mientras, sigue a mano.")
        XCTAssertEqual(limite.actions, [.useOwnKey])
        XCTAssertEqual(limite.actions[0].title(hasOwnKey: false), "Usar mi propia clave")
        XCTAssertEqual(limite.actions[0].title(hasOwnKey: true), "Usar mi clave")
        let poco = aviso(.personLimit(limitCents: 2000, leftCents: 3, period: periodo))
        XCTAssertEqual("\(poco.title). \(poco.detail)", "Te quedan 0,03\u{A0}$ y esta petición puede costar más. Se renueva el 1 de enero.")
        XCTAssertEqual(poco.announcement, "Te quedan 0,03 dólares y esta petición puede costar más. Se renueva el 1 de enero.")
        XCTAssertEqual(aviso(.totalLimit(period: periodo)).detail, "Es el límite entre todos los que la usan. Vuelve el 1 de enero. Mientras, sigue a mano.")
        XCTAssertEqual(aviso(.notAuthorized).title, "Ya no tienes acceso a la IA")
        XCTAssertEqual(aviso(.turnedOff).title, "La IA está apagada por ahora")
        XCTAssertEqual(aviso(.noSession).title, "Tu sesión ha caducado")
        XCTAssertEqual(aviso(.noSession).detail, "Vuelve a entrar para usar la IA.")
        XCTAssertEqual(aviso(.noSession).announcement, "Tu sesión ha caducado. Vuelve a entrar para usar la IA.")
        XCTAssertEqual(aviso(.unavailable).title, "La IA no responde")
        for fallo in [SharedAIFailure.refused, .unreadable, .tooBig, .invalidRequest, .unknown] { XCTAssertEqual(aviso(fallo).title, "No ha salido bien") }
        // «Reintentar» solo si la IA no responde.
        for fallo in [SharedAIFailure.personLimit(limitCents: nil, leftCents: 0, period: SharedAIPeriod()), .totalLimit(period: SharedAIPeriod()),
                      .notAuthorized, .turnedOff, .noSession, .refused, .unreadable, .tooBig, .invalidRequest, .unknown] {
            XCTAssertFalse(aviso(fallo).actions.contains(.retry))
            XCTAssertFalse(aviso(fallo).detail.isEmpty)
        }
        XCTAssertEqual(aviso(.unavailable).actions, [.retry])
    }

    // MARK: Reglas 7 y 8: a mitad de un archivo

    func testElLimiteAMitadDejaLoMiradoYDiceCuantasFaltan() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1]), ServidorIAFalso.error("limite_persona")])
        let ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        pide(peticion, ia, filas: largo)
        await espera { !peticion.isThinking }
        XCTAssertEqual(peticion.phase, .partial(unseen: 170, actions: [.useOwnKey]))
        XCTAssertEqual(peticion.review.proposal?.lines, [1])
        let tandas = await servidor.tandas
        XCTAssertEqual(tandas, 2, "no se lanza la tercera")
    }

    func testCancelarMientrasEsperaDejaLoMirado() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso,
                                       respuestas: [ServidorIAFalso.bien([1]), ServidorIAFalso.error("demasiadas_seguidas", #","reintentar_en":40"#)])
        let ia = modelo(servidor, sleep: { try await Task.sleep(for: .seconds($0)) }), peticion = AIRequestModel()
        await abre(ia, ana)
        pide(peticion, ia, filas: largo)
        await espera("no llega a la segunda") { await servidor.tandas == 2 }
        XCTAssertTrue(peticion.isThinking, "esperar no es un error")
        peticion.cancel()
        await espera("no se corta") { !peticion.isThinking }
        XCTAssertEqual(peticion.phase, .partial(unseen: 170, actions: [.retry]))
        XCTAssertEqual(peticion.review.proposal?.lines, [1])
    }

    // MARK: Regla 9: lo que llega tarde

    func testUnaRespuestaTardiaNoPisaOtroArchivoNiOtraPeticion() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1, 2, 3]), ServidorIAFalso.bien([6])])
        let ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        await servidor.retiene(true)
        pide(peticion, ia)
        await espera { await servidor.tandas == 1 }
        peticion.otherRows()
        XCTAssertEqual(peticion.phase, .idle)
        pide(peticion, ia)
        await espera { await servidor.tandas == 2 }
        await servidor.retiene(false)
        await espera { !peticion.isThinking }
        try? await Task.sleep(for: .milliseconds(50))
        XCTAssertEqual(peticion.review.proposal?.lines, [6])
    }

    func testUnaRespuestaDeOtraCuentaODeUnaPantallaCerradaNoCambiaNada() async {
        for cierra in [true, false] {
            let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1, 2, 3])])
            let ia = modelo(servidor), peticion = AIRequestModel()
            await abre(ia, ana)
            await servidor.retiene(true)
            pide(peticion, ia)
            await espera { await servidor.tandas == 1 }
            if cierra { peticion.stop() } else { ia.signOut(); await abre(ia, luis) }
            await servidor.retiene(false)
            await espera { !peticion.isThinking }
            try? await Task.sleep(for: .milliseconds(50))
            XCTAssertNil(peticion.review.proposal, "cierra: \(cierra)")
            XCTAssertEqual(peticion.phase, .idle, "cierra: \(cierra)")
        }
    }

    func testLoMarcadoMientrasPensabaNoEntra() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.conAcceso, respuestas: [ServidorIAFalso.bien([1, 2, 3, 6])])
        let ia = modelo(servidor), peticion = AIRequestModel()
        await abre(ia, ana)
        await servidor.retiene(true)
        var aMano: Set<Int> = []
        pide(peticion, ia) { aMano }
        aMano = [6]
        await servidor.retiene(false)
        await espera { !peticion.isThinking }
        XCTAssertEqual(peticion.review.proposal?.lines, [1, 2, 3])
    }

    // MARK: Regla 12: el modo demo

    func testElModoDemoNoLlamaANadie() async throws {
        let servicios = AppServices.demo()
        XCTAssertTrue(servicios.ai is InMemoryBackend)
        XCTAssertTrue(servicios.aiTransport is NoAITransport)
        XCTAssertTrue(servicios.aiKeys is MemoryAIKeyStore)
        let ia = AIModel(services: servicios, defaults: defaults)
        await abre(ia, ana)
        XCTAssertNil(ia.source)
    }

    // MARK: Regla 14: el panel del dueño

    func testElPanelSoloSePideSiElServidorDiceQueEsElDueno() async {
        let ia = modelo(ServidorIAFalso(estado: IAMuestras.conAcceso, panel: IAMuestras.panel))
        await abre(ia, ana)
        await ia.loadPanel()
        XCTAssertNil(ia.panel)
        XCTAssertFalse(ia.isOwner)
        let deDueno = modelo(ServidorIAFalso(estado: IAMuestras.dueno, panel: IAMuestras.panel))
        await abre(deDueno, luis)
        await deDueno.loadPanel()
        XCTAssertEqual(deDueno.panel, IAMuestras.panel)
    }

    func testSiElInterruptorFallaVuelveASuSitio() async {
        let servidor = ServidorIAFalso(estado: IAMuestras.dueno, panel: IAMuestras.panel), ia = modelo(servidor)
        await abre(ia, ana)
        await ia.loadPanel()
        await servidor.pon(falloAlCambiar: AppError.network)
        let apagada = await ia.setActive(false)
        XCTAssertFalse(apagada)
        XCTAssertEqual(ia.panel?.isActive, true)
        await servidor.pon(falloAlCambiar: nil)
        let ahora = await ia.setActive(false)
        XCTAssertTrue(ahora)
        XCTAssertEqual(ia.panel?.isActive, false)
    }

    func testQuitarElAccesoAQuienYaNoLoTieneEsLoMismo() async throws {
        let servidor = ServidorIAFalso(estado: IAMuestras.dueno, panel: IAMuestras.panel), ia = modelo(servidor)
        await abre(ia, ana)
        await servidor.pon(falloAlCambiar: SharedAIPanelError.notFound)
        try await ia.revoke(UUID())
        XCTAssertEqual(AIPanelIssue.of(SharedAIPanelError.notFound).message, "No hay ninguna cuenta con ese usuario.")
        XCTAssertEqual(AIPanelIssue.of(SharedAIPanelError.alreadyHasAccess).message, "Esta persona ya tiene acceso.")
        XCTAssertEqual(AIPanelIssue.of(SharedAIPanelError.invalidAmount).message, "Pon una cantidad entre 1 y 100.")
        XCTAssertFalse(AIPanelIssue.of(SharedAIPanelError.unknown).message.isEmpty)
    }

    // MARK: Regla 15: dinero y fechas del servidor

    func testLosDolaresSalenDeCentimosEnteros() {
        XCTAssertEqual([0, 3, 880, 1120, 2000, 10_000].map(Dollars.text), ["0,00\u{A0}$", "0,03\u{A0}$", "8,80\u{A0}$", "11,20\u{A0}$", "20,00\u{A0}$", "100,00\u{A0}$"])
        XCTAssertEqual([2000, 2050].map(Dollars.short), ["20\u{A0}$", "20,50\u{A0}$"])
        XCTAssertEqual(Dollars.spoken(880), "8,80 dólares")
    }

    func testElMesEsElDelServidorYLaRenovacionSuInstanteEnHoraLocal() {
        let periodo = IAMuestras.periodo
        XCTAssertEqual(periodo.monthName, "diciembre")
        XCTAssertEqual(periodo.nextMonthName, "enero")
        XCTAssertEqual(periodo.renewalText(in: TimeZone(identifier: "Europe/Madrid")!), "1 de enero")
        XCTAssertEqual(periodo.renewalText(in: TimeZone(identifier: "America/Bogota")!), "31 de diciembre", "la fecha local, sin corregirla")
        XCTAssertEqual(SharedAIPeriod().renewalSentence(), "")
    }

    // MARK: El resultado

    func testElResultadoDiceQueSeHaCreadoYQueNo() {
        let impuestos = UUID()
        func pago(_ tipo: RecurringKind, _ categoria: UUID? = nil) -> RecurringSeries {
            RecurringSeries(householdId: UUID(), name: "Pago", kind: tipo, amount: Money(minor: 100), categoryId: categoria, startsOn: CalendarDay())
        }
        XCTAssertNil(AIImportResult.created([], taxCategoryId: impuestos))
        XCTAssertEqual(AIImportResult.created([pago(.subscription)], taxCategoryId: impuestos), "Se ha creado 1 suscripción.")
        XCTAssertEqual(AIImportResult.created([pago(.subscription), pago(.subscription), pago(.essential), pago(.essential, impuestos)], taxCategoryId: impuestos),
                       "Se han creado 4 pagos: 2 suscripciones, 1 recurrente y 1 impuesto.")
        let luz = RecurringSeries(householdId: UUID(), name: "Luz", kind: .essential, amount: Money(minor: 100), startsOn: CalendarDay())
        let plan = CSVImportPlan.make(rows: [IAMuestras.fila(1, "2026-12-05", "Luz", -999)], marks: [1: .subscription], householdId: luz.householdId,
                                      existing: [luz])
        XCTAssertEqual(plan.skipped.count, 1)
        let aviso = AIImportResult.notCreated(plan.skipped, others: ["Agua"])
        XCTAssertEqual(aviso?.title, "2 pagos no se han creado")
        XCTAssertEqual(aviso?.lines, ["Ya tenías «Luz» en Pagos.", "No se ha podido crear «Agua». Puedes añadirlo en Pagos."])
        XCTAssertNil(AIImportResult.notCreated([], others: []))
    }

    private static func trozo(_ archivo: String, desde: String, hasta: String?) throws -> String {
        let ruta = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().appendingPathComponent("Sources/\(archivo)")
        let texto = try String(contentsOf: ruta, encoding: .utf8)
        let inicio = try XCTUnwrap(texto.range(of: desde)).lowerBound
        return String(texto[inicio...])
    }
}

#if os(iOS)
/// Cada pantalla de las láminas se pinta, también con la letra más grande. Con `STM_CAPTURAS`, las guarda en esa carpeta.
@MainActor
final class IAPantallasTests: XCTestCase {
    func testLasPantallasDeLaIASePintanConCualquierLetra() async throws {
        let carpeta = ProcessInfo.processInfo.environment["STM_CAPTURAS"].map { URL(fileURLWithPath: $0) }
        let escena = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: escena)
        window.frame = CGRect(x: 0, y: 0, width: 393, height: 852)
        defer { window.isHidden = true }
        for (sufijo, oscuro, letra) in [("claro", false, DynamicTypeSize.large), ("oscuro", true, .large), ("letra-grande", false, .accessibility3)] {
            for (nombre, vista) in await IAMuestras.pantallas() {
                window.overrideUserInterfaceStyle = oscuro ? .dark : .light
                let host = UIHostingController(rootView: vista.dynamicTypeSize(letra))
                window.rootViewController = host
                window.isHidden = false
                window.layoutIfNeeded()
                try await Task.sleep(for: .milliseconds(carpeta == nil ? 20 : 350))
                XCTAssertGreaterThan(host.view.bounds.width, 0, nombre)
                guard let carpeta else { continue }
                let imagen = UIGraphicsImageRenderer(bounds: window.bounds).image { _ in window.drawHierarchy(in: window.bounds, afterScreenUpdates: true) }
                try imagen.pngData()?.write(to: carpeta.appendingPathComponent("\(nombre)-\(sufijo).png"))
            }
        }
    }
}
#endif
