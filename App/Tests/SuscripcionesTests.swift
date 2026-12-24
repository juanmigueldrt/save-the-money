import XCTest
import STMCore
@testable import SaveTheMoney

/// Guardar el icono falla: sin red o sin la migración.
private actor ServidorSinIconos: RecurringService {
    let real: InMemoryBackend
    private var fallo: AppError?

    init(_ real: InMemoryBackend) { self.real = real }

    func falla(_ error: AppError?) { fallo = error }
    func setRecurringIcon(_ series: RecurringSeries, _ icon: String?) async throws -> RecurringSeries {
        if let fallo { throw fallo }
        return try await real.setRecurringIcon(series, icon)
    }
    func recurringSeries(in householdId: UUID) async throws -> [RecurringSeries] { try await real.recurringSeries(in: householdId) }
    func createRecurring(_ series: RecurringSeries) async throws -> RecurringSeries { try await real.createRecurring(series) }
    func updateRecurring(_ series: RecurringSeries) async throws -> RecurringSeries { try await real.updateRecurring(series) }
    func deleteRecurring(_ seriesId: UUID) async throws { try await real.deleteRecurring(seriesId) }
    func recurringCharges(in householdId: UUID) async throws -> [RecurringCharge] { try await real.recurringCharges(in: householdId) }
    func createCharges(_ charges: [RecurringCharge]) async throws -> [RecurringCharge] { try await real.createCharges(charges) }
    func confirmCharge(_ chargeId: UUID, with draft: MovementDraft) async throws -> Movement { try await real.confirmCharge(chargeId, with: draft) }
    func updateCharge(_ charge: RecurringCharge, status: ChargeStatus, transactionId: UUID?) async throws -> RecurringCharge {
        try await real.updateCharge(charge, status: status, transactionId: transactionId)
    }
    func deleteCharge(_ chargeId: UUID) async throws { try await real.deleteCharge(chargeId) }
}

/// El icono de un pago fijo, la lista de suscripciones y su tarjeta, con el servidor en memoria. Las mismas pruebas que
/// `SuscripcionesTest` en Android. Datos inventados.
@MainActor
final class SuscripcionesTests: XCTestCase {
    private var servidor: ServidorSinIconos!
    private var planning: PlanningModel!
    private var casa = Household(name: "Casa")
    private let hoy = CalendarDay(year: 2026, month: 12, day: 21)!

    override func setUp() async throws {
        let memoria = InMemoryBackend()
        _ = try await memoria.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        casa = try await memoria.createHousehold(name: "Casa")
        servidor = ServidorSinIconos(memoria)
        let hoy = hoy
        planning = PlanningModel(household: casa, recurring: servidor, goals: memoria, today: { hoy })
    }

    private func dia(_ iso: String) -> CalendarDay { CalendarDay(iso: iso)! }

    private func suscripcion(_ name: String = "Música", _ starts: String = "2026-01-28", amount: Int = 699, every: Recurrence = .monthly,
                             icon: String? = nil, intro: Int? = nil) -> RecurringSeries {
        RecurringSeries(householdId: casa.id, name: name, amount: Money(minor: amount), recurrence: every, startsOn: dia(starts),
                        introAmount: intro.map { Money(minor: $0) }, introCharges: intro.map { _ in 12 }, icon: icon)
    }

    private func enElServidor() async throws -> [RecurringSeries] { try await servidor.recurringSeries(in: casa.id) }

    func testElIconoSeGuardaAlApuntarYAlCambiar() async throws {
        let creada = await planning.save(suscripcion(icon: "music.note"))
        XCTAssertTrue(creada)
        XCTAssertNil(planning.error)
        var guardadas = try await enElServidor()
        XCTAssertEqual(guardadas.map(\.icon), ["music.note"])

        // Cambiar otra cosa no lo quita, y la versión leída sirve para el siguiente cambio.
        var item = try XCTUnwrap(planning.series.first)
        item.amount = Money(minor: 799)
        let cambiada = await planning.save(item)
        XCTAssertTrue(cambiada)
        item = try XCTUnwrap(planning.series.first)
        XCTAssertEqual(item.icon, "music.note")

        item.icon = nil
        let quitado = await planning.save(item)
        XCTAssertTrue(quitado)
        guardadas = try await enElServidor()
        XCTAssertEqual(guardadas.map(\.icon), [nil])
        XCTAssertEqual(guardadas.map(\.amount.minor), [799])
    }

