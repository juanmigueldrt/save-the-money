import SwiftUI
import STMCore
import STMUI

// La base de las animaciones (ORC-487): lo que usan todas las pantallas. Las duraciones están en `Motion` (STMUI).
// Reglas de la tabla: solo se mueve lo que cambia, «Reducir movimiento» deja los fundidos cortos y la vibración, y con los
// importes ocultos ninguna cifra rueda. En Android, `ui/movimiento/`.

// MARK: - Vibración

/// Cuándo vibra el iPhone: al elegir, al guardar y al fallar. Un botón no vibra solo por tocarlo, y lo que llega de fuera
/// tampoco. En Mac no hay vibración.
enum Haptic {
    /// Pasar de una opción a otra.
    case selection
    /// Levantar una tarjeta.
    case lift
    /// Marcar, archivar y deshacer.
    case light
    /// Ya está guardado.
    case success
    case error

    #if os(iOS)
    var feedback: SensoryFeedback {
        switch self {
        case .selection: .selection
        case .lift: .impact(weight: .medium)
        case .light: .impact(weight: .light)
        case .success: .success
        case .error: .error
        }
    }
    #endif
}

extension View {
    /// Vibra con `haptic` cada vez que cambia `trigger`. En Mac no hace nada.
    func haptic<T: Equatable>(_ haptic: Haptic, trigger: T) -> some View {
        #if os(iOS)
        sensoryFeedback(haptic.feedback, trigger: trigger)
        #else
        self
        #endif
    }

    /// Vibra con `haptic` cuando cambia `trigger` y `condition` dice que toca: por ejemplo, solo al guardar bien.
    func haptic<T: Equatable>(_ haptic: Haptic, trigger: T, condition: @escaping (T, T) -> Bool) -> some View {
        #if os(iOS)
        sensoryFeedback(haptic.feedback, trigger: trigger, condition: condition)
        #else
        self
        #endif
    }
}

// MARK: - Cifras que ruedan (G7)

/// Cómo cambia una cifra: rueda solo con los importes a la vista y con movimiento; sin movimiento se funde y, con los importes
/// ocultos, cambia sin más, para no enseñar cuánto ha cambiado.
enum NumberChange: Equatable {
    case roll, fade, instant

    static func of(hidesAmounts: Bool, reduceMotion: Bool) -> NumberChange {
        hidesAmounts ? .instant : reduceMotion ? .fade : .roll
    }
}

private struct RollingNumber: ViewModifier {
    let value: Double
    let text: String
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        let change = NumberChange.of(hidesAmounts: Money.display.hidesAmounts, reduceMotion: reduceMotion)
        switch change {
        case .roll:
            // Ruedan solo los dígitos que cambian, hacia arriba si sube y hacia abajo si baja, sin pasar por los de en medio.
            content.contentTransition(.numericText(value: value)).animation(Motion.normal, value: text)
        case .fade:
            content.contentTransition(.opacity).animation(Motion.fundido, value: text)
        case .instant:
            content.contentTransition(.identity).transaction { $0.animation = nil }
        }
    }
}

extension View {
    /// Un texto con cifras. Al entrar sale ya puesto; si cambia mientras se ve, ruedan los dígitos que cambian. `text` es lo que
    /// se enseña (con los importes ocultos, los puntos) y `value`, el número, para saber hacia dónde rueda.
    func rollingNumber(_ value: Double, text: String) -> some View {
        modifier(RollingNumber(value: value, text: text))
    }

    /// Un importe que rueda al cambiar.
    func rollingNumber(_ money: Money) -> some View {
        rollingNumber(Double(money.minor), text: money.formatted())
    }
}

// MARK: - Luz lima

private struct LimeGlow: ViewModifier {
    let signal: AnyHashable?
    let onTop: Bool
    @State private var glow = 0.0

