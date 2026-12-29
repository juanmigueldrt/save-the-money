import XCTest
import SwiftUI
import STMUI
@testable import SaveTheMoney

/// El cristal (ORC-532): Liquid Glass desde iOS 26 y macOS 26; antes, y si se pide macizo, macizo.
final class CristalTests: XCTestCase {
    private func version(_ major: Int) -> OperatingSystemVersion { OperatingSystemVersion(majorVersion: major, minorVersion: 0, patchVersion: 0) }

    func testHayCristalDesdeLaVersion26() {
        XCTAssertFalse(Cristal.isOn(version(17), solid: false), "iOS 17: macizo")
        XCTAssertFalse(Cristal.isOn(version(25), solid: false))
        XCTAssertTrue(Cristal.isOn(version(26), solid: false), "iOS 26 y macOS 26: Liquid Glass")
        XCTAssertTrue(Cristal.isOn(version(27), solid: false))
        XCTAssertFalse(Cristal.isOn(version(27), solid: true), "pedido macizo")
    }

    /// Dentro de una hoja de cristal, el gris pasa a `rellenoFuerte`; en este simulador (iOS 27, macOS 27) hay cristal.
    func testDentroDelCristalElGrisEsRellenoFuerte() {
        XCTAssertTrue(Cristal.isOn)
        XCTAssertEqual(Cristal.relleno, Palette.rellenoFuerte)
    }
}
