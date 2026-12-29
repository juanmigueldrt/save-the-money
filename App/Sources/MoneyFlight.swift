import SwiftUI
import Observation
import STMCore
import STMUI

// La ficha del dinero (D1 a D13): una ficha negra lleva el importe de la cifra que lo pierde a la que lo recibe, y las cifras
// cambian al llegar. Con un formulario sale cuando ya está guardado; con un solo toque sale ya y espera en el aire. Como en
// Android (`ui/movimiento/Dinero.kt`).

/// Dónde se pone la ficha respecto a una cifra: encima, por su derecha o su izquierda; al lado, si es grande; o en el centro.
enum ChipSide: Equatable {
    case trailing, leading, beside, center
}

/// Un extremo del viaje: la clave de un `moneySpot` y cómo se pone la ficha en él. `isGap`: esa cifra es el propio dinero, así que
/// no se ve mientras la ficha lo lleva. `below`: la ficha se queda un poco más abajo, porque ese dinero no vuelve a ninguna cuenta.
struct MoneyStop: Equatable {
    var key: String
    var side: ChipSide = .trailing
    var isGap = false
    var below = false
}

/// De dónde a dónde va. `back`, a dónde vuelve al deshacer, si no es de donde salió.
struct MoneyRoute: Equatable {
    var from: MoneyStop
    var to: MoneyStop
    var back: MoneyStop

    init(from: MoneyStop, to: MoneyStop, back: MoneyStop? = nil) {
        self.from = from
        self.to = to
        self.back = back ?? from
    }

    func reversed() -> MoneyRoute { MoneyRoute(from: to, to: back) }
}

/// El viaje de `amount`. Vale la primera ruta con sus dos sitios a la vista; si no hay ninguna, no viaja nada. `isNeutral`, si no es
/// gasto ni ingreso. Sin `holdsFigures`, con un solo toque solo espera lo que pasa por `WhenArrived`.
struct MoneyTrip: Equatable {
    var amount: Money
    var routes: [MoneyRoute]
    var isNeutral = false
    var holdsFigures = true

    /// El de «Deshacer».
    func reversed() -> MoneyTrip {
        var trip = self
        trip.routes = routes.map { $0.reversed() }
        return trip
    }

    var gaps: Set<String> { Set(routes.flatMap { [$0.from, $0.to] }.filter(\.isGap).map(\.key)) }

    /// De dónde sale lo que se escribe en un formulario.
    static let written = "escrito"
}

/// La esquina de una ficha de tamaño `chip` junto a `figure`, sin salirse de `width`.
func chipOrigin(figure: CGRect, chip: CGSize, width: CGFloat, side: ChipSide) -> CGPoint {
    let x: CGFloat = switch side {
    // 12 es el relleno de la ficha: así su importe cae justo encima del otro.
    case .trailing: figure.maxX - chip.width + 12
    case .leading: figure.minX - 12
    case .beside: figure.maxX + 10
    case .center: figure.midX - chip.width / 2
    }
    let margin: CGFloat = 4
    let limit = width - chip.width - (side == .beside ? 12 : margin)
    return CGPoint(x: max(margin, min(x, limit)), y: figure.midY - chip.height / 2)
}

/// Una ficha en el aire.
@Observable
@MainActor
final class MoneyChip: Identifiable {
    let amount: Money
    let isNeutral: Bool
    let from: MoneyStop
    let to: MoneyStop
    var start: CGRect
    var end: CGRect
    /// 0, donde sale; 1, donde llega.
    var progress = 0.0
    var ink = 0.0
    var scale = 1.0

    init(amount: Money, isNeutral: Bool, from: MoneyStop, to: MoneyStop, start: CGRect, end: CGRect) {
        self.amount = amount
        self.isNeutral = isNeutral
        self.from = from
        self.to = to
        self.start = start
        self.end = end
    }
}

/// El dinero que se ve moverse. Si uno de los dos sitios no está a la vista no hay viaje. Sin movimiento, la ficha sale quieta
/// junto a la cifra que recibe. No se lee: lo que ha pasado lo dice el aviso.
@Observable
@MainActor
final class MoneyFlight {
    /// Lo que espera a que llegue el dinero: las cifras y, con `all`, también las filas y lo demás que cambie.
    private final class Wait {
        let all: Bool
        let gaps: Set<String>
        let figures: Bool
        var flying = false
        init(all: Bool, gaps: Set<String>, figures: Bool = true) {
            self.all = all
            self.gaps = gaps
            self.figures = figures
        }
    }

