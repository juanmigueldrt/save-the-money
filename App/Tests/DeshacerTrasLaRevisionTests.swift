import XCTest
import STMCore
@testable import SaveTheMoney

/// Las inversiones del servidor en memoria, pero al crear un plan se pierde la respuesta: se guarda y llega un fallo de red.
private actor PlanSinRespuesta: InvestmentService {
    let real: InMemoryBackend
    init(_ real: InMemoryBackend) { self.real = real }

    func holdings(in householdId: UUID) async throws -> [Holding] { try await real.holdings(in: householdId) }
    func createHolding(_ holding: Holding) async throws -> Holding { try await real.createHolding(holding) }
    func updateHolding(_ holding: Holding) async throws -> Holding { try await real.updateHolding(holding) }
    func deleteHolding(_ holdingId: UUID) async throws { try await real.deleteHolding(holdingId) }
    func holdingPrices(in householdId: UUID) async throws -> [HoldingPrice] { try await real.holdingPrices(in: householdId) }
    func recordPrice(_ price: Decimal, on day: CalendarDay, for holdingId: UUID) async throws -> Holding {
        try await real.recordPrice(price, on: day, for: holdingId)
    }
    func trades(in householdId: UUID) async throws -> [InvestmentTrade] { try await real.trades(in: householdId) }
    func addTrade(_ trade: InvestmentTrade, cash: TradeCash?) async throws -> InvestmentTrade { try await real.addTrade(trade, cash: cash) }
    func deleteTrade(_ tradeId: UUID) async throws { try await real.deleteTrade(tradeId) }
    func deleteTrade(_ tradeId: UUID, version: String) async throws { try await real.deleteTrade(tradeId, version: version) }
    func investmentPlans(in householdId: UUID) async throws -> [InvestmentPlan] { try await real.investmentPlans(in: householdId) }
    func createPlan(_ plan: InvestmentPlan) async throws -> InvestmentPlan {
        _ = try await real.createPlan(plan)
        throw AppError.network
    }
    func updatePlan(_ plan: InvestmentPlan) async throws -> InvestmentPlan { try await real.updatePlan(plan) }
    func deletePlan(_ planId: UUID) async throws { try await real.deletePlan(planId) }
    func deletePlan(_ planId: UUID, version: String) async throws { try await real.deletePlan(planId, version: version) }
}

/// Las metas del servidor en memoria, pero la aportación guardada vuelve con otro id: la app no la encuentra.
private actor AportacionPerdida: GoalService {
    let real: InMemoryBackend
    init(_ real: InMemoryBackend) { self.real = real }

    func goals(in householdId: UUID) async throws -> [Goal] { try await real.goals(in: householdId) }
    func createGoal(_ goal: Goal) async throws -> Goal { try await real.createGoal(goal) }
    func updateGoal(_ goal: Goal) async throws -> Goal { try await real.updateGoal(goal) }
    func deleteGoal(_ goalId: UUID) async throws { try await real.deleteGoal(goalId) }
    func contributions(in householdId: UUID) async throws -> [GoalContribution] { try await real.contributions(in: householdId) }
    func addContribution(_ contribution: GoalContribution) async throws -> GoalContribution {
        let saved = try await real.addContribution(contribution)
        return GoalContribution(householdId: saved.householdId, goalId: saved.goalId, amount: saved.amount, madeOn: saved.madeOn)
    }
    func deleteContribution(_ contributionId: UUID) async throws { try await real.deleteContribution(contributionId) }
}

/// Los arreglos de «Deshacer» tras la revisión del PR #228 (docs/decisiones/deshacer.md). Datos inventados.
@MainActor
final class DeshacerTrasLaRevisionTests: XCTestCase {
    private let hoy = CalendarDay(year: 2026, month: 12, day: 21)!
    private var servidor = InMemoryBackend()
    private var casa = Household(name: "Casa")
    private var finance: FinanceModel!
    private var corriente: Account!

    override func setUp() async throws {
        servidor = InMemoryBackend()
        _ = try await servidor.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        casa = try await servidor.createHousehold(name: "Casa")
        finance = FinanceModel(household: casa, service: servidor)
        _ = await finance.createAccount(AccountDraft(name: "Corriente", openingBalance: Money(minor: 100_000)))
        corriente = try XCTUnwrap(finance.activeAccounts.first)
    }

