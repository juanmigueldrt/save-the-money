import UserNotifications
import XCTest
@testable import STMCore
@testable import SaveTheMoney

/// El centro de avisos en memoria: el de verdad pide permiso en la pantalla.
private final class CentroDePrueba: NoticeCenter, @unchecked Sendable {
    private let candado = NSLock()
    private var esperan: [UNNotificationRequest] = [], vistos: [UNNotificationRequest] = []
    /// Dónde se para la petición de permiso, como con el cuadro del sistema abierto, y dónde cada aviso que se añade.
    let permiso: Parada?, alta: Parada?

    init(permiso: Parada? = nil, alta: Parada? = nil) {
        self.permiso = permiso
        self.alta = alta
    }

    var pendientes: [String] { candado.withLock { esperan.map(\.identifier) } }
    var mostrados: [String] { candado.withLock { vistos.map(\.identifier) } }

    func pon(pendientes: [String], mostrados: [String]) {
        candado.withLock {
            esperan = pendientes.map(Self.aviso)
            vistos = mostrados.map(Self.aviso)
        }
    }

    static func aviso(_ id: String) -> UNNotificationRequest {
        let texto = UNMutableNotificationContent()
        texto.title = "Mañana: Gimnasio inventado"
        texto.body = "Se cobran 30,00 €."
        return UNNotificationRequest(identifier: id, content: texto, trigger: UNTimeIntervalNotificationTrigger(timeInterval: 3_600, repeats: false))
    }

    func pendingNotificationRequests() async -> [UNNotificationRequest] { candado.withLock { esperan } }
    func shownRequests() async -> [UNNotificationRequest] { candado.withLock { vistos } }
    func removePendingNotificationRequests(withIdentifiers ids: [String]) { candado.withLock { esperan.removeAll { ids.contains($0.identifier) } } }
    func removeDeliveredNotifications(withIdentifiers ids: [String]) { candado.withLock { vistos.removeAll { ids.contains($0.identifier) } } }
    func requestAuthorization(options: UNAuthorizationOptions) async throws -> Bool {
        await permiso?.pasa()
        return true
    }
    func add(_ request: UNNotificationRequest) async throws {
        await alta?.pasa()
        candado.withLock {
            esperan.removeAll { $0.identifier == request.identifier }
            if request.trigger == nil { vistos.append(request) } else { esperan.append(request) }
        }
    }
}

/// Los hogares del servidor en memoria, con la respuesta del perfil parada cuando se le diga.
private actor HogaresLentos: HouseholdService {
    let real: InMemoryBackend
    private var alLeer: Parada?, alCambiar: Parada?, alUnirse: Parada?
    private var falloAlLeer: AppError?

    init(_ real: InMemoryBackend) { self.real = real }

    /// Solo se para la primera vez, con la respuesta ya leída; con `fallo`, la respuesta es ese error.
    func paraAlLeer(en parada: Parada, fallo: AppError? = nil) {
        alLeer = parada
        falloAlLeer = fallo
    }
    func paraAlCambiar(en parada: Parada) { alCambiar = parada }
    func paraAlUnirse(en parada: Parada) { alUnirse = parada }

    func myProfile() async throws -> Profile {
        let leido = try await real.myProfile()
        if let parada = alLeer {
            alLeer = nil
            let fallo = falloAlLeer
            falloAlLeer = nil
            await parada.pasa()
            if let fallo { throw fallo }
        }
        return leido
    }
    func updateProfile(displayName: String?, theme: AppTheme) async throws -> Profile {
        let hecho = try await real.updateProfile(displayName: displayName, theme: theme)
        let parada = alCambiar
        alCambiar = nil
        await parada?.pasa()
        return hecho
    }
    func households() async throws -> [Household] { try await real.households() }
    func createHousehold(name: String) async throws -> Household { try await real.createHousehold(name: name) }
    func members(of id: UUID) async throws -> [HouseholdMember] { try await real.members(of: id) }
    func pendingInvites(for id: UUID) async throws -> [HouseholdInvite] { try await real.pendingInvites(for: id) }
    func createInvite(for id: UUID) async throws -> HouseholdInvite { try await real.createInvite(for: id) }
    func revokeInvite(_ id: UUID) async throws { try await real.revokeInvite(id) }
    func acceptInvite(_ code: InviteCode) async throws -> Household {
        let hogar = try await real.acceptInvite(code)
        let parada = alUnirse
        alUnirse = nil
        await parada?.pasa()
        return hogar
    }
    func leave(householdId: UUID) async throws { try await real.leave(householdId: householdId) }
    func removeMember(_ userId: UUID, from id: UUID) async throws { try await real.removeMember(userId, from: id) }
    func transferHousehold(_ id: UUID, to userId: UUID) async throws { try await real.transferHousehold(id, to: userId) }
    func removedHouseholds() async throws -> [RemovedHousehold] { try await real.removedHouseholds() }
    func removedHouseholdExport(_ id: UUID) async throws -> RemovedHouseholdExport { try await real.removedHouseholdExport(id) }
    func renameHousehold(_ id: UUID, to name: String) async throws -> Household { try await real.renameHousehold(id, to: name) }
    func setMonthStartDay(_ id: UUID, to day: Int) async throws -> Household { try await real.setMonthStartDay(id, to: day) }
}

