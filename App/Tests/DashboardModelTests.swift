import XCTest
import STMCore
@testable import SaveTheMoney

/// El servidor, con los fallos que se le pidan: antes de guardar, o después (se guarda y se pierde la respuesta).
private actor ServidorDePaneles: DashboardService {
    let real: InMemoryBackend
    private(set) var escrituras = 0
    private var falla: AppError?
    private var pierdeRespuesta = false

    init(_ real: InMemoryBackend) { self.real = real }

    func falla(_ error: AppError?) { falla = error }
    func pierdeRespuesta(_ pierde: Bool) { pierdeRespuesta = pierde }

    private func escribe<Output>(_ guardar: () async throws -> Output) async throws -> Output {
        if let falla { throw falla }
        escrituras += 1
        let saved = try await guardar()
        if pierdeRespuesta { throw AppError.network }
        return saved
    }

    func dashboards(in householdId: UUID) async throws -> [Dashboard] {
        if let falla { throw falla }
        return try await real.dashboards(in: householdId)
    }
    func createDashboard(_ dashboard: Dashboard) async throws -> Dashboard { try await escribe { try await real.createDashboard(dashboard) } }
    func renameDashboard(_ dashboard: Dashboard) async throws -> Dashboard { try await escribe { try await real.renameDashboard(dashboard) } }
    func saveDashboardWidgets(_ dashboard: Dashboard) async throws -> Dashboard {
        try await escribe { try await real.saveDashboardWidgets(dashboard) }
    }
    func deleteDashboard(_ dashboardId: UUID) async throws { try await escribe { try await real.deleteDashboard(dashboardId) } }
}

/// Los paneles: editar, deshacer y guardar, también cuando el guardado falla o el servidor aún no tiene las tablas. Las mismas
/// pruebas que `DashboardModelTest` en Android.
@MainActor
final class DashboardModelTests: XCTestCase {
    private var casa = Household(name: "Casa")
    private var servidor = ServidorDePaneles(InMemoryBackend())
    private let otroDispositivo = AppError.movementChanged.text

    override func setUp() async throws {
        let backend = InMemoryBackend()
        _ = try await backend.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        casa = try await backend.createHousehold(name: "Casa")
        servidor = ServidorDePaneles(backend)
    }

    private func modelo() async -> DashboardModel {
        let model = DashboardModel(household: casa, service: servidor)
        await model.load()
        return model
    }

    private func guardados() async throws -> [Dashboard] { try await servidor.real.dashboards(in: casa.id) }
    private func kinds(_ dashboard: Dashboard) -> [String] { dashboard.widgets.map(\.kind) }
    private func ids(_ model: DashboardModel) -> [UUID] { model.current.widgets.map(\.id) }

    func testElPanelDePartidaNoSeGuardaHastaQueCambia() async throws {
        let model = await modelo()
        XCTAssertEqual(model.current.name, "Diario")
        XCTAssertEqual(kinds(model.current), ["total_balance", "payments", "budget", "cards"])
        model.startEditing()
        await model.finishEditing()
        var saved = try await guardados()
        XCTAssertEqual(saved, [], "entrar y salir no es cambiarlo")

        model.startEditing()
        model.move(ids(model)[3], to: 0)
        var writes = await servidor.escrituras
        XCTAssertEqual(writes, 0, "nada se manda hasta «Listo»")
        await model.finishEditing()
        saved = try await guardados()
        XCTAssertEqual(saved.map(kinds), [["cards", "total_balance", "payments", "budget"]])
        XCTAssertNil(model.unsaved)
        writes = await servidor.escrituras
        XCTAssertEqual(writes, 1)
    }

    func testDeshacerVuelvePasoAPaso() async {
        let model = await modelo()
        let before = model.current.widgets
        model.startEditing()
        model.resize(before[0].id, to: .large)
        model.remove(before[1].id)
        model.add(.cards, .small)
        model.move(before[0].id, to: 0)
        XCTAssertEqual(model.current.widgets.count, 4, "moverla a donde está no es un cambio")
        model.undo()
        model.undo()
        XCTAssertEqual(ids(model)[1], before[1].id)
        XCTAssertEqual(model.current.widgets[0].size, .large)
        model.undo()
        XCTAssertEqual(model.current.widgets, before)
        XCTAssertFalse(model.canUndo)
        model.undo()
        await model.finishEditing()
        let writes = await servidor.escrituras
        XCTAssertEqual(writes, 0, "deshecho todo, no hay nada que guardar")
    }