    static let strength = 0.4

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: onTop ? Radius.tarjeta : 16, style: .continuous)
        content
            .background { if !onTop { shape.fill(Palette.lima).opacity(glow).padding(.horizontal, -6).padding(.vertical, -2) } }
            .overlay { if onTop { shape.fill(Palette.lima).opacity(glow).allowsHitTesting(false) } }
            .task(id: signal) {
                guard signal != nil else { glow = 0; return }
                // No es movimiento: se queda también con «Reducir movimiento».
                glow = Self.strength
                try? await Task.sleep(for: .milliseconds(700))
                guard !Task.isCancelled else { return }
                withAnimation(Motion.grafico) { glow = 0 }
            }
    }
}

extension View {
    /// La luz lima detrás de una fila nueva o cambiada, para encontrarla: se ve 700 ms y se apaga sola. Se enciende cada vez que
    /// cambia `signal`; nula, no hay nada que señalar. `onTop`, para una tarjeta, que por detrás la taparía.
    func limeGlow(_ signal: AnyHashable?, onTop: Bool = false) -> some View {
        modifier(LimeGlow(signal: signal, onTop: onTop))
    }
}

// MARK: - El ✓ que se dibuja

/// El trazo del ✓ del diseño, en un cuadrado de lado 1.
struct CheckmarkShape: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.minX + rect.width * 0.18, y: rect.minY + rect.height * 0.53))
        path.addLine(to: CGPoint(x: rect.minX + rect.width * 0.41, y: rect.minY + rect.height * 0.75))
        path.addLine(to: CGPoint(x: rect.minX + rect.width * 0.83, y: rect.minY + rect.height * 0.28))
        return path
    }
}

/// El ✓ que se dibuja de izquierda a derecha al pasar `isDone` a verdadero, `delay` después, y se apaga al dejar de serlo. Si ya
/// estaba hecho al entrar, sale entero, salvo con `isNew`. No se lee: el estado lo dice quien lo lleva.
struct DrawnCheck: View {
    let isDone: Bool
    var color: Color
    var side: CGFloat
    var delay: Duration
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var stroke: CGFloat
    @State private var ink: Double

    init(isDone: Bool, color: Color = Palette.texto, side: CGFloat = 18, delay: Duration = .zero, isNew: Bool = false) {
        self.isDone = isDone
        self.color = color
        self.side = side
        self.delay = delay
        let shown = isDone && !isNew
        _stroke = State(initialValue: shown ? 1 : 0)
        _ink = State(initialValue: shown ? 1 : 0)
    }

    var body: some View {
        CheckmarkShape()
            .trim(from: 0, to: stroke)
            .stroke(color, style: StrokeStyle(lineWidth: side / 9, lineCap: .round, lineJoin: .round))
            .frame(width: side, height: side)
            .opacity(ink)
            .accessibilityHidden(true)
            .task(id: isDone) { await follow() }
    }

    private func follow() async {
        if !isDone {
            withAnimation(Motion.tinta(Motion.toque, reduceMotion: reduceMotion)) { ink = 0 }
        } else if reduceMotion {
            stroke = 1
            withAnimation(Motion.fundido) { ink = 1 }
        } else if ink == 0 {
            stroke = 0
            try? await Task.sleep(for: delay)
            guard !Task.isCancelled else { return }
            ink = 1
            withAnimation(Motion.rapido) { stroke = 1 }
        } else {
            // Si no había terminado de apagarse, vuelve desde donde está.
            stroke = 1
            withAnimation(Motion.toque) { ink = 1 }
        }
    }
}

// MARK: - Huecos que se abren

extension AnyTransition {
    /// Lo que aparece en una lista o un formulario: el hueco se abre (lo de abajo se aparta con la animación del contenedor) y lo
    /// nuevo se funde. Sin movimiento el contenedor no se anima: el hueco se abre de golpe y esto se funde con su propio fundido.
    static func opensGap(reduceMotion: Bool) -> AnyTransition {
        reduceMotion ? .opacity.animation(Motion.fundido) : .opacity
    }

    /// Lo que cambia por otro en el mismo sitio (A4, A15): lo nuevo se funde en `normal` y lo viejo se apaga en `toque`, sin que
    /// nada se deslice. Lleva su propia animación: el contenedor no se anima, para no mover posiciones ni tamaños.
    static func swapsInPlace(reduceMotion: Bool) -> AnyTransition {
        .asymmetric(insertion: .opacity.animation(Motion.tinta(Motion.normal, reduceMotion: reduceMotion)),
                    removal: .opacity.animation(Motion.tinta(Motion.toque, reduceMotion: reduceMotion)))
    }
}