/// Cerrar sesión y borrar la cuenta, con la respuesta del servidor parada la primera vez. Como supabase-swift, la sesión del
/// dispositivo ya no está.
private actor SalidaLenta: AuthService {
    let real: InMemoryBackend
    private var parada: Parada?

    init(_ real: InMemoryBackend, en parada: Parada) {
        self.real = real
        self.parada = parada
    }

    func signOut() async throws {
        try await real.signOut()
        await espera()
    }
    private func espera() async {
        let parada = parada
        self.parada = nil
        await parada?.pasa()
    }
    func currentUserId() async -> UUID? { await real.currentUserId() }
    func signUp(username: Username, password: String, displayName: String?) async throws -> UUID {
        try await real.signUp(username: username, password: password, displayName: displayName)
    }
    func signIn(username: Username, password: String) async throws -> UUID { try await real.signIn(username: username, password: password) }
    func changePassword(currentPassword: String, newPassword: String) async throws {
        try await real.changePassword(currentPassword: currentPassword, newPassword: newPassword)
    }
    func deleteAccount(currentPassword: String) async throws {
        try await real.deleteAccount(currentPassword: currentPassword)
        await espera()
    }
    func accountExists() async throws -> Bool { try await real.accountExists() }
}

/// Si el servidor rechaza la sesión, la cuenta no se ha cerrado a propósito: lo suyo espera por si vuelve, pero otra cuenta no
/// lo hereda y sus avisos no salen (ORC-555).
@MainActor
final class CambioDeCuentaTests: XCTestCase {
    private let clave = "contrasena-de-prueba"
    private let avisos = ["stm.recurring.a", "stm.budget.a", "stm.habit.a"]
    private var suite = ""
    private var defaults = UserDefaults.standard
    private var servidor = InMemoryBackend()
    private var centro = CentroDePrueba()
    private var llaves = MemoryAIKeyStore()

    override func setUp() async throws {
        suite = "cambio-de-cuenta-\(UUID().uuidString)"
        defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        servidor = InMemoryBackend()
        centro = CentroDePrueba()
        llaves = MemoryAIKeyStore()
    }

    override func tearDown() async throws {
        defaults.removePersistentDomain(forName: suite)
        ExportFiles.clear()
    }

    /// Una app recién abierta sobre el mismo dispositivo.
    private func abre(hogares: (any HouseholdService)? = nil, auth: (any AuthService)? = nil) -> SessionModel {
        let real = servidor
        var services = AppServices(auth: auth ?? real, households: hogares ?? real, finance: real, budgets: real, recurring: real, goals: real,
                                   creditScores: real, investments: real, creditCards: real, dashboards: real, loans: real, circles: real,
                                   colors: real, isDemo: true)
        services.aiKeys = llaves
        let borra = Limpieza(centro: centro, defaults: defaults)
        return SessionModel(services: services, clearLocalData: { await borra.todo() }, clearVisible: { await borra.loQueSeVe() }, defaults: defaults)
    }

    /// `UserDefaults` vale entre hilos, pero no está marcado así.
    private struct Limpieza: @unchecked Sendable {
        let centro: CentroDePrueba, defaults: UserDefaults
        func todo() async { await LocalAccountData.clear(center: centro, defaults: defaults) }
        func loQueSeVe() async { await LocalAccountData.clearVisible(center: centro) }
    }

    private func crea(_ usuario: String, en session: SessionModel) async throws {
        try await session.signUp(SignUpForm(username: usuario, password: clave, passwordConfirmation: clave))
        if case .needsHousehold = session.state { try await session.createHousehold(name: "Casa de \(usuario)") }
    }

    /// Lo que la app deja en el dispositivo al usarla.
    private func usa() throws -> URL {
        centro.pon(pendientes: avisos, mostrados: ["stm.card.a"])
        defaults.set(false, forKey: LocalReminders.enabledKey)
        defaults.set("daily", forKey: HabitSettings.logReminderKey)
        defaults.set(["stm.budget.a"], forKey: LocalBudgetAlerts.sentKey)
        return try ExportFiles.write(Data("inventado".utf8), named: "movimientos.csv")
    }

    private func rechaza(_ session: SessionModel) async throws {
        // supabase-swift borra la sesión guardada cuando el servidor la rechaza.
        try await servidor.signOut()
        await session.start()
        XCTAssertEqual(session.state, .signedOut)
    }

    private func compruebaQueNoQuedaNada(_ fichero: URL, line: UInt = #line) {
        XCTAssertEqual(centro.pendientes + centro.mostrados, [], line: line)
        for key in LocalAccountData.accountKeys { XCTAssertNil(defaults.object(forKey: key), key, line: line) }
        XCTAssertFalse(FileManager.default.fileExists(atPath: fichero.path), line: line)
    }

