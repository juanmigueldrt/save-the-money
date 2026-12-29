import SwiftUI

/// Segmentos del diseño: cápsula `rellenoFuerte` con el elegido en una pastilla `superficie` con borde y en negrita.
/// Cada segmento ocupa al menos 44 pt de alto para el dedo. Si los textos no caben enteros, los segmentos se deslizan.
public struct CapsuleSegmented<Value: Hashable>: View {
    let title: String
    @Binding var selection: Value
    let options: [Value]
    let minHeight: CGFloat
    let fillsTrack: Bool
    let label: (Value) -> String

    /// `minHeight`: en la barra de una ventana de Mac, donde no hay dedo, `ControlSize.small`. Sin `fillsTrack`, la cápsula de
    /// fuera no lleva gris: la pone quien la usa (el cristal de la barra de Mac).
    public init(_ title: String, selection: Binding<Value>, options: [Value], minHeight: CGFloat = ControlSize.hitTarget,
                fillsTrack: Bool = true, label: @escaping (Value) -> String) {
        self.title = title
        _selection = selection
        self.options = options
        self.minHeight = minHeight
        self.fillsTrack = fillsTrack
        self.label = label
    }

    public var body: some View {
        ViewThatFits(in: .horizontal) {
            segments
            ScrollView(.horizontal) { segments }
                .scrollIndicators(.hidden)
        }
        .padding(2)
        .background(fillsTrack ? Palette.rellenoFuerte : .clear, in: Capsule())
        .clipShape(Capsule())
        .accessibilityElement(children: .contain)
        .accessibilityLabel(title)
    }

    private var segments: some View {
        HStack(spacing: 2) {
            ForEach(options, id: \.self) { option in
                let isSelected = option == selection
                Button {
                    withAnimation(.easeOut(duration: 0.18)) { selection = option }
                } label: {
                    Text(label(option))
                        .font((isSelected ? TextStyle.detalleFuerte : TextStyle.detalle).font)
                        .foregroundStyle(Palette.texto)
                        .lineLimit(1)
                        .fixedSize()
                        .padding(.horizontal, Spacing.s8)
                        .frame(maxWidth: .infinity, minHeight: minHeight - 4)
                        .background {
                            if isSelected {
                                Capsule()
                                    .fill(Palette.superficie)
                                    .strokeBorder(Palette.bordeControl, lineWidth: 1)
                            }
                        }
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isSelected ? .isSelected : [])
            }
        }
    }
}
