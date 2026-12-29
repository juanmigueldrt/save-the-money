import Foundation
@testable import STMCore
import XCTest

/// Los pesos de un importe suelto (ORC-530), con `testdata/vectors/amount_parts.json`, el mismo vector que lee Android
/// (ImporteEscritoTest.kt).
final class WrittenAmountTests: XCTestCase {
    private struct Vector: Decodable {
        var cut: [Cut]
        var euros: [Euros]
    }

    private struct Cut: Decodable {
        var name: String
        var pieces: [[String]]
        var expected: [Run]
    }

    private struct Euros: Decodable {
        var name: String
        var minor: Int
        var decimals: Bool?
        var signed: Bool?
        var symbol: Bool?
        var hidden: Bool?
        var roundsToUnits: Bool?
        var plusSign: Bool?
        var expected: [Run]
    }

    /// `["−1.234", true]`.
    private struct Run: Decodable, Equatable {
        var text: String
        var strong: Bool

        init(text: String, strong: Bool) {
            self.text = text
            self.strong = strong
        }

        init(from decoder: Decoder) throws {
            var c = try decoder.unkeyedContainer()
            text = try c.decode(String.self).replacingOccurrences(of: "\u{00A0}", with: " ")
            strong = try c.decode(Bool.self)
        }
    }

    private static let vector: Vector = {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("testdata/vectors/amount_parts.json")
        // swiftlint:disable:next force_try
        return try! JSONDecoder().decode(Vector.self, from: Data(contentsOf: url))
    }()

    /// El espacio antes del € es fijo (U+00A0) en Apple y normal en Android: no cambia el peso, así que no se compara.
    private func runs(_ written: WrittenAmount) -> [Run] {
        written.runs.map { Run(text: $0.text.replacingOccurrences(of: "\u{00A0}", with: " "), strong: $0.strong) }
    }

    func testElCorteSaleDeLosTrozosDelFormato() throws {
        XCTAssertFalse(Self.vector.cut.isEmpty)
        for test in Self.vector.cut {
            let parts = try test.pieces.map { piece in
                let kind = try XCTUnwrap(WrittenAmount.Kind(rawValue: piece[0]), test.name)
                return WrittenAmount.Part(kind, piece[1])
            }
            XCTAssertEqual(runs(WrittenAmount(parts: parts)), test.expected, test.name)
        }
    }

    /// Las opciones de Android que Apple no tiene se cumplen con las suyas: sin céntimos es redondear a euros, y el «+» es
    /// `signedWritten`, que la vista usa si «Mostrar +» está puesto.
    func testLosEurosDeLaApp() {
        XCTAssertFalse(Self.vector.euros.isEmpty)
        for test in Self.vector.euros {
            let options = MoneyDisplayOptions(hidesAmounts: test.hidden ?? false,
                                              roundsToUnits: (test.roundsToUnits ?? false) || test.decimals == false)
            let money = Money(minor: test.minor)
            let signed = (test.signed ?? false) && (test.plusSign ?? true)
            var written = signed ? money.signedWritten(options: options) : money.written(options: options)
            if test.symbol == false { written = written.withoutSymbol }
            XCTAssertEqual(runs(written), test.expected, test.name)
            // El texto es el de siempre: lo que lee VoiceOver y lo que va en las frases.
            if test.symbol != false {
                XCTAssertEqual(written.text, signed ? money.signedText(options: options) : money.formatted(options: options), test.name)
            }
        }
    }

