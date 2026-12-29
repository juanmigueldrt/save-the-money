import STMUI
import SwiftUI
import XCTest
@testable import SaveTheMoney

/// Con letra de accesibilidad, ninguna palabra se parte dentro (ORC-530): ni el detalle de una fila de «Más» («32 % más que en
/// noviembre») ni los botones de la barra de selección de Movimientos. Lo mínimo que ocupan es su palabra más larga entera.
@MainActor
final class PalabrasEnterasAppTests: XCTestCase {
    private func size(_ view: some View, width: CGFloat) -> CGSize {
        let root = view.environment(\.dynamicTypeSize, .accessibility5)
        let box = CGSize(width: width, height: .greatestFiniteMagnitude)
        #if os(macOS)
        return NSHostingController(rootView: root).sizeThatFits(in: box)
        #else
        return UIHostingController(rootView: root).sizeThatFits(in: box)
        #endif
    }

    private func word(_ text: String, _ style: TextStyle) -> CGFloat {
        size(Text(verbatim: text).textStyle(style).fixedSize(), width: 10_000).width
    }

    /// Con un título corto, para que lo mínimo lo marque el detalle.
    func testElDetalleDeUnaFilaDeMasNoParteNoviembre() {
        let row = SectionRow(title: "Ir", detail: "32 % más que en noviembre", systemImage: "chart.bar")
        XCTAssertGreaterThanOrEqual(size(row, width: 0).width, word("noviembre", .detalle) - 0.5)
    }

    /// En un iPhone de 375 con letra de accesibilidad no caben con su nombre: van en una fila, con el icono, y no en varias
    /// líneas con «Revisado» partido.
    func testLosBotonesDeLaSeleccionNoSePartenDentroDeUnaPalabra() {
        let actions = SelectionActions(review: {}, edit: {}, delete: {}).font(Typography.subheadline)
        let line = size(Text(verbatim: "Revisado").font(Typography.subheadline).fixedSize(), width: 10_000).height
        XCTAssertLessThan(size(actions, width: 343).height, line * 1.5)
    }
}