    // MARK: Otra cuenta

    func testConLaSesionRechazadaNoSalenSusAvisosNiQuedanExportados() async throws {
        let session = abre()
        try await crea("ana", en: session)
        let fichero = try usa()

        try await rechaza(session)

        XCTAssertEqual(centro.pendientes + centro.mostrados, [])
        XCTAssertFalse(FileManager.default.fileExists(atPath: fichero.path))
        XCTAssertEqual(session.households, [])
        XCTAssertEqual(defaults.string(forKey: HabitSettings.logReminderKey), "daily", "las preferencias esperan por si vuelve")
    }

    /// También si el servidor contesta que no hay sesión con ella aún guardada.
    func testElServidorDiceQueNoHaySesion() async throws {
        let session = abre()
        try await crea("ana", en: session)
        _ = try usa()

        await servidor.failCalls("myProfile()", with: AppError.notSignedIn)
        await session.start()

        XCTAssertEqual(session.state, .signedOut)
        XCTAssertEqual(centro.pendientes + centro.mostrados, [])
    }

    func testSiEntraOtraCuentaNoQuedaNadaDeLaAnterior() async throws {
        let session = abre()
        try await crea("ana", en: session)
        let fichero = try usa()
        try await rechaza(session)

        try await crea("beto", en: session)

        compruebaQueNoQuedaNada(fichero)
    }

    /// La app se cierra justo después del rechazo, antes de enterarse, y se vuelve a abrir.
    func testCerrarLaAppEntreElRechazoYLaOtraCuenta() async throws {
        try await crea("ana", en: abre())
        let fichero = try usa()
        try await servidor.signOut()

        let reabierta = abre()
        await reabierta.start()
        XCTAssertEqual(centro.pendientes + centro.mostrados, [], "nadie ha entrado")
        try await crea("beto", en: reabierta)

        compruebaQueNoQuedaNada(fichero)
    }

    /// La app se cierra con la otra cuenta ya dentro, antes de borrar: al abrirla, borra.
    func testCerrarLaAppConLaOtraCuentaDentroSinHaberBorrado() async throws {
        try await crea("ana", en: abre())
        let fichero = try usa()
        try await servidor.signOut()
        _ = try await servidor.signUp(username: try Username("beto"), password: clave, displayName: nil)

        await abre().start()

        compruebaQueNoQuedaNada(fichero)
    }

    /// La otra cuenta entra sin conexión para cargar su perfil: lo anterior ya se ha ido.
    func testLaOtraCuentaEntraYSePierdeLaConexion() async throws {
        let session = abre()
        try await crea("ana", en: session)
        let fichero = try usa()
        try await rechaza(session)

        await servidor.failCalls("myProfile()")
        try? await session.signUp(SignUpForm(username: "beto", password: clave, passwordConfirmation: clave))

        guard case .offline = session.state else { return XCTFail("\(session.state)") }
        compruebaQueNoQuedaNada(fichero)
    }

    func testElEnlaceQueAbrioLaCuentaAnteriorNoPasaALaOtra() async throws {
        let session = abre(), enlace = try XCTUnwrap(URL(string: "savethemoney://unirse/4K9Q2X"))
        try await crea("ana", en: session)
        session.handle(url: enlace)
        XCTAssertNotNil(session.pendingInvite)
        try await rechaza(session)
        try await crea("beto", en: session)
        XCTAssertNil(session.pendingInvite)

        // El que llega sin haber entrado es de quien entre después.
        try await rechaza(session)
        session.handle(url: enlace)
        try await crea("carla", en: session)
        XCTAssertNotNil(session.pendingInvite)
        // Ya es de Carla.
        try await rechaza(session)
        try await crea("dora", en: session)
        XCTAssertNil(session.pendingInvite)
    }

    func testElEnlaceAbiertoSinConexionEsDeLaCuentaQueEstaba() async throws {
        try await crea("ana", en: abre())
        await servidor.failCalls("myProfile()")
        let session = abre()
        await session.start()
        session.handle(url: try XCTUnwrap(URL(string: "savethemoney://unirse/4K9Q2X")))
        await servidor.clearFailures()

        try await rechaza(session)
        try await crea("beto", en: session)

        XCTAssertNil(session.pendingInvite)
    }

    /// El enlace abre la app y llega con el perfil de Ana aún cargando: es de Ana, acabe como acabe la carga.
    func testElEnlaceQueLlegaMientrasCargaElPerfilEsDeEsaCuenta() async throws {
        for (usuario, fallo) in [("ana", nil), ("eva", AppError.network), ("olga", AppError.notSignedIn)] {
            try await crea(usuario, en: abre())
            let hogares = HogaresLentos(servidor), parada = Parada(), session = abre(hogares: hogares)
            await hogares.paraAlLeer(en: parada, fallo: fallo)
            let carga = Task { await session.start() }
            await parada.llega()
            XCTAssertEqual(session.state, .loading)
            session.handle(url: try XCTUnwrap(URL(string: "savethemoney://unirse/4K9Q2X")))
            await parada.sigue()
            await carga.value
            XCTAssertNotNil(session.pendingInvite, usuario)

            await session.signOut()
            try await crea("beto-\(usuario)", en: session)

            XCTAssertNil(session.pendingInvite, usuario)
            await session.signOut()
        }
    }

