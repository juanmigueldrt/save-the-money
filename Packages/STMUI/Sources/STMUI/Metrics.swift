import SwiftUI

#if canImport(UIKit)
import UIKit
#endif

/// Espacios del diseño: 4, 8, 12, 16, 20, 24 y 32.
public enum Spacing {
    public static let s4: CGFloat = 4
    public static let s8: CGFloat = 8
    public static let s12: CGFloat = 12
    public static let s16: CGFloat = 16
    public static let s20: CGFloat = 20
    public static let s24: CGFloat = 24
    public static let s32: CGFloat = 32
    /// Fuera de la escala del diseño: se va con las pantallas que lo usan.
    public static let s40: CGFloat = 40
    /// Fuera de la escala del diseño: se va con la pantalla que lo usa.
    public static let s64: CGFloat = 64
}

/// Radios del diseño.
public enum Radius {
    /// Barras y piezas de un gráfico.
    public static let grafico: CGFloat = 6
    /// Piezas dentro de una tarjeta.
    public static let interior: CGFloat = 16
    /// Tarjetas y hojas.
    public static let tarjeta: CGFloat = 24
    /// Píldoras y círculos.
    public static let completo: CGFloat = 9999

    // Puentes: nombres del manual anterior, para las pantallas que aún no se han rehecho.
    /// Bloque dentro de una tarjeta: `interior`.
    public static let input = interior
    /// Tarjeta: `tarjeta`.
    public static let card = tarjeta
}

/// Alturas de control de las HIG: el área táctil nunca baja de 44 pt.
public enum ControlSize {
    public static let hitTarget: CGFloat = 44
    public static let regular: CGFloat = 44
    public static let large: CGFloat = 50
    public static let small: CGFloat = 32
}

/// Un estilo de texto del diseño: Figtree, siempre con cifras tabulares, a un tamaño que sigue el de letra del sistema. Cada
/// uno tiene su variante en Outfit para una cifra suelta (`numbers`); los importes sueltos van con `AmountText`.
public struct TextStyle {
    let weight: Font.Weight
    let size: CGFloat
    /// Espacio entre letras en tanto por ciento del tamaño, como en el diseño.
    let spacing: CGFloat
    /// El estilo del sistema con el que crece.
    let relativeTo: Font.TextStyle

    /// Total de una pantalla.
    public static let cifraEnorme = TextStyle(weight: .semibold, size: 48, spacing: -3, relativeTo: .largeTitle)
    /// Cifra de un widget 2x1 o 2x2.
    public static let cifraGrande = TextStyle(weight: .semibold, size: 36, spacing: -2.5, relativeTo: .largeTitle)
    /// Cifra de un widget 1x1.
    public static let cifra = TextStyle(weight: .semibold, size: 22, spacing: -1.5, relativeTo: .title2)
    /// Título de pantalla.
    public static let titulo = TextStyle(weight: .semibold, size: 28, spacing: -2, relativeTo: .title)
    /// Sección, hoja y diálogo.
    public static let encabezado = TextStyle(weight: .semibold, size: 20, spacing: -1, relativeTo: .title3)
    /// Título de tarjeta.
    public static let cabecera = TextStyle(weight: .medium, size: 17, spacing: -0.5, relativeTo: .headline)
    /// Título de tarjeta 1x1.
    public static let cabeceraCorta = TextStyle(weight: .medium, size: 15, spacing: 0, relativeTo: .subheadline)
    /// Texto normal.
    public static let cuerpo = TextStyle(weight: .regular, size: 15, spacing: 0, relativeTo: .subheadline)
    /// Importe de fila, botón y nombre.
    public static let cuerpoFuerte = TextStyle(weight: .semibold, size: 15, spacing: 0, relativeTo: .subheadline)
    /// Fecha, ciclo y ayuda.
    public static let detalle = TextStyle(weight: .regular, size: 13, spacing: 0, relativeTo: .footnote)
    /// Estado, chip y pestaña.
    public static let detalleFuerte = TextStyle(weight: .semibold, size: 13, spacing: 0, relativeTo: .footnote)
    /// Ejes de gráfico; es el mínimo.
    public static let micro = TextStyle(weight: .medium, size: 12, spacing: 0, relativeTo: .caption)

    /// Para `.font(_:)`. El espacio entre letras no cabe en un `Font`: lo pone `textStyle(_:)`.
    public var font: Font { font(BrandFonts.family, weight) }

    /// Una cifra suelta que no es dinero (porcentaje, día del calendario, contador) y lo que se escribe en un campo de cifras:
    /// Outfit, con el peso del estilo.
    public var numbers: Font { font(BrandFonts.numbers, weight) }

    /// Las dos partes de un importe suelto, sea cual sea el estilo: el signo y los euros en 700, lo demás en 400.
    public func amount(strong: Bool) -> Font { font(BrandFonts.numbers, strong ? .bold : .regular) }

    private func font(_ family: String, _ weight: Font.Weight) -> Font {
        Font.custom(family, size: size, relativeTo: relativeTo).weight(weight).monospacedDigit()
    }

