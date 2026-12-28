import STMCore
@testable import STMUI
import SwiftUI
import XCTest

/// La letra nueva (ORC-530): los dos pesos de un importe suelto y que nunca se parte ni encoge.
final class ImporteSueltoTests: XCTestCase {
    func testElSignoYLosEurosEnNegritaYLoDemasEnNormal() {
        let style = TextStyle.cuerpo
        let text = AmountText.attributed(Money(minor: -123_456).written(options: .standard), style: style)
        let runs = text.runs.map { (String(text[$0.range].characters), $0.font) }
        XCTAssertEqual(runs.map(\.0), ["\u{2212}1.234", ",56\u{00A0}€"])
        XCTAssertEqual(runs.map(\.1), [style.amount(strong: true), style.amount(strong: false)])
        // Sea cual sea el estilo: también en uno que es 600 o 400.
        XCTAssertNotEqual(style.amount(strong: true), style.numbers)
        // `cifraEnorme` es 600: ni la negrita ni lo normal del importe salen de su peso.
        XCTAssertNotEqual(TextStyle.cifraEnorme.amount(strong: false), TextStyle.cifraEnorme.numbers)
        XCTAssertNotEqual(TextStyle.cifraEnorme.amount(strong: true), TextStyle.cifraEnorme.numbers)
    }

    func testTapadoLosPuntosEnNegritaYElEuroEnNormal() {
        let style = TextStyle.cifra
        let text = AmountText.attributed(Money(minor: 98_290).written(options: MoneyDisplayOptions(hidesAmounts: true)), style: style)
        XCTAssertEqual(text.runs.map { String(text[$0.range].characters) }, ["••••", " €"])
        XCTAssertEqual(text.runs.map(\.font), [style.amount(strong: true), style.amount(strong: false)])
    }

    func testLasLetrasEstanEnElPaquete() {
        for name in [BrandFonts.family, BrandFonts.numbers] {
            XCTAssertNotNil(Bundle.module.url(forResource: name, withExtension: "ttf", subdirectory: "Fonts"), name)
        }
        XCTAssertEqual(BrandFonts.family, "Figtree")
        XCTAssertEqual(BrandFonts.numbers, "Outfit")
    }

    func testCabeAlLadoSiOcupaComoMuchoSuParte() {
        XCTAssertTrue(BesideOrBelowLayout.fitsBeside(valueWidth: 120, width: 328, part: 0.6))
        XCTAssertTrue(BesideOrBelowLayout.fitsBeside(valueWidth: 200, width: 400, part: 0.5), "justo en el límite")
    }

    func testSiNoCabeBaja() {
        XCTAssertFalse(BesideOrBelowLayout.fitsBeside(valueWidth: 260, width: 328, part: 0.6), "«−1.234.567,89 €» al 200 %")
        XCTAssertFalse(BesideOrBelowLayout.fitsBeside(valueWidth: 1, width: 0, part: 0.6), "una fila sin ancho")
    }

    /// Si no cabe en una línea, «X de Y» se corta solo entre los dos importes; un importe solo, «X/mes» o «de X» no se cortan.
    func testSoloSeCortaEntreDosImportes() {
        let spent = Money(minor: 123_456).written(options: .standard), limit = Money(minor: 150_000).written(options: .standard)
        let texts = { (written: WrittenAmount) in AmountText.lines(written).map { $0.text.replacingOccurrences(of: "\u{00A0}", with: " ") } }
        XCTAssertEqual(texts(.template("%@ de %@", spent, limit)), ["1.234,56 €", "de 1.500,00 €"])
        XCTAssertEqual(texts(Money(minor: -123_456_789).written(options: .standard)), ["\u{2212}1.234.567,89 €"])
        XCTAssertEqual(texts(.template("%@/mes", spent)), ["1.234,56 €/mes"])
        XCTAssertEqual(texts(.template("de %@", limit)), ["de 1.500,00 €"])
        // Los trozos siguen con sus pesos.
        XCTAssertEqual(AmountText.lines(.template("%@ de %@", spent, limit))[1].parts.first, .init(.text, "de "))
    }
}