    // MARK: La misma cuenta

    func testSiVuelveLaMismaCuentaConservaSusPreferenciasYSusAvisosSeProgramanOtraVez() async throws {
        let session = abre()
        try await crea("ana", en: session)
        guard case .ready(_, let casa) = session.state else { return XCTFail("sin hogar") }
        let cobro = CalendarDay().adding(days: 10)
        let gimnasio = try await servidor.createRecurring(RecurringSeries(householdId: casa.id, name: "Gimnasio inventado",
                                                                          amount: Money(minor: 3_000), startsOn: cobro, remindDaysBefore: 1))
        _ = try usa()
        try await rechaza(session)

        try await session.signIn(username: "ana", password: clave)

        XCTAssertEqual(defaults.string(forKey: HabitSettings.logReminderKey), "daily")
        XCTAssertEqual(defaults.stringArray(forKey: LocalBudgetAlerts.sentKey), ["stm.budget.a"])
        XCTAssertEqual(centro.pendientes, [])
        // Lo que hace la pantalla principal al entrar: cargar los pagos fijos los programa.
        let models = try XCTUnwrap(session.models)
        await PlanningModel(household: casa, recurring: servidor, goals: servidor,
                            reminders: LocalReminders(gate: models.gate, center: centro)).load()
        XCTAssertTrue(centro.pendientes.contains { $0.hasPrefix(ReminderPlanner.id(gimnasio.id, due: cobro)) }, "\(centro.pendientes)")
    }

    func testQuedarseSinConexionNoBorraNada() async throws {
        try await crea("ana", en: abre())
        let fichero = try usa()

        await servidor.failCalls()
        let session = abre()
        await session.start()

        guard case .offline = session.state else { return XCTFail("\(session.state)") }
        XCTAssertEqual(centro.pendientes, avisos)
        XCTAssertEqual(centro.mostrados, ["stm.card.a"])
        XCTAssertEqual(defaults.string(forKey: HabitSettings.logReminderKey), "daily")
        XCTAssertTrue(FileManager.default.fileExists(atPath: fichero.path))
    }

    // MARK: Datos sin dueño apuntado

    /// Se actualiza la app con la sesión abierta: lo guardado es de quien está dentro y no se pierde.
    func testDatosSinDuenoConLaSesionAbiertaSonDeEsaCuenta() async throws {
        try await crea("ana", en: abre())
        _ = try usa()
        defaults.removeObject(forKey: SessionModel.ownerKey)

        let session = abre()
        await session.start()
        XCTAssertEqual(centro.pendientes, avisos)
        XCTAssertEqual(defaults.string(forKey: HabitSettings.logReminderKey), "daily")

        try await rechaza(session)
        try await crea("beto", en: session)
        XCTAssertNil(defaults.object(forKey: HabitSettings.logReminderKey))
    }

    /// Se actualiza con la sesión ya rechazada: no se sabe de quién es, así que no lo hereda nadie.
    func testDatosSinDuenoYSinSesionNoLosHeredaNadie() async throws {
        let fichero = try usa()

        let session = abre()
        await session.start()
        try await crea("beto", en: session)

        compruebaQueNoQuedaNada(fichero)
    }

    /// Con la versión de antes ya había entrado otra cuenta sin borrar: queda el panel abierto de la anterior, que lo delata.
    func testDatosSinDuenoConRastroDeOtraCuentaSeBorran() async throws {
        try await crea("beto", en: abre())
        let fichero = try usa()
        defaults.removeObject(forKey: SessionModel.ownerKey)
        let panel = LocalAccountData.openPanelPrefix + "\(UUID().uuidString).\(UUID().uuidString)"
        defaults.set(UUID().uuidString, forKey: panel)

        await abre().start()

        compruebaQueNoQuedaNada(fichero)
        XCTAssertNil(defaults.object(forKey: panel))
    }

    // MARK: Respuestas tardías

    /// La sesión se rechaza mientras se espera el permiso o mientras se añade un aviso.
    func testLoQueLlegaTardeNoVuelveAProgramarAvisos() async throws {
        let plan = HabitReminderPlanner.logReminders(today: CalendarDay(), hour: 21, weekly: false)
        for enElPermiso in [true, false] {
            let parada = Parada(), usuario = enElPermiso ? "ana" : "eva"
            centro = CentroDePrueba(permiso: enElPermiso ? parada : nil, alta: enElPermiso ? nil : parada)
            let session = abre()
            try await crea(usuario, en: session)
            let gate = try XCTUnwrap(session.models?.gate), avisos = LocalReminders(gate: gate, center: centro)
            let tarde = Task { await avisos.replace(with: plan, prefix: HabitReminderPlanner.prefix) }
            await parada.llega()

            try await rechaza(session)
            await parada.sigue()
            await tarde.value

            XCTAssertEqual(centro.pendientes, [], "enElPermiso: \(enElPermiso)")
        }
    }