    func testLaPlantillaEntraDeUnaVezYSeDeshaceDeUnaVez() async {
        let model = await modelo()
        await model.create(id: UUID(), name: "Viaje", widgets: [])
        model.startEditing()
        model.fill(DashboardModel.starterWidgets())
        XCTAssertEqual(kinds(model.current), ["total_balance", "payments", "budget", "cards"])
        model.undo()
        XCTAssertEqual(kinds(model.current), [])
        XCTAssertFalse(model.canUndo)
    }

    func testSiElGuardadoFallaSeVeElCambioYDiceQueNoEstaGuardado() async throws {
        let model = await modelo()
        model.startEditing()
        model.remove(ids(model)[1])
        await servidor.falla(.network)
        await model.finishEditing()
        XCTAssertFalse(model.isEditing)
        XCTAssertEqual(kinds(model.current), ["total_balance", "budget", "cards"])
        XCTAssertEqual(model.unsaved?.reason, AppError.network.text)
        var saved = try await guardados()
        XCTAssertEqual(saved, [])

        // Una recarga no lo da por guardado; «Reintentar» lo guarda.
        await servidor.falla(nil)
        await model.load()
        XCTAssertNotNil(model.unsaved)
        await model.retry()
        XCTAssertNil(model.unsaved)
        saved = try await guardados()
        XCTAssertEqual(saved.map(kinds), [["total_balance", "budget", "cards"]])
    }

    func testSinTablasSeUsaElDePartidaYAvisaDeQueNoGuarda() async throws {
        await servidor.falla(.unknown("PGRST205"))
        let model = await modelo()
        XCTAssertEqual(model.status, .missing)
        XCTAssertTrue(model.canEdit)
        model.startEditing()
        model.remove(ids(model)[0])
        await model.finishEditing()
        XCTAssertEqual(model.unsaved?.reason, DashboardModel.notAvailable)
        let created = await model.create(id: UUID(), name: "Viaje", widgets: [])
        XCTAssertFalse(created)
        XCTAssertEqual(model.error, DashboardModel.notAvailable)
        let renamed = await model.rename(model.current.id, to: "Otro")
        XCTAssertFalse(renamed)
        XCTAssertEqual(model.all.map(\.name), ["Diario"])

        // La migración llega: el mismo cambio se guarda.
        await servidor.falla(nil)
        await model.retry()
        XCTAssertNil(model.unsaved)
        let saved = try await guardados()
        XCTAssertEqual(saved.map(kinds), [["payments", "budget", "cards"]])
    }

    func testSiNoSePuedenLeerNoSeEditaElDePartida() async {
        await servidor.falla(.network)
        let model = await modelo()
        XCTAssertEqual(model.status, .failed)
        XCTAssertEqual(model.loadError, AppError.network.text)
        model.startEditing()
        XCTAssertFalse(model.isEditing)
    }

    /// Una lectura cancelada (la pantalla se cerró) no es un fallo que enseñar.
    func testUnaLecturaCanceladaNoCambiaNada() async {
        await servidor.real.failCalls("dashboards(in:)", with: CancellationError())
        let model = await modelo()
        XCTAssertEqual(model.status, .loading)
        XCTAssertNil(model.loadError)
    }

    func testSiOtroDispositivoGuardoAntesRecargaYAvisa() async throws {
        _ = try await servidor.real.createDashboard(Dashboard(householdId: casa.id, name: "Casa", widgets: DashboardModel.starterWidgets()))
        let model = await modelo()
        model.startEditing()
        model.remove(ids(model)[0])
        // El otro cambia el tamaño de todas.
        let list = try await guardados()
        var other = try XCTUnwrap(list.first)
        other.widgets = other.widgets.map { DashboardWidget(id: $0.id, kind: $0.kind, size: .large) }
        _ = try await servidor.real.saveDashboardWidgets(other)
        await model.finishEditing()
        XCTAssertEqual(model.notice, otroDispositivo)
        XCTAssertNil(model.unsaved)
        let saved = try await guardados()
        XCTAssertEqual(model.all, saved, "se ve lo del servidor, sin pisarlo")
        XCTAssertEqual(model.current.widgets.count, 4)
    }

