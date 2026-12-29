import STMCore
import STMUI
import SwiftUI

// Lo que comparten los gráficos nuevos (GRAFICOS.md y G16 a G21 de animaciones.md, ORC-531): el reloj de su entrada, tocar una
// parte, la letra grande y lo que dice VoiceOver. Cada uno dibuja su cuadro a partir de los milisegundos que lleva; sin
// movimiento, o si ya entró hoy, el último. Como en Android (`ui/graficos/Plano.kt`).

enum ChartCurve {
    /// La curva de `Motion.grafico`: cubic-bezier(0.2, 0.8, 0.2, 1).
    static func grafico(_ x: Double) -> Double { bezier(x, 0.2, 0.8, 0.2, 1) }

    /// Salida suave de `rapido`.
    static func easeOut(_ x: Double) -> Double { bezier(x, 0, 0, 0.58, 1) }

    /// De 0 a 1, lo que lleva un tramo que empieza a los `start` ms y dura `length`, con su curva.
    static func part(_ ms: Double, from start: Double, length: Double, _ curve: (Double) -> Double = grafico) -> Double {
        curve(min(1, max(0, (ms - start) / length)))
    }

    /// «rapido»: 160 ms con salida suave. Lo usan los rótulos que aparecen.
    static func quick(_ ms: Double, from start: Double) -> Double { part(ms, from: start, length: 160, easeOut) }

    /// «soltar»: el muelle de rigidez 380 y freno 27, a los `ms` de empezar. Pasa un poco de 1 y vuelve.
    static func spring(_ ms: Double, stiffness: Double = 380, damping: Double = 27) -> Double {
        guard ms > 0 else { return 0 }
        let s = ms / 1000, w = stiffness.squareRoot(), z = damping / (2 * w), d = w * (1 - z * z).squareRoot()
        return 1 - exp(-z * w * s) * (cos(d * s) + z * w / d * sin(d * s))
    }

    /// Lo que una moneda está por encima de su sitio, de 1 (arriba) a 0, con un bote y otro más pequeño.
    static func bounce(_ x: Double) -> Double {
        let v = min(1, max(0, x))
        if v < 0.55 { return 1 - (v / 0.55) * (v / 0.55) }
        if v < 0.82 {
            let u = (v - 0.685) / 0.135
            return 0.07 * (1 - u * u)
        }
        let u = (v - 0.91) / 0.09
        return 0.015 * (1 - u * u)
    }

    private static func bezier(_ x: Double, _ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double) -> Double {
        if x <= 0 { return 0 }
        if x >= 1 { return 1 }
        func sample(_ t: Double, _ a: Double, _ b: Double) -> Double {
            let u = 1 - t
            return 3 * u * u * t * a + 3 * u * t * t * b + t * t * t
        }
        var lo = 0.0, hi = 1.0, t = x
        for _ in 0..<24 {
            t = (lo + hi) / 2
            if sample(t, x1, x2) < x { lo = t } else { hi = t }
        }
        return sample(t, y1, y2)
    }
}

/// Lo que queda de lo que no se ha tocado: el 32 % (G21).
let chartDimmed = 0.32

/// El reloj de la entrada de un gráfico nuevo: `content` recibe los milisegundos que lleva. Solo corre la primera vez del día
/// de `key` (y de `thing`); las demás, y con «Reducir movimiento», sale ya dibujado con un fundido de 100 ms. En las capturas y
/// las pruebas no hay `FirstTimeToday.app`: sale dibujado.
struct ChartClock<Content: View>: View {
    let key: String
    var thing: String?
    let today: CalendarDay
    /// Lo que dura entera, en milisegundos.
    let duration: Double
    @ViewBuilder let content: (Double) -> Content
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var start: Date?
    @State private var isShown = false

    var body: some View {
        Group {
            if let start {
                TimelineView(.animation) { context in
                    content(context.date.timeIntervalSince(start) * 1000)
                }
            } else {
                content(.infinity)
            }
        }
        .opacity(isShown ? 1 : 0)
        .onAppear {
            guard !isShown else { return }
            let pending = FirstTimeToday.app?.isPending(key, today: today, thing: thing) == true
            FirstTimeToday.app?.mark(key, today: today, thing: thing)
            if pending && !reduceMotion {
                start = .now
                isShown = true
            } else {
                withAnimation(pending ? Motion.fundido : nil) { isShown = true }
            }
        }
        .task(id: start) {
            guard start != nil else { return }
            try? await Task.sleep(for: .milliseconds(Int(duration) + 100))
            start = nil
        }
    }
}

