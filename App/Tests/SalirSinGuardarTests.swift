import XCTest
import SwiftUI
#if os(iOS)
import UIKit.UIGestureRecognizerSubclass
#endif
@testable import SaveTheMoney

/// «¿Salir sin guardar?» (ORC-466): la regla, cada forma de salir y cada formulario. Como `SinGuardarTest` y `FormulariosTest` de
/// Android. Los datos son inventados.
@MainActor
final class SalirSinGuardarTests: XCTestCase {
    private var guardian: LeaveGuard!

    override func setUp() async throws {
        guardian = LeaveGuard()
        guardian.closingDelay = .zero
    }

    /// Un formulario abierto con `opened` y con `now` escrito.
    private func form(_ opened: [Any?], _ now: [Any?]? = nil) -> FormChanges {
        let form = FormChanges()
        form.update(FormChanges.snapshot(opened))
        form.open()
        form.update(FormChanges.snapshot(now ?? opened))
        guardian.add(form)
        return form
    }

    // MARK: Qué es un cambio

    func testSinCambiosSeCierraComoAhora() {
        let form = form(["", 0, true])
        var left = false
        guardian.leave(form) { left = true }
        XCTAssertTrue(left)
        XCTAssertNil(guardian.question)
    }

    func testEscribirYBorrarDejarEspaciosYElegirLoQueYaEstabaNoSonCambios() {
        XCTAssertFalse(form(["", "Cena", 3], ["", "Cena", 3]).hasChanges, "escribir y borrar")
        XCTAssertFalse(form(["", "Cena"], ["   ", " Cena  "]).hasChanges, "solo espacios")
        XCTAssertFalse(form([UUID?.none], [""]).hasChanges, "vacío es lo mismo que nada")
        let account = UUID()
        XCTAssertFalse(form([account], [account]).hasChanges, "elegir lo que ya estaba")
    }

    /// Un importe escrito de otra forma es el mismo importe: «300» y «300,00» no son un cambio.
    func testUnImporteEscritoDeOtraFormaNoEsUnCambio() {
        XCTAssertFalse(form([FormAmount("300")], [FormAmount("300,00")]).hasChanges)
        XCTAssertFalse(form([FormAmount("1250,5")], [FormAmount("1.250,50")]).hasChanges)
        XCTAssertFalse(form([FormAmount("-300")], [FormAmount("−300,00")]).hasChanges)
        XCTAssertTrue(form([FormAmount("300")], [FormAmount("300,01")]).hasChanges)
        XCTAssertTrue(form([FormAmount("300")], [FormAmount("-300")]).hasChanges)
        XCTAssertTrue(form([FormAmount("300")], [FormAmount("300 €x")]).hasChanges)
    }

    /// Solo los importes: en un nombre o una nota, «2024» y «2.024» son distintos, y salir pregunta.
    func testEnUnNombreOUnaNotaUnNumeroEscritoDeOtraFormaEsUnCambio() {
        XCTAssertTrue(form(["2024"], ["2.024"]).hasChanges)
        XCTAssertTrue(form(["Viaje 300"], ["Viaje 300,00"]).hasChanges)
        XCTAssertTrue(form(["300"], ["300,00"]).hasChanges, "Sin `FormAmount` es texto")
    }

    /// «0» y vacío son lo mismo solo donde el formulario guarda vacío como 0.
    func testCeroYVacioSonLoMismoSoloSiSeGuardanIgual() {
        XCTAssertFalse(form([FormAmount("", blankIsZero: true)], [FormAmount("0", blankIsZero: true)]).hasChanges)
        XCTAssertFalse(form([FormAmount("0,00", blankIsZero: true)], [FormAmount("", blankIsZero: true)]).hasChanges)
        XCTAssertTrue(form([FormAmount("")], [FormAmount("0")]).hasChanges, "Vacío es «sin importe»: no es 0")
        XCTAssertTrue(form([FormAmount("", blankIsZero: true)], [FormAmount("5", blankIsZero: true)]).hasChanges)
    }

    func testCualquierCampoDistintoEsUnCambio() {
        let day = Date(timeIntervalSince1970: 1_800_000_000)
        let fields: [Any?] = ["12,50", "Cena", day, UUID(), true, 3]
        for index in fields.indices {
            var changed = fields
            changed[index] = index == 4 ? false : index == 2 ? day.addingTimeInterval(86_400) : "otro"
            XCTAssertTrue(form(fields, changed).hasChanges, "campo \(index)")
        }
    }

    func testLosConjuntosYLosDiccionariosNoDependenDelOrdenYUnaEntradaVaciaNoCuenta() {
        let a = UUID(), b = UUID()
        XCTAssertFalse(form([Set([a, b])], [Set([b, a])]).hasChanges)
        XCTAssertFalse(form([[a: "10", b: "20"]], [[b: "20", a: "10", UUID(): " "]]).hasChanges)
        XCTAssertTrue(form([[a: "10"]], [[a: "11"]]).hasChanges)
    }

