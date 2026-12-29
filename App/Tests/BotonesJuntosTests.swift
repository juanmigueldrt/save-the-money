import STMUI
import SwiftUI
import XCTest
@testable import SaveTheMoney

/// Dos botones juntos («Cancelar» y «Guardar», «Confirmar» y «No se ha cobrado»…): a la par solo si a los dos les cabe en su
/// mitad su palabra más larga; si no, uno debajo del otro. Ninguna palabra se parte.
@MainActor
final class BotonesJuntosTests: XCTestCase {
    func testLaReglaMiraLaPalabraMasLargaDeCadaMitad() {
        // 343 de ancho y 8 entre los dos: 167,5 cada mitad.
        XCTAssertTrue(ButtonPairLayout.sideBySide(words: [167, 120], width: 343, spacing: 8))
        XCTAssertFalse(ButtonPairLayout.sideBySide(words: [168, 40], width: 343, spacing: 8))
        XCTAssertFalse(ButtonPairLayout.sideBySide(words: [40, 168], width: 343, spacing: 8))
        XCTAssertTrue(ButtonPairLayout.sideBySide(words: [300], width: 343, spacing: 8), "uno solo tiene todo el ancho")
    }

    #if canImport(UIKit)
    /// A la par, los dos con el alto del más alto: en un iPhone SE con la letra más grande, «Crear junta» baja a dos líneas y
    /// «Atrás» no, pero los dos botones miden lo mismo.
    func testALaParLosDosTienenElAltoDelMasAlto() {
        final class Altos { var valores: [Int: CGFloat] = [:] }
        let altos = Altos()
        let pair = ButtonPair {
            Button {} label: { WholeWordsText("Atrás") }.buttonStyle(SecondaryButtonStyle())
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { altos.valores[0] = $0 }
            Button {} label: { WholeWordsText("Crear junta") }.buttonStyle(PrimaryButtonStyle())
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { altos.valores[1] = $0 }
        }
        .frame(width: 343)
        .environment(\.dynamicTypeSize, .accessibility5)
        let host = UIHostingController(rootView: pair)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 375, height: 800))
        window.rootViewController = host
        window.makeKeyAndVisible()
        host.view.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(0.2))
        let atras = altos.valores[0] ?? 0, crear = altos.valores[1] ?? 0
        let una = UIHostingController(rootView: Button {} label: { WholeWordsText("Atrás") }.buttonStyle(SecondaryButtonStyle())
            .environment(\.dynamicTypeSize, .accessibility5)).sizeThatFits(in: CGSize(width: 167, height: 10_000)).height
        XCTAssertGreaterThan(crear, una + 10, "«Crear junta» va en dos líneas: si no, la prueba no mira nada")
        XCTAssertEqual(atras, crear, accuracy: 0.5, "«Atrás» con el alto de «Crear junta»")
        window.isHidden = true
    }

    /// Las parejas de la app, en un iPhone SE (375 de ancho, 343 sin los márgenes de la hoja), con la letra normal, las grandes
    /// normales y las de accesibilidad: van a la par o una debajo de otra según la palabra más larga, medida aquí aparte.
    func testEnUnIPhoneSEVanALaParSoloSiCabeLaPalabraMasLarga() {
        let width: CGFloat = 343, spacing = Spacing.s8, half = (width - spacing) / 2
        let pairs = [("Cancelar", "Guardar"), ("Cancelar", "Reintentar"), ("Atrás", "Crear junta"), ("Confirmar", "No se ha cobrado"),
                     ("Cambiar", "Recordarme")]
        var stacked: [String] = []
        for size in [DynamicTypeSize.large, .xxxLarge, .accessibility1, .accessibility3, .accessibility5] {
            func fit<V: View>(_ view: V, _ proposal: CGFloat) -> CGSize {
                UIHostingController(rootView: view.environment(\.dynamicTypeSize, size))
                    .sizeThatFits(in: CGSize(width: proposal, height: .greatestFiniteMagnitude))
            }
            func word(_ title: String) -> CGFloat {
                title.split(separator: " ").map { fit(Text(verbatim: String($0)).font(TextStyle.cuerpoFuerte.font).fixedSize(), 10_000).width }.max() ?? 0
            }
            for (first, second) in pairs {
                let pair = ButtonPair {
                    Button {} label: { WholeWordsText(first) }.buttonStyle(SecondaryButtonStyle())
                    Button {} label: { WholeWordsText(second) }.buttonStyle(PrimaryButtonStyle())
                }
                let one = fit(Button {} label: { WholeWordsText(first) }.buttonStyle(SecondaryButtonStyle()), width).height
                let got = fit(pair, width)
                let fits = word(first) <= half && word(second) <= half
                XCTAssertLessThanOrEqual(got.width, width + 0.5)
                if fits {
                    XCTAssertLessThan(got.height, 2 * one, "«\(first)» y «\(second)» a la par con \(size)")
                } else {
                    stacked.append("\(first)/\(size)")
                    XCTAssertGreaterThanOrEqual(got.height, 2 * one, "«\(first)» y «\(second)» uno debajo del otro con \(size)")
                }
            }
        }
        // Con la letra normal todo va a la par; con la más grande, «Cancelar» ya no cabe en media pantalla.
        XCTAssertFalse(stacked.contains { $0.hasSuffix("/large") }, "\(stacked)")
        XCTAssertTrue(stacked.contains("Cancelar/accessibility5"), "\(stacked)")
    }
    #endif
}
