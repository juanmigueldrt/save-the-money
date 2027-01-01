import XCTest

/// La IA al importar, tocando la pantalla (ORC-550): lo que se toca llega a la regla. Modo demo con un servidor simulado
/// (`AIRehearsal`) que apunta qué filas recibe cada llamada. El archivo tiene 160 filas: dos tandas, de 150 y 10. Datos inventados.
final class IAUITests: XCTestCase {
    private var app: XCUIApplication!
    private var apuntes: URL!

    private let primera = "1-150", segunda = "151-160"

    override func setUp() {
        continueAfterFailure = false
        apuntes = FileManager.default.temporaryDirectory.appendingPathComponent("ia-\(UUID().uuidString).txt")
    }

    override func tearDown() {
        app?.terminate()
        try? FileManager.default.removeItem(at: apuntes)
    }

    private func abre(_ guion: String, conClave: Bool = false, propia: Bool = false, dueno: Bool = false, en pantalla: String = "importar") {
        app = XCUIApplication()
        app.launchArguments = ["-STMScreenshotSection", "summary"]
        app.launchEnvironment = ["STM_IA_GUION": guion, "STM_IA_APUNTES": apuntes.path]
        if conClave || propia { app.launchEnvironment["STM_IA_CLAVE"] = propia ? "propia" : "1" }
        if dueno { app.launchEnvironment["STM_IA_DUENO"] = "1" }
        app.launch()
        toca("Ensayo: \(pantalla)", espera: 20)
    }

    /// Cada llamada que ha recibido el servidor: por dónde, y de qué fila a qué fila si van seguidas.
    private var llamadas: [String] {
        ((try? String(contentsOf: apuntes, encoding: .utf8)) ?? "").split(separator: "\n").map { linea in
            let partes = linea.split(separator: " "), filas = partes.dropFirst().first?.split(separator: ",").compactMap { Int($0) } ?? []
            guard let una = filas.first, let otra = filas.last else { return String(partes[0]) }
            return "\(partes[0]) " + (filas == Array(una...otra) ? "\(una)-\(otra)" : filas.map(String.init).joined(separator: ","))
        }
    }

    private func toca(_ boton: String, espera: TimeInterval = 5, linea: UInt = #line) {
        let uno = app.buttons[boton].firstMatch
        XCTAssertTrue(uno.waitForExistence(timeout: espera), "No sale «\(boton)»", line: linea)
        uno.tap()
    }

    private func sale(_ texto: String, linea: UInt = #line) {
        let uno = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", texto)).firstMatch
        XCTAssertTrue(uno.waitForExistence(timeout: 5), "No sale «\(texto)»", line: linea)
    }

    private func esperaLlamadas(_ esperadas: [String], linea: UInt = #line) {
        let hasta = Date.now.addingTimeInterval(5)
        while llamadas.count < esperadas.count, Date.now < hasta { usleep(50_000) }
        XCTAssertEqual(llamadas, esperadas, line: linea)
    }

    /// Un ejemplo, «Enviar» y el permiso, que se pide la primera vez.
    private func pide(conPermiso: Bool = true) {
        let ejemplo = app.buttons["Marca mis suscripciones"]
        for _ in 0..<6 where !(ejemplo.exists && ejemplo.isHittable) { app.swipeUp(velocity: .slow) }
        ejemplo.tap()
        toca("Enviar")
        if conPermiso { acepta() }
    }

    private func acepta(linea: UInt = #line) {
        XCTAssertTrue(app.staticTexts["Antes de enviar nada"].waitForExistence(timeout: 5), "No pide permiso", line: linea)
        // El de la hoja, no la flecha de la caja.
        app.buttons.matching(identifier: "Enviar").allElementsBoundByIndex.last { $0.isHittable }?.tap()
    }

    private let faltan = "No se han podido mirar 10 filas"

    // MARK: E y G: «Reintentar» manda lo que falta y suma