    /// Calculado cada vez y no guardado: sigue al tamaño de letra del sistema sin relanzar la app (ORC-110).
    var tracking: CGFloat { scaledSize * spacing / 100 }

    private var scaledSize: CGFloat {
        #if canImport(UIKit)
        let uiStyle: UIFont.TextStyle = switch relativeTo {
        case .largeTitle: .largeTitle
        case .title: .title1
        case .title2: .title2
        case .title3: .title3
        case .headline: .headline
        default: .body
        }
        return UIFontMetrics(forTextStyle: uiStyle).scaledValue(for: size)
        #else
        return size
        #endif
    }
}

/// Puentes: los estilos del manual anterior, para las pantallas que aún no se han rehecho. Las nuevas usan `TextStyle`.
public enum Typography {
    /// Cifra principal de una pantalla (34): `cifraGrande`.
    public static let largeTitle = TextStyle.cifraGrande.font
    /// Título de página (28): `titulo`.
    public static let title1 = TextStyle.titulo.font
    /// Título de sección (22): `encabezado`.
    public static let title2 = TextStyle.encabezado.font
    /// Título menor (20): `encabezado`.
    public static let title3 = TextStyle.encabezado.font
    /// Nombres, importes de fila y botones (17 a 600): `cuerpoFuerte`.
    public static let headline = TextStyle.cuerpoFuerte.font
    /// Texto (17): `cuerpo`.
    public static let body = TextStyle.cuerpo.font
    /// Texto (16): `cuerpo`.
    public static let callout = TextStyle.cuerpo.font
    /// Texto (15): `cuerpo`.
    public static let subheadline = TextStyle.cuerpo.font
    /// Etiquetas de campo y títulos de fila (15 a 600): `cuerpoFuerte`.
    public static let subheadlineEmphasis = TextStyle.cuerpoFuerte.font
    /// Metadatos y ayuda (13): `detalle`.
    public static let footnote = TextStyle.detalle.font
    /// Etiqueta en mayúsculas sobre un titular (13 a 600): `detalleFuerte`.
    public static let eyebrow = TextStyle.detalleFuerte.font
    /// Notas (12): `micro`.
    public static let caption1 = TextStyle.micro.font
    /// Notas (11): `micro`, que es el mínimo.
    public static let caption2 = TextStyle.micro.font
    /// Cifra destacada de una tarjeta de resumen (22 a 600): `cifra`.
    public static let stat = TextStyle.cifra.font
}

/// Puentes de `titleFont(_:)`: los tres títulos del manual anterior.
public enum TitleSize {
    case largeTitle, title1, title2

    var style: TextStyle {
        switch self {
        case .largeTitle: .cifraGrande
        case .title1: .titulo
        case .title2: .encabezado
        }
    }
}

/// Tarjeta del diseño: `superficie` con radio de 24 y relleno de 16, sin sombra en reposo.
public struct CardModifier: ViewModifier {
    public init() {}

    public func body(content: Content) -> some View {
        content
            .padding(Spacing.s16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Palette.superficie, in: RoundedRectangle(cornerRadius: Radius.tarjeta, style: .continuous))
    }
}

/// Leer `dynamicTypeSize` hace que el texto se vuelva a pintar, con su espacio entre letras recalculado, cuando el
/// usuario cambia el tamaño de letra con la app abierta.
private struct TextStyleModifier: ViewModifier {
    let style: TextStyle
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    func body(content: Content) -> some View {
        // El valor no se usa: basta con depender de él.
        _ = dynamicTypeSize
        return content.font(style.font).tracking(style.tracking).environment(\.textStyle, style)
    }
}

extension EnvironmentValues {
    /// El último `textStyle(_:)` puesto: lo usan `AmountText` y los campos de importe para pintar las cifras al tamaño de lo que
    /// las rodea. Sin ninguno, `cuerpo`, que es lo que pone la app en la raíz.
    @Entry public var textStyle = TextStyle.cuerpo
}

public extension View {
    func card() -> some View { modifier(CardModifier()) }

    /// Un estilo de texto del diseño, con su espacio entre letras.
    func textStyle(_ style: TextStyle) -> some View { modifier(TextStyleModifier(style: style)) }

    /// Una cifra suelta que no es dinero (porcentaje, día del calendario, contador): el estilo en Outfit (ORC-530).
    func numberStyle(_ style: TextStyle) -> some View { font(style.numbers).textStyle(style) }

    /// Puente: un título del manual anterior, con el estilo del diseño que le toca.
    func titleFont(_ size: TitleSize) -> some View { textStyle(size.style) }

    /// Formularios y listas sobre `fondo`, no sobre el gris del sistema.
    func brandBackground() -> some View {
        scrollContentBackground(.hidden).background(Palette.fondo)
    }
}

/// Etiqueta corta en mayúsculas sobre un título, en `texto2`: el acento nunca es texto.
public struct Eyebrow: View {
    let text: String

    public init(_ text: String) { self.text = text }

    public var body: some View {
        Text(text.uppercased())
            .font(Typography.eyebrow)
            .tracking(0.5)
            .foregroundStyle(Palette.texto2)
    }
}
