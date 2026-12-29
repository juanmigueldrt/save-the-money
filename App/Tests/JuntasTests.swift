import XCTest
import STMCore
@testable import SaveTheMoney

/// El alta llega, pero su respuesta se pierde.
private actor ServidorQuePierde: SavingsCircleService {
    let real: InMemoryBackend
    private var pierde = true

    init(_ real: InMemoryBackend) { self.real = real }

    func arregla() { pierde = false }
    func savingsCircles(in householdId: UUID) async throws -> [SavingsCircle] { try await real.savingsCircles(in: householdId) }
    func createSavingsCircle(_ circle: SavingsCircle) async throws -> SavingsCircle {
        let saved = try await real.createSavingsCircle(circle)
        if pierde { throw AppError.network }
        return saved
    }
    func updateSavingsCircle(_ circle: SavingsCircle) async throws -> SavingsCircle { try await real.updateSavingsCircle(circle) }
    func deleteSavingsCircle(_ circleId: UUID) async throws { try await real.deleteSavingsCircle(circleId) }
    func circleContributions(in householdId: UUID) async throws -> [CircleContribution] { try await real.circleContributions(in: householdId) }
    func createCircleContribution(_ contribution: CircleContribution) async throws -> CircleContribution { try await real.createCircleContribution(contribution) }
    func deleteCircleContribution(_ contributionId: UUID) async throws { try await real.deleteCircleContribution(contributionId) }
}

/// Crear una junta, aportar, cobrar y deshacer, con el servidor en memoria. Las mismas pruebas que `JuntasTest` en Android, y el
/// formulario por pasos. Datos inventados.
@MainActor
final class JuntasTests: XCTestCase {
    private var servidor = InMemoryBackend()
    private var casa = Household(name: "Casa")
    private var modelo: CircleModel!
    private let hoy = CalendarDay(year: 2026, month: 12, day: 21)!

    override func setUp() async throws {
        servidor = InMemoryBackend()
        _ = try await servidor.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        casa = try await servidor.createHousehold(name: "Casa")
        modelo = nuevoModelo(servidor)
    }

    private func nuevoModelo(_ service: any SavingsCircleService) -> CircleModel {
        let hoy = hoy
        return CircleModel(household: casa, service: service, today: { hoy })
    }

    private func dia(_ iso: String) -> CalendarDay {
        let p = iso.split(separator: "-").compactMap { Int($0) }
        return CalendarDay(year: p[0], month: p[1], day: p[2])!
    }

    private func bote(_ name: String = "Viaje", target: Int = 20_000) -> SavingsCircle {
        SavingsCircle(householdId: casa.id, name: name, kind: .pot, startsOn: dia("2026-10-01"), myTarget: Money(minor: target))
    }

    private func turnos(_ names: [String] = ["Tú", "Nora"], mine: Int = 1, starts: String = "2026-12-05", cadence: CircleCadence = .month) -> SavingsCircle {
        SavingsCircle(householdId: casa.id, name: "Oficina", kind: .rotating, cadence: cadence, startsOn: dia(starts), contribution: Money(minor: 5_000),
                      turns: names, myTurn: mine)
    }

    private func guardada(_ circle: SavingsCircle) async throws -> SavingsCircle {
        let saved = await modelo.save(circle)
        return try XCTUnwrap(saved)
    }

    // MARK: Modelo

    func testAportarYBorrar() async throws {
        await modelo.load()
        let junta = try await guardada(bote()), id = UUID()
        for _ in 1...2 {
            let ok = await modelo.contribute(Money(minor: 5_000), to: junta, on: hoy, id: id)
            XCTAssertTrue(ok)
        }
        XCTAssertEqual(modelo.progress(junta).put.minor, 5_000, "repetir el mismo aporte no lo duplica")
        let otro = await modelo.contribute(Money(minor: 6_000), to: junta, on: hoy, id: id)
        XCTAssertFalse(otro)
        XCTAssertEqual(modelo.error, TransferDraft.storedWithOtherData)

        let aporte = try XCTUnwrap(modelo.contributions.first)
        let borrado = await modelo.delete(aporte)
        XCTAssertTrue(borrado)
        XCTAssertEqual(modelo.progress(junta).put, .zero)
        await modelo.restore(aporte)
        await modelo.restore(aporte)
        let guardados = try await servidor.circleContributions(in: casa.id)
        XCTAssertEqual(guardados, [aporte], "«Deshacer» lo devuelve una sola vez")
        XCTAssertEqual(modelo.progress(junta).put.minor, 5_000)

        await modelo.delete(junta)
        let juntas = try await servidor.savingsCircles(in: casa.id), aportes = try await servidor.circleContributions(in: casa.id)
        XCTAssertEqual(juntas, [])
        XCTAssertEqual(aportes, [], "sus aportes se van con ella")
        XCTAssertEqual(modelo.contributions, [])
    }

