import STMCore
import STMUI
import SwiftUI

/// La tarjeta de contraste de una meta (GRAFICOS.md, «Monedas»): lo ahorrado, el porcentaje (o ✓ si ya está) y las cien monedas.
/// Las de pagar una deuda dicen «Llevas pagado». Como `TarjetaMonedas` en Android.
struct GoalCoinsCard: View {
    let goal: Goal
    let coins: GoalCoins
    let today: CalendarDay
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let debt = goal.kind == .debt
        VStack(alignment: .leading, spacing: Spacing.s8) {
            VStack(alignment: .leading, spacing: Spacing.s4) {
                Text(debt ? String(localized: "Llevas pagado") : String(localized: "Llevas ahorrado"))
                    .textStyle(.detalle).foregroundStyle(Palette.sobreContraste2)
                HStack(alignment: .lastTextBaseline) {
                    AmountText(Money(minor: coins.saved)).textStyle(.cifraGrande).foregroundStyle(Palette.sobreContraste)
                    Spacer(minLength: Spacing.s8)
                    if coins.isReached && !dynamicTypeSize.isChartLarge {
                        Image(systemName: "checkmark.circle.fill").font(.system(size: 28)).foregroundStyle(Palette.sobreContraste)
                            .accessibilityLabel(Text(verbatim: "\(coins.filled) %"))
                    } else {
                        Text(verbatim: "\(coins.filled)\u{00A0}%").numberStyle(.cifra).foregroundStyle(Palette.sobreContraste)
                    }
                }
                Text(detail).textStyle(.detalle).foregroundStyle(Palette.sobreContraste2)
            }
            .accessibilityElement(children: .combine)
            GoalCoinsChart(coins: coins, speech: speech, thing: goal.id.uuidString, today: today)
                .padding(.top, Spacing.s8)
        }
        .padding(Spacing.s16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Palette.contraste, in: RoundedRectangle(cornerRadius: Radius.tarjeta, style: .continuous))
    }

    /// «De 1.200,00 €. Cada moneda son 12,00 €.» o, si ya está, «Meta conseguida el 21 de diciembre» (con el año si no es este).
    private var detail: String {
        let debt = goal.kind == .debt
        guard coins.isReached else {
            return String(localized: "De \(Money(minor: coins.target).formatted()). Cada moneda son \(Money(minor: coins.coinValue).formatted()).")
        }
        guard let day = coins.reachedOn else { return debt ? String(localized: "¡Deuda pagada!") : String(localized: "¡Meta conseguida!") }
        let date = Self.date(day, today: today)
        return debt ? String(localized: "Deuda pagada el \(date)") : String(localized: "Meta conseguida el \(date)")
    }

    /// «Vacaciones, 57 %. Llevas 684,00 € de 1.200,00 €.»
    private var speech: String {
        let saved = ChartSpeech.amount(coins.saved), target = ChartSpeech.amount(coins.target)
        return goal.kind == .debt
            ? String(localized: "\(goal.trimmedName), \(coins.filled) %. Llevas pagado \(saved) de \(target).")
            : String(localized: "\(goal.trimmedName), \(coins.filled) %. Llevas \(saved) de \(target).")
    }

    /// «21 de diciembre», con el año si no es el de hoy: una meta dura años.
    static func date(_ day: CalendarDay, today: CalendarDay) -> String {
        day.year == today.year ? day.longTitle : "\(day.longTitle) de \(String(day.year))"
    }
}

/// Las cien monedas (G17): las llenas en lima, con su canto; las que faltan, apagadas. Caen por filas y botan en su sitio. Un
/// cuadrado del ancho que tenga y un solo elemento para VoiceOver. Entra una vez al día por cada meta (`thing`).
struct GoalCoinsChart: View {
    let coins: GoalCoins
    let speech: String
    let thing: String
    let today: CalendarDay

    /// Todas, 2,3 s; cada una cae en 900 ms.
    static let duration = 2300.0
    static let fall = 900.0

    /// Cuándo empieza a caer la moneda `index`: por filas, con hasta 300 ms al azar (siempre el mismo).
    static func start(_ index: Int) -> Double { 100 + Double(GoalCoins.place(index).row) * 120 + abs(sin(Double(index) * 7.3)) * 300 }

    var body: some View {
        ChartClock(key: "monedas", thing: thing, today: today, duration: Self.duration) { ms in
            Canvas { context, size in draw(&context, size, ms) }
        }
        .aspectRatio(1, contentMode: .fit)
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(speech)
    }

    private func draw(_ context: inout GraphicsContext, _ size: CGSize, _ ms: Double) {
        let pitch = size.width / Double(GoalCoins.perRow), r = pitch * 0.43
        func center(_ index: Int, fall: Double = 0) -> CGPoint {
            let (column, row) = GoalCoins.place(index)
            let y = size.height - pitch * (Double(row) + 0.5)
            return CGPoint(x: pitch * (Double(column) + 0.5), y: y - fall * (y + r))
        }
        func circle(_ c: CGPoint, _ radius: Double) -> Path {
            Path(ellipseIn: CGRect(x: c.x - radius, y: c.y - radius, width: 2 * radius, height: 2 * radius))
        }
        for i in 0..<GoalCoins.total { context.fill(circle(center(i), r), with: .color(Palette.contrasteRelleno)) }
        for i in 0..<coins.filled {
            let progress = (ms - Self.start(i)) / Self.fall
            guard progress > 0 else { continue }
            let spot = center(i, fall: ChartCurve.bounce(progress))
            context.fill(circle(spot, r - 0.5), with: .color(Palette.lima))
            context.stroke(circle(spot, r - 0.5), with: .color(Palette.sobreLima), lineWidth: 1)
            context.stroke(circle(spot, r * 0.68), with: .color(Palette.sobreLima.opacity(0.4)), lineWidth: 1)
        }
    }
}
