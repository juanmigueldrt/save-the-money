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
        XCTAssertTrue(texto.consequence(movimiento, covered: false).hasPrefix("También se borra su movimiento de 55,00"))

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
        XCTAssertEqual(texto.consequence(nil, covered: false), "No se borra nada y tu saldo no cambia.")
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

    // MARK: Lo que faltaba de las láminas 54 a 56

    func testLaFilaDiceConQueSePagoSalvoSiSeLlamaIgual() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        let texto = PaidText(series: try XCTUnwrap(pago).series, charge: try XCTUnwrap(cargo), today: hoy)
        XCTAssertEqual(texto.row(day: "Viernes 18", movement: ajeno), "Viernes 18 · con FLORISTERÍA EL PATIO")
        var mismo = ajeno
        mismo.description = "comunidad "
        XCTAssertEqual(texto.row(day: "Viernes 18", movement: mismo), "Viernes 18", "Si se llama como el pago, no se repite")
        XCTAssertEqual(texto.row(day: "Viernes 18", movement: nil), "Viernes 18", "Sin el movimiento cargado, solo el día")
        XCTAssertEqual(texto.movementText(ajeno), "FLORISTERÍA EL PATIO, sábado 19")
        XCTAssertEqual(texto.change, "Cambiar el pago")
    }

    func testPagadoSinMovimientoLoDiceEnLaFila() async throws {
        try await prepara()
        _ = await planning.markPaid(try XCTUnwrap(pago), from: cuenta, finance: finance)
        try await servidor.deleteAccount(cuenta)
        await finance.load()
        await planning.load()
        let texto = PaidText(series: try XCTUnwrap(pago).series, charge: try XCTUnwrap(cargo), today: hoy)
        XCTAssertEqual(texto.row(day: "Viernes 18", movement: nil), "Viernes 18 · sin movimiento")
    }

    func testElMovimientoDiceDeQuePagoEs() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        let suyo = try XCTUnwrap(planning.payment(paidWith: ajeno.id))
        XCTAssertEqual(suyo.id, pago?.id)
        let texto = PaidText(series: suyo.series, charge: try XCTUnwrap(suyo.charge), today: hoy)
        XCTAssertEqual(texto.isThePayment, "Es el pago de Comunidad")
        XCTAssertEqual(texto.ofDay, "Del viernes 18 de diciembre")
        XCTAssertNil(planning.payment(paidWith: UUID()), "Un movimiento que no paga nada no lo dice")
    }

    func testUnIngresoCobradoDiceCambiarElIngreso() async throws {
        try await prepara("Nómina", kind: .income)
        _ = try await apuntaUnoQueSeParece(5_500)
        let texto = PaidText(series: try XCTUnwrap(pago).series, charge: try XCTUnwrap(cargo), today: hoy)
        XCTAssertEqual(texto.change, "Cambiar el ingreso")
        XCTAssertEqual(texto.isThePayment, "Es el cobro de Nómina")
    }

    func testLaPreguntaDeBorrarDiceQuePagosVuelvenAPorPagar() async throws {
        try await prepara()
        let comunidad = try await apuntaUnoQueSeParece()
        XCTAssertEqual(planning.returning([comunidad], loaded: finance.recent), "Comunidad vuelve a «Por\u{00A0}pagar».")
        XCTAssertEqual(DeleteWarning.text(before: nil, returning: planning.returning([comunidad], loaded: finance.recent)),
                       "Comunidad vuelve a «Por\u{00A0}pagar». No se puede deshacer.")

        _ = try await servidor.createRecurring(RecurringSeries(householdId: casa.id, name: "Luz", kind: .essential, amount: Money(minor: 6_420),
                                                               startsOn: dia(20), pendingFrom: dia(1)))
        await planning.load()
        let luz = try await servidor.addMovement(MovementDraft(accountId: cuenta, bookedOn: dia(20), amount: Money(minor: -6_420),
                                                               description: "Eléctrica"), in: casa.id)
        await finance.load()
        await planning.syncCharges(movements: finance.recent)
        XCTAssertEqual(planning.returning([comunidad, luz], loaded: finance.recent), "2 pagos vuelven a «Por\u{00A0}pagar».")
        let otro = try await servidor.addMovement(MovementDraft(accountId: cuenta, bookedOn: dia(2), amount: Money(minor: -100),
                                                                description: "Panadería"), in: casa.id)
        XCTAssertNil(planning.returning([otro], loaded: finance.recent), "Si no paga nada, no lo dice")
        XCTAssertEqual(DeleteWarning.text(before: nil, returning: nil), "No se puede deshacer.")
    }

    func testLaFilaNoSaltaDePagadoMientrasSeVeElAviso() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        let visto = try XCTUnwrap(pago)
        _ = await planning.giveBack(try XCTUnwrap(cargo), movement: ajeno, finance: finance, undo: undo)
        let devuelto = try XCTUnwrap(planning.returnedPayment)
        XCTAssertEqual(devuelto.signal, undo.signal)
        XCTAssertEqual(devuelto.paid.status, .paid)
        let mes = planning.schedule.month(MonthKey(year: 2026, month: 12))
        let mientras = PaymentLists.split(mes, recent: nil, returned: devuelto)
        XCTAssertEqual(mientras.paid.map(\.id), [visto.id], "Sigue en «Pagado» mientras se ve el aviso")
        XCTAssertTrue(mientras.pending.isEmpty)
        let despues = PaymentLists.split(mes, recent: nil, returned: nil)
        XCTAssertEqual(despues.pending.map(\.id), [visto.id], "Después, en «Por pagar»")
        XCTAssertTrue(despues.paid.isEmpty)
    }

    func testSiCambioDeDiaVuelvePorPagarEnElDiaNuevo() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        let visto = try XCTUnwrap(cargo)
        let guardada = try await servidor.recurringSeries(in: casa.id)
        var serie = try XCTUnwrap(guardada.first)
        serie.startsOn = dia(20)
        _ = try await servidor.updateRecurring(serie)
        await planning.load()
        _ = await planning.giveBack(planning.current(visto), movement: ajeno, finance: finance, undo: undo)
        let mes = planning.schedule.month(MonthKey(year: 2026, month: 12))
        XCTAssertEqual(mes.open.map(\.due), [dia(20)], "Queda por pagar en su día nuevo")
        XCTAssertEqual(planning.returnedPayment?.openId, "\(serie.id.uuidString)|\(dia(20).iso)")
        XCTAssertEqual(undo.text, "Comunidad vuelve a «Por\u{00A0}pagar»")
    }

    func testSiYaHayOtroPagadoEnSuMesNoOfreceDeshacer() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        let visto = try XCTUnwrap(cargo)
        let guardada = try await servidor.recurringSeries(in: casa.id)
        var serie = try XCTUnwrap(guardada.first)
        serie.startsOn = dia(20)
        _ = try await servidor.updateRecurring(serie)
        let creado = try await servidor.createCharges([RecurringCharge(householdId: casa.id, seriesId: serie.id, dueOn: dia(20),
                                                                      amount: Money(minor: -5_500))])
        let otro = try await servidor.addMovement(MovementDraft(accountId: cuenta, bookedOn: dia(20), amount: Money(minor: -5_500),
                                                                description: "Recibo"), in: casa.id)
        _ = try await servidor.updateCharge(try XCTUnwrap(creado.first), status: .confirmed, transactionId: otro.id)
        await finance.load()
        await planning.load()
        let ahora = planning.current(visto)
        XCTAssertTrue(planning.isCovered(ahora))
        let texto = PaidText(series: serie, charge: ahora, today: hoy)
        XCTAssertTrue(texto.consequence(ajeno, covered: true).hasSuffix(" No se puede deshacer."))
        XCTAssertNil(planning.returning([ajeno], loaded: finance.recent), "En la pregunta de borrar no vuelve: ya está cubierto")

        let ok = await planning.giveBack(ahora, movement: ajeno, finance: finance, undo: undo)
        XCTAssertTrue(ok)
        XCTAssertEqual(undo.text, "Comunidad ya tiene otro pago el 20 de diciembre.")
        XCTAssertFalse(undo.canUndo, "Serían dos pagados en el mismo mes")
    }

    func testBorrarElMovimientoCuandoYaHayOtroPagadoLoDiceEnElAviso() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        let guardada = try await servidor.recurringSeries(in: casa.id)
        var serie = try XCTUnwrap(guardada.first)
        serie.startsOn = dia(20)
        _ = try await servidor.updateRecurring(serie)
        let creado = try await servidor.createCharges([RecurringCharge(householdId: casa.id, seriesId: serie.id, dueOn: dia(20),
                                                                      amount: Money(minor: -5_500))])
        let otro = try await servidor.addMovement(MovementDraft(accountId: cuenta, bookedOn: dia(20), amount: Money(minor: -5_500),
                                                                description: "Recibo"), in: casa.id)
        _ = try await servidor.updateCharge(try XCTUnwrap(creado.first), status: .confirmed, transactionId: otro.id)
        await finance.load()
        await planning.load()
        let visto = try XCTUnwrap(finance.recent.first { $0.id == ajeno.id })
        let ok = await planning.delete(visto, finance: finance)
        XCTAssertTrue(ok)
        let borrado = try XCTUnwrap(planning.lastDeletedPaid)
        XCTAssertEqual(planning.deletedText(borrado), "Movimiento borrado. Comunidad ya tiene otro pago el 20 de diciembre.")
    }
}