    /// Una fila que pasa de una lista a otra está un momento en las dos: vale la que ha llegado la última.
    @ObservationIgnored private var spots: [String: [(id: UUID, frame: CGRect)]] = [:]
    private(set) var chips: [MoneyChip] = []
    private var waits: [Wait] = []
    /// Lo que ya se ha ido con la ficha: su fila se cierra sin él.
    private var gone: Set<String> = []
    /// El último viaje. Uno nuevo lo corta: no se cruzan dos fichas.
    @ObservationIgnored private var flight: Task<Void, Never>?

    /// Lo lee la capa de la app.
    var reduceMotion = false
    /// Cuánto se espera: en las pruebas, nada.
    @ObservationIgnored var sleep: @MainActor (Duration) async -> Void = { try? await Task.sleep(for: $0) }
    /// Cómo se anima: en las pruebas, de golpe.
    @ObservationIgnored var animate: @MainActor (Animation?, () -> Void) -> Void = { withAnimation($0, $1) }

    static let readTime = Duration.milliseconds(500)
    /// Lo que tarda una hoja en cerrarse antes de que salga la ficha.
    static let sheetTime = Duration.milliseconds(240)
    /// Lo que se espera a que los dos sitios estén a la vista. Es poco: si no hay viaje, las cifras están paradas para nada.
    static let lookTime = Duration.milliseconds(120)
    /// Con la conexión muy lenta la ficha se apaga: la pantalla no se queda parada.
    static let longest = Duration.seconds(3)
    /// Lo que tarda de sobra una fila en cerrarse.
    static let closeTime = Duration.milliseconds(800)
    /// `reacomodo` y `rapido`, para esperar a que acaben.
    static let travelTime = Duration.milliseconds(380)
    static let inkTime = Duration.milliseconds(160)

    /// Las cifras siguen como estaban: el dinero no ha llegado.
    var holdsFigures: Bool { waits.contains { $0.figures } }
    /// También las filas, los botones y lo demás que cambia con el dinero.
    var holdsAll: Bool { waits.contains { $0.all } }

    func isMissing(_ key: String) -> Bool { gone.contains(key) || waits.contains { $0.gaps.contains(key) } }

    func put(_ key: String, id: UUID, frame: CGRect) {
        var list = spots[key, default: []].filter { $0.id != id }
        list.append((id, frame))
        spots[key] = list
    }

    func remove(_ key: String, id: UUID) {
        spots[key]?.removeAll { $0.id == id }
        if spots[key]?.isEmpty == true { spots[key] = nil }
    }

    func frame(of key: String) -> CGRect? { spots[key]?.last { !$0.frame.isEmpty }?.frame }

    /// Se ha ido a otra pantalla: lo que estaba en el aire era de la anterior. Lo que acaba de soltar un formulario, no.
    func screenChanged() {
        chips = []
        waits.removeAll { $0.flying }
    }

    /// Lo que hay en una hoja encima de la pantalla: mientras se guarda y se cierra, lo de debajo no cambia.
    func still<T>(_ save: () async throws -> T) async rethrows -> T {
        let wait = Wait(all: true, gaps: [])
        waits.append(wait)
        defer { waits.removeAll { $0 === wait } }
        return try await save()
    }

    /// Ya está guardado y el formulario se cierra: el viaje sale cuando ha llegado la pantalla de detrás, y al acabar cambian las
    /// cifras. Se llama antes de cerrarlo. Con `all`, las filas y los botones también esperan; si no, la fila nueva se abre antes.
    func release(_ trip: MoneyTrip, all: Bool = false) {
        // El formulario ya no estará: se apunta de dónde sale lo escrito en él.
        let written = frame(of: MoneyTrip.written)
        let wait = Wait(all: all, gaps: trip.gaps)
        flight?.cancel()
        // Sin pasar por la cola: las cifras se quedan quietas desde ya.
        waits.append(wait)
        flight = Task { [weak self] in
            guard let self else { return }
            defer { waits.removeAll { $0 === wait } }
            await sleep(Self.sheetTime)
            guard !Task.isCancelled else { return }
            wait.flying = true
            var chip = prepare(trip, written: written)
            if chip == nil {
                await sleep(Self.lookTime)
                chip = prepare(trip, written: written)
            }
            guard let chip, !Task.isCancelled, waits.contains(where: { $0 === wait }) else { return }
            await fly(chip) { await self.show(chip) }
        }
    }

