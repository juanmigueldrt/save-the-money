import XCTest

/// Lo que solo se ve tocando la pantalla (ORC-455). Arranca en el modo demo: un hogar de prueba con datos inventados, sin servidor.
final class BarraUITests: XCTestCase {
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

    /// `handleQuickAction` cierra «Añadir» y abre el formulario en el mismo paso: SwiftUI no debe descartar la segunda hoja.
    func testNuevoGastoConAnadirAbiertoAbreElFormulario() throws {
        app.buttons["Añadir"].tap()
        XCTAssertTrue(app.staticTexts["Lo más usado"].waitForExistence(timeout: 5), "No se ha abierto «Añadir»")
        captura("Añadir abierto")

        app.open(try XCTUnwrap(URL(string: "savethemoney://nuevo-gasto")))

        XCTAssertTrue(app.navigationBars["Nuevo movimiento"].waitForExistence(timeout: 10), "No ha salido el formulario de gasto")
        XCTAssertFalse(app.staticTexts["Lo más usado"].exists, "«Añadir» sigue abierto")
        captura("Nuevo gasto")
    }

    /// En lo que se abre desde una pestaña, con el teclado fuera, la barra queda detrás: no se reservan sus 64 puntos encima del teclado.
    func testElTecladoNoDejaElHuecoDeLaBarra() throws {
        app.buttons["Más"].tap()
        let hogar = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Hogar")).firstMatch
        XCTAssertTrue(hogar.waitForExistence(timeout: 5))
        hogar.tap()
        let campo = app.textFields["Nombre visible"], ultimo = app.buttons["Cerrar sesión"]
        XCTAssertTrue(campo.waitForExistence(timeout: 10))

        // Sin teclado, al final de la pantalla, lo último queda justo encima de la barra.
        for _ in 0..<6 { app.swipeUp() }
        let sinTeclado = app.buttons["Añadir"].frame.minY - ultimo.frame.maxY
        for _ in 0..<6 { app.swipeDown() }

        campo.tap()
        let teclado = app.keyboards.firstMatch
        XCTAssertTrue(teclado.waitForExistence(timeout: 5), "No ha salido el teclado de la pantalla: quita el teclado físico del simulador")
        for _ in 0..<6 { app.swipeUp() }
        captura("Hogar con el teclado")
        // El marco del teclado empieza en las teclas, sin la franja de sugerencias (unos 43 puntos): por eso se compara con
        // el hueco sin teclado y no con cero. Si se reservara la barra, sobrarían 64 más.
        let conTeclado = teclado.frame.minY - ultimo.frame.maxY
        print("Hueco sobre la barra: \(sinTeclado); sobre las teclas: \(conTeclado)")
        XCTAssertLessThan(conTeclado - sinTeclado, alturaDeLaBarra, "Queda el hueco de la barra entre «Cerrar sesión» y el teclado")
    }
}

/// `TabBar.height` en la app.
private let alturaDeLaBarra: CGFloat = 64