    func testCobrarYDeshacer() async throws {
        await modelo.load()
        let junta = try await guardada(turnos())
        XCTAssertTrue(modelo.progress(junta).awaitsPayout)
        let marcada = await modelo.setReceived(junta, true), cobrada = try XCTUnwrap(marcada)
        XCTAssertEqual(cobrada.payoutReceivedOn, hoy)
        XCTAssertFalse(modelo.progress(cobrada).awaitsPayout)
        let deshecha = await modelo.setReceived(cobrada, false)
        XCTAssertNotNil(deshecha)
        XCTAssertNil(deshecha?.payoutReceivedOn)
    }

    /// El alta llegó sin que se supiera y, antes de repetir, se cambió algo: hay una sola junta, con lo último.
    func testRepetirElAltaNoDuplicaYGuardaLoUltimo() async throws {
        let pierde = ServidorQuePierde(servidor), modelo = nuevoModelo(pierde)
        await modelo.load()
        var junta = bote()
        let perdida = await modelo.save(junta)
        XCTAssertNil(perdida)
        XCTAssertEqual(modelo.error, AppError.network.text)
        await pierde.arregla()
        junta.myTarget = Money(minor: 30_000)
        junta.people = 4
        let guardada = await modelo.save(junta)
        XCTAssertEqual(guardada?.myTarget?.minor, 30_000)
        let hay = try await servidor.savingsCircles(in: casa.id)
        XCTAssertEqual(hay, [guardada])
    }

    func testSiCambioEnOtroDispositivoAvisaYSeVeLoNuevo() async throws {
        await modelo.load()
        let leida = try await guardada(bote())
        var otra = leida
        otra.name = "Viaje largo"
        _ = try await servidor.updateSavingsCircle(otra)
        let archivada = await modelo.setArchived(leida, true)
        XCTAssertNil(archivada)
        XCTAssertEqual(modelo.error, AppError.movementChanged.text)
        XCTAssertEqual(modelo.circle(leida.id)?.name, "Viaje largo")
    }

    /// Sin los aportes, una junta diría que no se ha puesto nada: no se enseña a medias.
    func testUnaCargaAMediasNoSeEnsena() async throws {
        _ = try await servidor.createSavingsCircle(bote())
        guard case .loading = CircleProgress.state(modelo, kind: .pot) else { return XCTFail("aún no se ha pedido nada") }
        await servidor.failCalls("circleContributions(in:)")
        await modelo.load()
        XCTAssertFalse(modelo.isLoaded)
        XCTAssertEqual(modelo.circles, [])
        guard case .failed = CircleProgress.state(modelo, kind: .pot) else { return XCTFail("no llegan") }
        XCTAssertEqual(modelo.failure.text, "No llegan tus juntas")
        await servidor.clearFailures()
        await modelo.load()
        guard case .ready = CircleProgress.state(modelo, kind: .pot) else { return XCTFail("ya han llegado") }
        guard case .empty = CircleProgress.state(modelo, kind: .rotating) else { return XCTFail("de esa forma no hay") }
        await servidor.failCalls("savingsCircles(in:)")
        await modelo.load()
        XCTAssertEqual(modelo.circles.count, 1, "si falla después, se quedan las que había")
        XCTAssertEqual(modelo.loadError, AppError.network.text)
    }

    /// Sin la migración aplicada, Ahorro lo dice; al aplicarla, basta con volver a cargar.
    func testSinLasTablasDiceQueAunNoEstanDisponibles() async throws {
        await servidor.failCalls("savingsCircles(in:)", with: AppError.unknown("PGRST205"))
        await modelo.load()
        XCTAssertTrue(modelo.isMissing)
        XCTAssertEqual(modelo.failure.text, "Las juntas aún no están disponibles")
        await servidor.clearFailures()
        await modelo.load()
        XCTAssertFalse(modelo.isMissing)
        XCTAssertTrue(modelo.isLoaded)
    }

    func testLasArchivadasVanAparteYLasCompletasAlFinal() async throws {
        await modelo.load()
        let completa = try await guardada(bote("Abril", target: 100))
        await modelo.contribute(Money(minor: 100), to: completa, on: hoy, id: UUID())
        _ = try await guardada(bote())
        await modelo.setArchived(try await guardada(turnos()), true)
        XCTAssertEqual(modelo.active.map(\.circle.name), ["Viaje", "Abril"])
        XCTAssertEqual(modelo.archived.map(\.circle.name), ["Oficina"])
        guard case .ready(let item) = CircleProgress.state(modelo, kind: .pot) else { return XCTFail("hay una") }
        XCTAssertEqual(item.circle.name, "Viaje")
    }