    /// Un solo toque: la ficha sale ya y espera en el aire a que acabe `save`. Entonces baja y cambia todo. Si no se guarda, o no
    /// va `ok`, vuelve a donde salió. Vuelve en cuanto acaba `save`: la ficha termina por su cuenta.
    func carry<T>(_ trip: MoneyTrip, ok: @escaping (T) -> Bool = { _ in true }, _ save: () async throws -> T) async rethrows -> T {
        flight?.cancel()
        guard let chip = prepare(trip, written: nil) else { return try await save() }
        let wait = Wait(all: true, gaps: trip.gaps, figures: trip.holdsFigures)
        wait.flying = true
        waits.append(wait)
        let end = Landing()
        flight = Task { [weak self] in
            guard let self else { return }
            defer { waits.removeAll { $0 === wait } }
            await fly(chip) { await self.land(chip, end: end) }
        }
        do {
            let saved = try await save()
            end.finish(ok(saved))
            return saved
        } catch {
            end.finish(false)
            throw error
        }
    }

    /// Cómo ha acabado lo que espera la ficha en el aire.
    @MainActor
    private final class Landing {
        private var result: Bool?
        private var waiting: CheckedContinuation<Bool, Never>?

        func finish(_ ok: Bool) {
            guard result == nil else { return }
            result = ok
            waiting?.resume(returning: ok)
            waiting = nil
        }

        /// Si otro viaje corta este, deja de esperar: la ficha se apaga ya, aunque el guardado siga.
        func value() async -> Bool {
            if let result { return result }
            return await withTaskCancellationHandler {
                await withCheckedContinuation { waiting = $0 }
            } onCancel: {
                Task { @MainActor in self.finish(false) }
            }
        }
    }

    /// Va, espera a que acabe y baja o vuelve. Si tarda demasiado, se apaga.
    private func land(_ chip: MoneyChip, end: Landing) async {
        await show(chip)
        let timeout = Task { [sleep] in
            await sleep(Self.longest)
            if !Task.isCancelled { end.finish(false) }
        }
        let ok = await end.value()
        timeout.cancel()
        guard !Task.isCancelled else { return }
        if !ok {
            if !reduceMotion {
                animate(Motion.reacomodo) { chip.progress = 0 }
                await sleep(Self.travelTime)
            }
        } else if chip.from.isGap, chips.contains(where: { $0 === chip }) {
            goes(chip.from.key)
        }
    }

    private func goes(_ key: String) {
        gone.insert(key)
        Task {
            await sleep(Self.closeTime)
            gone.remove(key)
        }
    }

    private func prepare(_ trip: MoneyTrip, written: CGRect?) -> MoneyChip? {
        for route in trip.routes {
            guard let start = frame(of: route.from.key) ?? (route.from.key == MoneyTrip.written ? written : nil),
                  let end = frame(of: route.to.key) else { continue }
            return MoneyChip(amount: trip.amount, isNeutral: trip.isNeutral, from: route.from, to: route.to, start: start, end: end)
        }
        return nil
    }

    /// Se corte donde se corte, la ficha se apaga. No se espera a que acabe: lo demás cambia a la vez.
    private func fly(_ chip: MoneyChip, _ trip: () async -> Void) async {
        chips.append(chip)
        await trip()
        animate(Motion.rapido) {
            chip.ink = 0
            if !reduceMotion { chip.scale = 0.9 }
        }
        Task {
            await sleep(Self.inkTime)
            chips.removeAll { $0 === chip }
        }
    }

    private func show(_ chip: MoneyChip) async {
        if reduceMotion {
            chip.progress = 1
            animate(Motion.rapido) { chip.ink = 1 }
            // Sin viaje, hace falta tiempo para leerla.
            await sleep(Self.readTime)
            return
        }
        chip.scale = 0.8
        animate(Motion.rapido) {
            chip.scale = 1
            chip.ink = 1
        }
        await sleep(Self.inkTime)
        guard !Task.isCancelled else { return }
        animate(Motion.reacomodo) { chip.progress = 1 }
        await sleep(Self.travelTime)
    }
}