    /// Una carga que acaba con otra cuenta dentro no toca los avisos de esa.
    func testUnaCargaTardiaNoQuitaLosAvisosDeLaOtraCuenta() async throws {
        let session = abre()
        try await crea("ana", en: session)
        let gate = try XCTUnwrap(session.models?.gate)
        try await rechaza(session)
        try await crea("beto", en: session)
        centro.pon(pendientes: avisos, mostrados: avisos)

        await LocalReminders(gate: gate, center: centro).replace(with: [], prefix: "stm.recurring.")
        await LocalReminders(gate: gate, center: centro).hideAmounts()

        XCTAssertEqual(centro.pendientes, avisos)
        XCTAssertEqual(centro.mostrados, avisos)
    }

    func testUnAvisoDePresupuestoTardioNiSaleNiSeApunta() async throws {
        let antes = UserDefaults.standard.stringArray(forKey: LocalBudgetAlerts.sentKey)
        defer { UserDefaults.standard.set(antes, forKey: LocalBudgetAlerts.sentKey) }
        let parada = Parada()
        centro = CentroDePrueba(permiso: parada)
        let session = abre()
        try await crea("ana", en: session)
        let gate = try XCTUnwrap(session.models?.gate), alertas = LocalBudgetAlerts(gate: gate, center: centro)
        let id = "stm.budget.tarde-\(UUID().uuidString)"
        let tarde = Task { await alertas.notify([BudgetAlert(id: id, title: "Comida", body: "Llevas 80,00 €.")]) }
        await parada.llega()

        try await rechaza(session)
        await parada.sigue()
        await tarde.value

        XCTAssertEqual(centro.mostrados, [])
        XCTAssertFalse((UserDefaults.standard.stringArray(forKey: LocalBudgetAlerts.sentKey) ?? []).contains(id))
    }

    /// El perfil de la anterior llega, o falla, con la otra dentro: ni la devuelve a la pantalla ni echa a la que ha entrado.
    func testElPerfilDeLaAnteriorLlegaConLaOtraDentro() async throws {
        for (usuario, fallo) in [("ana", nil), ("eva", AppError.notSignedIn), ("olga", AppError.network)] {
            let hogares = HogaresLentos(servidor), session = abre(hogares: hogares), parada = Parada()
            try await crea(usuario, en: session)
            await hogares.paraAlLeer(en: parada, fallo: fallo)
            let tarde = Task { try? await session.refresh() }
            await parada.llega()

            try await rechaza(session)
            try await crea("beto-\(usuario)", en: session)
            let dentro = session.state
            await parada.sigue()
            await tarde.value

            XCTAssertEqual(session.state, dentro, usuario)
        }
    }

    /// «Cerrar sesión» dos veces con la red lenta: la primera respuesta llega con otra cuenta dentro.
    func testUnaSalidaLentaNoEchaALaOtraCuenta() async throws {
        let parada = Parada(), session = abre(auth: SalidaLenta(servidor, en: parada))
        try await crea("ana", en: session)
        let fichero = try usa()
        let lenta = Task { await session.signOut() }
        await parada.llega()
        await session.signOut()
        XCTAssertEqual(session.state, .signedOut)
        compruebaQueNoQuedaNada(fichero)

        try await crea("beto", en: session)
        let dentro = session.state
        centro.pon(pendientes: avisos, mostrados: [])
        await parada.sigue()
        await lenta.value

        XCTAssertEqual(session.state, dentro)
        XCTAssertEqual(centro.pendientes, avisos)
    }

    /// Cerrar sesión, y que antes de acabar la app se entere de que ya no hay: las preferencias tampoco las hereda nadie.
    func testUnaSalidaAMediasTampocoDejaPreferencias() async throws {
        let parada = Parada(), session = abre(auth: SalidaLenta(servidor, en: parada))
        try await crea("ana", en: session)
        let fichero = try usa()
        let lenta = Task { await session.signOut() }
        await parada.llega()
        await session.start()
        try await crea("beto", en: session)
        let dentro = session.state
        await parada.sigue()
        await lenta.value

        compruebaQueNoQuedaNada(fichero)
        XCTAssertEqual(session.state, dentro)
    }

    /// Cerrar sesión es a propósito: aunque quede a medias y vuelva la misma cuenta, sus preferencias no siguen.
    func testUnaSalidaAMediasBorraAunqueVuelvaLaMismaCuenta() async throws {
        let parada = Parada(), session = abre(auth: SalidaLenta(servidor, en: parada))
        try await crea("ana", en: session)
        let fichero = try usa()
        let lenta = Task { await session.signOut() }
        await parada.llega()
        await session.start()
        try await session.signIn(username: "ana", password: clave)
        await parada.sigue()
        await lenta.value

        compruebaQueNoQuedaNada(fichero)
    }

