import SwiftUI

/// Las siete duraciones de la tabla de animaciones (ORC-487), y el fundido que queda con «Reducir movimiento».
/// Son las mismas que en Android (`ui/movimiento/Movimiento.kt`).
public enum Motion {
    /// Pulsar y soltar.
    public static let toque = Animation.easeOut(duration: 0.1)
    /// Cursor, foco y chips.
    public static let rapido = Animation.easeOut(duration: 0.16)
    /// Hojas, avisos y cambio de pestaña.
    public static let normal = Animation.easeInOut(duration: normalSeconds)
    /// Entrada de gráficos.
    public static let grafico = Animation.timingCurve(0.2, 0.8, 0.2, 1, duration: graficoSeconds)
    /// Una tarjeta al soltarla.
    public static let soltar = Animation.interpolatingSpring(mass: 1, stiffness: 380, damping: 27)
    /// Lo que se aparta.
    public static let reacomodo = Animation.interpolatingSpring(mass: 1, stiffness: 300, damping: 30)
    /// Una tarjeta al levantarla.
    public static let levantar = Animation.interpolatingSpring(mass: 1, stiffness: 500, damping: 32)
    /// Lo único que queda sin movimiento.
    public static let fundido = Animation.linear(duration: 0.1)

    public static let normalSeconds = 0.24
    public static let graficoSeconds = 0.6
    /// Entre una barra y la siguiente.
    public static let escalon = 0.04

    /// Un recorrido, una escala o un giro: con «Reducir movimiento», ninguno, y lo que cambia sale ya en su sitio.
    public static func recorrido(_ animation: Animation, reduceMotion: Bool) -> Animation? {
        reduceMotion ? nil : animation
    }

    /// Un cambio de opacidad o de color: con «Reducir movimiento», el fundido corto.
    public static func tinta(_ animation: Animation, reduceMotion: Bool) -> Animation {
        reduceMotion ? fundido : animation
    }

    /// La pieza `index` de un gráfico: salen una detrás de otra.
    public static func pieza(_ index: Int, _ animation: Animation = grafico) -> Animation {
        animation.delay(Double(index) * escalon)
    }
}
