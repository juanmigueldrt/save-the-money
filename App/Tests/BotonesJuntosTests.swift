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
        XCTAssertTrue(ButtonPair.sideBySide(words: [167, 120], width: 343, spacing: 8))
        XCTAssertFalse(ButtonPair.sideBySide(words: [168, 40], width: 343, spacing: 8))
        XCTAssertFalse(ButtonPair.sideBySide(words: [40, 168], width: 343, spacing: 8))
        XCTAssertTrue(ButtonPair.sideBySide(words: [300], width: 343, spacing: 8), "uno solo tiene todo el ancho")
    }

    #if canImport(UIKit)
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
