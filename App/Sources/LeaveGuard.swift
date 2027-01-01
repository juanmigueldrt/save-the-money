import SwiftUI
import Observation
import STMCore

/// Lo escrito en un formulario comparado con lo que había al abrirlo (ORC-466). Como `Cambios` en Android (`ui/SinGuardar.kt`).
@Observable
@MainActor
final class FormChanges {
    /// Los campos al abrirlo, ya rellenos con lo que pone la app sola. Nulo hasta que termina de abrirse.
    private(set) var opened: [String]?
    private(set) var now: [String] = []
    /// Ya está guardado (el ✓ del botón) mientras se cierra.
    var isSaved = false
    /// Se ha elegido «Salir»: lo escrito ya no cuenta.
    private(set) var isLeft = false
    /// Cómo se cierra: su hoja, o volver atrás si está dentro de una pantalla. Nulo si no se puede cerrar solo.
    var close: (() -> Void)?
    #if os(macOS)
    /// La ventana en la que está: con varias abiertas, el cuadro sale en la suya y no en la de delante.
    @ObservationIgnored weak var window: NSWindow?
    #endif

    init() {}

    /// Ya abierto con estos campos: para un cuadro que lleva él mismo sus campos.
    init(opening fields: [String]) {
        opened = fields
        now = fields
    }

    /// Hay algo distinto de como se abrió y sin guardar.
    var hasChanges: Bool { !isLeft && !isSaved && opened.map { $0 != now } == true }

    /// Los campos como texto. Los espacios de los lados no cuentan, y vacío es lo mismo que nada.
    nonisolated static func snapshot(_ fields: [Any?]) -> [String] {
        fields.map { field in
            guard let field else { return "" }
            return text(field)
        }
    }

    /// Un conjunto o un diccionario no tienen orden: se ordena. En un diccionario, una entrada vacía es lo mismo que ninguna.
    private nonisolated static func text(_ value: Any) -> String {
        let mirror = Mirror(reflecting: value)
        switch mirror.displayStyle {
        case .set:
            return mirror.children.map { text($0.value) }.sorted().joined(separator: "|")
        case .dictionary:
            return mirror.children.compactMap { entry -> String? in
                let pair = Mirror(reflecting: entry.value).children.map { text($0.value) }
                guard pair.count == 2, !pair[1].isEmpty else { return nil }
                return pair[0] + "=" + pair[1]
            }.sorted().joined(separator: "|")
        case .optional:
            return mirror.children.first.map { text($0.value) } ?? ""
        default:
            if let amount = value as? FormAmount { return amount.compared }
            return String(describing: value).trimmingCharacters(in: .whitespacesAndNewlines)
        }
    }

    func update(_ fields: [String]) {
        if fields != now { isLeft = false }
        now = fields
    }

    /// Lo que hay ahora es como se abrió.
    func open() {
        if opened == nil { opened = now }
    }

    func leave() { isLeft = true }
}

/// Un campo de importe en `asksBeforeLeaving`: escrito de otra forma es el mismo, «300» y «300,00». Solo los importes: en un nombre
/// o una nota, «2024» y «2.024» son distintos. `blankIsZero`: el formulario guarda vacío como 0, así que «0» y vacío también son
/// lo mismo; si no, vacío es «sin importe» y es otra cosa.
struct FormAmount {
    let text: String
    var blankIsZero = false

    init(_ text: String, blankIsZero: Bool = false) {
        self.text = text
        self.blankIsZero = blankIsZero
    }

    fileprivate var compared: String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return blankIsZero ? "importe:0" : "" }
        return Money(entered: trimmed).map { "importe:\($0.minor)" } ?? trimmed
    }
}

/// Pregunta «¿Salir sin guardar?» antes de salir de un formulario con algo sin guardar. Es el único sitio que lo decide: por aquí
/// pasan «Cancelar», bajar la hoja, Esc, ⌘W y ⌘Q, cambiar de sección o de pestaña y los enlaces. Cada formulario solo dice qué
/// campos tiene, con `asksBeforeLeaving`. Uno para toda la app, como `SinGuardar` en Android.
@Observable
@MainActor
final class LeaveGuard {
    static let app = LeaveGuard()

