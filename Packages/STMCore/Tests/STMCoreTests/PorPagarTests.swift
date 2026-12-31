import XCTest
@testable import STMCore

/// Devolver un pago a «por pagar» en el servidor en memoria, que hace lo mismo que `20261224130000_orc490_por_pagar.sql`
/// (ORC-490, docs/decisiones/pagos.md). Datos inventados.
final class PorPagarTests: XCTestCase {
    private var backend: InMemoryBackend!
    private var house: UUID!
    private var account: UUID!
    private var series: RecurringSeries!
    private let due = CalendarDay(year: 2026, month: 12, day: 18)!

    override func setUp() async throws {
        backend = InMemoryBackend()
        _ = try await backend.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        house = try await backend.createHousehold(name: "Casa").id
        account = try await backend.createAccount(AccountDraft(name: "Nómina"), in: house).id
        series = try await backend.createRecurring(RecurringSeries(householdId: house, name: "Comunidad", kind: .essential,
                                                                   amount: Money(minor: 5_500), startsOn: due))
    }

    private func charge() async throws -> RecurringCharge {
        let all = try await backend.recurringCharges(in: house)
        return try XCTUnwrap(all.first { $0.dueOn == due })
    }

    private func pending() async throws -> RecurringCharge {
        if let stored = try await backend.recurringCharges(in: house).first(where: { $0.dueOn == due }) { return stored }
        let created = try await backend.createCharges([RecurringCharge(householdId: house, seriesId: series.id, dueOn: due,
                                                                       amount: Money(minor: -5_500))])
        return try XCTUnwrap(created.first)
    }

    private func movement(_ amount: Int = -5_500, on day: CalendarDay? = nil) async throws -> Movement {
        try await backend.addMovement(MovementDraft(accountId: account, bookedOn: day ?? due, amount: Money(minor: amount),
                                                    description: "Floristería El Patio"), in: house)
    }

    private func movements() async throws -> [Movement] {
        try await backend.movements(in: house, accountId: nil, limit: 100)
    }

    func testUnMovimientoQueYaEstabaSeQuedaYNoSeVuelvenAUnir() async throws {
        let ajeno = try await movement(-5_000)
        let unido = try await backend.updateCharge(try await pending(), status: .confirmed, transactionId: ajeno.id)
        XCTAssertEqual(unido.movementOrigin, .matched)

        let vuelto = try await backend.unpayCharge(unido.id, movement: ajeno.id, seen: ajeno.updatedAt, origin: .matched)
        XCTAssertEqual(vuelto.first?.status, .pending)
        XCTAssertNil(vuelto.first?.transactionId)
        XCTAssertEqual(vuelto.first?.amount, Money(minor: -5_500), "Vuelve con el previsto")
        let quedan = try await movements()
        XCTAssertEqual(quedan.map(\.id), [ajeno.id], "El movimiento sigue en su sitio")

        // El servidor no acepta volver a unirlos, venga de donde venga.
        do {
            _ = try await backend.updateCharge(try await charge(), status: .confirmed, transactionId: ajeno.id)
            XCTFail("Ha vuelto a unir un movimiento rechazado")
        } catch AppError.notThisMovement {}
        // Otro movimiento, el de verdad, sí.
        let deVerdad = try await movement()
        let pagado = try await backend.updateCharge(try await charge(), status: .confirmed, transactionId: deVerdad.id)
        XCTAssertEqual(pagado.transactionId, deVerdad.id)
    }

    func testElQueApuntoLaAppSeBorraConEl() async throws {
        let creado = try await backend.confirmCharge(try await pending().id, with: MovementDraft(
            accountId: account, bookedOn: due, amount: Money(minor: -5_500), description: "Comunidad"))
        let pagado = try await charge()
        XCTAssertEqual(pagado.movementOrigin, .created)
        _ = try await backend.unpayCharge(pagado.id, movement: creado.id, seen: creado.updatedAt, origin: .created)
        let quedan = try await movements()
        XCTAssertTrue(quedan.isEmpty, "Se borra el movimiento que apuntó la app")
        let vuelto = try await charge()
        XCTAssertEqual(vuelto.status, .pending)
    }

