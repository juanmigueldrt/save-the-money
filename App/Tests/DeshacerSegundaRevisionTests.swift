import XCTest
import STMCore
@testable import SaveTheMoney

/// Las tarjetas del servidor en memoria, pero al aplazar se pierde la respuesta: se guarda y llega un fallo de red.
private actor AplazadoSinRespuesta: CreditCardService {
    let real: InMemoryBackend
    init(_ real: InMemoryBackend) { self.real = real }

    func creditCards(in householdId: UUID) async throws -> [CreditCardTerms] { try await real.creditCards(in: householdId) }
    func saveCreditCard(_ terms: CreditCardTerms) async throws -> CreditCardTerms { try await real.saveCreditCard(terms) }
    func cardInstallments(in householdId: UUID) async throws -> [CardInstallment] { try await real.cardInstallments(in: householdId) }
    func saveInstallment(_ installment: CardInstallment) async throws -> CardInstallment {
        _ = try await real.saveInstallment(installment)
        throw AppError.network
    }
    func deleteInstallment(_ installmentId: UUID) async throws { try await real.deleteInstallment(installmentId) }
}

/// Las metas del servidor en memoria, pero justo antes de quitar la marca de conseguida otro dispositivo cambia la meta.
private actor MetaCambiadaAlQuitarLaMarca: GoalService {
    let real: InMemoryBackend
    init(_ real: InMemoryBackend) { self.real = real }

    func goals(in householdId: UUID) async throws -> [Goal] { try await real.goals(in: householdId) }
    func createGoal(_ goal: Goal) async throws -> Goal { try await real.createGoal(goal) }
    func updateGoal(_ goal: Goal) async throws -> Goal {
        if goal.completedAt == nil, var otro = try await real.goals(in: goal.householdId).first(where: { $0.id == goal.id }) {
            otro.name = "Viaje a Lisboa"
            _ = try await real.updateGoal(otro)
        }
        return try await real.updateGoal(goal)
    }
    func deleteGoal(_ goalId: UUID) async throws { try await real.deleteGoal(goalId) }
    func contributions(in householdId: UUID) async throws -> [GoalContribution] { try await real.contributions(in: householdId) }
    func addContribution(_ contribution: GoalContribution) async throws -> GoalContribution { try await real.addContribution(contribution) }
    func deleteContribution(_ contributionId: UUID) async throws { try await real.deleteContribution(contributionId) }
}

/// La segunda revisión de «Deshacer» en el PR #228 (docs/decisiones/deshacer.md). Datos inventados.
@MainActor
final class DeshacerSegundaRevisionTests: XCTestCase {
    private let hoy = CalendarDay(year: 2026, month: 12, day: 21)!
    private var servidor = InMemoryBackend()
    private var casa = Household(name: "Casa")
    private var finance: FinanceModel!
    private var tarjeta: Account!

    override func setUp() async throws {
        servidor = InMemoryBackend()
        _ = try await servidor.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        casa = try await servidor.createHousehold(name: "Casa")
        finance = FinanceModel(household: casa, service: servidor)
        _ = await finance.createAccount(AccountDraft(name: "Tarjeta", kind: .creditCard))
        tarjeta = try XCTUnwrap(finance.accounts.first { $0.kind == .creditCard })
    }

    private var compra: MovementDraft {
        MovementDraft(accountId: tarjeta.id, bookedOn: hoy, amount: Money(minor: -60_000), description: "Portátil")
    }

    private func tarjetas(_ service: any CreditCardService) async -> CreditCardModel {
        let cards = CreditCardModel(household: casa, service: service, finance: servidor, today: { [hoy] in hoy })
        await cards.load(accounts: finance.accounts, balances: finance.balances, categories: finance.categories)
        _ = await cards.save(CreditCardTerms(accountId: tarjeta.id, householdId: casa.id, creditLimit: Money(minor: 300_000)))
        return cards
    }

