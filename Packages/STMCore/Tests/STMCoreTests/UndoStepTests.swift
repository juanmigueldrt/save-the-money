import XCTest
@testable import STMCore

/// Qué hace «Deshacer» con cada fila, con los casos de `testdata/vectors/undo.json`, compartidos con Android.
final class UndoStepTests: XCTestCase {
    private struct Case: Decodable { var name: String; var saved: String?; var now: String?; var asBefore: Bool?; var step: String }
    private struct Vectors: Decodable { var created: [Case]; var changed: [Case] }

    private func vectors() throws -> Vectors {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("testdata/vectors/undo.json")
        return try JSONDecoder().decode(Vectors.self, from: Data(contentsOf: url))
    }

    func testLoCreadoSeQuitaSoloSiSigueComoSeGuardo() throws {
        let cases = try vectors().created
        XCTAssertFalse(cases.isEmpty)
        for v in cases {
            XCTAssertEqual(UndoStep.created(saved: v.saved, exists: v.now != nil, now: v.now).rawValue, v.step, v.name)
        }
    }

    func testLoCambiadoVuelveAComoEstabaSoloSiSigueComoSeGuardo() throws {
        let cases = try vectors().changed
        XCTAssertFalse(cases.isEmpty)
        for v in cases {
            let step = UndoStep.changed(saved: v.saved, exists: v.now != nil, now: v.now, asBefore: v.asBefore ?? false)
            XCTAssertEqual(step.rawValue, v.step, v.name)
        }
    }

    /// El servicio en memoria imita el borrado del servidor con `id = … and updated_at = …`. Datos inventados.
    func testElServicioBorraSoloLaVersionQueSeGuardoYRepetirloNoFalla() async throws {
        let backend = InMemoryBackend()
        _ = try await backend.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        let home = try await backend.createHousehold(name: "Casa")
        let account = try await backend.createAccount(AccountDraft(name: "Corriente", openingBalance: Money(minor: 1000)), in: home.id)
        let day = CalendarDay(year: 2026, month: 10, day: 1)!
        let saved = try await backend.addMovement(MovementDraft(accountId: account.id, bookedOn: day, amount: Money(minor: -300),
                                                                description: "Pan"), in: home.id)
        var changed = saved
        changed.description = "Pan y leche"
        let now = try await backend.updateMovement(changed)

        do {
            try await backend.deleteMovement(saved.id, version: try XCTUnwrap(saved.updatedAt))
            XCTFail("Con otra versión no se borra")
        } catch AppError.movementChanged {}
        let kept = try await backend.movements(in: home.id, ids: [saved.id])
        XCTAssertEqual(kept.count, 1)

        try await backend.deleteMovement(saved.id, version: try XCTUnwrap(now.updatedAt))
        let left = try await backend.movements(in: home.id, ids: [saved.id])
        XCTAssertTrue(left.isEmpty)
        // Ya no está: está deshecho.
        try await backend.deleteMovement(saved.id, version: try XCTUnwrap(now.updatedAt))
    }

    func testUnPrestamoSoloSeBorraEnLaVersionQueSeGuardo() async throws {
        let backend = InMemoryBackend()
        _ = try await backend.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        let home = try await backend.createHousehold(name: "Casa")
        let day = CalendarDay(year: 2026, month: 12, day: 1)!
        let saved = try await backend.createLoan(Loan(householdId: home.id, direction: .owedToMe, person: "Marta",
                                                      amount: Money(minor: 8_000), lentOn: day))
        var settled = saved
        settled.settledOn = day
        let now = try await backend.updateLoan(settled)
        do {
            try await backend.deleteLoan(saved.id, version: try XCTUnwrap(saved.updatedAt))
            XCTFail("Ya se dio por devuelto: ha cambiado")
        } catch AppError.movementChanged {}
        try await backend.deleteLoan(saved.id, version: try XCTUnwrap(now.updatedAt))
        let left = try await backend.loans(in: home.id)
        XCTAssertTrue(left.isEmpty)
    }

    func testUnPagoFijoSoloSeBorraEnLaVersionQueSeGuardoConSusCargos() async throws {
        let backend = InMemoryBackend()
        _ = try await backend.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        let home = try await backend.createHousehold(name: "Casa")
        let account = try await backend.createAccount(AccountDraft(name: "Corriente"), in: home.id)
        let day = CalendarDay(year: 2026, month: 12, day: 1)!
        let saved = try await backend.createRecurring(RecurringSeries(householdId: home.id, name: "Música", kind: .subscription,
                                                                      amount: Money(minor: 999), accountId: account.id, startsOn: day))
        var renamed = saved
        renamed.name = "Música y vídeo"
        let now = try await backend.updateRecurring(renamed)
        do {
            try await backend.deleteRecurring(saved.id, version: try XCTUnwrap(saved.updatedAt))
            XCTFail("Ha cambiado: no se borra")
        } catch AppError.movementChanged {}
        let kept = try await backend.recurringSeries(in: home.id)
        XCTAssertEqual(kept.count, 1)
        try await backend.deleteRecurring(saved.id, version: try XCTUnwrap(now.updatedAt))
        let left = try await backend.recurringSeries(in: home.id)
        XCTAssertTrue(left.isEmpty)
        // Ya no está: está deshecho.
        try await backend.deleteRecurring(saved.id, version: try XCTUnwrap(now.updatedAt))
    }

    func testUnaOperacionYSuPlanSoloSeBorranEnLaVersionQueSeGuardo() async throws {
        let backend = InMemoryBackend()
        _ = try await backend.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        let home = try await backend.createHousehold(name: "Casa")
        let day = CalendarDay(year: 2026, month: 12, day: 1)!
        let fund = try await backend.createHolding(Holding(householdId: home.id, name: "Fondo", price: 20))
        let trade = try await backend.addTrade(InvestmentTrade(householdId: home.id, holdingId: fund.id, tradedOn: day, quantity: 10,
                                                               price: 20), cash: nil)
        let plan = try await backend.createPlan(InvestmentPlan(householdId: home.id, holdingId: fund.id, amount: Money(minor: 5_000),
                                                               startsOn: day.adding(months: 1)))
        do {
            try await backend.deleteTrade(trade.id, version: "otra")
            XCTFail("Con otra versión no se borra la operación")
        } catch AppError.movementChanged {}
        do {
            try await backend.deletePlan(plan.id, version: "otra")
            XCTFail("Con otra versión no se borra el plan")
        } catch AppError.movementChanged {}
        try await backend.deleteTrade(trade.id, version: try XCTUnwrap(trade.updatedAt))
        try await backend.deletePlan(plan.id, version: try XCTUnwrap(plan.updatedAt))
        let trades = try await backend.trades(in: home.id)
        let plans = try await backend.investmentPlans(in: home.id)
        XCTAssertTrue(trades.isEmpty)
        XCTAssertTrue(plans.isEmpty)
        // Ya no están: está deshecho.
        try await backend.deleteTrade(trade.id, version: try XCTUnwrap(trade.updatedAt))
        try await backend.deletePlan(plan.id, version: try XCTUnwrap(plan.updatedAt))
    }
}