    func testPagadoSinMovimientoVuelveSinBorrarNada() async throws {
        let creado = try await backend.confirmCharge(try await pending().id, with: MovementDraft(
            accountId: account, bookedOn: due, amount: Money(minor: -5_500), description: "Comunidad"))
        try await backend.deleteAccount(account)
        let sinMovimiento = try await charge()
        XCTAssertEqual(sinMovimiento.status, .confirmed, "Al borrar la cuenta, sus cargos siguen pagados")
        XCTAssertNil(sinMovimiento.transactionId)
        XCTAssertNotEqual(creado.id, sinMovimiento.transactionId)
        let vuelto = try await backend.unpayCharge(sinMovimiento.id, movement: nil, seen: nil, origin: nil)
        XCTAssertEqual(vuelto.first?.status, .pending)
    }

    func testSiHaCambiadoNoSeSueltaNiSeBorra() async throws {
        let creado = try await backend.confirmCharge(try await pending().id, with: MovementDraft(
            accountId: account, bookedOn: due, amount: Money(minor: -5_500), description: "Comunidad"))
        do {
            _ = try await backend.unpayCharge(try await charge().id, movement: creado.id, seen: "otra", origin: .created)
            XCTFail("Con otra versión del movimiento no se suelta")
        } catch AppError.movementChanged {}
        do {
            _ = try await backend.unpayCharge(try await charge().id, movement: creado.id, seen: creado.updatedAt, origin: .matched)
            XCTFail("Con otro origen no se suelta")
        } catch AppError.movementChanged {}
        let sigue = try await charge()
        XCTAssertEqual(sigue.status, .confirmed)
        let quedan = try await movements()
        XCTAssertEqual(quedan.count, 1)
    }

    func testDeshacerLoDejaComoEstaba() async throws {
        let ajeno = try await movement()
        let unido = try await backend.updateCharge(try await pending(), status: .confirmed, transactionId: ajeno.id)
        _ = try await backend.unpayCharge(unido.id, movement: ajeno.id, seen: ajeno.updatedAt, origin: .matched)
        let otraVez = try await backend.relinkCharge(unido.id, movement: ajeno.id, origin: .matched, amount: nil)
        XCTAssertEqual(otraVez.first?.transactionId, ajeno.id)
        XCTAssertEqual(otraVez.first?.movementOrigin, .matched)
        // El rechazo se ha quitado: se puede soltar y volver a unir.
        let rechazos = try await backend.chargeRejections(in: house, movement: ajeno.id)
        XCTAssertTrue(rechazos.isEmpty)
    }

    func testBorrarElMovimientoQuePagaLoDevuelveYDeshacerLoVuelveAPagar() async throws {
        let ajeno = try await movement(-5_000)
        let unido = try await backend.updateCharge(try await pending(), status: .confirmed, transactionId: ajeno.id)
        XCTAssertEqual(unido.amount, Money(minor: -5_500))
        try await backend.deleteMovement(ajeno.id)
        let vuelto = try await charge()
        XCTAssertEqual(vuelto.status, .pending)
        XCTAssertNil(vuelto.movementOrigin)
        XCTAssertEqual(vuelto.amount, Money(minor: -5_500))

        // «Deshacer» apunta otra vez el movimiento, con otro id, y lo vuelve a unir con el mismo origen.
        let otraVez = try await movement(-5_000)
        let pagado = try await backend.relinkCharge(vuelto.id, movement: otraVez.id, origin: .matched, amount: nil)
        XCTAssertEqual(pagado.first?.status, .confirmed)
        XCTAssertEqual(pagado.first?.amount, Money(minor: -5_000), "Con el importe del movimiento")
    }