    func testLoQueRellenaLaAppAlAbrirNoEsUnCambio() async throws {
        #if os(iOS)
        let view = Filling()
        let host = UIHostingController(rootView: view)
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 600))
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        #else
        let window = NSWindow(contentViewController: NSHostingController(rootView: Filling()))
        window.makeKeyAndOrderFront(nil)
        defer { window.close() }
        #endif
        try await Task.sleep(for: .milliseconds(300))
        let opened = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == ["Rellenado al abrir"] })
        XCTAssertEqual(opened.opened, ["Rellenado al abrir"], "ya abierto, con lo que pone la app")
        XCTAssertFalse(opened.hasChanges)
    }

    // MARK: El cuadro

    func testConCambiosPreguntaYSeguirAquiLoDejaTodoComoEstaba() {
        let form = form([""], ["Cena"])
        var left = false
        guardian.leave(form) { left = true }
        XCTAssertTrue(guardian.question?.form === form)
        guardian.stay()
        XCTAssertFalse(left)
        XCTAssertNil(guardian.question)
        XCTAssertTrue(form.hasChanges, "lo escrito sigue ahí")
    }

    func testSalirSaleSinGuardarYYaNoVuelveAPreguntar() {
        let form = form([""], ["Cena"])
        var left = 0
        guardian.leave(form) { left += 1 }
        guardian.accept()
        XCTAssertEqual(left, 1)
        XCTAssertFalse(form.hasChanges)
        guardian.leave(form) { left += 1 }
        XCTAssertEqual(left, 2, "la hoja que aún se va no pregunta otra vez")
    }

    func testAlSalirDespuesDeGuardarNoPregunta() {
        let form = form([""], ["Cena"])
        form.isSaved = true
        var left = false
        guardian.leave(form) { left = true }
        XCTAssertTrue(left)
    }

    func testSiGuardarFallaElFormularioSigueYAlSalirPregunta() {
        let form = form([""], ["Cena"])
        // El guardado falla: nadie marca `isSaved` y lo escrito sigue.
        form.isSaved = false
        var left = false
        guardian.leave(form) { left = true }
        XCTAssertFalse(left)
        XCTAssertNotNil(guardian.question)
    }

    func testVolverAEscribirTrasSalirVuelveAContar() {
        let form = form([""], ["Cena"])
        guardian.leave(form) {}
        guardian.accept()
        form.update(["Comida"])
        XCTAssertTrue(form.hasChanges)
    }

    /// «Cambiar nombre» y los demás cuadros con un campo: «Seguir aquí» lo devuelve con lo escrito.
    func testUnCuadroConUnCampoVuelveConLoEscrito() {
        let form = FormChanges(opening: ["Casa"])
        form.update(["Casa nueva"])
        var reopened = false
        guardian.leave(form, then: {}, stay: { reopened = true })
        guardian.stay()
        XCTAssertTrue(reopened)
    }

    // MARK: Cada forma de salir

    /// Cambiar de pestaña o de sección, un atajo, un enlace o ⌘Q: pregunta el último formulario con algo escrito, y con «Salir»
    /// se cierran todos antes de ir.
    func testIrAOtraParteCierraLosFormulariosAbiertosYDespuesVa() async throws {
        let below = form([""], ["Cena"]), top = form([""], ["Luz"]), clean = form([""])
        var closed: [String] = []
        below.close = { closed.append("abajo") }
        top.close = { closed.append("arriba") }
        clean.close = { closed.append("sin cambios") }
        var went = false
        guardian.leaveAll { went = true }
        XCTAssertTrue(guardian.question?.form === top)
        XCTAssertFalse(went)
        guardian.accept()
        XCTAssertEqual(closed, ["abajo", "arriba", "sin cambios"])
        try await Task.sleep(for: .milliseconds(50))
        XCTAssertTrue(went, "después de cerrarse, va a donde iba")
    }

    func testIrAOtraParteSinNadaEscritoVaYa() {
        _ = form(["Cena"])
        var went = false
        guardian.leaveAll { went = true }
        XCTAssertTrue(went)
    }

    /// Los menús y los atajos de teclado (⌘1…⌘9, ⌘N, ⌘⇧N, ⌘I): cambiar de sección o abrir otra hoja pregunta antes.
    func testLosMenusYAtajosDeTecladoPreguntanAntes() {
        _ = form([""], ["Cena"])
        var done: [String] = []
        let actions = AppActions(newMovement: { done.append("movimiento") }, newAccount: { done.append("cuenta") },
                                 importCSV: { done.append("csv") }, refresh: { done.append("actualizar") },
                                 show: { done.append($0.rawValue) }).leavingForms(guardian)
        actions.show(.payments)
        XCTAssertEqual(done, [])
        guardian.stay()
        actions.newMovement()
        actions.newAccount()
        actions.importCSV()
        XCTAssertEqual(done, [], "nada se abre mientras pregunta")
        guardian.stay()
        actions.refresh()
        XCTAssertEqual(done, ["actualizar"], "actualizar no sale del formulario")
        actions.show(.payments)
        guardian.accept()
    }

    #if os(iOS)
    /// Bajar la hoja con algo escrito: no baja, y el intento pregunta. SwiftUI sigue recibiendo lo demás.
    func testBajarLaHojaConAlgoEscritoPregunta() async throws {
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 800))
        let root = UIHostingController(rootView: Color.clear.sheet(isPresented: .constant(true)) { Typed() })
        window.rootViewController = root
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        try await Task.sleep(for: .milliseconds(800))
        let form = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == ["Algo escrito"] })
        XCTAssertTrue(form.hasChanges)
        let sheet = try XCTUnwrap(root.presentedViewController)
        let presentation = try XCTUnwrap(sheet.presentationController)
        XCTAssertTrue(sheet.isModalInPresentation, "la hoja no baja con el gesto")
        XCTAssertTrue(presentation.delegate is DismissAttemptProxy)
        presentation.delegate?.presentationControllerDidAttemptToDismiss?(presentation)
        XCTAssertTrue(LeaveGuard.app.question?.form === form)
        LeaveGuard.app.stay()
    }

    /// Otra hoja encima del formulario con algo escrito: una que no es formulario (como la del pago sobre su movimiento) u otro
    /// formulario sin cambios (como «Nueva cuenta» sobre el CSV). Un enlace, un atajo o ⌘Q preguntan igual, encima de todo, y
    /// «Seguir aquí» no pierde lo escrito.
    func testConOtraHojaEncimaElCuadroSaleIgualYNoPierdeLoEscrito() async throws {
        for (nombre, encima) in [("hoja", AnyView(Text("Otra hoja"))), ("formulario sin cambios", AnyView(Clean()))] {
            let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
            let window = UIWindow(windowScene: scene)
            let root = UIHostingController(rootView: Color.clear.sheet(isPresented: .constant(true)) { TypedUnder(top: encima) })
            window.rootViewController = root
            window.makeKeyAndVisible()
            try await Task.sleep(for: .milliseconds(1_500))
            let form = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == ["Escrito debajo"] }, nombre)
            var went = false
            LeaveGuard.app.leaveAll { went = true }
            try await Task.sleep(for: .milliseconds(800))
            var top: UIViewController = root
            while let next = top.presentedViewController { top = next }
            let alert = top as? UIAlertController
            XCTAssertEqual(alert?.title, "¿Salir sin guardar?", "Con \(nombre) encima no sale el cuadro")
            LeaveGuard.app.stay()
            try await Task.sleep(for: .milliseconds(1_000))
            XCTAssertFalse(went, nombre)
            XCTAssertTrue(form.hasChanges, "Sigue lo escrito con \(nombre) encima")
            var after: UIViewController = root
            while let next = after.presentedViewController { after = next }
            XCTAssertFalse(after is UIAlertController, "«Seguir aquí» cierra el cuadro")
            form.leave()
            root.dismiss(animated: false)
            window.isHidden = true
            try await Task.sleep(for: .milliseconds(300))
        }
    }

    /// Deslizar para volver en una pantalla abierta dentro de otra, como Hogar (ORC-556). Con algo escrito, el dedo puede empezar
    /// en cualquier punto del borde, no solo en los 4 primeros, y pregunta; sin nada escrito, el gesto es el del sistema.
    func testDeslizarDesdeElBordeParaVolverConAlgoEscritoPregunta() async throws {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        let root = UIHostingController(rootView: PushedForm())
        window.rootViewController = root
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        await Self.wait { Self.popReader(in: root)?.pan.view != nil && LeaveGuard.app.forms.last?.opened == ["En una pantalla"] }
        let form = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == ["En una pantalla"] })
        let reader = try XCTUnwrap(Self.popReader(in: root), "El formulario no atiende el gesto de volver")
        XCTAssertNotNil(reader.pan.view, "El gesto no está puesto")
        XCTAssertTrue(reader.pan.delegate === reader, "El gesto no pregunta a nadie si empieza")
        XCTAssertFalse(reader.pan.isEnabled, "Sin nada escrito, el gesto es el del sistema")

        NotificationCenter.default.post(name: PushedForm.type, object: nil)
        await Self.wait { reader.pan.isEnabled }
        XCTAssertTrue(form.hasChanges)
        XCTAssertTrue(reader.pan.isEnabled, "Con algo escrito, el gesto pregunta")
        for x in [0, 3.9, 6, 20, 30] as [CGFloat] {
            XCTAssertTrue(reader.gestureRecognizer(reader.pan, shouldReceive: TouchAt(x)), "No atiende el dedo a \(x) puntos del borde")
        }
        XCTAssertFalse(reader.gestureRecognizer(reader.pan, shouldReceive: TouchAt(60)), "Dentro, el gesto es de la pantalla")
        XCTAssertTrue(reader.gestureRecognizerShouldBegin(MovingPan(300, 20)), "Hacia la derecha")
        XCTAssertFalse(reader.gestureRecognizerShouldBegin(MovingPan(20, 300)), "Hacia abajo se desplaza la pantalla")
        XCTAssertFalse(reader.gestureRecognizerShouldBegin(MovingPan(-300, 0)), "Hacia la izquierda no se vuelve")

        reader.swiped(MovingPan(300, 20))
        XCTAssertTrue(LeaveGuard.app.question?.form === form, "No pregunta")
        LeaveGuard.app.stay()
        XCTAssertTrue(form.hasChanges, "«Seguir aquí» deja lo escrito")
        XCTAssertTrue(LeaveGuard.app.forms.contains { $0 === form }, "«Seguir aquí» no sale")
        // Ahora empieza el gesto de verdad: así se ve que está conectado. Sin delegado, que no lo deja empezar sin un dedo.
        reader.pan.delegate = nil
        reader.pan.state = .began
        await Self.wait { LeaveGuard.app.question != nil }
        XCTAssertTrue(LeaveGuard.app.question?.form === form, "El gesto empieza y no avisa a nadie")
        LeaveGuard.app.accept()
        await Self.wait { !LeaveGuard.app.forms.contains { $0 === form } }
        XCTAssertFalse(LeaveGuard.app.forms.contains { $0 === form }, "«Salir» vuelve atrás")
        await Self.wait { reader.pan.view == nil }
        XCTAssertNil(reader.pan.view, "Al salir, el gesto se queda puesto en la pantalla de antes")
    }

    /// Espera a que se cumpla, como mucho 10 segundos: con el Mac cargado, una espera fija se queda corta.
    private static func wait(until done: () -> Bool) async {
        for _ in 0..<200 where !done() { try? await Task.sleep(for: .milliseconds(50)) }
    }

    private static func popReader(in controller: UIViewController) -> PopGestureReader? {
        controller as? PopGestureReader ?? controller.children.lazy.compactMap(popReader).first
    }

    func testElDelegadoDeLaHojaPasaTodoAlDeSwiftUI() {
        final class Original: NSObject, UIAdaptivePresentationControllerDelegate {
            var dismissed = false, attempted = false
            func presentationControllerDidDismiss(_ presentationController: UIPresentationController) { dismissed = true }
            func presentationControllerDidAttemptToDismiss(_ presentationController: UIPresentationController) { attempted = true }
        }
        let original = Original(), proxy = DismissAttemptProxy()
        var asked = false
        proxy.original = original
        proxy.attempt = { asked = true }
        let presentation = UIPresentationController(presentedViewController: UIViewController(), presenting: nil)
        XCTAssertTrue(proxy.responds(to: #selector(UIAdaptivePresentationControllerDelegate.presentationControllerDidDismiss(_:))))
        (proxy as UIAdaptivePresentationControllerDelegate).presentationControllerDidDismiss?(presentation)
        proxy.presentationControllerDidAttemptToDismiss(presentation)
        XCTAssertTrue(original.dismissed)
        XCTAssertTrue(original.attempted)
        XCTAssertTrue(asked)
    }
    #endif

    #if os(macOS)
    /// ⌘Q con algo escrito y «Salir» (la tanda del Mac, paso 3): la app vuelve a pedir cerrar, y como guarda el panel antes,
    /// responde `terminateLater` y espera a que otra tarea diga que ya puede. Mientras espera, macOS da vueltas a un bucle
    /// anidado; si ese segundo intento va dentro de una tarea, ninguna otra corre, la respuesta no llega nunca y la app ni se
    /// cierra ni atiende otro ⌘Q. Aquí, en lugar de cerrar, se hace lo mismo que macOS: esperar a otra tarea.
    func testSalirDeQuitNoSeQuedaEsperandoUnaTareaQueNoCorre() async throws {
        let typed = FormChanges(opening: [""])
        typed.update(["Demo cambiado"])
        // Como la pantalla del hogar: tiene cómo cerrarse, así que «Salir» espera a que se cierre antes de seguir.
        typed.close = {}
        LeaveGuard.app.add(typed)
        defer { LeaveGuard.app.remove(typed) }
        final class Box { var ran: Bool? }
        let result = Box()
        let quit = QuitDelegate()
        quit.terminate = { _ in
            let other = Box()
            Task { @MainActor in other.ran = true }
            let end = Date().addingTimeInterval(1)
            while other.ran == nil, Date() < end { _ = RunLoop.current.run(mode: .default, before: Date().addingTimeInterval(0.05)) }
            result.ran = other.ran ?? false
        }
        XCTAssertEqual(quit.applicationShouldTerminate(NSApplication.shared), .terminateCancel, "primero pregunta")
        XCTAssertTrue(LeaveGuard.app.question?.form === typed)
        LeaveGuard.app.accept()
        for _ in 0..<40 where result.ran == nil { try await Task.sleep(for: .milliseconds(100)) }
        XCTAssertEqual(result.ran, true, "Con «Salir», mientras macOS espera para cerrar, la respuesta no llega: la app no se cierra")
    }

    /// Otra hoja encima del formulario con algo escrito, como la del pago sobre su movimiento (la tanda del Mac, paso 5): ⌘N,
    /// ⌘Q o un enlace preguntan en el momento, encima de todo, y «Seguir aquí» no pierde lo escrito.
    func testEnMacConOtraHojaEncimaElCuadroSaleEnElMomento() async throws {
        let root = Color.clear.frame(width: 640, height: 480)
            .sheet(isPresented: .constant(true)) { TypedUnder(top: AnyView(Text("Otra hoja").frame(width: 320, height: 200))) }
        let window = NSWindow(contentViewController: NSHostingController(rootView: root))
        window.makeKeyAndOrderFront(nil)
        defer { window.close() }
        try await Task.sleep(for: .milliseconds(1_500))
        let form = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == ["Escrito debajo"] })
        // En Mac la hoja termina de abrirse después de lo que escribe `TypedUnder`, así que eso cuenta como lo que había al
        // abrir: se escribe algo más, ya abierta.
        form.update(["Escrito debajo y cambiado"])
        XCTAssertEqual(Self.sheets(of: window).count, 2, "el formulario y, encima, la otra hoja")
        XCTAssertTrue(form.hasChanges, "antes de preguntar, lo escrito cuenta")
        var went = false
        LeaveGuard.app.leaveAll { went = true }
        XCTAssertTrue(LeaveGuard.app.question?.form === form, "pregunta el formulario de debajo")
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertFalse(went, "sin contestar no sale")
        XCTAssertTrue(Self.sheets(of: window).last.map(Self.asks) == true, "Con otra hoja encima no sale el cuadro. \(Self.windows(window))")
        LeaveGuard.app.stay()
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertFalse(went)
        XCTAssertTrue(form.hasChanges, "Sigue lo escrito")
        XCTAssertFalse(Self.sheets(of: window).contains(where: Self.asks), "«Seguir aquí» cierra el cuadro")
        form.leave()
    }

    /// La hoja de encima se cierra con el cuadro a la vista. Cuando la cierra SwiftUI, AppKit acaba el cuadro con `.stop` y llama a
    /// su manejador, que lo toma como «Seguir aquí»: la pregunta no se queda en pie sin verse, y ⌘Q otra vez lo vuelve a enseñar,
    /// en el formulario, sin perder lo escrito. (Cerrada con AppKit directamente, con `endSheet`, `orderOut` o `close`, no lo
    /// llamaría; la app no las cierra así.)
    func testEnMacSiLaHojaDeEncimaSeCierraConElCuadroQuitLoVuelveAEnsenar() async throws {
        let root = Color.clear.frame(width: 640, height: 480)
            .sheet(isPresented: .constant(true)) { TypedUnder(top: AnyView(ClosesOnSignal())) }
        let window = NSWindow(contentViewController: NSHostingController(rootView: root))
        window.makeKeyAndOrderFront(nil)
        defer { window.close() }
        try await Task.sleep(for: .milliseconds(1_500))
        let form = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == ["Escrito debajo"] })
        form.update(["Escrito debajo y cambiado"])
        XCTAssertEqual(Self.sheets(of: window).count, 2, "el formulario y, encima, la otra hoja")
        var went = false
        LeaveGuard.app.leaveAll { went = true }
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertTrue(Self.sheets(of: window).last.map(Self.asks) == true, "Primero sale encima de todo. \(Self.windows(window))")
        NotificationCenter.default.post(name: ClosesOnSignal.close, object: nil)
        try await Task.sleep(for: .milliseconds(1_000))
        XCTAssertEqual(Self.sheets(of: window).count, 1, "La hoja de encima se ha cerrado. \(Self.windows(window))")
        XCTAssertFalse(NSApp.windows.contains { $0.isVisible && Self.asks($0) }, "El cuadro se ha ido con ella. \(Self.windows(window))")
        XCTAssertNil(LeaveGuard.app.question, "Al irse el cuadro con la hoja, cuenta como «Seguir aquí»")
        let quit = QuitDelegate()
        quit.terminate = { _ in went = true }
        XCTAssertEqual(quit.applicationShouldTerminate(NSApplication.shared), .terminateCancel, "⌘Q pregunta antes")
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertTrue(Self.sheets(of: window).last.map(Self.asks) == true, "⌘Q no vuelve a enseñar el cuadro. \(Self.windows(window))")
        XCTAssertFalse(went, "sin contestar no sale")
        XCTAssertTrue(form.hasChanges, "Sigue lo escrito")
        LeaveGuard.app.stay()
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertFalse(Self.sheets(of: window).contains(where: Self.asks), "«Seguir aquí» cierra el cuadro")
        XCTAssertTrue(form.hasChanges, "Sigue lo escrito")
        form.leave()
    }

    /// Con dos ventanas, el cuadro sale en la del formulario que pregunta, aunque delante esté la otra.
    func testEnMacConDosVentanasElCuadroSaleEnLaDelFormulario() async throws {
        let withForm = NSWindow(contentViewController: NSHostingController(rootView: Color.clear.frame(width: 640, height: 480)
            .sheet(isPresented: .constant(true)) { Typed() }))
        withForm.makeKeyAndOrderFront(nil)
        defer { withForm.close() }
        try await Task.sleep(for: .milliseconds(1_500))
        let other = NSWindow(contentViewController: NSHostingController(rootView: Color.clear.frame(width: 640, height: 480)))
        other.makeKeyAndOrderFront(nil)
        defer { other.close() }
        try await Task.sleep(for: .milliseconds(300))
        let form = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == ["Algo escrito"] })
        form.update(["Algo escrito y cambiado"])
        LeaveGuard.app.leaveAll {}
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertTrue(Self.sheets(of: withForm).last.map(Self.asks) == true, "No sale en la ventana del formulario. \(Self.windows(withForm))")
        XCTAssertNil(other.attachedSheet, "Sale en la otra ventana")
        LeaveGuard.app.stay()
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertFalse(Self.sheets(of: withForm).contains(where: Self.asks), "«Seguir aquí» cierra el cuadro")
        form.leave()
    }

    /// Con la app bloqueada y un formulario a medias, ⌘Q pregunta en la pantalla de bloqueo, sin enseñar el formulario ni un
    /// instante. «Seguir aquí» la deja bloqueada con lo escrito; al desbloquear, el cuadro que se fue con la pantalla de bloqueo
    /// vuelve en el formulario; y «Salir», también bloqueada, cierra.
    func testEnMacConLaAppBloqueadaQuitPreguntaSinEnsenarElFormulario() async throws {
        let withForm = NSWindow(contentViewController: NSHostingController(rootView: Color.clear.frame(width: 640, height: 480)
            .sheet(isPresented: .constant(true)) { Typed() }))
        withForm.makeKeyAndOrderFront(nil)
        defer { withForm.close() }
        try await Task.sleep(for: .milliseconds(1_500))
        let form = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == ["Algo escrito"] })
        form.update(["Algo escrito y cambiado"])
        let lock = AppLockModel.shared
        AppLockCoverWindow.update(covered: true, isLocked: true, lock: lock)
        var unlocked = false
        defer { if !unlocked { AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock) } }
        let cover = try XCTUnwrap(Self.lockWindow(), "no sale la pantalla de bloqueo")
        try await Task.sleep(for: .milliseconds(300))
        XCTAssertFalse(withForm.isVisible, "bloqueada, el formulario no se ve")
        // Cada vuelta del bucle principal, mientras pregunta: ni un instante a la vista.
        var seen = false
        let watch = Timer.scheduledTimer(withTimeInterval: 0.01, repeats: true) { _ in
            MainActor.assumeIsolated { if withForm.isVisible || Self.sheets(of: withForm).contains(where: \.isVisible) { seen = true } }
        }
        defer { watch.invalidate() }
        var quits = 0
        let quit = QuitDelegate()
        quit.terminate = { _ in quits += 1 }
        XCTAssertEqual(quit.applicationShouldTerminate(NSApplication.shared), .terminateCancel, "⌘Q pregunta antes")
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertFalse(seen, "Con la app bloqueada, ⌘Q enseña el formulario. \(Self.windows(withForm))")
        XCTAssertTrue(cover.attachedSheet.map(Self.asks) == true, "La pregunta no sale en la pantalla de bloqueo. \(Self.windows(withForm))")
        LeaveGuard.app.stay()
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertNil(cover.attachedSheet, "«Seguir aquí» cierra el cuadro")
        XCTAssertTrue(cover.isVisible, "y la app sigue bloqueada")
        XCTAssertTrue(form.hasChanges, "Sigue lo escrito")
        XCTAssertEqual(quits, 0)
        // Otra vez ⌘Q y, sin contestar, se desbloquea: el cuadro vuelve, ahora en el formulario.
        _ = quit.applicationShouldTerminate(NSApplication.shared)
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertTrue(cover.attachedSheet.map(Self.asks) == true, "Otra vez en la pantalla de bloqueo")
        XCTAssertFalse(seen, "Con la app bloqueada, el segundo ⌘Q enseña el formulario")
        watch.invalidate()
        AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock)
        unlocked = true
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertTrue(withForm.isVisible, "al desbloquear vuelve el formulario")
        XCTAssertTrue(Self.sheets(of: withForm).last.map(Self.asks) == true, "Al desbloquear no vuelve el cuadro. \(Self.windows(withForm))")
        LeaveGuard.app.stay()
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertTrue(form.hasChanges, "Sigue lo escrito")
        // Bloqueada otra vez, «Salir» cierra.
        AppLockCoverWindow.update(covered: true, isLocked: true, lock: lock)
        unlocked = false
        _ = quit.applicationShouldTerminate(NSApplication.shared)
        try await Task.sleep(for: .milliseconds(800))
        let alert = try XCTUnwrap(Self.lockWindow()?.attachedSheet, "La pregunta no sale en la pantalla de bloqueo")
        XCTAssertFalse(withForm.isVisible)
        let leave = try XCTUnwrap(Self.buttons(in: alert.contentView).first { $0.title == "Salir" })
        leave.performClick(nil)
        for _ in 0..<30 where quits == 0 { try await Task.sleep(for: .milliseconds(100)) }
        XCTAssertEqual(quits, 1, "«Salir» cierra")
        XCTAssertFalse(withForm.isVisible, "«Salir» tampoco enseña el formulario")
    }

    /// Las combinaciones de la tabla (la del informe de ORC-466) que se pueden recorrer sin la pantalla: cada forma del
    /// formulario (una hoja, dos hojas, dos ventanas) pasa por la misma serie de ⌘Q, bloquear, contestar y desbloquear. En cada
    /// paso: bloqueada no se ve el formulario (a), lo escrito sigue (b), hay como mucho un cuadro y es uno que contesta (c), y ⌘Q
    /// siempre saca el cuadro (d).
    func testEnMacCadaFormaDelFormularioPorLaSerieDeQuitBloquearYDesbloquear() async throws {
        let lock = AppLockModel.shared
        for layout in ["una hoja", "dos hojas", "dos ventanas"] {
            let root = Color.clear.frame(width: 640, height: 480)
            let withForm = NSWindow(contentViewController: NSHostingController(rootView: layout == "dos hojas"
                ? AnyView(root.sheet(isPresented: .constant(true)) { TypedUnder(top: AnyView(Text("Otra hoja").frame(width: 320, height: 200))) })
                : AnyView(root.sheet(isPresented: .constant(true)) { Typed() })))
            withForm.makeKeyAndOrderFront(nil)
            try await Task.sleep(for: .milliseconds(1_500))
            var other: NSWindow?
            if layout == "dos ventanas" {
                other = NSWindow(contentViewController: NSHostingController(rootView: root))
                other?.makeKeyAndOrderFront(nil)
            }
            let typed = layout == "dos hojas" ? "Escrito debajo" : "Algo escrito"
            let form = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == [typed] }, layout)
            form.update([typed + " y cambiado"])
            var quits = 0
            let quit = QuitDelegate()
            quit.terminate = { _ in quits += 1 }
            var seen = false
            var watching = false
            let watch = Timer.scheduledTimer(withTimeInterval: 0.01, repeats: true) { _ in
                MainActor.assumeIsolated {
                    if watching, withForm.isVisible || Self.sheets(of: withForm).contains(where: \.isVisible) { seen = true }
                }
            }
            func settle() async throws { try await Task.sleep(for: .milliseconds(800)) }
            func asking() -> [NSWindow] { NSApp.windows.filter { $0.isVisible && Self.asks($0) } }
            func check(_ step: String, onCover: Bool, file: StaticString = #filePath, line: UInt = #line) {
                let here = "\(layout), \(step). \(Self.windows(withForm))"
                XCTAssertEqual(asking().count, 1, "Un cuadro y solo uno: \(here)", file: file, line: line)
                XCTAssertFalse(asking().contains { $0.sheetParent == nil }, "Un cuadro suelto que no contesta: \(here)", file: file, line: line)
                if onCover {
                    XCTAssertTrue(Self.lockWindow()?.attachedSheet.map(Self.asks) == true, "No sale en la pantalla de bloqueo: \(here)", file: file, line: line)
                    XCTAssertFalse(seen, "Bloqueada, se ve el formulario: \(here)", file: file, line: line)
                } else {
                    XCTAssertTrue(Self.sheets(of: withForm).last.map(Self.asks) == true, "No sale en el formulario: \(here)", file: file, line: line)
                    XCTAssertNil(other?.attachedSheet, "Sale en la otra ventana: \(here)", file: file, line: line)
                }
                XCTAssertTrue(form.hasChanges, "Se ha perdido lo escrito: \(here)", file: file, line: line)
            }
            func noQuestion(_ step: String, file: StaticString = #filePath, line: UInt = #line) {
                XCTAssertEqual(asking().count, 0, "Queda un cuadro: \(layout), \(step). \(Self.windows(withForm))", file: file, line: line)
                XCTAssertTrue(form.hasChanges, "Se ha perdido lo escrito: \(layout), \(step)", file: file, line: line)
            }
            func answerStay() { Self.buttons(in: asking().first?.contentView).first { $0.title == "Seguir aquí" }?.performClick(nil) }
            func lockApp() { watching = true; AppLockCoverWindow.update(covered: true, isLocked: true, lock: lock) }
            func unlockApp() { watching = false; AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock) }

            _ = quit.applicationShouldTerminate(NSApplication.shared)
            try await settle(); check("desbloqueada, ⌘Q", onCover: false)
            _ = quit.applicationShouldTerminate(NSApplication.shared)
            try await settle(); check("desbloqueada, ⌘Q con el cuadro a la vista", onCover: false)
            lockApp()
            try await settle(); check("se bloquea con el cuadro a la vista", onCover: true)
            _ = quit.applicationShouldTerminate(NSApplication.shared)
            try await settle(); check("bloqueada, ⌘Q con el cuadro a la vista", onCover: true)
            unlockApp()
            try await settle(); check("se desbloquea sin contestar", onCover: false)
            answerStay()
            try await settle(); noQuestion("«Seguir aquí» desbloqueada")
            lockApp()
            try await settle()
            _ = quit.applicationShouldTerminate(NSApplication.shared)
            try await settle(); check("bloqueada, ⌘Q", onCover: true)
            answerStay()
            try await settle(); noQuestion("«Seguir aquí» bloqueada")
            XCTAssertNotNil(Self.lockWindow(), "\(layout): sigue bloqueada")
            unlockApp()
            try await settle(); noQuestion("se desbloquea tras «Seguir aquí»")
            _ = quit.applicationShouldTerminate(NSApplication.shared)
            try await settle(); check("⌘Q tras desbloquear", onCover: false)
            // La serie del hallazgo: el cuadro a la vista, se bloquea, ⌘Q, se contesta y se desbloquea.
            lockApp()
            try await settle()
            _ = quit.applicationShouldTerminate(NSApplication.shared)
            try await settle(); check("bloqueada otra vez, ⌘Q", onCover: true)
            answerStay()
            try await settle()
            unlockApp()
            try await settle(); noQuestion("contestada bloqueada y desbloqueada")
            XCTAssertEqual(quits, 0, "\(layout): nada ha cerrado la app")

            watch.invalidate()
            form.leave()
            other?.close()
            withForm.close()
            try await Task.sleep(for: .milliseconds(500))
        }
    }

    /// La tanda del Mac, paso 11a: la app oculta (⌘H) se bloquea al preguntar desde el Dock, pasado el minuto (`lockIfDue`). Oculta,
    /// ninguna ventana se ve (`isVisible` es falso), pero macOS enseña otra vez las que se veían al enseñar la app, y la ventana de
    /// bloqueo la enseña. Bloqueada no vuelve a verse ninguna con contenido, ni debajo de la de bloqueo, que es más pequeña; ⌘Q
    /// sigue preguntando en ella; y al desbloquear vuelven las que había, con lo escrito, y ninguna más.
    func testEnMacSiSeBloqueaConLaAppOcultaNoVuelveAVerseNada() async throws {
        let withForm = NSWindow(contentViewController: NSHostingController(rootView: Color.clear.frame(width: 640, height: 480)
            .sheet(isPresented: .constant(true)) { Typed() }))
        withForm.makeKeyAndOrderFront(nil)
        defer { withForm.close() }
        try await Task.sleep(for: .milliseconds(1_500))
        let form = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == ["Algo escrito"] })
        form.update(["Algo escrito y cambiado"])
        defer { form.leave() }
        let before = Set(Self.contentWindows().map(ObjectIdentifier.init))
        NSApp.hide(nil)
        defer { NSApp.unhideWithoutActivation() }
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertTrue(NSApp.isHidden, "La prueba no ha podido ocultar la app")
        let lock = AppLockModel.shared
        var seen: [String] = []
        let watch = Timer(timeInterval: 0.01, repeats: true) { _ in
            MainActor.assumeIsolated {
                guard let cover = Self.lockWindow() else { return }
                let shown = Self.contentWindows().filter { $0 !== cover }
                if !shown.isEmpty, seen.isEmpty { seen = shown.map { "\(type(of: $0))" } }
            }
        }
        RunLoop.main.add(watch, forMode: .common)
        defer { watch.invalidate() }
        AppLockCoverWindow.update(covered: true, isLocked: true, lock: lock)
        var unlocked = false
        defer { if !unlocked { AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock) } }
        try await Task.sleep(for: .milliseconds(300))
        // Por si la ventana de bloqueo no ha enseñado la app: la enseña macOS, como al hacer clic en su icono.
        NSApp.unhideWithoutActivation()
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertFalse(NSApp.isHidden)
        let cover = try XCTUnwrap(Self.lockWindow(), "no sale la pantalla de bloqueo")
        XCTAssertEqual(seen, [], "Bloqueada, al enseñar la app oculta vuelve a verse esto. \(Self.windows(withForm))")
        XCTAssertFalse(withForm.isVisible || Self.sheets(of: withForm).contains(where: \.isVisible) || Self.onScreen(withForm),
                       "Bloqueada, el formulario se ve. \(Self.windows(withForm))")
        var quits = 0
        let quit = QuitDelegate()
        quit.terminate = { _ in quits += 1 }
        XCTAssertEqual(quit.applicationShouldTerminate(NSApplication.shared), .terminateCancel, "⌘Q pregunta antes")
        try await Task.sleep(for: .milliseconds(800))
        let alert = try XCTUnwrap(cover.attachedSheet, "La pregunta no sale en la pantalla de bloqueo. \(Self.windows(withForm))")
        XCTAssertTrue(Self.asks(alert))
        Self.buttons(in: alert.contentView).first { $0.title == "Seguir aquí" }?.performClick(nil)
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertFalse(Self.onScreen(alert), "El cuadro contestado sigue en pantalla, sobre la de bloqueo")
        XCTAssertEqual(Self.ghosts(), [], "Queda en pantalla algo que no se ve, sobre la de bloqueo. \(Self.windows(withForm))")
        XCTAssertEqual(seen, [], "Bloqueada, con ⌘Q vuelve a verse esto. \(Self.windows(withForm))")
        watch.invalidate()
        AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock)
        unlocked = true
        try await Task.sleep(for: .milliseconds(800))
        XCTAssertTrue(withForm.isVisible, "al desbloquear vuelve el formulario")
        XCTAssertEqual(Self.sheets(of: withForm).count, 1, "con su hoja. \(Self.windows(withForm))")
        XCTAssertEqual(Set(Self.contentWindows().map(ObjectIdentifier.init)), before,
                       "Al desbloquear no vuelven las mismas que había. \(Self.windows(withForm))")
        XCTAssertTrue(form.hasChanges, "Sigue lo escrito")
        XCTAssertEqual(quits, 0)
    }

    /// La tercera tanda del Mac (pasos A y C): bloqueo pendiente, ⌘H y volver. `lockIfDue` bloquea en `willUnhide`, y la
    /// principal y su hoja se veían unos 250 ms, desvaneciéndose, junto a la ventana de bloqueo. `isVisible` pasa a falso en
    /// el acto, así que se mira lo que tiene el servidor de ventanas, con su opacidad, cada 2 ms mientras la app se enseña.
    /// También bloqueando con la app aún oculta. Y al desbloquear, cada ventana vuelve con la opacidad que tenía.
    func testEnMacAlEnsenarLaAppOcultaYBloquearNoSeVeNadaNiUnInstante() async throws {
        for when in ["en willUnhide", "con la app oculta"] {
            let withForm = NSWindow(contentViewController: NSHostingController(rootView: Color.clear.frame(width: 640, height: 480)
                .sheet(isPresented: .constant(true)) { Typed() }))
            withForm.makeKeyAndOrderFront(nil)
            try await Task.sleep(for: .milliseconds(1_500))
            let form = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == ["Algo escrito"] })
            form.update(["Algo escrito y cambiado"])
            let shown = [withForm] + Self.sheets(of: withForm)
            // Con el bloqueo activado (un modelo propio: sin tocar el ajuste de la app ni pedir la huella de verdad).
            let lock = AppLockModel(isEnabled: { true }, authenticate: { false })
            AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock)
            NSApp.hide(nil)
            try await Task.sleep(for: .milliseconds(800))
            XCTAssertTrue(NSApp.isHidden, "\(when): la prueba no ha podido ocultar la app")
            // Lo que hace `lockIfDue` con el bloqueo pendiente: bloquear justo cuando macOS va a enseñar la app.
            let lockOnUnhide = NotificationCenter.default.addObserver(forName: NSApplication.willUnhideNotification, object: nil,
                                                                      queue: nil) { _ in
                MainActor.assumeIsolated { AppLockCoverWindow.update(covered: true, isLocked: true, lock: lock) }
            }
            if when == "con la app oculta" {
                NotificationCenter.default.removeObserver(lockOnUnhide)
                AppLockCoverWindow.update(covered: true, isLocked: true, lock: lock)
                try await Task.sleep(for: .milliseconds(300))
            }
            let screen = ScreenWatch()
            NSApp.unhideWithoutActivation()
            try await Task.sleep(for: .milliseconds(1_000))
            let samples = screen.stop()
            NotificationCenter.default.removeObserver(lockOnUnhide)
            let cover = try XCTUnwrap(Self.lockWindow(), "\(when): no sale la pantalla de bloqueo")
            let allowed = Set(([cover] + Self.sheets(of: cover)).flatMap { [$0] + ($0.childWindows ?? []) }.map(\.windowNumber))
            let seen = samples.filter { !allowed.contains($0.number) && $0.alpha > 0 }
            XCTAssertEqual(seen.map(\.text), [], "\(when): bloqueada, al enseñar la app oculta se ve esto un instante")
            AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock)
            try await Task.sleep(for: .milliseconds(800))
            XCTAssertTrue(withForm.isVisible, "\(when): al desbloquear vuelve el formulario")
            XCTAssertEqual(shown.map(\.alphaValue), shown.map { _ in 1 }, "\(when): al desbloquear, alguna se queda transparente")
            XCTAssertTrue(form.hasChanges, "\(when): sigue lo escrito")
            form.leave()
            withForm.close()
            try await Task.sleep(for: .milliseconds(500))
        }
    }

    /// Con el bloqueo activado, oculta, cada ventana se queda transparente por si al enseñarla se bloquea; desactivado, no se
    /// toca. Ninguna se queda así: cada una, con su hoja, recupera justo la opacidad que tenía al enseñar la app sin bloquear
    /// (también si el bloqueo se desactiva con la app oculta), al desbloquear tras bloquearse dos veces seguidas, y aunque otra
    /// ventana se cierre mientras tanto.
    func testEnMacNingunaVentanaSeQuedaTransparenteAlOcultarYEnsenarLaApp() async throws {
        let withForm = NSWindow(contentViewController: NSHostingController(rootView: Color.clear.frame(width: 640, height: 480)
            .sheet(isPresented: .constant(true)) { Typed() }))
        withForm.makeKeyAndOrderFront(nil)
        withForm.alphaValue = 0.5
        let other = NSWindow(contentViewController: NSHostingController(rootView: Color.clear.frame(width: 320, height: 240)))
        other.isReleasedWhenClosed = false
        other.orderFront(nil)
        defer { withForm.close(); other.close() }
        try await Task.sleep(for: .milliseconds(1_500))
        let sheet = try XCTUnwrap(withForm.attachedSheet, "La prueba no ha abierto la hoja")
        func alphas() -> [CGFloat] { [withForm.alphaValue, sheet.alphaValue] }
        // Un modelo propio: el bloqueo se activa sin tocar el ajuste de la app, y la huella nunca se pide de verdad.
        var on = false
        let lock = AppLockModel(isEnabled: { on }, authenticate: { false })
        AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock)
        func hideAndShow(_ during: () -> Void = {}) async throws {
            NSApp.hide(nil)
            try await Task.sleep(for: .milliseconds(600))
            XCTAssertTrue(NSApp.isHidden, "La prueba no ha podido ocultar la app")
            during()
            NSApp.unhideWithoutActivation()
            try await Task.sleep(for: .milliseconds(600))
        }

        // Con el bloqueo desactivado, ocultar no cambia la opacidad de ninguna.
        try await hideAndShow { XCTAssertEqual(alphas(), [0.5, 1], "Sin el bloqueo, al ocultar cambia la opacidad") }
        XCTAssertEqual(alphas(), [0.5, 1])

        // Activado, sin bloquear al volver (no ha pasado el minuto), y aunque otra ventana se cierre oculta.
        on = true
        try await hideAndShow {
            XCTAssertEqual(alphas(), [0, 0], "Con el bloqueo, oculta, se quedan transparentes")
            other.close()
        }
        XCTAssertEqual(alphas(), [0.5, 1], "Al enseñar la app sin bloquear, alguna se queda transparente")
        XCTAssertTrue(withForm.isVisible && sheet.isVisible)

        // Activado al ocultar y desactivado al volver: cada una recupera la suya.
        try await hideAndShow { on = false }
        XCTAssertEqual(alphas(), [0.5, 1], "Desactivado con la app oculta, alguna se queda transparente")
        on = true

        // Se bloquea al enseñarla, se vuelve a ocultar bloqueada y se enseña otra vez: sigue sin verse nada.
        let lockOnUnhide = NotificationCenter.default.addObserver(forName: NSApplication.willUnhideNotification, object: nil,
                                                                  queue: nil) { _ in
            MainActor.assumeIsolated { AppLockCoverWindow.update(covered: true, isLocked: true, lock: lock) }
        }
        try await hideAndShow()
        NotificationCenter.default.removeObserver(lockOnUnhide)
        var unlocked = false
        defer { if !unlocked { AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock) } }
        XCTAssertNotNil(Self.lockWindow(), "se ha bloqueado")
        try await hideAndShow()
        XCTAssertNotNil(Self.lockWindow(), "sigue bloqueada")
        XCTAssertFalse(withForm.isVisible, "bloqueada, el formulario no se ve")
        AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock)
        unlocked = true
        try await Task.sleep(for: .milliseconds(600))
        XCTAssertTrue(withForm.isVisible && sheet.isVisible, "al desbloquear vuelve el formulario con su hoja")
        XCTAssertEqual(alphas(), [0.5, 1], "Al desbloquear, alguna se queda transparente")
    }

    /// ORC-543: con la app bloqueada, una ventana minimizada que se saca del Dock se vuelve a esconder. También si sale tapada
    /// (detrás de otra app o con la pantalla apagada, aquí fuera de la pantalla): que ahora no se vea no quiere decir que no se
    /// vaya a ver, porque se vería en cuanto se destapara. Ni durante la animación de salir del Dock (bloqueada, la minimizada
    /// está transparente) ni después; al desbloquear recupera su opacidad, también la que sigue minimizada, aunque se bloquee dos
    /// veces seguidas y aunque otra minimizada se cierre bloqueada (si se vuelve a abrir, no sale transparente). Lo mismo con su
    /// hoja, y con una que se minimiza ya bloqueada (como una restaurada minimizada al arrancar).
    func testEnMacBloqueadaUnaVentanaSacadaDelDockSeEsconde() async throws {
        func content() -> NSViewController { NSHostingController(rootView: Color.clear.frame(width: 640, height: 480)) }
        let covered = CoveredWindow(contentViewController: content())
        covered.setFrameOrigin(NSPoint(x: -20_000, y: -20_000))
        // La que sigue minimizada todo el tiempo.
        let stays = NSWindow(contentViewController: content())
        stays.styleMask.insert(.miniaturizable)
        stays.alphaValue = 0.5
        stays.makeKeyAndOrderFront(nil)
        defer { stays.close() }
        stays.miniaturize(nil)
        // La que se cierra bloqueada, sin soltarla, como una que se vuelve a abrir después.
        let closed = NSWindow(contentViewController: content())
        closed.styleMask.insert(.miniaturizable)
        closed.isReleasedWhenClosed = false
        closed.alphaValue = 0.5
        closed.makeKeyAndOrderFront(nil)
        defer { closed.close() }
        closed.miniaturize(nil)
        let cases: [(String, NSWindow)] = [("a la vista", NSWindow(contentViewController: content())), ("tapada", covered)]
        for (when, window) in cases {
            window.styleMask.insert(.miniaturizable)
            window.alphaValue = 0.5
            window.makeKeyAndOrderFront(nil)
            defer { window.close() }
            // Tapada, la hoja no puede tener el teclado: si lo tuviera, `didBecomeKey` escondería la ventana y la prueba no
            // dependería del arreglo de la que sale tapada (PR 237).
            let frame = NSRect(x: 0, y: 0, width: 320, height: 200)
            let sheet = window === covered
                ? KeylessWindow(contentRect: frame, styleMask: [.titled], backing: .buffered, defer: false)
                : NSWindow(contentRect: frame, styleMask: [.titled], backing: .buffered, defer: false)
            sheet.isReleasedWhenClosed = false
            sheet.alphaValue = 0.5
            window.beginSheet(sheet) { _ in }
            defer { window.endSheet(sheet) }
            try await Task.sleep(for: .milliseconds(500))
            XCTAssertTrue(window.attachedSheet === sheet, "\(when): la prueba no ha podido abrir la hoja")
            window.miniaturize(nil)
            try await Task.sleep(for: .milliseconds(1_200))
            XCTAssertTrue(window.isMiniaturized && stays.isMiniaturized, "\(when): la prueba no ha podido minimizar la ventana")
            let lock = AppLockModel.shared
            AppLockCoverWindow.update(covered: true, isLocked: true, lock: lock)
            var unlocked = false
            defer { if !unlocked { AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock) } }
            try await Task.sleep(for: .milliseconds(300))
            // Bloquearse otra vez ya bloqueada no cambia la opacidad que recuperará.
            AppLockCoverWindow.update(covered: true, isLocked: true, lock: lock)
            XCTAssertEqual([window.alphaValue, sheet.alphaValue, stays.alphaValue], [0, 0, 0],
                           "\(when): bloqueada, la minimizada o su hoja no está transparente")
            // Una que se minimiza ya bloqueada, sin haberse visto.
            let late = NSWindow(contentViewController: content())
            late.styleMask.insert(.miniaturizable)
            late.isReleasedWhenClosed = false
            late.alphaValue = 0.5
            defer { late.close() }
            if window !== covered {
                XCTAssertTrue(closed.isMiniaturized && closed.alphaValue == 0, "bloqueada, la que se va a cerrar no está transparente")
                closed.close()
                late.miniaturize(nil)
                try await Task.sleep(for: .milliseconds(1_200))
                XCTAssertTrue(late.isMiniaturized, "la prueba no ha podido minimizar una ventana bloqueada")
                XCTAssertEqual(late.alphaValue, 0, "bloqueada, la que se minimiza después no está transparente")
            }
            let screen = ScreenWatch()
            window.deminiaturize(nil)
            try await Task.sleep(for: .milliseconds(1_500))
            let samples = screen.stop()
            let seen = samples.filter { [window.windowNumber, sheet.windowNumber].contains($0.number) && $0.alpha > 0 }
            XCTAssertEqual(seen.map(\.text), [], "\(when): bloqueada, al sacarla del Dock se ve esto un instante")
            // Sin ninguna muestra de la ventana, no se sabe si se ha visto (no es lo mismo que verla con opacidad 0). Con la
            // pantalla encendida y la sesión abierta tiene que haberlas; apagada o bloqueada puede que no, y solo vale lo de arriba.
            if !samples.contains(where: { $0.number == window.windowNumber }) {
                if Self.screenIsOn() {
                    XCTFail("\(when): el servidor de ventanas no ha dado ninguna muestra de la ventana al sacarla del Dock")
                } else {
                    print("\(when): pantalla apagada o sesión bloqueada; sin muestras de la ventana, solo se comprueba su opacidad")
                }
            }
            if !samples.contains(where: { $0.number == sheet.windowNumber }) {
                print("\(when): sin muestras de la hoja al sacar la ventana del Dock; solo se comprueba su opacidad")
            }
            XCTAssertEqual([window.alphaValue, sheet.alphaValue], [0, 0], "\(when): bloqueada, fuera del Dock, no siguen transparentes")
            if window === covered {
                XCTAssertFalse(window.isMiniaturized || window.occlusionState.contains(.visible),
                               "tapada: la prueba no ha podido sacarla del Dock tapada")
            }
            XCTAssertFalse(window.isVisible || Self.onScreen(window),
                           "\(when): bloqueada, la ventana sacada del Dock se ve. \(Self.windows(window))")
            XCTAssertNotNil(Self.lockWindow(), "\(when): sigue bloqueada")
            AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock)
            unlocked = true
            try await Task.sleep(for: .milliseconds(800))
            XCTAssertTrue(window.isVisible, "\(when): al desbloquear vuelve")
            XCTAssertEqual([window.alphaValue, sheet.alphaValue, stays.alphaValue, closed.alphaValue], [0.5, 0.5, 0.5, 0.5],
                           "\(when): al desbloquear, alguna se queda transparente")
            if window !== covered { XCTAssertEqual(late.alphaValue, 0.5, "al desbloquear, la minimizada bloqueada sigue transparente") }
            XCTAssertTrue(stays.isMiniaturized, "\(when): al desbloquear, la que seguía minimizada sale del Dock")
        }
    }

    /// La tanda del Mac, pasos 3 y 11b: el cuadro contestado se va de la pantalla, también para el servidor de ventanas, y ⌘Q otra
    /// vez saca uno solo. Desbloqueada y bloqueada.
    func testEnMacUnCuadroContestadoSeVaDeLaPantalla() async throws {
        let withForm = NSWindow(contentViewController: NSHostingController(rootView: Color.clear.frame(width: 640, height: 480)
            .sheet(isPresented: .constant(true)) { Typed() }))
        withForm.makeKeyAndOrderFront(nil)
        defer { withForm.close() }
        try await Task.sleep(for: .milliseconds(1_500))
        let form = try XCTUnwrap(LeaveGuard.app.forms.last { $0.now == ["Algo escrito"] })
        form.update(["Algo escrito y cambiado"])
        defer { form.leave() }
        let lock = AppLockModel.shared
        var locked = false
        defer { if locked { AppLockCoverWindow.update(covered: false, isLocked: false, lock: lock) } }
        let quit = QuitDelegate()
        quit.terminate = { _ in }
        var answered: [NSWindow] = []
        for step in ["desbloqueada", "desbloqueada otra vez", "bloqueada", "bloqueada otra vez"] {
            if step == "bloqueada" {
                AppLockCoverWindow.update(covered: true, isLocked: true, lock: lock)
                locked = true
                try await Task.sleep(for: .milliseconds(300))
            }
            _ = quit.applicationShouldTerminate(NSApplication.shared)
            try await Task.sleep(for: .milliseconds(800))
            let shown = NSApp.windows.filter { $0.isVisible && Self.asks($0) }
            XCTAssertEqual(shown.count, 1, "\(step): un cuadro y solo uno. \(Self.windows(withForm))")
            XCTAssertEqual(answered.filter(Self.onScreen).count, 0, "\(step): un cuadro ya contestado sigue en pantalla")
            let alert = try XCTUnwrap(shown.first, step)
            Self.buttons(in: alert.contentView).first { $0.title == "Seguir aquí" }?.performClick(nil)
            try await Task.sleep(for: .milliseconds(800))
            answered.append(alert)
            XCTAssertFalse(alert.isVisible || Self.onScreen(alert), "\(step): el cuadro contestado sigue en pantalla. \(Self.windows(withForm))")
            XCTAssertEqual(Self.ghosts(), [], "\(step): queda en pantalla algo que no se ve. \(Self.windows(withForm))")
            XCTAssertTrue(form.hasChanges, "\(step): sigue lo escrito")
        }
    }

    /// Las ventanas de la app con contenido que se ven: las que pueden ser la principal. Las hojas y las hijas van con la suya; los
    /// paneles (los cuadros) no cuentan.
    private static func contentWindows() -> [NSWindow] {
        NSApp.windows.filter { $0.isVisible && $0.canBecomeMain && $0.sheetParent == nil && $0.parent == nil }
    }

    /// Lo que el servidor de ventanas tiene en pantalla y AppKit da por escondido (en la tanda, rectángulos grises del tamaño del
    /// cuadro delante de la ventana de bloqueo), o un cristal de cuadro sin su cuadro.
    private static func ghosts() -> [String] {
        let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly], kCGNullWindowID) as? [[String: Any]] ?? []
        let numbers = Set(list.compactMap { $0[kCGWindowNumber as String] as? Int })
        let alertShown = NSApp.windows.contains { $0.isVisible && asks($0) }
        return NSApp.windows.filter { window in
            numbers.contains(window.windowNumber)
                && (!window.isVisible || !alertShown && "\(type(of: window))".contains("Glass"))
        }.map { "\(type(of: $0))" }
    }

    /// La pantalla principal encendida y la sesión en la pantalla y sin bloquear: solo así el servidor de ventanas da muestras
    /// de lo que se ve.
    private static func screenIsOn() -> Bool {
        let session = CGSessionCopyCurrentDictionary() as? [String: Any]
        return CGDisplayIsAsleep(CGMainDisplayID()) == 0 && session?[kCGSessionOnConsoleKey] as? Bool == true
            && session?["CGSSessionScreenIsLocked"] as? Bool != true
    }

    /// En pantalla para el servidor de ventanas, diga lo que diga AppKit.
    private static func onScreen(_ window: NSWindow) -> Bool {
        let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly], kCGNullWindowID) as? [[String: Any]] ?? []
        return list.contains { ($0[kCGWindowNumber as String] as? Int) == window.windowNumber }
    }

    /// La ventana de bloqueo (`AppLockCoverWindow`), a la vista.
    private static func lockWindow() -> NSWindow? {
        NSApp.windows.first { window in
            window.isVisible && window.contentView.map { "\(type(of: $0))".contains("AppLockCover") } == true
        }
    }

    private static func buttons(in view: NSView?) -> [NSButton] {
        guard let view else { return [] }
        return ((view as? NSButton).map { [$0] } ?? []) + view.subviews.flatMap { buttons(in: $0) }
    }

    /// Las hojas de la ventana, de abajo arriba.
    private static func sheets(of window: NSWindow) -> [NSWindow] {
        var chain: [NSWindow] = [], next = window.attachedSheet
        while let sheet = next {
            chain.append(sheet)
            next = sheet.attachedSheet
        }
        return chain
    }

    /// Qué ventanas hay, para saber dónde ha salido el cuadro si no sale donde debe.
    private static func windows(_ window: NSWindow) -> String {
        func name(_ window: NSWindow?) -> String {
            guard let window else { return "ninguna" }
            return "\(type(of: window))(\(window.isVisible ? "visible" : "oculta")\(asks(window) ? ", cuadro" : "")\(window.sheetParent == nil ? "" : ", hoja"))"
        }
        return "Clave: \(name(NSApp.keyWindow)). Hojas de la prueba: \(sheets(of: window).map(name)). Todas: \(NSApp.windows.map(name))."
    }

    /// Es el cuadro «¿Salir sin guardar?».
    private static func asks(_ window: NSWindow) -> Bool { texts(in: window.contentView).contains("¿Salir sin guardar?") }

    private static func texts(in view: NSView?) -> [String] {
        guard let view else { return [] }
        return ((view as? NSTextField).map { [$0.stringValue] } ?? []) + view.subviews.flatMap { texts(in: $0) }
    }
    #endif

    // MARK: Leído en el código

    private static let sources = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("Sources")

    private static func source(_ name: String) throws -> String {
        try String(contentsOf: sources.appendingPathComponent(name), encoding: .utf8)
    }

    /// Cada salida pasa por `LeaveGuard`: «Cancelar», la X de las hojas, «Cerrar», las pestañas, la barra lateral, los atajos, los
    /// enlaces y ⌘Q.
    func testCadaFormaDeSalirPasaPorElMismoSitio() throws {
        XCTAssertTrue(try Self.source("Components.swift").contains("ToolbarItem(placement: .cancellationAction) { CancelButton(action: cancel) }"),
                      "«Cancelar» de la barra común")
        XCTAssertTrue(try Self.source("PanelSheets.swift").contains(#"Button("Cerrar", systemImage: "xmark") { leave { dismiss() } }"#),
                      "la X de las hojas, que también es Esc en Mac")
        let root = try Self.source("RootView.swift")
        XCTAssertTrue(root.contains("LeaveGuard.app.leaveAll { open(action) }"), "Atajos, Siri y savethemoney://nuevo-gasto")
        XCTAssertTrue(root.contains("Sidebar(selection: leavingSelection)"), "la barra lateral de Mac")
        XCTAssertTrue(root.contains("LeaveGuard.app.leaveAll { selection = section }"), "otra sección")
        XCTAssertTrue(root.contains("LeaveGuard.app.leaveAll {\n            if section == selection"), "otra pestaña del iPhone")
        XCTAssertTrue(root.contains("unguardedActions.leavingForms(.app)"), "los menús de Mac")
        XCTAssertTrue(root.contains(#"Button("Cerrar") { LeaveGuard.app.leaveAll { importingCSV = false } }"#), "«Cerrar» de Importar CSV")
        let app = try Self.source("SaveTheMoneyApp.swift")
        XCTAssertTrue(app.contains("LeaveGuard.app.leaveAll { session.handle(url: url) }"), "un enlace")
        XCTAssertTrue(app.contains("LeaveGuard.app.leaveAll { [terminate] in"), "⌘Q")
        XCTAssertTrue(try Self.source("LeaveGuard.swift").contains(".onExitCommand { LeaveGuard.app.leave(form) { dismiss() } }"), "Esc en Mac")
    }

    /// Ningún «Cancelar» cierra sin preguntar.
    func testNingunCancelarCierraSinPreguntar() throws {
        for file in try FileManager.default.contentsOfDirectory(atPath: Self.sources.path) where file.hasSuffix(".swift") {
            // `CancelButton` ya pregunta.
            let text = try Self.source(file).replacingOccurrences(of: "CancelButton {", with: "")
            XCTAssertFalse(text.contains(#"Button("Cancelar") { dismiss() }"#), file)
            XCTAssertFalse(text.contains(#"Button { dismiss() } label: { WholeWordsText("Cancelar") }"#) && file != "PanelForms.swift", file)
        }
    }

    /// Cada formulario y lo que recuerda sin ser un campo: si se guarda, si trabaja, su id o qué hay abierto encima.
    private static let forms: [String: Set<String>] = [
        "AIKeyView": ["isShown", "checking"],
        "AIGrantView": ["issue"],
        "AIPersonView": ["issue", "confirmingRevoke"],
        "BalanceAdjustmentView": ["debtFit", "minusApplied"],
        "AccountFormView": ["newAccountId", "confirmingDelete", "debtFit", "minusApplied"],
        "BudgetFormView": [],
        "BulkEditView": [],
        "BuyCard": ["tradeId"],
        "CardPaymentFormView": ["transferId"],
        "CardTermsFormView": ["seenVersion"],
        "CategoryFormView": ["newCategoryId", "confirmingDelete"],
        "ChangePasswordView": ["triedToSubmit"],
        "CircleFormView": ["step", "isDateOpen", "newId", "issue"],
        "CircleContributionView": ["typed", "picked", "isDateOpen", "newId"],
        "CircleNoteView": [],
        "CreditScoreFormView": [],
        "CSVImportView": ["choosingFile", "table", "fileText", "createdSeries", "seriesIds", "isImporting", "addingAccount",
                          "usedSavedFormat", "loadTask", "rows", "notCreated", "createdWithAI"],
        "DeferPurchaseView": [],
        "GoalFormView": ["newGoalId", "confirmingDelete"],
        "ContributionFormView": ["contributionId"],
        "HoldingFormView": ["newHoldingId", "confirmingDelete"],
        "HouseholdView": ["renaming", "newName", "renameForm", "confirmingLeave", "promoting", "removing", "shownInvite", "isSaving"],
        "RecordPriceView": [],
        "SellView": ["tradeId"],
        "LoanFormView": ["openDate", "newId", "issue"],
        "LoanDateView": ["picked"],
        "MovementFormView": ["newMovementId", "autoCategory", "similar", "confirmingTransferDelete", "openPayment"],
        "NewPanelView": ["id", "isTouched"],
        "RenamePanelSheet": [],
        "ConfirmChargeView": [],
        "PayScheduleView": [],
        "ExtraBudgetFormView": ["confirmingDelete"],
        "PlanFormView": ["newPlanId", "confirmingDelete"],
        "RecurringFormView": ["stored", "newSeriesId", "confirmingDelete"],
        "TransferFormView": ["transferId"]
    ]

    /// Lo que nunca es un campo: el error y si está trabajando.
    private static let neverFields: Set<String> = ["error", "isWorking"]

    /// Se escribe, pero no hay nada que guardar, o lo que se toca se guarda al tocarlo.
    private static let noSave: Set<String> = [
        "DeleteAccountView",  // la contraseña que confirma el borrado
        "ResetHouseholdView",  // la palabra que confirma el borrado
        "DeletePanelSheet", "BuyPickerView", "ColorsView", "InviteSheet", "QRCameraSheet", "CircleView",
        "PanelSheet", "WidgetSheet", "DestinationSheet", "AddWidgetSheet"
    ]

    private struct Form {
        let name: String
        let text: String
        var states: [String] {
            text.matches(of: #/@State (?:private )?var (\w+)/#).map { String($0.output.1) }
        }
        var watched: String? {
            text.firstMatch(of: #/\.asksBeforeLeaving\(([^()]*(?:\([^()]*\)[^()]*)*)\)/#).map { String($0.output.1) }
        }
    }

    private static func views() throws -> [Form] {
        try FileManager.default.contentsOfDirectory(atPath: sources.path).filter { $0.hasSuffix(".swift") }.flatMap { file -> [Form] in
            let text = try source(file)
            let starts = text.matches(of: #/(?m)^(?:private |fileprivate )?struct (\w+)[^{\n]*: View/#)
            return starts.enumerated().map { index, match in
                let end = index + 1 < starts.count ? starts[index + 1].range.lowerBound : text.endIndex
                return Form(name: String(match.output.1), text: String(text[match.range.lowerBound..<end]))
            }
        }
    }

    func testLaListaTieneTodosLosFormularios() throws {
        let watching = try Self.views().filter { $0.watched != nil }.map(\.name).sorted()
        XCTAssertEqual(watching, Self.forms.keys.sorted())
    }

    /// Un formulario nuevo, con algo que se escribe y se cierra, va en la lista.
    func testNingunFormularioSeQuedaFuera() throws {
        let left = try Self.views().filter { view in
            view.watched == nil && !Self.noSave.contains(view.name) && view.text.contains(#"\.dismiss"#)
                && view.text.contains(#/TextField|AmountField\(|SecureField|DatePicker|Toggle\(|Picker\(/#)
        }.map(\.name)
        XCTAssertEqual(left, [], "sin `asksBeforeLeaving`")
    }

    /// Cada campo que recuerda el formulario está en `asksBeforeLeaving`, salvo lo que no es un campo.
    func testCadaFormularioMiraTodosSusCampos() throws {
        for view in try Self.views() {
            guard let watched = view.watched else { continue }
            let unwatched = Set(view.states.filter { state in
                watched.range(of: "\\b\(state)\\b", options: .regularExpression) == nil && !Self.neverFields.contains(state)
            })
            XCTAssertEqual(unwatched, Self.forms[view.name], view.name)
        }
    }
}

/// Un formulario que rellena un campo al abrirse, como los `fill` de los de la app.
private struct Filling: View {
    @State private var text = ""
    var body: some View {
        TextField("Campo", text: $text)
            .onAppear { text = "Rellenado al abrir" }
            .asksBeforeLeaving(text)
    }
}

/// Un formulario en una hoja, con algo escrito nada más abrirse.
private struct Typed: View {
    @State private var text = ""
    var body: some View {
        NavigationStack { TextField("Campo", text: $text) }
            .asksBeforeLeaving(text)
            .task {
                try? await Task.sleep(for: .milliseconds(100))
                text = "Algo escrito"
            }
    }
}

#if os(iOS)
/// Un formulario abierto dentro de otra pantalla. Escribe algo al recibir `type`.
private struct PushedForm: View {
    static let type = Notification.Name("PushedForm.type")
    @State private var path = [1]
    @State private var text = "En una pantalla"
    var body: some View {
        NavigationStack(path: $path) {
            Color.clear.navigationDestination(for: Int.self) { _ in
                TextField("Campo", text: $text)
                    .asksBeforeLeaving(text, pushed: true)
                    .onReceive(NotificationCenter.default.publisher(for: Self.type)) { _ in text += " y cambiado" }
            }
        }
    }
}

/// Un dedo a `x` puntos del borde izquierdo.
private final class TouchAt: UITouch {
    private let x: CGFloat
    init(_ x: CGFloat) { self.x = x }
    override func location(in view: UIView?) -> CGPoint { CGPoint(x: x, y: 300) }
}

/// Un arrastre que acaba de empezar, a esa velocidad.
private final class MovingPan: UIPanGestureRecognizer {
    private let speed: CGPoint
    init(_ x: CGFloat, _ y: CGFloat) {
        speed = CGPoint(x: x, y: y)
        super.init(target: nil, action: nil)
    }
    override var state: UIGestureRecognizer.State { get { .began } set {} }
    override func velocity(in view: UIView?) -> CGPoint { speed }
}
#endif

/// Un formulario con algo escrito y, encima, otra hoja: `top`.
private struct TypedUnder: View {
    let top: AnyView
    @State private var text = ""
    @State private var covered = false
    var body: some View {
        NavigationStack { TextField("Campo", text: $text) }
            .asksBeforeLeaving(text)
            .sheet(isPresented: $covered) { top }
            .task {
                try? await Task.sleep(for: .milliseconds(100))
                text = "Escrito debajo"
                try? await Task.sleep(for: .milliseconds(200))
                covered = true
            }
    }
}

#if os(macOS)
/// Una hoja que se cierra sola al recibir `close`, como la del pago si se cierra con el cuadro encima.
private struct ClosesOnSignal: View {
    static let close = Notification.Name("SalirSinGuardarTests.cierraLaHojaDeEncima")
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        Text("Otra hoja").frame(width: 320, height: 200)
            .onReceive(NotificationCenter.default.publisher(for: Self.close)) { _ in dismiss() }
    }
}
#endif

/// Un formulario sin nada escrito.
private struct Clean: View {
    @State private var text = ""
    var body: some View { NavigationStack { TextField("Otro", text: $text) }.asksBeforeLeaving(text) }
}

#if os(macOS)
/// Una ventana que no puede tener el teclado (una hoja que no esconde nada al recibirlo).
private final class KeylessWindow: NSWindow {
    override var canBecomeKey: Bool { false }
}

/// Una ventana tapada: fuera de la pantalla (AppKit no la recoloca dentro) y sin poder tener el teclado, así que solo la
/// esconde el aviso de que sale del Dock, como a una que sale detrás de otra app o con la pantalla apagada.
private final class CoveredWindow: NSWindow {
    override func constrainFrameRect(_ frameRect: NSRect, to screen: NSScreen?) -> NSRect { frameRect }
    override var canBecomeKey: Bool { false }
}

/// Lo que el servidor de ventanas tiene en pantalla de esta app, con su opacidad, cada 2 ms en otro hilo hasta `stop()`.
/// Una ventana con opacidad mayor que 0 se ve, aunque AppKit ya la dé por escondida (al desvanecerse).
private final class ScreenWatch: @unchecked Sendable {
    struct Sample { let number: Int; let alpha: Double; let text: String }
    private let lock = NSLock()
    private var samples: [Sample] = []
    private var running = true

    init() {
        let pid = Int(ProcessInfo.processInfo.processIdentifier)
        Thread.detachNewThread { [self] in
            while lock.withLock({ running }) {
                let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly], kCGNullWindowID) as? [[String: Any]] ?? []
                let now = list.filter { ($0[kCGWindowOwnerPID as String] as? Int) == pid }.map { info -> Sample in
                    let bounds = info[kCGWindowBounds as String] as? [String: Any] ?? [:]
                    let alpha = info[kCGWindowAlpha as String] as? Double ?? 1
                    let size = "\(bounds["Width"] ?? "?")x\(bounds["Height"] ?? "?")"
                    return Sample(number: info[kCGWindowNumber as String] as? Int ?? 0, alpha: alpha,
                                  text: "\(size) opacidad \(String(format: "%.2f", alpha))")
                }
                lock.withLock { samples += now }
                usleep(2_000)
            }
        }
    }

    func stop() -> [Sample] {
        lock.withLock {
            running = false
            // Una vez por ventana y tamaño y opacidad, para que el mensaje se lea.
            var seen = Set<String>()
            return samples.filter { seen.insert("\($0.number) \($0.text)").inserted }
        }
    }
}
#endif
