import SwiftUI
import XCTest
@testable import STMUI

/// Dentro de una hoja de cristal (ORC-532), los grises de `relleno` pasan a `rellenoFuerte` donde se pintan.
final class RellenoFuerteTests: XCTestCase {
    func testElGrisDeUnControlSeResuelveConLaHoja() {
        var env = EnvironmentValues()
        XCTAssertEqual(ControlFill().resolve(in: env), Palette.relleno, "fuera de una hoja de cristal")
        env.strongFill = true
        XCTAssertEqual(ControlFill().resolve(in: env), Palette.rellenoFuerte, "dentro")
    }
}
