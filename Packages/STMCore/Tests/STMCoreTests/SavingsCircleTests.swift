import XCTest
@testable import STMCore

/// Las reglas de las juntas (con los casos de `testdata/vectors/savings_circles.json`, compartidos con Android), su CSV y el
/// servicio en memoria, que imita las funciones del servidor. Datos inventados.
final class SavingsCircleTests: XCTestCase {
    private struct Put: Decodable {
        var day: String, amount: Int

        init(from decoder: Decoder) throws {
            var c = try decoder.unkeyedContainer()
            day = try c.decode(String.self)
            amount = try c.decode(Int.self)
        }
    }
    private struct Case: Decodable {
        var name: String; var kind: CircleKind; var cadence: CircleCadence; var starts: String; var contributions: [Put]
        var my_target: Int?; var contribution: Int?; var turns: [String]?; var my_turn: Int?; var received: String?
        var put: Int; var remaining: Int; var percent: Int; var suggested: Int?; var next: String?
        var payout: Int?; var turn: Int?; var ends: String?; var finished: Bool?; var collector: String?; var my_day: String?
        var awaits: Bool?; var due: Int?; var late: Int?
    }
    private struct Vectors: Decodable { var today: String; var vectors: [Case] }

    private let casa = UUID()
    private var hoy: CalendarDay { day("2026-12-21") }

    private func day(_ iso: String) -> CalendarDay { CalendarDay(iso: iso)! }

    private func bote(in home: UUID? = nil) -> SavingsCircle {
        SavingsCircle(householdId: home ?? casa, name: "Viaje", kind: .pot, startsOn: day("2026-10-01"), myTarget: Money(minor: 20_000))
    }

    private func turnos(in home: UUID? = nil) -> SavingsCircle {
        SavingsCircle(householdId: home ?? casa, name: "Oficina", kind: .rotating, startsOn: day("2026-12-05"), contribution: Money(minor: 5_000),
                      turns: ["Tú", "Nora"], myTurn: 1)
    }

