import XCTest

/// «¿Salir sin guardar?» tocando la pantalla (ORC-466): cada forma de salir de un formulario en el iPhone. Modo demo, con datos
/// inventados y sin servidor.
final class SalirSinGuardarUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-STMScreenshotSection", "summary"]
        app.launch()
        XCTAssertTrue(app.buttons["Añadir"].waitForExistence(timeout: 20), "No ha salido la barra")
    }

    private func captura(_ nombre: String) {
        let adjunto = XCTAttachment(screenshot: app.screenshot())
        adjunto.name = nombre
        adjunto.lifetime = .keepAlways
        add(adjunto)
    }

    private var pregunta: XCUIElement { app.alerts["¿Salir sin guardar?"] }

    /// «Añadir» → «Gasto»: el formulario de un movimiento nuevo, en una hoja.
    private func abreUnGasto() {
        app.buttons["Añadir"].tap()
        let gasto = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Gasto")).firstMatch
        XCTAssertTrue(gasto.waitForExistence(timeout: 5))
        gasto.tap()
        XCTAssertTrue(app.navigationBars["Nuevo movimiento"].waitForExistence(timeout: 5), "No ha salido el formulario")
    }

    private func escribe(_ texto: String, en campo: String = "Concepto") {
        let field = app.textFields[campo]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.tap()
        field.typeText(texto)
    }

    /// El gesto de bajar la hoja, desde su barra hasta abajo.
    private func bajaLaHoja(desde barra: XCUIElement) {
        let desde = barra.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        desde.press(forDuration: 0.1, thenDragTo: app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.95)))
    }

    private func cancelar() { app.navigationBars["Nuevo movimiento"].buttons["Cancelar"].tap() }

    func testCancelarSinNadaEscritoCierraSinPreguntar() {
        abreUnGasto()
        cancelar()
        XCTAssertTrue(app.navigationBars["Nuevo movimiento"].waitForNonExistence(timeout: 5))
        XCTAssertFalse(pregunta.exists)
    }

    func testEscribirYBorrarNoEsUnCambio() {
        abreUnGasto()
        escribe("Cena")
        app.textFields["Concepto"].typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 4))
        cancelar()
        XCTAssertTrue(app.navigationBars["Nuevo movimiento"].waitForNonExistence(timeout: 5))
        XCTAssertFalse(pregunta.exists)
    }

    func testCancelarConAlgoEscritoPreguntaYSeguirAquiLoDejaTodo() {
        abreUnGasto()
        escribe("Cena")
        cancelar()
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5), "No ha preguntado")
        XCTAssertTrue(pregunta.staticTexts["Se pierde lo que no has guardado."].exists)
        captura("Cancelar con algo escrito")
        pregunta.buttons["Seguir aquí"].tap()
        XCTAssertTrue(pregunta.waitForNonExistence(timeout: 5))
        XCTAssertEqual(app.textFields["Concepto"].value as? String, "Cena", "Seguir aquí deja lo escrito")
        cancelar()
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5))
        pregunta.buttons["Salir"].tap()
        XCTAssertTrue(app.navigationBars["Nuevo movimiento"].waitForNonExistence(timeout: 5), "Salir cierra el formulario")
    }

    func testIrseDeLaAppYVolverNoPierdeLoEscrito() {
        abreUnGasto()
        escribe("Cena")
        XCUIDevice.shared.press(.home)
        app.activate()
        XCTAssertTrue(app.navigationBars["Nuevo movimiento"].waitForExistence(timeout: 5))
        cancelar()
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5), "Al volver a la app, Cancelar no ha preguntado")
    }

    func testBajarLaHojaConAlgoEscritoPreguntaYNoBaja() {
        abreUnGasto()
        escribe("Cena")
        let barra = app.navigationBars["Nuevo movimiento"]
        bajaLaHoja(desde: barra)
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5), "Bajar la hoja no ha preguntado")
        captura("Bajar la hoja con algo escrito")
        pregunta.buttons["Seguir aquí"].tap()
        XCTAssertTrue(barra.exists, "La hoja sigue abierta")
    }

    func testBajarLaHojaSinNadaEscritoLaCierra() {
        abreUnGasto()
        let barra = app.navigationBars["Nuevo movimiento"]
        bajaLaHoja(desde: barra)
        XCTAssertTrue(barra.waitForNonExistence(timeout: 5))
        XCTAssertFalse(pregunta.exists)
    }

    /// La X de las hojas del rediseño (aquí, «Apuntar préstamo»).
    func testLaXDeUnaHojaConAlgoEscritoPregunta() {
        app.buttons["Añadir"].tap()
        let prestamo = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Préstamo")).firstMatch
        XCTAssertTrue(prestamo.waitForExistence(timeout: 5))
        prestamo.tap()
        let persona = app.textFields["Persona"]
        XCTAssertTrue(persona.waitForExistence(timeout: 5))
        persona.tap()
        persona.typeText("Ana")
        app.buttons["Cerrar"].tap()
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5), "La X no ha preguntado")
        captura("La X de una hoja con algo escrito")
        pregunta.buttons["Salir"].tap()
        XCTAssertTrue(persona.waitForNonExistence(timeout: 5))
    }

    /// Dentro de una pestaña: volver atrás y cambiar de pestaña con algo cambiado preguntan.
    func testVolverAtrasYCambiarDePestanaConAlgoCambiadoPreguntan() {
        app.buttons["Más"].tap()
        let hogar = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Hogar")).firstMatch
        XCTAssertTrue(hogar.waitForExistence(timeout: 5))
        hogar.tap()
        let campo = app.textFields["Nombre visible"]
        XCTAssertTrue(campo.waitForExistence(timeout: 10))
        campo.tap()
        campo.typeText("Ana")

        app.navigationBars.buttons["Atrás"].tap()
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5), "Volver atrás no ha preguntado")
        captura("Volver atrás con algo escrito")
        pregunta.buttons["Seguir aquí"].tap()
        XCTAssertTrue(campo.waitForExistence(timeout: 5))
        XCTAssertTrue((campo.value as? String ?? "").hasSuffix("Ana"), "Seguir aquí deja lo escrito")
        // Sin teclado, que tapa la barra: se borra lo escrito y se cambia el día de inicio, que no se escribe.
        campo.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3))
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertFalse(pregunta.waitForExistence(timeout: 2), "Escribir y borrar no es un cambio")
        hogar.tap()
        let dia = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Día de inicio del mes")).firstMatch
        XCTAssertTrue(dia.waitForExistence(timeout: 10))
        dia.tap()
        app.buttons["Día 5"].tap()

        app.buttons["Pagos"].tap()
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5), "Cambiar de pestaña no ha preguntado")
        captura("Cambiar de pestaña con algo cambiado")
        pregunta.buttons["Salir"].tap()
        let pagos = app.buttons.matching(NSPredicate(format: "label == %@ AND selected == true", "Pagos")).firstMatch
        XCTAssertTrue(pagos.waitForExistence(timeout: 5), "Salir lleva a la pestaña tocada")
        app.buttons["Más"].tap()
        XCTAssertFalse(dia.waitForExistence(timeout: 2), "Hogar se ha cerrado")
    }

    /// Sin nada escrito, deslizar desde el borde vuelve como siempre.
    func testDeslizarParaVolverSinNadaEscritoVuelve() {
        app.buttons["Más"].tap()
        let hogar = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Hogar")).firstMatch
        XCTAssertTrue(hogar.waitForExistence(timeout: 5))
        hogar.tap()
        XCTAssertTrue(app.textFields["Nombre visible"].waitForExistence(timeout: 10))
        let ventana = app.windows.firstMatch
        ventana.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.4))
            .press(forDuration: 0.05, thenDragTo: ventana.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.4)))
        XCTAssertTrue(hogar.waitForExistence(timeout: 5), "Sin nada escrito, el gesto no vuelve")
        XCTAssertFalse(app.textFields["Nombre visible"].exists)
    }

    /// Deslizar desde el borde para volver, con algo escrito en una pantalla abierta dentro de otra (Hogar): pregunta, como la
    /// flecha, en vez de no hacer nada. «Seguir aquí» deja lo escrito y, sin cambios, el gesto vuelve como siempre.
    func testDeslizarParaVolverConAlgoEscritoPregunta() {
        app.buttons["Más"].tap()
        let hogar = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Hogar")).firstMatch
        XCTAssertTrue(hogar.waitForExistence(timeout: 5))
        hogar.tap()
        let campo = app.textFields["Nombre visible"]
        XCTAssertTrue(campo.waitForExistence(timeout: 10))
        campo.tap()
        campo.typeText("Ana")
        let ventana = app.windows.firstMatch
        // Desde el mismo borde y desde algo más adentro, donde suele empezar un dedo (ORC-556).
        let desliza = { (desde: Double) in
            ventana.coordinate(withNormalizedOffset: CGVector(dx: desde, dy: 0.4))
                .press(forDuration: 0.05, thenDragTo: ventana.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.4)))
        }
        desliza(0.01)
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5), "Deslizar para volver no ha preguntado")
        captura("Deslizar para volver con algo escrito")
        pregunta.buttons["Seguir aquí"].tap()
        XCTAssertTrue(campo.waitForExistence(timeout: 5))
        XCTAssertTrue((campo.value as? String ?? "").hasSuffix("Ana"), "Seguir aquí deja lo escrito")
        desliza(0.05)
        XCTAssertTrue(pregunta.waitForExistence(timeout: 5), "La segunda vez tampoco pregunta")
        pregunta.buttons["Salir"].tap()
        XCTAssertTrue(hogar.waitForExistence(timeout: 5), "Salir no ha vuelto atrás")
    }

    /// Desde iOS 26 también se vuelve deslizando desde el centro de la pantalla. Sin nada escrito vuelve; con algo escrito, el
    /// gesto del sistema no empieza (va sin la flecha del sistema): no vuelve y lo escrito sigue. Solo pregunta desde el borde.
    func testDeslizarDesdeElCentroConAlgoEscritoNoVuelveNiLoPierde() throws {
        app.buttons["Más"].tap()
        let hogar = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Hogar")).firstMatch
        XCTAssertTrue(hogar.waitForExistence(timeout: 5))
        let ventana = app.windows.firstMatch
        let desliza = { ventana.swipeRight(velocity: .fast) }
        hogar.tap()
        let campo = app.textFields["Nombre visible"]
        XCTAssertTrue(campo.waitForExistence(timeout: 10))
        desliza()
        // El arrastre de XCUITest no siempre arranca el gesto del sistema: sin él, lo de abajo no probaría nada.
        guard hogar.waitForExistence(timeout: 5) else { throw XCTSkip("El gesto desde el centro no ha arrancado en este simulador") }

        hogar.tap()
        XCTAssertTrue(campo.waitForExistence(timeout: 10))
        campo.tap()
        campo.typeText("Ana")
        desliza()
        sleep(1)
        captura("Deslizar desde el centro con algo escrito")
        XCTAssertTrue(campo.exists, "Ha vuelto sin preguntar")
        XCTAssertTrue((campo.value as? String ?? "").hasSuffix("Ana"), "Se ha perdido lo escrito")
    }

    /// Por el sistema, como al tocarlo en otra app. `app.open(_:)` no vale: cierra la app y la vuelve a abrir con el enlace,
    /// y así no hay ningún formulario a medias.
    private func abreElEnlace() throws {
        XCUIDevice.shared.system.open(URL(string: "savethemoney://nuevo-gasto")!)
        // El sistema pregunta si abrir la app la primera vez.
        let abrir = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Abrir"]
        if abrir.waitForExistence(timeout: 3) { abrir.tap() }
        // Con otra versión de la app instalada en el simulador, el sistema puede darle el enlace a ella.
        guard app.wait(for: .runningForeground, timeout: 5) else {
            throw XCTSkip("savethemoney:// lo ha abierto otra app instalada en el simulador")
        }
    }

    /// Un enlace savethemoney://nuevo-gasto con un formulario a medias: pregunta antes de cambiarlo por uno vacío.
    func testUnEnlaceConAlgoEscritoPreguntaYSeguirAquiLoDeja() throws {
        abreUnGasto()
        escribe("Cena")
        try abreElEnlace()
        XCTAssertTrue(pregunta.waitForExistence(timeout: 10), "El enlace no ha preguntado")
        captura("Un enlace con algo escrito")
        pregunta.buttons["Seguir aquí"].tap()
        XCTAssertTrue(pregunta.waitForNonExistence(timeout: 5))
        XCTAssertEqual(app.textFields["Concepto"].value as? String, "Cena", "Seguir aquí deja lo escrito")

        try abreElEnlace()
        XCTAssertTrue(pregunta.waitForExistence(timeout: 10), "La segunda vez no ha preguntado")
        pregunta.buttons["Salir"].tap()
        let concepto = app.textFields["Concepto"]
        XCTAssertTrue(concepto.waitForExistence(timeout: 10), "No ha abierto el formulario vacío")
        XCTAssertNotEqual(concepto.value as? String, "Cena", "Salir abre uno vacío")
    }
}
