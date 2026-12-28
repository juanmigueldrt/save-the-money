import XCTest
#if os(macOS)
import AppKit
#endif
@testable import SaveTheMoney
import STMCore
import STMUI

/// Una puerta: quien llama a `wait` no sigue hasta que se abre.
private actor Gate {
    private var isOpen = false
    private var waiting: [CheckedContinuation<Void, Never>] = []

    func wait() async {
        if isOpen { return }
        await withCheckedContinuation { waiting.append($0) }
    }

    func open() {
        isOpen = true
        waiting.forEach { $0.resume() }
        waiting = []
    }
}

/// El servidor de mentira: lo que hay en `profiles.color_pair` de cada cuenta, con quién tiene la sesión, y cómo falla.
private actor FakeColorAccount: ColorPairService {
    var rows: [UUID: String?] = [:]
    var user: UUID?
    var missingColumn = false
    var readError: AppError?
    var writeError: AppError?
    var readGate: Gate?
    var writeGate: Gate?
    /// Lo que llega al servidor, en orden, y cuántas escrituras hubo a la vez como mucho.
    private(set) var writes: [(UUID, String)] = []
    private(set) var maxConcurrentWrites = 0
    private var concurrentWrites = 0

    func set(user: UUID?) { self.user = user }
    func set(row: String?, for user: UUID) { rows[user] = .some(row) }
    func set(readError: AppError?) { self.readError = readError }
    func set(writeError: AppError?) { self.writeError = writeError }
    func set(missingColumn: Bool) { self.missingColumn = missingColumn }
    func set(readGate: Gate?) { self.readGate = readGate }
    func set(writeGate: Gate?) { self.writeGate = writeGate }
    func row(_ user: UUID) -> String? { rows[user] ?? nil }

    /// Contesta con lo que había al empezar: una lectura frenada no ve lo que se escriba mientras.
    func colorPair() async throws -> StoredColorPair {
        let user = user, value = user.map { rows[$0] ?? "original" }
        await readGate?.wait()
        if let readError { throw readError }
        if missingColumn { return .missingColumn }
        guard user != nil, let value else { throw AppError.notSignedIn }
        return .value(value)
    }

    func setColorPair(_ key: String) async throws {
        guard let user else { throw AppError.notSignedIn }
        concurrentWrites += 1
        maxConcurrentWrites = max(maxConcurrentWrites, concurrentWrites)
        defer { concurrentWrites -= 1 }
        await writeGate?.wait()
        if let writeError { throw writeError }
        writes.append((user, key))
        rows[user] = .some(key)
    }
}

/// La pareja de colores de cada cuenta (ORC-529): los casos de la página «Móvil · Colores» del diseño, los mismos que el
/// `ColoresTest` de Android.
@MainActor
final class ColoresTests: XCTestCase {
    private let ana = UUID(), luis = UUID()
    private var account: FakeColorAccount!
    private var store: MemoryColorPairStore!

    override func setUp() async throws {
        account = FakeColorAccount()
        await account.set(user: ana)
        store = MemoryColorPairStore()
    }

    override func tearDown() async throws {
        PaletteChoice.shared.pair = .original
    }

    private func model() -> ColorsModel { ColorsModel(service: account, store: store) }

    private func loaded(_ user: UUID? = nil) async -> ColorsModel {
        let model = model()
        model.load(user ?? ana)
        await model.waitForIdle()
        return model
    }

    func testSinNadaGuardadoEsOriginal() async {
        let model = await loaded()
        XCTAssertEqual(model.pair, .original)
        XCTAssertEqual(PaletteChoice.shared.pair, .original)
    }

    func testAlElegirCambiaYaYSeGuardaEnLaCuenta() async {
        let model = await loaded()
        model.choose(.chicle)
        XCTAssertEqual(model.pair, .chicle, "sin esperar al servidor")
        XCTAssertEqual(PaletteChoice.shared.pair, .chicle, "la app entera")
        await model.waitForIdle()
        let row = await account.row(ana)
        XCTAssertEqual(row, "chicle")
        XCTAssertFalse(model.unsaved)
    }

