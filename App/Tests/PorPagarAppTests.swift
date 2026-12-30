import XCTest
import STMCore
@testable import SaveTheMoney

/// Devolver un pago a «por pagar» desde la app (ORC-490): con el movimiento ajeno, con el que apuntó la app, sin movimiento, un
/// ingreso, borrar el movimiento que lo paga, «Deshacer» y sin conexión. Servidor en memoria; datos inventados.
@MainActor
final class PorPagarAppTests: XCTestCase {
    private var servidor = InMemoryBackend()
    private var red: ServidorCortado!
    private var casa = Household(name: "Casa")
    private var cuenta = UUID()
    private var finance: FinanceModel!
    private var planning: PlanningModel!
    private var undo: UndoCenter!
    private let hoy = CalendarDay(year: 2026, month: 12, day: 21)!

    override func setUp() async throws {
        servidor = InMemoryBackend()
        red = ServidorCortado(servidor)
        _ = try await servidor.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        casa = try await servidor.createHousehold(name: "Casa")
        cuenta = try await servidor.createAccount(AccountDraft(name: "Cuenta"), in: casa.id).id
        finance = FinanceModel(household: casa, service: servidor)
        let hoy = hoy
        planning = PlanningModel(household: casa, recurring: red, goals: servidor, today: { hoy })
        undo = UndoCenter()
    }

    private func dia(_ dia: Int) -> CalendarDay { CalendarDay(year: 2026, month: 12, day: dia)! }

    private func prepara(_ nombre: String = "Comunidad", kind: RecurringKind = .essential) async throws {
        _ = try await servidor.createRecurring(RecurringSeries(householdId: casa.id, name: nombre, kind: kind, amount: Money(minor: 5_500),
                                                               startsOn: dia(18), pendingFrom: dia(1)))
        await finance.load()
        await planning.load()
    }

    /// Un movimiento que ya estaba, del CSV o apuntado a mano, y que la app une sola al cargo.
    private func apuntaUnoQueSeParece(_ importe: Int = -5_500) async throws -> Movement {
        let movimiento = try await servidor.addMovement(MovementDraft(accountId: cuenta, bookedOn: dia(19), amount: Money(minor: importe),
                                                                      description: "Floristería El Patio"), in: casa.id)
        await finance.load()
        await planning.syncCharges(movements: finance.recent)
        return movimiento
    }

    private var pago: ScheduledPayment? { planning.schedule.month(MonthKey(year: 2026, month: 12)).all.first }
    private var cargo: RecurringCharge? { pago?.charge }

    func testUnMovimientoAjenoSeQuedaYNoSeVuelvenAUnirNiAlRecargar() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        let unido = try XCTUnwrap(cargo)
        XCTAssertEqual(unido.transactionId, ajeno.id, "La app los ha unido sola")
        XCTAssertEqual(unido.movementOrigin, .matched)
        XCTAssertEqual(PaidText(series: try XCTUnwrap(pago).series, charge: unido).button, "No es este movimiento")

        let hecho = await planning.giveBack(unido, movement: ajeno, finance: finance, undo: undo)
        XCTAssertTrue(hecho)
        XCTAssertEqual(pago?.status, .overdue, "Vuelve a su estado: venció el 18")
        XCTAssertEqual(undo.text, "Comunidad vuelve a «Por\u{00A0}pagar»")
        await finance.load()
        XCTAssertTrue(finance.recent.contains { $0.id == ajeno.id }, "El movimiento sigue en su sitio")

        // Al recargar, en este dispositivo o en otro (otro modelo, sin lo que recuerda este), no se vuelven a unir.
        await planning.syncCharges(movements: finance.recent, reread: true)
        XCTAssertNil(cargo?.transactionId)
        let otro = PlanningModel(household: casa, recurring: red, goals: servidor, today: { [hoy] in hoy })
        await otro.load()
        await otro.syncCharges(movements: finance.recent)
        XCTAssertNil(otro.charges.first?.transactionId, "Tampoco en otro dispositivo")

