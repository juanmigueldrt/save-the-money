import STMCore
import STMUI
import SwiftUI

/// Pagos, vista «Próximos» (GRAFICOS.md, «Órbita»): lo que vas a pagar en los próximos 14 días, con su total, el dibujo y la lista
/// con todos, lo vencido primero. Los pagos fijos se marcan como en «Mes»; los cargos de tarjeta y las aportaciones abren su día.
/// Como `Proximos` de la pantalla 43 de Android.
struct UpcomingPayments: View {
    let orbit: PaymentOrbit
    let actions: PaymentActions
    let openDay: (CalendarDay) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s12) {
            VStack(alignment: .leading, spacing: Spacing.s4) {
                VStack(alignment: .leading, spacing: Spacing.s4) {
                    Text("En los próximos 14 días").textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
                    AmountText(Money(minor: -orbit.total)).textStyle(.cifraGrande).foregroundStyle(Palette.texto)
                    Text(orbit.isEmpty ? Self.next(orbit) ?? String(localized: "No hay pagos a la vista.")
                         : String(localized: "Más cerca del centro, antes se cobra"))
                        .textStyle(.detalle).foregroundStyle(Palette.texto2)
                }
                .accessibilityElement(children: .combine)
                PaymentOrbitChart(orbit: orbit, speech: Self.speech(orbit)).padding(.top, Spacing.s4)
            }
            .card()
            if orbit.isEmpty { PaymentNote(text: String(localized: "Los pagos de después están en «Mes».")) }
            if !orbit.list.isEmpty {
                PaymentSection(title: "Por pagar") {
                    ForEach(Array(orbit.list.enumerated()), id: \.offset) { i, payment in
                        if i > 0 { Divider().overlay(Palette.borde) }
                        if let fixed = payment.entry.scheduled {
                            PaymentRow(payment: fixed, actions: actions)
                        } else if let other = payment.entry.calendar {
                            Button { openDay(payment.day) } label: { ExpectedRow(payment: other, showsDay: true) }.buttonStyle(.plain)
                        }
                    }
                }
            }
        }
    }

    /// «El siguiente es Luz, el 23 de enero.»; nulo si no hay siguiente.
    static func next(_ orbit: PaymentOrbit) -> String? {
        orbit.next.map { String(localized: "El siguiente es \($0.name), el \(GoalCoinsCard.date($0.day, today: orbit.today)).") }
    }

    /// «Próximos 14 días: 5 pagos, 1.016,34 €. El primero es Luz, 64,20 €, dentro de 2 días.» Lo vencido no está: no tiene
    /// distancia y lo leen las filas de debajo.
    static func speech(_ orbit: PaymentOrbit) -> String {
        guard let first = orbit.upcoming.first else {
            let empty = String(localized: "Próximos 14 días: sin pagos.")
            return next(orbit).map { "\(empty) \($0)" } ?? empty
        }
        let count = orbit.upcoming.count
        let payments = count == 1 ? String(localized: "1 pago") : String(localized: "\(count) pagos")
        let when = switch first.days ?? 0 {
        case 0: String(localized: "hoy")
        case 1: String(localized: "mañana")
        case let days: String(localized: "dentro de \(days) días")
        }
        return String(localized: "Próximos 14 días: \(payments), \(ChartSpeech.amount(orbit.total)).") + " "
            + String(localized: "El primero es \(first.name), \(ChartSpeech.amount(first.amount)), \(when).")
    }
}

/// La órbita (G20): «Hoy» en el centro, aros a 7 y 14 días, y cada pago a la distancia de los días que faltan, con el área de su
/// importe. Los aros se abren, «Hoy» bota y cada pago llega girando hasta su día. Un solo elemento para VoiceOver; tocar un pago
/// enseña su nombre e importe debajo (G21). Con la letra grande, los pagos van sin rótulo: están en la lista de debajo.
struct PaymentOrbitChart: View {
    let orbit: PaymentOrbit
    let speech: String
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var touch = ChartTouch()

    static let duration = 2000.0
    static let arrival = 1150.0
    /// Los dos aros: a una semana y al final del plazo.
    static let rings = PaymentOrbitLayout.rings
    /// Lo ancho que puede ser el rótulo de un pago: el nombre largo se corta.
    static let labelWidth = 120.0

    /// De 0 a 1, lo que lleva el pago `index` en llegar a su sitio.
    private static func arrived(_ ms: Double, _ index: Int) -> Double {
        ms >= duration ? 1 : ChartCurve.part(ms, from: 300 + Double(index) * 120, length: arrival)
    }

    /// Dónde está el pago a los `u` de su llegada: entra desde fuera del aro grande girando 2,6 radianes.
    private static func spot(_ layout: PaymentOrbitLayout, _ piece: PaymentOrbitLayout.Piece, _ u: Double) -> CGPoint {
        let far = layout.r1 * 1.3, d = far + (piece.distance - far) * u, angle = piece.angle - (1 - u) * 2.6
        return CGPoint(x: layout.cx + cos(angle) * d, y: layout.cy - sin(angle) * d)
    }

    /// Lo que sale, con su menos: «−64,20 €».
    static func amount(_ payment: PaymentOrbit.Payment) -> WrittenAmount { Money(minor: -payment.amount).signedWritten() }

