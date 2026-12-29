import XCTest
import SwiftUI
@testable import SaveTheMoney

/// B2: el botón que guarda. Si va rápido no cambia nada; si tarda, dice «Guardando…»; al guardarse, su ✓.
final class BotonQueGuardaTests: XCTestCase {
    func testSiVaRapidoNoCambiaNadaYSiTardaDiceQueGuarda() {
        XCTAssertEqual(SavePhase.of(isWorking: true, isSlow: false, isDone: false), .idle)
        XCTAssertEqual(SavePhase.of(isWorking: true, isSlow: true, isDone: false), .slow)
        XCTAssertEqual(SavePhase.of(isWorking: false, isSlow: true, isDone: false), .idle, "Si falla, vuelve a ser el de antes")
    }

    func testAlGuardarseEnseñaSuCheckAunqueSigaTrabajando() {
        XCTAssertEqual(SavePhase.of(isWorking: true, isSlow: true, isDone: true), .done)
        XCTAssertEqual(SavePhase.quietTime, .milliseconds(300))
    }
}