    struct Question {
        /// Cada vez que se pregunta es otra, aunque sea el mismo formulario: en Mac, un cuadro que ya no se ve vuelve a salir.
        fileprivate(set) var id = UUID()
        /// El formulario que enseña el cuadro: el último abierto de los que tienen cambios.
        let form: FormChanges
        let leave: () -> Void
        /// Sale de todos, no solo de este.
        let all: Bool
        /// Lo que hace «Seguir aquí», además de cerrar el cuadro.
        var stay: (() -> Void)?
    }

    /// Los formularios a la vista, en el orden en que se abrieron.
    private(set) var forms: [FormChanges] = []
    private(set) var question: Question?
    /// Lo que espera a que se cierre la hoja para no presentarse encima mientras se va.
    var closingDelay: Duration = .milliseconds(450)

    var hasChanges: Bool { forms.contains { $0.hasChanges } }

    func add(_ form: FormChanges) {
        if !forms.contains(where: { $0 === form }) { forms.append(form) }
    }

    func remove(_ form: FormChanges) {
        forms.removeAll { $0 === form }
        if question?.form === form { question = nil }
    }

    /// Salir de un formulario: «Cancelar», bajar la hoja, Esc, volver atrás. Sin cambios, sale ya.
    func leave(_ form: FormChanges?, then leave: @escaping () -> Void, stay: (() -> Void)? = nil) {
        guard let form, form.hasChanges else { question = nil; return leave() }
        question = Question(form: form, leave: leave, all: false, stay: stay)
    }

    /// Ir a otra parte de la app (otra sección o pestaña, un enlace, un atajo, ⌘Q): cierra los formularios abiertos antes de
    /// hacer `leave`, preguntando si se pierde algo.
    func leaveAll(then leave: @escaping () -> Void) {
        guard let top = forms.last(where: \.hasChanges) else { question = nil; return leave() }
        question = Question(form: top, leave: leave, all: true)
    }

    /// Vuelve a enseñar el cuadro si hay pregunta: en Mac, al quitar la pantalla de bloqueo, el que salió en ella se fue con ella.
    func askAgain() {
        question?.id = UUID()
    }

    #if os(macOS)
    /// Quita el cuadro a la vista sin contestarlo: la pregunta sigue, y `askAgain` lo vuelve a sacar.
    func hideQuestion() {
        TopLeaveAlert.hideShown()
    }
    #endif

    /// «Seguir aquí».
    func stay() {
        let stay = question?.stay
        question = nil
        stay?()
    }

    /// «Salir».
    func accept() {
        guard let question else { return }
        self.question = nil
        guard question.all else {
            question.form.leave()
            return question.leave()
        }
        let open = forms
        open.forEach { $0.leave() }
        let closing = open.compactMap(\.close)
        closing.forEach { $0() }
        // Lo que viene después (otra hoja, el cuadro de un enlace) no se puede presentar mientras la de antes se va.
        if closing.isEmpty {
            question.leave()
        } else {
            let delay = closingDelay
            Task { @MainActor in
                try? await Task.sleep(for: delay)
                question.leave()
            }
        }
    }
}

/// Cómo sale un formulario: lo usan «Cancelar» y los botones que cierran. Fuera de un formulario, sale sin más.
struct LeaveAction {
    fileprivate var form: FormChanges?

    @MainActor
    func callAsFunction(_ leave: @escaping () -> Void) {
        LeaveGuard.app.leave(form, then: leave)
    }
}

extension EnvironmentValues {
    @Entry var leave = LeaveAction()
}

/// «Cancelar» de los formularios: pregunta antes si se pierde algo.
struct CancelButton<Label: View>: View {
    let action: () -> Void
    @ViewBuilder let label: Label
    @Environment(\.leave) private var leave

    var body: some View {
        Button { leave(action) } label: { label }
    }
}

extension CancelButton where Label == Text {
    init(action: @escaping () -> Void) {
        self.init(action: action) { Text("Cancelar") }
    }
}

