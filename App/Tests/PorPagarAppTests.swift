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

        await planning.undoDelete(finance: finance, undo: undo)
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
        await planning.undoDelete(finance: finance, undo: undo)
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

    /// Mientras se ve el aviso, la tarjeta del panel dice lo mismo que Pagos: el pago devuelto sigue pagado. Después, los dos lo
    /// dan por pagar.
    func testElPanelDiceLoMismoQuePagosMientrasSeVeElAviso() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        let visto = try XCTUnwrap(pago)
        _ = await planning.giveBack(try XCTUnwrap(cargo), movement: ajeno, finance: finance, undo: undo)
        let devuelto = planning.returned(while: undo.signal)
        XCTAssertNotNil(devuelto)
        let lista = PaymentLists.split(planning.schedule.month(MonthKey(year: 2026, month: 12)), recent: nil, returned: devuelto)
        guard case .ready(let mientras) = PaymentsCardData.state(planning, returned: devuelto) else { return XCTFail("Sin tarjeta") }
        XCTAssertEqual(lista.paid.map(\.id), [visto.id])
        XCTAssertEqual(mientras.month.paid.map(\.id), lista.paid.map(\.id), "El panel también lo da por pagado")
        XCTAssertEqual(mientras.month.open.filter { $0.due == dia(18) }.map(\.id), [])
        XCTAssertEqual(mientras.month.mark(dia(18)), .paid)
        XCTAssertEqual(mientras.overdue, 0)

        undo.forget()
        XCTAssertNil(planning.returned(while: undo.signal))
        guard case .ready(let despues) = PaymentsCardData.state(planning, returned: nil) else { return XCTFail("Sin tarjeta") }
        XCTAssertEqual(despues.month.mark(dia(18)), .overdue)
        XCTAssertEqual(despues.overdue, 1)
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

    /// «No está pagado» de un pago que cambió de día: vuelve por pagar en el día nuevo. «Deshacer» se corta después de apuntar la
    /// copia, y la recarga une la copia al cargo del día nuevo. «Reintentar» no la borra: ya paga el pago.
    func testSiCambioDeDiaYLaCopiaYaPagaElDiaNuevoReintentarNoLaBorra() async throws {
        try await prepara()
        let pagado = await planning.markPaid(try XCTUnwrap(pago), from: cuenta, finance: finance)
        let movimiento = try XCTUnwrap(pagado?.movement)
        let series = try await servidor.recurringSeries(in: casa.id)
        var serie = try XCTUnwrap(series.first)
        serie.startsOn = dia(20)
        _ = try await servidor.updateRecurring(serie)
        await planning.load()
        let visto = try XCTUnwrap(cargo)
        let devuelto = await planning.giveBack(planning.current(visto), movement: movimiento, finance: finance, undo: undo)
        XCTAssertTrue(devuelto)
        XCTAssertEqual(planning.schedule.month(MonthKey(year: 2026, month: 12)).open.map(\.due), [dia(20)])

        await red.corta(.volverAPagar, .sinRed)
        let primero = await undo.undo()
        XCTAssertFalse(primero)
        await red.corta(.volverAPagar, nil)
        await finance.load()
        await planning.syncCharges(movements: finance.recent, reread: true)
        let apuntados = try await gastos()
        let copia = try XCTUnwrap(apuntados.first)
        XCTAssertEqual(cargo?.transactionId, copia.id, "La recarga ha unido la copia al cargo del día nuevo")

        _ = await undo.undo()
        let hay = try await gastos()
        XCTAssertEqual(hay.map(\.id), [copia.id], "«Reintentar» ha borrado la copia que pagaba el pago")
        await planning.load()
        XCTAssertEqual(pago?.status, .paid)
    }

    /// Un pago semanal marcado el lunes 21 para el miércoles 23: la copia lleva el 21. «Deshacer» se corta después de apuntarla,
    /// otro dispositivo paga el 23 con lo suyo, y la recarga une la copia al cargo de la semana de al lado, el 16 (a 5 días).
    /// «Reintentar» la borra: no es el mismo pago. Queda un solo gasto, y el 16 vuelve a «por pagar» también en la app.
    func testUnPagoSemanalPagadoEnOtroDispositivoNoSeQuedaLaCopiaEnLaSemanaDeAlLado() async throws {
        let semanal = try await servidor.createRecurring(RecurringSeries(
            householdId: casa.id, name: "Clases", kind: .essential, amount: Money(minor: 5_500), recurrence: Recurrence(unit: .week),
            startsOn: dia(9), pendingFrom: dia(1)))
        await finance.load()
        await planning.load()
        func delDia(_ dia: CalendarDay, en pagos: PlanningModel) -> ScheduledPayment? {
            pagos.schedule.payments(from: dia, through: dia).first { $0.series.id == semanal.id }
        }
        let pagado = await planning.markPaid(try XCTUnwrap(delDia(dia(23), en: planning)), from: cuenta, finance: finance)
        let movimiento = try XCTUnwrap(pagado?.movement)
        XCTAssertEqual(movimiento.bookedOn, dia(21))
        let delVeintitres = try XCTUnwrap(planning.charges.first { $0.id == pagado?.chargeId })
        let devuelto = await planning.giveBack(delVeintitres, movement: movimiento, finance: finance, undo: undo)
        XCTAssertTrue(devuelto)

        await red.corta(.volverAPagar, .sinRed)
        let primero = await undo.undo()
        XCTAssertFalse(primero)
        let (otraFinanza, otro) = await otroDispositivo()
        let delOtro = await otro.markPaid(try XCTUnwrap(delDia(dia(23), en: otro)), from: cuenta, finance: otraFinanza)
        await red.corta(.volverAPagar, nil)
        await finance.load()
        await planning.syncCharges(movements: finance.recent, reread: true)
        let apuntados = try await gastos()
        let copia = try XCTUnwrap(apuntados.first { $0.id != delOtro?.movement.id })
        XCTAssertEqual(delDia(dia(16), en: planning)?.charge?.transactionId, copia.id, "La recarga ha unido la copia a la semana de al lado")

        let reintento = await undo.undo()
        XCTAssertFalse(reintento)
        let hay = try await gastos()
        XCTAssertEqual(hay.map(\.id), [try XCTUnwrap(delOtro?.movement.id)], "Quedan dos gastos: la copia paga otra semana")
        let cargos = try await servidor.recurringCharges(in: casa.id)
        let delServidor = cargos.first { $0.seriesId == semanal.id && $0.dueOn == dia(16) }
        XCTAssertNil(delServidor?.transactionId, "En el servidor, el 16 sigue unido a la copia borrada")
        XCTAssertEqual(delServidor?.status, .pending)
        XCTAssertNil(delDia(dia(16), en: planning)?.charge?.transactionId, "En la app, el 16 sigue unido a la copia borrada")
        XCTAssertNotEqual(delDia(dia(16), en: planning)?.status, .paid)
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

    // MARK: Lo que vio la revisión aparte (ORC-490)

    private func gastos() async throws -> [Movement] {
        try await servidor.movements(in: casa.id, accountId: nil, limit: 50).filter { $0.amount.minor == -5_500 }
    }

    /// Otro dispositivo, con su propio modelo, sobre el mismo servidor y sin cortes.
    private func otroDispositivo() async -> (FinanceModel, PlanningModel) {
        let finanzas = FinanceModel(household: casa, service: servidor)
        let pagos = PlanningModel(household: casa, recurring: servidor, goals: servidor, today: { [hoy] in hoy })
        await finanzas.load()
        await pagos.load()
        return (finanzas, pagos)
    }

    /// «No está pagado» borra el movimiento de la app; después llega el recibo de verdad y se une solo. «Deshacer» no puede apuntar
    /// otra vez el gasto: serían dos de 55 €.
    func testDeshacerNoEstaPagadoCuandoYaLoPagaOtroMovimientoNoApuntaElGastoDosVeces() async throws {
        try await prepara()
        let pagado = await planning.markPaid(try XCTUnwrap(pago), from: cuenta, finance: finance)
        let movimiento = try XCTUnwrap(pagado?.movement)
        let devuelto = await planning.giveBack(try XCTUnwrap(cargo), movement: movimiento, finance: finance, undo: undo)
        XCTAssertTrue(devuelto)
        let recibo = try await apuntaUnoQueSeParece()
        XCTAssertEqual(cargo?.transactionId, recibo.id, "La app ha unido el recibo")

        let deshecho = await undo.undo()
        XCTAssertFalse(deshecho)
        XCTAssertEqual(undo.notice?.text, UndoCenter.changedText)
        let hay = try await gastos()
        XCTAssertEqual(hay.map(\.id), [recibo.id], "Solo el recibo: el gasto no se apunta dos veces")
        await finance.load()
        XCTAssertEqual(finance.balances[cuenta]?.minor, -5_500)
    }

    /// Igual, pero otro dispositivo lo paga justo mientras este vuelve a apuntar el movimiento: la copia se borra.
    func testDeshacerNoEstaPagadoSiOtroLoPagaMientrasSeApuntaBorraLaCopia() async throws {
        try await prepara()
        let pagado = await planning.markPaid(try XCTUnwrap(pago), from: cuenta, finance: finance)
        let movimiento = try XCTUnwrap(pagado?.movement)
        let devuelto = await planning.giveBack(try XCTUnwrap(cargo), movement: movimiento, finance: finance, undo: undo)
        XCTAssertTrue(devuelto)
        let llamada = Parada(), undo = undo!
        await red.para(.volverAPagar, en: llamada)
        let deshacer = Task { await undo.undo() }
        let llego = await llamada.llega(en: .seconds(5))
        XCTAssertTrue(llego, "No llega a volver a pagarlo")
        let (otraFinanza, otro) = await otroDispositivo()
        let delOtro = await otro.markPaid(try XCTUnwrap(otro.schedule.month(MonthKey(year: 2026, month: 12)).all.first), from: cuenta,
                                          finance: otraFinanza)
        await llamada.sigue()
        let deshecho = await deshacer.value
        XCTAssertFalse(deshecho)
        let hay = try await gastos()
        XCTAssertEqual(hay.map(\.id), [try XCTUnwrap(delOtro?.movement.id)], "La copia se borra: solo queda el del otro dispositivo")
    }

    /// «Deshacer» de «No está pagado» con la red cortada al volver a pagarlo: la copia ya está apuntada. Antes de «Reintentar»,
    /// otro dispositivo lo paga con su propio movimiento. Reintentar borra la copia: si no, serían dos gastos.
    func testDeshacerNoEstaPagadoSinRedYPagadoEnOtroDispositivoBorraLaCopiaAlReintentar() async throws {
        try await prepara()
        let pagado = await planning.markPaid(try XCTUnwrap(pago), from: cuenta, finance: finance)
        let devuelto = await planning.giveBack(try XCTUnwrap(cargo), movement: try XCTUnwrap(pagado?.movement), finance: finance, undo: undo)
        XCTAssertTrue(devuelto)
        await red.corta(.volverAPagar, .sinRed)
        let primero = await undo.undo()
        XCTAssertFalse(primero)
        XCTAssertEqual(undo.notice?.action, "Reintentar")
        let apuntados = try await gastos()
        XCTAssertEqual(apuntados.count, 1, "La copia ya está apuntada")

        let (otraFinanza, otro) = await otroDispositivo()
        let delOtro = await otro.markPaid(try XCTUnwrap(otro.schedule.month(MonthKey(year: 2026, month: 12)).all.first), from: cuenta,
                                          finance: otraFinanza)
        await red.corta(.volverAPagar, nil)
        let reintento = await undo.undo()
        XCTAssertFalse(reintento)
        XCTAssertEqual(undo.notice?.text, UndoCenter.changedText)
        let hay = try await gastos()
        XCTAssertEqual(hay.map(\.id), [try XCTUnwrap(delOtro?.movement.id)], "La copia se borra: solo queda el del otro dispositivo")
    }

    /// Otro dispositivo lo paga mientras se vuelve a apuntar, y el borrado de la copia no llega: «Reintentar» la borra.
    func testDeshacerNoEstaPagadoSinRedAlBorrarLaCopiaLaBorraAlReintentar() async throws {
        let finanzas = FinanzasCortadas(servidor)
        finance = FinanceModel(household: casa, service: finanzas)
        try await prepara()
        let pagado = await planning.markPaid(try XCTUnwrap(pago), from: cuenta, finance: finance)
        let devuelto = await planning.giveBack(try XCTUnwrap(cargo), movement: try XCTUnwrap(pagado?.movement), finance: finance, undo: undo)
        XCTAssertTrue(devuelto)
        let llamada = Parada(), undo = undo!
        await red.para(.volverAPagar, en: llamada)
        await finanzas.cortaAlBorrar(true)
        let deshacer = Task { await undo.undo() }
        let llego = await llamada.llega(en: .seconds(5))
        XCTAssertTrue(llego, "No llega a volver a pagarlo")
        let (otraFinanza, otro) = await otroDispositivo()
        let delOtro = await otro.markPaid(try XCTUnwrap(otro.schedule.month(MonthKey(year: 2026, month: 12)).all.first), from: cuenta,
                                          finance: otraFinanza)
        await llamada.sigue()
        let primero = await deshacer.value
        XCTAssertFalse(primero)
        XCTAssertEqual(undo.notice?.action, "Reintentar", "Sin red al borrar la copia, se puede reintentar")
        let apuntados = try await gastos()
        XCTAssertEqual(apuntados.count, 2)

        await finanzas.cortaAlBorrar(false)
        let reintento = await undo.undo()
        XCTAssertFalse(reintento)
        XCTAssertEqual(undo.notice?.text, UndoCenter.changedText)
        let hay = try await gastos()
        XCTAssertEqual(hay.map(\.id), [try XCTUnwrap(delOtro?.movement.id)], "La copia se borra: solo queda el del otro dispositivo")
    }

    /// El servidor vuelve a pagarlo con la copia, pero se pierde la respuesta. «Reintentar» lo da por bueno: no borra la copia.
    func testDeshacerNoEstaPagadoConLaRespuestaPerdidaReintentarNoBorraLaCopia() async throws {
        try await prepara()
        let pagado = await planning.markPaid(try XCTUnwrap(pago), from: cuenta, finance: finance)
        let devuelto = await planning.giveBack(try XCTUnwrap(cargo), movement: try XCTUnwrap(pagado?.movement), finance: finance, undo: undo)
        XCTAssertTrue(devuelto)
        await red.corta(.volverAPagar, .despues)
        let primero = await undo.undo()
        XCTAssertFalse(primero)
        XCTAssertEqual(undo.notice?.action, "Reintentar")

        await red.corta(.volverAPagar, nil)
        let reintento = await undo.undo()
        XCTAssertTrue(reintento)
        let hay = try await gastos()
        XCTAssertEqual(hay.count, 1, "Queda la copia, una vez")
        XCTAssertEqual(pago?.status, .paid)
        XCTAssertEqual(cargo?.transactionId, hay.first?.id)
        XCTAssertEqual(cargo?.movementOrigin, .created)
    }

    /// Mientras se ofrece «Reintentar», la copia del borrado sigue apartada; cuando el aviso se va, ya no: la recarga la une.
    func testLaCopiaDelBorradoSeSueltaCuandoYaNoSePuedeReintentar() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        let borrado = await planning.delete(ajeno, finance: finance)
        XCTAssertTrue(borrado)
        await red.corta(.volverAPagar, .sinRed)
        await planning.undoDelete(finance: finance, undo: undo)
        XCTAssertTrue(undo.isPending)
        await red.corta(.volverAPagar, nil)
        await finance.load()
        await planning.syncCharges(movements: finance.recent, reread: true)
        XCTAssertEqual(pago?.status, .overdue, "Mientras se ofrece «Reintentar», la copia sigue apartada")

        undo.forget()
        await planning.syncCharges(movements: finance.recent, reread: true)
        XCTAssertEqual(pago?.status, .paid, "Sin aviso, la copia ya no está apartada")
    }

    /// Un movimiento rechazado («No es este movimiento») que se borra. Al deshacerlo se corta la red justo al guardar el rechazo:
    /// el aviso ofrece «Reintentar», y al reintentarlo el rechazo vuelve. Sin él, la app lo uniría otra vez a ese pago.
    func testDeshacerElBorradoSinRedAlGuardarElRechazoOfreceReintentar() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        _ = await planning.giveBack(try XCTUnwrap(cargo), movement: ajeno, finance: finance, undo: undo)
        await finance.load()
        let borrado = await planning.delete(try XCTUnwrap(finance.recent.first { $0.id == ajeno.id }), finance: finance)
        XCTAssertTrue(borrado)
        await red.corta(.rechazar, .sinRed)
        await planning.undoDelete(finance: finance, undo: undo)
        XCTAssertTrue(undo.isPending, "Sin red, el aviso ofrece «Reintentar»")
        XCTAssertEqual(undo.notice?.action, "Reintentar")

        // Mientras tanto la app recarga: no lo une al pago del que se dijo que no era.
        await finance.load()
        await planning.syncCharges(movements: finance.recent, reread: true)
        XCTAssertNil(cargo?.transactionId)

        await red.corta(.rechazar, nil)
        let deshecho = await undo.undo()
        XCTAssertTrue(deshecho)
        XCTAssertEqual(finance.recent.filter { $0.description == "Floristería El Patio" }.count, 1, "Vuelve una vez")
        let (otraFinanza, otro) = await otroDispositivo()
        await otro.syncCharges(movements: otraFinanza.recent)
        XCTAssertNil(otro.charges.first?.transactionId, "El rechazo ha vuelto: tampoco se unen en otro dispositivo")
    }

    /// Borrar el movimiento que paga y deshacerlo con la red cortada al volver a pagar: «Reintentar» lo acaba.
    func testDeshacerElBorradoSinRedAlVolverAPagarOfreceReintentar() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        let borrado = await planning.delete(ajeno, finance: finance)
        XCTAssertTrue(borrado)
        await red.corta(.volverAPagar, .sinRed)
        await planning.undoDelete(finance: finance, undo: undo)
        XCTAssertTrue(undo.isPending, "Sin red, el aviso ofrece «Reintentar»")
        XCTAssertEqual(pago?.status, .overdue)

        await red.corta(.volverAPagar, nil)
        let deshecho = await undo.undo()
        XCTAssertTrue(deshecho)
        XCTAssertEqual(pago?.status, .paid)
        XCTAssertEqual(cargo?.movementOrigin, .matched)
        let hay = try await gastos()
        XCTAssertEqual(hay.count, 1, "Reintentar no lo apunta dos veces")
        XCTAssertEqual(cargo?.transactionId, hay.first?.id)
    }

    /// Mientras se deshace el borrado, la recarga que lanza apuntar el movimiento no lo une al pago del que se rechazó.
    func testMientrasSeDeshaceElBorradoNoSeEmparejaConElPagoRechazado() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        _ = await planning.giveBack(try XCTUnwrap(cargo), movement: ajeno, finance: finance, undo: undo)
        await finance.load()
        let borrado = await planning.delete(try XCTUnwrap(finance.recent.first { $0.id == ajeno.id }), finance: finance)
        XCTAssertTrue(borrado)
        let llamada = Parada(), planning = planning!, finance = finance!, undo = undo!
        await red.para(.rechazar, en: llamada)
        let deshacer = Task { await planning.undoDelete(finance: finance, undo: undo) }
        let llego = await llamada.llega(en: .seconds(5))
        XCTAssertTrue(llego, "No llega a guardar el rechazo")
        await planning.syncCharges(movements: finance.recent, reread: true)
        await llamada.sigue()
        await deshacer.value
        let guardados = try await servidor.recurringCharges(in: casa.id)
        XCTAssertEqual(guardados.compactMap(\.transactionId), [], "No se ha unido al pago del que se dijo que no era")
    }

    /// Si no llegan los rechazos del movimiento, no se borra: «Deshacer» los perdería.
    func testSiNoLleganLosRechazosNoSeBorra() async throws {
        try await prepara()
        let ajeno = try await apuntaUnoQueSeParece()
        await red.corta(.leerRechazos, .sinRed)
        let borrado = await planning.delete(ajeno, finance: finance)
        XCTAssertFalse(borrado)
        let hay = try await gastos()
        XCTAssertEqual(hay.map(\.id), [ajeno.id])
    }

    /// Otro dispositivo unió el movimiento al pago y este aún no lo sabe: al borrarlo se lee qué pagaba, y «Deshacer» lo vuelve a pagar.
    func testBorrarConLosCargosSinLeerVuelveAPagarAlDeshacer() async throws {
        try await prepara()
        let movimiento = try await servidor.addMovement(MovementDraft(accountId: cuenta, bookedOn: dia(19), amount: Money(minor: -5_500),
                                                                      description: "Floristería El Patio"), in: casa.id)
        await finance.load()
        let (otraFinanza, otro) = await otroDispositivo()
        await otro.syncCharges(movements: otraFinanza.recent)
        XCTAssertEqual(otro.charges.first?.transactionId, movimiento.id)
        XCTAssertNil(cargo?.transactionId, "Este dispositivo aún no lo sabe")

        let borrado = await planning.delete(movimiento, finance: finance)
        XCTAssertTrue(borrado)
        await planning.undoDelete(finance: finance, undo: undo)
        await planning.load()
        XCTAssertEqual(pago?.status, .paid, "«Deshacer» vuelve a pagarlo")
    }

    /// Borrar dos movimientos que pagan dos pagos a la vez: los dos vuelven a «por pagar», sin «Deshacer».
    func testBorrarVariosALaVezLosDevuelveAPorPagar() async throws {
        try await prepara()
        _ = try await servidor.createRecurring(RecurringSeries(householdId: casa.id, name: "Agua", kind: .essential, amount: Money(minor: 3_100),
                                                               startsOn: dia(18), pendingFrom: dia(1)))
        await planning.load()
        let delMes = planning.schedule.month(MonthKey(year: 2026, month: 12)).all
        XCTAssertEqual(delMes.count, 2)
        var pagados: [Movement] = []
        for item in delMes {
            if let hecho = await planning.markPaid(item, from: cuenta, finance: finance) { pagados.append(hecho.movement) }
        }
        XCTAssertEqual(pagados.count, 2)
        let borrados = await planning.delete(pagados, finance: finance)
        XCTAssertTrue(borrados)
        XCTAssertEqual(planning.schedule.month(MonthKey(year: 2026, month: 12)).all.map(\.status), [.overdue, .overdue])
        XCTAssertNil(finance.lastDeleted, "Sin «Deshacer»: la pregunta lo dice")
        XCTAssertEqual(finance.balances[cuenta]?.minor ?? 0, 0)
    }
}
