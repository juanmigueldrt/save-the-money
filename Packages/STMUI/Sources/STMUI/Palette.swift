import SwiftUI
import STMCore

#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif
import Observation

/// La pareja de colores que pinta la app (ORC-529). La pone `ColorsModel`; sin sesión, «Original». Los seis colores que
/// cambian con ella la leen al pintarse, así que una vista que los usa se vuelve a pintar sola al cambiarla, sin rehacerse.
@Observable
public final class PaletteChoice {
    public static let shared = PaletteChoice()
    public var pair: ColorPair = .original
}

/// Colores del diseño (azul, lima y negro), con sus nombres. La interfaz usa solo estos tokens, que cambian con
/// los cuatro temas: claro, oscuro y sus versiones de más contraste (Ajustes > Accesibilidad > Aumentar contraste).
/// `acento`, `acentoFuerte`, `acentoSuave`, `lima`, `limaFuerte` y `liquidoAcento` cambian además con la pareja de `PaletteChoice`.
public enum Palette {
    // MARK: Fondos

    /// Fondo de la app.
    public static let fondo = Color(\.fondo)
    /// Tarjetas, hojas y campos.
    public static let superficie = Color(\.superficie)
    /// Botón secundario, pistas y filas marcadas.
    public static let relleno = Color(\.relleno)
    /// Relleno al pasar el cursor o al pulsar; esqueletos.
    public static let rellenoFuerte = Color(\.rellenoFuerte)
    /// Tarjeta de contraste y botón oscuro; una o dos por panel.
    public static let contraste = Color(\.contraste)
    /// Pistas y botones sobre la tarjeta de contraste.
    public static let contrasteRelleno = Color(\.contrasteRelleno)
    /// Texto e iconos sobre contraste.
    public static let sobreContraste = Color(\.sobreContraste)
    /// Texto secundario sobre contraste.
    public static let sobreContraste2 = Color(\.sobreContraste2)

    // MARK: Texto y bordes

    /// Texto e iconos.
    public static let texto = Color(\.texto)
    /// Texto secundario.
    public static let texto2 = Color(\.texto2)
    /// Divisores; no delimita controles.
    public static let borde = Color(\.borde)
    /// Borde de campos y controles, 3:1 o más.
    public static let bordeControl = Color(\.bordeControl)

    // MARK: Acento

    /// Se puede tocar o vence. Siempre relleno, nunca texto.
    public static var acento: Color { elegido(acentos) }
    /// Acento al pasar el cursor o al pulsar.
    public static var acentoFuerte: Color { elegido(acentosFuertes) }
    /// Fondo de avisos de vencimiento y de destino al arrastrar.
    public static var acentoSuave: Color { elegido(acentosSuaves) }
    /// Texto e iconos sobre acento: blanco.
    public static let sobreAcento = Color(\.sobreAcento)

    // MARK: Dinero y estado (siempre con signo o símbolo, nunca solo color)

    /// Cifras de gasto, siempre con ▼ y −.
    public static let gasto = Color(\.gasto)
    /// Cifras de gasto sobre la tarjeta de contraste.
    public static let gastoContraste = Color(\.gastoContraste)
    /// Cifras de ingreso, siempre con ▲ y +.
    public static let ingreso = Color(\.ingreso)
    /// Cifras de ingreso sobre la tarjeta de contraste.
    public static let ingresoContraste = Color(\.ingresoContraste)
    /// Color de apoyo: pagado, metas, juntas, asistente y mancha de los iconos. Amarillo en «Chicle».
    public static var lima: Color { elegido(limas) }
    /// Lima al pasar el cursor o al pulsar.
    public static var limaFuerte: Color { elegido(limasFuertes) }
    /// Borde entre el trazo blanco y la mancha; solo se ve en oscuro.
    public static let iconoReserva = Color(\.iconoReserva)
    /// Lo mismo sobre la tarjeta de contraste; solo se ve en claro.
    public static let iconoReservaContraste = Color(\.iconoReservaContraste)
    /// Texto e iconos sobre lima.
    public static let sobreLima = Color(\.sobreLima)
    /// La moneda del logotipo; no cambia con la pareja de colores.
    public static let moneda = Color(\.moneda)
    /// Error y vencido, siempre con icono y palabra.
    public static let error = Color(\.error)
    /// Fondo de error y vencido.
    public static let errorSuave = Color(\.errorSuave)

