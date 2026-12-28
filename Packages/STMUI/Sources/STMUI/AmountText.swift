import STMCore
import SwiftUI

/// El importe suelto: el de una fila, un total o una tarjeta (ORC-530). Es el único sitio que lo parte en sus dos pesos: el
/// signo y los euros en Outfit 700, la coma, los céntimos y el € en 400, sea cual sea el estilo. Ocupa siempre una línea y no
/// encoge; si no cabe al lado de su nombre, `BesideOrBelow` lo baja. Es un solo texto: VoiceOver lee el importe entero.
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
        return Text(Self.attributed(written, style: style))
            .tracking(style.tracking)
            .lineLimit(1)
            .fixedSize(horizontal: !shrinks, vertical: false)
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

/// Un nombre a la izquierda y su valor a la derecha. Si el valor ocupa más de `part` del ancho (un importe largo), o la letra es
/// de las grandes de accesibilidad, va debajo del nombre: así un importe nunca se parte ni encoge. El primer hijo es el nombre y
/// el segundo, el valor.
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

    /// Si un valor de `valueWidth` cabe al lado de su nombre en una fila de `width`.
    static func fitsBeside(valueWidth: CGFloat, width: CGFloat, part: CGFloat) -> Bool { valueWidth <= width * part }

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
        if !alwaysBelow, Self.fitsBeside(valueWidth: value.width, width: width, part: part) {
            let name = subviews[0].sizeThatFits(ProposedViewSize(width: max(0, width - value.width - spacing), height: nil))
            return Measure(beside: true, name: name, value: value)
        }
        return Measure(beside: false, name: subviews[0].sizeThatFits(ProposedViewSize(width: width, height: nil)), value: value)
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
            subviews[1].place(at: CGPoint(x: bounds.minX, y: bounds.minY + m.name.height + 2), anchor: .topLeading,
                              proposal: .unspecified)
        }
    }
}