/// Qué parte de un gráfico se ha tocado (G21): sale su nombre e importe y lo demás baja al 32 %. Tocarla otra vez, o fuera, lo
/// deshace. En Mac basta con pasar el puntero.
struct ChartTouch: Equatable {
    var chosen: Int?

    mutating func touch(_ index: Int?) {
        chosen = index == nil || index == chosen ? nil : index
    }

    /// La opacidad de la parte `index`.
    func ink(_ index: Int) -> Double { chosen == nil || chosen == index ? 1 : chartDimmed }
}

extension View {
    /// Toca (o, en Mac, pasa el puntero por) el gráfico: `find` dice qué parte hay en ese punto. Vibra al elegir.
    func chartTouch(_ touch: Binding<ChartTouch>, find: @escaping (CGPoint) -> Int?) -> some View {
        modifier(ChartTouchModifier(touch: touch, find: find))
    }
}

private struct ChartTouchModifier: ViewModifier {
    @Binding var touch: ChartTouch
    let find: (CGPoint) -> Int?

    func body(content: Content) -> some View {
        content
            .contentShape(Rectangle())
            #if os(macOS)
            .onContinuousHover { phase in
                withAnimation(Motion.rapido) {
                    switch phase {
                    case .active(let point): touch.chosen = find(point)
                    case .ended: touch.chosen = nil
                    }
                }
            }
            #else
            .onTapGesture(coordinateSpace: .local) { point in withAnimation(Motion.rapido) { touch.touch(find(point)) } }
            #endif
            .haptic(.selection, trigger: touch.chosen, condition: { _, new in new != nil })
    }
}

/// La línea de debajo del dibujo: el nombre y el importe de lo tocado o, si no hay nada, `hint`. No la lee VoiceOver: lo mismo
/// está en las filas de debajo.
/// Lo de debajo del dibujo: lo tocado o, si no hay nada, `hint`. Ocupa siempre el alto de lo más alto de `hint` y de `all` (lo que
/// se puede tocar, con su importe), así que al tocar no salta lo de debajo, como `PieDeToque` en Android. Lo reservado no se dibuja
/// y VoiceOver no lo lee: lo mismo está en las filas de debajo.
struct ChartFooter: View {
    let name: String?
    let amount: WrittenAmount?
    let hint: String
    var color = Palette.texto
    var color2 = Palette.texto2
    var all: [(name: String, amount: WrittenAmount?)] = []

    var body: some View {
        ZStack(alignment: .topLeading) {
            Text(hint).hidden()
            ForEach(all.indices, id: \.self) { Self.line(all[$0].name, all[$0].amount).hidden() }
            if let name {
                Self.line(name, amount).foregroundStyle(color)
            } else {
                Text(hint).foregroundStyle(color2)
            }
        }
        .textStyle(.detalle)
        .frame(maxWidth: .infinity, minHeight: 20, alignment: .leading)
        .accessibilityHidden(true)
    }

    /// Juntos solo si caben enteros en una línea; si no, el importe baja y el nombre pasa de línea entre palabras.
    static func line(_ name: String, _ amount: WrittenAmount?) -> some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 0) {
                Text(name).fontWeight(.semibold)
                if let amount {
                    Text(verbatim: " · ")
                    AmountText(amount)
                }
            }
            .fixedSize(horizontal: true, vertical: false)
            VStack(alignment: .leading, spacing: 2) {
                WholeWordsText(name).fontWeight(.semibold)
                if let amount { AmountText(amount) }
            }
        }
    }
}

/// Lo que dice VoiceOver de cada gráfico nuevo: una frase con su resultado (GRAFICOS.md, «Lector»). Con los importes ocultos dice
/// «importe oculto»; los nombres y los porcentajes se quedan.
enum ChartSpeech {
    static func amount(_ minor: Int) -> String {
        Money.display.hidesAmounts ? String(localized: "importe oculto") : Money(minor: minor).formatted()
    }

    /// «Vivienda, Supermercado y Regalos».
    static func list(_ names: [String]) -> String {
        names.count < 2 ? names.joined() : String(localized: "\(names.dropLast().joined(separator: ", ")) y \(names.last!)")
    }
}

extension DynamicTypeSize {
    /// Con la letra al 200 % (las de accesibilidad), el dibujo va sin rótulos y sus datos salen debajo, en filas.
    var isChartLarge: Bool { isAccessibilitySize }

    /// Lo más que crece la letra dentro de un dibujo: los días y los aros tienen un sitio fijo. Lo mismo, a tamaño completo, está
    /// en las filas de debajo.
    static let chartLabels = DynamicTypeSize.xxLarge
}
