import XCTest
import STMCore
@testable import SaveTheMoney

/// «Deshacer» al apuntar dinero, desde los modelos de la app (docs/decisiones/deshacer.md). Datos inventados.
@MainActor
final class DeshacerAlApuntarTests: XCTestCase {
    private let hoy = CalendarDay(year: 2026, month: 12, day: 5) ?? CalendarDay()

    private let services = AppServices.demo()

    private struct Hogar {
        let finance: FinanceModel
        let corriente: Account
        let ahorro: Account
    }

    private struct Fondo {
        let investments: InvestmentModel
        let compra: InvestmentTrade
        let plan: InvestmentPlan?
    }

    private struct Compra {
        let movimiento: Movement
        let tarjeta: Account
        let cards: CreditCardModel
    }

    private func hogar() async throws -> Hogar {
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await session.createHousehold(name: "Casa de prueba")
        guard case .ready(_, let home) = session.state else { throw AppError.unknown("sin hogar") }
        let finance = FinanceModel(household: home, service: services.finance)
        _ = await finance.createAccount(AccountDraft(name: "Corriente", openingBalance: Money(minor: 100_000)))
        _ = await finance.createAccount(AccountDraft(name: "Ahorro"))
        let corriente = try XCTUnwrap(finance.activeAccounts.first { $0.name == "Corriente" })
        let ahorro = try XCTUnwrap(finance.activeAccounts.first { $0.name == "Ahorro" })
        return Hogar(finance: finance, corriente: corriente, ahorro: ahorro)
    }

