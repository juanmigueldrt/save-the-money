import SwiftUI
import STMUI

/// «Save the Money» en una línea, como dibujo: el nombre ya no se escribe ni lleva el icono al lado. Sale del catálogo
/// (`Logotipo`, con su versión para oscuro); la moneda es `moneda` y no cambia con la pareja de colores. Si no cabe, se
/// encoge: la guía pide al menos 140 de ancho, y con 16 de alto mide 187. VoiceOver lo lee como el nombre de la app.
struct Logotipo: View {
    var height: CGFloat = 16

    /// Ancho entre alto del dibujo (1000 × 85,6).
    static let aspectRatio: CGFloat = 1000 / 85.6

    var body: some View {
        Image("Logotipo")
            .resizable()
            .scaledToFit()
            .frame(maxWidth: height * Self.aspectRatio, maxHeight: height)
            .accessibilityLabel(Text(verbatim: "Save the Money"))
    }
}

/// Dos botones juntos («Cancelar» y «Guardar»): a la par, cada uno en su mitad, solo si a los dos les cabe en ella su palabra
/// más larga; si no, uno debajo del otro con todo el ancho. Así ninguna palabra se parte. La palabra más larga la mide un
/// `WholeWordsText` en la etiqueta, que con ancho cero da su ancho (con el margen del botón, si lo tiene). Con uno solo, todo el
/// ancho.
struct ButtonPair<Content: View>: View {
    var spacing: CGFloat = Spacing.s8
    @ViewBuilder let content: Content

    var body: some View {
        ButtonPairLayout(spacing: spacing) { content }.environment(\.fillsPairHeight, true)
    }
}

extension EnvironmentValues {
    /// Dentro de `ButtonPair`: el botón llena el alto que le dan, para que a la par los dos midan lo que el más alto.
    @Entry var fillsPairHeight = false
}

/// Lo que coloca `ButtonPair`. Sus botones necesitan `fillsPairHeight` para tener los dos el mismo alto.
struct ButtonPairLayout: Layout {
    var spacing: CGFloat = Spacing.s8

    /// Si los botones caben a la par en `width`: la palabra más larga de cada uno (`words`) cabe en su mitad.
    static func sideBySide(words: [CGFloat], width: CGFloat, spacing: CGFloat) -> Bool {
        let half = (width - spacing * CGFloat(max(0, words.count - 1))) / CGFloat(max(1, words.count))
        return words.allSatisfy { $0 <= half }
    }

    private func isSideBySide(_ width: CGFloat?, _ subviews: Subviews) -> Bool {
        guard let width, width.isFinite, subviews.count > 1 else { return subviews.count > 1 }
        let words = subviews.map { $0.sizeThatFits(ProposedViewSize(width: 0, height: nil)).width }
        return Self.sideBySide(words: words, width: width, spacing: spacing)
    }

    private func slot(_ width: CGFloat?, _ count: Int, side: Bool) -> CGFloat? {
        guard let width, width.isFinite else { return nil }
        return side ? (width - spacing * CGFloat(count - 1)) / CGFloat(count) : width
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard !subviews.isEmpty else { return .zero }
        let side = isSideBySide(proposal.width, subviews)
        let width = slot(proposal.width, subviews.count, side: side)
        let sizes = subviews.map { $0.sizeThatFits(ProposedViewSize(width: width, height: nil)) }
        let gaps = spacing * CGFloat(subviews.count - 1)
        if side {
            return CGSize(width: proposal.width ?? sizes.map(\.width).reduce(gaps, +), height: sizes.map(\.height).max() ?? 0)
        }
        return CGSize(width: proposal.width ?? sizes.map(\.width).max() ?? 0, height: sizes.map(\.height).reduce(gaps, +))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let side = isSideBySide(bounds.width, subviews)
        let width = slot(bounds.width, subviews.count, side: side) ?? bounds.width
        // A la par, los dos con el alto del más alto.
        let tallest = side ? subviews.map { $0.sizeThatFits(ProposedViewSize(width: width, height: nil)).height }.max() : nil
        var point = bounds.origin
        for subview in subviews {
            let proposal = ProposedViewSize(width: width, height: tallest)
            let size = subview.sizeThatFits(proposal)
            if side {
                subview.place(at: CGPoint(x: point.x, y: bounds.midY), anchor: .leading, proposal: proposal)
                point.x += width + spacing
            } else {
                subview.place(at: point, proposal: proposal)
                point.y += size.height + spacing
            }
        }
    }
}