        // El movimiento de verdad, sí, aunque el rechazado se parezca más: este, del día 21, está más lejos del 18 que el del 19.
        // Otro dispositivo prueba primero el rechazado, el servidor no lo acepta, y sigue con el siguiente.
        let deVerdad = try await servidor.addMovement(MovementDraft(accountId: cuenta, bookedOn: dia(21), amount: Money(minor: -5_500),
                                                                    description: "Recibo"), in: casa.id)
        await finance.load()
        let tercero = PlanningModel(household: casa, recurring: red, goals: servidor, today: { [hoy] in hoy })
        await tercero.load()
        await tercero.syncCharges(movements: finance.recent)
        XCTAssertEqual(tercero.charges.first?.transactionId, deVerdad.id)
    }

    func testDeshacerLoVuelveAPagarConElMismoMovimiento() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        _ = await planning.giveBack(try XCTUnwrap(cargo), movement: ajeno, finance: finance, undo: undo)
        _ = await undo.undo()
        XCTAssertEqual(cargo?.transactionId, ajeno.id)
        XCTAssertEqual(cargo?.movementOrigin, .matched)
        XCTAssertEqual(pago?.status, .paid)
    }

    func testElQueApuntoLaAppSeBorraYDeshacerLoVuelveAApuntar() async throws {
        try await prepara()
        let pagado = await planning.markPaid(try XCTUnwrap(pago), from: cuenta, finance: finance)
        let movimiento = try XCTUnwrap(pagado?.movement)
        let visto = try XCTUnwrap(cargo)
        let texto = PaidText(series: try XCTUnwrap(pago).series, charge: visto)
        XCTAssertEqual(texto.button, "No está pagado")
        XCTAssertTrue(texto.deletesMovement)
        XCTAssertTrue(texto.consequence(movimiento).hasPrefix("También se borra su movimiento de 55,00"))

        let ok = await planning.giveBack(visto, movement: movimiento, finance: finance, undo: undo)
        XCTAssertTrue(ok)
        XCTAssertFalse(finance.recent.contains { $0.id == movimiento.id }, "Se borra el movimiento que apuntó la app")
        XCTAssertEqual(finance.balances[cuenta]?.minor ?? 0, 0)

        _ = await undo.undo()
        XCTAssertEqual(pago?.status, .paid)
        XCTAssertEqual(cargo?.movementOrigin, .created, "Sigue siendo de la app: «No está pagado» lo volvería a borrar")
        XCTAssertEqual(finance.balances[cuenta]?.minor, -5_500)
    }

    func testPagadoSinMovimiento() async throws {
        try await prepara()
        let pagado = await planning.markPaid(try XCTUnwrap(pago), from: cuenta, finance: finance)
        XCTAssertNotNil(pagado)
        try await servidor.deleteAccount(cuenta)
        await finance.load()
        await planning.load()
        let sinMovimiento = try XCTUnwrap(cargo)
        XCTAssertEqual(pago?.status, .paid, "Al borrar la cuenta, sus pagos siguen pagados")
        let texto = PaidText(series: try XCTUnwrap(pago).series, charge: sinMovimiento)
        XCTAssertEqual(texto.withWhat, "sin movimiento")
        XCTAssertEqual(texto.consequence(nil), "No se borra nada y tu saldo no cambia.")
        let ok = await planning.giveBack(sinMovimiento, movement: nil, finance: finance, undo: undo)
        XCTAssertTrue(ok)
        XCTAssertEqual(pago?.status, .overdue)
    }

    func testUnIngresoHablaDeCobros() async throws {
        try await prepara("Nómina", kind: .income)
        let ajeno = try await apuntaUnoQueSeParece(5_500)
        let unido = try XCTUnwrap(cargo)
        let texto = PaidText(series: try XCTUnwrap(pago).series, charge: unido)
        XCTAssertEqual(texto.status, "Cobrado")
        XCTAssertEqual(texto.question, "¿Pasar Nómina a por cobrar?")
        _ = await planning.giveBack(unido, movement: ajeno, finance: finance, undo: undo)
        XCTAssertEqual(undo.text, "Nómina vuelve a estar por cobrar")
    }

    func testSinConexionNoSeHaceYReintentarLoHace() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        await red.corta(.porPagar, .sinRed)
        let hecho = await planning.giveBack(try XCTUnwrap(cargo), movement: ajeno, finance: finance, undo: undo)
        XCTAssertFalse(hecho)
        XCTAssertEqual(pago?.status, .paid, "Sin conexión no cambia nada")
        XCTAssertTrue(undo.isPending)
        XCTAssertEqual(undo.text, "Comunidad sigue como pagado. Revisa la conexión.")

        await red.corta(.porPagar, nil)
        _ = await undo.undo()
        XCTAssertEqual(pago?.status, .overdue, "«Reintentar» lo hace")
    }

    func testBorrarElMovimientoQuePagaLoDevuelveYDeshacerLoVuelveAPagar() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        let ok = await planning.delete(ajeno, finance: finance)
        XCTAssertTrue(ok)
        XCTAssertEqual(pago?.status, .overdue)
        let borrado = try XCTUnwrap(planning.lastDeletedPaid)
        XCTAssertEqual(PaidText(series: try XCTUnwrap(pago).series, charge: try XCTUnwrap(borrado.charges.first)).deleted,
                       "Movimiento borrado. Comunidad vuelve a «Por\u{00A0}pagar».")

        await planning.undoDelete(finance: finance)
        XCTAssertEqual(pago?.status, .paid, "«Deshacer» lo vuelve a pagar con el movimiento que vuelve")
        XCTAssertEqual(cargo?.movementOrigin, .matched)
        XCTAssertTrue(finance.recent.contains { $0.description == "Floristería El Patio" })
    }

    func testUnMovimientoRechazadoQueSeBorraYSeDeshaceSigueRechazado() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        _ = await planning.giveBack(try XCTUnwrap(cargo), movement: ajeno, finance: finance, undo: undo)
        await finance.load()
        let visto = try XCTUnwrap(finance.recent.first { $0.id == ajeno.id })
        let ok = await planning.delete(visto, finance: finance)
        XCTAssertTrue(ok)
        await planning.undoDelete(finance: finance)
        // Otro dispositivo, que no recuerda nada: el servidor no deja unirlos.
        let otro = PlanningModel(household: casa, recurring: red, goals: servidor, today: { [hoy] in hoy })
        await otro.load()
        await otro.syncCharges(movements: finance.recent)
        XCTAssertNil(otro.charges.first?.transactionId)
    }
}
