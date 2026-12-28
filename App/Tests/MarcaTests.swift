import SwiftUI
import XCTest
@testable import SaveTheMoney
import STMUI

#if canImport(UIKit)
import UIKit
#else
import AppKit
#endif

/// El logotipo de la marca del 28 de diciembre de 2026 (ORC-529): un dibujo del catálogo, con la moneda azul en claro y
/// lima en oscuro (`moneda`), y las letras negras o blancas.
final class MarcaTests: XCTestCase {
    /// Centro de la moneda (la barra de la A), en fracción del dibujo de 1000 × 85,6.
    private let moneda = CGPoint(x: 0.1096, y: 0.845)
    /// Un punto dentro del trazo izquierdo de la A.
    private let letra = CGPoint(x: 0.0866, y: 0.707)

    func testElLogotipoEstaEnElCatalogoConSuProporcion() throws {
        let tamano = try XCTUnwrap(pintado(oscuro: false)).size
        XCTAssertEqual(tamano.width / tamano.height, Logotipo.aspectRatio, accuracy: 0.1) // El catálogo redondea el alto a 86.
    }

    func testLaMonedaEsAzulEnClaroYLimaEnOscuro() throws {
        let claro = try XCTUnwrap(pintado(oscuro: false))
        let oscuro = try XCTUnwrap(pintado(oscuro: true))
        XCTAssertEqual(claro.color(en: moneda), 0x0B60FE)
        XCTAssertEqual(oscuro.color(en: moneda), 0xB4F03C)
        XCTAssertEqual(claro.color(en: letra), 0x141414)
        XCTAssertEqual(oscuro.color(en: letra), 0xFFFFFF)
    }

    /// El logotipo pintado a 1000 × 86 en el modo pedido, sobre transparente.
    private func pintado(oscuro: Bool) -> Mapa? {
        let size = CGSize(width: 1000, height: 86)
        #if canImport(UIKit)
        let traits = UITraitCollection(userInterfaceStyle: oscuro ? .dark : .light)
        guard let image = UIImage(named: "Logotipo", in: .main, compatibleWith: traits) else { return nil }
        let format = UIGraphicsImageRendererFormat(for: traits)
        format.scale = 1
        let cgImage = UIGraphicsImageRenderer(size: size, format: format).image { _ in
            image.draw(in: CGRect(origin: .zero, size: size))
        }.cgImage
        return cgImage.map { Mapa($0, proporcion: image.size) }
        #else
        guard let image = NSImage(named: "Logotipo"),
              let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(size.width), pixelsHigh: Int(size.height),
                                         bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
                                         colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0),
              let context = NSGraphicsContext(bitmapImageRep: rep) else { return nil }
        NSAppearance(named: oscuro ? .darkAqua : .aqua)?.performAsCurrentDrawingAppearance {
            NSGraphicsContext.saveGraphicsState()
            NSGraphicsContext.current = context
            image.draw(in: CGRect(origin: .zero, size: size))
            NSGraphicsContext.restoreGraphicsState()
        }
        return rep.cgImage.map { Mapa($0, proporcion: image.size) }
        #endif
    }
}

/// Los píxeles de una imagen en sRGB, para leer el color de un punto.
private struct Mapa {
    let size: CGSize
    private let ancho: Int
    private let alto: Int
    private let bytes: [UInt8]

    init(_ image: CGImage, proporcion: CGSize) {
        size = proporcion
        ancho = image.width
        alto = image.height
        var bytes = [UInt8](repeating: 0, count: ancho * alto * 4)
        let context = CGContext(data: &bytes, width: ancho, height: alto, bitsPerComponent: 8, bytesPerRow: ancho * 4,
                                space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        context?.draw(image, in: CGRect(x: 0, y: 0, width: ancho, height: alto))
        self.bytes = bytes
    }

    /// 0xRRGGBB del punto, en fracción del dibujo con el origen arriba a la izquierda; nil si es transparente.
    func color(en punto: CGPoint) -> UInt32? {
        let x = Int(punto.x * CGFloat(ancho)), y = Int(punto.y * CGFloat(alto))
        let i = (y * ancho + x) * 4
        guard bytes[i + 3] == 255 else { return nil }
        return UInt32(bytes[i]) << 16 | UInt32(bytes[i + 1]) << 8 | UInt32(bytes[i + 2])
    }
}
