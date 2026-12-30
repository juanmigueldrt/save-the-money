import XCTest

/// Devolver un pago a «por pagar» tocando la pantalla (ORC-490). Modo demo: «Alquiler» sale pagado con un movimiento que ya
/// estaba y que la app unió sola. Datos inventados, sin servidor.
final class PorPagarUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-STMScreenshotSection", "payments"]
        app.launch()
    }

    private func captura(_ nombre: String) {
        let adjunto = XCTAttachment(screenshot: app.screenshot())
        adjunto.name = nombre
        adjunto.lifetime = .keepAlways
        add(adjunto)
    }

    func testVerConQueSePagoYDevolverloAPorPagar() {
        let alquiler = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Alquiler")).firstMatch
        XCTAssertTrue(alquiler.waitForExistence(timeout: 20), "No sale «Alquiler» en Pagos")
        alquiler.tap()
        let boton = app.buttons["No es este movimiento"]
        XCTAssertTrue(boton.waitForExistence(timeout: 5), "No se ve con qué se pagó")
        XCTAssertTrue(app.staticTexts["La app los unió sola porque se parecen en el importe y en la fecha."].exists)
        captura("Con qué se pagó")

        boton.tap()
        let pregunta = app.alerts["¿Pasar Alquiler a «Por\u{00A0}pagar»?"]
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5), "No pregunta")
        captura("La pregunta")
        pregunta.buttons["Pasar a «Por\u{00A0}pagar»"].tap()

        let aviso = app.staticTexts["Alquiler vuelve a «Por\u{00A0}pagar»"]
        XCTAssertTrue(aviso.waitForExistence(timeout: 5), "No sale el aviso")
        captura("Hecho")
        app.buttons["Deshacer"].tap()
        XCTAssertTrue(aviso.waitForNonExistence(timeout: 5))
    }
}
