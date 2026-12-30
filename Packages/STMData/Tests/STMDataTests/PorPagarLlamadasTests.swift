import XCTest
import STMCore
@testable import STMData

/// Las llamadas de ORC-490 llevan los parámetros de sus funciones (`20261224130000_orc490_por_pagar.sql`), con los nulos
/// explícitos. Datos inventados.
final class PorPagarLlamadasTests: XCTestCase {
    func testDevolverAPorPagar() {
        let call = SupabaseBackend.unpayChargeCall(UUID(), movement: nil, seen: nil, origin: nil)
        XCTAssertEqual(call.function, "unpay_recurring_charge")
        XCTAssertEqual(Set(call.params.keys), ["charge", "movement", "seen", "origin"])
        XCTAssertEqual(call.params["movement"], .null)
        XCTAssertEqual(call.params["origin"], .null)
        let matched = SupabaseBackend.unpayChargeCall(UUID(), movement: UUID(), seen: "2026-12-18T10:00:00.123456+00:00", origin: .matched)
        XCTAssertEqual(matched.params["origin"], .string("matched"))
        XCTAssertEqual(matched.params["seen"], .string("2026-12-18T10:00:00.123456+00:00"), "La versión va tal cual llegó")
    }

    /// «Deshacer» un pago recién marcado: el movimiento y su versión, como `undoCharge` en Android.
    func testDeshacerUnPagoMarcado() {
        let movement = UUID()
        let call = SupabaseBackend.undoChargeCall(movement: movement, seen: "2026-12-18T10:00:00.123456+00:00")
        XCTAssertEqual(call.function, "undo_recurring_charge")
        XCTAssertEqual(Set(call.params.keys), ["movement", "seen"])
        XCTAssertEqual(call.params["movement"], .string(movement.uuidString))
        XCTAssertEqual(call.params["seen"], .string("2026-12-18T10:00:00.123456+00:00"), "La versión va tal cual llegó")
    }

    func testVolverAPagar() {
        let call = SupabaseBackend.relinkChargeCall(UUID(), movement: nil, origin: nil, amount: Money(minor: -5_500))
        XCTAssertEqual(call.function, "relink_recurring_charge")
        XCTAssertEqual(Set(call.params.keys), ["charge", "movement", "origin", "amount"])
        XCTAssertEqual(call.params["amount"], .integer(-5_500))
        XCTAssertEqual(SupabaseBackend.relinkChargeCall(UUID(), movement: UUID(), origin: .created, amount: nil).params["amount"], .null)
    }

    func testLosRechazosSeEscribenConLasColumnasDeLaTabla() throws {
        let rejection = ChargeRejection(householdId: UUID(), seriesId: UUID(), dueOn: CalendarDay(year: 2026, month: 12, day: 18)!,
                                        transactionId: UUID())
        let object = try XCTUnwrap(JSONSerialization.jsonObject(with: JSONEncoder().encode(rejection)) as? [String: Any])
        XCTAssertEqual(Set(object.keys), ["household_id", "series_id", "due_on", "transaction_id"])
        XCTAssertEqual(object["due_on"] as? String, "2026-12-18")
    }

    func testSTM09EsQueEseMovimientoNoEsDelPago() {
        XCTAssertEqual(SupabaseBackend.appError(postgresCode: "STM09", message: "Ese movimiento no es de este pago"), .notThisMovement)
    }
}