    // MARK: Capas

    /// Anillo de foco de teclado.
    public static let foco = Color(\.foco)
    /// Detrás de hojas y diálogos.
    public static let velo = Color(\.velo)
    /// Tarjeta que se arrastra y capas flotantes.
    public static let sombraFuerte = Color(\.sombraFuerte)

    // MARK: Cristal (ORC-532, `CRISTAL.md`)

    /// Android: barra y cabecera esmeriladas. En iPhone y Mac no se usa: está para las pruebas de contraste.
    public static let cristal = Color(\.cristal)
    /// Android: menús, hojas y diálogos.
    public static let cristalFuerte = Color(\.cristalFuerte)
    /// Zona del botón fijo de abajo; hojas de Mac con tarjetas dentro.
    public static let cristalFondo = Color(\.cristalFondo)
    /// Filo del cristal esmerilado de Android.
    public static let cristalBorde = Color(\.cristalBorde)
    /// Tinte del Liquid Glass en barras y botones.
    public static let liquido = Color(\.liquido)
    /// Tinte del Liquid Glass en menús, hojas y diálogos.
    public static let liquidoFuerte = Color(\.liquidoFuerte)
    /// Tinte del botón principal de cristal: el acento de la pareja.
    public static var liquidoAcento: Color { elegido(liquidosAcento) }

    // MARK: Pareja

    private static func porPareja(_ token: KeyPath<Tokens, UInt32>) -> [ColorPair: Color] {
        Dictionary(uniqueKeysWithValues: ColorPair.allCases.map { ($0, Color(token, pareja: $0)) })
    }

    private static let acentos = porPareja(\.acento)
    private static let acentosFuertes = porPareja(\.acentoFuerte)
    private static let acentosSuaves = porPareja(\.acentoSuave)
    private static let limas = porPareja(\.lima)
    private static let limasFuertes = porPareja(\.limaFuerte)
    private static let liquidosAcento = porPareja(\.liquidoAcento)

    /// El acento de una pareja, elegida o no: para enseñarlas en «Colores».
    public static func acento(of pair: ColorPair) -> Color { acentos[pair] ?? .accentColor }
    /// El color de apoyo de una pareja, elegida o no.
    public static func lima(of pair: ColorPair) -> Color { limas[pair] ?? .accentColor }

    /// El de la pareja elegida. Leer `PaletteChoice` aquí es lo que hace que la vista se repinte al cambiarla.
    private static func elegido(_ colores: [ColorPair: Color]) -> Color {
        colores[PaletteChoice.shared.pair] ?? colores[.original] ?? .accentColor
    }

    // MARK: Puentes
    // Nombres del manual anterior, para las pantallas que aún no se han rehecho. Las nuevas usan los de arriba.

    /// Lienzo de página: `fondo`.
    public static let bgGrouped = fondo
    /// Tarjetas, filas y campos: `superficie`.
    public static let bgGrouped2 = superficie
    /// Bloques dentro de una tarjeta: `relleno`.
    public static let bgGrouped3 = relleno
    /// Relleno de controles neutros y pistas: `relleno`.
    public static let fill = relleno
    /// Texto principal: `texto`.
    public static let label = texto
    /// Subtítulos y metadatos: `texto2`.
    public static let labelSecondary = texto2
    /// Texto apagado y series neutras de gráficos: `bordeControl`, el gris más claro que llega a 3:1.
    public static let labelTertiary = bordeControl
    /// Líneas entre filas: `borde`.
    public static let separator = borde
    /// Relleno de lo que se toca: `acento`.
    public static var accent: Color { acento }
    /// Texto y símbolos sobre `accent`: `sobreAcento`.
    public static let onAccent = sobreAcento
    /// El acento como texto ya no existe (texto de color es gasto, y nada más): `texto`.
    public static let accentText = texto
    /// Relleno de ingreso en gráficos: `ingreso`.
    public static let positive = ingreso
    /// Texto de ingreso y de hecho: `ingreso`.
    public static let positiveText = ingreso
    /// Relleno de error y de límite pasado: `error`.
    public static let negative = error
    /// Texto de error, de saldo negativo y de lo que borra: `error`.
    public static let negativeText = error
}