    func testLosRechazosVuelvenConElMovimientoAlDeshacerSuBorrado() async throws {
        let ajeno = try await movement()
        let unido = try await backend.updateCharge(try await pending(), status: .confirmed, transactionId: ajeno.id)
        _ = try await backend.unpayCharge(unido.id, movement: ajeno.id, seen: ajeno.updatedAt, origin: .matched)
        let leidos = try await backend.chargeRejections(in: house, movement: ajeno.id)
        XCTAssertEqual(leidos.count, 1)
        try await backend.deleteMovement(ajeno.id)
        let otraVez = try await movement()
        try await backend.addRejections(leidos.map { var r = $0; r.transactionId = otraVez.id; return r })
        do {
            _ = try await backend.updateCharge(try await charge(), status: .confirmed, transactionId: otraVez.id)
            XCTFail("El movimiento que vuelve sigue rechazado")
        } catch AppError.notThisMovement {}
    }

    func testElRechazoValeEnElMismoPeriodoYNoEnElSiguiente() {
        let mensual = RecurringSeries(householdId: UUID(), name: "Luz", amount: Money(minor: 6_420), startsOn: due)
        let r = ChargeRejection(householdId: mensual.householdId, seriesId: mensual.id, dueOn: due, transactionId: UUID())
        XCTAssertTrue(r.applies(to: CalendarDay(year: 2026, month: 12, day: 2)!, of: mensual), "Mismo mes")
        XCTAssertTrue(r.applies(to: CalendarDay(year: 2027, month: 1, day: 1)!, of: mensual), "A menos de medio mes")
        XCTAssertFalse(r.applies(to: CalendarDay(year: 2027, month: 1, day: 18)!, of: mensual), "El mes siguiente")
        let semanal = RecurringSeries(householdId: UUID(), name: "Clases", amount: Money(minor: 2_000),
                                      recurrence: Recurrence(every: 1, unit: .week), startsOn: due)
        let s = ChargeRejection(householdId: semanal.householdId, seriesId: semanal.id, dueOn: due, transactionId: UUID())
        XCTAssertFalse(s.applies(to: due.adding(days: 7), of: semanal), "Un movimiento entre dos semanas puede pagar la otra")
        let unaVez = RecurringSeries(householdId: UUID(), name: "Matrícula", amount: Money(minor: 30_000), startsOn: due, endsOn: due)
        let u = ChargeRejection(householdId: unaVez.householdId, seriesId: unaVez.id, dueOn: due, transactionId: UUID())
        XCTAssertTrue(u.applies(to: due.adding(days: 90), of: unaVez), "En un pago de una vez, a todos sus cargos")
    }

    func testElOrigenYElPrevistoSeLeenDelServidor() throws {
        let json = #"{"id":"7B0B4C53-5A1E-4D5B-9C1E-6B1E1A0F0001","household_id":"7B0B4C53-5A1E-4D5B-9C1E-6B1E1A0F0002","series_id":"7B0B4C53-5A1E-4D5B-9C1E-6B1E1A0F0003","due_on":"2026-12-18","amount_minor":-5000,"expected_minor":-5500,"status":"confirmed","transaction_id":"7B0B4C53-5A1E-4D5B-9C1E-6B1E1A0F0004","movement_origin":"matched","updated_at":"2026-12-18T10:00:00.123456+00:00"}"#
        let charge = try JSONDecoder().decode(RecurringCharge.self, from: Data(json.utf8))
        XCTAssertEqual(charge.movementOrigin, .matched)
        XCTAssertEqual(charge.planned, Money(minor: -5_500))
        let again = try JSONDecoder().decode(RecurringCharge.self, from: JSONEncoder().encode(charge))
        XCTAssertEqual(again, charge)
    }

    // MARK: El pago cambió de día después de pagarse (ORC-497 para un cargo, como `private.charge_to_new_day`)

    /// Paga el cargo del día 18 con un movimiento ajeno y cambia el pago al día `day` del mismo mes.
    private func pagadoYCambiadoAl(_ day: Int, archived: Bool = false) async throws -> (RecurringCharge, Movement) {
        let ajeno = try await movement()
        let unido = try await backend.updateCharge(try await pending(), status: .confirmed, transactionId: ajeno.id)
        let stored = try await backend.recurringSeries(in: house)
        var changed = try XCTUnwrap(stored.first)
        changed.startsOn = CalendarDay(year: 2026, month: 12, day: day)!
        if archived { changed.archivedAt = Date() }
        series = try await backend.updateRecurring(changed)
        return (unido, ajeno)
    }

