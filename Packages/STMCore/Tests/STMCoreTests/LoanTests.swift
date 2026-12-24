import XCTest
@testable import STMCore

/// Las reglas de los préstamos: estado, orden y totales (con los casos de `testdata/vectors/loans.json`, compartidos con
/// Android), avisos, y el servicio en memoria, que imita las funciones del servidor. Datos inventados.
final class LoanTests: XCTestCase {
    private struct Row: Decodable {
        var id: String; var direction: LoanDirection; var person: String; var amount: Int; var lent: String; var due: String?; var settled: String?
    }
    private struct Case: Decodable {
        var direction: LoanDirection; var open: [[String]]; var settled: [String]; var total: Int; var people: Int; var next: String?
        var overdue: [String]
    }
    private struct Vectors: Decodable { var today: String; var loans: [Row]; var vectors: [Case] }

    private let casa = UUID()
    private var hoy: CalendarDay { day("2026-12-21") }

    private func day(_ iso: String) -> CalendarDay {
        let p = iso.split(separator: "-").compactMap { Int($0) }
        return CalendarDay(year: p[0], month: p[1], day: p[2])!
    }

    private func prestamo(_ direction: LoanDirection = .owedToMe, due: String? = "2026-12-31", remind: Bool = true) -> Loan {
        Loan(householdId: casa, direction: direction, person: "Marta", amount: Money(minor: 8_000), lentOn: day("2026-11-12"),
             dueOn: due.map { day($0) }, remind: remind)
    }

    func testEstadoOrdenYTotales() throws {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("testdata/vectors/loans.json")
        let file = try JSONDecoder().decode(Vectors.self, from: Data(contentsOf: url))
        var names: [UUID: String] = [:]
        let loans = file.loans.map { row in
            let loan = Loan(householdId: casa, direction: row.direction, person: row.person, amount: Money(minor: row.amount), lentOn: day(row.lent),
                            dueOn: row.due.map { day($0) }, settledOn: row.settled.map { day($0) })
            names[loan.id] = row.id
            return loan
        }
        XCTAssertFalse(file.vectors.isEmpty)
        for v in file.vectors {
            let name = v.direction.rawValue
            let book = LoanBook(loans, direction: v.direction, today: day(file.today))
            XCTAssertEqual(book.open.map { [names[$0.id] ?? "", $0.status(on: book.today).rawValue] }, v.open, name)
            XCTAssertEqual(book.settled.map { names[$0.id] }, v.settled, name)
            XCTAssertEqual(book.signedTotal.minor, v.direction == .owedToMe ? v.total : -v.total, name)
            XCTAssertEqual(book.people.count, v.people, name)
            XCTAssertEqual(book.next.flatMap { names[$0.id] }, v.next, name)
            XCTAssertEqual(book.overdue.map { names[$0.id] }, v.overdue, name)
        }
    }

    func testLoQueNoValeSeDiceAntesDeMandarlo() {
        func issue(_ change: (inout Loan) -> Void) -> Loan.Issue? {
            var loan = prestamo()
            change(&loan)
            return loan.issue
        }
        XCTAssertNil(prestamo().issue)
        XCTAssertNil(prestamo(due: nil, remind: false).issue)
        XCTAssertEqual(issue { $0.amount = .zero }, .amountNotPositive)
        XCTAssertEqual(issue { $0.person = "  " }, .personMissing)
        XCTAssertNil(issue { $0.person = String(repeating: "😀", count: 60) })
        XCTAssertEqual(issue { $0.person = String(repeating: "a", count: 61) }, .personTooLong)
        XCTAssertEqual(issue { $0.dueOn = day("2026-11-11") }, .dueBeforeLent)
        XCTAssertEqual(issue { $0.settledOn = day("2026-11-11") }, .settledBeforeLent)
        XCTAssertEqual(issue { $0.dueOn = nil }, .reminderWithoutDue)
        XCTAssertEqual(issue { $0.note = String(repeating: "a", count: 201) }, .noteTooLong)
    }

