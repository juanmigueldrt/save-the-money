import SwiftUI
import STMCore

#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif

/// Colores del diseño (azul, lima y negro), con sus nombres. La interfaz usa solo estos tokens, que cambian con
/// los cuatro temas: claro, oscuro y sus versiones de más contraste (Ajustes > Accesibilidad > Aumentar contraste).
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
    public static let acento = Color(\.acento)
    /// Acento al pasar el cursor o al pulsar.
    public static let acentoFuerte = Color(\.acentoFuerte)
    /// Fondo de avisos de vencimiento y de destino al arrastrar.
    public static let acentoSuave = Color(\.acentoSuave)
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
    /// Color de apoyo: pagado, metas, juntas, asistente y mancha de los iconos.
    public static let lima = Color(\.lima)
    /// Lima al pasar el cursor o al pulsar.
    public static let limaFuerte = Color(\.limaFuerte)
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
    public static let accent = acento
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
struct Tokens {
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
        sombraFuerte: 0x2E000000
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
        sombraFuerte: 0x99000000
    )

    /// El diseño solo trae claro y oscuro. Con «Aumentar contraste» se usan sus mismos colores un paso más fuertes,
    /// como el contraste alto de Android (`palette()`): el texto secundario y los bordes pasan a `texto`.
    static func tema(oscuro: Bool, masContraste: Bool) -> Tokens {
        var tema = oscuro ? Tokens.oscuro : Tokens.claro
        if masContraste {
            tema.borde = tema.texto
            tema.bordeControl = tema.texto
            tema.texto2 = tema.texto
            tema.sobreContraste2 = tema.sobreContraste
        }
        return tema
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
    /// Un color del diseño, que cambia con el modo claro u oscuro y con «Aumentar contraste».
    init(_ token: KeyPath<Tokens, UInt32>) {
        self.init(light: Tokens.tema(oscuro: false, masContraste: false)[keyPath: token],
                  dark: Tokens.tema(oscuro: true, masContraste: false)[keyPath: token],
                  hcLight: Tokens.tema(oscuro: false, masContraste: true)[keyPath: token],
                  hcDark: Tokens.tema(oscuro: true, masContraste: true)[keyPath: token])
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
