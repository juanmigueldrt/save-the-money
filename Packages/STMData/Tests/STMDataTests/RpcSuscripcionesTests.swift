import XCTest
import STMCore
import Supabase
@testable import STMData

/// El icono de un pago fijo: lo que manda la app y cómo lee la fila, también sin la columna `icon`. Las claves salen de
/// `testdata/vectors/rpc_suscripciones.json`, escrito a mano desde la migración y compartido con Android. Datos inventados.
final class RpcSuscripcionesTests: XCTestCase {
    private struct Function: Decodable { var name: String; var keys: [String] }
    private struct Vectors: Decodable { var functions: [Function] }

    private let seen = "2026-11-01T10:00:00.123456+00:00"

    private func series() throws -> RecurringSeries {
        RecurringSeries(householdId: UUID(), name: "Música", amount: Money(minor: 699), startsOn: try XCTUnwrap(CalendarDay(iso: "2026-10-05")),
                        updatedAt: seen)
    }

    func testLasClavesSonLosParametrosDeLaFuncion() throws {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("testdata/vectors/rpc_suscripciones.json")
        let function = try XCTUnwrap(try JSONDecoder().decode(Vectors.self, from: Data(contentsOf: url)).functions.first)
        let call = SupabaseBackend.setRecurringIconCall(try series(), nil)
        XCTAssertEqual(call.function, function.name)
        XCTAssertEqual(Set(call.params.keys), Set(function.keys))
        XCTAssertEqual(call.params["icon_name"], .null, "quitarlo se manda, no se omite")
        XCTAssertEqual(call.params["seen"], .string(seen))
        XCTAssertEqual(SupabaseBackend.setRecurringIconCall(try series(), "tv").params["icon_name"], .string("tv"))
    }

    /// La app pide todas las columnas: sin la migración, la fila llega sin `icon`, y con ella, también con las que no usa.
    func testLaFilaSeLeeConIconoYSinEl() throws {
        func row(_ extra: String) throws -> RecurringSeries {
            try JSONDecoder().decode(RecurringSeries.self, from: Data("""
            {"id":"\(UUID())","household_id":"\(UUID())","name":"Música","kind":"subscription","amount_minor":699,"account_id":null,"category_id":null,
             "every":1,"unit":"month","starts_on":"2026-10-05","ends_on":null,"remind_days_before":1,"archived_at":null,"intro_amount_minor":null,
             "intro_charges":null,"creates_pending":true,"pending_from":"2026-10-05","updated_at":"\(seen)"\(extra)}
            """.utf8))
        }
        XCTAssertNil(try row("").icon)
        XCTAssertNil(try row(",\"icon\":null").icon)
        XCTAssertEqual(try row(",\"icon\":\"tv\",\"created_by\":\"\(UUID())\",\"created_at\":\"\(seen)\"").icon, "tv")
    }
}