    private func planning(today: CalendarDay? = nil, goals: (any GoalService)? = nil) -> PlanningModel {
        let day = today ?? hoy
        return PlanningModel(household: casa, recurring: servidor, goals: goals ?? servidor, today: { day })
    }

    private func gasto(_ minor: Int = -1_250, _ texto: String = "Pan", on day: CalendarDay? = nil, en cuenta: Account? = nil) async throws -> Movement {
        let nuevo = await finance.addMovement(MovementDraft(accountId: (cuenta ?? corriente).id, bookedOn: day ?? hoy,
                                                            amount: Money(minor: minor), description: texto))
        return try XCTUnwrap(nuevo)
    }

    /// Un aviso de antes, para ver que lo sustituye el siguiente guardado.
    private func avisoDeAntes() async throws -> UndoCenter {
        let undo = UndoCenter()
        let antes = try await gasto()
        undo.offer("Gasto apuntado") { [finance] in try await finance!.removeSaved([antes]) }
        return undo
    }

    // MARK: 1. Un guardado nuevo sustituye al aviso anterior

    /// Lo que hace Pagos al pulsar «Pagar»: su aviso sustituye al de antes, y «Deshacer» es del pago.
    func testPagarDesdePagosSustituyeElAvisoDeAntes() async throws {
        let undo = try await avisoDeAntes()
        let planning = planning()
        _ = try await servidor.createRecurring(RecurringSeries(householdId: casa.id, name: "Luz", kind: .essential, amount: Money(minor: 6_420),
                                                               startsOn: hoy, pendingFrom: CalendarDay(year: 2026, month: 12, day: 1)!))
        await planning.load()
        let pago = try XCTUnwrap(planning.schedule.month(MonthKey(year: 2026, month: 12)).all.first)
        let pagado = await planning.pay(pago, from: corriente.id, finance: finance, undo: undo)
        XCTAssertNotNil(pagado)
        XCTAssertEqual(undo.text, "Marcado como pagado: Luz")
        let hecho = await undo.undo()
        XCTAssertTrue(hecho)
        XCTAssertEqual(finance.recent.map(\.description), ["Pan"], "«Deshacer» quita el pago, no el gasto de antes")
    }

    /// Lo que hace Préstamos al marcar uno como devuelto, y al editar un préstamo, que no se deshace.
    func testDevolverUnPrestamoSustituyeElAvisoYEditarloLoOlvida() async throws {
        let undo = try await avisoDeAntes()
        let loans = LoanModel(household: casa, service: servidor, today: { [hoy] in hoy })
        await loans.load()
        let nuevo = await loans.save(Loan(householdId: casa.id, direction: .owedToMe, person: "Marta", amount: Money(minor: 8_000),
                                          lentOn: hoy), undo: undo)
        var prestamo = try XCTUnwrap(nuevo)
        XCTAssertEqual(undo.text, "Préstamo apuntado")
        prestamo.note = "Cena"
        let editado = await loans.save(prestamo, undo: undo)
        XCTAssertNotNil(editado)
        XCTAssertNil(undo.notice, "Editar no se deshace: el aviso de antes ya no es de lo último")
        let devuelto = await loans.settle(try XCTUnwrap(editado), undo: undo)
        XCTAssertNotNil(devuelto)
        XCTAssertEqual(undo.text, "Marcado como devuelto: Marta")
    }

    /// En Mac, ⌘Z hace lo mismo que el botón del aviso; sin aviso, ⌘Z ya no es suyo.
    func testCommandZDeshaceLoUltimoYSinAvisoNoHaceNada() async throws {
        let undo = try await avisoDeAntes()
        let manager = UndoManager()
        manager.groupsByEvent = false
        var pulsado = 0
        manager.beginUndoGrouping()
        undo.register(on: manager) { pulsado += 1 }
        manager.endUndoGrouping()
        XCTAssertTrue(manager.canUndo)
        XCTAssertEqual(manager.undoActionName, "Gasto apuntado")
        manager.undo()
        XCTAssertEqual(pulsado, 1)
        undo.forget()
        undo.register(on: manager) { pulsado += 1 }
        XCTAssertFalse(manager.canUndo)
    }