    private func planes(_ recurring: any RecurringService) async -> PlanningModel {
        let planning = PlanningModel(household: casa, recurring: recurring, goals: servidor, today: { [hoy] in hoy })
        await planning.load()
        return planning
    }

    private func apunta(_ kind: CardPurchaseKind, cards: CreditCardModel, planning: PlanningModel, undo: UndoCenter) async -> CardPurchaseResult {
        await finance.addCardPurchase(compra, as: CardPurchase(card: tarjeta, kind: kind, months: 3, recurrence: .monthly),
                                      cards: cards, planning: planning, undo: undo)
    }

    // MARK: 1. Compra que se repite o a plazos, con la respuesta perdida o sin conexión

    func testCompraQueSeRepiteConLaRespuestaPerdidaSigueEnteraYDeshacerQuitaLasDos() async throws {
        let red = ServidorCortado(servidor)
        await red.corta(.crear, .despues)
        let planning = await planes(red)
        let undo = UndoCenter()
        let hecho = await apunta(.recurring, cards: await tarjetas(servidor), planning: planning, undo: undo)
        XCTAssertNil(hecho.error, "El pago fijo se creó: no se dice que no")
        await red.corta(.crear, nil)
        let deshecho = await undo.undo()
        XCTAssertTrue(deshecho)
        let series = try await servidor.recurringSeries(in: casa.id)
        XCTAssertTrue(series.isEmpty, "Se va también el pago fijo")
        XCTAssertTrue(finance.recent.isEmpty)
    }

    func testCompraQueSeRepiteSinConexionDiceQueFaltaElPagoFijoYDeshacerQuitaElGasto() async throws {
        let red = ServidorCortado(servidor)
        await red.corta(.crear, .sinRed)
        let undo = UndoCenter()
        let hecho = await apunta(.recurring, cards: await tarjetas(servidor), planning: await planes(red), undo: undo)
        XCTAssertEqual(hecho.saved?.description, "Portátil")
        XCTAssertTrue(hecho.error?.hasPrefix("El gasto se ha guardado, pero no se ha podido crear el pago fijo") == true)
        XCTAssertEqual(undo.text, "Gasto apuntado")
        let deshecho = await undo.undo()
        XCTAssertTrue(deshecho)
        XCTAssertTrue(finance.recent.isEmpty)
    }

    func testCompraAPlazosConLaRespuestaPerdidaSigueEnteraYDeshacerQuitaLasDos() async throws {
        let cards = await tarjetas(AplazadoSinRespuesta(servidor))
        let undo = UndoCenter()
        let hecho = await apunta(.installments, cards: cards, planning: await planes(servidor), undo: undo)
        XCTAssertNil(hecho.error, "Se aplazó: no se dice que no")
        XCTAssertNil(cards.error)
        let deshecho = await undo.undo()
        XCTAssertTrue(deshecho)
        let aplazados = try await servidor.cardInstallments(in: casa.id)
        XCTAssertTrue(aplazados.isEmpty)
        XCTAssertTrue(finance.recent.isEmpty)
    }

    func testCompraAPlazosSinConexionDiceQueNoSeAplazoYDeshacerQuitaElGasto() async throws {
        let cards = await tarjetas(servidor)
        await servidor.failCalls("saveInstallment(_:)")
        let undo = UndoCenter()
        let hecho = await apunta(.installments, cards: cards, planning: await planes(servidor), undo: undo)
        await servidor.clearFailures()
        XCTAssertTrue(hecho.error?.hasPrefix("El gasto se ha guardado, pero no se ha podido aplazar") == true)
        XCTAssertEqual(undo.text, "Gasto apuntado")
        let deshecho = await undo.undo()
        XCTAssertTrue(deshecho)
        XCTAssertTrue(finance.recent.isEmpty)
    }

    // MARK: 2. Un guardado que falla no quita el «Deshacer» de antes