    func testCadaCasoCompartido() throws {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("testdata/vectors/savings_circles.json")
        let file = try JSONDecoder().decode(Vectors.self, from: Data(contentsOf: url))
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            let circle = SavingsCircle(householdId: casa, name: v.name, kind: v.kind, cadence: v.cadence, startsOn: day(v.starts),
                                       myTarget: v.my_target.map { Money(minor: $0) }, contribution: v.contribution.map { Money(minor: $0) },
                                       turns: v.turns, myTurn: v.my_turn, payoutReceivedOn: v.received.map { day($0) })
            let puts = v.contributions.map { CircleContribution(householdId: casa, circleId: circle.id, amount: Money(minor: $0.amount), madeOn: day($0.day)) }
            let other = CircleContribution(householdId: casa, circleId: UUID(), amount: Money(minor: 1), madeOn: hoy)
            let p = CircleProgress(circle, contributions: puts + [other], today: day(file.today))
            XCTAssertNil(circle.issue, v.name)
            XCTAssertEqual(p.put.minor, v.put, v.name)
            XCTAssertEqual(p.remaining.minor, v.remaining, v.name)
            XCTAssertEqual(p.percent, v.percent, v.name)
            XCTAssertEqual(p.suggested?.minor, v.suggested, v.name)
            XCTAssertEqual(p.nextDay?.iso, v.next, v.name)
            guard circle.kind == .rotating else { continue }
            XCTAssertEqual(p.payout.minor, v.payout, v.name)
            XCTAssertEqual(p.currentTurn, v.turn, v.name)
            XCTAssertEqual(p.turnEnds?.iso, v.ends, v.name)
            XCTAssertEqual(p.isFinished, v.finished, v.name)
            XCTAssertEqual(p.collector, v.collector, v.name)
            XCTAssertEqual(p.myDay?.iso, v.my_day, v.name)
            XCTAssertEqual(p.awaitsPayout, v.awaits, v.name)
            XCTAssertEqual(p.due.minor, v.due, v.name)
            XCTAssertEqual(p.late.minor, v.late, v.name)
        }
    }

    func testLoQueNoValeSeDiceAntesDeMandarlo() {
        func issue(_ circle: SavingsCircle, _ change: (inout SavingsCircle) -> Void) -> SavingsCircle.Issue? {
            var circle = circle
            change(&circle)
            return circle.issue
        }
        XCTAssertNil(bote().issue)
        XCTAssertNil(turnos().issue)
        XCTAssertEqual(issue(bote()) { $0.name = " " }, .nameMissing)
        XCTAssertNil(issue(bote()) { $0.name = String(repeating: "😀", count: 60) })
        XCTAssertEqual(issue(bote()) { $0.name = String(repeating: "a", count: 61) }, .nameTooLong)
        XCTAssertEqual(issue(bote()) { $0.note = String(repeating: "a", count: 501) }, .noteTooLong)
        XCTAssertEqual(issue(bote()) { $0.myTarget = nil }, .targetNotPositive)
        XCTAssertEqual(issue(bote()) { $0.people = 1 }, .wrongPeople)
        XCTAssertEqual(issue(turnos()) { $0.contribution = .zero }, .contributionNotPositive)
        XCTAssertEqual(issue(turnos()) { $0.turns = ["Tú"] }, .wrongPeople)
        XCTAssertEqual(issue(turnos()) { $0.turns = nil }, .wrongPeople)
        XCTAssertEqual(issue(turnos()) { $0.turns = ["Tú", " "] }, .personMissing)
        XCTAssertEqual(issue(turnos()) { $0.turns = ["Tú", String(repeating: "a", count: 41)] }, .personTooLong)
        XCTAssertEqual(issue(turnos()) { $0.myTurn = 3 }, .turnMissing)
        XCTAssertEqual(issue(turnos()) { $0.myTurn = nil }, .turnMissing)
        XCTAssertEqual(CircleContribution(householdId: casa, circleId: casa, amount: .zero, madeOn: hoy).issue, .amountNotPositive)
    }

    func testLasQueSiguenEnMarchaVanDelante() {
        var abril = bote(), archivada = turnos()
        abril.name = "Abril"
        abril.myTarget = Money(minor: 100)
        archivada.archivedAt = Date()
        let circles = [archivada, turnos(), abril, bote()]
        let puts = [CircleContribution(householdId: casa, circleId: abril.id, amount: Money(minor: 100), madeOn: hoy)]
        XCTAssertEqual(CircleProgress.active(circles, contributions: puts, today: hoy).map(\.circle.name), ["Oficina", "Viaje", "Abril"])
        XCTAssertEqual(CircleProgress.archived(circles, contributions: puts, today: hoy).map(\.id), [archivada.id])
    }

    func testElCSVLlevaCadaAporteYLasJuntasVacias() {
        var viaje = bote()
        viaje.note = "=1"
        let put = CircleContribution(householdId: casa, circleId: viaje.id, amount: Money(minor: 2_500), madeOn: hoy)
        XCTAssertEqual(String(bytes: SavingsCirclesCSV.data([viaje, turnos()], contributions: [put]).dropFirst(3), encoding: .utf8), """
            Junta;Tipo;Tu parte;Aporte por turno;Turnos;Tu turno;Empieza;Cobrado el;Nota;Fecha del aporte;Importe;Moneda\r
            Oficina;Por turnos;;50,00;Tú, Nora;1;05/12/2026;;;;;\r
            Viaje;Bote común;200,00;;;;01/10/2026;;'=1;21/12/2026;25,00;EUR\r

            """)
    }

    // MARK: Servicio en memoria

    private func rechaza(_ expected: AppError, _ operation: () async throws -> Void) async {
        do {
            try await operation()
            XCTFail("debería fallar con \(expected)")
        } catch {
            XCTAssertEqual(error as? AppError, expected)
        }
    }

    func testRepetirNoDuplicaYUnaVersionAntiguaNoSeGuarda() async throws {
        let backend = InMemoryBackend()
        _ = try await backend.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        let home = try await backend.createHousehold(name: "Casa de prueba").id
        var nueva = turnos(in: home)
        nueva.name = " Oficina "
        nueva.payoutReceivedOn = hoy
        let first = try await backend.createSavingsCircle(nueva)
        XCTAssertEqual(first.name, "Oficina")
        XCTAssertNil(first.payoutReceivedOn, "nace sin cobrar")
        let second = try await backend.createSavingsCircle(nueva)
        XCTAssertEqual(second, first)
        nueva.name = "Otra"
        await rechaza(.invalidInput(TransferDraft.storedWithOtherData)) { _ = try await backend.createSavingsCircle(nueva) }

        var cobrada = first
        cobrada.payoutReceivedOn = hoy
        let saved = try await backend.updateSavingsCircle(cobrada)
        XCTAssertEqual(saved.payoutReceivedOn, hoy)
        await rechaza(.movementChanged) { _ = try await backend.updateSavingsCircle(first) }

        var put = CircleContribution(householdId: home, circleId: first.id, amount: Money(minor: 5_000), madeOn: hoy)
        for _ in 0..<2 { _ = try await backend.createCircleContribution(put) }
        var puts = try await backend.circleContributions(in: home)
        XCTAssertEqual(puts, [put])
        put.amount = Money(minor: 1)
        await rechaza(.invalidInput(TransferDraft.storedWithOtherData)) { _ = try await backend.createCircleContribution(put) }

        for _ in 0..<2 { try await backend.deleteSavingsCircle(first.id) }
        puts = try await backend.circleContributions(in: home)
        XCTAssertEqual(puts, [], "sus aportes se van con ella")
    }

    /// Nadie ve las de otro miembro ni aporta en ellas; «Empezar de cero» se las lleva; quien es quitado las exporta.
    func testSonDeCadaPersonaYSeVanConSusDatos() async throws {
        let backend = InMemoryBackend(), password = "contrasena-de-prueba"
        _ = try await backend.signUp(username: Username("ana"), password: password, displayName: nil)
        let home = try await backend.createHousehold(name: "Casa de prueba").id
        let deAna = try await backend.createSavingsCircle(bote(in: home))
        let code = try await backend.createInvite(for: home).code
        _ = try await backend.signUp(username: Username("bruno"), password: password, displayName: nil)
        _ = try await backend.acceptInvite(XCTUnwrap(InviteCode(code)))
        let bruno = try await backend.myProfile().id
        var vistas = try await backend.savingsCircles(in: home)
        XCTAssertEqual(vistas, [])
        await rechaza(.unknown("junta de otra persona")) {
            _ = try await backend.createCircleContribution(CircleContribution(householdId: home, circleId: deAna.id, amount: Money(minor: 1), madeOn: hoy))
        }
        try await backend.deleteSavingsCircle(deAna.id)
        _ = try await backend.createSavingsCircle(bote(in: home))
        try await backend.resetHousehold(home)
        vistas = try await backend.savingsCircles(in: home)
        XCTAssertEqual(vistas, [])
        let suya = try await backend.createSavingsCircle(turnos(in: home))
        let put = try await backend.createCircleContribution(CircleContribution(householdId: home, circleId: suya.id, amount: Money(minor: 1), madeOn: hoy))

        _ = try await backend.signIn(username: Username("ana"), password: password)
        try await backend.removeMember(bruno, from: home)
        vistas = try await backend.savingsCircles(in: home)
        XCTAssertEqual(vistas, [deAna], "lo de Ana no se toca")
        _ = try await backend.signIn(username: Username("bruno"), password: password)
        let export = try await backend.removedHouseholdExport(home)
        XCTAssertEqual(export.circles, [suya])
        XCTAssertEqual(export.circleContributions, [put])
    }

    /// Antes de la migración, el servidor no las manda.
    func testLaExportacionConYSinJuntasSeLee() throws {
        let old = try JSONDecoder().decode(RemovedHouseholdExport.self, from: Data(#"{"accounts":[],"categories":[],"movements":[]}"#.utf8))
        XCTAssertNil(old.circles)
        let new = #"{"accounts":[],"categories":[],"movements":[],"savings_circles":[],"savings_circle_contributions":[]}"#
        XCTAssertEqual(try JSONDecoder().decode(RemovedHouseholdExport.self, from: Data(new.utf8)).circles, [])
    }
}