    func testSiCambioDeDiaVuelvePorPagarEnSuDiaNuevoYElViejoSeSalta() async throws {
        let (unido, ajeno) = try await pagadoYCambiadoAl(22)
        let vueltos = try await backend.unpayCharge(unido.id, movement: ajeno.id, seen: ajeno.updatedAt, origin: .matched)
        let nuevo = CalendarDay(year: 2026, month: 12, day: 22)!
        XCTAssertEqual(vueltos.map(\.dueOn), [due, nuevo])
        XCTAssertEqual(vueltos.map(\.status), [.skipped, .pending], "El viejo se salta y el nuevo queda por pagar")
        XCTAssertEqual(vueltos.last?.amount, Money(minor: -5_500))
        let todos = try await backend.recurringCharges(in: house)
        XCTAssertEqual(Set(todos.map(\.dueOn)), [due, nuevo])

        // Repetirlo devuelve lo mismo, sin apuntar otro.
        let otraVez = try await backend.unpayCharge(unido.id, movement: ajeno.id, seen: ajeno.updatedAt, origin: .matched)
        XCTAssertEqual(otraVez.map(\.id), vueltos.map(\.id))
        let despues = try await backend.recurringCharges(in: house)
        XCTAssertEqual(despues.count, 2)

        // «Deshacer» lo vuelve a pagar en su día, y el nuevo se salta otra vez.
        let pagados = try await backend.relinkCharge(unido.id, movement: ajeno.id, origin: .matched, amount: nil)
        XCTAssertEqual(pagados.map(\.status), [.confirmed, .skipped])
    }

    func testSiCambioDeDiaYSuMesYaLoCubreOtroPagoSeSaltaSinMudarse() async throws {
        let (unido, ajeno) = try await pagadoYCambiadoAl(22)
        let nuevo = try await backend.createCharges([RecurringCharge(householdId: house, seriesId: series.id,
                                                                     dueOn: CalendarDay(year: 2026, month: 12, day: 22)!,
                                                                     amount: Money(minor: -5_500))])
        let otro = try await movement(on: CalendarDay(year: 2026, month: 12, day: 22)!)
        _ = try await backend.updateCharge(try XCTUnwrap(nuevo.first), status: .confirmed, transactionId: otro.id)

        let vueltos = try await backend.unpayCharge(unido.id, movement: ajeno.id, seen: ajeno.updatedAt, origin: .matched)
        XCTAssertEqual(vueltos.map(\.status), [.skipped], "No queda nada por pagar: ya está pagado el día 22")
        let pendientes = try await backend.recurringCharges(in: house).filter(\.isPending)
        XCTAssertTrue(pendientes.isEmpty)
    }

    func testSiSuDiaSigueSiendoDelPagoVuelveEnSuDia() async throws {
        let ajeno = try await movement()
        let unido = try await backend.updateCharge(try await pending(), status: .confirmed, transactionId: ajeno.id)
        let vueltos = try await backend.unpayCharge(unido.id, movement: ajeno.id, seen: ajeno.updatedAt, origin: .matched)
        XCTAssertEqual(vueltos.map(\.dueOn), [due])
        XCTAssertEqual(vueltos.map(\.status), [.pending])
    }

