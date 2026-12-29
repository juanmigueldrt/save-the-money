import SwiftUI
import STMCore
import STMUI

/// Lo que una tarjeta sabe de su sitio.
struct CardContext {
    var size: WidgetSize
    var tone: CardTone
    /// Letra grande: una columna y alto libre. El 1x1 y el 2x1 salen igual; el 2x2 conserva su detalle.
    var isFree: Bool
    var isEditing = false
    /// Es la que se está arrastrando.
    var isLifted = false
    /// Abre la sección de la tarjeta.
    var open: () -> Void = {}
    /// Los botones de la cabecera mientras se edita: tamaño y «Más opciones».
    var controls = AnyView(EmptyView())

    /// 1x1: no caben los rótulos.
    var isShort: Bool { size == .small && !isFree }
}

/// El marco de una tarjeta: fondo, borde de su estado y cabecera. Al ver, toda ella abre su sección; al editar, lo de dentro no
/// se toca y la cabecera lleva los mandos.
struct CardFrame<Content: View>: View {
    let context: CardContext
    let title: String
    var systemImage: String?
    /// Un dato corto al lado de la flecha; al editar deja sitio a los mandos.
    var detail: String?
    /// Un importe corto en el mismo sitio.
    var amount: Money?
    /// Vacía o con error, la tarjeta solo tiene su botón.
    var opens = true
    @ViewBuilder var content: Content

    var body: some View {
        if opens, !context.isEditing {
            Button(action: context.open) { face(opens: true) }
                .buttonStyle(CardPressStyle(tone: context.tone))
        } else {
            face(opens: false)
                .background(context.tone.fill, in: CardShape.shape)
                .overlay { editBorder }
        }
    }

    private func face(opens: Bool) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s4) {
            CardHeader(context: context, title: title, systemImage: systemImage, detail: detail, amount: amount, opens: opens)
            content
        }
        .foregroundStyle(context.tone.text)
        .padding(Spacing.s16)
        .frame(maxWidth: .infinity, maxHeight: context.isFree ? nil : .infinity, alignment: .topLeading)
        .contentShape(CardShape.shape)
    }

    @ViewBuilder private var editBorder: some View {
        if context.isLifted {
            CardShape.shape.strokeBorder(Palette.acento, lineWidth: 3)
        } else if context.isEditing {
            CardShape.shape.strokeBorder(context.tone.border, style: StrokeStyle(lineWidth: 1.5, dash: [6, 4]))
        }
    }
}

enum CardShape {
    static let shape = RoundedRectangle(cornerRadius: Radius.tarjeta, style: .continuous)
}

/// Pulsada: relleno más oscuro, borde de 2 y encoge al 98 %. Con el cursor encima (Mac): borde de 1,5 y flecha rellena.
struct CardPressStyle: ButtonStyle {
    let tone: CardTone
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isHovered = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .environment(\.isCardHovered, isHovered)
            .background(configuration.isPressed ? tone.inner : tone.fill, in: CardShape.shape)
            .overlay {
                if configuration.isPressed {
                    CardShape.shape.strokeBorder(tone.text, lineWidth: 2)
                } else if isHovered {
                    CardShape.shape.strokeBorder(tone.border, lineWidth: 1.5)
                }
            }
            .pressScale(configuration.isPressed, reduceMotion: reduceMotion)
            .onHover { isHovered = $0 }
    }
}

private struct CardHoveredKey: EnvironmentKey { static let defaultValue = false }

private extension EnvironmentValues {
    var isCardHovered: Bool {
        get { self[CardHoveredKey.self] }
        set { self[CardHoveredKey.self] = newValue }
    }
}

private struct CardHeader: View {
    let context: CardContext
    let title: String
    let systemImage: String?
    let detail: String?
    let amount: Money?
    let opens: Bool
    @Environment(\.isCardHovered) private var isHovered

