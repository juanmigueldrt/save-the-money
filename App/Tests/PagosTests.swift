import XCTest
import STMCore
@testable import SaveTheMoney

private actor AvisosApuntados: ReminderScheduling {
    private(set) var pagos: [PlannedReminder] = []

    func replace(with reminders: [PlannedReminder], prefix: String) async {
        if prefix == ReminderPlanner.prefix { pagos = reminders }
    }
}

/// Marcar un pago como pagado, deshacerlo y los pagos de una vez, con el servidor en memoria. Las mismas pruebas que
/// `PagosTest` en Android. Datos inventados.
@MainActor
final class PagosTests: XCTestCase {
    private var servidor = InMemoryBackend()
    private var casa = Household(name: "Casa")
    private var cuenta = UUID()
    private var finance: FinanceModel!
    private var planning: PlanningModel!
    private let avisos = AvisosApuntados()
    private let hoy = CalendarDay(year: 2026, month: 12, day: 21)!

    override func setUp() async throws {
        servidor = InMemoryBackend()
        _ = try await servidor.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        casa = try await servidor.createHousehold(name: "Casa")
        cuenta = try await servidor.createAccount(AccountDraft(name: "Cuenta"), in: casa.id).id
        finance = FinanceModel(household: casa, service: servidor)
        planning = modelo()
    }

    private func modelo() -> PlanningModel {
        let hoy = hoy
        return PlanningModel(household: casa, recurring: servidor, goals: servidor, reminders: avisos, today: { hoy })
    }

    private func dia(_ mes: Int, _ dia: Int) -> CalendarDay { CalendarDay(year: 2026, month: mes, day: dia)! }

    private func serie(_ nombre: String, _ empieza: CalendarDay, unaVez: Bool = false) -> RecurringSeries {
        RecurringSeries(householdId: casa.id, name: nombre, kind: .essential, amount: Money(minor: 6_420), startsOn: empieza,
                        endsOn: unaVez ? empieza : nil, pendingFrom: dia(12, 1))
    }

    private func prepara(_ series: RecurringSeries...) async throws {
        for item in series { _ = try await servidor.createRecurring(item) }
        await finance.load()
        await planning.load()
    }

    private var delMes: [ScheduledPayment] { planning.schedule.month(MonthKey(year: 2026, month: 12)).all }
    private func unico(_ line: UInt = #line) throws -> ScheduledPayment {
        XCTAssertEqual(delMes.count, 1, line: line)
        return try XCTUnwrap(delMes.first, line: line)
    }
    private func cargos() async throws -> [RecurringCharge] { try await servidor.recurringCharges(in: casa.id) }
    private func marca(_ pago: ScheduledPayment) async -> PaidCharge? { await planning.markPaid(pago, from: cuenta, finance: finance) }
    private var saldo: Int { finance.balances[cuenta]?.minor ?? 0 }

    func testMarcarAntesDeSuDiaApuntaElMovimientoHoyYSeDeshace() async throws {
        try await prepara(serie("Luz", dia(12, 23)))
        XCTAssertEqual(try unico().status, .due)
        var primerAviso = await avisos.pagos.first?.fireOn
        XCTAssertEqual(primerAviso, dia(12, 22))

        let pagado = await marca(try unico())
        let paid = try XCTUnwrap(pagado)
        XCTAssertEqual(paid.movement.bookedOn, hoy, "lleva la fecha de hoy, no la de un día que no ha llegado")
        XCTAssertEqual(saldo, -6_420)
        XCTAssertEqual(try unico().status, .paid)
        XCTAssertFalse(planning.upcoming.contains { $0.due == dia(12, 23) }, "ya no está entre los próximos")
        primerAviso = await avisos.pagos.first?.fireOn
        XCTAssertEqual(primerAviso, CalendarDay(year: 2027, month: 1, day: 22), "de lo pagado no se avisa")

        let deshecho = await planning.undoPaid(paid, finance: finance)
        XCTAssertTrue(deshecho)
        XCTAssertEqual(saldo, 0)
        XCTAssertNil(finance.lastDeleted, "Movimientos no ofrece deshacer lo deshecho")
        XCTAssertEqual(try unico().status, .due)
        XCTAssertTrue(planning.pending.isEmpty, "un cargo que no ha llegado no pide confirmación")
        primerAviso = await avisos.pagos.first?.fireOn
        XCTAssertEqual(primerAviso, dia(12, 22))

        _ = await marca(try unico())
        let guardados = try await cargos()
        XCTAssertEqual(guardados.count, 1, "repetir no crea otro cargo")
        XCTAssertEqual(saldo, -6_420)
    }

