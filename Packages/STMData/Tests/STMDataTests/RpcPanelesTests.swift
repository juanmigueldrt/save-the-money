import XCTest
import STMCore
@testable import STMData

/// Lo que manda la app a las funciones de los paneles y cómo lee las filas. Las claves salen de
/// `testdata/vectors/rpc_paneles.json`, escrito a mano desde la migración y compartido con Android. Datos inventados.
final class RpcPanelesTests: XCTestCase {
    private struct Function: Decodable { var name: String; var keys: [String] }
    private struct Vectors: Decodable { var functions: [Function]; var widgetKeys: [String] }

    private let seen = "2026-11-01T10:00:00.123456+00:00"
    private let widgets = [DashboardWidget(.totalBalance, .wide),
                           DashboardWidget(kind: "de_otra_version", size: .large, settings: #"{"meta":"g1","orden":2}"#)]
    private var panel: Dashboard { Dashboard(id: panelId, householdId: home, name: " Casa ", position: 2, widgets: widgets, updatedAt: seen) }
    private let panelId = UUID()
    private let home = UUID()

    private func vectors() throws -> Vectors {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("testdata/vectors/rpc_paneles.json")
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        return try decoder.decode(Vectors.self, from: Data(contentsOf: url))
    }

    func testLasClavesSonLosParametrosDeCadaFuncion() throws {
        let expected = Dictionary(uniqueKeysWithValues: try vectors().functions.map { ($0.name, Set($0.keys)) })
        let calls = [try SupabaseBackend.createDashboardCall(panel), SupabaseBackend.renameDashboardCall(panel),
                     try SupabaseBackend.saveDashboardWidgetsCall(panel)]
        XCTAssertEqual(Dictionary(uniqueKeysWithValues: calls.map { ($0.function, Set($0.params.keys)) }), expected)
    }

    func testLasTarjetasVanEnOrdenConSusAjustesTambienLasDesconocidas() throws {
        let call = try SupabaseBackend.saveDashboardWidgetsCall(panel)
        let sent = try XCTUnwrap(call.params["widgets"]?.arrayValue).compactMap(\.objectValue)
        let keys = Set(try vectors().widgetKeys)
        XCTAssertEqual(sent.map { Set($0.keys) }, [keys, keys])
        XCTAssertEqual(sent.map { $0["kind"] }, [.string("total_balance"), .string("de_otra_version")])
        XCTAssertEqual(sent.map { $0["size"] }, [.string("2x1"), .string("2x2")])
        XCTAssertEqual(sent.map { $0["settings"] }, [.object([:]), .object(["meta": .string("g1"), "orden": .integer(2)])])
    }

    func testCambiarElNombreDejaLaPosicionYDevuelveLaVersionTalCual() {
        let params = SupabaseBackend.renameDashboardCall(panel).params
        XCTAssertEqual(params["place"], .null)
        XCTAssertEqual(params["seen"], .string(seen))
        XCTAssertEqual(params["label"], .string("Casa"))
    }

    func testLaFilaDelServidorOrdenaSusTarjetas() throws {
        let row = """
        {"id":"\(panelId)","household_id":"\(home)","name":"Casa","position":2,"updated_at":"\(seen)","dashboard_widgets":[
          {"id":"\(widgets[1].id)","kind":"de_otra_version","size":"2x2","settings":{"orden":2,"meta":"g1"},"position":1},
          {"id":"\(widgets[0].id)","kind":"total_balance","size":"2x1","settings":{},"position":0}]}
        """
        var expected = panel
        expected.name = "Casa"
        XCTAssertEqual(try JSONDecoder().decode(DashboardRow.self, from: Data(row.utf8)).dashboard, expected)
    }

    /// Sin la migración aplicada, el código del servidor llega entero al modelo, que enseña el panel de partida.
    func testSinLaMigracionSeReconoceElFallo() {
        XCTAssertTrue(SupabaseBackend.appError(postgresCode: "PGRST205", message: "").isMissingDashboards)
        XCTAssertTrue(SupabaseBackend.appError(postgresCode: "PGRST202", message: "").isMissingDashboards)
        XCTAssertEqual(SupabaseBackend.appError(postgresCode: "STM05", message: ""), .movementChanged)
    }
}