/// Los colores del diseño en un tema, como 0xAARRGGBB: los mismos valores que el `Palette.kt` de Android.
struct Tokens: Equatable {
    var fondo: UInt32
    var superficie: UInt32
    var relleno: UInt32
    var rellenoFuerte: UInt32
    var contraste: UInt32
    var contrasteRelleno: UInt32
    var sobreContraste: UInt32
    var sobreContraste2: UInt32
    var texto: UInt32
    var texto2: UInt32
    var borde: UInt32
    var bordeControl: UInt32
    var acento: UInt32
    var acentoFuerte: UInt32
    var acentoSuave: UInt32
    var sobreAcento: UInt32
    var gasto: UInt32
    var gastoContraste: UInt32
    var ingreso: UInt32
    var ingresoContraste: UInt32
    var lima: UInt32
    var limaFuerte: UInt32
    var iconoReserva: UInt32
    var iconoReservaContraste: UInt32
    var sobreLima: UInt32
    var moneda: UInt32
    var error: UInt32
    var errorSuave: UInt32
    var foco: UInt32
    var velo: UInt32
    var sombraFuerte: UInt32
    var cristal: UInt32
    var cristalFuerte: UInt32
    var cristalFondo: UInt32
    var cristalBorde: UInt32
    var liquido: UInt32
    var liquidoFuerte: UInt32
    var liquidoAcento: UInt32

    static let claro = Tokens(
        fondo: 0xFFEAEAEA,
        superficie: 0xFFFFFFFF,
        relleno: 0xFFF2F2F2,
        rellenoFuerte: 0xFFE0E0E0,
        contraste: 0xFF1E1E1E,
        contrasteRelleno: 0xFF333333,
        sobreContraste: 0xFFFFFFFF,
        sobreContraste2: 0xFFBDBDBD,
        texto: 0xFF1E1E1E,
        texto2: 0xFF5F5F5F,
        borde: 0xFFE0E0E0,
        bordeControl: 0xFF767676,
        acento: 0xFF0B60FE,
        acentoFuerte: 0xFF004FDF,
        acentoSuave: 0xFFE1ECFF,
        sobreAcento: 0xFFFFFFFF,
        gasto: 0xFFC50263,
        gastoContraste: 0xFFFE82A8,
        ingreso: 0xFF0B7A34,
        ingresoContraste: 0xFF34D64C,
        lima: 0xFFB4F03C,
        limaFuerte: 0xFF9FDB24,
        iconoReserva: 0x001E1E1E,
        iconoReservaContraste: 0xFF1E1E1E,
        sobreLima: 0xFF000000,
        moneda: 0xFF0B60FE,
        error: 0xFFB3151B,
        errorSuave: 0xFFFBE3E4,
        foco: 0xFF1A5FD0,
        velo: 0x80000000,
        sombraFuerte: 0x2E000000,
        cristal: 0xA8FFFFFF,
        cristalFuerte: 0xEBFFFFFF,
        cristalFondo: 0xF0EAEAEA,
        cristalBorde: 0x12000000,
        liquido: 0x80FFFFFF,
        liquidoFuerte: 0xEBFFFFFF,
        liquidoAcento: 0xF00B60FE
    )