    var body: some View {
        HStack(spacing: Spacing.s8) {
            if context.isEditing, !context.isShort {
                DragGrip()
            } else if let systemImage {
                Image(systemName: systemImage)
                    .font(TextStyle.cuerpo.font)
                    .accessibilityHidden(true)
            }
            Text(title)
                .textStyle(context.isShort ? (context.isEditing ? .detalleFuerte : .cabeceraCorta) : .cabecera)
                .lineLimit(context.isFree ? nil : 1)
                .minimumScaleFactor(0.8)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityAddTraits(.isHeader)
            if context.isEditing {
                context.controls
            } else if opens, !context.isShort {
                if let detail { Text(detail).textStyle(.detalle).foregroundStyle(context.tone.text2) }
                if let amount { SignedAmount(amount: amount, tone: context.tone, style: .detalleFuerte, glyph: 8) }
                // Toda la tarjeta abre: la flecha solo lo enseña.
                Image(systemName: "arrow.up.right")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(isHovered ? context.tone.fill : context.tone.text)
                    .frame(width: 32, height: 32)
                    .background(isHovered ? context.tone.text : context.tone.inner, in: Circle())
                    .accessibilityHidden(true)
            }
        }
        .frame(minHeight: context.isShort && !context.isEditing ? 24 : 32)
    }
}

/// El tirador: seis puntos. No hay un símbolo del sistema con esa forma.
struct DragGrip: View {
    var body: some View {
        HStack(spacing: 3) {
            ForEach(0..<2, id: \.self) { _ in
                VStack(spacing: 3) {
                    ForEach(0..<3, id: \.self) { _ in Circle().frame(width: 3, height: 3) }
                }
            }
        }
        .accessibilityHidden(true)
    }
}

/// El hueco que ocupará la tarjeta que se arrastra.
struct DropHole: View {
    let size: WidgetSize

    var body: some View {
        VStack(spacing: Spacing.s4) {
            Image(systemName: "arrow.up.and.down.and.arrow.left.and.right")
                .font(.system(size: 20))
            Text("Suelta aquí").textStyle(.cuerpoFuerte)
            Text(size.label).textStyle(.detalle).foregroundStyle(Palette.texto2)
        }
        .foregroundStyle(Palette.texto)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Palette.acentoSuave, in: CardShape.shape)
        .overlay(CardShape.shape.strokeBorder(Palette.acento, style: StrokeStyle(lineWidth: 2, dash: [8, 6])))
        .accessibilityHidden(true)
    }
}

/// Lo que dibuja una tarjeta cargando: una cifra con filas, los días de Pagos o las barras de Comparar.
enum SkeletonShape {
    case figures, days, bars
}

/// Cargando: la forma de la tarjeta, sin moverse ni brillar. Sale a los 300 ms, para no parpadear.
struct CardSkeleton: View {
    let context: CardContext
    let title: String
    var shape = SkeletonShape.figures
    @State private var isVisible = false

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            HStack {
                bar(width: context.isShort ? 84 : 110, height: 16)
                Spacer()
                if !context.isShort { Circle().fill(color).frame(width: 32, height: 32) }
            }
            .frame(minHeight: 24)
            if !isDays, !isBars { bar(width: context.isShort ? 110 : 180, height: context.isShort ? 24 : 32) }
            if isBars {
                GeometryReader { proxy in
                    HStack(alignment: .bottom, spacing: Spacing.s8) {
                        ForEach([0.55, 0.37, 0.48, 0.28], id: \.self) { bar(height: proxy.size.height * $0 * (context.size == .large ? 1 : 1.6)) }
                    }
                    .frame(maxHeight: .infinity, alignment: .bottom)
                }
            } else if isDays {
                ForEach(0..<(context.size == .large ? 5 : 1), id: \.self) { _ in
                    HStack(spacing: 0) {
                        ForEach(0..<7, id: \.self) { _ in Circle().fill(color).frame(height: 32).frame(maxWidth: .infinity) }
                    }
                }
                Spacer(minLength: 0)
            } else if context.size == .large, !context.isFree {
                ForEach(0..<4, id: \.self) { _ in
                    HStack(spacing: Spacing.s12) {
                        Circle().fill(color).frame(width: 32, height: 32)
                        bar(height: 14)
                        bar(width: 56, height: 14)
                    }
                    .frame(maxHeight: .infinity)
                }
            } else {
                Spacer(minLength: Spacing.s24)
            }
            bar(width: isBars ? 140 : nil, height: isBars ? 10 : 14)
            if !isDays, !isBars { bar(width: context.isShort ? 72 : 160, height: 14) }
        }
        .padding(Spacing.s16)
        .frame(maxWidth: .infinity, maxHeight: context.isFree ? nil : .infinity, alignment: .topLeading)
        .background(context.tone.fill, in: CardShape.shape)
        .task {
            try? await Task.sleep(for: .milliseconds(300))
            isVisible = true
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title)
        .accessibilityValue("Cargando…")
    }

    private var isDays: Bool { shape == .days && !context.isShort && !context.isFree }
    private var isBars: Bool { shape == .bars && !context.isShort && !context.isFree }
    private var color: Color { isVisible ? context.tone.skeleton : .clear }

    private func bar(width: CGFloat? = nil, height: CGFloat) -> some View {
        RoundedRectangle(cornerRadius: 8, style: .continuous).fill(color).frame(maxWidth: width ?? .infinity).frame(height: height)
    }
}

