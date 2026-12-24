import XCTest
@testable import STMCore

/// Las reglas de los paneles: la rejilla (con los casos de `testdata/vectors/dashboard_grid.json`, compartidos con
/// Android) y el servicio en memoria, que imita las funciones del servidor. Datos inventados.
final class DashboardTests: XCTestCase {
    private struct Place: Decodable { var name: String; var columns: Int; var sizes: [WidgetSize]; var cells: [[Int]] }
    private struct Move: Decodable { var name: String; var order: [String]; var id: String; var to: Int; var result: [String] }
    private struct Vectors: Decodable { var place: [Place]; var move: [Move] }

    private func vectors() throws -> Vectors {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("testdata/vectors/dashboard_grid.json")
        return try JSONDecoder().decode(Vectors.self, from: Data(contentsOf: url))
    }

    // MARK: Rejilla

    func testColocaPorOrden() throws {
        let cases = try vectors().place
        XCTAssertFalse(cases.isEmpty)
        for v in cases {
            let cells = v.cells.map { GridCell(column: $0[0], row: $0[1], columns: $0[2], rows: $0[3]) }
            XCTAssertEqual(DashboardGrid.place(v.sizes, columns: v.columns), cells, v.name)
        }
    }

    func testMueveEntreLasQueSeVen() throws {
        let cases = try vectors().move
        XCTAssertFalse(cases.isEmpty)
        for v in cases {
            let ids = Dictionary(uniqueKeysWithValues: Set(v.order + [v.id]).map { ($0, UUID()) })
            let widgets = try v.order.map { key in
                DashboardWidget(id: try XCTUnwrap(ids[key]), kind: key.hasPrefix("?") ? "de_otra_version" : "cards", size: .small)
            }
            let moved = DashboardGrid.move(widgets, try XCTUnwrap(ids[v.id]), to: v.to)
            XCTAssertEqual(moved.map(\.id), v.result.compactMap { ids[$0] }, v.name)
        }
    }

    /// Ninguna combinación pisa otra tarjeta ni se adelanta a la anterior.
    func testNuncaSeSolapanNiSeAdelantan() {
        let sizes = WidgetSize.allCases
        for n in 0..<243 {
            let list = [1, 3, 9, 27, 81].map { sizes[n / $0 % 3] }
            for columns in 1...6 {
                let cells = DashboardGrid.place(list, columns: columns)
                let taken = cells.flatMap { cell in
                    (0..<cell.rows).flatMap { row in (0..<cell.columns).map { (cell.row + row) * columns + cell.column + $0 } }
                }
                XCTAssertEqual(taken.count, Set(taken).count, "\(list) en \(columns)")
                let starts = cells.map { $0.row * columns + $0.column }
                XCTAssertEqual(starts, starts.sorted(), "\(list) en \(columns)")
            }
        }
    }

    func testCambiarDeTamanoYQuitarNoTocanLasDemas() {
        let list = [DashboardWidget(.cards, .small), DashboardWidget(kind: "de_otra_version", size: .small), DashboardWidget(.budget, .small)]
        XCTAssertEqual(DashboardGrid.resize(list, list[2].id, to: .large).map(\.size), [.small, .small, .large])
        XCTAssertEqual(DashboardGrid.remove(list, list[0].id), Array(list[1...]))
    }

    func testElNombreVaDeUnaA24Letras() {
        XCTAssertEqual(Dashboard.nameIssue("   "), .nameMissing)
        XCTAssertNil(Dashboard.nameIssue("  " + String(repeating: "ñ", count: 24) + " "))
        XCTAssertEqual(Dashboard.nameIssue(String(repeating: "a", count: 25)), .nameTooLong)
        XCTAssertNil(Dashboard.nameIssue(String(repeating: "🏠", count: 24)))
        // Una sola letra en pantalla, pero siete puntos de código para el servidor.
        XCTAssertEqual(Dashboard.nameIssue(String(repeating: "👨‍👩‍👧‍👦", count: 4)), .nameTooLong)
        let full = Dashboard(householdId: UUID(), name: "Casa", widgets: (0..<51).map { _ in DashboardWidget(.cards, .small) })
        XCTAssertEqual(full.issue, .tooManyWidgets)
    }

    func testFaltanLasTablasSoloConSusCodigos() {
        for code in ["PGRST205", "PGRST202", "42P01", "42883"] { XCTAssertTrue(AppError.unknown(code).isMissingOnServer, code) }
        XCTAssertFalse(AppError.unknown("42501").isMissingOnServer)
        XCTAssertFalse(AppError.network.isMissingOnServer)
    }

    // MARK: Servicio en memoria

    private func home() async throws -> (backend: InMemoryBackend, id: UUID) {
        let backend = InMemoryBackend()
        _ = try await backend.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        return (backend, try await backend.createHousehold(name: "Casa de prueba").id)
    }