    /// Con el formato de moneda de otras regiones: en negrita solo el signo, las cifras enteras y sus separadores de miles; los
    /// céntimos y el símbolo, nunca. El texto es el del sistema.
    func testConElFormatoDeOtrasRegiones() {
        let cases: [(Money, String)] = [
            (Money(minor: -123_456, currency: "USD"), "en_US"), (Money(minor: -123_456, currency: "EUR"), "de_DE"),
            (Money(minor: 123_456, currency: "EUR"), "fr_FR"), (Money(minor: -123_456, currency: "CHF"), "de_CH"),
            (Money(minor: 123_456, currency: "JPY"), "ja_JP"), (Money(minor: 0, currency: "EUR"), "es_ES"),
            (Money(minor: 12_345_678, currency: "INR"), "hi_IN"), (Money(minor: -12_345_678, currency: "EUR"), "es_ES")
        ]
        for (money, id) in cases {
            let locale = Locale(identifier: id)
            let code = money.currency
            let written = money.written(locale: locale, options: .standard)
            let name = "\(code) en \(id)"
            let system = money.decimal.formatted(.currency(code: code).locale(locale)).replacingOccurrences(of: "-", with: "\u{2212}")
            XCTAssertEqual(written.text, system, name)
            let strong = written.parts.filter { WrittenAmount.isStrong($0.kind) }.map(\.text).joined()
            let normal = written.parts.filter { !WrittenAmount.isStrong($0.kind) }.map(\.text).joined()
            let separator = locale.groupingSeparator ?? ""
            XCTAssertTrue(strong.allSatisfy { $0.isNumber || separator.contains($0) || $0 == "\u{2212}" }, "\(name): «\(strong)»")
            XCTAssertTrue(strong.contains { $0.isNumber }, name)
            if code == "JPY" {
                XCTAssertFalse(normal.contains { $0.isNumber }, "\(name): sin decimales")
            } else {
                XCTAssertTrue(normal.contains(locale.decimalSeparator ?? ","), "\(name): la coma o el punto decimal, en normal")
            }
        }
    }

    func testDosImportesConDe() {
        let written = Money(minor: 98_290).written(options: .standard).withoutSymbol + .text(" de ")
            + Money(minor: 150_000).written(options: .standard)
        XCTAssertEqual(written.text, "982,90 de 1.500,00\u{00A0}€")
        XCTAssertEqual(runs(written), [Run(text: "982", strong: true), Run(text: ",90 de ", strong: false),
                                       Run(text: "1.500", strong: true), Run(text: ",00 €", strong: false)])
    }

    func testUnaPlantillaConSusImportes() {
        let spent = Money(minor: 98_290).written(options: .standard), limit = Money(minor: 150_000).written(options: .standard)
        let both = WrittenAmount.template("%@ de %@", spent, limit)
        XCTAssertEqual(both.text, spent.text + " de " + limit.text)
        XCTAssertEqual(runs(both).map(\.strong), [true, false, true, false])
        XCTAssertEqual(runs(both)[1].text, ",90 € de ")
        let monthly = WrittenAmount.template("%@/mes", Money(minor: 4_166).written(options: .standard))
        XCTAssertEqual(runs(monthly), [Run(text: "41", strong: true), Run(text: ",66 €/mes", strong: false)])
        XCTAssertEqual(WrittenAmount.template("de %@", limit).runs.first?.text, "de ")
        XCTAssertEqual(WrittenAmount.template("%2$@ antes que %1$@", spent, limit).text, limit.text + " antes que " + spent.text)
    }

    func testVariasMonedasVaEnNormal() {
        XCTAssertEqual(runs(Money.mixed.written()), [Run(text: Money.mixedText, strong: false)])
    }

    /// Lo guardado por forma («−0.000,00 €») da los mismos trozos que pedir los atributos a cada importe, también cuando dos
    /// importes comparten forma y cuando el signo o el símbolo cambian de sitio.
    func testLosTrozosGuardadosSonLosDeLosAtributos() {
        let locales = ["es_ES", "en_US", "de_CH", "fr_FR", "ja_JP", "nl_NL", "da_DK"].map { Locale(identifier: $0) }
        let values: [Decimal] = [0, 1, -1, 9.99, -9.99, 1234.56, -1234.56, 9876.54, 1_234_567.89, -1_234_567.89, 999.5]
        for locale in locales {
            for currency in ["EUR", "USD", "JPY", "CHF", "DKK"] {
                for digits in [nil, 0] as [Int?] {
                    for value in values {
                        var style = Decimal.FormatStyle.Currency(code: currency, locale: locale)
                        if let digits { style = style.precision(.fractionLength(digits)) }
                        let expected = WrittenAmount.attributedParts(value, style: style).groupingFourDigits(locale: locale)
                        let written = WrittenAmount.formatted(value, currency: currency, locale: locale, fractionDigits: digits)
                        XCTAssertEqual(written, expected, "\(value) \(currency) \(locale.identifier) \(String(describing: digits))")
                    }
                }
            }
        }
    }
}
