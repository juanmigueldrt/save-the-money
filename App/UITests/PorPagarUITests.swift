import XCTest

/// Devolver un pago a «por pagar» tocando la pantalla (ORC-490). Modo demo: «Alquiler» sale pagado con un movimiento que ya
/// estaba y que la app unió sola. Datos inventados, sin servidor.
final class PorPagarUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-STMScreenshotSection", "payments"]
        // Para mirar las pantallas con la letra más grande: TEST_RUNNER_STM_LETRA=UICTContentSizeCategoryAccessibilityXXXL.
        if let letra = ProcessInfo.processInfo.environment["STM_LETRA"] {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", letra]
        }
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
        XCTAssertTrue(app.staticTexts["La app los unió sola porque se parecen en el importe y en la fecha."].waitForExistence(timeout: 5),
                      "No se ve con qué se pagó")
        captura("Con qué se pagó")
        // Con la letra más grande queda más abajo.
        let boton = app.buttons["No es este movimiento"]
        for _ in 0..<4 where !boton.isHittable { app.collectionViews.firstMatch.swipeUp() }
        XCTAssertTrue(boton.waitForExistence(timeout: 5), "No está el botón")

        boton.tap()
        let pregunta = app.alerts["¿Pasar Alquiler a «Por\u{00A0}pagar»?"]
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5), "No pregunta")
        captura("La pregunta")
        pregunta.buttons["Pasar a «Por\u{00A0}pagar»"].tap()

        let aviso = app.staticTexts["Alquiler vuelve a «Por\u{00A0}pagar»"]
        XCTAssertTrue(aviso.waitForExistence(timeout: 5), "No sale el aviso")
        // Mientras se ve el aviso, su fila no salta de «Pagado».
        XCTAssertTrue(alquiler.label.contains("Pagado"), "La fila ha saltado: \(alquiler.label)")
        captura("Hecho")
        app.buttons["Deshacer"].tap()
        XCTAssertTrue(aviso.waitForNonExistence(timeout: 5))
    }

    func testElMovimientoDiceDeQuePagoEs() {
        let alquiler = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Alquiler")).firstMatch
        XCTAssertTrue(alquiler.waitForExistence(timeout: 20), "No sale «Alquiler» en Pagos")
        alquiler.tap()
        let movimiento = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Pagado con")).firstMatch
        XCTAssertTrue(movimiento.waitForExistence(timeout: 5), "No se ve con qué se pagó")
        movimiento.tap()
        let esElPago = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Es el pago de Alquiler")).firstMatch
        XCTAssertTrue(esElPago.waitForExistence(timeout: 5), "El movimiento no dice de qué pago es")
        captura("Es el pago de")
    }
}