    private func assertThrows(_ expected: AppError, _ operation: () async throws -> Void) async {
        do {
            try await operation()
            XCTFail("debería fallar con \(expected)")
        } catch {
            XCTAssertEqual(error as? AppError, expected)
        }
    }

    func testRepetirElAltaDevuelveLoGuardadoSinTocarSusTarjetas() async throws {
        let (backend, home) = try await home()
        let panel = Dashboard(householdId: home, name: " Diario ", widgets: [DashboardWidget(.budget, .wide)])
        let first = try await backend.createDashboard(panel)
        XCTAssertEqual(first.name, "Diario")
        var again = panel
        again.widgets = []
        let second = try await backend.createDashboard(again)
        XCTAssertEqual(second, first)
        again.name = "Otro"
        await assertThrows(.invalidInput(TransferDraft.storedWithOtherData)) { _ = try await backend.createDashboard(again) }
        await assertThrows(.validation(.dashboard(.nameMissing))) {
            _ = try await backend.createDashboard(Dashboard(householdId: home, name: " "))
        }
    }

    func testUnaVersionAntiguaNoSeGuarda() async throws {
        let (backend, home) = try await home()
        let read = try await backend.createDashboard(Dashboard(householdId: home, name: "Diario"))
        var renamed = read
        renamed.name = "Casa"
        let saved = try await backend.renameDashboard(renamed)
        XCTAssertNotEqual(saved.updatedAt, read.updatedAt)
        await assertThrows(.movementChanged) { _ = try await backend.saveDashboardWidgets(read) }
        await assertThrows(.movementChanged) { _ = try await backend.renameDashboard(Dashboard(householdId: home, name: "Nadie")) }
    }

    func testPasarUnaTarjetaLaQuitaDelOtroPanelYCambiaSuVersion() async throws {
        let (backend, home) = try await home()
        let widget = DashboardWidget(.cards, .small)
        let from = try await backend.createDashboard(Dashboard(householdId: home, name: "Diario", position: 1, widgets: [widget]))
        var target = try await backend.createDashboard(Dashboard(householdId: home, name: "Casa", position: 0))
        target.widgets = [widget]
        _ = try await backend.saveDashboardWidgets(target)
        let list = try await backend.dashboards(in: home)
        XCTAssertEqual(list.map(\.name), ["Casa", "Diario"], "por posición")
        XCTAssertEqual(list.map(\.widgets.count), [1, 0])
        XCTAssertNotEqual(list[1].updatedAt, from.updatedAt)
    }

    func testBorrarSoloQuitaElPropioYRepetirloNoFalla() async throws {
        let (backend, home) = try await home()
        let invite = try await backend.createInvite(for: home)
        let mine = try await backend.createDashboard(Dashboard(householdId: home, name: "Diario"))
        let other = try await backend.createDashboard(Dashboard(householdId: home, name: "Casa", position: 1))
        try await backend.signOut()
        _ = try await backend.signUp(username: Username("bruno"), password: "contrasena-de-prueba", displayName: nil)
        _ = try await backend.acceptInvite(XCTUnwrap(invite.inviteCode))
        try await backend.deleteDashboard(mine.id)
        try await backend.signOut()
        _ = try await backend.signIn(username: Username("ana"), password: "contrasena-de-prueba")
        var list = try await backend.dashboards(in: home)
        XCTAssertEqual(list, [mine, other], "el de otra persona no se borra")
        try await backend.deleteDashboard(mine.id)
        try await backend.deleteDashboard(mine.id)
        list = try await backend.dashboards(in: home)
        XCTAssertEqual(list, [other])
    }

    /// Nadie ve los paneles de otro miembro; «Empezar de cero» los deja y salir del hogar se los lleva.
    func testSonDeCadaPersonaYSeVanAlSalir() async throws {
        let (backend, home) = try await home()
        let invite = try await backend.createInvite(for: home)
        _ = try await backend.createDashboard(Dashboard(householdId: home, name: "De Ana"))
        try await backend.signOut()
        _ = try await backend.signUp(username: Username("bruno"), password: "contrasena-de-prueba", displayName: nil)
        _ = try await backend.acceptInvite(XCTUnwrap(invite.inviteCode))
        var list = try await backend.dashboards(in: home)
        XCTAssertEqual(list, [])
        _ = try await backend.createDashboard(Dashboard(householdId: home, name: "De Bruno"))
        try await backend.resetHousehold(home)
        list = try await backend.dashboards(in: home)
        XCTAssertEqual(list.map(\.name), ["De Bruno"])
        try await backend.leave(householdId: home)
        let left = await backend.dashboardList
        XCTAssertEqual(left.map(\.name), ["De Ana"])
        try await backend.signOut()
        _ = try await backend.signIn(username: Username("ana"), password: "contrasena-de-prueba")
        try await backend.deleteAccount(currentPassword: "contrasena-de-prueba")
        let none = await backend.dashboardList
        XCTAssertEqual(none, [])
    }
}