/// Vacía o con error: una frase y una sola acción. En 1x1 no caben el título ni el `detail`.
struct CardMessage: View {
    let context: CardContext
    let kind: WidgetKind
    let text: String
    let detail: String
    let action: String
    var isError = false
    /// Si no es el de su tarjeta del panel.
    var title: String?
    let perform: () -> Void

    var body: some View {
        // En 2x2 va centrado y con el icono grande.
        let centered = context.size == .large && !context.isFree
        let icon = isError ? "exclamationmark.circle" : kind.systemImage
        CardFrame(context: context, title: context.isShort && !context.isEditing ? "" : title ?? kind.title,
                  systemImage: centered ? nil : icon, opens: false) {
            VStack(alignment: centered ? .center : .leading, spacing: Spacing.s4) {
                if centered {
                    Spacer(minLength: 0)
                    Image(systemName: icon).font(.system(size: 40)).padding(.bottom, Spacing.s8).accessibilityHidden(true)
                }
                Text(text).textStyle(centered ? .encabezado : .cuerpoFuerte)
                if !context.isShort { Text(detail).textStyle(.cuerpo).foregroundStyle(context.tone.text2) }
                if centered { Spacer().frame(height: Spacing.s12) } else { Spacer(minLength: context.isFree ? Spacing.s8 : 0) }
                Button(action: perform) {
                    HStack(spacing: Spacing.s4) {
                        if isError { Image(systemName: "arrow.clockwise").accessibilityHidden(true) }
                        Text(action)
                    }
                    .frame(maxWidth: context.isShort ? .infinity : nil)
                }
                .buttonStyle(buttonStyle)
                .disabled(context.isEditing)
                if centered { Spacer(minLength: 0) }
            }
            .multilineTextAlignment(centered ? .center : .leading)
            .frame(maxWidth: .infinity, maxHeight: context.isFree ? nil : .infinity, alignment: centered ? .center : .topLeading)
        }
    }

    private var buttonStyle: PillButtonStyle {
        if context.tone == .contrast { return PillButtonStyle(fill: Palette.sobreContraste, foreground: Palette.contraste) }
        if isError { return .secondary }
        return .accent
    }
}

// MARK: Piezas del contenido

/// Una cifra que encoge antes que cortarse, porque un importe a medias engaña.
/// Es la única cifra suelta que encoge: la tarjeta tiene un tamaño fijo.
struct MainFigure: View {
    private let figure: Figure
    let context: CardContext

    private enum Figure {
        case text(String)
        case amount(Money)
    }

    init(text: String, context: CardContext) {
        figure = .text(text)
        self.context = context
    }

    /// Un importe, con sus dos pesos (ORC-530).
    init(amount: Money, context: CardContext) {
        figure = .amount(amount)
        self.context = context
    }

