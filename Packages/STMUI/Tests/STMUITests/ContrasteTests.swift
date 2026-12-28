import SwiftUI
import XCTest
@testable import STMUI

/// AA en los cuatro temas de Apple (claro, oscuro y sus versiones de más contraste): 4,5 en texto y 3 en iconos,
/// bordes y controles. Los pares son los de la tabla «Contraste» del diseño; es el espejo del `ContrasteTest` de Android.
final class ContrasteTests: XCTestCase {
    private typealias Token = KeyPath<Tokens, UInt32>

    private typealias Tema = (oscuro: Bool, masContraste: Bool)

    private let temas: [Tema] = [false, true].flatMap { oscuro in [false, true].map { (oscuro, $0) } }

    private func tokens(_ tema: Tema) -> Tokens { Tokens.tema(oscuro: tema.oscuro, masContraste: tema.masContraste) }

    /// Luminancia relativa de WCAG de un 0xAARRGGBB opaco.
    private func luminancia(_ argb: UInt32) -> Double {
        let canales = [16, 8, 0].map { desplazamiento -> Double in
            let canal = Double((argb >> UInt32(desplazamiento)) & 0xFF) / 255
            return canal <= 0.04045 ? canal / 12.92 : pow((canal + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * canales[0] + 0.7152 * canales[1] + 0.0722 * canales[2]
    }

    private func contraste(_ uno: UInt32, _ otro: UInt32) -> Double {
        let (clara, oscura) = (max(luminancia(uno), luminancia(otro)), min(luminancia(uno), luminancia(otro)))
        return (clara + 0.05) / (oscura + 0.05)
    }

    private func comprueba(_ minimo: Double, _ pares: [String: (Token, Token)], line: UInt = #line) {
        for tema in temas {
            for (nombre, par) in pares {
                let valor = contraste(tokens(tema)[keyPath: par.0], tokens(tema)[keyPath: par.1])
                XCTAssertGreaterThanOrEqual(valor, minimo, "\(nombre) da \(valor) y pide \(minimo) \(tema)", line: line)
            }
        }
    }

    func testElTextoLlegaA4coma5() {
        comprueba(4.5, [
            "texto/fondo": (\.texto, \.fondo),
            "texto/superficie": (\.texto, \.superficie),
            "texto/relleno": (\.texto, \.relleno),
            "texto/rellenoFuerte": (\.texto, \.rellenoFuerte),
            "texto/acentoSuave": (\.texto, \.acentoSuave),
            "texto2/fondo": (\.texto2, \.fondo),
            "texto2/superficie": (\.texto2, \.superficie),
            "texto2/relleno": (\.texto2, \.relleno),
            "sobreContraste/contraste": (\.sobreContraste, \.contraste),
            "sobreContraste/contrasteRelleno": (\.sobreContraste, \.contrasteRelleno),
            "sobreContraste2/contraste": (\.sobreContraste2, \.contraste),
            "sobreAcento/acento": (\.sobreAcento, \.acento),
            "sobreAcento/acentoFuerte": (\.sobreAcento, \.acentoFuerte),
            "sobreLima/lima": (\.sobreLima, \.lima),
            "sobreLima/limaFuerte": (\.sobreLima, \.limaFuerte),
            "gasto/fondo": (\.gasto, \.fondo),
            "gasto/superficie": (\.gasto, \.superficie),
            "gasto/relleno": (\.gasto, \.relleno),
            "gastoContraste/contraste": (\.gastoContraste, \.contraste),
            "ingreso/fondo": (\.ingreso, \.fondo),
            "ingreso/superficie": (\.ingreso, \.superficie),
            "ingreso/relleno": (\.ingreso, \.relleno),
            "ingresoContraste/contraste": (\.ingresoContraste, \.contraste),
            "error/fondo": (\.error, \.fondo),
            "error/superficie": (\.error, \.superficie),
            "error/errorSuave": (\.error, \.errorSuave)
        ])
    }

    func testLosControlesYGraficosLleganA3() {
        comprueba(3, [
            "bordeControl/superficie": (\.bordeControl, \.superficie),
            "bordeControl/fondo": (\.bordeControl, \.fondo),
            "acento/superficie": (\.acento, \.superficie),
            "acento/contraste": (\.acento, \.contraste),
            "moneda/superficie": (\.moneda, \.superficie),
            "moneda/fondo": (\.moneda, \.fondo),
            "foco/fondo": (\.foco, \.fondo),
            "foco/superficie": (\.foco, \.superficie)
        ])
    }

    /// La marca del 28 de diciembre de 2026 (tabla «Color» de `TOKENS.md`): azul en vez de naranja, blanco sobre el acento,
    /// gasto en frambuesa y la moneda del logotipo, azul en claro y lima en oscuro.
    func testLaMarcaEsLaDelDiseno() {
        let marca: [Token: (claro: UInt32, oscuro: UInt32)] = [
            \.acento: (0xFF0B60FE, 0xFF0B60FE), \.acentoFuerte: (0xFF004FDF, 0xFF004FDF),
            \.acentoSuave: (0xFFE1ECFF, 0xFF132B5A), \.sobreAcento: (0xFFFFFFFF, 0xFFFFFFFF),
            \.gasto: (0xFFC50263, 0xFFFE82A8), \.gastoContraste: (0xFFFE82A8, 0xFFC50263),
            \.lima: (0xFFB4F03C, 0xFFB4F03C), \.limaFuerte: (0xFF9FDB24, 0xFFC9F76C),
            \.moneda: (0xFF0B60FE, 0xFFB4F03C)
        ]
        for (token, (claro, oscuro)) in marca {
            XCTAssertEqual(Tokens.claro[keyPath: token], claro, "\(token) claro")
            XCTAssertEqual(Tokens.oscuro[keyPath: token], oscuro, "\(token) oscuro")
        }
    }

    /// El diseño no trae los temas de más contraste: salen de sus colores, un paso más fuertes, y el paso tiene que notarse.
    func testAumentarContrasteLoSube() {
        for oscuro in [false, true] {
            let normal = Tokens.tema(oscuro: oscuro, masContraste: false)
            let alto = Tokens.tema(oscuro: oscuro, masContraste: true)
            XCTAssertLessThan(contraste(normal.borde, normal.superficie), 3)
            for color in [alto.borde, alto.bordeControl, alto.texto2] {
                XCTAssertGreaterThanOrEqual(contraste(color, alto.superficie), 7)
            }
            XCTAssertGreaterThanOrEqual(contraste(alto.sobreContraste2, alto.contraste), 7)
        }
    }

    func testHayUnaSolaLima() {
        XCTAssertEqual(Set(temas.map { tokens($0).lima }).count, 1)
    }

    #if canImport(AppKit)
    /// Lo que pinta la app con ese `Color` en un tema, como 0xAARRGGBB. Sin «Aumentar contraste» activado en el
    /// sistema, macOS no da las apariencias de más contraste: de esos dos temas solo se comprueban aquí los tokens.
    private func pintado(_ color: Color, _ tema: Tema) -> UInt32? {
        let nombre: NSAppearance.Name = switch tema {
        case (false, false): .aqua
        case (true, false): .darkAqua
        case (false, true): .accessibilityHighContrastAqua
        case (true, true): .accessibilityHighContrastDarkAqua
        }
        guard let apariencia = NSAppearance(named: nombre), apariencia.name == nombre else { return nil }
        var argb: UInt32?
        apariencia.performAsCurrentDrawingAppearance {
            guard let srgb = NSColor(color).usingColorSpace(.sRGB) else { return }
            argb = [srgb.alphaComponent, srgb.redComponent, srgb.greenComponent, srgb.blueComponent]
                .reduce(0) { $0 << 8 | UInt32(($1 * 255).rounded()) }
        }
        return argb
    }

    /// Los `Color` que usa la app pintan, en cada uno de los cuatro temas, el token que comprueban las pruebas de arriba.
    func testCadaColorPintaSuToken() {
        let colores: [(Color, Token)] = [
            (Palette.fondo, \.fondo), (Palette.superficie, \.superficie),
            (Palette.relleno, \.relleno), (Palette.rellenoFuerte, \.rellenoFuerte),
            (Palette.contraste, \.contraste), (Palette.contrasteRelleno, \.contrasteRelleno),
            (Palette.sobreContraste, \.sobreContraste), (Palette.sobreContraste2, \.sobreContraste2),
            (Palette.texto, \.texto), (Palette.texto2, \.texto2),
            (Palette.borde, \.borde), (Palette.bordeControl, \.bordeControl),
            (Palette.acento, \.acento), (Palette.acentoFuerte, \.acentoFuerte),
            (Palette.acentoSuave, \.acentoSuave), (Palette.sobreAcento, \.sobreAcento),
            (Palette.gasto, \.gasto), (Palette.gastoContraste, \.gastoContraste),
            (Palette.ingreso, \.ingreso), (Palette.ingresoContraste, \.ingresoContraste),
            (Palette.lima, \.lima), (Palette.limaFuerte, \.limaFuerte),
            (Palette.iconoReserva, \.iconoReserva), (Palette.iconoReservaContraste, \.iconoReservaContraste),
            (Palette.sobreLima, \.sobreLima), (Palette.moneda, \.moneda), (Palette.error, \.error),
            (Palette.errorSuave, \.errorSuave), (Palette.foco, \.foco),
            (Palette.velo, \.velo), (Palette.sombraFuerte, \.sombraFuerte)
        ]
        for tema in temas {
            for (color, token) in colores {
                guard let valor = pintado(color, tema) else { continue }
                XCTAssertEqual(valor, tokens(tema)[keyPath: token], "\(token) \(tema)")
            }
        }
    }

    /// Las pantallas sin rehacer pintan con los nombres anteriores: ninguna pareja de las que usan puede quedar ilegible.
    func testLosPuentesSonLegibles() {
        let pares: [String: (Color, Color)] = [
            "label/bgGrouped": (Palette.label, Palette.bgGrouped),
            "label/bgGrouped2": (Palette.label, Palette.bgGrouped2),
            "label/bgGrouped3": (Palette.label, Palette.bgGrouped3),
            "label/fill": (Palette.label, Palette.fill),
            "labelSecondary/bgGrouped": (Palette.labelSecondary, Palette.bgGrouped),
            "labelSecondary/bgGrouped2": (Palette.labelSecondary, Palette.bgGrouped2),
            "labelSecondary/bgGrouped3": (Palette.labelSecondary, Palette.bgGrouped3),
            "labelSecondary/fill": (Palette.labelSecondary, Palette.fill),
            "labelTertiary/bgGrouped2": (Palette.labelTertiary, Palette.bgGrouped2),
            "onAccent/accent": (Palette.onAccent, Palette.accent),
            "accentText/bgGrouped": (Palette.accentText, Palette.bgGrouped),
            "accentText/bgGrouped2": (Palette.accentText, Palette.bgGrouped2),
            "positiveText/bgGrouped": (Palette.positiveText, Palette.bgGrouped),
            "positiveText/bgGrouped2": (Palette.positiveText, Palette.bgGrouped2),
            "negativeText/bgGrouped": (Palette.negativeText, Palette.bgGrouped),
            "negativeText/bgGrouped2": (Palette.negativeText, Palette.bgGrouped2)
        ]
        for tema in temas {
            for (par, colores) in pares {
                guard let texto = pintado(colores.0, tema), let fondo = pintado(colores.1, tema) else { continue }
                XCTAssertGreaterThanOrEqual(contraste(texto, fondo), 4.5, "\(par) \(tema)")
            }
        }
    }

    /// Texto de color es gasto, y nada más: ningún nombre anterior de texto acaba en `acento` ni en `gasto`.
    func testNingunPuenteDeTextoEsDeColor() {
        let textos = [Palette.label, Palette.labelSecondary, Palette.labelTertiary, Palette.accentText,
                      Palette.positiveText, Palette.negativeText]
        for tema in temas {
            for texto in textos {
                guard let valor = pintado(texto, tema) else { continue }
                XCTAssertNotEqual(valor, tokens(tema).acento, "\(tema)")
                XCTAssertNotEqual(valor, tokens(tema).gasto, "\(tema)")
            }
        }
    }
    #endif
}
