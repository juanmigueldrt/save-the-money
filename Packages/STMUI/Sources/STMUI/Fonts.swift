import CoreText
import SwiftUI

#if canImport(UIKit)
import UIKit
#endif

/// Letras del diseño (ORC-530): Figtree en los textos y Outfit en las cifras, variables y con licencia SIL OFL 1.1, dentro de
/// la app para que se vean igual en todos los dispositivos. Los estilos están en `TextStyle`.
public enum BrandFonts {
    /// Los textos.
    public static let family = "Figtree"
    /// Las cifras sueltas y los importes (`TextStyle.numbers`, `AmountText`).
    public static let numbers = "Outfit"

    @MainActor private static var registered = false

    /// Registra las fuentes del paquete. Llamarlo una vez al arrancar la app,
    /// antes de pintar nada.
    @MainActor
    public static func register() {
        guard !registered else { return }
        registered = true
        for name in ["Figtree", "Outfit"] {
            guard let url = Bundle.module.url(forResource: name, withExtension: "ttf", subdirectory: "Fonts") else { continue }
            CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
        }
        #if canImport(UIKit)
        styleNavigationBars()
        #endif
    }

    #if canImport(UIKit)
    /// La fuente variable a un peso exacto y con cifras tabulares, para lo que pinta UIKit.
    private static func variable(size: CGFloat, weight: CGFloat) -> UIFont {
        let wght = 0x7767_6874 // 'wght'
        let tabular: [CFString: Any] = [kCTFontOpenTypeFeatureTag: "tnum", kCTFontOpenTypeFeatureValue: 1]
        let attributes: [CFString: Any] = [
            kCTFontFamilyNameAttribute: family,
            kCTFontVariationAttribute: [wght: weight],
            kCTFontFeatureSettingsAttribute: [tabular]
        ]
        let descriptor = CTFontDescriptorCreateWithAttributes(attributes as CFDictionary)
        return CTFontCreateWithFontDescriptor(descriptor, size, nil) as UIFont
    }

    /// Título grande en `titulo` (28 a 600) y título pequeño en `cabecera` (17 a 500), que es el tamaño de la barra.
    /// Las barras son de vidrio del sistema.
    @MainActor
    private static func styleNavigationBars() {
        let label = UIColor(Palette.texto)
        let appearance = UINavigationBar.appearance()
        appearance.largeTitleTextAttributes = [
            .font: UIFontMetrics(forTextStyle: .largeTitle).scaledFont(for: variable(size: 28, weight: 600)),
            .foregroundColor: label, .kern: -0.56
        ]
        appearance.titleTextAttributes = [.font: variable(size: 17, weight: 500), .foregroundColor: label, .kern: -0.085]
    }
    #endif
}
