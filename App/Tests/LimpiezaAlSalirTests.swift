import UserNotifications
import XCTest
import STMCore
@testable import SaveTheMoney

/// Un contador seguro entre hilos para ver cuántas veces se llama a la limpieza al cerrar sesión.
private actor LlamadasDeLimpieza {
    private(set) var total = 0

    func sumar() { total += 1 }
}

/// Borrar la cuenta falla: sin red, con la respuesta perdida o sin saber si se borró.
private actor CuentaQueFalla: AuthService {
    let real = InMemoryBackend()
    private let existe: Bool?

    init(existe: Bool?) { self.existe = existe }

    func currentUserId() async -> UUID? { await real.currentUserId() }
    func signUp(username: Username, password: String, displayName: String?) async throws -> UUID {
        try await real.signUp(username: username, password: password, displayName: displayName)
    }
    func signIn(username: Username, password: String) async throws -> UUID { try await real.signIn(username: username, password: password) }
    func changePassword(currentPassword: String, newPassword: String) async throws {}
    func deleteAccount(currentPassword: String) async throws { throw AppError.wrongCurrentPassword }
    func accountExists() async throws -> Bool {
        guard let existe else { throw AppError.network }
        return existe
    }
    func signOut() async throws { try await real.signOut() }
}

@MainActor
final class LimpiezaAlSalirTests: XCTestCase {
    func testSoloSeQuitanLosAvisosDeLaApp() {
        let ids = ["stm.recurring.alquiler", "stm.budget.2026-11.comida", "otra.app.aviso", "stm", "stm.card.x", "stm.loan.x"]

        XCTAssertEqual(LocalAccountData.ownIdentifiers(ids), ["stm.recurring.alquiler", "stm.budget.2026-11.comida", "stm.card.x", "stm.loan.x"])
    }

    func testSeBorranLasPreferenciasDeLaCuentaYSeConservanLasDelDispositivo() throws {
        let suite = "limpieza-al-salir-tests"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        for key in LocalAccountData.accountKeys { defaults.set(true, forKey: key) }
        let openPanel = LocalAccountData.openPanelPrefix + "\(UUID().uuidString).\(UUID().uuidString)"
        defaults.set(UUID().uuidString, forKey: openPanel)
        defaults.set("dark", forKey: SessionModel.themeKey)
        defaults.set(true, forKey: DisplayPreferences.incognitoKey)

        LocalAccountData.clearPreferences(in: defaults)

        for key in LocalAccountData.accountKeys + [openPanel] {
            XCTAssertNil(defaults.object(forKey: key), key)
        }
        XCTAssertEqual(defaults.string(forKey: SessionModel.themeKey), "dark")
        XCTAssertEqual(defaults.object(forKey: DisplayPreferences.incognitoKey) as? Bool, true)
    }

    func testExportarBorraLoExportadoAnterior() throws {
        let antiguo = try ExportFiles.write(Data("antiguo".utf8), named: "antiguo-\(UUID().uuidString).csv")

        let nuevo = try ExportFiles.write(Data("nuevo".utf8), named: "nuevo-\(UUID().uuidString).csv")

        XCTAssertFalse(FileManager.default.fileExists(atPath: antiguo.path))
        XCTAssertTrue(FileManager.default.fileExists(atPath: nuevo.path))

        let otro = try ExportFiles.write(Data("otro".utf8), named: "otro-\(UUID().uuidString).csv", keeping: true)
        XCTAssertTrue(FileManager.default.fileExists(atPath: nuevo.path), "dos ficheros de la misma exportación")
        XCTAssertTrue(FileManager.default.fileExists(atPath: otro.path))
    }

    func testAlCerrarSesionSeLlamaALaLimpiezaAunqueFalleElServidor() async throws {
        let services = AppServices.demo()
        let llamadas = LlamadasDeLimpieza()
        let suite = "cerrar-sesion-tests"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let session = SessionModel(services: services, clearLocalData: { await llamadas.sumar() }, defaults: defaults)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        let backend = try XCTUnwrap(services.auth as? InMemoryBackend)
        await backend.failCalls("signOut()")

        await session.signOut()

        let total = await llamadas.total
        XCTAssertEqual(total, 1)
        XCTAssertEqual(session.state, .signedOut)
        XCTAssertNotNil(session.signOutError)
    }

    /// Si la respuesta del borrado se pierde, al reintentar la contraseña ya no vale: se comprueba si la cuenta sigue ahí.
    func testBorrarLaCuentaNoDejaNadaAunqueSePierdaLaRespuesta() async throws {
        let suite = "borrar-la-cuenta-tests", clave = "contrasena-de-prueba"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        for existe in [false, true, nil] {
            // Cada vuelta, un dispositivo nuevo: entrar con otra cuenta también limpia (ORC-555).
            defaults.removePersistentDomain(forName: suite)
            let auth = CuentaQueFalla(existe: existe), real = auth.real, llamadas = LlamadasDeLimpieza()
            let services = AppServices(auth: auth, households: real, finance: real, budgets: real, recurring: real, goals: real, creditScores: real,
                                       investments: real, creditCards: real, dashboards: real, loans: real, circles: real, colors: real, isDemo: true)
            let session = SessionModel(services: services, clearLocalData: { await llamadas.sumar() }, defaults: defaults)
            try await session.signUp(SignUpForm(username: "ana", password: clave, passwordConfirmation: clave))
            try await session.createHousehold(name: "Casa")
            guard case .ready(let profile, _) = session.state else { return XCTFail("sin hogar") }
            let abierto = SessionModel.openHouseholdKey(profile.id)
            defaults.set("hogar", forKey: abierto)

            do {
                try await session.deleteAccount(currentPassword: clave)
                XCTAssertEqual(existe, false)
            } catch {
                XCTAssertNotEqual(existe, false)
                XCTAssertEqual(error as? AppError, .wrongCurrentPassword)
            }
            let borrada = existe == false, total = await llamadas.total
            XCTAssertEqual(session.state == .signedOut, borrada)
            XCTAssertEqual(total, borrada ? 1 : 0)
            XCTAssertEqual(defaults.string(forKey: abierto), borrada ? nil : "hogar")
        }
    }

    func testUnAvisoYaProgramadoSeTapaSinPerderLoDemas() throws {
        let aviso = UNMutableNotificationContent()
        aviso.title = "Mañana: Luz"
        aviso.body = "Se cobran 64,20 € el 23 de diciembre."
        aviso.sound = .default
        let tapado = try XCTUnwrap(aviso.hidingAmounts())
        XCTAssertEqual(tapado.title, "Mañana: Luz")
        XCTAssertEqual(tapado.body, "Se cobran •••• € el 23 de diciembre.")
        XCTAssertEqual(tapado.sound, .default)
        XCTAssertNil(tapado.hidingAmounts(), "ya no lleva ninguno")
    }
}
