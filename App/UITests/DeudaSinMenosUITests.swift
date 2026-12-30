import XCTest

/// El aviso de una deuda escrita sin el menos (ORC-502), tocando la pantalla. Modo demo: datos inventados, sin servidor.
final class DeudaSinMenosUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-STMScreenshotSection", "creditCards"]
        // Para mirarlo con la letra más grande: TEST_RUNNER_STM_LETRA=UICTContentSizeCategoryAccessibilityXXXL.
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

    private var aviso: XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Así empiezas con 300,00")).firstMatch
    }

    func testEnUnaTarjetaNuevaSeEscribeElMenosYAvisaSinEl() {
        let nueva = app.buttons["Nueva tarjeta"]
        XCTAssertTrue(nueva.waitForExistence(timeout: 20))
        nueva.tap()
        let saldo = app.textFields["Saldo inicial, p. ej. 1.250,00"]
        XCTAssertTrue(saldo.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Lo que debías antes del primer movimiento, en negativo."].exists, "Falta la ayuda de las deudas")

        saldo.tap()
        // La tecla del menos, sobre el teclado: así se escribe una deuda en el iPhone.
        XCTAssertTrue(app.buttons["Menos"].waitForExistence(timeout: 5), "No está la tecla del menos")
        saldo.typeText("300")
        XCTAssertTrue(aviso.waitForExistence(timeout: 5), "No ha salido el aviso")
        XCTAssertFalse(app.staticTexts["Lo que debías antes del primer movimiento, en negativo."].exists, "El aviso va en el sitio de la ayuda")
        captura("Saldo inicial sin el menos")

        // Con el teclado abierto se ven el campo y el botón. Si el aviso entero no cabe encima (con la letra muy grande),
        // el botón va en la barra del teclado y VoiceOver solo encuentra ese.
        let botones = app.buttons.matching(NSPredicate(format: "label == %@", "Ponerle el menos"))
        let boton = botones.firstMatch
        XCTAssertTrue(boton.waitForExistence(timeout: 5))
        XCTAssertEqual(botones.count, 1, "VoiceOver lee dos botones iguales")
        XCTAssertTrue(boton.isHittable, "El teclado tapa el botón")
        XCTAssertTrue(saldo.isHittable, "No se ve el campo")
        XCTAssertTrue(app.keyboards.firstMatch.exists, "El teclado se ha cerrado")
        captura("El botón a la vista")

        boton.tap()
        XCTAssertEqual(saldo.value as? String, "−300,00")
        XCTAssertTrue(aviso.waitForNonExistence(timeout: 5), "El aviso sigue después de ponerle el menos")
        captura("Con el menos")
        // El foco vuelve al campo, con el cursor detrás de la última cifra: lo que se escribe va al final.
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 5), "El foco no ha vuelto al campo")
        XCTAssertTrue(app.buttons["Menos"].waitForExistence(timeout: 5), "No han vuelto + − × ÷")
        app.typeText("5")
        XCTAssertEqual(saldo.value as? String, "−300,005", "No escribe detrás de la última cifra")
    }
}