    func testReintentarMandaLoQueFaltaYNoPierdeLoMirado() {
        abre("bien:1,2|http:502|http:502|espera|bien:151,152|bien:1,2,3,4|bien:151,152")
        pide()
        sale(faltan)
        sale("1 pago en 2 filas")

        // Una marcada a mano entre medias.
        let fila = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] %@", "Tiendad,")).firstMatch
        app.swipeUp(velocity: .slow)
        fila.tap()
        toca("Suscripción")
        let marcada = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] %@ AND label CONTAINS %@", "Tiendad,", "Suscripción")).firstMatch
        XCTAssertTrue(marcada.waitForExistence(timeout: 5))
        app.swipeDown(velocity: .slow)

        // Vuelve a fallar: todo sigue ahí.
        toca("Reintentar")
        esperaLlamadas(["compartida \(primera)", "compartida \(segunda)", "compartida \(segunda)"])
        sale(faltan)
        sale("1 pago en 2 filas")

        // Se corta: también.
        toca("Reintentar")
        toca("Cancelar")
        sale(faltan)
        sale("1 pago en 2 filas")

        esperaLlamadas(["compartida \(primera)"] + Array(repeating: "compartida \(segunda)", count: 3) + ["cortada"])
        toca("Reintentar")
        sale("2 pagos en 4 filas")
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "No se han podido mirar")).firstMatch.exists)
        let hastaAqui = ["compartida \(primera)"] + Array(repeating: "compartida \(segunda)", count: 3) + ["cortada", "compartida \(segunda)"]
        esperaLlamadas(hastaAqui)

        // «Pedir otra cosa» manda todo, y lo marcado a mano no entra aunque la IA lo diga.
        toca("Pedir otra cosa")
        toca("Enviar")
        esperaLlamadas(hastaAqui + ["compartida \(primera)", "compartida \(segunda)"])
        sale("3 pagos en 5 filas")
        for _ in 0..<4 where !marcada.exists { app.swipeUp(velocity: .slow) }
        XCTAssertTrue(marcada.exists, "la marca de la persona se queda")
    }

    func testSiLaIANoRespondeReintentarVuelveAPedirlo() {
        abre("http:503|bien:1,2")
        pide()
        sale("La IA no responde")
        toca("Reintentar")
        sale("1 pago en 2 filas")
        esperaLlamadas(["compartida \(primera)", "compartida \(primera)", "compartida \(segunda)"])
    }

    // MARK: Lo que corta una petición en marcha

    func testCancelarAMitadConservaLoMiradoConLaCompartida() { cancelaAMitad(propia: false) }
    func testCancelarAMitadConservaLoMiradoConLaPropia() { cancelaAMitad(propia: true) }

    private func cancelaAMitad(propia: Bool) {
        abre("espera|bien:1,2|espera|bien:151,152", propia: propia)
        let clave = propia ? "propia" : "compartida"
        pide()
        esperaLlamadas(["\(clave) \(primera)"])
        // Sin nada mirado: vuelve a lo escrito.
        toca("Cancelar")
        esperaLlamadas(["\(clave) \(primera)", "cortada"])
        sale("Se envían la fecha, el concepto y el importe de las 160 filas.")
        toca("Enviar")
        let hasta = ["\(clave) \(primera)", "cortada", "\(clave) \(primera)", "\(clave) \(segunda)"]
        esperaLlamadas(hasta)
        toca("Cancelar")
        sale(faltan)
        sale("1 pago en 2 filas")
        esperaLlamadas(hasta + ["cortada"])
        toca("Reintentar")
        sale("2 pagos en 4 filas")
        esperaLlamadas(hasta + ["cortada", "\(clave) \(segunda)"])
    }

    func testParadaSinNingunPagoNoVuelveAPagarLoMirado() {
        abre("bien:|espera|bien:151,152")
        pide()
        let hasta = ["compartida \(primera)", "compartida \(segunda)"]
        esperaLlamadas(hasta)
        toca("Cancelar")
        esperaLlamadas(hasta + ["cortada"])
        sale("Se envían la fecha, el concepto y el importe de las 160 filas.")
        toca("Enviar")
        sale("1 pago en 2 filas")
        esperaLlamadas(hasta + ["cortada", "compartida \(segunda)"])
    }

    func testDeshacerTodoMientrasPiensaCortaLaPeticion() {
        abre("bien:1,2|http:502|espera|bien:1,2|bien:151,152")
        pide()
        sale(faltan)
        toca("Reintentar")
        let cortada = ["compartida \(primera)", "compartida \(segunda)", "compartida \(segunda)", "cortada"]
        esperaLlamadas(Array(cortada.dropLast()))
        toca("Deshacer todo")
        esperaLlamadas(cortada)
        sale("Propuesta deshecha")
        XCTAssertFalse(app.buttons["Cancelar"].exists)
        toca("Enviar")
        sale("2 pagos en 4 filas")
        esperaLlamadas(cortada + ["compartida \(primera)", "compartida \(segunda)"])
    }

    func testVolverAtrasMientrasPiensaCortaLaPeticion() {
        abre("espera")
        pide()
        esperaLlamadas(["compartida \(primera)"])
        app.navigationBars.buttons.element(boundBy: 0).tap()
        toca("Salir")
        esperaLlamadas(["compartida \(primera)", "cortada"])
    }

    func testImportarMientrasPiensaCortaLaPeticion() {
        abre("espera")
        pide()
        esperaLlamadas(["compartida \(primera)"])
        let importar = app.buttons["Importar 160 movimientos"]
        for _ in 0..<60 where !(importar.exists && importar.isHittable) { app.swipeUp(velocity: .fast) }
        importar.tap()
        esperaLlamadas(["compartida \(primera)", "cortada"])
    }

    func testReintentarConElCampoVacioRepiteLoQueSePidio() {
        abre("bien:1,2|http:502|bien:151,152")
        pide()
        sale(faltan)
        toca("Pedir otra cosa")
        let campo = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@ AND value == %@", "Di qué filas buscas y qué son",
                                                                         "Marca mis suscripciones")).firstMatch
        XCTAssertTrue(campo.waitForExistence(timeout: 5))
        // Al final del texto, para que se borre entero.
        campo.coordinate(withNormalizedOffset: CGVector(dx: 0.98, dy: 0.5)).tap()
        campo.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 30))
        XCTAssertFalse(app.buttons["Enviar"].firstMatch.isEnabled)
        toca("Reintentar")
        sale("2 pagos en 4 filas")
        esperaLlamadas(["compartida \(primera)", "compartida \(segunda)", "compartida \(segunda)"])
    }

    /// Sin clave guardada: se pone desde el aviso y se sigue por lo que falta.
    func testPonerLaClaveDesdeElAvisoMandaSoloLoQueFalta() {
        abre("bien:|error:limite_persona|bien:151,152")
        pide()
        sale("Has llegado a tu límite de este mes")
        toca("Usar mi propia clave")
        let campo = app.secureTextFields.firstMatch
        XCTAssertTrue(campo.waitForExistence(timeout: 5))
        campo.tap()
        campo.typeText("clave-inventada")
        toca("Comprobar y guardar")
        toca("Usar mi clave")
        acepta()
        sale("1 pago en 2 filas")
        esperaLlamadas(["compartida \(primera)", "compartida \(segunda)", "propia \(segunda)"])
    }

    // MARK: E y D: «Usar mi clave» sigue por donde se quedó, y solo en esta importación

    func testUsarMiClaveTrasElLimiteMandaLoQueFalta() { usaMiClave(tras: "limite_persona") }
    func testUsarMiClaveConLaIAApagadaMandaLoQueFalta() { usaMiClave(tras: "ia_desactivada") }
    func testUsarMiClaveSinAccesoMandaLoQueFalta() { usaMiClave(tras: "sin_autorizar") }

    private func usaMiClave(tras codigo: String) {
        abre("bien:1,2|error:\(codigo)|bien:151,152", conClave: true)
        pide()
        sale(faltan)
        XCTAssertFalse(app.buttons["Reintentar"].exists)
        toca("Usar mi clave")
        // Su permiso es otro: sin él no sale nada.
        esperaLlamadas(["compartida \(primera)", "compartida \(segunda)"])
        acepta()
        sale("2 pagos en 4 filas")
        esperaLlamadas(["compartida \(primera)", "compartida \(segunda)", "propia \(segunda)"])

        // En Ajustes sigue la compartida, y otra importación va por ella.
        app.navigationBars.buttons.element(boundBy: 0).tap()
        if app.alerts.buttons["Salir"].waitForExistence(timeout: 1) { app.alerts.buttons["Salir"].tap() }
        toca("Ensayo: ajustes")
        let compartida = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "La compartida.")).firstMatch
        XCTAssertTrue(compartida.waitForExistence(timeout: 5))
        XCTAssertEqual(compartida.value as? String, "Seleccionada, 1 de 2")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        toca("Ensayo: importar")
        pide(conPermiso: false)
        esperaLlamadas(["compartida \(primera)", "compartida \(segunda)", "propia \(segunda)", "compartida \(primera)", "compartida \(segunda)"])
    }

    // MARK: La hoja de un pago

    /// Del 5 al 9, un pago por fila.
    private let pagos = ["Tiendaf", "Tiendag", "Tiendah", "Tiendai", "Tiendaj"]

    /// La fila de un pago de la propuesta, con su marca.
    private func pago(_ nombre: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label CONTAINS[c] %@ AND (label CONTAINS 'Lo has cambiado' OR label CONTAINS 'Lo ha propuesto')", nombre)).firstMatch
    }

    private func arriba() { for _ in 0..<4 { app.swipeDown(velocity: .fast) } }

    /// Si no se puede tocar ya, desde arriba hasta que se pueda.
    private func baja(_ uno: XCUIElement, linea: UInt = #line) {
        if uno.exists, uno.isHittable { return }
        arriba()
        for _ in 0..<12 where !(uno.exists && uno.isHittable) { app.swipeUp(velocity: .slow) }
        XCTAssertTrue(uno.exists && uno.isHittable, "No se puede tocar \(uno)", line: linea)
    }

    /// La lista solo tiene lo que se ve: hay que llegar hasta el texto.
    private func busca(_ texto: String, linea: UInt = #line) {
        baja(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", texto)).firstMatch, linea: linea)
    }

    private func abreHoja(_ nombre: String, linea: UInt = #line) {
        let flecha = app.buttons.matching(NSPredicate(format: "label ==[c] %@", "Opciones de \(nombre)")).firstMatch
        baja(flecha, linea: linea)
        flecha.tap()
        XCTAssertTrue(app.buttons["Listo"].waitForExistence(timeout: 5), "No se abre la hoja de \(nombre)", line: linea)
    }

    /// Cierra la hoja con `boton` y se puede volver a tocar lo de debajo.
    private func cierraHoja(_ boton: String, linea: UInt = #line) {
        toca(boton, linea: linea)
        XCTAssertTrue(app.buttons["Listo"].waitForNonExistence(timeout: 5), "«\(boton)» no cierra la hoja", line: linea)
        nadaTapa(tras: boton, linea: linea)
    }

    private func nadaTapa(tras boton: String, linea: UInt = #line) {
        let titulo = app.navigationBars["Importar CSV"].buttons.element(boundBy: 0), hasta = Date.now.addingTimeInterval(5)
        while !titulo.isHittable, Date.now < hasta { usleep(100_000) }
        XCTAssertTrue(titulo.isHittable, "Algo tapa la pantalla tras «\(boton)»", line: linea)
    }

    private func quitaYDeshaz(_ nombre: String, quedan: String, estaban: String) {
        abreHoja(nombre)
        cierraHoja("Quitar")
        busca(quedan)
        baja(app.buttons["Deshacer"].firstMatch)
        toca("Deshacer")
        busca(estaban)
        baja(pago(nombre))
    }

    func testQuitarElPrimerPagoYDeshacer() { quitaDeVarios(pagos[0]) }
    func testQuitarElPagoDeEnMedioYDeshacer() { quitaDeVarios(pagos[2]) }
    func testQuitarElUltimoPagoYDeshacer() { quitaDeVarios(pagos[4]) }

    private func quitaDeVarios(_ nombre: String) {
        abre("bien:5,6,7,8,9")
        pide()
        sale("5 pagos en 5 filas")
        quitaYDeshaz(nombre, quedan: "4 pagos en 4 filas", estaban: "5 pagos en 5 filas")
    }

    func testQuitarElUnicoPagoYDeshacer() {
        abre("bien:5")
        pide()
        sale("1 pago en 1 fila")
        quitaYDeshaz(pagos[0], quedan: "ya no es un pago", estaban: "1 pago en 1 fila")
    }

    func testCambiarQueEsDejaLaHojaAbiertaYListoLaCierra() { cambiaQueEs(cierra: "Listo") }
    func testCambiarQueEsDejaLaHojaAbiertaYLaXLaCierra() { cambiaQueEs(cierra: "Cerrar") }

    /// Cada cambio pasa el pago a otra sección de la lista.
    private func cambiaQueEs(cierra boton: String) {
        abre("bien:5,6,7,8,9")
        pide()
        sale("5 pagos en 5 filas")
        abreHoja(pagos[1])
        for tipo in ["Pago recurrente", "Impuesto", "Suscripción", "Pago recurrente"] {
            toca(tipo)
            sleep(2)
            XCTAssertTrue(app.buttons["Listo"].exists && app.buttons["Listo"].isHittable, "La hoja se cierra sola con «\(tipo)»")
            XCTAssertTrue(app.buttons[tipo].firstMatch.isSelected, tipo)
        }
        cierraHoja(boton)
        baja(pago(pagos[1]))
        XCTAssertTrue(pago(pagos[1]).label.contains("Lo has cambiado tú"))
        // Y se puede volver a abrir.
        abreHoja(pagos[1])
        XCTAssertTrue(app.buttons["Pago recurrente"].firstMatch.isSelected)
        cierraHoja(boton)
    }

    /// La X de la hoja del permiso tampoco pregunta «¿Salir sin guardar?»: no se sale de la importación.
    func testLaXDelPermisoSoloCierraEsaHoja() {
        abre("bien:5")
        pide(conPermiso: false)
        let hoja = app.staticTexts["Antes de enviar nada"]
        XCTAssertTrue(hoja.waitForExistence(timeout: 5))
        toca("Cerrar")
        XCTAssertTrue(hoja.waitForNonExistence(timeout: 5))
        nadaTapa(tras: "Cerrar")
        esperaLlamadas([])
    }

    /// Un cambio de cada tipo, quitar uno y «Reintentar»: todo sigue como lo dejó la persona.
    func testLosCambiosAManoYLoQuitadoSobrevivenAReintentar() {
        abre("bien:5,6,7,8,9|http:502|bien:151,152")
        pide()
        sale(faltan)
        baja(pago(pagos[0]))
        pago(pagos[0]).tap()
        abreHoja(pagos[1])
        toca("Pago recurrente")
        cierraHoja("Listo")
        abreHoja(pagos[2])
        elige("Se repite", "Cada año")
        cierraHoja("Listo")
        abreHoja(pagos[3])
        let categoria = elige("Categoría", nil)
        cierraHoja("Listo")
        abreHoja(pagos[4])
        cierraHoja("Quitar")
        let antes = comoEstan()
        XCTAssertEqual(antes.count, 4)
        XCTAssertEqual(antes[pagos[0]]?.hasSuffix("sin marcar"), true)

        baja(app.buttons["Reintentar"].firstMatch)
        toca("Reintentar")
        busca("4 pagos en 5 filas")
        XCTAssertEqual(comoEstan(), antes)
        let quitado = app.buttons.matching(NSPredicate(format: "label ==[c] %@", "Opciones de \(pagos[4])")).firstMatch
        XCTAssertFalse(quitado.exists, "lo quitado no vuelve")
        abreHoja(pagos[1])
        XCTAssertTrue(app.buttons["Pago recurrente"].firstMatch.isSelected)
        cierraHoja("Cerrar")
        abreHoja(pagos[2])
        XCTAssertTrue(menu("Se repite").label.contains("Cada año") || (menu("Se repite").value as? String)?.contains("Cada año") == true)
        cierraHoja("Cerrar")
        abreHoja(pagos[3])
        XCTAssertTrue(menu("Categoría").label.contains(categoria) || (menu("Categoría").value as? String)?.contains(categoria) == true, categoria)
        cierraHoja("Cerrar")
    }

    private func menu(_ nombre: String) -> XCUIElement { app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", nombre)).firstMatch }

    /// Elige `opcion` en un menú de la hoja, o la última si no se dice.
    @discardableResult
    private func elige(_ nombre: String, _ opcion: String?) -> String {
        XCTAssertTrue(menu(nombre).waitForExistence(timeout: 5), nombre)
        menu(nombre).tap()
        sleep(1)
        let una = opcion.map { app.buttons[$0].firstMatch } ?? app.collectionViews.buttons.allElementsBoundByIndex.last { $0.isHittable }
        guard let una, una.waitForExistence(timeout: 5) else { XCTFail("No sale \(opcion ?? "ninguna opción")"); return "" }
        let elegida = una.label
        una.tap()
        sleep(1)
        return elegida
    }

    /// Lo que se lee de cada pago que hay, y si está marcado.
    private func comoEstan() -> [String: String] {
        var estan: [String: String] = [:]
        arriba()
        for _ in 0..<6 {
            for nombre in pagos where estan[nombre] == nil && pago(nombre).exists {
                estan[nombre] = pago(nombre).label + (pago(nombre).isSelected ? ", marcado" : ", sin marcar")
            }
            app.swipeUp(velocity: .slow)
        }
        return estan
    }

    // MARK: F: la sesión caducada

    func testConLaSesionCaducadaRenuevaYRepiteSoloEsaTanda() {
        abre("bien:1,2|error:sin_sesion|bien:151,152")
        pide()
        sale("2 pagos en 4 filas")
        esperaLlamadas(["compartida \(primera)", "compartida \(segunda)", "renovar", "compartida \(segunda)"])
    }

    func testSiTrasRenovarSigueCaducadaPara() {
        abre("error:sin_sesion|error:sin_sesion|bien:1,2")
        pide()
        sale("Tu sesión ha caducado")
        esperaLlamadas(["compartida \(primera)", "renovar", "compartida \(primera)"])
    }

    // MARK: H: doble pulsación

    func testDoblePulsacionEnElInterruptorEsUnaSolaLlamada() {
        abre("bien:", dueno: true, en: "panel")
        let interruptor = app.switches.firstMatch
        XCTAssertTrue(interruptor.waitForExistence(timeout: 5))
        interruptor.tap()
        // El servidor tarda: el segundo toque llega con la primera llamada en marcha.
        interruptor.tap()
        sale("La IA está apagada para todos")
        sleep(5)
        XCTAssertEqual(llamadas, ["apagar"])
    }

    func testDoblePulsacionEnQuitarEsUnaSolaLlamada() {
        abre("bien:", dueno: true, en: "panel")
        let persona = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "ivan")).firstMatch
        XCTAssertTrue(persona.waitForExistence(timeout: 5))
        persona.tap()
        toca("Quitar acceso")
        let quitar = app.alerts.buttons["Quitar"]
        XCTAssertTrue(quitar.waitForExistence(timeout: 5))
        quitar.tap()
        let otraVez = app.buttons["Quitar acceso"]
        if otraVez.isEnabled {
            otraVez.tap()
            if quitar.waitForExistence(timeout: 1) { quitar.tap() }
        }
        XCTAssertTrue(persona.waitForNonExistence(timeout: 12))
        XCTAssertEqual(llamadas, ["quitar"])
    }
}