    func testLoVencidoSeApuntaConSuFecha() async throws {
        try await prepara(serie("Comunidad", dia(12, 18)))
        XCTAssertEqual(try unico().status, .overdue)
        let paid = await marca(try unico())
        XCTAssertEqual(paid?.movement.bookedOn, dia(12, 18))
        XCTAssertTrue(planning.pending.isEmpty)
    }

    /// Otro dispositivo lo pagó mientras este lo tenía delante: no se paga dos veces y se ve lo que hay.
    func testSiYaLoPagoOtroDispositivoNoSeDuplica() async throws {
        try await prepara(serie("Luz", dia(12, 23)))
        let visto = try unico()
        let otro = modelo()
        await otro.load()
        _ = await otro.markPaid(visto, from: cuenta, finance: finance)
        let repetido = await marca(visto)
        XCTAssertNil(repetido)
        XCTAssertEqual(planning.error, AppError.movementChanged.text)
        XCTAssertEqual(try unico().status, .paid)
        XCTAssertEqual(saldo, -6_420)
    }

    /// También si faltaban más días de los que mira el emparejado automático.
    func testSiDeshacerNoBorraElMovimientoSigueComoPagado() async throws {
        for (nombre, vence) in [("Luz", dia(12, 21)), ("Matrícula", dia(12, 30))] {
            try await setUp()
            try await prepara(serie(nombre, vence))
            let pagado = await marca(try unico())
            let paid = try XCTUnwrap(pagado)
            await servidor.failCalls("deleteMovement(_:)")
            let deshecho = await planning.undoPaid(paid, finance: finance)
            XCTAssertFalse(deshecho)
            XCTAssertEqual(planning.error, AppError.network.text)
            XCTAssertEqual(try unico().status, .paid, nombre)
            let guardados = try await cargos()
            XCTAssertEqual(guardados.map(\.transactionId), [paid.movement.id])
            XCTAssertEqual(saldo, -6_420)
        }
    }

    func testUnPagoDeUnaVezSoloSaleUnDiaYAlMoverloNoSeRepite() async throws {
        try await prepara(serie("Matrícula", dia(12, 18), unaVez: true))
        var item = try XCTUnwrap(planning.series.first)
        XCTAssertTrue(item.isOneOff)
        XCTAssertEqual(item.frequencyTitle, "Una vez")
        XCTAssertEqual(delMes.count, 1)
        XCTAssertNil(item.nextDue(onOrAfter: hoy))
        XCTAssertEqual(planning.finishedSeries, [item], "ya pasó: va con los archivados")

        item.startsOn = dia(12, 30)
        item.endsOn = dia(12, 30)
        let guardado = await planning.save(item)
        XCTAssertTrue(guardado)
        XCTAssertEqual(delMes.map(\.due), [dia(12, 30)])
        XCTAssertTrue(planning.pending.isEmpty)
        let guardados = try await cargos()
        XCTAssertEqual(guardados.map(\.status), [.skipped])
        XCTAssertTrue(planning.finishedSeries.isEmpty)
    }

    func testLaTarjetaDistingueVaciaErrorYLista() async throws {
        guard case .loading = PaymentsCardData.state(planning) else { return XCTFail("aún no se ha pedido nada") }
        try await prepara()
        guard case .empty = PaymentsCardData.state(planning) else { return XCTFail("sin pagos") }
        await planning.save(serie("Luz", dia(12, 23)))
        guard case .ready(let data) = PaymentsCardData.state(planning) else { return XCTFail("con un pago") }
        XCTAssertEqual(data.month.openTotal.minor, -6_420)
        XCTAssertEqual(data.week.openTotal.minor, -6_420)
        XCTAssertEqual(data.next?.series.name, "Luz")
        XCTAssertEqual(data.nextThisWeek?.series.name, "Luz")
        XCTAssertEqual(data.overdue, 0)
    }

    /// Sin los cargos, lo ya pagado parecería vencido: es mejor decir que no llegan.
    func testSinLosCargosEsError() async throws {
        await servidor.failCalls("recurringCharges(in:)")
        try await prepara(serie("Luz", dia(12, 18)))
        guard case .failed = PaymentsCardData.state(planning) else { return XCTFail("faltan los cargos") }
        await servidor.clearFailures()
        await planning.load()
        XCTAssertNil(planning.loadError)
        await servidor.failCalls("recurringCharges(in:)")
        await planning.load()
        XCTAssertNotNil(planning.loadError)
        guard case .ready = PaymentsCardData.state(planning) else { return XCTFail("lo que había se sigue viendo") }
    }

    func testCuandoVence() {
        let textos = [(21, "Hoy"), (22, "Mañana"), (26, "En 5 días"), (20, "Venció ayer"), (18, "Venció hace 3 días")]
        for (d, texto) in textos { XCTAssertEqual(dia(12, d).dueText(from: hoy), texto) }
    }
}
