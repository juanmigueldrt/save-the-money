import XCTest
import STMCore
@testable import SaveTheMoney

/// La base de las animaciones (ORC-487): qué entra la primera vez del día y cómo cambia una cifra.
@MainActor
final class AnimacionesBaseTests: XCTestCase {
    private var defaults: UserDefaults!
    private let hoy = CalendarDay(year: 2026, month: 12, day: 27)!
    private let manana = CalendarDay(year: 2026, month: 12, day: 28)!

    override func setUp() {
        defaults = UserDefaults(suiteName: "AnimacionesBaseTests")
        defaults.removePersistentDomain(forName: "AnimacionesBaseTests")
    }

    func testUnGraficoEntraUnaVezAlDiaYVuelveAEntrarAlDiaSiguiente() {
        let vistos = FirstTimeToday(defaults: defaults)
        XCTAssertTrue(vistos.isPending("compare.card", today: hoy))
        vistos.mark("compare.card", today: hoy)
        XCTAssertFalse(vistos.isPending("compare.card", today: hoy))
        XCTAssertTrue(vistos.isPending("compare.screen", today: hoy), "Cada gráfico cuenta aparte")
        XCTAssertTrue(vistos.isPending("compare.card", today: manana))
    }

    func testLoVistoHoySeGuardaEnElDispositivo() {
        FirstTimeToday(defaults: defaults).mark("compare.card", today: hoy)
        XCTAssertFalse(FirstTimeToday(defaults: defaults).isPending("compare.card", today: hoy), "Al abrir la app otra vez ya está dibujado")
    }

    func testLoDeCadaCosaEntraUnaVezPorCadaUnaYSuIdNoSeGuarda() {
        let vistos = FirstTimeToday(defaults: defaults)
        vistos.mark("account.line", today: hoy, thing: "id-1")
        XCTAssertFalse(vistos.isPending("account.line", today: hoy, thing: "id-1"))
        XCTAssertTrue(vistos.isPending("account.line", today: hoy, thing: "id-2"), "Si abres dos cuentas, se dibujan las dos")
        XCTAssertTrue(vistos.isPending("account.line", today: manana, thing: "id-1"))
        XCTAssertFalse(defaults.dictionaryRepresentation().values.contains { "\($0)".contains("id-1") }, "Los ids no se guardan")
        XCTAssertTrue(FirstTimeToday(defaults: defaults).isPending("account.line", today: hoy, thing: "id-1"))
    }

    func testAlCerrarSesionSeOlvidaTodo() {
        let vistos = FirstTimeToday(defaults: defaults)
        vistos.mark("compare.card", today: hoy)
        vistos.mark("account.line", today: hoy, thing: "id-1")
        vistos.forget()
        XCTAssertTrue(vistos.isPending("compare.card", today: hoy))
        XCTAssertTrue(vistos.isPending("account.line", today: hoy, thing: "id-1"))
        XCTAssertTrue(LocalAccountData.accountKeys.contains(FirstTimeToday.defaultsKey), "La siguiente cuenta no hereda lo visto")
    }

    func testUnaCifraRuedaSoloConLosImportesALaVistaYConMovimiento() {
        XCTAssertEqual(NumberChange.of(hidesAmounts: false, reduceMotion: false), .roll)
        XCTAssertEqual(NumberChange.of(hidesAmounts: false, reduceMotion: true), .fade)
        XCTAssertEqual(NumberChange.of(hidesAmounts: true, reduceMotion: false), .instant, "Ocultos, nada enseña cuánto ha cambiado")
        XCTAssertEqual(NumberChange.of(hidesAmounts: true, reduceMotion: true), .instant)
    }
}
