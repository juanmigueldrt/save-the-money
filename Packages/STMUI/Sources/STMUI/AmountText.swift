import STMCore
import SwiftUI

/// El importe suelto: el de una fila, un total o una tarjeta (ORC-530). Es el único sitio que lo parte en sus dos pesos: el
/// signo y los euros en Outfit 700, la coma, los céntimos y el € en 400, sea cual sea el estilo. Un importe nunca se corta ni se
/// sale: si no cabe al lado de su nombre, `BesideOrBelow` lo baja; si «X de Y» no cabe en una línea, pasa a dos entre los dos
/// importes (`lines`); y si un importe solo no cabe ni en todo el ancho (letras grandes de accesibilidad en un iPhone estrecho),
/// encoge lo justo, en una línea. VoiceOver lee el importe entero.
///
/// Su tamaño es el del `textStyle(_:)` que lo rodea, puesto antes o después.
public struct AmountText: View {
    let written: WrittenAmount
    let shrinks: Bool
    @Environment(\.textStyle) private var style
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    /// `shrinks`: solo en las tarjetas del panel, que tienen un tamaño fijo; encoge con el `minimumScaleFactor` de fuera.
    public init(_ written: WrittenAmount, shrinks: Bool = false) {
        self.written = written
        self.shrinks = shrinks
    }

    /// `signed`: con «+» en los positivos (`Money.signedWritten`).
    public init(_ money: Money, signed: Bool = false, shrinks: Bool = false) {
        self.init(signed ? money.signedWritten() : money.written(), shrinks: shrinks)
    }

    public var body: some View {
        // Leer el tamaño de letra vuelve a calcular el espacio entre letras al cambiarlo con la app abierta.
        _ = dynamicTypeSize
        if shrinks {
            return AnyView(line(written))
        }
        return AnyView(ViewThatFits(in: .horizontal) {
            line(written).fixedSize(horizontal: true, vertical: false)
            VStack(alignment: .leading, spacing: 0) {
                ForEach(Array(Self.lines(written).enumerated()), id: \.offset) { _, piece in
                    line(piece).minimumScaleFactor(Self.smallestScale)
                }
            }
        }
        // En un `HStack`, el importe pide su ancho antes que el nombre, como cuando era de tamaño fijo.
        .layoutPriority(1)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(written.text)))
    }

    /// Lo menos que encoge un importe que solo no cabe: con el tamaño de accesibilidad máximo, «−1.234.567,89 €» en un iPhone de
    /// 375 puntos se queda en algo más de la mitad; por debajo de esto se cortaría.
    static let smallestScale: CGFloat = 0.3

    private func line(_ written: WrittenAmount) -> some View {
        Text(Self.attributed(written, style: style))
            .tracking(style.tracking)
            .lineLimit(1)
    }

    /// Los renglones de un importe que no cabe en una línea: uno por importe, cortando solo en el espacio que los separa. Lo que
    /// los une («de») empieza el renglón del segundo, y lo que va pegado («/mes») sigue con el suyo.
    static func lines(_ written: WrittenAmount) -> [WrittenAmount] {
        var lines: [[WrittenAmount.Part]] = []
        var current: [WrittenAmount.Part] = []
        for part in written.parts {
            guard part.kind == .text, current.contains(where: { $0.kind != .text }),
                  let space = part.text.firstIndex(where: \.isWhitespace) else {
                current.append(part)
                continue
            }
            let head = part.text[..<space]
            let tail = part.text[space...].drop(while: \.isWhitespace)
            if !head.isEmpty { current.append(.init(.text, String(head))) }
            lines.append(current)
            current = tail.isEmpty ? [] : [.init(.text, String(tail))]
        }
        if !current.isEmpty { lines.append(current) }
        return lines.map(WrittenAmount.init(parts:))
    }

    /// Los tramos del importe con su letra.
    static func attributed(_ written: WrittenAmount, style: TextStyle) -> AttributedString {
        written.runs.reduce(into: AttributedString()) { text, run in
            var piece = AttributedString(run.text)
            piece.font = style.amount(strong: run.strong)
            text += piece
        }
    }
}

/// Un nombre a la izquierda y su valor a la derecha. Si el valor ocupa más de `part` del ancho (un importe largo), si al nombre
/// no le queda sitio para su palabra más larga, o si la letra es de las grandes de accesibilidad, va debajo del nombre, con todo
/// el ancho de la fila. El primer hijo es el nombre y el segundo, el valor. La palabra más larga la sabe un `WholeWordsText`
/// del nombre, que tampoco se parte con todo el ancho.
public struct BesideOrBelow<Content: View>: View {
    let spacing: CGFloat
    let part: CGFloat
    let content: Content
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    public init(spacing: CGFloat = Spacing.s12, part: CGFloat = 0.6, @ViewBuilder content: () -> Content) {
        self.spacing = spacing
        self.part = part
        self.content = content()
    }

    public var body: some View {
        BesideOrBelowLayout(spacing: spacing, part: part, alwaysBelow: dynamicTypeSize.isAccessibilitySize) { content }
    }
}

struct BesideOrBelowLayout: Layout {
    var spacing: CGFloat
    var part: CGFloat
    var alwaysBelow: Bool

    /// Si un valor de `valueWidth` cabe al lado de su nombre en una fila de `width`: ocupa como mucho `part` de ella y, con el
    /// `spacing` entre los dos, deja sitio a la palabra más larga del nombre (`word`). Si no, el nombre se partiría dentro de una
    /// palabra. Como `cabeAlLado` de Android.
    static func fitsBeside(valueWidth: CGFloat, width: CGFloat, part: CGFloat, word: CGFloat = 0, spacing: CGFloat = 0) -> Bool {
        valueWidth <= width * part && word <= width - valueWidth - spacing
    }