    /// En Mac, otra ventana ve que ya no hay sesión antes de que llegue la respuesta del borrado.
    func testBorrarLaCuentaConRespuestaLentaNoDejaNada() async throws {
        for entraOtra in [false, true] {
            let parada = Parada(), session = abre(auth: SalidaLenta(servidor, en: parada)), usuario = entraOtra ? "eva" : "ana"
            try await crea(usuario, en: session)
            guard case .ready(let perfil, _) = session.state else { return XCTFail("sin hogar") }
            let abierto = SessionModel.openHouseholdKey(perfil.id)
            defaults.set("hogar", forKey: abierto)
            let fichero = try usa()
            let lenta = Task { try? await session.deleteAccount(currentPassword: clave) }
            await parada.llega()
            await session.start()
            XCTAssertEqual(session.state, .signedOut)
            if entraOtra {
                try await crea("beto", en: session)
                defaults.set("weekly", forKey: HabitSettings.logReminderKey)
                session.colors.choose(.chicle)
            }
            let dentro = session.state
            await parada.sigue()
            await lenta.value

            XCTAssertNil(defaults.object(forKey: abierto))
            XCTAssertEqual(session.state, dentro)
            if entraOtra {
                XCTAssertEqual(defaults.string(forKey: HabitSettings.logReminderKey), "weekly", "es de Beto")
                XCTAssertEqual(session.colors.pair, .chicle, "es de Beto")
                // La pareja de colores es de toda la app de pruebas.
                session.colors.signedOut()
            } else {
                compruebaQueNoQuedaNada(fichero)
            }
        }
    }

    /// Ana acepta una invitación y la respuesta llega con Beto dentro: ni le quita su enlace ni le cambia el hogar.
    func testUnirseAUnHogarConRespuestaTardiaNoTocaALaOtraCuenta() async throws {
        let hogares = HogaresLentos(servidor), session = abre(hogares: hogares), parada = Parada()
        try await crea("duena", en: session)
        guard case .ready(_, let casa) = session.state else { return XCTFail("sin hogar") }
        let invitacion = try await servidor.createInvite(for: casa.id)
        let code = try XCTUnwrap(invitacion.inviteCode)
        await session.signOut()
        try await crea("ana", en: session)
        await hogares.paraAlUnirse(en: parada)
        let tarde = Task { try? await session.join(code) }
        await parada.llega()

        try await rechaza(session)
        try await crea("beto", en: session)
        guard case .ready(let beto, _) = session.state else { return XCTFail("sin hogar") }
        session.handle(url: try XCTUnwrap(URL(string: "savethemoney://unirse/4K9Q2X")))
        let suyo = session.pendingInvite
        XCTAssertNotNil(suyo)
        await parada.sigue()
        await tarde.value

        XCTAssertEqual(session.pendingInvite, suyo)
        XCTAssertNil(defaults.object(forKey: SessionModel.openHouseholdKey(beto.id)))
    }

    /// `register` como lo llama la app: con AppKit cada evento es un grupo, y sin grupo abierto `UndoManager` lanza una excepción
    /// que cerraría las pruebas.
    private func apunta(_ undo: UndoCenter, en ventana: UndoManager, perform: @escaping @MainActor () -> Void) {
        ventana.groupsByEvent = false
        ventana.beginUndoGrouping()
        undo.register(on: ventana, perform: perform)
        ventana.endUndoGrouping()
    }

    /// En Mac, el gestor de deshacer es de la ventana y dura más que la sesión.
    func testCommandZNoDeshaceLoDeLaCuentaAnterior() async throws {
        let session = abre(), ventana = UndoManager()
        try await crea("ana", en: session)
        let undo = UndoCenter(gate: try XCTUnwrap(session.models?.gate))
        undo.offer("Gasto inventado") {}
        var pulsado = 0
        apunta(undo, en: ventana) { pulsado += 1 }
        XCTAssertTrue(ventana.canUndo)

        try await rechaza(session)
        XCTAssertFalse(ventana.canUndo)
        // El aviso aún se está yendo de la pantalla y vuelve a apuntarse.
        apunta(undo, en: ventana) { pulsado += 1 }
        ventana.undo()
        XCTAssertEqual(pulsado, 0)
    }

