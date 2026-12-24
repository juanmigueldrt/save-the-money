import XCTest
import STMCore
@testable import STMData

/// Lo que manda la app a las funciones de los préstamos y cómo lee las filas. Las claves salen de
/// `testdata/vectors/rpc_prestamos.json`, escrito a mano desde la migración y compartido con Android. Datos inventados.
final class RpcPrestamosTests: XCTestCase {
    private struct Function: Decodable { var name: String; var keys: [String] }
    private struct Vectors: Decodable { var functions: [Function] }

    private let seen = "2026-11-01T10:00:00.123456+00:00"
    private let id = UUID(), home = UUID()

    private func loan() throws -> Loan {
        Loan(id: id, householdId: home, direction: .iOwe, person: " Lucía ", amount: Money(minor: 4_500),
             lentOn: try XCTUnwrap(CalendarDay(year: 2026, month: 11, day: 28)), updatedAt: seen)
    }

    func testLasClavesSonLosParametrosDeCadaFuncion() throws {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("testdata/vectors/rpc_prestamos.json")
        let functions = try JSONDecoder().decode(Vectors.self, from: Data(contentsOf: url)).functions
        let expected = Dictionary(uniqueKeysWithValues: functions.map { ($0.name, Set($0.keys)) })
        let calls = [SupabaseBackend.createLoanCall(try loan()), SupabaseBackend.updateLoanCall(try loan())]
        XCTAssertEqual(Dictionary(uniqueKeysWithValues: calls.map { ($0.function, Set($0.params.keys)) }), expected)
    }

    func testElCambioMandaLaVersionTalCualYLosNulos() throws {
        let params = SupabaseBackend.updateLoanCall(try loan()).params
        XCTAssertEqual(params["seen"], .string(seen))
        XCTAssertEqual(params["loan_direction"], .string("i_owe"))
        XCTAssertEqual(params["person_name"], .string("Lucía"))
        XCTAssertEqual(params["amount"], .integer(4_500))
        XCTAssertEqual(params["lent"], .string("2026-11-28"))
        XCTAssertEqual(params["settled"], .null, "nulo: vuelve a estar pendiente")
        XCTAssertEqual(params["due"], .null)
    }

    func testLaFilaDelServidorSeLee() throws {
        let row = """
        {"id":"\(id)","household_id":"\(home)","direction":"i_owe","person":"Lucía","amount_minor":4500,"lent_on":"2026-11-28",
         "due_on":null,"remind":false,"settled_on":null,"note":null,"updated_at":"\(seen)"}
        """
        var expected = try loan()
        expected.person = "Lucía"
        XCTAssertEqual(try JSONDecoder().decode(Loan.self, from: Data(row.utf8)), expected)
    }
}
