import SwiftUI
import STMUI

/// El cristal (ORC-532, `CRISTAL.md` del diseño): Liquid Glass desde iOS 26 y macOS 26; antes, macizo, con las mismas
/// medidas y sombra. «Reducir transparencia» y «Aumentar contraste» los resuelve el sistema en su Liquid Glass: no se apaga a
/// mano. Ninguna pantalla decide si hay cristal: lo dice `Cristal.isOn`, y se pinta con `cristal(_:solid:in:)`.
enum Cristal {
    /// Hay cristal en un sistema de `version`. `solid` lo apaga (en DEBUG, `-STMSinCristal YES`, para ver lo macizo en un
    /// simulador con iOS 26 o más, porque Xcode ya no trae los anteriores).
    static func isOn(_ version: OperatingSystemVersion, solid: Bool) -> Bool { !solid && version.majorVersion >= 26 }

    static var isOn: Bool { isOn(ProcessInfo.processInfo.operatingSystemVersion, solid: solidRequested) }

    private static var solidRequested: Bool {
        #if DEBUG
        UserDefaults.standard.bool(forKey: "STMSinCristal")
        #else
        false
        #endif
    }
}

extension View {
    /// `shape` de Liquid Glass con `tint`; sin cristal, macizo en `solid`, con la sombra de lo que flota si `shadow`. Con
    /// `interactive`, el cristal responde al tocarlo, como un botón del sistema.
    @ViewBuilder
    func cristal(_ tint: Color, solid: Color, in shape: some Shape, interactive: Bool = false, shadow: Bool = false) -> some View {
        // CI de Linux no compila la app, pero un Xcode anterior a 26 no conoce `glassEffect`.
        #if compiler(>=6.2)
        if #available(iOS 26.0, macOS 26.0, *), Cristal.isOn {
            glassEffect(.regular.tint(tint).interactive(interactive), in: shape)
        } else {
            background { shape.fill(solid).shadow(color: shadow ? Palette.sombraFuerte : .clear, radius: 16, y: 8) }
        }
        #else
        background { shape.fill(solid).shadow(color: shadow ? Palette.sombraFuerte : .clear, radius: 16, y: 8) }
        #endif
    }

    /// Un selector de la barra de Mac (CRISTAL.md): el cristal `liquido`, sólo en la cápsula de fuera; la opción elegida va
    /// maciza. Sin cristal, el selector queda como siempre.
    func cristalSelector() -> some View { cristal(Palette.liquido, solid: .clear, in: Capsule()) }

    /// El fondo de una hoja con tarjetas dentro, como un formulario agrupado (CRISTAL.md): en Mac, Liquid Glass con tinte
    /// `cristalFondo`, sin cristal en las tarjetas ni en los campos; sin cristal, `fondo`. En iPhone esos formularios van a
    /// pantalla completa y siguen opacos, como `brandBackground()`.
    @ViewBuilder
    func sheetBackground() -> some View {
        #if os(macOS)
        scrollContentBackground(.hidden)
            .background { Color.clear.cristal(Palette.cristalFondo, solid: Palette.fondo, in: Rectangle()).ignoresSafeArea() }
        #else
        brandBackground()
        #endif
    }

    /// Los cristales de dentro se pintan juntos: dos que se tocan comparten una pieza, como los iconos seguidos de la barra
    /// de Mac.
    @ViewBuilder
    func cristalGroup(spacing: CGFloat) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, macOS 26.0, *), Cristal.isOn {
            GlassEffectContainer(spacing: spacing) { self }
        } else {
            self
        }
        #else
        self
        #endif
    }

    /// Una barra fija arriba (`edge` .top) o abajo. Con cristal no lleva banda: lo que pasa por debajo se difumina en el borde
    /// (`safeAreaBar`); macizo, va sobre `solid`.
    @ViewBuilder
    func cristalBar(_ edge: VerticalEdge, solid: Color, @ViewBuilder content: () -> some View) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, macOS 26.0, *), Cristal.isOn {
            safeAreaBar(edge: edge, spacing: 0, content: content)
        } else {
            safeAreaInset(edge: edge, spacing: 0) { content().background(solid) }
        }
        #else
        safeAreaInset(edge: edge, spacing: 0) { content().background(solid) }
        #endif
    }
}