extension View {
    /// Pregunta «¿Salir sin guardar?» si se sale con algo distinto de como se abrió (ORC-466). Va en la vista de fuera del
    /// formulario, con todos sus campos: lo comprueba `SalirSinGuardarTests`. `saved` es el ✓ del botón mientras se cierra.
    /// `pushed`, si se abre dentro de una pantalla y no en una hoja: entonces la flecha de volver también pregunta.
    func asksBeforeLeaving(_ fields: Any?..., saved: Bool = false, pushed: Bool = false) -> some View {
        modifier(AsksBeforeLeaving(fields: FormChanges.snapshot(fields), saved: saved, pushed: pushed))
    }

    /// El cuadro «¿Salir sin guardar?» del formulario `form`, si es a él a quien se pregunta.
    func leaveQuestion(for form: FormChanges) -> some View {
        modifier(LeaveQuestion(form: form))
    }
}

private struct AsksBeforeLeaving: ViewModifier {
    let fields: [String]
    let saved: Bool
    let pushed: Bool

    @State private var form = FormChanges()
    @Environment(\.dismiss) private var dismiss
    @Environment(\.isPresented) private var isPresented

    func body(content: Content) -> some View {
        content
            .environment(\.leave, LeaveAction(form: form))
            .onChange(of: fields, initial: true) { form.update(fields) }
            .onChange(of: saved, initial: true) { form.isSaved = saved }
            .onAppear {
                form.close = { dismiss() }
                LeaveGuard.app.add(form)
                // Después de lo que rellena la app sola al abrir (los `fill` de cada formulario, en su `onAppear`).
                DispatchQueue.main.async { DispatchQueue.main.async { form.open() } }
            }
            .onDisappear { LeaveGuard.app.remove(form) }
            // Mientras hay algo escrito, la hoja no baja con el gesto: lo intenta y pregunta.
            .interactiveDismissDisabled(form.hasChanges)
            // Volver atrás no se puede parar: con algo escrito, la flecha es otra que pregunta antes.
            .navigationBarBackButtonHidden(pushed && form.hasChanges)
            .toolbar {
                if pushed, form.hasChanges {
                    ToolbarItem(placement: .navigation) {
                        Button { LeaveGuard.app.leave(form) { dismiss() } } label: { Image(systemName: "chevron.backward").fontWeight(.semibold) }
                            .accessibilityLabel("Atrás")
                    }
                }
            }
            #if os(iOS)
            .background(SheetDismissAttempt { LeaveGuard.app.leave(form) { dismiss() } })
            // Sin la flecha del sistema tampoco va el gesto de deslizar para volver: lo intenta y pregunta, como la flecha.
            .background {
                if pushed { PopGestureAttempt(asks: form.hasChanges) { LeaveGuard.app.leave(form) { dismiss() } } }
            }
            #else
            .onExitCommand { LeaveGuard.app.leave(form) { dismiss() } }
            // Con una hoja abierta, macOS desactiva «Cerrar» (⌘W): la hoja lo atiende y pregunta antes.
            .background {
                if isPresented, !pushed {
                    Button("Cerrar") { LeaveGuard.app.leave(form) { dismiss() } }
                        .keyboardShortcut("w")
                        .opacity(0)
                        .accessibilityHidden(true)
                }
            }
            #endif
            .leaveQuestion(for: form)
    }
}

private struct LeaveQuestion: ViewModifier {
    let form: FormChanges
    private let guardian = LeaveGuard.app

    func body(content: Content) -> some View {
        #if os(macOS)
        // En Mac, el cuadro de SwiftUI cuelga de la ventana del formulario, y si encima hay otra hoja (la del pago sobre su
        // movimiento) no sale hasta que se cierra. Sale en la de más arriba.
        content
            .background(FormWindow(form: form))
            .onChange(of: guardian.question.flatMap { $0.form === form ? $0.id : nil }, initial: true) { _, asks in
                if asks != nil { TopLeaveAlert.show(for: form, guardian) } else { TopLeaveAlert.hide(for: form) }
            }
            .onDisappear { TopLeaveAlert.hide(for: form) }
        #else
        content.alert("¿Salir sin guardar?",
                      isPresented: Binding(get: { guardian.question?.form === form }, set: { _ in })) {
            Button("Seguir aquí", role: .cancel) { guardian.stay() }
            Button("Salir", role: .destructive) { guardian.accept() }
        } message: {
            Text("Se pierde lo que no has guardado.")
        }
        #endif
    }
}