    func testDeshacerUnGastoLoQuitaYRepetirloNoFalla() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let corriente = casa.corriente
        let nuevo = await finance.addMovement(MovementDraft(accountId: corriente.id, bookedOn: hoy,
                                                                          amount: Money(minor: -1_250), description: "Pan"))
        let gasto = try XCTUnwrap(nuevo)
        try await finance.removeSaved([gasto])
        XCTAssertEqual(finance.balance(of: corriente), Money(minor: 100_000))
        // Ya no está: está deshecho (regla 4).
        try await finance.removeSaved([gasto])
    }

    func testSiHaCambiadoNoSeDeshace() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let corriente = casa.corriente
        let nuevo = await finance.addMovement(MovementDraft(accountId: corriente.id, bookedOn: hoy,
                                                                          amount: Money(minor: -1_250), description: "Pan"))
        let gasto = try XCTUnwrap(nuevo)
        var cambiado = gasto
        cambiado.description = "Pan y leche"
        let guardado = await finance.update(cambiado)
        XCTAssertTrue(guardado)
        do {
            try await finance.removeSaved([gasto])
            XCTFail("Ha cambiado desde entonces")
        } catch AppError.movementChanged {}
        XCTAssertEqual(finance.balance(of: corriente), Money(minor: 98_750), "No se toca")
    }

    func testDeshacerUnaTransferenciaQuitaLasDosPatas() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let corriente = casa.corriente
        let ahorro = casa.ahorro
        let hecha = await finance.transfer(id: UUID(), from: corriente, to: ahorro, amount: Money(minor: 30_000), on: hoy, description: "Al ahorro")
        XCTAssertTrue(hecha)
        XCTAssertEqual(finance.savedLegs.count, 2)
        try await finance.removeSaved(finance.savedLegs)
        XCTAssertTrue(finance.recent.isEmpty)
        XCTAssertEqual(finance.balance(of: ahorro), .zero)
    }

    func testUnGastoDeEsteMesCuentaEnElPanelYUnaTransferenciaNo() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let corriente = casa.corriente
        let nuevo = await finance.addMovement(MovementDraft(accountId: corriente.id, bookedOn: CalendarDay(),
                                                                          amount: Money(minor: -500), description: "Café"))
        let gasto = try XCTUnwrap(nuevo)
        XCTAssertTrue(finance.countsOnPanel(gasto))
        XCTAssertEqual(MoneyTrip.movement(gasto, onPanel: true).routes.count, 2)
        XCTAssertEqual(MoneyTrip.movement(gasto, onPanel: false).routes.count, 1)
        var excluido = gasto
        excluido.excluded = true
        XCTAssertFalse(finance.countsOnPanel(excluido))
    }

    func testSiUnaPataDeLaTransferenciaHaCambiadoNoSeTocaNinguna() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let corriente = casa.corriente
        let ahorro = casa.ahorro
        let hecha = await finance.transfer(id: UUID(), from: corriente, to: ahorro, amount: Money(minor: 30_000), on: hoy, description: "Al ahorro")
        XCTAssertTrue(hecha)
        let legs = finance.savedLegs
        var entrada = try XCTUnwrap(legs.first { !$0.isExpense })
        entrada.description = "Para el verano"
        let guardada = await finance.update(entrada)
        XCTAssertTrue(guardada)
        do {
            try await finance.removeSaved(legs)
            XCTFail("Ha cambiado desde entonces")
        } catch AppError.movementChanged {}
        XCTAssertEqual(finance.recent.count, 2, "No se toca ninguna")
    }

    /// Una compra con la tarjeta, ya guardada, en el modelo de tarjetas.
    private func compraConTarjeta(_ finance: FinanceModel) async throws -> Compra {
        _ = await finance.createAccount(AccountDraft(name: "Tarjeta", kind: .creditCard))
        let tarjeta = try XCTUnwrap(finance.accounts.first { $0.kind == .creditCard })
        let nueva = await finance.addMovement(MovementDraft(accountId: tarjeta.id, bookedOn: hoy, amount: Money(minor: -60_000),
                                                            description: "Portátil"))
        let compra = try XCTUnwrap(nueva)
        let cards = CreditCardModel(household: finance.household, service: services.creditCards, finance: services.finance, today: { [hoy] in hoy })
        await cards.load(accounts: finance.accounts, balances: finance.balances, categories: finance.categories)
        let condiciones = await cards.save(CreditCardTerms(accountId: tarjeta.id, householdId: finance.household.id,
                                                           creditLimit: Money(minor: 300_000)))
        XCTAssertTrue(condiciones)
        return Compra(movimiento: compra, tarjeta: tarjeta, cards: cards)
    }

    func testDeshacerUnaCompraAPlazosQuitaElMovimientoYSuAplazado() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let datos = try await compraConTarjeta(finance)
        let compra = datos.movimiento
        let tarjeta = datos.tarjeta
        let cards = datos.cards
        let aplazada = await cards.deferPurchase(compra, months: 6, in: tarjeta)
        XCTAssertTrue(aplazada)
        let plan = try XCTUnwrap(cards.installment(for: compra))
        try await finance.removeSaved([compra], check: { try await cards.requireUnchanged(plan) })
        XCTAssertFalse(finance.recent.contains { $0.id == compra.id })
        let quedan = try await services.creditCards.cardInstallments(in: finance.household.id)
        XCTAssertTrue(quedan.isEmpty, "El aplazado se va con su movimiento")
    }

    func testSiElAplazadoHaCambiadoNoSeDeshaceLaCompra() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let datos = try await compraConTarjeta(finance)
        let compra = datos.movimiento
        let tarjeta = datos.tarjeta
        let cards = datos.cards
        let aplazada = await cards.deferPurchase(compra, months: 6, in: tarjeta)
        XCTAssertTrue(aplazada)
        let plan = try XCTUnwrap(cards.installment(for: compra))
        // Otro dispositivo cambia los plazos.
        let otro = await cards.deferPurchase(compra, months: 12, in: tarjeta)
        XCTAssertTrue(otro)
        do {
            try await finance.removeSaved([compra], check: { try await cards.requireUnchanged(plan) })
            XCTFail("Los plazos han cambiado")
        } catch AppError.movementChanged {}
        XCTAssertTrue(finance.recent.contains { $0.id == compra.id }, "No se toca la compra")
    }

    func testDeshacerUnaCompraQueSeRepiteQuitaElPagoFijoYLaCompra() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let corriente = casa.corriente
        let nueva = await finance.addMovement(MovementDraft(accountId: corriente.id, bookedOn: hoy, amount: Money(minor: -999),
                                                            description: "Música"))
        let compra = try XCTUnwrap(nueva)
        let planning = PlanningModel(household: finance.household, recurring: services.recurring, goals: services.goals, today: { [hoy] in hoy })
        let fijo = RecurringSeries.fromPurchase(compra)
        let guardado = await planning.save(fijo)
        XCTAssertTrue(guardado)
        let saved = try XCTUnwrap(planning.series.first { $0.id == fijo.id })
        let cerrados = planning.settledCharges(saved.id)
        try await finance.removeSaved([compra], check: { try await planning.requireUnchanged(saved, settled: cerrados) },
                                      before: { try await planning.undo(saved) })
        XCTAssertFalse(finance.recent.contains { $0.id == compra.id })
        let series = try await services.recurring.recurringSeries(in: finance.household.id)
        XCTAssertTrue(series.isEmpty, "El pago fijo se va con sus cargos")
    }

    func testSiElPagoFijoHaCambiadoNoSeDeshaceNada() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let corriente = casa.corriente
        let nueva = await finance.addMovement(MovementDraft(accountId: corriente.id, bookedOn: hoy, amount: Money(minor: -999),
                                                            description: "Música"))
        let compra = try XCTUnwrap(nueva)
        let planning = PlanningModel(household: finance.household, recurring: services.recurring, goals: services.goals, today: { [hoy] in hoy })
        let fijo = RecurringSeries.fromPurchase(compra)
        let guardado = await planning.save(fijo)
        XCTAssertTrue(guardado)
        let saved = try XCTUnwrap(planning.series.first { $0.id == fijo.id })
        let cerrados = planning.settledCharges(saved.id)
        var renombrado = saved
        renombrado.name = "Música y vídeo"
        let cambiado = await planning.save(renombrado)
        XCTAssertTrue(cambiado)
        do {
            try await finance.removeSaved([compra], check: { try await planning.requireUnchanged(saved, settled: cerrados) },
                                          before: { try await planning.undo(saved) })
            XCTFail("El pago fijo ha cambiado")
        } catch AppError.movementChanged {}
        XCTAssertTrue(finance.recent.contains { $0.id == compra.id }, "No se toca la compra")
        let series = try await services.recurring.recurringSeries(in: finance.household.id)
        XCTAssertEqual(series.count, 1, "Ni el pago fijo")
    }

    func testSiDespuesSeSaltaUnCargoDelPagoFijoNoSeDeshace() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let nueva = await finance.addMovement(MovementDraft(accountId: casa.corriente.id, bookedOn: hoy, amount: Money(minor: -999),
                                                            description: "Música"))
        let compra = try XCTUnwrap(nueva)
        // Un mes después: ya hay un cargo pendiente.
        let luego = hoy.adding(days: 40)
        let planning = PlanningModel(household: finance.household, recurring: services.recurring, goals: services.goals, today: { luego })
        let fijo = RecurringSeries.fromPurchase(compra)
        let guardado = await planning.save(fijo)
        XCTAssertTrue(guardado)
        await planning.load()
        let saved = try XCTUnwrap(planning.series.first { $0.id == fijo.id })
        let cerrados = planning.settledCharges(saved.id)
        let pendiente = try XCTUnwrap(planning.pending.first { $0.charge.seriesId == saved.id }, "el cargo del mes siguiente")
        let saltado = await planning.skip(pendiente)
        XCTAssertTrue(saltado)
        do {
            try await finance.removeSaved([compra], check: { try await planning.requireUnchanged(saved, settled: cerrados) },
                                          before: { try await planning.undo(saved) })
            XCTFail("Se ha saltado un cargo después de guardar")
        } catch AppError.movementChanged {}
        XCTAssertTrue(finance.recent.contains { $0.id == compra.id }, "No se toca la compra")
        let series = try await services.recurring.recurringSeries(in: finance.household.id)
        XCTAssertEqual(series.count, 1, "Ni el pago fijo")
    }

    /// Un fondo con una compra de 10 participaciones a 20 € pagada desde la cuenta corriente y, si se pide, su plan mensual.
    private func compraDeFondo(_ casa: Hogar, plan conPlan: Bool) async throws -> Fondo {
        let finance = casa.finance
        let investments = InvestmentModel(household: finance.household, service: services.investments, today: { [hoy] in hoy })
        let guardado = await investments.save(Holding(householdId: finance.household.id, name: "Fondo", price: 20))
        let fondo = try XCTUnwrap(guardado)
        let compra = InvestmentTrade(householdId: finance.household.id, holdingId: fondo.id, tradedOn: hoy, quantity: 10, price: 20)
        let comprada = await investments.buy(compra, of: fondo, paying: Money(minor: 20_000), from: casa.corriente.id, finance: finance)
        XCTAssertTrue(comprada)
        var plan: InvestmentPlan?
        if conPlan {
            let nuevo = InvestmentPlan(id: compra.id, householdId: finance.household.id, holdingId: fondo.id, accountId: casa.corriente.id,
                                       amount: Money(minor: 20_000), startsOn: hoy.adding(months: 1))
            let conPlanGuardado = await investments.save(nuevo)
            XCTAssertTrue(conPlanGuardado)
            plan = investments.plans.first { $0.id == nuevo.id }
        }
        return Fondo(investments: investments, compra: try XCTUnwrap(investments.trades.first { $0.id == compra.id }), plan: plan)
    }

    func testDeshacerUnaCompraDeInversionQuitaLaOperacionSuPlanYSuMovimiento() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let datos = try await compraDeFondo(casa, plan: true)
        let investments = datos.investments
        let compra = datos.compra
        let plan = datos.plan
        let undo = UndoCenter()
        await investments.offerUndo(compra, plan: plan, accountId: casa.corriente.id, finance: finance, undo: undo)
        XCTAssertNotNil(undo.notice, "Se ofrece «Deshacer»: se sabe cuál es su movimiento")
        let hecho = await undo.undo()
        XCTAssertTrue(hecho)
        XCTAssertTrue(investments.trades.isEmpty)
        XCTAssertTrue(investments.plans.isEmpty)
        XCTAssertEqual(finance.balance(of: casa.corriente), Money(minor: 100_000), "El dinero vuelve a la cuenta")
    }

    func testSiUnaVentaPosteriorNecesitaLaCompraNoSeDeshaceNada() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let datos = try await compraDeFondo(casa, plan: false)
        let investments = datos.investments
        let compra = datos.compra
        let fondo = try XCTUnwrap(investments.holdings.first)
        let venta = InvestmentTrade(householdId: finance.household.id, holdingId: fondo.id, tradedOn: hoy.adding(days: 1), side: .sell,
                                    quantity: 10, price: 25)
        let vendida = await investments.add(venta)
        XCTAssertTrue(vendida)
        let leido = await finance.movement(of: compra, in: casa.corriente.id)
        let movimiento = try XCTUnwrap(leido)
        do {
            try await finance.removeSaved([movimiento], check: { try await investments.requireUnchanged(compra, plan: nil) },
                                          before: { try await investments.undo(compra, plan: nil) })
            XCTFail("La venta necesita la compra")
        } catch AppError.validation {}
        XCTAssertEqual(investments.trades.count, 2)
        XCTAssertEqual(finance.balance(of: casa.corriente), Money(minor: 80_000), "No se borra el movimiento")
    }

    func testSiElPlanHaCambiadoNoSeDeshaceLaCompra() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        let datos = try await compraDeFondo(casa, plan: true)
        let investments = datos.investments
        let compra = datos.compra
        let plan = datos.plan
        var otro = try XCTUnwrap(plan)
        otro.amount = Money(minor: 5_000)
        let cambiado = await investments.save(otro)
        XCTAssertTrue(cambiado)
        let leido = await finance.movement(of: compra, in: casa.corriente.id)
        let movimiento = try XCTUnwrap(leido)
        do {
            try await finance.removeSaved([movimiento], check: { try await investments.requireUnchanged(compra, plan: plan) },
                                          before: { try await investments.undo(compra, plan: plan) })
            XCTFail("El plan ha cambiado")
        } catch AppError.movementChanged {}
        XCTAssertEqual(investments.trades.count, 1)
        XCTAssertEqual(investments.plans.count, 1)
        XCTAssertEqual(finance.balance(of: casa.corriente), Money(minor: 80_000))
    }

    // MARK: Archivar y recuperar

    private func metaGuardada(_ finance: FinanceModel) async throws -> (PlanningModel, Goal) {
        let planning = PlanningModel(household: finance.household, recurring: services.recurring, goals: services.goals, today: { [hoy] in hoy })
        let nueva = Goal(householdId: finance.household.id, name: "Viaje", target: Money(minor: 100_000))
        let guardada = await planning.saved(nueva)
        return (planning, try XCTUnwrap(guardada))
    }

    func testDeshacerArchivarVuelveAComoEstaba() async throws {
        let casa = try await hogar()
        let (planning, meta) = try await metaGuardada(casa.finance)
        let undo = UndoCenter()
        let archivada = await undo.archive(meta, true, text: "Meta archivada", save: planning.saved, read: { planning.goal(meta.id) })
        XCTAssertEqual(archivada?.isArchived, true)
        let hecho = await undo.undo()
        XCTAssertTrue(hecho)
        XCTAssertEqual(planning.goal(meta.id)?.isArchived, false)
        let enElServidor = try await services.goals.goals(in: casa.finance.household.id).first { $0.id == meta.id }
        XCTAssertEqual(enElServidor?.isArchived, false)
    }

    func testSiOtroDispositivoLaCambiaDespuesDeArchivarNoSeDeshace() async throws {
        let casa = try await hogar()
        let (planning, meta) = try await metaGuardada(casa.finance)
        let undo = UndoCenter()
        let hecha = await undo.archive(meta, true, text: "Meta archivada", save: planning.saved, read: { planning.goal(meta.id) })
        let archivada = try XCTUnwrap(hecha)
        var otra = archivada
        otra.name = "Viaje a Lisboa"
        _ = try await services.goals.updateGoal(otra)
        let hecho = await undo.undo()
        XCTAssertFalse(hecho)
        XCTAssertEqual(undo.failure, .changed)
        let enElServidor = try await services.goals.goals(in: casa.finance.household.id).first { $0.id == meta.id }
        XCTAssertEqual(enElServidor?.isArchived, true, "No se pisa lo del otro dispositivo")
    }

    func testSiOtroDispositivoYaLaRecuperoEstaDeshecho() async throws {
        let casa = try await hogar()
        let (planning, meta) = try await metaGuardada(casa.finance)
        let undo = UndoCenter()
        let hecha = await undo.archive(meta, true, text: "Meta archivada", save: planning.saved, read: { planning.goal(meta.id) })
        let archivada = try XCTUnwrap(hecha)
        var recuperada = archivada
        recuperada.archivedAt = nil
        _ = try await services.goals.updateGoal(recuperada)
        let hecho = await undo.undo()
        XCTAssertTrue(hecho)
        XCTAssertNil(undo.failure)
    }

    func testDeshacerActualizarSaldoQuitaElAjuste() async throws {
        let casa = try await hogar()
        let finance = casa.finance
        var ajuste: Movement?
        let ok = await finance.adjustBalance(of: casa.corriente, to: Money(minor: 120_000), on: hoy) { ajuste = $0 }
        XCTAssertTrue(ok)
        XCTAssertEqual(finance.balance(of: casa.corriente), Money(minor: 120_000))
        try await finance.removeSaved([try XCTUnwrap(ajuste)])
        XCTAssertEqual(finance.balance(of: casa.corriente), Money(minor: 100_000))
    }
}