    /// Se guardó y se perdió la respuesta: al reintentar no es un choque con otro dispositivo ni crea otro panel.
    func testUnaRespuestaPerdidaNoDuplicaNiDaFalsoAviso() async throws {
        let model = await modelo()
        model.startEditing()
        model.remove(ids(model)[0])
        await servidor.pierdeRespuesta(true)
        await model.finishEditing()
        XCTAssertNotNil(model.unsaved)
        // Antes de reintentar cambia otra cosa: el alta repetida no toca las tarjetas, pero tiene que quedar lo último.
        await servidor.pierdeRespuesta(false)
        model.startEditing()
        model.remove(ids(model)[0])
        await model.finishEditing()
        var saved = try await guardados()
        XCTAssertEqual(saved.map(kinds), [["budget", "cards"]])
        XCTAssertNil(model.unsaved)

        model.startEditing()
        model.add(.budget)
        await servidor.pierdeRespuesta(true)
        await model.finishEditing()
        await servidor.pierdeRespuesta(false)
        await model.retry()
        XCTAssertNil(model.notice)
        XCTAssertNil(model.unsaved)
        saved = try await guardados()
        XCTAssertEqual(saved.map(kinds), [["budget", "cards", "budget"]])
    }

    func testSiYaHayPanelesDeOtroDispositivoElDePartidaNoSeSuma() async throws {
        let model = await modelo()
        model.startEditing()
        model.remove(ids(model)[0])
        _ = try await servidor.real.createDashboard(Dashboard(householdId: casa.id, name: "Del Mac"))
        await model.load()
        await model.finishEditing()
        XCTAssertEqual(model.notice, otroDispositivo)
        XCTAssertEqual(model.all.map(\.name), ["Del Mac"])
        let saved = try await guardados()
        XCTAssertEqual(saved.count, 1)
    }

    /// Los dos se abrieron antes de que hubiera ninguno: el segundo en guardar no crea otro «Diario».
    func testDosDispositivosNoCreanDosDiarios() async throws {
        let first = await modelo(), second = await modelo()
        for model in [first, second] {
            model.startEditing()
            model.remove(ids(model)[0])
            await model.finishEditing()
        }
        XCTAssertNil(first.notice)
        XCTAssertEqual(second.notice, otroDispositivo)
        let saved = try await guardados()
        XCTAssertEqual(saved.count, 1)
        XCTAssertEqual(second.all, saved)
    }

    /// Sin poder mirar si ya hay alguno, no lo crea.
    func testSinPoderMirarNoCreaElDePartida() async throws {
        let model = await modelo()
        model.startEditing()
        model.remove(ids(model)[0])
        await servidor.real.failCalls("dashboards(in:)")
        await model.finishEditing()
        XCTAssertEqual(model.unsaved?.reason, AppError.network.text)
        await servidor.real.clearFailures()
        let saved = try await guardados()
        XCTAssertEqual(saved, [])
        await model.retry()
        XCTAssertNil(model.unsaved)
    }

    func testCrearUnoConPanelesDeOtroDispositivoNoSumaElDePartida() async throws {
        let model = await modelo()
        _ = try await servidor.real.createDashboard(Dashboard(householdId: casa.id, name: "Del Mac"))
        let created = await model.create(id: UUID(), name: "Viaje", widgets: [])
        XCTAssertTrue(created)
        let saved = try await guardados()
        XCTAssertEqual(saved.map(\.name), ["Del Mac", "Viaje"])
    }

    func testSiLoSinGuardarYaNoTieneDondeVerseLoDice() async throws {
        let model = await modelo()
        model.startEditing()
        model.remove(ids(model)[0])
        await servidor.falla(.network)
        await model.finishEditing()
        XCTAssertNotNil(model.unsaved)
        await servidor.falla(nil)
        _ = try await servidor.real.createDashboard(Dashboard(householdId: casa.id, name: "Del Mac"))
        await model.load()
        XCTAssertEqual(model.current.name, "Del Mac")
        XCTAssertNil(model.unsaved)
        XCTAssertEqual(model.notice, DashboardModel.lostChanges)
        // Una vez dicho, no se repite.
        model.notice = nil
        await model.load()
        XCTAssertNil(model.notice)
    }

