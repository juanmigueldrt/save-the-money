import XCTest
import STMCore
@testable import SaveTheMoney

/// «Deshacer» al apuntar dinero, desde los modelos de la app (docs/decisiones/deshacer.md). Datos inventados.
@MainActor
final class DeshacerAlApuntarTests: XCTestCase {
    private let hoy = CalendarDay(year: 2026, month: 12, day: 5) ?? CalendarDay()

    private func hogar() async throws -> (FinanceModel, Account, Account) {
        let services = AppServices.demo()
        let session = SessionModel(services: services)
        try await session.signUp(SignUpForm(username: "ana", password: "contrasena-de-prueba", passwordConfirmation: "contrasena-de-prueba"))
        try await session.createHousehold(name: "Casa de prueba")
        guard case .ready(_, let home) = session.state else { throw AppError.unknown("sin hogar") }
        let finance = FinanceModel(household: home, service: services.finance)
        _ = await finance.createAccount(AccountDraft(name: "Corriente", openingBalance: Money(minor: 100_000)))
        _ = await finance.createAccount(AccountDraft(name: "Ahorro"))
        let corriente = try XCTUnwrap(finance.activeAccounts.first { $0.name == "Corriente" })
        let ahorro = try XCTUnwrap(finance.activeAccounts.first { $0.name == "Ahorro" })
        return (finance, corriente, ahorro)
    }

    func testDeshacerUnGastoLoQuitaYRepetirloNoFalla() async throws {
        let (finance, corriente, _) = try await hogar()
        let nuevo = await finance.addMovement(MovementDraft(accountId: corriente.id, bookedOn: hoy,
                                                                          amount: Money(minor: -1_250), description: "Pan"))
        let gasto = try XCTUnwrap(nuevo)
        try await finance.removeSaved([gasto])
        XCTAssertEqual(finance.balance(of: corriente), Money(minor: 100_000))
        // Ya no está: está deshecho (regla 4).
        try await finance.removeSaved([gasto])
    }

    func testSiHaCambiadoNoSeDeshace() async throws {
        let (finance, corriente, _) = try await hogar()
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
        let (finance, corriente, ahorro) = try await hogar()
        let hecha = await finance.transfer(from: corriente, to: ahorro, amount: Money(minor: 30_000), on: hoy, description: "Al ahorro")
        XCTAssertTrue(hecha)
        XCTAssertEqual(finance.savedLegs.count, 2)
        try await finance.removeSaved(finance.savedLegs)
        XCTAssertTrue(finance.recent.isEmpty)
        XCTAssertEqual(finance.balance(of: ahorro), .zero)
    }

    func testUnGastoDeEsteMesCuentaEnElPanelYUnaTransferenciaNo() async throws {
        let (finance, corriente, _) = try await hogar()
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
        let (finance, corriente, ahorro) = try await hogar()
        let hecha = await finance.transfer(from: corriente, to: ahorro, amount: Money(minor: 30_000), on: hoy, description: "Al ahorro")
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
}