    func testSinConexionSeVeYSubeAlVolver() async {
        let model = await loaded()
        await account.set(writeError: .network)
        model.choose(.chicle)
        await model.waitForIdle()
        XCTAssertEqual(model.pair, .chicle)
        XCTAssertTrue(model.unsaved)
        XCTAssertNil(model.rejection)
        var row = await account.row(ana)
        XCTAssertNil(row)
        await account.set(writeError: nil)
        model.load(ana)
        await model.waitForIdle()
        row = await account.row(ana)
        XCTAssertEqual(row, "chicle")
        XCTAssertFalse(model.unsaved)
    }

    /// «Al volver la conexión se guardan en tu perfil»: sin esperar a salir y volver a la app.
    func testConConexionOtraVezLoPendienteSubeSinVolverALaApp() async {
        let model = await loaded()
        await account.set(writeError: .network)
        model.choose(.chicle)
        await model.waitForIdle()
        await account.set(writeError: nil)
        model.retryPending()
        await model.waitForIdle()
        let row = await account.row(ana)
        XCTAssertEqual(row, "chicle")
        XCTAssertFalse(model.unsaved)
    }

    func testLoPendienteSobreviveACerrarLaApp() async {
        let before = await loaded()
        await account.set(writeError: .network)
        before.choose(.chicle)
        await before.waitForIdle()
        await account.set(writeError: nil)
        let after = model()
        XCTAssertEqual(after.pair, .chicle, "al abrir, la de antes de cerrar")
        after.load(ana)
        await after.waitForIdle()
        let row = await account.row(ana)
        XCTAssertEqual(row, "chicle")
        XCTAssertEqual(after.pair, .chicle)
    }

    func testSiElServidorLaRechazaVuelveLaDeAntesYLoDice() async {
        let model = await loaded()
        await account.set(writeError: .invalidInput("color_pair"))
        model.choose(.chicle)
        await model.waitForIdle()
        XCTAssertEqual(model.pair, .original)
        XCTAssertEqual(PaletteChoice.shared.pair, .original)
        XCTAssertEqual(model.rejection, .invalidInput("color_pair"))
        XCTAssertFalse(model.unsaved)
        XCTAssertFalse(store.isPending(ana), "no se repite")
    }

    /// Lo elegido sin conexión no se pierde porque al volver el servidor falle un momento o la sesión haya caducado.
    func testUnFalloPasajeroNoOlvidaLoPendiente() async {
        let model = await loaded()
        for error in [AppError.network, .unknown("XX000"), .notSignedIn] {
            await account.set(writeError: error)
            model.choose(model.pair == .chicle ? .original : .chicle)
            await model.waitForIdle()
            XCTAssertTrue(model.unsaved, "\(error)")
            XCTAssertNil(model.rejection, "\(error)")
            XCTAssertTrue(store.isPending(ana), "\(error)")
        }
    }

    /// Una base sin la columna, al escribir, da `PGRST204` (PostgREST) o `42703` (Postgres): no se repite y vuelve Original.
    func testSinLaColumnaAlEscribirSeOlvidaYVuelveOriginal() async {
        for code in ["PGRST204", "42703"] {
            await account.set(missingColumn: true)
            let model = await loaded()
            await account.set(writeError: .unknown(code))
            model.choose(.chicle)
            await model.waitForIdle()
            XCTAssertEqual(model.pair, .original, code)
            XCTAssertNotNil(model.rejection, code)
            XCTAssertFalse(store.isPending(ana), code)
        }
    }

    func testSinLaColumnaAlLeerNoFallaYSigueConOriginal() async {
        await account.set(missingColumn: true)
        let model = await loaded()
        XCTAssertEqual(model.pair, .original)
        XCTAssertNil(model.rejection)
        XCTAssertFalse(model.unsaved)
    }

    func testUnValorDesconocidoONuloEsOriginal() async {
        for row in ["neon", nil, ""] as [String?] {
            store.remember(ana, .chicle)
            await account.set(row: row, for: ana)
            let model = await loaded()
            XCTAssertEqual(model.pair, .original, "\(String(describing: row))")
        }
    }