/// Botón principal del diseño: píldora `acento` maciza de 50 pt a ancho completo, con texto `sobreAcento`
/// (blanco). Sin sombra en reposo.
struct PrimaryButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.fillsPairHeight) private var fillsHeight
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(TextStyle.cuerpoFuerte.font)
            .foregroundStyle(Palette.sobreAcento)
            .frame(maxWidth: .infinity, minHeight: ControlSize.large, maxHeight: fillsHeight ? .infinity : nil)
            .background(configuration.isPressed ? Palette.acentoFuerte : Palette.acento, in: Capsule())
            // Desactivado: todo al 40 %.
            .opacity(isEnabled ? 1 : 0.4)
            .contentShape(Capsule())
            .pressScale(configuration.isPressed, reduceMotion: reduceMotion)
    }
}

/// Botón secundario del diseño: píldora `relleno` con texto `texto`. El que borra, en `errorSuave` y `error`.
struct SecondaryButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var isDestructive = false
    @Environment(\.fillsPairHeight) private var fillsHeight
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.strongFill) private var strongFill

    /// Su gris y su opacidad: pulsado, `rellenoFuerte`; dentro de una hoja de cristal ya está en `rellenoFuerte` en reposo, así
    /// que pulsado baja al 70 %, como el que borra.
    static func look(pressed: Bool, strong: Bool, destructive: Bool) -> (fill: Color, opacity: Double) {
        if destructive { return (Palette.errorSuave, pressed ? 0.7 : 1) }
        return (pressed ? Palette.rellenoFuerte : Palette.relleno(strong: strong), pressed && strong ? 0.7 : 1)
    }

    func makeBody(configuration: Configuration) -> some View {
        let look = Self.look(pressed: configuration.isPressed, strong: strongFill, destructive: isDestructive)
        configuration.label
            .font(TextStyle.cuerpoFuerte.font)
            .foregroundStyle(isDestructive ? Palette.error : Palette.texto)
            .frame(maxWidth: .infinity, minHeight: ControlSize.large, maxHeight: fillsHeight ? .infinity : nil)
            .background(look.fill, in: Capsule())
            .opacity(isEnabled ? look.opacity : 0.4)
            .contentShape(Capsule())
            .pressScale(configuration.isPressed, reduceMotion: reduceMotion)
    }
}

/// Botón de texto del diseño: subrayado y en `texto`. Nunca de color: el texto de color es gasto, y nada más.
struct TextButtonStyle: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(TextStyle.cuerpoFuerte.font)
            .underline()
            .foregroundStyle(Palette.texto)
            .padding(.horizontal, Spacing.s12)
            .frame(minHeight: ControlSize.hitTarget)
            .opacity(isEnabled ? (configuration.isPressed ? 0.6 : 1) : 0.4)
            .contentShape(Capsule())
    }
}

/// Píldora que mide lo que su texto: los botones de dentro de una tarjeta y los de la cabecera. En `relleno`, dentro de una
/// hoja de cristal pasa a `rellenoFuerte`.
struct PillButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var fill: Color
    var foreground: Color
    var minHeight: CGFloat = STMUI.ControlSize.hitTarget
    /// Tinte del Liquid Glass si va suelto en la barra de Mac; nil, macizo en `fill`.
    var glass: Color?
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.strongFill) private var strongFill
    @Environment(\.fillsPairHeight) private var fillsHeight

    static var accent: PillButtonStyle { PillButtonStyle(fill: Palette.acento, foreground: Palette.sobreAcento) }
    static let secondary = PillButtonStyle(fill: Palette.relleno, foreground: Palette.texto)
    static let contrast = PillButtonStyle(fill: Palette.contraste, foreground: Palette.sobreContraste)

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(TextStyle.detalleFuerte.font)
            .foregroundStyle(foreground)
            .padding(.horizontal, Spacing.s16)
            .frame(minHeight: minHeight, maxHeight: fillsHeight ? .infinity : nil)
            .modifier(PillFill(fill: fill == Palette.relleno ? Palette.relleno(strong: strongFill) : fill, glass: glass))
            .opacity(isEnabled ? (configuration.isPressed ? 0.7 : 1) : 0.4)
            .contentShape(Capsule())
            .pressScale(configuration.isPressed, reduceMotion: reduceMotion)
    }
}

