import XCTest
import STMCore
@testable import SaveTheMoney

private actor AvisosDePrestamos: ReminderScheduling {
    private(set) var dias: [CalendarDay] = []
    private(set) var veces = 0

    func replace(with reminders: [PlannedReminder], prefix: String) async {
        guard prefix == LoanReminders.prefix else { return }
        dias = reminders.map(\.fireOn)
        veces += 1
    }
}

/// El alta llega, pero su respuesta se pierde.
private actor ServidorQuePierde: LoanService {
    let real: InMemoryBackend
    private var pierde = true

    init(_ real: InMemoryBackend) { self.real = real }

    func arregla() { pierde = false }
    func loans(in householdId: UUID) async throws -> [Loan] { try await real.loans(in: householdId) }
    func createLoan(_ loan: Loan) async throws -> Loan {
        let saved = try await real.createLoan(loan)
        if pierde { throw AppError.network }
        return saved
    }
    func updateLoan(_ loan: Loan) async throws -> Loan { try await real.updateLoan(loan) }
    func deleteLoan(_ loanId: UUID) async throws { try await real.deleteLoan(loanId) }
    func deleteLoan(_ loanId: UUID, version: String) async throws { try await real.deleteLoan(loanId, version: version) }
}

/// Apuntar, devolver y deshacer un préstamo, con el servidor en memoria. Las mismas pruebas que `PrestamosTest` en Android.
/// Datos inventados.
@MainActor
final class PrestamosTests: XCTestCase {
    private var servidor = InMemoryBackend()
    private var casa = Household(name: "Casa")
    private var modelo: LoanModel!
    private var avisos = AvisosDePrestamos()
    private let hoy = CalendarDay(year: 2026, month: 12, day: 21)!

    override func setUp() async throws {
        servidor = InMemoryBackend()
        avisos = AvisosDePrestamos()
        _ = try await servidor.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        casa = try await servidor.createHousehold(name: "Casa")
        modelo = nuevoModelo(servidor)
    }

    private func nuevoModelo(_ service: any LoanService) -> LoanModel {
        let hoy = hoy
        return LoanModel(household: casa, service: service, reminders: avisos, today: { hoy })
    }

    private func dia(_ iso: String) -> CalendarDay {
        let p = iso.split(separator: "-").compactMap { Int($0) }
        return CalendarDay(year: p[0], month: p[1], day: p[2])!
    }

    private func prestamo(_ person: String = "Marta", _ direction: LoanDirection = .owedToMe, due: String? = "2026-12-31", remind: Bool = true) -> Loan {
        Loan(householdId: casa.id, direction: direction, person: person, amount: Money(minor: 8_000), lentOn: dia("2026-11-12"),
             dueOn: due.map { dia($0) }, remind: remind && due != nil)
    }

    private func guardados() async throws -> [Loan] { try await servidor.loans(in: casa.id) }

    func testDevolverYDeshacer() async throws {
        await modelo.load()
        let guardado = await modelo.save(prestamo())
        let apuntado = try XCTUnwrap(guardado)
        XCTAssertEqual(modelo.book(.owedToMe).signedTotal.minor, 8_000)
        var dias = await avisos.dias
        XCTAssertEqual(dias, [dia("2026-12-30")])

        let marcado = await modelo.settle(apuntado)
        let devuelto = try XCTUnwrap(marcado)
        XCTAssertEqual(devuelto.settledOn, hoy)
        XCTAssertEqual(modelo.book(.owedToMe).signedTotal, .zero)
        XCTAssertEqual(modelo.book(.owedToMe).settled, [devuelto])
        dias = await avisos.dias
        XCTAssertEqual(dias, [], "lo devuelto no avisa")

        let reabierto = await modelo.reopen(devuelto)
        XCTAssertEqual(modelo.book(.owedToMe).open, [reabierto])
        dias = await avisos.dias
        XCTAssertEqual(dias.count, 1)

        let borrado = await modelo.delete(try XCTUnwrap(reabierto))
        XCTAssertTrue(borrado)
        let quedan = try await guardados()
        XCTAssertEqual(quedan, [])
        dias = await avisos.dias
        XCTAssertEqual(dias, [])
    }

    func testUnoConFechaFuturaSeDaPorDevueltoEseDia() async throws {
        await modelo.load()
        var futuro = prestamo(due: nil)
        futuro.lentOn = dia("2026-12-25")
        let guardado = await modelo.save(futuro)
        let devuelto = await modelo.settle(try XCTUnwrap(guardado))
        XCTAssertEqual(devuelto?.settledOn, dia("2026-12-25"))
    }

    /// El alta llegó sin que se supiera y, antes de repetir, se cambió la fecha: hay un solo préstamo, con lo último.
    func testRepetirElAltaNoDuplicaYGuardaLoUltimo() async throws {
        let pierde = ServidorQuePierde(servidor)
        let modelo = nuevoModelo(pierde)
        await modelo.load()
        var loan = prestamo()
        let perdido = await modelo.save(loan)
        XCTAssertNil(perdido)
        XCTAssertEqual(modelo.error, AppError.network.text)
        await pierde.arregla()
        loan.dueOn = dia("2027-01-10")
        loan.remind = false
        let guardado = await modelo.save(loan)
        XCTAssertEqual(guardado?.dueOn, dia("2027-01-10"))
        let hay = try await guardados()
        XCTAssertEqual(hay, [guardado])
        loan.amount = Money(minor: 1)
        let otro = await modelo.save(loan)
        XCTAssertNil(otro)
        XCTAssertEqual(modelo.error, TransferDraft.storedWithOtherData)
    }