    func testArchivadoConElDiaNuevoAunPorLlegarSeQuedaEnSuDia() async throws {
        // Cambiado al día 31 de un mes que aún no ha llegado: nadie lo apuntará al llegar.
        let lejos = CalendarDay(year: 2099, month: 3, day: 10)!
        let ajeno = try await movement(on: lejos)
        let creado = try await backend.createCharges([RecurringCharge(householdId: house, seriesId: series.id, dueOn: lejos,
                                                                      amount: Money(minor: -5_500))])
        let unido = try await backend.updateCharge(try XCTUnwrap(creado.first), status: .confirmed, transactionId: ajeno.id)
        let stored = try await backend.recurringSeries(in: house)
        var changed = try XCTUnwrap(stored.first)
        changed.startsOn = CalendarDay(year: 2026, month: 12, day: 20)!
        changed.archivedAt = Date()
        series = try await backend.updateRecurring(changed)
        let vueltos = try await backend.unpayCharge(unido.id, movement: ajeno.id, seen: ajeno.updatedAt, origin: .matched)
        XCTAssertEqual(vueltos.map(\.dueOn), [lejos])
        XCTAssertEqual(vueltos.map(\.status), [.pending])
    }

    func testSiOtroPagadoDelMismoMesYaNoEsDiaDelPagoSeSaltaSinMudarse() async throws {
        // Pagado también el día 5, que tampoco es ya del pago: el mes está cubierto.
        let cinco = CalendarDay(year: 2026, month: 12, day: 5)!
        let otro = try await movement(on: cinco)
        let creado = try await backend.createCharges([RecurringCharge(householdId: house, seriesId: series.id, dueOn: cinco,
                                                                      amount: Money(minor: -5_500))])
        _ = try await backend.updateCharge(try XCTUnwrap(creado.first), status: .confirmed, transactionId: otro.id)
        let (unido, ajeno) = try await pagadoYCambiadoAl(22)
        let vueltos = try await backend.unpayCharge(unido.id, movement: ajeno.id, seen: ajeno.updatedAt, origin: .matched)
        XCTAssertEqual(vueltos.map(\.status), [.skipped])
    }

    func testCadaDosMesesSiElDiaNuevoCercanoYaEstaPagadoSeSalta() async throws {
        let ajeno = try await movement()
        let unido = try await backend.updateCharge(try await pending(), status: .confirmed, transactionId: ajeno.id)
        // Ahora cada 2 meses desde el 3 de enero: el día nuevo cercano es ese, y ya está pagado.
        let enero = CalendarDay(year: 2027, month: 1, day: 3)!
        let stored = try await backend.recurringSeries(in: house)
        var changed = try XCTUnwrap(stored.first)
        changed.startsOn = enero
        changed.recurrence = Recurrence(every: 2, unit: .month)
        series = try await backend.updateRecurring(changed)
        let creado = try await backend.createCharges([RecurringCharge(householdId: house, seriesId: series.id, dueOn: enero,
                                                                      amount: Money(minor: -5_500))])
        let otro = try await movement(on: enero)
        _ = try await backend.updateCharge(try XCTUnwrap(creado.first), status: .confirmed, transactionId: otro.id)
        let vueltos = try await backend.unpayCharge(unido.id, movement: ajeno.id, seen: ajeno.updatedAt, origin: .matched)
        XCTAssertEqual(vueltos.map(\.status), [.skipped])
    }

    func testBorrarElMovimientoQuePagaUnPagoQueCambioDeDiaLoMudaAlDiaNuevo() async throws {
        let (_, ajeno) = try await pagadoYCambiadoAl(22)
        try await backend.deleteMovement(ajeno.id)
        let todos = try await backend.recurringCharges(in: house).sorted { $0.dueOn < $1.dueOn }
        XCTAssertEqual(todos.map(\.dueOn), [due, CalendarDay(year: 2026, month: 12, day: 22)!])
        XCTAssertEqual(todos.map(\.status), [.skipped, .pending])
    }

    // MARK: «Deshacer» un pago recién marcado (`undo_recurring_charge`)

    private func marcado() async throws -> (RecurringCharge, Movement) {
        let creado = try await backend.confirmCharge(try await pending().id, with: MovementDraft(
            accountId: account, bookedOn: due, amount: Money(minor: -5_500), description: "Comunidad"))
        return (try await charge(), creado)
    }