    /// En Mac, mientras se escribe en un campo (el buscador de Movimientos), ⌘Z es del texto: borrado lo escrito, otro ⌘Z no
    /// deshace el gasto. Al dejar el campo, ⌘Z vuelve a ser del aviso.
    func testCommandZEscribiendoNoDeshaceElGasto() async throws {
        let undo = try await avisoDeAntes()
        let manager = UndoManager()
        manager.groupsByEvent = false
        var pulsado = 0
        manager.beginUndoGrouping()
        undo.editingText(true, on: manager) { pulsado += 1 }
        undo.register(on: manager) { pulsado += 1 }
        manager.endUndoGrouping()
        XCTAssertNotEqual(manager.undoActionName, "Gasto apuntado", "Escribiendo, ⌘Z no es del aviso, aunque cambie el aviso mientras tanto")
        manager.beginUndoGrouping()
        undo.editingText(false, on: manager) { pulsado += 1 }
        manager.endUndoGrouping()
        XCTAssertEqual(manager.undoActionName, "Gasto apuntado")
        manager.undo()
        XCTAssertEqual(pulsado, 1)
    }

    // MARK: 2. Venta posterior que necesita la compra

    func testSiUnaVentaPosteriorNecesitaLaCompraElAvisoDiceElMotivoYNoOfreceRepetir() async throws {
        let investments = InvestmentModel(household: casa, service: servidor, today: { [hoy] in hoy })
        let nuevoFondo = await investments.save(Holding(householdId: casa.id, name: "Fondo", price: 20))
        let fondo = try XCTUnwrap(nuevoFondo)
        let compra = InvestmentTrade(householdId: casa.id, holdingId: fondo.id, tradedOn: hoy, quantity: 10, price: 20)
        let comprada = await investments.buy(compra, of: fondo, paying: Money(minor: 20_000), from: corriente.id, finance: finance)
        XCTAssertTrue(comprada)
        let undo = UndoCenter()
        await investments.offerUndo(compra, plan: nil, accountId: corriente.id, finance: finance, undo: undo)
        let vendida = await investments.add(InvestmentTrade(householdId: casa.id, holdingId: fondo.id, tradedOn: hoy.adding(days: 1),
                                                            side: .sell, quantity: 10, price: 25))
        XCTAssertTrue(vendida)
        let hecho = await undo.undo()
        XCTAssertFalse(hecho)
        XCTAssertEqual(undo.notice, UndoCenter.Notice(text: ValidationIssue.trade(.neededByLaterSale).text, isError: true))
        XCTAssertEqual(investments.trades.count, 2)
    }

    // MARK: 3. Aportación mensual con la respuesta perdida

    func testSiSePierdeLaRespuestaDelPlanSeUsaElGuardadoYDeshacerLoQuita() async throws {
        let investments = InvestmentModel(household: casa, service: PlanSinRespuesta(servidor), today: { [hoy] in hoy })
        let nuevoFondo = await investments.save(Holding(householdId: casa.id, name: "Fondo", price: 20))
        let fondo = try XCTUnwrap(nuevoFondo)
        let compra = InvestmentTrade(householdId: casa.id, holdingId: fondo.id, tradedOn: hoy, quantity: 10, price: 20)
        let comprada = await investments.buy(compra, of: fondo, paying: Money(minor: 20_000), from: corriente.id, finance: finance)
        XCTAssertTrue(comprada)
        let plan = InvestmentPlan(id: compra.id, householdId: casa.id, holdingId: fondo.id, accountId: corriente.id,
                                  amount: Money(minor: 20_000), startsOn: hoy.adding(months: 1))
        let guardado = await investments.addPlan(plan)
        XCTAssertEqual(guardado?.id, plan.id, "Se guardó: no se dice que no se pudo crear")
        XCTAssertNil(investments.error)
        let undo = UndoCenter()
        await investments.offerUndo(compra, plan: guardado, accountId: corriente.id, finance: finance, undo: undo)
        let hecho = await undo.undo()
        XCTAssertTrue(hecho)
        let planes = try await servidor.investmentPlans(in: casa.id)
        XCTAssertTrue(planes.isEmpty, "El plan no se queda huérfano")
    }

    // MARK: 4. El cargo de un movimiento borrado vuelve a «por pagar»

    func testDeshacerUnGastoEmparejadoConUnCargoLoDejaPorPagar() async throws {
        let planning = planning()
        _ = try await servidor.createRecurring(RecurringSeries(householdId: casa.id, name: "Luz", kind: .essential, amount: Money(minor: 6_420),
                                                               startsOn: hoy, pendingFrom: CalendarDay(year: 2026, month: 12, day: 1)!))
        await planning.load()
        let pago = try XCTUnwrap(planning.schedule.month(MonthKey(year: 2026, month: 12)).all.first)
        let pagado = await planning.markPaid(pago, from: corriente.id, finance: finance)
        let movimiento = try XCTUnwrap(pagado?.movement)
        try await finance.removeSaved([movimiento])
        let cargos = try await servidor.recurringCharges(in: casa.id)
        XCTAssertEqual(cargos.map(\.status), [.pending], "Como el trigger del servidor")
        XCTAssertEqual(cargos.map(\.transactionId), [nil])
    }

