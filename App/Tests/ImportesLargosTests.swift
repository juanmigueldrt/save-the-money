import STMCore
import STMUI
import SwiftUI
import XCTest
@testable import SaveTheMoney

#if canImport(UIKit)
import UIKit

/// Importes largos con el tamaño de letra de accesibilidad más grande (ORC-530): nunca se cortan ni se salen. «X de Y» pasa a dos
/// líneas entre los dos importes; un importe solo sigue en una línea.
@MainActor
final class ImportesLargosTests: XCTestCase {
    /// El ancho de una fila de lista en un iPhone de 375 puntos (SE, mini), el más estrecho.
    private let rowWidth: CGFloat = 303

    private func size(_ view: some View, width: CGFloat) -> CGSize {
        UIHostingController(rootView: view.environment(\.dynamicTypeSize, .accessibility5))
            .sizeThatFits(in: CGSize(width: width, height: .greatestFiniteMagnitude))
    }

    private var oneLine: CGFloat { size(AmountText(Money(minor: 123_456)).textStyle(.cuerpo), width: 10_000).height }

    func testXDeYPasaADosLineasSinSalirse() {
        let amount = AmountText(.template(String(localized: "%@ de %@"), Money(minor: 123_456).written(), Money(minor: 150_000).written()))
        let fitted = size(amount.textStyle(.cuerpo), width: rowWidth)
        XCTAssertLessThanOrEqual(fitted.width, rowWidth)
        XCTAssertEqual(fitted.height, 2 * oneLine, accuracy: oneLine * 0.2, "dos líneas, una por importe")
    }

    /// También con las cifras grandes de un total: encoge lo justo, en una línea.
    func testUnImporteSoloNoSeSaleNiSeParte() {
        for (name, style) in [("cuerpo", TextStyle.cuerpo), ("cifraGrande", .cifraGrande), ("cifraEnorme", .cifraEnorme)] {
            let amount = AmountText(Money(minor: -123_456_789)).textStyle(style)
            let fitted = size(amount, width: rowWidth)
            XCTAssertLessThanOrEqual(fitted.width, rowWidth, name)
            XCTAssertLessThanOrEqual(fitted.height, size(amount, width: 10_000).height * 1.05, "\(name): en una línea")
        }
    }
}
#endif
