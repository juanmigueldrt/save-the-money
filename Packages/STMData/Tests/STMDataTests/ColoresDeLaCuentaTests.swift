import Foundation
import Supabase
import XCTest
import STMCore
@testable import STMData

/// La pareja de colores con una base que aún no tiene `profiles.color_pair` (ORC-529): leerla no falla, y un cambio que no
/// puede guardarse no se repite. Lo pasajero sí.
final class ColoresDeLaCuentaTests: XCTestCase {
    func testSinLaColumnaNoEsUnFallo() {
        XCTAssertTrue(SupabaseBackend.isMissingColumn(PostgrestError(code: "42703", message: "column profiles.color_pair does not exist")))
        XCTAssertTrue(SupabaseBackend.isMissingColumn(PostgrestError(code: "PGRST204", message: "Could not find the 'color_pair' column")))
        XCTAssertFalse(SupabaseBackend.isMissingColumn(PostgrestError(code: "42501", message: "permission denied")))
        XCTAssertFalse(SupabaseBackend.isMissingColumn(PostgrestError(message: "sin código")))
        XCTAssertFalse(SupabaseBackend.isMissingColumn(URLError(.notConnectedToInternet)))
    }

    func testQueCambiosNoSeRepiten() {
        let definitivos = ["42703", "PGRST204", "42501", "23514"].map { SupabaseBackend.appError(postgresCode: $0, message: "") }
        XCTAssertTrue(definitivos.allSatisfy(\.isPermanentRejection), "\(definitivos)")
        let pasajeros: [AppError] = [.network, .notSignedIn, SupabaseBackend.appError(postgresCode: "XX000", message: "")]
        XCTAssertFalse(pasajeros.contains(where: \.isPermanentRejection), "\(pasajeros)")
    }

    func testUnValorDesconocidoONuloEsOriginal() {
        XCTAssertEqual(ColorPair(storedKey: "chicle"), .chicle)
        XCTAssertEqual(ColorPair(storedKey: "original"), .original)
        XCTAssertEqual(ColorPair(storedKey: "neon"), .original)
        XCTAssertEqual(ColorPair(storedKey: ""), .original)
        XCTAssertEqual(ColorPair(storedKey: nil), .original)
    }
}