    func testSiFallaElIconoLoDemasQuedaGuardadoYSeDice() async throws {
        await servidor.falla(.network)
        let creada = await planning.save(suscripcion(icon: "music.note"))
        XCTAssertTrue(creada, "el pago está guardado")
        XCTAssertEqual(planning.series.count, 1)
        XCTAssertEqual(planning.error, "El pago se ha guardado, pero su icono no. Vuelve a elegirlo.")

        // Se sigue desde lo guardado, como hace el formulario.
        await servidor.falla(nil)
        var item = try XCTUnwrap(planning.series.first)
        item.icon = "music.note"
        let repetida = await planning.save(item)
        XCTAssertTrue(repetida)
        XCTAssertNil(planning.error)
        XCTAssertEqual(planning.series.map(\.icon), ["music.note"])
    }

    func testSinLaMigracionSoloFallaElIcono() async throws {
        await servidor.falla(.unknown("PGRST202"))
        let sinIcono = await planning.save(suscripcion("Nube"))
        XCTAssertTrue(sinIcono)
        XCTAssertNil(planning.error, "sin elegir icono no se pide nada nuevo")
        let conIcono = await planning.save(suscripcion(icon: "music.note"))
        XCTAssertTrue(conIcono)
        XCTAssertEqual(planning.error, "El pago se ha guardado, pero todavía no se puede elegir su icono. Vuelve a probar más adelante.")
        XCTAssertEqual(planning.series.count, 2)
    }

    func testQueIconoSeVe() {
        let salud = BudgetCategory(householdId: casa.id, name: "Salud", icon: "cross.case")
        XCTAssertEqual(suscripcion(icon: "cloud").systemImage(salud), "cloud", "el elegido manda")
        XCTAssertEqual(suscripcion().systemImage(salud), "cross.case", "sin elegir, el de su categoría")
        XCTAssertEqual(suscripcion().systemImage(nil), RecurringKind.subscription.systemImage, "sin nada, el de su tipo")
        XCTAssertEqual(suscripcion(icon: "pawprint").systemImage(nil), RecurringKind.subscription.systemImage, "uno que esta versión no conoce")
    }

    func testLosIconosSonLosDelDocumentoYElSistemaLosTiene() {
        XCTAssertEqual(PaymentSymbol.allCases.map(\.rawValue), ["tv", "music.note", "dumbbell", "newspaper", "cloud", "wifi", "house", "bolt", "drop",
                                                                "car", "bus", "cart", "fork.knife", "heart", "shield", "briefcase", "gift", "repeat"])
        for symbol in PaymentSymbol.allCases {
            #if os(iOS)
            XCTAssertNotNil(UIImage(systemName: symbol.rawValue), symbol.rawValue)
            #else
            XCTAssertNotNil(NSImage(systemSymbolName: symbol.rawValue, accessibilityDescription: nil), symbol.rawValue)
            #endif
        }
    }

    func testLaTarjetaDistingueCargarVacioYSoloFuturas() async throws {
        guard case .loading = SubscriptionList.state(planning) else { return XCTFail("aún no ha llegado") }
        await planning.load()
        guard case .empty = SubscriptionList.state(planning) else { return XCTFail("no hay ninguna") }
        _ = await planning.save(suscripcion("Futura", "2027-01-15"))
        guard case .ready(let futuras) = SubscriptionList.state(planning) else { return XCTFail("hay una") }
        XCTAssertTrue(futuras.ranking.isEmpty, "aún no suma nada")
        XCTAssertEqual(futuras.later.map { $0.startText(on: hoy) }, ["Empieza el 15 ene"])
        XCTAssertEqual(futuras.summary(on: hoy), "Por precio", "ninguna se cobra todavía")
        _ = await planning.save(suscripcion())
        XCTAssertEqual(planning.subscriptions.summary(on: hoy), "1, la próxima el 28 dic")
        XCTAssertEqual(planning.subscriptions.summary(on: dia("2026-12-28")), "1, la próxima hoy")
    }

    func testCicloYCobro() {
        func detalle(_ series: RecurringSeries) -> String? { SubscriptionList([series], today: hoy).ranking.first?.detail(on: hoy) }
        XCTAssertEqual(detalle(suscripcion()), "Mensual · día 28")
        XCTAssertEqual(detalle(suscripcion("Periódico", "2026-03-04", every: Recurrence(unit: .year))), "Anual · 4 mar")
        XCTAssertEqual(detalle(suscripcion("Dominio", "2026-07-01", every: Recurrence(every: 12))), "Anual · 1 jul")
        XCTAssertEqual(detalle(suscripcion("Cine", "2026-12-01", intro: 100)), "Mensual · día 1 · de oferta")
        let trimestral = suscripcion("Cursos", "2026-11-11", every: Recurrence(every: 3))
        XCTAssertEqual(detalle(trimestral), "\(trimestral.recurrence.title) · 11 feb")
        var ultima = suscripcion("Revista")
        ultima.endsOn = dia("2026-12-25")
        XCTAssertEqual(detalle(ultima), "Mensual · Sin más cobros")
    }
}