private struct CircleFill: ViewModifier {
    let fill: Color
    let glass: Bool

    func body(content: Content) -> some View {
        if glass { content.cristal(Palette.liquido, solid: fill, in: Circle(), interactive: true) } else { content.background(fill, in: Circle()) }
    }
}

private struct PillFill: ViewModifier {
    let fill: Color
    let glass: Color?

    func body(content: Content) -> some View {
        if let glass { content.cristal(glass, solid: fill, in: Capsule(), interactive: true) } else { content.background(fill, in: Capsule()) }
    }
}

/// Botón redondo de icono: 44 en iPhone y 32 en Mac, donde el puntero no necesita más. En `relleno`, dentro de una hoja de
/// cristal pasa a `rellenoFuerte`.
struct CircleButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var fill: Color = Palette.superficie
    var foreground: Color = Palette.texto
    /// Suelto encima del contenido (cabecera del móvil, barra de Mac): Liquid Glass; macizo, `fill`.
    var glass = false
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.strongFill) private var strongFill

    #if os(macOS)
    static let side = STMUI.ControlSize.small
    #else
    static let side = STMUI.ControlSize.hitTarget
    #endif

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .labelStyle(.iconOnly)
            .font(.system(size: Self.side * 0.4, weight: .semibold))
            .foregroundStyle(foreground)
            .frame(width: Self.side, height: Self.side)
            .modifier(CircleFill(fill: fill == Palette.relleno ? Palette.relleno(strong: strongFill) : fill, glass: glass))
            .opacity(isEnabled ? (configuration.isPressed ? 0.7 : 1) : 0.4)
            .contentShape(Circle())
            .pressScale(configuration.isPressed, reduceMotion: reduceMotion)
    }
}

/// «Chip» del diseño: píldora con borde; el elegido, en `contraste` y con ✓.
struct ChipButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var isSelected = false
    /// Dentro de la cápsula de cristal de la barra de Mac: las no elegidas, sin fondo ni filo.
    var onGlass = false

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: Spacing.s4) {
            if isSelected { Image(systemName: "checkmark").accessibilityHidden(true) }
            configuration.label
        }
        .font(TextStyle.detalleFuerte.font)
        .foregroundStyle(isSelected ? Palette.sobreContraste : Palette.texto)
        .padding(.horizontal, Spacing.s12)
        // Con letra grande, el texto no toca el borde.
        .padding(.vertical, Spacing.s4)
        .frame(minHeight: ControlSize.small)
        .background(isSelected ? Palette.contraste : onGlass ? .clear : Palette.superficie, in: Capsule())
        .overlay { if !isSelected, !onGlass { Capsule().strokeBorder(Palette.bordeControl, lineWidth: 1) } }
        .opacity(configuration.isPressed ? 0.6 : 1)
        // Se ve de 32 y su zona táctil es de 44.
        .contentShape(Rectangle().inset(by: -6))
        .pressScale(configuration.isPressed, reduceMotion: reduceMotion)
    }
}

/// Interruptor del diseño: encendido, en `acento`. El tinte general es `texto`, que en oscuro lo dejaría blanco
/// sobre blanco.
struct AccentToggleStyle: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View {
        Toggle(configuration).tint(Palette.acento)
    }
}