    /// Al abrir otro hogar, ⌘Z no deshace lo del anterior. Lo escrito en un campo sigue, refrescar o cambiar el nombre no quitan
    /// nada y el hogar nuevo tiene su ⌘Z.
    func testCommandZNoDeshaceLoDelHogarAnterior() async throws {
        let session = abre(), ventana = UndoManager(), campo = NSObject()
        try await crea("ana", en: session)
        try await session.createHousehold(name: "Otra casa")
        guard case .ready(_, let abierto) = session.state else { return XCTFail("sin hogar") }
        let otro = try XCTUnwrap(session.households.first { $0.id != abierto.id })
        var escrito = 0, anterior = 0, nuevo = 0
        ventana.groupsByEvent = false
        ventana.beginUndoGrouping()
        ventana.registerUndo(withTarget: campo) { _ in escrito += 1 }
        ventana.endUndoGrouping()
        let undo = UndoCenter(gate: try XCTUnwrap(session.models?.gate))
        undo.offer("Gasto inventado") {}
        apunta(undo, en: ventana) { anterior += 1 }
        try await session.renameHousehold(abierto, to: "Casa nueva")
        try await session.refresh()
        ventana.undo()
        XCTAssertEqual(anterior, 1, "refrescar y cambiar el nombre no lo quitan")
        apunta(undo, en: ventana) { anterior += 1 }

        session.open(otro)
        ventana.undo()
        XCTAssertEqual(anterior, 1, "es del hogar anterior")
        XCTAssertEqual(escrito, 1, "lo escrito en un campo sigue")

        let suyo = UndoCenter(gate: try XCTUnwrap(session.models?.gate))
        suyo.offer("Gasto inventado") {}
        apunta(suyo, en: ventana) { nuevo += 1 }
        ventana.undo()
        XCTAssertEqual(nuevo, 1)
        XCTAssertEqual(anterior, 1)
    }

    // MARK: La IA

    /// Su clave, los dos permisos y con cuál pide.
    private func usaLaIA(_ session: SessionModel) throws -> UUID {
        let cuenta = try XCTUnwrap(session.ai.account)
        _ = llaves.save(IAMuestras.clave(cuenta, permiso: true))
        session.ai.setPermission(true, for: .shared)
        session.ai.choose(.shared)
        XCTAssertFalse(deLaIA(cuenta).isEmpty)
        return cuenta
    }

    private func deLaIA(_ cuenta: UUID) -> [String] {
        defaults.dictionaryRepresentation().keys.filter { $0.hasPrefix(AIModel.defaultsPrefix) && $0.hasSuffix(cuenta.uuidString) }
    }

    private func compruebaQueNoQuedaLaIA(_ cuenta: UUID, _ caso: String = "", line: UInt = #line) {
        XCTAssertNotEqual(llaves.load()?.account, cuenta, caso, line: line)
        XCTAssertEqual(deLaIA(cuenta), [], caso, line: line)
    }

    /// El perfil de la otra no llega a cargarse, así que `AIModel.open` no corre: se borra al entrar.
    func testSiEntraOtraCuentaSinConexionNoQuedaLaIADeLaAnterior() async throws {
        // Sin dueño: lo dejó una versión que no lo apuntaba. Sin apuntar: se instaló la app otra vez y solo sigue lo del Llavero.
        for caso in ["apuntada", "sin-dueno", "sin-apuntar"] {
            let session = abre()
            try await crea("ana-\(caso)", en: session)
            let ana = try usaLaIA(session)
            if caso == "sin-dueno" { defaults.removeObject(forKey: SessionModel.ownerKey) }
            try await rechaza(session)
            XCTAssertEqual(llaves.load()?.account, ana, "espera por si vuelve")
            if caso == "sin-apuntar" { defaults.removePersistentDomain(forName: suite) }

            await servidor.failCalls("myProfile()", with: AppError.network)
            try? await session.signUp(SignUpForm(username: "beto-\(caso)", password: clave, passwordConfirmation: clave))
            guard case .offline = session.state else { return XCTFail("debía quedarse sin conexión") }

            compruebaQueNoQuedaLaIA(ana, caso)
            await servidor.clearFailures()
            await session.signOut()
        }
    }

    /// Si la app se cierra con la respuesta sin llegar, no puede quedar nada. Y la respuesta no toca lo de quien haya entrado.
    func testUnaSalidaLentaNoDejaLaIANiTocaLaDeLaOtraCuenta() async throws {
        let parada = Parada(), session = abre(auth: SalidaLenta(servidor, en: parada))
        try await crea("ana", en: session)
        let ana = try usaLaIA(session)
        let lenta = Task { await session.signOut() }
        await parada.llega()
        compruebaQueNoQuedaLaIA(ana, "sin la respuesta")

        await session.start()
        try await crea("beto", en: session)
        let beto = try usaLaIA(session), suyo = deLaIA(beto).sorted()
        await parada.sigue()
        await lenta.value

        XCTAssertEqual(llaves.load()?.account, beto)
        XCTAssertEqual(deLaIA(beto).sorted(), suyo)
    }

    /// Un rechazo no es cerrar sesión: su clave y lo elegido la esperan, también si vuelve sin conexión.
    func testSiVuelveLaMismaCuentaConservaLaIA() async throws {
        let session = abre()
        try await crea("ana", en: session)
        let ana = try usaLaIA(session)
        try await rechaza(session)
        XCTAssertNil(session.ai.ownKey, "nadie ha entrado")

        await servidor.failCalls("myProfile()", with: AppError.network)
        try? await session.signIn(username: "ana", password: clave)
        XCTAssertEqual(llaves.load()?.account, ana)
        await servidor.clearFailures()
        await session.start()

        XCTAssertEqual(session.ai.ownKey?.ending, "k7Qm")
        XCTAssertTrue(session.ai.hasPermission(.own))
        XCTAssertTrue(session.ai.hasPermission(.shared))
        XCTAssertEqual(session.ai.chosen, .shared)
    }

