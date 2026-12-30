import XCTest
@testable import STMCore

/// Casos de `testdata/vectors/debt_without_minus.json`, los mismos que lee `AvisoDeDeudaTest.kt` en Android (ORC-502).
final class DebtWithoutMinusTests: XCTestCase {
    private struct File: Decodable { var cases: [Case] }
    private struct Case: Decodable {
        var name: String
        var kind: String
        var text: String
        var inFavor: Int?
        var withMinus: String?
    }

    func testCasosCompartidosConAndroid() throws {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("testdata/vectors/debt_without_minus.json")
        let file = try JSONDecoder().decode(File.self, from: Data(contentsOf: url))
        XCTAssertFalse(file.cases.isEmpty)
        for c in file.cases {
            let kind = try XCTUnwrap(AccountKind(rawValue: c.kind), c.name)
            let inFavor = DebtWithoutMinus.inFavor(kind: kind, text: c.text, currency: "EUR")
            XCTAssertEqual(inFavor?.minor, c.inFavor, c.name)
            guard let inFavor else { continue }
            let withMinus = DebtWithoutMinus.withMinus(inFavor)
            XCTAssertEqual(withMinus, c.withMinus, c.name)
            // Lo que deja el botón se lee tal cual como lo que se debe.
            XCTAssertEqual(Money(entered: withMinus, currency: "EUR")?.minor, -inFavor.minor, c.name)
        }
    }
}