/// Campo con etiqueta encima: `superficie` de 44 pt con radio `interior` y borde `bordeControl`.
struct LabeledField<Field: View>: View {
    let label: String
    @ViewBuilder var field: Field

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: Radius.interior, style: .continuous)
        VStack(alignment: .leading, spacing: Spacing.s8) {
            Text(label)
                .font(TextStyle.cuerpoFuerte.font)
                .foregroundStyle(Palette.texto)
            field
                // En Mac el campo trae su propio marco, que quedaba dentro del nuestro.
                .textFieldStyle(.plain)
                .font(TextStyle.cuerpo.font)
                .padding(.horizontal, Spacing.s16)
                .frame(minHeight: ControlSize.regular)
                .background(Palette.superficie, in: shape)
                .overlay(shape.strokeBorder(Palette.bordeControl, lineWidth: 1))
        }
    }
}

/// Mensaje de error bajo un formulario: en `error` y siempre con icono, porque el rojo queda cerca del frambuesa del gasto.
struct ErrorText: View {
    let message: String?

    var body: some View {
        if let message {
            Label(message, systemImage: "exclamationmark.circle")
                .font(TextStyle.cuerpo.font)
                .foregroundStyle(Palette.error)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityAddTraits(.isStaticText)
        }
    }
}

/// Aviso de que la app funciona sin servidor.
struct DemoBanner: View {
    var body: some View {
        Text("Modo demo: los datos se borran al cerrar la app.")
            .font(Typography.footnote)
            .foregroundStyle(Palette.labelSecondary)
            .frame(maxWidth: .infinity)
            .padding(.vertical, Spacing.s8)
            .background(Palette.fill)
    }
}

extension View {
    /// Teclado y autocorrección apropiados para nombres de usuario y códigos.
    func plainIdentifierInput() -> some View {
        #if os(iOS)
        self.textInputAutocapitalization(.never).autocorrectionDisabled()
        #else
        self.autocorrectionDisabled()
        #endif
    }

    /// Márgenes de página del manual (16 en iPhone, 20 en ventanas anchas) y un
    /// ancho máximo de 1200 para que en Mac las tarjetas no se estiren de lado a lado.
    func pageLayout() -> some View {
        #if os(macOS)
        padding(Spacing.s20)
            .frame(maxWidth: 1200, alignment: .leading)
            .frame(maxWidth: .infinity)
        #else
        padding(Spacing.s16)
        #endif
    }

    /// Alto de un gráfico: el dado en iPhone y más alto en Mac, donde la página es
    /// mucho más ancha y un gráfico bajo se ve aplastado.
    func chartHeight(_ phone: CGFloat) -> some View {
        #if os(macOS)
        frame(height: max(phone * 1.6, 300))
        #else
        frame(height: phone)
        #endif
    }

    /// Ancho cómodo para formularios en Mac y iPad.
    func formWidth() -> some View {
        frame(maxWidth: 420)
    }

    /// Barra común de los formularios: «Cancelar» y «Guardar», que no se puede pulsar dos veces y, si tarda, dice «Guardando…».
    /// Con `isDone`, ya está guardado: se llena de lima con su ✓ antes de cerrar (B2).
    func formToolbar(isWorking: Bool, isDone: Bool = false, cancel: @escaping () -> Void,
                     save: @escaping @MainActor () async -> Void) -> some View {
        toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { cancel() } }
            ToolbarItem(placement: .confirmationAction) {
                SaveButton(title: String(localized: "Guardar"), isWorking: isWorking, isDone: isDone) { Task { await save() } }
            }
        }
    }
}

/// Dos columnas cuando caben (Mac, iPad en horizontal) y una sola en iPhone.
struct AdaptiveColumns<Leading: View, Trailing: View>: View {
    var spacing: CGFloat = Spacing.s24
    @ViewBuilder var leading: Leading
    @ViewBuilder var trailing: Trailing

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .top, spacing: Spacing.s16) {
                leading.frame(minWidth: 380, maxWidth: .infinity, alignment: .topLeading)
                trailing.frame(minWidth: 380, maxWidth: .infinity, alignment: .topLeading)
            }
            VStack(alignment: .leading, spacing: spacing) {
                leading
                trailing
            }
        }
    }
}