#if os(macOS)
import AppKit

/// «¿Salir sin guardar?» en la hoja de más arriba de la ventana, aunque lo pregunte un formulario de debajo.
@MainActor
private enum TopLeaveAlert {
    private struct Shown {
        let form: FormChanges
        let alert: NSAlert
        let monitor: Any?
    }

    private static var shown: Shown?

    static func show(for form: FormChanges, _ guardian: LeaveGuard) {
        // Más de un minuto fuera: se bloquea ya, antes de traer nada delante, y no al activarse.
        AppLockCoverWindow.lockIfDue()
        // Con la app detrás (salir desde el Dock) el cuadro no se vería.
        if !NSApp.isActive { NSApp.activate() }
        let cover = AppLockCoverWindow.cover
        // Uno que se escondió con su ventana (al bloquearse la app, o al irse la pantalla de bloqueo) no cuenta: sale otro.
        if let current = shown, current.form === form, current.alert.window.isVisible {
            if cover == nil { bringFront(root(of: current.alert.window)) }
            return
        }
        hide(for: shown?.form)
        var window: NSWindow
        if let cover {
            // Bloqueada: el cuadro sale en la pantalla de bloqueo, y el formulario no se enseña ni un instante.
            window = cover
        } else {
            guard let found = form.window ?? NSApp.keyWindow ?? NSApp.orderedWindows.first(where: \.isVisible) else { return }
            window = root(of: found)
            bringFront(window)
            while let sheet = window.attachedSheet { window = sheet }
        }
        let alert = NSAlert()
        alert.messageText = String(localized: "¿Salir sin guardar?")
        alert.informativeText = String(localized: "Se pierde lo que no has guardado.")
        // Intro elige «Seguir aquí»: lo que no se puede deshacer se elige a propósito.
        let stay = alert.addButton(withTitle: String(localized: "Seguir aquí"))
        let leave = alert.addButton(withTitle: String(localized: "Salir"))
        leave.hasDestructiveAction = true
        // Esc también es «Seguir aquí», como el botón de cancelar del cuadro de SwiftUI.
        let monitor = NSEvent.addLocalMonitorForEvents(matching: .keyDown) { event in
            guard event.keyCode == 53, event.window === alert.window else { return event }
            stay.performClick(nil)
            return nil
        }
        shown = Shown(form: form, alert: alert, monitor: monitor)
        alert.beginSheetModal(for: window) { response in
            guard shown?.alert === alert else { return }
            finish()
            // Solo «Salir» sale. Si el cuadro se cierra por otra cosa, lo escrito se queda.
            if response == .alertSecondButtonReturn { guardian.accept() } else { guardian.stay() }
        }
    }

    static func hide(for form: FormChanges?) {
        guard let form, let current = shown, current.form === form else { return }
        finish()
        current.alert.window.sheetParent?.endSheet(current.alert.window)
        // Acabado, ya no contesta: que nada lo vuelva a traer a la vista (el desbloqueo trae la ventana que tenía el teclado).
        current.alert.window.orderOut(nil)
    }

    static func hideShown() { hide(for: shown?.form) }

    /// Con otra ventana delante, o en el Dock, el cuadro no se vería. Nunca con la app bloqueada.
    private static func bringFront(_ window: NSWindow) {
        if window.isMiniaturized { window.deminiaturize(nil) }
        window.orderFront(nil)
    }

    private static func root(of window: NSWindow) -> NSWindow {
        var window = window
        while let parent = window.sheetParent { window = parent }
        return window
    }

    private static func finish() {
        if let monitor = shown?.monitor { NSEvent.removeMonitor(monitor) }
        shown = nil
    }
}

/// Apunta en el formulario la ventana en la que está.
private struct FormWindow: NSViewRepresentable {
    let form: FormChanges

    func makeNSView(context: Context) -> Reader { Reader(form: form) }
    func updateNSView(_ view: Reader, context: Context) {}

    final class Reader: NSView {
        private weak var form: FormChanges?

        init(form: FormChanges) {
            self.form = form
            super.init(frame: .zero)
        }