    // MARK: 5. Transferencia repetida

    func testRepetirUnaTransferenciaConElMismoIdNoDuplicaYConOtrosDatosAvisa() async throws {
        _ = await finance.createAccount(AccountDraft(name: "Ahorro"))
        let ahorro = try XCTUnwrap(finance.activeAccounts.first { $0.name == "Ahorro" })
        let id = UUID()
        await servidor.failCalls("addTransfer(_:in:)", with: AppError.network)
        let primera = await finance.transfer(id: id, from: corriente, to: ahorro, amount: Money(minor: 5_000), on: hoy, description: "Hucha")
        XCTAssertFalse(primera)
        await servidor.clearFailures()
        let segunda = await finance.transfer(id: id, from: corriente, to: ahorro, amount: Money(minor: 5_000), on: hoy, description: "Hucha")
        let tercera = await finance.transfer(id: id, from: corriente, to: ahorro, amount: Money(minor: 5_000), on: hoy, description: "Hucha")
        XCTAssertTrue(segunda)
        XCTAssertTrue(tercera)
        XCTAssertEqual(finance.balance(of: ahorro), Money(minor: 5_000), "Una sola transferencia")
        let otra = await finance.transfer(id: id, from: corriente, to: ahorro, amount: Money(minor: 7_000), on: hoy, description: "Hucha")
        XCTAssertFalse(otra)
        XCTAssertEqual(finance.error, TransferDraft.storedWithOtherData, "Como en Android: ya está guardada con otros datos")
        XCTAssertEqual(finance.balance(of: ahorro), Money(minor: 5_000))
    }

    // MARK: 6. Compra que se repite, de un día pasado

    func testDeshacerUnaCompraQueSeRepiteDeUnDiaPasadoNoDiceQueHaCambiado() async throws {
        _ = await finance.createAccount(AccountDraft(name: "Tarjeta", kind: .creditCard))
        let tarjeta = try XCTUnwrap(finance.accounts.first { $0.kind == .creditCard })
        let cards = CreditCardModel(household: casa, service: servidor, finance: servidor, today: { [hoy] in hoy })
        // El pago del mes siguiente ya está apuntado a mano: la app lo empareja con el cargo de ese día.
        _ = try await gasto(-999, "Música", on: hoy.adding(days: -9), en: tarjeta)
        let planning = planning()
        await planning.load()
        let undo = UndoCenter()
        let draft = MovementDraft(accountId: tarjeta.id, bookedOn: hoy.adding(days: -40), amount: Money(minor: -999), description: "Música")
        let hecho = await finance.addCardPurchase(draft, as: CardPurchase(card: tarjeta, kind: .recurring, months: 3, recurrence: .monthly),
                                                  cards: cards, planning: planning, undo: undo)
        XCTAssertNil(hecho.error)
        // Lo que hace la app después de guardar (RootView): pone al día los cargos con los movimientos.
        await planning.syncCharges(movements: finance.recent, reread: true)
        XCTAssertFalse(planning.settledCharges(draft.id).isEmpty, "El cargo del mes siguiente ya es de aquel pago")
        let deshecho = await undo.undo()
        XCTAssertTrue(deshecho, "Nadie ha cambiado nada")
        XCTAssertNil(undo.notice)
        let series = try await servidor.recurringSeries(in: casa.id)
        XCTAssertTrue(series.isEmpty)
        XCTAssertEqual(finance.recent.map(\.description), ["Música"], "Solo queda el pago apuntado a mano")
    }

    // MARK: 7. Deshacer a medias