    /// Un fallo de red al leer no es «sin columna»: se queda la última pareja que se supo de esa cuenta.
    func testSinRedAlLeerSeQuedaLaUltimaDeLaCuenta() async {
        await account.set(row: "chicle", for: ana)
        _ = await loaded()
        await account.set(readError: .network)
        let model = await loaded()
        XCTAssertEqual(model.pair, .chicle)
        XCTAssertNil(model.rejection)
    }

    func testDosCuentasEnElMismoDispositivoVenCadaUnaLaSuya() async {
        await account.set(row: "chicle", for: ana)
        let model = await loaded()
        XCTAssertEqual(model.pair, .chicle)
        model.signedOut()
        XCTAssertEqual(model.pair, .original, "sin sesión, Original")
        await account.set(user: luis)
        model.load(luis)
        XCTAssertEqual(model.pair, .original, "no se ve un instante la de Ana")
        await model.waitForIdle()
        XCTAssertEqual(model.pair, .original)
        model.signedOut()
        await account.set(user: ana)
        model.load(ana)
        XCTAssertEqual(model.pair, .chicle, "la última que se supo de Ana, antes de que conteste el servidor")
    }

    func testUnCambioDesdeOtroDispositivoLlegaAlVolver() async {
        let model = await loaded()
        await account.set(row: "chicle", for: ana)
        model.load(ana)
        await model.waitForIdle()
        XCTAssertEqual(model.pair, .chicle)
    }

    func testAlAbrirSeVeLaDeAntesDeCerrarSinPasarPorOtra() async {
        store.atLaunch = .chicle
        store.remember(ana, .chicle)
        let gate = Gate()
        await account.set(readGate: gate)
        await account.set(row: "chicle", for: ana)
        let model = model()
        XCTAssertEqual(model.pair, .chicle)
        model.load(ana)
        XCTAssertEqual(model.pair, .chicle, "cargar no espera por el servidor y no pinta otra")
        await gate.open()
        await model.waitForIdle()
        XCTAssertEqual(model.pair, .chicle)
    }

    func testAlSalirSeOlvidaParaElSiguienteArranque() async {
        await account.set(row: "chicle", for: ana)
        let model = await loaded()
        model.signedOut()
        XCTAssertNil(store.atLaunch)
        XCTAssertEqual(self.model().pair, .original)
    }

    /// «Chicle» y enseguida «Deshacer»: las escrituras van de una en una y la cuenta acaba con la última.
    func testDosCambiosSeguidosNoSeCruzan() async {
        let model = await loaded()
        let gate = Gate()
        await account.set(writeGate: gate)
        model.choose(.chicle)
        model.choose(.original)
        XCTAssertEqual(model.pair, .original)
        await gate.open()
        await model.waitForIdle()
        let row = await account.row(ana), most = await account.maxConcurrentWrites
        XCTAssertEqual(row, "original")
        XCTAssertEqual(most, 1)
        XCTAssertEqual(model.pair, .original)
    }

    /// Una lectura que empezó antes de elegir no pinta la de antes al volver, aunque el cambio ya se haya guardado.
    func testUnaLecturaViejaNoPisaLoRecienElegido() async {
        let gate = Gate()
        await account.set(readGate: gate)
        let model = model()
        model.load(ana)
        model.choose(.chicle)
        await gate.open()
        await model.waitForIdle()
        XCTAssertEqual(model.pair, .chicle)
    }

    /// Lo que Ana no pudo subir antes de salir no se escribe con la sesión de Luis: sube cuando ella vuelve.
    func testLoPendienteDeUnaCuentaNoSeEscribeEnLaDeOtra() async {
        let model = await loaded()
        await account.set(writeError: .network)
        model.choose(.chicle)
        await model.waitForIdle()
        await account.set(writeError: nil)
        model.signedOut()
        await account.set(user: luis)
        model.load(luis)
        await model.waitForIdle()
        var luisRow = await account.row(luis)
        XCTAssertNil(luisRow)
        XCTAssertEqual(model.pair, .original)
        model.signedOut()
        await account.set(user: ana)
        model.load(ana)
        await model.waitForIdle()
        let anaRow = await account.row(ana)
        luisRow = await account.row(luis)
        XCTAssertEqual(anaRow, "chicle")
        XCTAssertNil(luisRow)
    }