    func testSoloAvisaElDiaAntesDeLoPendiente() {
        var devuelto = prestamo()
        devuelto.settledOn = day("2026-12-01")
        let avisos = LoanReminders.plan([prestamo(.iOwe, due: "2026-12-22"), prestamo(due: "2026-12-21"), prestamo(remind: false), devuelto,
                                         prestamo(due: "2027-06-01"), prestamo()], today: hoy)
        XCTAssertEqual(avisos.map(\.fireOn), [day("2026-12-21"), day("2026-12-30")])
        XCTAssertEqual(avisos.map(\.title), ["Mañana: devolver a Marta", "Mañana: Marta te devuelve"])
        XCTAssertEqual(avisos.last?.body, "Quedasteis en que te devuelve \(Money(minor: 8_000).formatted()) el 31 de diciembre.")
        XCTAssertTrue(avisos.allSatisfy { $0.hour == 9 && $0.id.hasPrefix(LoanReminders.prefix) })
    }

    func testElCSVLlevaCadaDatoEnSuColumna() {
        var loan = prestamo(.iOwe)
        loan.note = "=1;2"
        XCTAssertEqual(String(bytes: LoansCSV.data([loan]).dropFirst(3), encoding: .utf8), """
            Tipo;Persona;Importe;Moneda;Fecha del préstamo;Fecha acordada;Devuelto el;Nota\r
            Debo;Marta;80,00;EUR;12/11/2026;31/12/2026;;"'=1;2"\r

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

    func testRepetirElAltaNoDuplicaYUnaVersionAntiguaNoSeGuarda() async throws {
        let backend = InMemoryBackend()
        _ = try await backend.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        let home = try await backend.createHousehold(name: "Casa de prueba").id
        var nuevo = Loan(householdId: home, direction: .iOwe, person: " Lucía ", amount: Money(minor: 4_500), lentOn: hoy)
        nuevo.settledOn = hoy
        let first = try await backend.createLoan(nuevo)
        XCTAssertEqual(first.person, "Lucía")
        XCTAssertNil(first.settledOn, "nace pendiente")
        nuevo.dueOn = day("2026-12-31")
        let second = try await backend.createLoan(nuevo)
        XCTAssertEqual(second, first)
        nuevo.amount = Money(minor: 1)
        await rechaza(.invalidInput(TransferDraft.storedWithOtherData)) { _ = try await backend.createLoan(nuevo) }

        var devuelto = first
        devuelto.settledOn = hoy
        let saved = try await backend.updateLoan(devuelto)
        XCTAssertEqual(saved.settledOn, hoy)
        await rechaza(.movementChanged) { _ = try await backend.updateLoan(first) }
        try await backend.deleteLoan(first.id)
        try await backend.deleteLoan(first.id)
        await rechaza(.movementChanged) { _ = try await backend.updateLoan(saved) }
    }

    /// Nadie ve los de otro miembro; «Empezar de cero» y salir del hogar se los llevan; quien es quitado los exporta.
    func testSonDeCadaPersonaYSeVanConSusDatos() async throws {
        let backend = InMemoryBackend(), password = "contrasena-de-prueba"
        _ = try await backend.signUp(username: Username("ana"), password: password, displayName: nil)
        let home = try await backend.createHousehold(name: "Casa de prueba").id
        func apunta(_ person: String) async throws {
            _ = try await backend.createLoan(Loan(householdId: home, direction: .iOwe, person: person, amount: Money(minor: 100), lentOn: hoy))
        }
        func personas() async throws -> [String] { try await backend.loans(in: home).map(\.person) }
        try await apunta("Marta")
        let code = try await backend.createInvite(for: home).code
        _ = try await backend.signUp(username: Username("bruno"), password: password, displayName: nil)
        _ = try await backend.acceptInvite(XCTUnwrap(InviteCode(code)))
        let bruno = try await backend.myProfile().id
        var vistos = try await personas()
        XCTAssertEqual(vistos, [])
        try await apunta("Iván")
        try await backend.resetHousehold(home)
        vistos = try await personas()
        XCTAssertEqual(vistos, [])
        try await apunta("Nora")

        _ = try await backend.signIn(username: Username("ana"), password: password)
        try await backend.removeMember(bruno, from: home)
        vistos = try await personas()
        XCTAssertEqual(vistos, ["Marta"], "lo de Ana no se toca")
        _ = try await backend.signIn(username: Username("bruno"), password: password)
        let export = try await backend.removedHouseholdExport(home)
        XCTAssertEqual(export.loans?.map(\.person), ["Nora"])
    }

    /// Antes de la migración, el servidor no manda `loans`.
    func testLaExportacionSinPrestamosSeLee() throws {
        let export = try JSONDecoder().decode(RemovedHouseholdExport.self, from: Data(#"{"accounts":[],"categories":[],"movements":[]}"#.utf8))
        XCTAssertNil(export.loans)
    }
}