extension View {
    /// Anima con `Motion.normal` los huecos que se abren y se cierran cuando cambia `value`. Sin movimiento no se anima el
    /// contenedor: lo que entra o sale lleva `opensGap(reduceMotion:)` y solo se funde.
    func opensGap<V: Equatable>(on value: V) -> some View {
        modifier(OpensGap(value: value))
    }
}

private struct OpensGap<V: Equatable>: ViewModifier {
    let value: V
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        content.animation(Motion.recorrido(Motion.normal, reduceMotion: reduceMotion), value: value)
    }
}

// MARK: - Pulsar (B1)

extension View {
    /// Un botón o una tarjeta: encoge al 98 % mientras se pulsa; sin movimiento, solo cambia de color quien lo lleve.
    func pressScale(_ isPressed: Bool, reduceMotion: Bool) -> some View {
        scaleEffect(isPressed && !reduceMotion ? 0.98 : 1).animation(Motion.toque, value: isPressed)
    }
}

// MARK: - La primera vez del día

/// Qué gráficos han entrado ya hoy: cada uno se dibuja la primera vez del día y las demás ya está ahí. Se guarda en este
/// dispositivo, en un solo texto que caduca al cambiar de día. Los que son de una cosa (una cuenta, una meta) entran una vez
/// por cada una, y eso solo está en memoria: su id no se guarda. Como en Android (`PrimeraVez`).
@MainActor
final class FirstTimeToday {
    static let defaultsKey = "stm.animaciones.hoy"
    private static let separator: Character = "|"

    /// La de la app. Nula en las capturas y en las pruebas: todo sale ya dibujado.
    static var app: FirstTimeToday?

    private let defaults: UserDefaults
    private var day: CalendarDay?
    private var things = Set<String>()

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    /// Si `key` (y, si la hay, la cosa `thing`) aún no ha entrado hoy. `key`, sin nombres ni datos: se guarda.
    func isPending(_ key: String, today: CalendarDay, thing: String? = nil) -> Bool {
        guard let thing else { return !seen(today).contains(key) }
        return day != today || !things.contains(key + "\u{1F}" + thing)
    }

    func mark(_ key: String, today: CalendarDay, thing: String? = nil) {
        guard isPending(key, today: today, thing: thing) else { return }
        guard let thing else {
            defaults.set(([today.iso] + seen(today) + [key]).joined(separator: String(Self.separator)), forKey: Self.defaultsKey)
            return
        }
        if day != today { things.removeAll() }
        day = today
        things.insert(key + "\u{1F}" + thing)
    }

    /// Al cerrar sesión, también lo que solo está en memoria.
    func forget() {
        things.removeAll()
        defaults.removeObject(forKey: Self.defaultsKey)
    }

    private func seen(_ today: CalendarDay) -> [String] {
        let parts = (defaults.string(forKey: Self.defaultsKey) ?? "").split(separator: Self.separator).map(String.init)
        return parts.first == today.iso ? Array(parts.dropFirst()) : []
    }
}

// MARK: - Entrada de un gráfico (G1, G3, G8, G11)

private struct ChartEntrance: ViewModifier {
    let key: String
    let thing: String?
    let today: CalendarDay
    @Binding var isGrown: Bool

    func body(content: Content) -> some View {
        content.onAppear {
            guard !isGrown else { return }
            let pending = FirstTimeToday.app?.isPending(key, today: today, thing: thing) == true
            FirstTimeToday.app?.mark(key, today: today, thing: thing)
            var transaction = Transaction()
            transaction.disablesAnimations = !pending
            withTransaction(transaction) { isGrown = true }
        }
    }
}

extension View {
    /// Pone `isGrown` a verdadero al aparecer: con su animación la primera vez del día de `key` (y de `thing`, si es de una
    /// cosa), y de golpe las demás. Quien dibuja usa `Motion.pieza` para cada barra y, sin movimiento, solo un fundido.
    func chartEntrance(_ key: String, thing: String? = nil, today: CalendarDay, isGrown: Binding<Bool>) -> some View {
        modifier(ChartEntrance(key: key, thing: thing, today: today, isGrown: isGrown))
    }
}