    func testAlSalirDeLaAppGuardaComoListo() async throws {
        let model = await modelo()
        await model.saveOnLeave()
        var saved = try await guardados()
        XCTAssertEqual(saved, [], "sin editar no guarda nada")
        model.startEditing()
        model.remove(ids(model)[1])
        await model.saveOnLeave()
        XCTAssertFalse(model.isEditing)
        saved = try await guardados()
        XCTAssertEqual(saved.map(kinds), [["total_balance", "budget", "cards"]])

        // Lo que ya se estaba guardando, como un cambio del menú de Mac, también se espera.
        model.startEditing()
        model.remove(ids(model)[0])
        let changed = try XCTUnwrap(model.closeDraft())
        let save = Task { await model.retry(changed) }
        await Task.yield()
        await model.saveOnLeave()
        saved = try await guardados()
        XCTAssertEqual(saved.map(kinds), [["budget", "cards"]])
        await save.value
    }

    func testBorrarElAbiertoAbreElPrimeroYNoTocaLosDemas() async throws {
        let defaults = try XCTUnwrap(UserDefaults(suiteName: "paneles-borrar"))
        defer { defaults.removePersistentDomain(forName: "paneles-borrar") }
        let model = DashboardModel(household: casa, service: servidor, openKey: "abierto", defaults: defaults)
        await model.load()
        for name in ["Viaje", "Casa"] { await model.create(id: UUID(), name: name, widgets: DashboardModel.starterWidgets()) }
        let panels = model.all
        var deleted = await model.delete(panels[1].id)
        XCTAssertTrue(deleted)
        XCTAssertEqual(model.current.name, "Casa", "borrar otro no cambia el que se ve")
        deleted = await model.delete(panels[2].id)
        XCTAssertTrue(deleted)
        XCTAssertEqual(model.current.name, "Diario")
        XCTAssertEqual(defaults.string(forKey: "abierto"), panels[0].id.uuidString)
        let saved = try await guardados()
        XCTAssertEqual(saved, [panels[0]])
    }

    func testElUltimoPanelNoSeBorra() async throws {
        let model = await modelo()
        var deleted = await model.delete(model.current.id)
        XCTAssertFalse(deleted, "el de partida")
        await model.rename(model.current.id, to: "Casa")
        deleted = await model.delete(model.current.id)
        XCTAssertFalse(deleted)
        XCTAssertEqual(model.error, "Es el único que tienes.")
        let saved = try await guardados()
        XCTAssertEqual(saved.map(\.name), ["Casa"])
    }

    /// Se borró y se perdió la respuesta: sigue ahí hasta que se sabe, y repetirlo no falla.
    func testSiBorrarFallaSigueAhiYSePuedeRepetir() async throws {
        let model = await modelo()
        let id = UUID()
        await model.create(id: id, name: "Viaje", widgets: [])
        await servidor.falla(.network)
        var deleted = await model.delete(id)
        XCTAssertFalse(deleted)
        XCTAssertEqual(model.error, AppError.network.text)
        XCTAssertEqual(model.current.name, "Viaje")
        await servidor.falla(nil)
        await servidor.pierdeRespuesta(true)
        deleted = await model.delete(id)
        XCTAssertFalse(deleted)
        await servidor.pierdeRespuesta(false)
        deleted = await model.delete(id)
        XCTAssertTrue(deleted)
        XCTAssertEqual(model.all.map(\.name), ["Diario"])
    }