    func testSiAlgoCambiaDespuesDeDeshacerUnaParteElAvisoLoDice() async throws {
        let movimiento = try await gasto()
        let otro = try await gasto(-300, "Leche")
        let undo = UndoCenter()
        undo.offer("Gasto apuntado") { [finance, servidor] in
            try await finance!.removeSaved([movimiento], before: {
                // Lo que cuelga se quita; justo después, otro dispositivo cambia el movimiento.
                try await finance!.removeSaved([otro])
                var cambiado = movimiento
                cambiado.description = "Pan de otro dispositivo"
                _ = try await servidor.updateMovement(cambiado)
            })
        }
        let hecho = await undo.undo()
        XCTAssertFalse(hecho)
        XCTAssertEqual(undo.notice, UndoCenter.Notice(text: "Se ha deshecho solo una parte: algo ha cambiado desde entonces.", isError: true))
        XCTAssertEqual(finance.recent.map(\.id), [movimiento.id], "El cambiado se queda")
    }

    // MARK: 8. Formulario que se guarda sin encontrar la aportación

    func testSiNoSeEncuentraLaAportacionSeCierraComoGuardadaSinDeshacer() async throws {
        let undo = try await avisoDeAntes()
        let planning = planning(goals: AportacionPerdida(servidor))
        await planning.load()
        let meta = try await servidor.createGoal(Goal(householdId: casa.id, name: "Viaje", target: Money(minor: 50_000)))
        await planning.load()
        let aportacion = GoalContribution(householdId: casa.id, goalId: meta.id, amount: Money(minor: 1_000), madeOn: hoy)
        let guardada = await planning.contribute(aportacion, to: meta, undo: undo)
        XCTAssertTrue(guardada, "Está guardada: el formulario se cierra")
        XCTAssertNil(undo.notice, "Sin «Deshacer», y el aviso de antes ya no es de lo último")
    }

    // MARK: 9. Reabrir un préstamo devuelto

    func testSiOtroDispositivoCambiaElPrestamoDevueltoNoSeReabre() async throws {
        let loans = LoanModel(household: casa, service: servidor, today: { [hoy] in hoy })
        await loans.load()
        let undo = UndoCenter()
        let nuevo = await loans.save(Loan(householdId: casa.id, direction: .owedToMe, person: "Marta", amount: Money(minor: 8_000),
                                          lentOn: hoy), undo: undo)
        let marcado = await loans.settle(try XCTUnwrap(nuevo), undo: undo)
        let devuelto = try XCTUnwrap(marcado)
        var desdeOtro = devuelto
        desdeOtro.note = "Me lo devolvió en efectivo"
        _ = try await servidor.updateLoan(desdeOtro)
        await loans.load()
        let hecho = await undo.undo()
        XCTAssertFalse(hecho)
        XCTAssertEqual(undo.notice, UndoCenter.Notice(text: UndoCenter.changedText, isError: true))
        let guardados = try await servidor.loans(in: casa.id)
        XCTAssertEqual(guardados.map(\.isSettled), [true], "Lo de otro dispositivo no se pisa")
        XCTAssertEqual(guardados.map(\.note), ["Me lo devolvió en efectivo"])
    }

    // MARK: 10. Menores

    func testUnaTransferenciaAUnaTarjetaEsUnPago() {
        let tarjeta = Account(householdId: casa.id, name: "Tarjeta", kind: .creditCard)
        XCTAssertEqual(FinanceModel.transferText(to: tarjeta), "Pago apuntado")
        XCTAssertEqual(FinanceModel.transferText(to: corriente), "Transferencia apuntada")
    }

    func testLaFichaDeUnPrestamoLlevaSuSignoYSuColor() {
        let meDeben = Loan(householdId: casa.id, direction: .owedToMe, person: "Marta", amount: Money(minor: 8_000), lentOn: hoy)
        let debo = Loan(householdId: casa.id, direction: .iOwe, person: "Iván", amount: Money(minor: 3_000), lentOn: hoy)
        XCTAssertEqual(MoneyTrip.loan(meDeben).amount, Money(minor: 8_000))
        XCTAssertEqual(MoneyTrip.loan(debo).amount, Money(minor: -3_000))
        XCTAssertFalse(MoneyTrip.loan(debo).isNeutral, "Con el color de lo que debes, como en Android")
    }

    func testElAporteAUnBoteVaATuParteOASuTarjetaEnLaLista() throws {
        let bote = SavingsCircle(householdId: casa.id, name: "Viaje", kind: .pot, startsOn: hoy, myTarget: Money(minor: 20_000))
        let viaje = try XCTUnwrap(MoneyTrip.toCircle(Money(minor: 1_000), CircleProgress(bote, contributions: [], today: hoy)))
        XCTAssertEqual(viaje.routes.map(\.to.key), ["junta:\(bote.id)", "juntas:\(bote.id)"])
    }
}