    func testLaTarjetaAhorroPideUnaMeta() async throws {
        let hoy = hoy
        let planning = PlanningModel(household: casa, recurring: servidor, goals: servidor, today: { hoy })
        await planning.load()
        await modelo.load()
        let junta = try await guardada(bote())
        guard case .empty = SavingsCardData.state(planning, circles: modelo) else { return XCTFail("sin metas, aunque haya juntas") }
        await planning.save(Goal(householdId: casa.id, name: "Vacaciones", target: Money(minor: 120_000), starting: Money(minor: 68_400)))
        guard case .ready(let data) = SavingsCardData.state(planning, circles: modelo) else { return XCTFail("hay una meta") }
        XCTAssertEqual(data.goals.map(\.percent), [57])
        XCTAssertEqual(data.pot?.id, junta.id)
    }

    func testEmpezarDeCeroLasBorra() async throws {
        await modelo.load()
        _ = try await guardada(bote())
        try await servidor.resetHousehold(casa.id)
        await modelo.load()
        XCTAssertEqual(modelo.circles, [])
    }

    // MARK: Formulario

    func testElBorradorNuevoPorTurnosSaleListo() throws {
        var draft = CircleDraft(nil, kind: .rotating, today: hoy)
        draft.name = "Oficina"
        draft.amount = "50"
        let junta = draft.applied(to: bote(), today: hoy)
        XCTAssertNil(junta.issue)
        XCTAssertEqual(junta.turns, ["Tú", "Persona 2", "Persona 3", "Persona 4", "Persona 5"])
        XCTAssertEqual(junta.myTurn, 1)
        XCTAssertEqual(junta.contribution?.minor, 5_000)
        XCTAssertNil(junta.myTarget, "lo de un bote común no se guarda en una por turnos")
        draft.kind = .pot
        let otra = draft.applied(to: junta, today: hoy)
        XCTAssertNil(otra.issue)
        XCTAssertEqual(otra.myTarget?.minor, 5_000)
        XCTAssertNil(otra.turns)
        XCTAssertNil(otra.myTurn)
        XCTAssertNil(otra.contribution)
    }

    func testMoverYQuitarNoPierdenElTurnoPropio() {
        var draft = CircleDraft(turnos(["Iván", "Nora", "Tú"], mine: 3), today: hoy)
        draft.move(2, by: -1)
        XCTAssertEqual(draft.turns.map(\.name), ["Iván", "Tú", "Nora"])
        XCTAssertEqual(draft.applied(to: turnos(), today: hoy).myTurn, 2)
        draft.move(0, by: -1)
        draft.move(2, by: 1)
        XCTAssertEqual(draft.turns.map(\.name), ["Iván", "Tú", "Nora"], "de los extremos no se sale")
        draft.move(1, by: 1)
        draft.removePerson()
        XCTAssertEqual(draft.turns.map(\.name), ["Iván", "Tú"], "se quita la última que no sea la propia")
        XCTAssertEqual(draft.applied(to: turnos(), today: hoy).myTurn, 2)
        XCTAssertFalse(draft.canRemovePerson)
        draft.addPerson()
        XCTAssertEqual(draft.turns.last?.name, "Persona 3")
    }

    func testEnUnBoteDecirCuantasPersonasEsOpcional() {
        var draft = CircleDraft(bote(), today: hoy)
        XCTAssertNil(draft.peopleCount)
        XCTAssertFalse(draft.canRemovePerson)
        draft.addPerson()
        XCTAssertEqual(draft.people, 2)
        draft.addPerson()
        draft.removePerson()
        draft.removePerson()
        XCTAssertNil(draft.people)
        draft.people = 50
        XCTAssertFalse(draft.canAddPerson)
    }

    func testSiElTurnoPropioPasaAMasAdelanteYaNoEstaCobrado() {
        var junta = turnos()
        junta.payoutReceivedOn = hoy
        var draft = CircleDraft(junta, today: hoy)
        XCTAssertEqual(draft.applied(to: junta, today: hoy), junta, "sin tocar nada, queda igual")
        draft.move(0, by: 1)
        XCTAssertNil(draft.applied(to: junta, today: hoy).payoutReceivedOn)
    }

    // MARK: Textos

