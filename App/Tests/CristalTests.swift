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

    /// La hoja pone `strongFill` a sus controles si hay cristal; en este simulador (iOS 27, macOS 27) lo hay.
    @MainActor
    func testLaHojaDeCristalPasaSusGrisesARellenoFuerte() {
        XCTAssertTrue(Cristal.isOn)
        let seen = Seen()
        let sheet = PanelSheet(title: "Hoja") { Probe(seen: seen) }
        #if os(macOS)
        let window = NSWindow(contentViewController: NSHostingController(rootView: sheet))
        window.setContentSize(CGSize(width: 420, height: 600))
        window.layoutIfNeeded()
        #else
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 600))
        window.rootViewController = UIHostingController(rootView: sheet)
        window.makeKeyAndVisible()
        window.layoutIfNeeded()
        #endif
        RunLoop.main.run(until: Date().addingTimeInterval(0.2))
        _ = window
        XCTAssertEqual(seen.strong, true)
        XCTAssertEqual(Palette.relleno(strong: true), Palette.rellenoFuerte)
        XCTAssertEqual(Palette.relleno(strong: false), Palette.relleno)
    }

    /// «Cancelar» y «Atrás» dentro de una hoja de cristal: en reposo ya son `rellenoFuerte`, así que pulsados se notan bajando
    /// al 70 %. Fuera, pulsados pasan de `relleno` a `rellenoFuerte`.
    func testElBotonSecundarioPulsadoSeNotaTambienDentroDelCristal() {
        let inside = (SecondaryButtonStyle.look(pressed: false, strong: true, destructive: false),
                      SecondaryButtonStyle.look(pressed: true, strong: true, destructive: false))
        XCTAssertEqual(inside.0.fill, Palette.rellenoFuerte)
        XCTAssertTrue(inside.0.fill != inside.1.fill || inside.0.opacity != inside.1.opacity, "pulsado se nota")
        XCTAssertEqual(SecondaryButtonStyle.look(pressed: false, strong: false, destructive: false).fill, Palette.relleno)
        XCTAssertEqual(SecondaryButtonStyle.look(pressed: true, strong: false, destructive: false).fill, Palette.rellenoFuerte)
    }
}

/// Lo que ve un control de dentro de la hoja.
private final class Seen {
    var strong: Bool?
}

private struct Probe: View {
    let seen: Seen
    @Environment(\.strongFill) private var strong

    var body: some View {
        seen.strong = strong
        return Color.clear.frame(height: 10)
    }
}