// MARK: - En las pantallas

private struct MoneySpot: ViewModifier {
    let key: String
    @Environment(MoneyFlight.self) private var flight: MoneyFlight?
    @State private var id = UUID()
    #if os(macOS)
    @State private var window: NSWindow?
    #endif

    func body(content: Content) -> some View {
        if let flight {
            content
                .opacity(flight.isMissing(key) ? 0 : 1)
                .animation(flight.isMissing(key) ? nil : Motion.rapido, value: flight.isMissing(key))
                .background {
                    GeometryReader { proxy in
                        let frame = proxy.frame(in: .global)
                        Color.clear
                            .onAppear { put(frame, on: flight) }
                            .onChange(of: frame) { put(frame, on: flight) }
                            #if os(macOS)
                            .onChange(of: window) { put(frame, on: flight) }
                            #endif
                            .onDisappear { flight.remove(key, id: id) }
                    }
                    #if os(macOS)
                    .background(WindowReader(window: $window))
                    #endif
                }
        } else {
            content
        }
    }

    private func put(_ frame: CGRect, on flight: MoneyFlight) {
        #if os(macOS)
        flight.put(key, id: id, frame: onScreen(frame, in: window))
        #else
        flight.put(key, id: id, frame: frame)
        #endif
    }
}

#if os(macOS)
/// En Mac una hoja es otra ventana y `.global` es de cada ventana: sin pasarlo a la pantalla, la ficha que sale de una hoja salía
/// de la esquina de la ventana de debajo. Se pasa a la pantalla, con el origen arriba, lo de las cifras y lo de la capa de fichas.
@MainActor
func onScreen(_ rect: CGRect, in window: NSWindow?) -> CGRect {
    guard let window, let view = window.contentView else { return rect }
    let a = window.convertPoint(toScreen: view.convert(CGPoint(x: rect.minX, y: rect.minY), to: nil))
    let b = window.convertPoint(toScreen: view.convert(CGPoint(x: rect.maxX, y: rect.maxY), to: nil))
    let top = NSScreen.screens.first?.frame.maxY ?? 0
    return CGRect(x: min(a.x, b.x), y: top - max(a.y, b.y), width: abs(b.x - a.x), height: abs(b.y - a.y))
}

/// La ventana en la que está la vista.
private struct WindowReader: NSViewRepresentable {
    @Binding var window: NSWindow?

    func makeNSView(context: Context) -> NSView { Reader(window: $window) }
    func updateNSView(_ view: NSView, context: Context) {}

    private final class Reader: NSView {
        private let found: Binding<NSWindow?>

        init(window: Binding<NSWindow?>) {
            found = window
            super.init(frame: .zero)
        }

        required init?(coder: NSCoder) { nil }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            let window = window
            DispatchQueue.main.async { [found] in found.wrappedValue = window }
        }
    }
}
#endif

extension View {
    /// Una cifra, o un dibujo, de donde puede salir o a donde puede llegar dinero. Mientras la ficha lleva su dinero no se ve.
    func moneySpot(_ key: String) -> some View { modifier(MoneySpot(key: key)) }
}

/// `value` cuando ha llegado el dinero; mientras viaja, el que había.
struct WhenArrived<Value: Equatable, Content: View>: View {
    let value: Value
    var figuresOnly = false
    @ViewBuilder let content: (Value) -> Content
    @Environment(MoneyFlight.self) private var flight: MoneyFlight?
    @State private var shown: Value?

    private var holds: Bool { figuresOnly ? flight?.holdsFigures == true : flight?.holdsAll == true }

    var body: some View {
        content(holds ? (shown ?? value) : value)
            .onAppear { shown = value }
            .onChange(of: value) { if !holds { shown = value } }
            .onChange(of: holds) { if !holds { shown = value } }
    }
}

/// Las fichas en el aire, por encima de toda la app. No recoge toques ni se lee.
struct MoneyLayer: View {
    let flight: MoneyFlight
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    #if os(macOS)
    @State private var window: NSWindow?
    #endif

