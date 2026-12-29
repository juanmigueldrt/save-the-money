import STMCore
import STMUI
import SwiftUI

/// «Lo que queda del mes» (GRAFICOS.md, «Escalera»), encima de las cifras de Presupuesto y con sus mismas cifras: de los ingresos
/// a lo que queda. Sin ingresos no hay dibujo: se pide el primero. Con la letra grande, el dibujo va sin rótulos y sus datos, en
/// filas.
struct StairsCard: View {
    let stairs: Stairs
    let period: BudgetPeriod
    let isCurrent: Bool
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var addingIncome = false

    var body: some View {
        let short = stairs.left < 0
        VStack(alignment: .leading, spacing: Spacing.s4) {
            Text(short ? String(localized: "Lo que falta del mes") : String(localized: "Lo que queda del mes"))
                .textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
            if stairs.isEmpty {
                Text("Falta un ingreso de \(period.month.name). Con él verás lo que te queda.")
                    .textStyle(.cuerpo).foregroundStyle(Palette.texto2)
                Button { addingIncome = true } label: { Label("Añadir ingreso", systemImage: "plus") }
                    .buttonStyle(SecondaryButtonStyle())
                    .padding(.top, Spacing.s8)
            } else {
                Text(!short ? String(localized: "De lo que entra a lo que te queda")
                     : isCurrent ? String(localized: "Este mes sale más de lo que entra") : String(localized: "Sale más de lo que entra"))
                    .textStyle(.detalle).foregroundStyle(Palette.texto2)
                StairsChart(stairs: stairs, speech: speech, today: CalendarDay()).padding(.top, 2)
                if dynamicTypeSize.isChartLarge {
                    ForEach(stairs.bars.indices, id: \.self) { i in
                        let bar = stairs.bars[i]
                        Divider()
                        BesideOrBelow {
                            Text(StairsChart.name(bar)).textStyle(.cuerpo).foregroundStyle(Palette.texto)
                            AmountText(StairsChart.amount(bar)).textStyle(.cuerpoFuerte)
                                .foregroundStyle(bar.kind == .left && bar.amount < 0 ? Palette.error : Palette.texto)
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
            }
        }
        .card()
        .sheet(isPresented: $addingIncome) { MovementFormView(movement: nil, accountId: nil, startsAsIncome: true) }
    }

    /// «Lo que queda del mes. De 2.150,00 € de ingresos te quedan 865,40 €. Los mayores gastos son Vivienda, Supermercado y
    /// Regalos.»
    private var speech: String {
        let income = ChartSpeech.amount(stairs.income)
        var text = stairs.left < 0
            ? String(localized: "Lo que falta del mes. De \(income) de ingresos te faltan \(ChartSpeech.amount(-stairs.left)).")
            : String(localized: "Lo que queda del mes. De \(income) de ingresos te quedan \(ChartSpeech.amount(stairs.left)).")
        let names = stairs.top.map(\.name)
        if names.count == 1 { text += " " + String(localized: "El mayor gasto es \(names[0]).") }
        if names.count > 1 { text += " " + String(localized: "Los mayores gastos son \(ChartSpeech.list(names)).") }
        return text
    }
}

/// La escalera (G16): los ingresos y lo que queda van en lima; cada gasto, en el acento; lo que falta, en rojo y bajo la línea de
/// cero. Un solo elemento para VoiceOver; tocar una barra enseña su nombre e importe debajo (G21).
struct StairsChart: View {
    let stairs: Stairs
    let speech: String
    let today: CalendarDay
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var touch = ChartTouch()
    /// Lo ancho de la cifra de cada barra, medido: con la letra grande, un importe largo no cabe en una caja fija (como Android).
    @State private var figures: [Int: Double] = [:]

    /// Cada barra empieza 170 ms después de la anterior y crece en 600 ms.
    private static let step = 170.0
    private static let grow = 600.0

    /// El nombre que se enseña. Con las barras estrechas, «Entra», «Queda» y «Faltan»; al tocar, al pasar el puntero y en
    /// VoiceOver, siempre el entero.
    static func name(_ bar: Stairs.Bar, narrow: Bool = false) -> String {
        guard narrow else { return bar.name }
        switch bar.kind {
        case .income: return String(localized: "Entra")
        case .left: return bar.amount < 0 ? String(localized: "Faltan") : String(localized: "Queda")
        default: return bar.name
        }
    }

    /// Los gastos con su menos; lo que entra y lo que queda, sin signo; «Otros» que sube, con su más.
    static func amount(_ bar: Stairs.Bar) -> WrittenAmount {
        switch bar.kind {
        case .expense, .others: Money(minor: -bar.amount).signedWritten()
        default: Money(minor: abs(bar.amount)).written()
        }
    }

    /// El centro de la cifra de ancho `figure` de la barra centrada en `x`: encima de ella, pero sin salirse del dibujo de ancho
    /// `width`. En la primera y la última, la cifra se apoya en el borde.
    static func figureCenter(x: Double, width: Double, figure: Double) -> Double {
        let half = figure / 2
        if x - half < 0 { return half }
        if x + half > width { return width - half }
        return x
    }

    /// Barras que suben desde abajo: lo que entra, lo que queda y «Otros» en negativo. Lo que falta baja desde el cero.
    private static func rises(_ bar: Stairs.Bar) -> Bool {
        switch bar.kind {
        case .income: true
        case .left: bar.amount >= 0
        default: bar.amount < 0
        }
    }

    var body: some View {
        let large = dynamicTypeSize.isChartLarge
        let height = large ? 160.0 : 252.0
        let duration = 100 + Double(stairs.bars.count - 1) * Self.step + Self.grow + 200
        VStack(alignment: .leading, spacing: 6) {
            GeometryReader { proxy in
                let layout = StairsLayout(stairs: stairs, width: proxy.size.width, height: height, large: large)
                ChartClock(key: "escalera", today: today, duration: duration) { ms in
                    ZStack(alignment: .topLeading) {
                        Canvas { context, size in draw(&context, size, layout, ms) }
                        if !large {
                            ForEach(layout.pieces.indices, id: \.self) { i in
                                let piece = layout.pieces[i]
                                let short = piece.bar.kind == .left && piece.bar.amount < 0
                                AmountText(Self.amount(piece.bar)).textStyle(.micro)
                                    .foregroundStyle(short ? Palette.error : Palette.texto)
                                    .fixedSize()
                                    .onGeometryChange(for: Double.self) { $0.size.width } action: { figures[i] = $0 }
                                    .position(x: Self.figureCenter(x: piece.x, width: layout.width, figure: figures[i] ?? 0), y: piece.figure + 8)
                                    .opacity(ChartCurve.quick(ms, from: 400 + Double(i) * Self.step) * touch.ink(i))
                                Text(Self.name(piece.bar, narrow: layout.isNarrow)).textStyle(.micro).foregroundStyle(Palette.texto2)
                                    // Nunca más ancho que su franja: si no cabe, encoge y después se corta, en vez de pisar al de al lado.
                                    .lineLimit(1).minimumScaleFactor(StairsLayout.nameShrink).frame(width: layout.nameWidth)
                                    .position(x: piece.x, y: layout.base + 15)
                                    .opacity(touch.ink(i))
                            }
                        }
                    }
                }
                .chartTouch($touch) { layout.touched(x: $0.x) }
            }
            .frame(height: height)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(speech)
            let chosen = touch.chosen.flatMap { stairs.bars.indices.contains($0) ? stairs.bars[$0] : nil }
            ChartFooter(name: chosen.map { Self.name($0) }, amount: chosen.map(Self.amount),
                        hint: String(localized: "Toca una barra para ver su importe"), all: stairs.bars.map { (Self.name($0), Self.amount($0)) })
        }
    }

    /// El cuadro a los `ms` de empezar.
    private func draw(_ context: inout GraphicsContext, _ size: CGSize, _ layout: StairsLayout, _ ms: Double) {
        let width = layout.barWidth
        if let zero = layout.zero {
            context.fill(Path(CGRect(x: 0, y: zero, width: size.width, height: 1)), with: .color(Palette.bordeControl))
        }
        for (i, piece) in layout.pieces.enumerated() {
            let ink = touch.ink(i)
            let start = 100 + Double(i) * Self.step
            let height = piece.painted
            let grown = ChartCurve.part(ms, from: start, length: Self.grow) * height
            let top = Self.rises(piece.bar) ? piece.top + height - grown : piece.top
            let isLime = piece.bar.kind == .income || (piece.bar.kind == .left && piece.bar.amount >= 0)
            let color = piece.bar.kind == .left && piece.bar.amount < 0 ? Palette.error : isLime ? Palette.lima : Palette.acento
            if grown > 0 {
                let rect = CGRect(x: piece.x - width / 2, y: top, width: width, height: grown)
                let radius = min(8, grown / 2)
                context.fill(Path(roundedRect: rect, cornerRadius: radius), with: .color(color.opacity(ink)))
                if isLime {
                    context.stroke(Path(roundedRect: rect.insetBy(dx: 0.5, dy: 0.5), cornerRadius: radius), with: .color(Palette.sobreLima.opacity(ink)),
                                   lineWidth: 1)
                }
            }
            let link = ChartCurve.part(ms, from: start + 400, length: Motion.normalSeconds * 1000) * piece.link
            if link > 0 {
                context.fill(Path(CGRect(x: piece.x + width / 2 + 2, y: piece.end - 0.75, width: link, height: 1.5)),
                             with: .color(Palette.bordeControl.opacity(ink)))
            }
        }
    }
}