    private func progreso(_ circle: SavingsCircle, _ puesto: (Int, String)...) -> CircleProgress {
        CircleProgress(circle, contributions: puesto.map {
            CircleContribution(householdId: casa.id, circleId: circle.id, amount: Money(minor: $0.0), madeOn: dia($0.1))
        }, today: hoy)
    }

    func testCuandoCobras() {
        let cinco = ["Iván", "Sara", "Nora", "Tú", "Pablo"]
        let enero = progreso(turnos(cinco, mine: 4, starts: "2026-10-05"))
        XCTAssertEqual(enero.payoutText, "Tú cobras en enero")
        XCTAssertEqual(enero.payoutDetail, "5 de enero de 2027. Es el turno 4 de 5.")
        XCTAssertEqual(enero.stage, "Turno 3 de 5.")
        XCTAssertEqual(enero.orderText, "Según tu orden, este mes cobra Nora.")
        XCTAssertEqual(progreso(turnos()).payoutText, "Este mes cobras tú")
        XCTAssertEqual(progreso(turnos(starts: "2026-12-15", cadence: .week)).payoutText, "Ahora cobras tú")
        XCTAssertEqual(progreso(turnos(starts: "2026-12-10", cadence: .week)).payoutText, "Te tocaba cobrar el 10 de diciembre")
        XCTAssertEqual(progreso(turnos(mine: 2, starts: "2026-12-15", cadence: .week)).payoutText, "Tú cobras el 22 de diciembre")
        XCTAssertEqual(progreso(turnos(starts: "2027-01-05")).stage, "El primer turno es el 5 de enero.")
        var cobrada = turnos()
        cobrada.payoutReceivedOn = dia("2026-12-20")
        XCTAssertEqual(progreso(cobrada).payoutText, "Ya has cobrado")
        XCTAssertEqual(progreso(cobrada).payoutDetail, "Recibido: ayer")
    }

    func testLoQueTocaPoner() {
        let junta = turnos(["Iván", "Sara", "Tú"], mine: 3, starts: "2026-11-05")
        let nada = progreso(junta)
        XCTAssertEqual(nada.dueTitle, "Tu aporte de diciembre")
        XCTAssertEqual(nada.dueAmount.minor, 10_000)
        XCTAssertEqual(nada.dueDetail, "Incluye \(Money(minor: 5_000).formatted()) de antes")
        XCTAssertEqual(progreso(junta, (5_000, "2026-11-05")).dueDetail, "Hasta el 4 de enero")
        let alDia = progreso(junta, (5_000, "2026-11-05"), (5_000, "2026-12-20"))
        XCTAssertEqual(alDia.dueDetail, "Último aporte: ayer")
        XCTAssertEqual(alDia.dueAmount.minor, 5_000)
    }

    func testElProximoAporteDeUnBote() {
        XCTAssertEqual(progreso(bote()).nextText, "Próximo aporte: el 1 de enero", "el primero aún no tiene importe")
        XCTAssertEqual(progreso(bote()).contributeTitle, "Aportar")
        let puesto = progreso(bote(), (2_500, "2026-12-01"))
        XCTAssertEqual(puesto.nextText, "Próximo aporte: \(Money(minor: 2_500).formatted()) el 1 de enero")
        XCTAssertEqual(puesto.contributeTitle, "Aportar \(Money(minor: 2_500).formatted())")
        XCTAssertNil(progreso(bote(), (20_000, "2026-12-01")).nextText)
        XCTAssertEqual(bote().summary, "Bote común")
        XCTAssertEqual(turnos().summary, "Por turnos · 2 personas")
    }

    func testLoPuestoDelTotalSinCentimosSiNoLosHay() {
        let texto = Money(minor: 68_400).outOf(Money(minor: 120_000)).replacingOccurrences(of: "\u{A0}", with: " ")
        XCTAssertEqual(texto, "684 de 1.200 €")
        let conCentimos = Money(minor: 68_450).outOf(Money(minor: 120_000)).replacingOccurrences(of: "\u{A0}", with: " ")
        XCTAssertEqual(conCentimos, "684,50 de 1.200 €")
    }

    func testCadaErrorDeLaJuntaSeDice() {
        var junta = bote(" ")
        XCTAssertEqual(junta.issue?.text, "Ponle un nombre a la junta.")
        junta = bote(target: 0)
        XCTAssertEqual(junta.issue?.text, "Indica cuánto pones tú en total.")
        XCTAssertEqual(turnos(["Tú"]).issue?.text, "Una junta es de 2 a 50 personas.")
        XCTAssertEqual(turnos(["Tú", " "]).issue?.text, "Falta el nombre de alguna persona.")
        XCTAssertEqual(turnos(mine: 3).issue?.text, "Indica cuál es tu turno.")
    }
}