    /// «Quitar del panel» en Mac, sin entrar en la edición: «Deshacer» la devuelve con sus ajustes y a su sitio.
    func testDevolverUnaTarjetaQuitada() async throws {
        let goal = DashboardWidget(kind: "cards", size: .small, settings: #"{"meta":"g1"}"#)
        let widgets = [DashboardWidget(.budget, .wide), DashboardWidget(kind: "de_otra_version", size: .large), goal, DashboardWidget(.payments, .large)]
        _ = try await servidor.real.createDashboard(Dashboard(householdId: casa.id, name: "Casa", widgets: widgets))
        let model = await modelo()
        model.startEditing()
        model.remove(goal.id)
        let removal = try XCTUnwrap(model.closeDraft())
        let save = Task { await model.retry(removal) }
        // Sin esperar a que se guarde: el segundo cambio va detrás.
        model.startEditing()
        model.restore(goal, at: 2)
        model.restore(goal, at: 0)
        if let changed = model.closeDraft() { await model.retry(changed) }
        await save.value
        XCTAssertEqual(model.current.widgets, widgets, "devolverla dos veces no la repite")
        XCTAssertNil(model.unsaved)
        XCTAssertNil(model.notice)
        let saved = try await guardados()
        XCTAssertEqual(saved.map(\.widgets), [widgets])
    }

    func testCrearGuardaAntesElDePartidaYCopiaConIdsNuevos() async throws {
        let defaults = try XCTUnwrap(UserDefaults(suiteName: "paneles-tests"))
        defer { defaults.removePersistentDomain(forName: "paneles-tests") }
        let model = DashboardModel(household: casa, service: servidor, openKey: "abierto", defaults: defaults)
        await model.load()
        let id = UUID()
        let created = await model.create(id: id, name: " Viaje ", widgets: model.current.widgets)
        XCTAssertTrue(created)
        XCTAssertEqual(model.all.map(\.name), ["Diario", "Viaje"])
        XCTAssertEqual(model.current.id, id)
        let saved = try await guardados()
        XCTAssertEqual(saved.map(\.widgets.count), [4, 4], "copiar no le quita las tarjetas al otro")
        XCTAssertEqual(kinds(saved[0]), kinds(saved[1]))
        XCTAssertTrue(Set(saved[0].widgets.map(\.id)).isDisjoint(with: saved[1].widgets.map(\.id)))
        XCTAssertEqual(saved.map(\.position), [0, 1])
        // Otro arranque abre el mismo.
        let again = DashboardModel(household: casa, service: servidor, openKey: "abierto", defaults: defaults)
        await again.load()
        XCTAssertEqual(again.current.name, "Viaje")
    }

    func testRepetirCrearNoHaceDos() async throws {
        let model = await modelo()
        let id = UUID()
        await servidor.pierdeRespuesta(true)
        let first = await model.create(id: id, name: "Viaje", widgets: [])
        XCTAssertFalse(first)
        XCTAssertEqual(model.error, AppError.network.text)
        await servidor.pierdeRespuesta(false)
        let second = await model.create(id: id, name: "Viaje", widgets: [DashboardWidget(.cards, .small)])
        XCTAssertTrue(second)
        let saved = try await guardados()
        XCTAssertEqual(saved.map(\.name), ["Diario", "Viaje"])
        XCTAssertEqual(kinds(model.current), ["cards"])
    }

    func testPasarAOtroPanelLaMueveYGuardaLoEditado() async throws {
        let model = await modelo()
        let casaId = UUID()
        await model.create(id: casaId, name: "Casa", widgets: [])
        let diario = model.all[0]
        model.open(diario.id)
        model.startEditing()
        model.resize(diario.widgets[0].id, to: .large)
        let moved = await model.moveWidget(diario.widgets[1].id, toPanel: casaId)
        XCTAssertTrue(moved)
        XCTAssertTrue(model.isEditing, "sigue editando")
        XCTAssertFalse(model.canUndo, "lo pasado no se deshace a medias")
        XCTAssertEqual(kinds(model.current), ["total_balance", "budget", "cards"])
        var saved = try await guardados()
        XCTAssertEqual(saved[0].widgets[0].size, .large)
        XCTAssertEqual(saved[1].widgets.map(\.id), [diario.widgets[1].id])
        // La versión del de origen cambió en el servidor: el siguiente guardado entra igual.
        model.remove(ids(model)[0])
        await model.finishEditing()
        XCTAssertNil(model.notice)
        XCTAssertNil(model.unsaved)
        saved = try await guardados()
        XCTAssertEqual(saved[0].widgets.count, 2)
    }

    func testSiPasarDePanelFallaLaTarjetaSigueDondeEstaba() async {
        let model = await modelo()
        let casaId = UUID()
        await model.create(id: casaId, name: "Casa", widgets: [])
        model.open(model.all[0].id)
        model.startEditing()
        await servidor.falla(.network)
        let moved = await model.moveWidget(ids(model)[0], toPanel: casaId)
        XCTAssertFalse(moved)
        XCTAssertEqual(model.error, AppError.network.text)
        XCTAssertEqual(model.current.widgets.count, 4)
        XCTAssertTrue(model.isEditing)
    }

    func testCambiarElNombre() async throws {
        let model = await modelo()
        await model.rename(model.current.id, to: "Día a día")
        let saved = try await guardados()
        XCTAssertEqual(saved.map(\.name), ["Día a día"])
        await model.rename(model.current.id, to: "Casa")
        XCTAssertEqual(model.current.name, "Casa")
        let blank = await model.rename(model.current.id, to: " ")
        XCTAssertFalse(blank)
        XCTAssertEqual(model.error, "Ponle un nombre al panel.")
        await servidor.falla(.network)
        await model.rename(model.current.id, to: "Otro")
        XCTAssertEqual(model.current.name, "Casa", "sin guardar no se enseña")
    }

    /// Un cambio sin guardar sigue ahí tras cambiar el nombre, y se guarda sobre la versión nueva.
    func testElNombreNoSeLlevaPorDelanteLoSinGuardar() async throws {
        let model = await modelo()
        await model.rename(model.current.id, to: "Casa")
        model.startEditing()
        model.remove(ids(model)[0])
        await servidor.falla(.network)
        await model.finishEditing()
        await servidor.falla(nil)
        await model.rename(model.current.id, to: "Hogar")
        XCTAssertNotNil(model.unsaved)
        await model.retry()
        XCTAssertNil(model.unsaved)
        XCTAssertNil(model.notice)
        let saved = try await guardados()
        XCTAssertEqual(saved.map(\.name), ["Hogar"])
        XCTAssertEqual(saved.map(\.widgets.count), [3])
    }

    func testLoQueNoConoceSeConservaAlGuardar() async throws {
        let rare = DashboardWidget(kind: "de_otra_version", size: .large, settings: #"{"meta":"g1"}"#)
        _ = try await servidor.real.createDashboard(
            Dashboard(householdId: casa.id, name: "Casa", widgets: [rare] + DashboardModel.starterWidgets()))
        let model = await modelo()
        model.startEditing()
        XCTAssertEqual(model.current.visible.count, 4)
        model.move(model.current.visible[3].id, to: 0)
        await model.finishEditing()
        let saved = try await guardados()
        XCTAssertEqual(saved.map(kinds), [["de_otra_version", "cards", "total_balance", "payments", "budget"]])
        XCTAssertEqual(saved.first?.widgets.first, rare)
    }

    func testUnPanelLlenoNoAdmiteMas() async {
        let model = await modelo()
        model.startEditing()
        for _ in 0..<46 { XCTAssertTrue(model.add(.cards)) }
        XCTAssertFalse(model.add(.cards))
        XCTAssertEqual(model.current.widgets.count, 50)
    }

    /// La luz lima (A18) señala la tarjeta nueva, y solo si se ha añadido: con el panel lleno no señala la última que ya había.
    func testAnadirDesdeLaHojaSenalaSoloLaNueva() async {
        let model = await modelo()
        model.startEditing()
        let nueva = model.addCard(.cards, at: nil)
        XCTAssertNotNil(nueva)
        XCTAssertEqual(nueva, model.current.visible.last?.id)
        XCTAssertNil(model.addCard(.cards, at: 1), "Soltada en un puesto, no se baja a enseñarla")
        while model.add(.cards) {}
        XCTAssertNil(model.notice)
        XCTAssertNil(model.addCard(.cards, at: nil), "No cabe: no hay ninguna que señalar")
        XCTAssertEqual(model.notice, Dashboard.Issue.tooManyWidgets.text)
        XCTAssertEqual(model.current.widgets.count, 50)
    }

    /// Soltar una de la biblioteca de Mac: cae en su puesto entre las que se ven y es un solo paso de «Deshacer».
    func testAnadirEnUnPuesto() async {
        let model = await modelo()
        model.startEditing()
        model.add(.cards, at: 1)
        XCTAssertEqual(kinds(model.current), ["total_balance", "cards", "payments", "budget", "cards"])
        model.undo()
        XCTAssertFalse(model.canUndo)
        XCTAssertEqual(model.current.widgets.count, 4)
    }

    /// Los atajos de Mac cambian sin entrar en la edición: varios seguidos no se pisan aunque el primero no haya acabado.
    func testCambiosSeguidosSinEsperarSeGuardanTodos() async throws {
        let model = await modelo()
        let first = ids(model)[0]
        var saves: [Task<Void, Never>] = []
        for index in [1, 2, 1] {
            model.startEditing()
            model.move(first, to: index)
            let changed = try XCTUnwrap(model.closeDraft())
            XCTAssertFalse(model.isEditing)
            saves.append(Task { await model.retry(changed) })
        }
        for save in saves { await save.value }
        XCTAssertNil(model.unsaved)
        XCTAssertNil(model.notice)
        let saved = try await guardados()
        XCTAssertEqual(saved.map(kinds), [["payments", "total_balance", "budget", "cards"]])
    }
}