    func testUnGuardadoQueFallaEnsenaSuErrorYDespuesVuelveElAvisoDeAntes() async throws {
        let undo = UndoCenter()
        var deshecho = false
        undo.offer("Gasto apuntado") { deshecho = true }
        let antes = undo.signal
        let visto = undo.noticeId
        undo.failed("No hay conexión.")
        XCTAssertEqual(undo.notice, UndoCenter.Notice(text: "No hay conexión.", isError: true), "Un solo aviso: el error")
        XCTAssertEqual(undo.signal, antes, "Lo de antes sigue")
        XCTAssertNotEqual(undo.noticeId, visto)
        let manager = UndoManager()
        manager.groupsByEvent = false
        manager.beginUndoGrouping()
        undo.register(on: manager) {}
        manager.endUndoGrouping()
        XCTAssertEqual(manager.undoActionName, "Gasto apuntado", "⌘Z sigue siendo de lo de antes")
        undo.close()
        XCTAssertEqual(undo.notice, UndoCenter.Notice(text: "Gasto apuntado", action: "Deshacer"), "Vuelve el aviso de antes")
        XCTAssertEqual(undo.noticeId, visto, "con su aviso, que vuelve a empezar su tiempo")
        let hecho = await undo.undo()
        XCTAssertTrue(hecho)
        XCTAssertTrue(deshecho)
    }

    func testSiFallaDeshacerYaNoQuedaNadaQueDeshacer() {
        let undo = UndoCenter()
        undo.offer("Gasto apuntado") {}
        undo.cannot("No se puede.")
        XCTAssertFalse(undo.canUndo)
        undo.close()
        XCTAssertNil(undo.notice)
    }

    func testElErrorDeOtroGuardadoNoQuitaElAvisoDelMovimientoBorrado() {
        let undo = UndoCenter()
        // Borrar un movimiento olvida el aviso común y deja el suyo (`lastDeleted`).
        undo.forget()
        undo.failed("No hay conexión.")
        XCTAssertFalse(undo.hasDone, "Un error no sustituye al aviso del movimiento borrado")
        undo.offer("Gasto apuntado") {}
        XCTAssertTrue(undo.hasDone, "Un guardado que sale bien, sí")
    }

    // MARK: 3. Meta a medias

    func testSiLaMetaCambiaAlQuitarSuMarcaSeHaDeshechoSoloUnaParte() async throws {
        let planning = PlanningModel(household: casa, recurring: servidor, goals: MetaCambiadaAlQuitarLaMarca(servidor), today: { [hoy] in hoy })
        let meta = try await servidor.createGoal(Goal(householdId: casa.id, name: "Viaje", target: Money(minor: 1_000)))
        await planning.load()
        let undo = UndoCenter()
        let aportacion = GoalContribution(householdId: casa.id, goalId: meta.id, amount: Money(minor: 1_000), madeOn: hoy)
        let guardada = await planning.contribute(aportacion, to: meta, undo: undo)
        XCTAssertTrue(guardada)
        XCTAssertNotNil(planning.goal(meta.id)?.completedAt, "Llega al objetivo: queda conseguida")
        let hecho = await undo.undo()
        XCTAssertFalse(hecho)
        XCTAssertEqual(undo.notice, UndoCenter.Notice(text: "Se ha deshecho solo una parte: algo ha cambiado desde entonces.", isError: true))
        let aportaciones = try await servidor.contributions(in: casa.id)
        XCTAssertTrue(aportaciones.isEmpty, "La aportación sí se ha borrado")
    }

    // MARK: 5. Quién es cada aviso

    func testCadaAvisoTieneSuPropiaSenal() {
        let undo = UndoCenter()
        var senales = Set<UUID>()
        for numero in 0..<50 {
            undo.offer("Gasto \(numero)") {}
            if let senal = undo.signal { senales.insert(senal) }
            undo.forget()
        }
        XCTAssertEqual(senales.count, 50, "Una señal no se repite aunque el aviso de antes ya no esté")
    }
}
