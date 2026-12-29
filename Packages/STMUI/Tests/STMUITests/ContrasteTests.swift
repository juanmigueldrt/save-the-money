import SwiftUI
import XCTest
import STMCore
@testable import STMUI

/// AA en los cuatro temas de Apple (claro, oscuro y sus versiones de más contraste), con las dos parejas de colores: 4,5 en
/// texto y 3 en iconos, bordes y controles. Los pares son los de la tabla «Contraste» del diseño; es el espejo del
/// `ContrasteTest` de Android.
final class ContrasteTests: XCTestCase {
    private typealias Token = KeyPath<Tokens, UInt32>

    private struct Tema {
        var oscuro: Bool
        var masContraste: Bool
        var pareja: ColorPair
    }

    private let temas: [Tema] = ColorPair.allCases.flatMap { pareja in
        [false, true].flatMap { oscuro in [false, true].map { Tema(oscuro: oscuro, masContraste: $0, pareja: pareja) } }
    }

    private func tokens(_ tema: Tema) -> Tokens {
        Tokens.tema(oscuro: tema.oscuro, masContraste: tema.masContraste, pareja: tema.pareja)
    }

    override func tearDown() {
        PaletteChoice.shared.pair = .original
        super.tearDown()
    }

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

    func testHayUnaSolaLimaEnCadaPareja() {
        for pareja in ColorPair.allCases {
            XCTAssertEqual(Set(temas.filter { $0.pareja == pareja }.map { tokens($0).lima }).count, 1, "\(pareja)")
        }
    }

    /// Tabla «Parejas de colores» de `TOKENS.md`: «Chicle», rosa y amarillo.
    func testChicleEsLaDelDiseno() {
        let claro = Tokens.tema(oscuro: false, masContraste: false, pareja: .chicle)
        let oscuro = Tokens.tema(oscuro: true, masContraste: false, pareja: .chicle)
        XCTAssertEqual([claro.acento, claro.acentoFuerte, claro.acentoSuave, claro.lima, claro.limaFuerte],
                       [0xFFD30186, 0xFFB50071, 0xFFFFE2ED, 0xFFF9E50C, 0xFFE0CE05])
        XCTAssertEqual([oscuro.acento, oscuro.acentoFuerte, oscuro.acentoSuave, oscuro.lima, oscuro.limaFuerte],
                       [0xFFD30186, 0xFFB50071, 0xFF4D1632, 0xFFF9E50C, 0xFFFFF69D])
    }

    /// Ingresos, gastos, avisos, `moneda` y lo demás no cambian con la pareja; «Original» es la de serie. Del cristal, solo
    /// `liquidoAcento`.
    func testLaParejaSoloCambiaSusSeisColores() {
        for oscuro in [false, true] {
            for masContraste in [false, true] {
                let deSerie = Tokens.tema(oscuro: oscuro, masContraste: masContraste)
                XCTAssertEqual(Tokens.tema(oscuro: oscuro, masContraste: masContraste, pareja: .original), deSerie)
                var chicle = Tokens.tema(oscuro: oscuro, masContraste: masContraste, pareja: .chicle)
                XCTAssertNotEqual(chicle, deSerie)
                chicle.acento = deSerie.acento
                chicle.acentoFuerte = deSerie.acentoFuerte
                chicle.acentoSuave = deSerie.acentoSuave
                chicle.lima = deSerie.lima
                chicle.limaFuerte = deSerie.limaFuerte
                chicle.liquidoAcento = deSerie.liquidoAcento
                XCTAssertEqual(chicle, deSerie, "oscuro \(oscuro), más contraste \(masContraste)")
            }
        }
        XCTAssertEqual(PaletteChoice().pair, .original)
    }

    // MARK: Cristal (ORC-532, `CRISTAL.md`); espejo del `ContrasteTest` de Android

    /// Los siete tokens del cristal son los de la ficha, con las dos parejas: solo `liquidoAcento` cambia con la pareja.
    /// «Aumentar contraste» no los toca: el Liquid Glass del sistema se adapta solo.
    func testLosTokensDelCristalSonLosDeLaFicha() {
        let ficha: [String: [UInt32]] = [
            "original claro": [0xA8FFFFFF, 0xEBFFFFFF, 0xF0EAEAEA, 0x12000000, 0x80FFFFFF, 0xEBFFFFFF, 0xF00B60FE],
            "original oscuro": [0xA81E1E1E, 0xDB1E1E1E, 0xD6000000, 0x14FFFFFF, 0x9C1E1E1E, 0xDB1E1E1E, 0xF00B60FE],
            "chicle claro": [0xA8FFFFFF, 0xEBFFFFFF, 0xF0EAEAEA, 0x12000000, 0x80FFFFFF, 0xEBFFFFFF, 0xF0D30186],
            "chicle oscuro": [0xA81E1E1E, 0xDB1E1E1E, 0xD6000000, 0x14FFFFFF, 0x9C1E1E1E, 0xDB1E1E1E, 0xF0D30186]
        ]
        for tema in temas {
            let t = tokens(tema)
            let modo = "\(tema.pareja.rawValue) \(tema.oscuro ? "oscuro" : "claro")"
            XCTAssertEqual([t.cristal, t.cristalFuerte, t.cristalFondo, t.cristalBorde, t.liquido, t.liquidoFuerte, t.liquidoAcento],
                           ficha[modo], "\(tema)")
        }
    }