    static let oscuro = Tokens(
        fondo: 0xFF000000,
        superficie: 0xFF1E1E1E,
        relleno: 0xFF2D2D2D,
        rellenoFuerte: 0xFF3A3A3A,
        contraste: 0xFFFFFFFF,
        contrasteRelleno: 0xFFEDEDED,
        sobreContraste: 0xFF1E1E1E,
        sobreContraste2: 0xFF5F5F5F,
        texto: 0xFFFFFFFF,
        texto2: 0xFFAAAAAA,
        borde: 0xFF383838,
        bordeControl: 0xFF8C8C8C,
        acento: 0xFF0B60FE,
        acentoFuerte: 0xFF004FDF,
        acentoSuave: 0xFF132B5A,
        sobreAcento: 0xFFFFFFFF,
        gasto: 0xFFFE82A8,
        gastoContraste: 0xFFC50263,
        ingreso: 0xFF34D64C,
        ingresoContraste: 0xFF0B7A34,
        lima: 0xFFB4F03C,
        limaFuerte: 0xFFC9F76C,
        iconoReserva: 0xFF1E1E1E,
        iconoReservaContraste: 0x00FFFFFF,
        sobreLima: 0xFF000000,
        moneda: 0xFFB4F03C,
        error: 0xFFFF8A8A,
        errorSuave: 0xFF432022,
        foco: 0xFF7FB0FF,
        velo: 0xA6000000,
        sombraFuerte: 0x99000000,
        cristal: 0xA81E1E1E,
        cristalFuerte: 0xDB1E1E1E,
        cristalFondo: 0xD6000000,
        cristalBorde: 0x14FFFFFF,
        liquido: 0x9C1E1E1E,
        liquidoFuerte: 0xDB1E1E1E,
        liquidoAcento: 0xF00B60FE
    )

    /// El diseño solo trae claro y oscuro. Con «Aumentar contraste» se usan sus mismos colores un paso más fuertes,
    /// como el contraste alto de Android (`palette()`): el texto secundario y los bordes pasan a `texto`. La pareja solo
    /// cambia sus seis colores (`liquidoAcento` sale de su acento); `claro` y `oscuro` traen los de «Original».
    static func tema(oscuro: Bool, masContraste: Bool, pareja: ColorPair = .original) -> Tokens {
        var tema = oscuro ? Tokens.oscuro : Tokens.claro
        let colores = pareja.tokens(oscuro: oscuro)
        tema.acento = colores.acento
        tema.acentoFuerte = colores.acentoFuerte
        tema.acentoSuave = colores.acentoSuave
        tema.lima = colores.lima
        tema.limaFuerte = colores.limaFuerte
        // El botón principal de cristal: el acento de la pareja con la opacidad de la ficha (F0).
        tema.liquidoAcento = colores.acento & 0x00FF_FFFF | 0xF000_0000
        if masContraste {
            tema.borde = tema.texto
            tema.bordeControl = tema.texto
            tema.texto2 = tema.texto
            tema.sobreContraste2 = tema.sobreContraste
        }
        return tema
    }
}

/// Los cinco colores de una pareja en un modo, como 0xAARRGGBB (tabla «Parejas de colores» de `TOKENS.md`).
struct PairTokens: Equatable {
    var acento: UInt32
    var acentoFuerte: UInt32
    var acentoSuave: UInt32
    var lima: UInt32
    var limaFuerte: UInt32
}

extension ColorPair {
    func tokens(oscuro: Bool) -> PairTokens {
        switch self {
        case .original:
            PairTokens(acento: 0xFF0B60FE, acentoFuerte: 0xFF004FDF, acentoSuave: oscuro ? 0xFF132B5A : 0xFFE1ECFF,
                       lima: 0xFFB4F03C, limaFuerte: oscuro ? 0xFFC9F76C : 0xFF9FDB24)
        case .chicle:
            PairTokens(acento: 0xFFD30186, acentoFuerte: 0xFFB50071, acentoSuave: oscuro ? 0xFF4D1632 : 0xFFFFE2ED,
                       lima: 0xFFF9E50C, limaFuerte: oscuro ? 0xFFFFF69D : 0xFFE0CE05)
        }
    }
}