    var body: some View {
        GeometryReader { proxy in
            #if os(macOS)
            let origin = onScreen(proxy.frame(in: .global), in: window).origin
            #else
            let origin = proxy.frame(in: .global).origin
            #endif
            ForEach(flight.chips) { chip in
                ChipView(chip: chip, origin: origin, width: proxy.size.width)
            }
        }
        #if os(macOS)
        .background(WindowReader(window: $window))
        #endif
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onAppear { flight.reduceMotion = reduceMotion }
        .onChange(of: reduceMotion) { flight.reduceMotion = reduceMotion }
    }
}

private struct ChipView: View {
    let chip: MoneyChip
    let origin: CGPoint
    let width: CGFloat
    @State private var size = CGSize(width: 88, height: 36)

    var body: some View {
        // shortcut: los dos sitios se miden al salir; si la pantalla se desliza a mitad de viaje, la ficha no la sigue.
        let start = point(chip.start, chip.from)
        let end = point(chip.end, chip.to)
        Text(chip.amount.formatted())
            .textStyle(.cuerpoFuerte)
            .lineLimit(1)
            .foregroundStyle(Palette.sobreContraste)
            .padding(.horizontal, 12)
            .padding(.vertical, 4)
            .frame(minHeight: 36)
            .background(Palette.contraste, in: Capsule())
            .shadow(color: Palette.sombraFuerte, radius: 8, y: 4)
            .fixedSize()
            .onGeometryChangeCompat { size = $0 }
            .scaleEffect(chip.scale)
            .opacity(chip.ink)
            .position(x: start.x + (end.x - start.x) * chip.progress + size.width / 2,
                      y: start.y + (end.y - start.y) * chip.progress + size.height / 2)
    }

    private func point(_ rect: CGRect, _ stop: MoneyStop) -> CGPoint {
        let local = rect.offsetBy(dx: -origin.x, dy: -origin.y)
        var corner = chipOrigin(figure: local, chip: size, width: width, side: stop.side)
        if stop.below { corner.y += 48 }
        return corner
    }
}

private extension View {
    func onGeometryChangeCompat(_ action: @escaping (CGSize) -> Void) -> some View {
        background {
            GeometryReader { proxy in
                Color.clear.onAppear { action(proxy.size) }.onChange(of: proxy.size) { action(proxy.size) }
            }
        }
    }
}

/// El aviso de lo último que se ha guardado, con «Deshacer». Al deshacer, la ficha hace el viaje al revés. Si no hay conexión
/// para deshacerlo no se va solo.
struct UndoNotice: View {
    let undo: UndoCenter
    let flight: MoneyFlight
    @State private var undone = 0
    @State private var failed = 0
    #if os(macOS)
    @Environment(\.undoManager) private var undoManager
    #endif

    var body: some View {
        ZStack {
            if let notice = undo.notice {
                Snackbar(text: notice.text, isDone: !notice.isError, isError: notice.isError,
                         undo: notice.action == nil ? nil : tap, actionTitle: notice.action ?? "",
                         stays: notice.stays || undo.isBusy, close: { undo.close() })
                    .id(undo.noticeId)
            }
        }
        .animation(Motion.normal, value: undo.noticeId)
        .haptic(.light, trigger: undone)
        .haptic(.error, trigger: failed)
        #if os(macOS)
        .onChange(of: undo.signal, initial: true) { undo.register(on: undoManager, perform: tap) }
        .onReceive(NotificationCenter.default.publisher(for: NSControl.textDidBeginEditingNotification)) { _ in
            undo.editingText(true, on: undoManager, perform: tap)
        }
        .onReceive(NotificationCenter.default.publisher(for: NSControl.textDidEndEditingNotification)) { _ in
            undo.editingText(false, on: undoManager, perform: tap)
        }
        #endif
    }

    private func tap() {
        guard !undo.isBusy else { return }
        // Fuera del aviso: se va al deshacer, y la ficha tiene que llegar.
        Task { @MainActor in
            let ok = if let back = undo.trip?.reversed() {
                await flight.carry(back, ok: { $0 }, { await undo.undo() })
            } else {
                await undo.undo()
            }
            if ok { undone += 1 } else { failed += 1 }
        }
    }
}
