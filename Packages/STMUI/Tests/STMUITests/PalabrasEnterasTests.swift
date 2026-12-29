import SwiftUI
import XCTest
@testable import STMUI

/// Con letra grande, ni el nombre de una fila con importe ni un título se parten dentro de una palabra (ORC-530, como el PR 220
/// de Android): si al lado del importe no cabe la palabra más larga del nombre, el importe baja; un título encoge lo justo.
final class PalabrasEnterasTests: XCTestCase {
    func testElImporteBajaSiNoCabeLaPalabraMasLarga() {
        XCTAssertTrue(BesideOrBelowLayout.fitsBeside(valueWidth: 100, width: 300, part: 0.6))
        XCTAssertTrue(BesideOrBelowLayout.fitsBeside(valueWidth: 100, width: 300, part: 0.6, word: 188, spacing: 12), "justo")
        XCTAssertFalse(BesideOrBelowLayout.fitsBeside(valueWidth: 100, width: 300, part: 0.6, word: 189, spacing: 12),
                       "«Presupuesto» no cabe al lado: el importe baja")
        XCTAssertFalse(BesideOrBelowLayout.fitsBeside(valueWidth: 200, width: 300, part: 0.6, word: 10, spacing: 12), "importe largo")
    }

    func testUnTituloEncogeLoJustoSinTope() {
        XCTAssertEqual(WholeWordsLayout.scale(width: 200, word: 150), 1)
        XCTAssertEqual(WholeWordsLayout.scale(width: 150, word: 150), 1, "justo")
        XCTAssertEqual(WholeWordsLayout.scale(width: 90, word: 150), 0.6, accuracy: 1e-9)
        XCTAssertEqual(WholeWordsLayout.scale(width: 0, word: 150), 0, "sin hueco, sin escala negativa")
    }

    #if canImport(AppKit)
    private func size(_ view: some View, width: CGFloat) -> CGSize {
        NSHostingController(rootView: view.environment(\.dynamicTypeSize, .accessibility5))
            .sizeThatFits(in: CGSize(width: width, height: .greatestFiniteMagnitude))
    }

    /// «Presupuesto» en un hueco más estrecho que la palabra: una sola línea, más pequeña, y no dos con la palabra partida.
    func testElTextoNoSeParteDentroDeUnaPalabra() {
        let font = Font.system(size: 40, weight: .semibold)
        let word = size(Text(verbatim: "Presupuesto").font(font).fixedSize(), width: 10_000)
        let narrow = word.width * 0.6
        let fitted = size(WholeWordsText("Presupuesto").font(font), width: narrow)
        XCTAssertLessThanOrEqual(fitted.width, narrow + 0.5)
        XCTAssertLessThan(fitted.height, word.height * 0.8, "una línea al 60 %, sin partir la palabra")
        // Varias palabras: pasa de línea entre palabras y no encoge si cada una cabe.
        let line = size(Text(verbatim: "Flujo de").font(font).fixedSize(), width: 10_000).width + 2
        let two = size(WholeWordsText("Flujo de caja").font(font), width: line)
        XCTAssertGreaterThan(two.height, word.height * 1.5, "«Flujo de» y «caja» en dos líneas, a su tamaño")
        XCTAssertLessThan(two.height, word.height * 2.5)
        // Lo mínimo que ocupa es su palabra más larga: así `BesideOrBelow` sabe si cabe al lado.
        XCTAssertEqual(size(WholeWordsText("Flujo de Presupuesto").font(font), width: 0).width, word.width, accuracy: 1)
    }
    #endif
}
