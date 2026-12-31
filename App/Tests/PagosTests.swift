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
    /// El mismo, para cortarle los pagos fijos.
    private var red: ServidorCortado!
    private var casa = Household(name: "Casa")
    private var cuenta = UUID()
    private var finance: FinanceModel!
    private var planning: PlanningModel!
    private let avisos = AvisosApuntados()
    private let hoy = CalendarDay(year: 2026, month: 12, day: 21)!

    override func setUp() async throws {
        servidor = InMemoryBackend()
        red = ServidorCortado(servidor)
        _ = try await servidor.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        casa = try await servidor.createHousehold(name: "Casa")
        cuenta = try await servidor.createAccount(AccountDraft(name: "Cuenta"), in: casa.id).id
        finance = FinanceModel(household: casa, service: servidor)
        planning = modelo()
    }

    private func modelo() -> PlanningModel {
        let hoy = hoy
        return PlanningModel(household: casa, recurring: red, goals: servidor, reminders: avisos, today: { hoy })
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

    /// Sin conexión no cambia nada y «Reintentar» lo acaba. También si faltaban más días de los que mira el emparejado automático.
    func testDeshacerSinConexionSigueComoPagadoYReintentarLoAcaba() async throws {
        for (nombre, vence) in [("Luz", dia(12, 21)), ("Matrícula", dia(12, 30))] {
            try await setUp()
            try await prepara(serie(nombre, vence))
            let pagado = await marca(try unico())
            let paid = try XCTUnwrap(pagado)
            await red.corta(.deshacer, .sinRed)
            let deshecho = await planning.undoPaid(paid, finance: finance)
            XCTAssertFalse(deshecho)
            XCTAssertEqual(planning.error, AppError.network.text)
            XCTAssertEqual(try unico().status, .paid, nombre)
            let guardados = try await cargos()
            XCTAssertEqual(guardados.map(\.transactionId), [paid.movement.id])
            XCTAssertEqual(saldo, -6_420)

            await red.corta(.deshacer, nil)
            let otraVez = await planning.undoPaid(paid, finance: finance)
            XCTAssertTrue(otraVez, nombre)
            XCTAssertNotEqual(try unico().status, .paid, nombre)
            let hay = try await movimientos()
            XCTAssertTrue(hay.isEmpty, nombre)
            XCTAssertEqual(saldo, 0)
        }
    }

    /// El movimiento ha cambiado en otro dispositivo: no se borra, sigue pagado y sale el aviso de siempre.
    func testDeshacerConElMovimientoCambiadoEnOtroDispositivoNoLoBorra() async throws {
        try await prepara(serie("Luz", dia(12, 23)))
        let pagado = await marca(try unico())
        let paid = try XCTUnwrap(pagado)
        var editado = paid.movement
        editado.description = "Luz de diciembre"
        _ = try await servidor.updateMovement(editado)
        let deshecho = await planning.undoPaid(paid, finance: finance)
        XCTAssertFalse(deshecho)
        XCTAssertEqual(planning.error, AppError.movementChanged.text)
        XCTAssertEqual(try unico().status, .paid)
        let hay = try await movimientos()
        XCTAssertEqual(hay.map(\.id), [paid.movement.id])
        XCTAssertEqual(saldo, -6_420)
    }

    /// Otro dispositivo borró el movimiento: no hay nada que deshacer y se vuelven a leer los cargos, que el servidor ya devolvió.
    func testDeshacerConElMovimientoYaBorradoVuelveALeerLosCargos() async throws {
        try await prepara(serie("Luz", dia(12, 23)))
        let pagado = await marca(try unico())
        let paid = try XCTUnwrap(pagado)
        try await servidor.deleteMovement(paid.movement.id)
        await red.olvidaVeces()
        let deshecho = await planning.undoPaid(paid, finance: finance)
        XCTAssertTrue(deshecho)
        let lecturas = await red.veces[.leerCargos]
        XCTAssertEqual(lecturas, 1, "se vuelven a leer los cargos")
        XCTAssertEqual(try unico().status, .due)
        XCTAssertEqual(saldo, 0)
    }

    /// Otro dispositivo borró el movimiento y después lo pagó con otro: «Deshacer» ya no tiene nada que hacer. No dice que ha
    /// cambiado ni suelta el pago del otro: se ve cómo ha quedado.
    func testDeshacerConElMovimientoBorradoYPagadoConOtroNoLoSuelta() async throws {
        try await prepara(serie("Luz", dia(12, 23)))
        let pagado = await marca(try unico())
        let paid = try XCTUnwrap(pagado)
        try await servidor.deleteMovement(paid.movement.id)
        let otro = try await servidor.addMovement(MovementDraft(accountId: cuenta, bookedOn: hoy, amount: Money(minor: -6_420),
                                                                description: "Recibo de la luz"), in: casa.id)
        let guardados = try await cargos()
        let suelto = try XCTUnwrap(guardados.first { $0.dueOn == dia(12, 23) })
        _ = try await servidor.updateCharge(suelto, status: .confirmed, transactionId: otro.id)
        let deshecho = await planning.undoPaid(paid, finance: finance)
        XCTAssertTrue(deshecho, "No hay nada que deshacer: no es un error")
        XCTAssertNil(planning.error)
        XCTAssertEqual(try unico().status, .paid)
        XCTAssertEqual(try unico().charge?.transactionId, otro.id, "Sigue pagado con el del otro dispositivo")
        let hay = try await movimientos()
        XCTAssertEqual(hay.map(\.id), [otro.id])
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

    // MARK: Respuestas perdidas

    private func movimientos() async throws -> [Movement] { try await servidor.allMovements(in: casa.id) }

    /// El pago llegó y se perdió la respuesta: está hecho, y se puede deshacer.
    func testSiSePierdeLaRespuestaDelPagoEstaPagadoYSeDeshace() async throws {
        try await prepara(serie("Luz", dia(12, 23)))
        await red.corta(.confirmar, .despues)
        let pagado = await marca(try unico())
        let paid = try XCTUnwrap(pagado)
        XCTAssertNil(planning.error)
        XCTAssertEqual(try unico().status, .paid)
        XCTAssertEqual(saldo, -6_420)
        let deshecho = await planning.undoPaid(paid, finance: finance)
        XCTAssertTrue(deshecho)
        XCTAssertEqual(saldo, 0)
    }

    /// Tampoco se pudo mirar: al repetirlo se da por pagado, sin otro movimiento.
    func testRepetirUnPagoQueYaLlegoLoDaPorPagado() async throws {
        try await prepara(serie("Luz", dia(12, 23)))
        await red.corta(.confirmar, .despues)
        await red.corta(.leerCargos, .sinRed)
        let perdido = await marca(try unico())
        XCTAssertNil(perdido)
        XCTAssertEqual(planning.error, AppError.network.text)
        await red.corta(.confirmar, nil)
        await red.corta(.leerCargos, nil)
        let pagado = await marca(try unico())
        let hay = try await movimientos()
        XCTAssertEqual(hay.map(\.id), [pagado?.movement.id])
        XCTAssertEqual(try unico().status, .paid)
    }

    /// Otro dispositivo lo emparejó con uno importado: no es de este pago y no se ofrece borrarlo.
    func testPagadoConOtroMovimientoNoSeOfreceDeshacer() async throws {
        try await prepara(serie("Luz", dia(12, 18)))
        let visto = try unico()
        let importado = try await servidor.addMovement(MovementDraft(accountId: cuenta, bookedOn: dia(12, 18), amount: Money(minor: -6_420),
                                                                     description: "Luz", importHash: "huella"), in: casa.id)
        let otro = modelo()
        await otro.load()
        await otro.syncCharges(movements: [importado])
        let pagado = await marca(visto)
        XCTAssertNil(pagado)
        XCTAssertEqual(try unico().charge?.transactionId, importado.id)
        let hay = try await movimientos()
        XCTAssertEqual(hay.count, 1)
    }

    /// «Deshacer» llegó y se perdió la respuesta: está hecho. Volver a pagarlo apunta un solo movimiento. Con el pago adelantado,
    /// más de lo que mira el emparejado automático.
    func testDeshacerConLaRespuestaPerdidaYVolverAPagarNoDuplica() async throws {
        try await prepara(serie("Luz", dia(12, 30)))
        let pagado = await marca(try unico())
        let paid = try XCTUnwrap(pagado)
        await red.corta(.deshacer, .despues)
        let deshecho = await planning.undoPaid(paid, finance: finance)
        XCTAssertFalse(deshecho)
        XCTAssertEqual(planning.error, AppError.network.text)
        await red.corta(.deshacer, nil)
        await planning.load()
        let otraVez = await marca(try unico())
        let hay = try await movimientos()
        XCTAssertEqual(hay.map(\.id), [otraVez?.movement.id])
        XCTAssertEqual(saldo, -6_420)
    }

    /// Sin red, o se perdió la respuesta (y la lectura de después), y se vuelve a tocar «Deshacer»: lo acaba.
    func testRepetirDeshacerLoAcaba() async throws {
        for corte in ["sin red", "respuesta perdida"] {
            try await setUp()
            try await prepara(serie("Luz", dia(12, 30)))
            let pagado = await marca(try unico())
            let paid = try XCTUnwrap(pagado)
            await red.corta(.deshacer, corte == "sin red" ? .sinRed : .despues)
            if corte == "respuesta perdida" { await red.corta(.leerCargos, .sinRed) }
            let cortado = await planning.undoPaid(paid, finance: finance)
            XCTAssertFalse(cortado, corte)
            XCTAssertEqual(planning.error, AppError.network.text, corte)

            await red.corta(.deshacer, nil)
            await red.corta(.leerCargos, nil)
            let deshecho = await planning.undoPaid(paid, finance: finance)
            XCTAssertTrue(deshecho, corte)
            XCTAssertEqual(try unico().status, .scheduled, corte)
            let hay = try await movimientos()
            XCTAssertTrue(hay.isEmpty, corte)
            XCTAssertFalse(planning.canUndo(paid), corte)
        }
    }

    // MARK: Lo que cambia el servidor se vuelve a leer

    /// ORC-491 y ORC-497: al cambiar de día un pago que se repite, los cargos los pone al día el servidor. La app solo los vuelve a
    /// leer. Aquí el servidor en memoria no tiene esa regla, así que el cambio lo hace «otro» a mano.
    func testCambiarDeDiaUnPagoQueSeRepiteVuelveALeerLosCargos() async throws {
        try await prepara(serie("Luz", dia(12, 5)))
        let guardados = try await cargos()
        let viejo = try XCTUnwrap(guardados.first)
        _ = try await servidor.updateCharge(viejo, status: .skipped, transactionId: nil)
        XCTAssertEqual(planning.charges.first?.status, .pending, "aún no lo ha leído")

        var cambiado = try XCTUnwrap(planning.series.first)
        cambiado.startsOn = dia(12, 20)
        let guardado = await planning.save(cambiado)
        XCTAssertTrue(guardado)
        XCTAssertEqual(planning.charges.first { $0.id == viejo.id }?.status, .skipped)
    }

    /// ORC-465: el servidor cambia el cargo de un movimiento que se edita o se borra. Al cambiar los movimientos, la app vuelve a
    /// leer los cargos sin que haya que recargar.
    func testAlCambiarLosMovimientosSeVuelvenALeerLosCargos() async throws {
        try await prepara(serie("Luz", dia(12, 18)))
        let guardados = try await cargos()
        let cargo = try XCTUnwrap(guardados.first)
        _ = try await servidor.updateCharge(cargo, status: .skipped, transactionId: nil)

        await planning.syncCharges(movements: [])
        XCTAssertEqual(planning.charges.first?.status, .pending, "sin `reread` no se lee")
        await planning.syncCharges(movements: [], reread: true)
        XCTAssertEqual(planning.charges.first?.status, .skipped)
    }

    // MARK: Un pago de una vez, ya pagado, cambia de día

    /// Paga uno del día 22, corta la conexión y lo pasa al 28. Devuelve su movimiento.
    private func pagaYCambiaDeDia(_ nombre: String, corta paso: ServidorCortado.Paso? = nil, _ corte: ServidorCortado.Corte = .sinRed) async throws -> UUID {
        await planning.save(serie(nombre, dia(12, 22), unaVez: true))
        let pago = try XCTUnwrap(delMes.first { $0.series.name == nombre }), pagado = await marca(pago)
        if let paso { await red.corta(paso, corte) }
        await planning.save(movida(pago.series))
        return try XCTUnwrap(pagado).movement.id
    }

    private func movida(_ item: RecurringSeries, a day: CalendarDay? = nil) -> RecurringSeries {
        var item = planning.series.first { $0.id == item.id } ?? item
        item.startsOn = day ?? dia(12, 28)
        item.endsOn = item.startsOn
        return item
    }

    private func sigueSiendoUnSoloPago(_ nombre: String, _ movimiento: UUID, en planning: PlanningModel? = nil, _ line: UInt = #line) async throws {
        let pagos = (planning ?? self.planning).schedule.month(MonthKey(year: 2026, month: 12)).all.filter { $0.series.name == nombre }
        XCTAssertEqual(pagos.map(\.due), [dia(12, 28)], nombre, line: line)
        XCTAssertEqual(pagos.map(\.status), [.paid], nombre, line: line)
        XCTAssertEqual(pagos.map(\.charge?.transactionId), [movimiento], nombre, line: line)
        let hay = try await movimientos()
        XCTAssertEqual(hay.filter { $0.description == nombre }.map(\.id), [movimiento], nombre, line: line)
    }

    func testUnPagoDeUnaVezYaPagadoSigueEstandoloAlCambiarDeDia() async throws {
        try await prepara()
        let movimiento = try await pagaYCambiaDeDia("Matrícula")
        try await sigueSiendoUnSoloPago("Matrícula", movimiento)

        // Y de vuelta al primer día, y otra vez al segundo.
        let item = try XCTUnwrap(planning.series.first)
        await planning.save(movida(item, a: dia(12, 22)))
        XCTAssertEqual(try unico().due, dia(12, 22))
        XCTAssertEqual(try unico().charge?.transactionId, movimiento)
        await planning.save(movida(item))
        try await sigueSiendoUnSoloPago("Matrícula", movimiento)
    }

    /// Con la migración de ORC-447 el cargo ya ha cambiado de día al guardar: se ve al momento y la app no lo repite.
    func testSiElServidorYaHaMovidoElCargoSeVeAlGuardar() async throws {
        await red.mueveLosCargos()
        try await prepara()
        let movimiento = try await pagaYCambiaDeDia("Matrícula")
        try await sigueSiendoUnSoloPago("Matrícula", movimiento)
        let item = try XCTUnwrap(planning.series.first)
        await planning.save(movida(item, a: dia(12, 22)))
        XCTAssertEqual(try unico().due, dia(12, 22))
        XCTAssertEqual(try unico().charge?.transactionId, movimiento)

        // Y uno que esperaba confirmación.
        try await setUp()
        await red.mueveLosCargos()
        try await prepara(serie("Matrícula", dia(12, 18), unaVez: true))
        XCTAssertEqual(planning.pending.count, 1)
        await planning.save(movida(try unico().series))
        XCTAssertEqual(try unico().due, dia(12, 28))
        XCTAssertTrue(planning.pending.isEmpty)
        let veces = await red.veces
        XCTAssertNil(veces[.cambiarCargo(.skipped)])
        XCTAssertNil(planning.error)
    }

    /// Los pasos del cambio en los que se puede cortar.
    private let pasosDelCambio = [ServidorCortado.Paso.crearCargo, .cambiarCargo(.confirmed), .cambiarCargo(.skipped)]

    func testUnCambioDeDiaCortadoEnCualquierPasoSeAcabaAlCargar() async throws {
        try await prepara()
        for paso in pasosDelCambio {
            let movimiento = try await pagaYCambiaDeDia("\(paso)", corta: paso)
            await red.corta(paso, nil)
            await planning.load()
            try await sigueSiendoUnSoloPago("\(paso)", movimiento)
        }
    }

    /// Sin volver a cargar: o se acaba el cambio o no se paga, pero nunca dos veces.
    func testUnCambioDeDiaCortadoNoSePagaDosVeces() async throws {
        try await prepara()
        for paso in pasosDelCambio {
            let nombre = "\(paso)", movimiento = try await pagaYCambiaDeDia(nombre, corta: paso)
            let visto = try XCTUnwrap(delMes.first { $0.series.name == nombre && $0.due == dia(12, 28) })
            let sinRed = await marca(visto)
            XCTAssertNil(sinRed, nombre)
            XCTAssertEqual(planning.error, AppError.network.text, nombre)
            await red.corta(paso, nil)
            let conRed = await marca(visto)
            XCTAssertNil(conRed, "ya estaba pagado")
            XCTAssertNil(planning.error, nombre)
            try await sigueSiendoUnSoloPago(nombre, movimiento)
        }
    }

    /// La app se cerró con el cargo nuevo ya pagado y el anterior sin saltar, y no recuerda el cambio.
    func testSiSeCierraAMitadDelCambioDeDiaSeReparaAlCargar() async throws {
        try await prepara()
        let movimiento = try await pagaYCambiaDeDia("Matrícula", corta: .cambiarCargo(.skipped))
        let guardados = try await cargos()
        XCTAssertEqual(guardados.map(\.transactionId), [movimiento, movimiento])
        await red.corta(.cambiarCargo(.skipped), nil)
        let otra = modelo()
        await otra.load()
        try await sigueSiendoUnSoloPago("Matrícula", movimiento, en: otra)
    }

    /// El cambio de día llegó y se perdió la respuesta. También si no se pudo volver a leer hasta la siguiente carga.
    func testSiSePierdeLaRespuestaDelCambioDeDiaSiguePagado() async throws {
        for sinLeer in [false, true] {
            try await setUp()
            try await prepara()
            if sinLeer { await red.corta(.leer, .sinRed) }
            let movimiento = try await pagaYCambiaDeDia("Matrícula", corta: .cambiar, .despues)
            if sinLeer {
                await red.corta(.leer, nil)
                await planning.load()
            }
            try await sigueSiendoUnSoloPago("Matrícula", movimiento)
        }
    }

    /// Sin pagar pasa lo mismo: el cargo del día anterior no se queda pidiendo confirmación.
    func testSiSePierdeLaRespuestaDelCambioDeDiaSinPagarNoSaleDosVeces() async throws {
        try await prepara(serie("Matrícula", dia(12, 18), unaVez: true))
        await red.corta(.cambiar, .despues)
        await planning.save(movida(try unico().series))
        XCTAssertEqual(try unico().due, dia(12, 28))
        XCTAssertTrue(planning.pending.isEmpty)
    }

    /// El cambio no llegó: sigue pagado en su día y no queda nada que acabar en cada carga.
    func testSiElCambioDeDiaNoLlegaNoSeQuedaApuntado() async throws {
        try await prepara()
        _ = try await pagaYCambiaDeDia("Matrícula", corta: .cambiar)
        await red.olvidaVeces()
        await planning.load()
        let lecturas = await red.veces[.leerCargos]
        XCTAssertEqual(lecturas, 1)
        XCTAssertEqual(try unico().due, dia(12, 22))
        XCTAssertEqual(try unico().status, .paid)
    }

    /// Una carga entera cabe dentro del guardado y lee el día viejo: el cambio no se olvida. La segunda vez, el primer guardado
    /// falló y la carga ya había empezado al repetirlo.
    func testCargarMientrasSeGuardaElCambioDeDiaNoLoOlvida() async throws {
        for repetido in [false, true] {
            try await setUp()
            try await prepara(serie("Matrícula", dia(12, 22), unaVez: true))
            let pagado = await marca(try unico()), movimiento = try XCTUnwrap(pagado).movement.id
            let cambio = Parada(), lectura = Parada(), planning = planning!
            let nueva = movida(try unico().series)
            if repetido {
                await red.corta(.cambiar, .sinRed)
                await planning.save(nueva)
                await red.corta(.cambiar, nil)
            } else {
                await lectura.sigue()
            }
            await red.para(.leer, en: lectura)
            await red.para(.cambiar, en: cambio)
            let empezada = repetido ? Task { await planning.load() } : nil
            if repetido { await lectura.llega() }
            let guardado = Task { await planning.save(nueva) }
            await cambio.llega()
            await lectura.sigue()
            if let empezada { await empezada.value } else { await planning.load() }
            XCTAssertEqual(try unico().due, dia(12, 22), "leyó el día viejo")

            await cambio.sigue()
            _ = await guardado.value
            try await sigueSiendoUnSoloPago("Matrícula", movimiento)
            await planning.load()
            try await sigueSiendoUnSoloPago("Matrícula", movimiento)
        }
    }

    /// Lo pagó otro dispositivo y aquí no se sabe: se mira antes de cambiarlo de día. Si no se puede mirar, no se cambia.
    func testCambiarDeDiaUnPagoQuePagoOtroDispositivoNoLoCobraOtraVez() async throws {
        try await prepara(serie("Matrícula", dia(12, 22), unaVez: true))
        let otro = modelo()
        await otro.load()
        let suyo = try XCTUnwrap(otro.schedule.month(MonthKey(year: 2026, month: 12)).all.first)
        let pagado = await otro.markPaid(suyo, from: cuenta, finance: finance), movimiento = try XCTUnwrap(pagado).movement.id
        let nueva = movida(try unico().series)

        await red.corta(.leerCargos, .sinRed)
        let sinRed = await planning.save(nueva)
        XCTAssertFalse(sinRed)
        XCTAssertEqual(planning.error, AppError.network.text)
        XCTAssertEqual(try unico().due, dia(12, 22))

        await red.corta(.leerCargos, nil)
        let conRed = await planning.save(nueva)
        XCTAssertTrue(conRed)
        try await sigueSiendoUnSoloPago("Matrícula", movimiento)
    }

    /// «Deshacer» después de cambiarlo de día, o con el cambio cortado a mitad: queda un solo pago, sin pagar y en el día nuevo.
    func testDeshacerUnPagoQueHaCambiadoDeDia() async throws {
        for paso in [nil] + pasosDelCambio.map(Optional.some) {
            let nombre = paso.map { "\($0)" } ?? "entero"
            try await setUp()
            try await prepara(serie("Matrícula", dia(12, 22), unaVez: true))
            let pagado = await marca(try unico()), paid = try XCTUnwrap(pagado)
            if let paso { await red.corta(paso, .sinRed) }
            await planning.save(movida(try XCTUnwrap(planning.series.first)))
            if let paso {
                let cortado = await planning.undoPaid(paid, finance: finance)
                XCTAssertFalse(cortado, nombre)
                XCTAssertTrue(planning.canUndo(paid), nombre)
                await red.corta(paso, nil)
            }
            let deshecho = await planning.undoPaid(paid, finance: finance)
            XCTAssertTrue(deshecho, nombre)
            XCTAssertEqual(delMes.map(\.due), [dia(12, 28)], nombre)
            XCTAssertEqual(delMes.map(\.status), [.scheduled], nombre)
            let hay = try await movimientos()
            XCTAssertTrue(hay.isEmpty, nombre)
            XCTAssertFalse(planning.canUndo(paid), nombre)
        }
    }

    /// «Deshacer» sin red y después cambia de día: al volver la red, «Deshacer» lo deja por pagar en el día nuevo, sin movimiento.
    func testDeshacerSinRedYCambiarDeDiaLoDejaEnElNuevo() async throws {
        try await prepara(serie("Matrícula", dia(12, 30), unaVez: true))
        let paid = try await deshazCortado(try unico(), .sinRed)
        await planning.save(movida(try unico().series))
        let deshecho = await planning.undoPaid(paid, finance: finance)
        XCTAssertTrue(deshecho)
        XCTAssertEqual(delMes.map(\.due), [dia(12, 28)])
        XCTAssertEqual(delMes.map(\.status), [.scheduled])
        let hay = try await movimientos()
        XCTAssertTrue(hay.isEmpty)
    }

    /// Marca ese pago y corta su «Deshacer»: sin red no ha cambiado nada; con la respuesta perdida, el servidor ya lo ha hecho.
    private func deshazCortado(_ pago: ScheduledPayment, _ corte: ServidorCortado.Corte) async throws -> PaidCharge {
        let pagado = await marca(pago), paid = try XCTUnwrap(pagado)
        await red.corta(.deshacer, corte)
        let deshecho = await planning.undoPaid(paid, finance: finance)
        XCTAssertFalse(deshecho)
        await red.corta(.deshacer, nil)
        return paid
    }

    private static let cortes: [(String, ServidorCortado.Corte)] = [("sin red", .sinRed), ("respuesta perdida", .despues)]

    private func pago(_ nombre: String, _ line: UInt = #line) throws -> ScheduledPayment {
        try XCTUnwrap(delMes.first { $0.series.trimmedName == nombre }, line: line)
    }

    /// ORC-456: dos pagos del mismo importe y «Deshacer» cortado en uno. Su movimiento no paga al otro, que está a menos de cinco
    /// días. «Cuota» no nombra a ningún pago, así que solo lo para la regla, no la de las palabras.
    func testDeshacerCortadoNoPagaOtroDelMismoImporte() async throws {
        for (nombre, corte) in Self.cortes {
            try await setUp()
            try await prepara(serie("Dentista", dia(12, 18)), serie("Cuota", dia(12, 30)))
            XCTAssertEqual(try pago("Dentista").status, .overdue, nombre)
            let paid = try await deshazCortado(try pago("Cuota"), corte)
            await planning.syncCharges(movements: try await movimientos())
            XCTAssertEqual(try pago("Dentista").status, .overdue, "Dentista no sale pagado sin estarlo, \(nombre)")

            let deshecho = await planning.undoPaid(paid, finance: finance)
            XCTAssertTrue(deshecho, nombre)
            let otraVez = await marca(try pago("Cuota"))
            let hay = try await movimientos()
            XCTAssertEqual(hay.map(\.id), [otraVez?.movement.id], "queda un solo movimiento, \(nombre)")
            XCTAssertEqual(saldo, -6_420)
            XCTAssertEqual(try pago("Dentista").status, .overdue, nombre)
        }
    }

    /// ORC-456: con «Deshacer» cortado en «Cuota», Dentista se empareja con un movimiento suyo.
    func testConUnDeshacerCortadoElOtroSeEmparejaConElSuyo() async throws {
        for (nombre, corte) in Self.cortes {
            try await setUp()
            try await prepara(serie("Dentista", dia(12, 18)), serie("Cuota", dia(12, 30)))
            _ = try await deshazCortado(try pago("Cuota"), corte)
            let suyo = try await servidor.addMovement(MovementDraft(accountId: cuenta, bookedOn: dia(12, 14), amount: Money(minor: -6_420),
                                                                    description: "Clínica", importHash: "huella"), in: casa.id)
            await planning.syncCharges(movements: try await movimientos())
            XCTAssertEqual(try pago("Dentista").status, .paid, nombre)
            XCTAssertEqual(try pago("Dentista").charge?.transactionId, suyo.id, nombre)
        }
    }

    /// «Deshacer» con la respuesta perdida, y entretanto lo paga otro dispositivo: repetirlo no toca ese otro pago.
    func testRepetirDeshacerNoSueltaElPagoDeOtroDispositivo() async throws {
        try await prepara(serie("Luz", dia(12, 30)))
        let paid = try await deshazCortado(try unico(), .despues), otro = modelo()
        await otro.load()
        let suyo = try XCTUnwrap(otro.schedule.month(MonthKey(year: 2026, month: 12)).all.first)
        let otroPago = await otro.markPaid(suyo, from: cuenta, finance: finance), movimiento = try XCTUnwrap(otroPago).movement.id
        await planning.load()
        XCTAssertFalse(planning.canUndo(paid))
        _ = await planning.undoPaid(paid, finance: finance)
        XCTAssertEqual(try unico().charge?.transactionId, movimiento)
        XCTAssertEqual(try unico().status, .paid)
        let hay = try await movimientos()
        XCTAssertEqual(hay.map(\.id), [movimiento])
    }

    /// «Deshacer» sin red en diciembre: pagar enero no borra el movimiento de diciembre, que sigue pagándolo.
    func testPagarOtroMesNoBorraElMovimientoDeDiciembre() async throws {
        try await prepara(serie("Luz", dia(12, 18)))
        let paid = try await deshazCortado(try unico(), .sinRed)
        let enero = try XCTUnwrap(planning.schedule.month(MonthKey(year: 2027, month: 1)).all.first)
        let pagado = await marca(enero)
        let hay = try await movimientos(), guardados = try await cargos()
        XCTAssertEqual(Set(hay.map(\.id)), [paid.movement.id, try XCTUnwrap(pagado).movement.id])
        XCTAssertEqual(Set(guardados.compactMap(\.transactionId)), Set(hay.map(\.id)))
    }

    /// El cambio de día llegó, pero se perdieron la respuesta y la lectura de después: aquí se sigue viendo el día viejo.
    func testCambioDeDiaSinLeerNoDejaDosDiasPorPagar() async throws {
        for estabaPagado in [true, false] {
            try await setUp()
            try await prepara(serie("Matrícula", dia(12, 18), unaVez: true))
            let pagado = estabaPagado ? await marca(try unico()) : nil
            await red.corta(.cambiar, .despues)
            await red.corta(.leer, .sinRed)
            await planning.save(movida(try unico().series))
            XCTAssertEqual(try unico().due, dia(12, 18))
            if let pagado {
                let sinLeer = await planning.undoPaid(pagado, finance: finance)
                XCTAssertFalse(sinLeer)
            }
            await red.corta(.leer, nil)
            if let pagado {
                let deshecho = await planning.undoPaid(pagado, finance: finance)
                XCTAssertTrue(deshecho)
            }
            await planning.load()
            XCTAssertEqual(delMes.map(\.due), [dia(12, 28)], "pagado: \(estabaPagado)")
            XCTAssertEqual(delMes.map(\.status), [.scheduled], "pagado: \(estabaPagado)")
            XCTAssertTrue(planning.pending.isEmpty)
            let hay = try await movimientos()
            XCTAssertTrue(hay.isEmpty)
        }
    }

    /// Mientras se deshace, el emparejado automático no vuelve a enlazar el movimiento que se está borrando (ORC-456).
    func testMientrasSeDeshaceNoSeEmpareja() async throws {
        try await prepara(serie("Luz", dia(12, 23)))
        let pagado = await marca(try unico()), paid = try XCTUnwrap(pagado)
        let llamada = Parada(), planning = planning!, finance = finance!
        await red.para(.deshacer, en: llamada)
        await red.olvidaVeces()
        let deshacer = Task { await planning.undoPaid(paid, finance: finance) }
        // Con un plazo: si «Deshacer» no hace esa llamada, la prueba falla en vez de quedarse esperando.
        let llego = await llamada.llega(en: .seconds(5))
        XCTAssertTrue(llego, "«Deshacer» no llama a undo_recurring_charge")
        let emparejar = Task { await planning.syncCharges(movements: [paid.movement]) }
        try await Task.sleep(for: .milliseconds(50))
        await llamada.sigue()
        let deshecho = await deshacer.value
        await emparejar.value
        XCTAssertTrue(deshecho)
        let enlaces = await red.veces[.cambiarCargo(.confirmed)]
        XCTAssertNil(enlaces)
        XCTAssertEqual(try unico().status, .due)
    }

    /// Lo que se pagó cuando era mensual no paga el de una vez, tampoco al cambiarlo de día.
    func testUnaSerieMensualQuePasaASerDeUnaVezNoSaleComoPagada() async throws {
        try await prepara(serie("Clases", dia(12, 18)))
        let pagado = await marca(try unico()), item = try XCTUnwrap(planning.series.first)
        for day in [dia(12, 28), dia(12, 30)] {
            await planning.save(movida(item, a: day))
            await planning.load()
            XCTAssertEqual(delMes.map(\.due), [dia(12, 18), day])
            XCTAssertEqual(delMes.map(\.status), [.paid, .scheduled])
            let guardados = try await cargos()
            XCTAssertEqual(guardados.filter { $0.status == .confirmed }.map(\.transactionId), [pagado?.movement.id])
        }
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