    func testDeshacerUnPagoMarcadoLoDevuelveYBorraSuMovimiento() async throws {
        let (pagado, creado) = try await marcado()
        let vueltos = try await backend.undoCharge(movement: creado.id, seen: creado.updatedAt)
        XCTAssertEqual(vueltos.map(\.id), [pagado.id])
        XCTAssertEqual(vueltos.first?.status, .pending)
        XCTAssertNil(vueltos.first?.transactionId)
        let quedan = try await movements()
        XCTAssertTrue(quedan.isEmpty, "Se borra el movimiento que apuntó la app")

        // Repetirlo (se perdió la respuesta): el movimiento ya no está, no devuelve nada y no cambia nada.
        let otraVez = try await backend.undoCharge(movement: creado.id, seen: creado.updatedAt)
        XCTAssertTrue(otraVez.isEmpty)
        let sigue = try await charge()
        XCTAssertEqual(sigue.status, .pending)
    }

    func testDeshacerConElMovimientoCambiadoNoSueltaNiBorra() async throws {
        let (pagado, creado) = try await marcado()
        var editado = creado
        editado.description = "Comunidad de enero"
        _ = try await backend.updateMovement(editado)
        do {
            _ = try await backend.undoCharge(movement: creado.id, seen: creado.updatedAt)
            XCTFail("Ha deshecho con un movimiento que cambió en otro dispositivo")
        } catch AppError.movementChanged {}
        let sigue = try await charge()
        XCTAssertEqual(sigue.status, .confirmed)
        XCTAssertEqual(sigue.transactionId, creado.id)
        XCTAssertEqual(sigue.id, pagado.id)
        let quedan = try await movements()
        XCTAssertEqual(quedan.map(\.id), [creado.id], "El movimiento no se borra")
    }

    func testDeshacerConUnMovimientoQueNoPagaNadaEsQueHaCambiado() async throws {
        let suelto = try await movement()
        do {
            _ = try await backend.undoCharge(movement: suelto.id, seen: suelto.updatedAt)
            XCTFail("Ha deshecho sin cargo")
        } catch AppError.movementChanged {}
        let quedan = try await movements()
        XCTAssertEqual(quedan.map(\.id), [suelto.id])
    }

    /// El cargo se busca por el movimiento: si el pago cambió de día, vuelve por pagar en el nuevo y el viejo se salta.
    func testDeshacerUnPagoQueCambioDeDiaLoMudaAlDiaNuevo() async throws {
        let (_, creado) = try await marcado()
        var changed = series!
        changed.startsOn = CalendarDay(year: 2026, month: 12, day: 22)!
        series = try await backend.updateRecurring(changed)
        let vueltos = try await backend.undoCharge(movement: creado.id, seen: creado.updatedAt)
        XCTAssertEqual(vueltos.map(\.dueOn), [due, CalendarDay(year: 2026, month: 12, day: 22)!])
        XCTAssertEqual(vueltos.map(\.status), [.skipped, .pending])
        let quedan = try await movements()
        XCTAssertTrue(quedan.isEmpty)
    }

    /// Como el servidor: con un movimiento que ya no está, el cargo pagado con él no se suelta aunque no llegue su versión (STM05).
    func testConUnMovimientoQueYaNoEstaYSinVersionNoSeSuelta() async throws {
        let ajeno = try await movement(-5_000)
        let unido = try await backend.updateCharge(try await pending(), status: .confirmed, transactionId: ajeno.id)
        await backend.quitaSinTocarLosCargos(ajeno.id)
        do {
            _ = try await backend.unpayCharge(unido.id, movement: ajeno.id, seen: nil, origin: .matched)
            XCTFail("Lo ha soltado sin el movimiento")
        } catch AppError.movementChanged {}
        let ahora = try await charge()
        XCTAssertEqual(ahora.status, .confirmed)
    }
}

private extension InMemoryBackend {
    /// La fila desaparece sin pasar por `deleteMovement`, que devolvería el cargo a «por pagar».
    func quitaSinTocarLosCargos(_ id: UUID) { financeMovements.removeAll { $0.id == id } }
}