        required init?(coder: NSCoder) { nil }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            if let window { form?.window = window }
        }
    }
}
#endif

#if os(iOS)
import UIKit

/// Bajar la hoja con algo escrito: el sistema no la deja ir (`interactiveDismissDisabled`) y avisa aquí para preguntar.
private struct SheetDismissAttempt: UIViewControllerRepresentable {
    let attempt: () -> Void

    func makeUIViewController(context: Context) -> Reader { Reader() }

    func updateUIViewController(_ reader: Reader, context: Context) {
        reader.proxy.attempt = attempt
        reader.hook()
    }

    final class Reader: UIViewController {
        let proxy = DismissAttemptProxy()

        override func viewDidAppear(_ animated: Bool) {
            super.viewDidAppear(animated)
            hook()
        }

        /// La hoja en la que está. SwiftUI es su delegado: se le sigue pasando todo, y el intento de cerrarla llega también aquí.
        func hook() {
            // El de más arriba: pedírselo a uno de dentro crearía otro que no es el de la hoja.
            var top: UIViewController = self
            while let parent = top.parent { top = parent }
            guard top.presentingViewController != nil, let sheet = top.presentationController, sheet.delegate !== proxy else { return }
            proxy.original = sheet.delegate
            sheet.delegate = proxy
        }
    }
}

/// Deslizar desde el borde para volver con algo escrito. Sin la flecha del sistema, el gesto del sistema no empieza: mientras hay
/// algo escrito, otro parecido, desde el borde izquierdo, pregunta en su lugar. No es un `UIScreenEdgePanGestureRecognizer`: ese
/// solo empieza en los primeros 4 puntos, y un dedo que empezaba algo más adentro ni volvía ni preguntaba (ORC-556).
private struct PopGestureAttempt: UIViewControllerRepresentable {
    let asks: Bool
    let attempt: () -> Void

    func makeUIViewController(context: Context) -> PopGestureReader { PopGestureReader() }

    func updateUIViewController(_ reader: PopGestureReader, context: Context) {
        reader.attempt = attempt
        reader.pan.isEnabled = asks
        reader.hook()
    }
}

final class PopGestureReader: UIViewController, UIGestureRecognizerDelegate {
    /// Hasta dónde llega el borde, en puntos.
    static let edgeWidth: CGFloat = 30

    var attempt: () -> Void = {}
    lazy var pan: UIPanGestureRecognizer = {
        let pan = UIPanGestureRecognizer(target: self, action: #selector(swiped))
        pan.delegate = self
        return pan
    }()

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        hook()
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        pan.view?.removeGestureRecognizer(pan)
    }

    func hook() {
        guard let view = navigationController?.view, pan.view !== view else { return }
        view.addGestureRecognizer(pan)
    }

    /// Solo desde el borde…
    func gestureRecognizer(_ gesture: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        touch.location(in: gesture.view).x <= Self.edgeWidth
    }

    /// … y hacia la derecha: lo demás es de la pantalla, como desplazarla.
    func gestureRecognizerShouldBegin(_ gesture: UIGestureRecognizer) -> Bool {
        guard let pan = gesture as? UIPanGestureRecognizer else { return true }
        let speed = pan.velocity(in: pan.view)
        return speed.x > abs(speed.y)
    }

    @objc func swiped(_ pan: UIPanGestureRecognizer) {
        if pan.state == .began { attempt() }
    }
}

/// Delegado de la hoja que pasa todo al de SwiftUI y, además, pregunta al intentar cerrarla.
final class DismissAttemptProxy: NSObject, UIAdaptivePresentationControllerDelegate {
    weak var original: UIAdaptivePresentationControllerDelegate?
    var attempt: () -> Void = {}

    func presentationControllerDidAttemptToDismiss(_ presentationController: UIPresentationController) {
        original?.presentationControllerDidAttemptToDismiss?(presentationController)
        attempt()
    }

    override func responds(to aSelector: Selector!) -> Bool {
        super.responds(to: aSelector) || original?.responds(to: aSelector) == true
    }

    override func forwardingTarget(for aSelector: Selector!) -> Any? {
        original?.responds(to: aSelector) == true ? original : super.forwardingTarget(for: aSelector)
    }
}
#endif