    func testSiCambioEnOtroDispositivoAvisaYSeVeLoNuevo() async throws {
        await modelo.load()
        let guardado = await modelo.save(prestamo())
        let leido = try XCTUnwrap(guardado)
        var otro = leido
        otro.amount = Money(minor: 9_000)
        _ = try await servidor.updateLoan(otro)
        let devuelto = await modelo.settle(leido)
        XCTAssertNil(devuelto)
        XCTAssertEqual(modelo.error, AppError.movementChanged.text)
        XCTAssertEqual(modelo.loan(leido.id)?.amount.minor, 9_000)
        XCTAssertEqual(modelo.loan(leido.id)?.isSettled, false)
    }

    func testUnaCargaFallidaNoTocaLosAvisosNiLoQueHabia() async throws {
        _ = try await servidor.createLoan(prestamo())
        await modelo.load()
        let antes = await avisos.veces
        await servidor.failCalls("loans(in:)")
        await modelo.load()
        let despues = await avisos.veces
        XCTAssertEqual(antes, despues)
        XCTAssertEqual(modelo.loans.count, 1)
        XCTAssertEqual(modelo.loadError, AppError.network.text)
        guard case .ready = LoansCardData.state(modelo) else { return XCTFail("lo que había se sigue viendo") }
    }

    func testLaTarjetaDistingueCargarFallarYVacio() async throws {
        guard case .loading = LoansCardData.state(modelo) else { return XCTFail("aún no se ha pedido nada") }
        await servidor.failCalls("loans(in:)")
        await modelo.load()
        guard case .failed = LoansCardData.state(modelo) else { return XCTFail("no llegan") }
        XCTAssertEqual(modelo.failure.text, "No llegan tus préstamos")
        await servidor.clearFailures()
        await modelo.load()
        guard case .empty = LoansCardData.state(modelo) else { return XCTFail("sin préstamos") }
        let guardado = await modelo.save(prestamo())
        await modelo.settle(try XCTUnwrap(guardado))
        guard case .empty = LoansCardData.state(modelo) else { return XCTFail("con todo devuelto no queda nada que enseñar") }
    }

    /// Sin la migración aplicada, Prestado lo dice; al aplicarla, basta con volver a cargar.
    func testSinLaTablaDiceQueAunNoEstaDisponible() async throws {
        await servidor.failCalls("loans(in:)", with: AppError.unknown("PGRST205"))
        await modelo.load()
        XCTAssertTrue(modelo.isMissing)
        XCTAssertEqual(modelo.failure.text, "Prestado aún no está disponible")
        await servidor.clearFailures()
        await modelo.load()
        XCTAssertFalse(modelo.isMissing)
        XCTAssertTrue(modelo.isLoaded)
    }

    func testEmpezarDeCeroLosBorra() async throws {
        await modelo.load()
        await modelo.save(prestamo())
        try await servidor.resetHousehold(casa.id)
        await modelo.load()
        XCTAssertEqual(modelo.loans, [])
        let dias = await avisos.dias
        XCTAssertEqual(dias, [])
    }

    // MARK: Textos

    private func lado(_ loans: Loan...) -> LoanBook { LoanBook(loans, direction: loans[0].direction, today: hoy) }

    func testElResumenDiceDeQuienYLoQueMasUrge() {
        let marta = prestamo(), ivan = prestamo("Iván", due: "2027-01-15"), vencido = prestamo("Nora", due: "2026-12-20")
        XCTAssertEqual(lado(marta, ivan).summary, "De 2 personas. La próxima, Marta, el 31 de diciembre.")
        XCTAssertEqual(lado(marta).summary, "De una persona. Acordasteis el 31 de diciembre.")
        XCTAssertEqual(lado(prestamo("Lucía", .iOwe, due: "2026-12-20")).summary, "A una persona. Venció ayer.")
        XCTAssertEqual(lado(marta, vencido).summary, "De 2 personas. El de Nora venció ayer.")
        XCTAssertEqual(lado(prestamo(due: "2026-12-01"), vencido).summary, "De 2 personas. Hay 2 vencidos.")
        XCTAssertEqual(lado(prestamo(due: "2026-12-21")).summary, "De una persona. Acordasteis hoy.")
        XCTAssertEqual(lado(prestamo(due: "2026-12-21"), ivan).summary, "De 2 personas. La próxima, Marta, hoy.")
        XCTAssertEqual(lado(prestamo(due: nil)).summary, "De una persona.")
        XCTAssertEqual(LoanBook([], direction: .iOwe, today: hoy).summary, "Nada pendiente.")
    }

    func testLaTarjetaDiceQuienes() {
        let marta = prestamo(), nora = prestamo("Nora", due: "2026-12-20")
        XCTAssertEqual(lado(marta).who, "Marta")
        XCTAssertEqual(lado(marta, prestamo("Iván", due: nil)).who, "Marta e Iván")
        XCTAssertEqual(lado(marta, prestamo("Hielo", due: nil)).who, "Marta y Hielo")
        XCTAssertEqual(lado(marta, prestamo("Iván", due: nil), prestamo("Luis", due: nil)).who, "Marta y 2 más")
        XCTAssertEqual(lado(nora).who, "Nora · venció ayer")
        XCTAssertEqual(lado(nora, marta).who, "Nora y Marta · 1 vencido")
    }

    func testLaFechaLlevaElAnoSiElMesNoBasta() {
        XCTAssertEqual(dia("2027-01-15").nearText(from: hoy), "15 ene")
        XCTAssertEqual(dia("2027-12-31").nearText(from: hoy), "31 dic 2027")
        XCTAssertEqual(dia("2025-12-31").nearText(from: hoy), "31 dic 2025")
    }
}
