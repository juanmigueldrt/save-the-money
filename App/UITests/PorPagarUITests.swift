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

    /// «Alquiler» en Pagos, ya pagado. La fila sale antes de que la app lo una sola con su movimiento: tocarla entonces abre el
    /// pago por pagar, sin «Pagado con».
    private func alquilerPagado() -> XCUIElement {
        let alquiler = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Alquiler")).firstMatch
        XCTAssertTrue(alquiler.waitForExistence(timeout: 20), "No sale «Alquiler» en Pagos")
        let pagado = expectation(for: NSPredicate(format: "label CONTAINS %@", "Pagado"), evaluatedWith: alquiler)
        XCTAssertEqual(XCTWaiter().wait(for: [pagado], timeout: 20), .completed, "«Alquiler» no sale pagado: \(alquiler.label)")
        return alquiler
    }

    func testVerConQueSePagoYDevolverloAPorPagar() {
        let alquiler = alquilerPagado()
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
        let alquiler = alquilerPagado()
        alquiler.tap()
        let movimiento = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Pagado con")).firstMatch
        XCTAssertTrue(movimiento.waitForExistence(timeout: 5), "No se ve con qué se pagó")
        movimiento.tap()
        let esElPago = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Es el pago de Alquiler")).firstMatch
        XCTAssertTrue(esElPago.waitForExistence(timeout: 5), "El movimiento no dice de qué pago es")
        captura("Es el pago de")
    }

    /// «No está pagado» abierto desde la ficha de su movimiento, que lo apuntó la app: el movimiento se borra, y su ficha se cierra
    /// con la hoja del pago. No se queda abierta la de un movimiento que ya no existe.
    func testNoEstaPagadoDesdeSuMovimientoCierraLaFicha() {
        let marcar = app.buttons["Marcar Comunidad como pagado"]
        XCTAssertTrue(marcar.waitForExistence(timeout: 20), "No sale «Comunidad» por pagar")
        marcar.tap()
        XCTAssertTrue(app.buttons["Desmarcar Comunidad"].waitForExistence(timeout: 5), "No se ha marcado")
        let comunidad = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Comunidad")).firstMatch
        comunidad.tap()
        let movimiento = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Pagado con")).firstMatch
        XCTAssertTrue(movimiento.waitForExistence(timeout: 5), "No se ve con qué se pagó")
        movimiento.tap()
        let esElPago = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Es el pago de Comunidad")).firstMatch
        XCTAssertTrue(esElPago.waitForExistence(timeout: 5), "El movimiento no dice de qué pago es")
        esElPago.tap()

        // También está el de la primera hoja, debajo: vale el que se puede tocar.
        let botones = app.buttons.matching(NSPredicate(format: "label == %@", "No está pagado"))
        XCTAssertTrue(botones.firstMatch.waitForExistence(timeout: 5), "No está el botón")
        let boton = botones.allElementsBoundByIndex.last { $0.isHittable } ?? botones.element(boundBy: botones.count - 1)
        boton.tap()
        let pregunta = app.alerts["¿Pasar Comunidad a «Por\u{00A0}pagar»?"]
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5), "No pregunta")
        pregunta.buttons["Pasar y borrar el movimiento"].tap()

        XCTAssertTrue(app.staticTexts["Comunidad vuelve a «Por\u{00A0}pagar»"].waitForExistence(timeout: 5), "No sale el aviso")
        XCTAssertTrue(app.navigationBars["Editar movimiento"].waitForNonExistence(timeout: 5),
                      "Sigue abierta la ficha de un movimiento que ya no existe")
        captura("Cerrada la ficha del movimiento")
    }
}