    /// `arriba` (0xAARRGGBB con transparencia) pintado sobre `abajo`, opaco.
    private func encima(_ arriba: UInt32, _ abajo: UInt32) -> UInt32 {
        let alfa = Double(arriba >> 24) / 255
        return [16, 8, 0].reduce(0xFF00_0000) { argb, desplazamiento in
            let a = Double((arriba >> UInt32(desplazamiento)) & 0xFF), b = Double((abajo >> UInt32(desplazamiento)) & 0xFF)
            return argb | UInt32((a * alfa + b * (1 - alfa)).rounded()) << UInt32(desplazamiento)
        }
    }

    /// El peor caso de la ficha: una tarjeta entera debajo del cristal, sin contar el desenfoque. Detrás, la superficie, la
    /// tarjeta de contraste, el fondo, el acento y la lima, con las dos parejas y con más contraste. Lo de `cristalFuerte` solo
    /// sale en hojas, menús y diálogos, así que se mide con el velo debajo.
    func testElTextoSobreCristalLlegaA4coma5() {
        struct Par { var nombre: String; var texto: Token; var cristal: Token; var conVelo = false }
        let pares = [
            Par(nombre: "texto/cristal", texto: \.texto, cristal: \.cristal), Par(nombre: "texto/liquido", texto: \.texto, cristal: \.liquido),
            Par(nombre: "texto2/cristalFuerte", texto: \.texto2, cristal: \.cristalFuerte, conVelo: true),
            Par(nombre: "error/cristalFuerte", texto: \.error, cristal: \.cristalFuerte, conVelo: true),
            Par(nombre: "gasto/cristalFuerte", texto: \.gasto, cristal: \.cristalFuerte, conVelo: true),
            Par(nombre: "ingreso/cristalFuerte", texto: \.ingreso, cristal: \.cristalFuerte, conVelo: true),
            Par(nombre: "texto2/cristalFondo", texto: \.texto2, cristal: \.cristalFondo),
            Par(nombre: "sobreAcento/liquidoAcento", texto: \.sobreAcento, cristal: \.liquidoAcento)
        ]
        for tema in temas {
            let t = tokens(tema)
            for debajo in [t.superficie, t.contraste, t.fondo, t.acento, t.lima] {
                for par in pares {
                    let fondo = encima(t[keyPath: par.cristal], par.conVelo ? encima(t.velo, debajo) : debajo)
                    let valor = contraste(t[keyPath: par.texto], fondo)
                    XCTAssertGreaterThanOrEqual(valor, 4.5, "\(par.nombre) sobre \(String(debajo, radix: 16)) da \(valor) \(tema)")
                }
            }
        }
    }

    #if canImport(AppKit)
    /// Lo que pinta la app con ese `Color` en un tema, como 0xAARRGGBB. Sin «Aumentar contraste» activado en el
    /// sistema, macOS no da las apariencias de más contraste: de esos dos temas solo se comprueban aquí los tokens.
    private func pintado(_ color: Color, _ tema: Tema) -> UInt32? {
        let nombre: NSAppearance.Name = switch (tema.oscuro, tema.masContraste) {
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

    /// Los `Color` que usa la app pintan, en cada uno de los cuatro temas y con la pareja elegida, el token que comprueban
    /// las pruebas de arriba.
    func testCadaColorPintaSuToken() {
        for tema in temas {
            PaletteChoice.shared.pair = tema.pareja
            for (color, token) in coloresDeLaApp() {
                guard let valor = pintado(color, tema) else { continue }
                XCTAssertEqual(valor, tokens(tema)[keyPath: token], "\(token) \(tema)")
            }
        }
    }

    /// Se leen cada vez: los de la pareja cambian con `PaletteChoice`.
    private func coloresDeLaApp() -> [(Color, Token)] {
        [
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
            (Palette.velo, \.velo), (Palette.sombraFuerte, \.sombraFuerte),
            (Palette.cristal, \.cristal), (Palette.cristalFuerte, \.cristalFuerte), (Palette.cristalFondo, \.cristalFondo),
            (Palette.cristalBorde, \.cristalBorde), (Palette.liquido, \.liquido), (Palette.liquidoFuerte, \.liquidoFuerte),
            (Palette.liquidoAcento, \.liquidoAcento)
        ]
    }

    /// Las pantallas sin rehacer pintan con los nombres anteriores: ninguna pareja de las que usan puede quedar ilegible.
    func testLosPuentesSonLegibles() {
        // Se leen con cada pareja: los de la pareja cambian con `PaletteChoice`.
        func pares() -> [String: (Color, Color)] { [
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
        ] }
        for tema in temas {
            PaletteChoice.shared.pair = tema.pareja
            for (par, colores) in pares() {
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
            PaletteChoice.shared.pair = tema.pareja
            for texto in textos {
                guard let valor = pintado(texto, tema) else { continue }
                XCTAssertNotEqual(valor, tokens(tema).acento, "\(tema)")
                XCTAssertNotEqual(valor, tokens(tema).gasto, "\(tema)")
            }
        }
    }
    #endif
}