    var body: some View {
        let large = dynamicTypeSize.isChartLarge
        VStack(alignment: .leading, spacing: 6) {
            GeometryReader { proxy in
                let layout = PaymentOrbitLayout(orbit: orbit, width: proxy.size.width, height: proxy.size.height, large: large)
                ChartClock(key: "orbita", today: orbit.today, duration: Self.duration) { ms in
                    ZStack(alignment: .topLeading) {
                        Canvas { context, _ in under(&context, layout, ms) }
                        ForEach(Self.rings.indices, id: \.self) { i in
                            let width = large ? 74.0 : 56.0
                            Text("\(Self.rings[i]) días").textStyle(.micro).foregroundStyle(Palette.texto2).lineLimit(1)
                                .frame(width: width).background(Palette.superficie)
                                .offset(x: layout.cx - width / 2, y: layout.cy - layout.ring(Self.rings[i]) - (large ? 11 : 9))
                                .opacity(ChartCurve.quick(ms, from: 500 + Double(i) * 100))
                        }
                        Text("Hoy").textStyle(.micro).foregroundStyle(Palette.sobreContraste).lineLimit(1)
                            .frame(width: layout.center * 2, height: layout.center * 2)
                            .offset(x: layout.cx - layout.center, y: layout.cy - layout.center)
                            .opacity(ChartCurve.quick(ms, from: 100))
                        if !large {
                            let labels = Self.labels(layout)
                            ForEach(layout.pieces.indices.filter { labels[$0] != nil }, id: \.self) { i in
                                let piece = layout.pieces[i], above = labels[i] == true
                                VStack(spacing: 0) {
                                    Text(piece.payment.name).textStyle(.micro).lineLimit(1)
                                    AmountText(Self.amount(piece.payment)).textStyle(.micro)
                                }
                                .foregroundStyle(Palette.texto)
                                .padding(.horizontal, 5)
                                .background(Palette.superficie, in: RoundedRectangle(cornerRadius: 6))
                                .frame(width: Self.labelWidth, height: PaymentOrbitLayout.label,
                                       alignment: above ? .bottom : .top)
                                .offset(x: piece.x - Self.labelWidth / 2,
                                        y: above ? piece.y - piece.radius - 2 - PaymentOrbitLayout.label : piece.y + piece.radius + 2)
                                .opacity(min(1, max(0, (Self.arrived(ms, i) - 0.96) / 0.04)) * touch.ink(i))
                            }
                        }
                        // Encima de todo: los pagos, que no tapa ningún rótulo.
                        Canvas { context, _ in over(&context, layout, ms) }
                    }
                }
                .dynamicTypeSize(...DynamicTypeSize.chartLabels)
                .chartTouch($touch) { layout.touched(x: $0.x, y: $0.y) }
            }
            .aspectRatio(1, contentMode: .fit)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(speech)
            let drawn = orbit.drawn
            let chosen = touch.chosen.flatMap { drawn.indices.contains($0) ? drawn[$0] : nil }
            ChartFooter(name: chosen?.name, amount: chosen.map(Self.amount), hint: String(localized: "Toca un pago para ver su importe"),
                        all: drawn.map { ($0.name, Self.amount($0)) })
        }
    }

    /// Los pagos que llevan rótulo y si va encima: por orden, debajo (o encima si abajo no cabe) y, si ahí pisa otro rótulo, otro
    /// pago, «Hoy» o los días de un aro, al otro lado. Si tampoco cabe, va sin rótulo: se ve al tocarlo y en la lista. El ancho, por encima, por letras.
    static func labels(_ layout: PaymentOrbitLayout) -> [Int: Bool] {
        func box(_ x: Double, _ y: Double, _ r: Double) -> CGRect { CGRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r) }
        var taken = [box(layout.cx, layout.cy, layout.center)]
            + rings.map { CGRect(x: layout.cx - 28, y: layout.cy - layout.ring($0) - 9, width: 56, height: 18) }
        var result: [Int: Bool] = [:]
        let circles = layout.pieces.map { box($0.x, $0.y, $0.radius) }
        for (i, piece) in layout.pieces.enumerated() {
            let width = min(labelWidth, Double(max(piece.payment.name.count, 9)) * 6 + 10)
            for above in [piece.labelAbove, !piece.labelAbove] {
                let y = above ? piece.y - piece.radius - 2 - PaymentOrbitLayout.label : piece.y + piece.radius + 2
                let rect = CGRect(x: piece.x - width / 2, y: y, width: width, height: PaymentOrbitLayout.label)
                guard rect.minY >= 0, rect.maxY <= layout.height, !taken.contains(where: rect.intersects),
                      !circles.indices.contains(where: { $0 != i && circles[$0].intersects(rect) }) else { continue }
                result[i] = above
                taken.append(rect)
                break
            }
        }
        return result
    }

    private func circle(_ c: CGPoint, _ r: Double) -> Path { Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: 2 * r, height: 2 * r)) }

    /// Debajo: los aros y «Hoy».
    private func under(_ context: inout GraphicsContext, _ layout: PaymentOrbitLayout, _ ms: Double) {
        let center = CGPoint(x: layout.cx, y: layout.cy)
        for (i, days) in Self.rings.enumerated() {
            let r = layout.ring(days) * ChartCurve.part(ms, from: Double(i) * 100, length: 700)
            if r > 0 { context.stroke(circle(center, r - 0.5), with: .color(Palette.bordeControl), lineWidth: 1) }
        }
        let today = layout.center * (ms >= Self.duration ? 1 : ChartCurve.spring(ms))
        if today > 0 { context.fill(circle(center, today), with: .color(Palette.contraste)) }
    }

    private func over(_ context: inout GraphicsContext, _ layout: PaymentOrbitLayout, _ ms: Double) {
        for (i, piece) in layout.pieces.enumerated() {
            let u = Self.arrived(ms, i)
            let r = piece.radius * min(1, max(0, u * 4))
            if r > 0 { context.fill(circle(Self.spot(layout, piece, u), r), with: .color(Palette.acento.opacity(touch.ink(i)))) }
        }
    }
}