    func testBorrarLaCuentaNoDejaLaIANiTocaLaDeLaOtraCuenta() async throws {
        for caso in ["enseguida", "lenta", "lenta-y-entra-otra"] {
            let parada = Parada(), session = caso == "enseguida" ? abre() : abre(auth: SalidaLenta(servidor, en: parada))
            try await crea("ana-\(caso)", en: session)
            let ana = try usaLaIA(session)
            let borrado = Task { try? await session.deleteAccount(currentPassword: clave) }
            var beto: UUID?
            if caso != "enseguida" {
                await parada.llega()
                await session.start()
                if caso == "lenta-y-entra-otra" {
                    try await crea("beto", en: session)
                    beto = try usaLaIA(session)
                }
                await parada.sigue()
            }
            await borrado.value

            compruebaQueNoQuedaLaIA(ana, caso)
            XCTAssertEqual(llaves.load()?.account, beto, caso)
            if let beto { XCTAssertFalse(deLaIA(beto).isEmpty, "es de Beto") }
        }
    }

    func testUnCambioDeTemaONombreTardioNoDevuelveALaAnterior() async throws {
        let tema = UserDefaults.standard.string(forKey: SessionModel.themeKey)
        defer { UserDefaults.standard.set(tema, forKey: SessionModel.themeKey) }
        for conTema in [true, false] {
            let hogares = HogaresLentos(servidor), session = abre(hogares: hogares), parada = Parada()
            try await crea(conTema ? "ana" : "eva", en: session)
            await hogares.paraAlCambiar(en: parada)
            let tarde = Task { if conTema { try? await session.setTheme(.dark) } else { try? await session.setDisplayName("Eva") } }
            await parada.llega()

            try await rechaza(session)
            await parada.sigue()
            await tarde.value

            XCTAssertEqual(session.state, .signedOut)
        }
    }

    // MARK: Lo demás que quedaba

    /// Las respuestas del servidor, con importes, se quedaban en la caché de disco del sistema.
    func testSeBorranLasRespuestasGuardadasPorElSistema() async throws {
        let request = URLRequest(url: try XCTUnwrap(URL(string: "https://ejemplo.invalid/rest/v1/transactions")))
        let respuesta = try XCTUnwrap(HTTPURLResponse(url: XCTUnwrap(request.url), statusCode: 200, httpVersion: nil, headerFields: nil))
        URLCache.shared.storeCachedResponse(CachedURLResponse(response: respuesta, data: Data("inventado".utf8)), for: request)
        XCTAssertNotNil(URLCache.shared.cachedResponse(for: request))

        await LocalAccountData.clear(center: centro, defaults: defaults)

        XCTAssertNil(URLCache.shared.cachedResponse(for: request))

        // Al actualizar desde una versión que no apuntaba la cuenta: pueden ser de otra.
        try await crea("ana", en: abre())
        defaults.removeObject(forKey: SessionModel.ownerKey)
        URLCache.shared.storeCachedResponse(CachedURLResponse(response: respuesta, data: Data("inventado".utf8)), for: request)
        XCTAssertNotNil(URLCache.shared.cachedResponse(for: request))

        await abre().start()

        XCTAssertNil(URLCache.shared.cachedResponse(for: request))
    }

    /// Los logos guardados llevan el dominio en el nombre: dicen dónde compra la cuenta.
    func testSeBorranLosLogosDeSusComercios() async throws {
        let carpeta = FileManager.default.temporaryDirectory.appendingPathComponent("logos-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: carpeta, withIntermediateDirectories: true)
        try Data("logo".utf8).write(to: carpeta.appendingPathComponent("comercio.example.png"))

        await LogoCache(folder: carpeta).clear()

        XCTAssertFalse(FileManager.default.fileExists(atPath: carpeta.path))
    }

    /// Cada servicio de logos guarda en su carpeta: se borran las dos, y nada más.
    func testSeBorraTambienLaCarpetaAntiguaDeLogos() async throws {
        let caches = FileManager.default.temporaryDirectory.appendingPathComponent("caches-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: caches) }
        for nombre in ["logos", "logos-logodev", "ajena"] {
            try FileManager.default.createDirectory(at: caches.appendingPathComponent(nombre), withIntermediateDirectories: true)
        }

        await LogoCache(folder: caches.appendingPathComponent("logos-logodev", isDirectory: true)).clear()

        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: caches.path), ["ajena"])
    }

    func testSeBorraLoElegidoEnPresupuestoEInformes() {
        let informes = DailySpendingView.key(UUID())
        defaults.set("flexible", forKey: "budgetMode")
        defaults.set(UUID().uuidString, forKey: informes)

        LocalAccountData.clearPreferences(in: defaults)

        XCTAssertNil(defaults.object(forKey: "budgetMode"))
        XCTAssertNil(defaults.object(forKey: informes))
    }
}