public extension BudgetGroup {
    /// Color de cada grupo de la plantilla 50/30/20, igual que en el Sankey del diseño.
    var color: Color {
        switch self {
        case .needs: Palette.texto
        case .wants: Palette.acento
        case .savings: Palette.texto2
        }
    }
}

extension Color {
    /// Un color del diseño, que cambia con el modo claro u oscuro y con «Aumentar contraste», en esa pareja.
    init(_ token: KeyPath<Tokens, UInt32>, pareja: ColorPair = .original) {
        self.init(light: Tokens.tema(oscuro: false, masContraste: false, pareja: pareja)[keyPath: token],
                  dark: Tokens.tema(oscuro: true, masContraste: false, pareja: pareja)[keyPath: token],
                  hcLight: Tokens.tema(oscuro: false, masContraste: true, pareja: pareja)[keyPath: token],
                  hcDark: Tokens.tema(oscuro: true, masContraste: true, pareja: pareja)[keyPath: token])
    }

    /// Los cuatro temas, como 0xAARRGGBB.
    private init(light: UInt32, dark: UInt32, hcLight: UInt32, hcDark: UInt32) {
        #if canImport(UIKit)
        self.init(uiColor: UIColor { traits in
            let isDark = traits.userInterfaceStyle == .dark
            let isHigh = traits.accessibilityContrast == .high
            return switch (isDark, isHigh) {
            case (false, false): UIColor(argb: light)
            case (true, false): UIColor(argb: dark)
            case (false, true): UIColor(argb: hcLight)
            case (true, true): UIColor(argb: hcDark)
            }
        })
        #elseif canImport(AppKit)
        self.init(nsColor: NSColor(name: nil) { appearance in
            let match = appearance.bestMatch(from: [.aqua, .darkAqua,
                                                    .accessibilityHighContrastAqua,
                                                    .accessibilityHighContrastDarkAqua])
            return switch match {
            case .darkAqua: NSColor(argb: dark)
            case .accessibilityHighContrastAqua: NSColor(argb: hcLight)
            case .accessibilityHighContrastDarkAqua: NSColor(argb: hcDark)
            default: NSColor(argb: light)
            }
        })
        #endif
    }
}

#if canImport(UIKit)
extension UIColor {
    convenience init(argb: UInt32) {
        self.init(red: CGFloat((argb >> 16) & 0xFF) / 255,
                  green: CGFloat((argb >> 8) & 0xFF) / 255,
                  blue: CGFloat(argb & 0xFF) / 255,
                  alpha: CGFloat(argb >> 24) / 255)
    }
}
#elseif canImport(AppKit)
extension NSColor {
    convenience init(argb: UInt32) {
        self.init(srgbRed: CGFloat((argb >> 16) & 0xFF) / 255,
                  green: CGFloat((argb >> 8) & 0xFF) / 255,
                  blue: CGFloat(argb & 0xFF) / 255,
                  alpha: CGFloat(argb >> 24) / 255)
    }
}
#endif

public extension Palette {
    /// El gris de reposo de un control (botón secundario, buscador, muestras, teclas): `relleno`; dentro de una hoja de cristal
    /// (`strongFill`), `rellenoFuerte`, para que no se confunda con el cristal (CRISTAL.md).
    static func relleno(strong: Bool) -> Color { strong ? rellenoFuerte : relleno }
}

public extension EnvironmentValues {
    /// Dentro de una hoja de cristal (ORC-532, como `ConRellenoFuerte` de Android): lo pone la hoja y lo leen sus controles para
    /// pasar de `relleno` a `rellenoFuerte` con `Palette.relleno(strong:)`.
    @Entry var strongFill = false
}

/// El gris de un control como estilo de relleno: lo resuelve donde se pinta, así que dentro de una hoja de cristal sale
/// `rellenoFuerte` aunque la vista que lo pone esté fuera de la hoja.
public struct ControlFill: ShapeStyle {
    public init() {}

    public func resolve(in environment: EnvironmentValues) -> Color { Palette.relleno(strong: environment.strongFill) }
}
