import XCTest
import STMCore
import Supabase
@testable import STMData

/// Lo que manda la app a las funciones de las juntas y cómo lee las filas. Las claves salen de `testdata/vectors/rpc_juntas.json`,
/// escrito a mano desde la migración y compartido con Android. Datos inventados.
final class RpcJuntasTests: XCTestCase {
    private struct Function: Decodable { var name: String; var keys: [String] }
    private struct Vectors: Decodable { var functions: [Function] }

    private let seen = "2026-11-01T10:00:00.123456+00:00"
    private let id = UUID(), home = UUID()

    private func circle() throws -> SavingsCircle {
        SavingsCircle(id: id, householdId: home, name: " Oficina ", kind: .rotating, cadence: .fortnight,
                      startsOn: try XCTUnwrap(CalendarDay(iso: "2026-10-05")), contribution: Money(minor: 5_000), turns: [" Nora ", "Tú"], myTurn: 2,
                      note: "  ", updatedAt: seen)
    }

    func testLasClavesSonLosParametrosDeCadaFuncion() throws {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("testdata/vectors/rpc_juntas.json")
        let functions = try JSONDecoder().decode(Vectors.self, from: Data(contentsOf: url)).functions
        let expected = Dictionary(uniqueKeysWithValues: functions.map { ($0.name, Set($0.keys)) })
        let put = CircleContribution(householdId: home, circleId: id, amount: Money(minor: 5_000), madeOn: try circle().startsOn)
        let calls = [SupabaseBackend.createSavingsCircleCall(try circle()), SupabaseBackend.updateSavingsCircleCall(try circle()),
                     SupabaseBackend.createCircleContributionCall(put)]
        XCTAssertEqual(Dictionary(uniqueKeysWithValues: calls.map { ($0.function, Set($0.params.keys)) }), expected)
    }

    func testMandaLimpioYConLosNulos() throws {
        let params = SupabaseBackend.updateSavingsCircleCall(try circle()).params
        XCTAssertEqual(params["seen"], .string(seen))
        XCTAssertEqual(params["label"], .string("Oficina"))
        XCTAssertEqual(params["cadence_kind"], .string("fortnight"))
        XCTAssertEqual(params["contribution"], .integer(5_000))
        XCTAssertEqual(params["turn_names"], .array([.string("Nora"), .string("Tú")]))
        XCTAssertEqual(params["remark"], .null, "una nota en blanco no se guarda")
        XCTAssertEqual(params["received"], .null, "nulo: aún no ha llegado")
        XCTAssertEqual(params["my_target"], .null)
        let pot = SavingsCircle(householdId: home, name: "Viaje", kind: .pot, startsOn: try circle().startsOn, myTarget: Money(minor: 20_000))
        let created = SupabaseBackend.createSavingsCircleCall(pot).params
        XCTAssertEqual(created["circle_kind"], .string("pot"))
        XCTAssertEqual(created["turn_names"], .null)
    }

    func testLaFilaDelServidorSeLee() throws {
        let row = """
        {"id":"\(id)","household_id":"\(home)","name":"Oficina","kind":"rotating","cadence":"fortnight","starts_on":"2026-10-05","my_target_minor":null,
         "people":null,"contribution_minor":5000,"turns":["Nora","Tú"],"my_turn":2,"payout_received_on":null,"note":null,"archived_at":null,
         "updated_at":"\(seen)"}
        """
        XCTAssertEqual(try JSONDecoder().decode(SavingsCircle.self, from: Data(row.utf8)), try circle().clean)
    }
}
