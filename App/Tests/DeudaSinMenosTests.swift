import XCTest
import STMCore
@testable import SaveTheMoney

/// El aviso de una deuda escrita sin el menos en «Saldo inicial» y «Actualizar saldo» (ORC-502). La regla y sus casos son de
/// STMCore (`DebtWithoutMinusTests`, con `testdata/vectors/debt_without_minus.json`); aquí, los textos y los dos campos.
@MainActor
final class DeudaSinMenosTests: XCTestCase {
    func testLosTextosDeCadaCampo() throws {
        let inicial = try XCTUnwrap(DebtWarning(field: .opening, kind: .creditCard, text: "300"))
        XCTAssertEqual(inicial.title, "Así empiezas con 300,00\u{00A0}€ a tu favor")
        XCTAssertEqual(inicial.detail, "Si es lo que debías, ponle un menos delante.")
        XCTAssertEqual(inicial.withMinus, "−300,00")
        let real = try XCTUnwrap(DebtWarning(field: .actual, kind: .loan, text: "1.900"))
        XCTAssertEqual(real.title, "Así queda con 1.900,00\u{00A0}€ a tu favor")
        XCTAssertEqual(real.detail, "Si es lo que debes, ponle un menos delante.")
        XCTAssertEqual(real.withMinus, "−1.900,00")
    }

    func testPonerleElMenosQuitaElAviso() throws {
        let aviso = try XCTUnwrap(DebtWarning(field: .actual, kind: .creditCard, text: "100+200"))
        XCTAssertEqual(aviso.title, "Así queda con 300,00\u{00A0}€ a tu favor")
        XCTAssertNil(DebtWarning(field: .actual, kind: .creditCard, text: aviso.withMinus))
        XCTAssertEqual(Money(entered: aviso.withMinus)?.minor, -30_000, "Lo que deja el botón se puede guardar")
    }

    func testAlCambiarElTipoSaleYSeQuita() {
        XCTAssertNil(DebtWarning(field: .opening, kind: .checking, text: "300"))
        XCTAssertNotNil(DebtWarning(field: .opening, kind: .creditCard, text: "300"))
        XCTAssertNil(DebtWarning(field: .opening, kind: .savings, text: "300"))
    }

    func testDiceElImporteAunqueEstenOcultos() throws {
        let antes = Money.display
        defer { Money.display = antes }
        Money.display = MoneyDisplayOptions(hidesAmounts: true)
        XCTAssertEqual(try XCTUnwrap(DebtWarning(field: .opening, kind: .creditCard, text: "300")).title,
                       "Así empiezas con 300,00\u{00A0}€ a tu favor")
    }

    func testElMenosDetrasNoEsUnaCuentaSinAcabar() {
        XCTAssertFalse(AmountField.showsResult("300−"))
        XCTAssertTrue(AmountField.showsResult("100+200"))
        XCTAssertTrue(AmountField.showsResult("100+"))
    }

    /// Los dos campos usan el mismo aviso, y «Saldo inicial» tiene las teclas con el menos en el iPhone.
    func testLosDosCamposLlevanElAviso() throws {
        let sources = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("Sources")
        let form = try String(contentsOf: sources.appendingPathComponent("AccountFormView.swift"), encoding: .utf8)
        let adjust = try String(contentsOf: sources.appendingPathComponent("AccountDetailView.swift"), encoding: .utf8)
        XCTAssertTrue(form.contains("AmountField(String(localized: \"Saldo inicial"), "«Saldo inicial» sin las teclas del menos")
        XCTAssertTrue(form.contains("DebtWarningView(field: .opening"))
        XCTAssertTrue(form.contains("Lo que debías antes del primer movimiento, en negativo."))
        XCTAssertTrue(adjust.contains("DebtWarningView(field: .actual"))
    }

    /// El botón va en la barra del teclado solo si el campo y el aviso entero no caben sobre el teclado.
    func testElBotonVaEnLaBarraDelTecladoSoloSiElAvisoNoCabe() {
        var fit = DebtWarningFit(field: CGRect(x: 0, y: 300, width: 300, height: 60),
                                 warning: CGRect(x: 0, y: 380, width: 300, height: 200), top: 100, keyboardTop: 600)
        XCTAssertTrue(fit.fits, "De 300 a 580 cabe entre 100 y 600")
        fit.warning.size.height = 260
        XCTAssertTrue(fit.fits, "Termina en 640, pero el formulario sube: caben 500 y ocupan 340")
        fit.warning.size.height = 500
        XCTAssertFalse(fit.fits, "Ocupan 580 y solo hay 500")
        fit.keyboardTop = nil
        XCTAssertTrue(fit.fits, "Sin teclado no tapa nada")
        fit.keyboardTop = 600
        fit.warning = .zero
        XCTAssertTrue(fit.fits, "Sin aviso no hay botón que mover")
    }
}