    var body: some View {
        Group {
            switch figure {
            case .text(let text): Text(text)
            case .amount(let amount): AmountText(amount, shrinks: true)
            }
        }
        .textStyle(context.isShort ? .cifra : context.isFree ? .encabezado : .cifraGrande)
        .lineLimit(1)
        .minimumScaleFactor(0.4)
    }
}

/// Un importe con su dirección: gasto con ▼ y −, ingreso con ▲ y +. Con los importes ocultos se quedan el signo y el color.
struct SignedAmount: View {
    let amount: Money
    let tone: CardTone
    var style = TextStyle.cuerpoFuerte
    var glyph: CGFloat = 9

    var body: some View {
        HStack(spacing: Spacing.s4) {
            if amount.minor != 0 {
                Image(systemName: amount.isNegative ? "arrowtriangle.down.fill" : "arrowtriangle.up.fill")
                    .font(.system(size: glyph))
                    .accessibilityHidden(true)
            }
            AmountText(written).textStyle(style)
        }
        .lineLimit(1)
        .foregroundStyle(amount.minor == 0 ? tone.text : amount.isNegative ? tone.expense : tone.income)
    }

    /// Con signo también con los importes ocultos, a diferencia de `Money.signedWritten`.
    private var written: WrittenAmount {
        let magnitude = Money(minor: abs(amount.minor), currency: amount.currency).written()
        if amount.minor == 0 { return magnitude }
        return WrittenAmount(parts: [.init(.sign, amount.isNegative ? "\u{2212}" : "+")]) + magnitude
    }
}

/// Un rótulo con su valor debajo.
struct CardFact<Value: View>: View {
    let label: String
    let context: CardContext
    /// Lleva «!» y, sobre la tarjeta normal, rojo.
    var isWarning = false
    @ViewBuilder var value: Value

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(spacing: Spacing.s4) {
                if isWarning { Image(systemName: "exclamationmark.circle").accessibilityHidden(true) }
                Text(label)
            }
            .lineLimit(context.isFree ? nil : 1)
            .minimumScaleFactor(context.isFree ? 1 : 0.75)
            .textStyle(.micro)
            .foregroundStyle(isWarning ? warning : context.tone.text2)
            value
                .textStyle(.cuerpoFuerte)
                .lineLimit(context.isFree ? nil : 1)
                .minimumScaleFactor(context.isFree ? 1 : 0.7)
                .foregroundStyle(isWarning ? warning : context.tone.text)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// El rojo no llega a 4,5:1 sobre la tarjeta de contraste: allí avisan el icono y la palabra.
    private var warning: Color { context.tone == .normal ? Palette.error : context.tone.text }
}

/// Dos datos en columnas o, con letra grande, uno debajo de otro.
struct CardFacts<Content: View>: View {
    let context: CardContext
    @ViewBuilder var content: Content

    var body: some View {
        let layout = context.isFree ? AnyLayout(VStackLayout(alignment: .leading, spacing: Spacing.s8))
                                    : AnyLayout(HStackLayout(alignment: .top, spacing: Spacing.s12))
        layout { content }
    }
}

/// Una línea entre partes de la tarjeta.
struct CardDivider: View {
    let tone: CardTone

    var body: some View { Rectangle().fill(tone.divider).frame(height: 1).padding(.vertical, Spacing.s4) }
}

/// Barra de progreso con borde: ni la lima ni la pista llegan a 3:1 por sí solas.
struct CardBar: View {
    let fraction: Double
    let fill: Color
    let tone: CardTone

    var body: some View {
        GeometryReader { proxy in
            ZStack(alignment: .leading) {
                Capsule().fill(tone.inner)
                if fraction > 0 {
                    Capsule().fill(fill)
                        .overlay(Capsule().strokeBorder(tone.text, lineWidth: 1))
                        .frame(width: max(proxy.size.height, proxy.size.width * min(1, fraction)))
                }
                Capsule().strokeBorder(tone.text, lineWidth: 1)
            }
        }
        .frame(height: 12)
        .accessibilityHidden(true)
    }
}