// MARK: - Botón que guarda (B2)

/// Cómo está un botón que guarda: los primeros 300 ms no cambia nada; si tarda, dice «Guardando…»; al guardarse, su ✓.
enum SavePhase: Equatable {
    case idle, slow, done

    /// Lo que se espera antes de decir que está guardando: si va rápido, no hay giro.
    static let quietTime = Duration.milliseconds(300)
    /// Lo que se ve el ✓ antes de cerrar la hoja, como en Android.
    static let doneTime = Duration.milliseconds(340)

    static func of(isWorking: Bool, isSlow: Bool, isDone: Bool) -> SavePhase {
        isDone ? .done : isWorking && isSlow ? .slow : .idle
    }
}

/// «Guardar», o cualquier botón que tarde. No se puede pulsar dos veces. Si falla, vuelve a ser el de antes y quien lo lleva
/// enseña el error encima, con lo escrito donde estaba. Vibra al guardarse; en Mac, no.
struct SaveButton: View {
    let title: String
    let isWorking: Bool
    var isDone = false
    var workingTitle = String(localized: "Guardando…")
    let action: () -> Void
    @State private var isSlow = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var phase: SavePhase { .of(isWorking: isWorking, isSlow: isSlow, isDone: isDone) }

    var body: some View {
        Group {
            if phase == .done {
                Button(action: {}) { label }.buttonStyle(.borderedProminent).tint(Palette.lima).allowsHitTesting(false)
            } else {
                Button(action: action) { label }.disabled(isWorking)
            }
        }
        // El giro se queda con «Reducir movimiento», porque dice que está trabajando; los textos cambian con un fundido.
        .animation(Motion.tinta(Motion.rapido, reduceMotion: reduceMotion), value: phase)
        .task(id: isWorking) {
            isSlow = false
            guard isWorking else { return }
            try? await Task.sleep(for: SavePhase.quietTime)
            if !Task.isCancelled { isSlow = true }
        }
        .haptic(.success, trigger: isDone) { !$0 && $1 }
    }

    @ViewBuilder private var label: some View {
        switch phase {
        case .idle:
            Text(title)
        case .slow:
            HStack(spacing: Spacing.s8) {
                ProgressView().controlSize(.small)
                Text(workingTitle)
            }
        case .done:
            HStack(spacing: Spacing.s8) {
                DrawnCheck(isDone: true, color: Palette.sobreLima, side: 16, isNew: true)
                Text("Guardado")
            }
            .foregroundStyle(Palette.sobreLima)
        }
    }
}

// MARK: - Cargando (A24) y cambio de pestaña (B4)

private struct AppearsAfterQuiet: ViewModifier {
    @State private var isVisible = false

    func body(content: Content) -> some View {
        content
            .opacity(isVisible ? 1 : 0)
            .task {
                try? await Task.sleep(for: SavePhase.quietTime)
                guard !Task.isCancelled else { return }
                withAnimation(Motion.rapido) { isVisible = true }
            }
    }
}

/// La pantalla que se abre en la barra de abajo se funde, sin deslizarse (B4).
private struct TabFade: ViewModifier {
    let isSelected: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var ink = 1.0

    func body(content: Content) -> some View {
        content
            .opacity(ink)
            .onChange(of: isSelected) { _, selected in
                guard selected else { return }
                ink = 0
                withAnimation(Motion.tinta(Motion.normal, reduceMotion: reduceMotion)) { ink = 1 }
            }
    }
}

extension View {
    /// Lo que dice que algo está cargando: los primeros 300 ms no sale, para no parpadear si llega enseguida (A24).
    func appearsAfterQuiet() -> some View { modifier(AppearsAfterQuiet()) }

    /// Una pestaña: al elegirla se funde en `normal`; con «Reducir movimiento», en 100 ms (B4).
    func tabFade(isSelected: Bool) -> some View { modifier(TabFade(isSelected: isSelected)) }
}