    /// Ana elige con la escritura en vuelo y sale: lo siguiente no se escribe con la sesión de Luis.
    func testUnaEscrituraEnVueloNoSigueConLaSesionDeOtro() async {
        let model = await loaded()
        let gate = Gate()
        await account.set(writeGate: gate)
        model.choose(.chicle)
        model.choose(.original)
        model.signedOut()
        await account.set(user: luis)
        model.load(luis)
        await gate.open()
        await model.waitForIdle()
        let writes = await account.writes
        XCTAssertEqual(writes.filter { $0.0 == luis }.count, 0, "\(writes)")
        XCTAssertTrue(store.isPending(ana), "lo último de Ana sube cuando vuelve")
    }

    /// El perfil, el hogar y el tema cargan aunque los colores fallen: la sesión no espera por ellos.
    func testLaSesionEntraAunqueFallenLosColores() async throws {
        let backend = InMemoryBackend()
        let services = AppServices(auth: backend, households: backend, finance: backend, budgets: backend, recurring: backend,
                                   goals: backend, creditScores: backend, investments: backend, creditCards: backend,
                                   dashboards: backend, loans: backend, circles: backend, colors: backend, isDemo: true)
        await backend.failCalls("colorPair()", with: AppError.unknown("42703"))
        let session = SessionModel(services: services, colorStore: MemoryColorPairStore())
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await session.createHousehold(name: "Casa")
        guard case .ready = session.state else { return XCTFail("sin hogar") }
        await session.colors.waitForIdle()
        XCTAssertEqual(session.colors.pair, .original)
        await backend.clearFailures()
        session.colors.choose(.chicle)
        await session.colors.waitForIdle()
        let stored = try await backend.colorPair()
        XCTAssertEqual(stored, .value("chicle"))
        await session.signOut()
        XCTAssertEqual(session.colors.pair, .original)
        XCTAssertEqual(PaletteChoice.shared.pair, .original)
    }

    /// Una sesión de prueba con un hogar abierto, sobre el backend en memoria.
    private func sessionWithHousehold(_ backend: InMemoryBackend) async throws -> SessionModel {
        let services = AppServices(auth: backend, households: backend, finance: backend, budgets: backend, recurring: backend,
                                   goals: backend, creditScores: backend, investments: backend, creditCards: backend,
                                   dashboards: backend, loans: backend, circles: backend, colors: backend, isDemo: true)
        let session = SessionModel(services: services, colorStore: MemoryColorPairStore())
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await session.createHousehold(name: "Casa")
        await session.colors.waitForIdle()
        return session
    }

    /// Elegida sin conexión: se ve, pero no ha llegado a la cuenta.
    private func chooseOffline(_ session: SessionModel, _ backend: InMemoryBackend) async throws {
        await backend.failCalls("setColorPair(_:)", with: AppError.network)
        session.colors.choose(.chicle)
        await session.colors.waitForIdle()
        XCTAssertTrue(session.colors.unsaved)
        await backend.clearFailures()
    }

    /// Una carga de datos que sale bien dice que hay conexión: lo pendiente sube entonces, con la app abierta.
    func testUnaCargaDeDatosBuenaSubeLosColoresPendientes() async throws {
        let backend = InMemoryBackend()
        let session = try await sessionWithHousehold(backend)
        try await chooseOffline(session, backend)
        let models = try XCTUnwrap(session.models)
        await models.finance.load()
        await session.colors.waitForIdle()
        let stored = try await backend.colorPair()
        XCTAssertEqual(stored, .value("chicle"))
        XCTAssertFalse(session.colors.unsaved)
    }

    #if os(macOS)
    /// En Mac la ventana puede seguir activa horas sin que cambie `scenePhase`: al volver a la app desde otra, lo pendiente sube.
    func testEnMacAlVolverALaAppSubeLoPendiente() async throws {
        let backend = InMemoryBackend()
        let session = try await sessionWithHousehold(backend)
        try await chooseOffline(session, backend)
        NotificationCenter.default.post(name: NSApplication.didBecomeActiveNotification, object: NSApplication.shared)
        await session.colors.waitForIdle()
        let stored = try await backend.colorPair()
        XCTAssertEqual(stored, .value("chicle"))
        XCTAssertFalse(session.colors.unsaved)
    }
    #endif
}