    private struct Measure {
        var beside: Bool
        var name: CGSize
        var value: CGSize
    }

    private func measure(_ proposal: ProposedViewSize, _ subviews: Subviews) -> Measure? {
        guard subviews.count == 2 else { return nil }
        let value = subviews[1].sizeThatFits(.unspecified)
        guard let width = proposal.width, width.isFinite else {
            return Measure(beside: true, name: subviews[0].sizeThatFits(.unspecified), value: value)
        }
        // Lo que no se puede partir del nombre: con ancho cero, un `WholeWordsText` mide su palabra más larga.
        let word = subviews[0].sizeThatFits(ProposedViewSize(width: 0, height: nil)).width
        if !alwaysBelow, Self.fitsBeside(valueWidth: value.width, width: width, part: part, word: word, spacing: spacing) {
            let name = subviews[0].sizeThatFits(ProposedViewSize(width: max(0, width - value.width - spacing), height: nil))
            return Measure(beside: true, name: name, value: value)
        }
        let below = subviews[1].sizeThatFits(ProposedViewSize(width: width, height: nil))
        return Measure(beside: false, name: subviews[0].sizeThatFits(ProposedViewSize(width: width, height: nil)), value: below)
    }

    public func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let m = measure(proposal, subviews) else { return .zero }
        if m.beside {
            return CGSize(width: proposal.width ?? (m.name.width + spacing + m.value.width), height: max(m.name.height, m.value.height))
        }
        return CGSize(width: proposal.width ?? max(m.name.width, m.value.width), height: m.name.height + 2 + m.value.height)
    }

    public func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard let m = measure(ProposedViewSize(width: bounds.width, height: nil), subviews) else { return }
        if m.beside {
            subviews[0].place(at: CGPoint(x: bounds.minX, y: bounds.midY), anchor: .leading,
                              proposal: ProposedViewSize(width: m.name.width, height: nil))
            subviews[1].place(at: CGPoint(x: bounds.maxX, y: bounds.midY), anchor: .trailing, proposal: .unspecified)
        } else {
            subviews[0].place(at: CGPoint(x: bounds.minX, y: bounds.minY), anchor: .topLeading,
                              proposal: ProposedViewSize(width: bounds.width, height: nil))
            // Con el ancho de la fila: así un importe que no cabe ni debajo pasa a dos líneas o encoge en vez de salirse.
            subviews[1].place(at: CGPoint(x: bounds.minX, y: bounds.minY + m.name.height + 2), anchor: .topLeading,
                              proposal: ProposedViewSize(width: bounds.width, height: nil))
        }
    }
}

/// Un texto que nunca se parte dentro de una palabra (ORC-530, como `TituloSinPartir` de Android): pasa de línea entre palabras
/// y, si su palabra más larga no cabe sola en una línea, encoge lo justo, sin tope. Lleva el tipo de letra de fuera.
public struct WholeWordsText: View {
    let text: String

    /// Un texto del catálogo, como `Text("…")`.
    public init(_ text: LocalizedStringResource) { self.text = String(localized: text) }

    /// Un texto ya hecho (un nombre, un título calculado), como `Text(verbatim:)`.
    @_disfavoredOverload public init(_ text: some StringProtocol) { self.text = String(text) }

    public var body: some View {
        WholeWordsLayout {
            Text(verbatim: text).minimumScaleFactor(0.01)
            // Sus palabras, una por línea y sin partir: lo ancho de la más larga.
            VStack(alignment: .leading, spacing: 0) {
                ForEach(Array(text.split(whereSeparator: \.isWhitespace).enumerated()), id: \.offset) { Text(verbatim: String($0.element)).fixedSize() }
            }
            .hidden()
            .accessibilityHidden(true)
        }
    }
}

/// El texto (primer hijo) y sus palabras ocultas (segundo). Con ancho cero mide la palabra más larga, para `BesideOrBelow`.
struct WholeWordsLayout: Layout {
    /// Cuánto encoge para que una palabra de `word` quepa en `width`: lo justo, sin tope.
    static func scale(width: CGFloat, word: CGFloat) -> CGFloat { word > width ? max(0, width) / word : 1 }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard subviews.count == 2 else { return .zero }
        let word = subviews[1].sizeThatFits(.unspecified).width
        guard let width = proposal.width, width.isFinite else { return subviews[0].sizeThatFits(proposal) }
        if width <= 0 { return CGSize(width: word, height: subviews[0].sizeThatFits(ProposedViewSize(width: word, height: nil)).height) }
        let scale = Self.scale(width: width, word: word)
        if scale >= 1 { return subviews[0].sizeThatFits(ProposedViewSize(width: width, height: nil)) }
        // A esa escala, en ese ancho: ninguna palabra se parte. Con ese alto, el texto encoge (`minimumScaleFactor`) lo mismo.
        let natural = subviews[0].sizeThatFits(ProposedViewSize(width: width / scale, height: nil))
        return CGSize(width: min(width, natural.width * scale), height: natural.height * scale)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard subviews.count == 2 else { return }
        subviews[0].place(at: CGPoint(x: bounds.midX, y: bounds.midY), anchor: .center,
                          proposal: ProposedViewSize(width: bounds.width, height: bounds.height))
        subviews[1].place(at: bounds.origin, proposal: .unspecified)
    }
}
