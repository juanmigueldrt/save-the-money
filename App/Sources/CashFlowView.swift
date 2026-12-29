import SwiftUI
import STMCore
import STMUI

// MARK: Flujo de caja

/// Flujo de caja (GRAFICOS.md, «Río»): el río de lo que entra a lo que sale y, debajo, los mismos datos en filas: lo que entra,
/// lo que sale por categoría y lo que te queda, con movimientos reales.
struct CashFlowView: View {
    @Environment(BudgetModel.self) private var budgets
    @Environment(FinanceModel.self) private var finance
    @State private var adding = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s16) {
                PeriodSwitcher()
                content
            }
            .pageLayout()
        }
        .background(Palette.bgGrouped)
        .navigationTitle("Flujo de caja")
        .refreshable { await budgets.load() }
        .sheet(isPresented: $adding) { MovementFormView(movement: nil, accountId: nil) }
    }

    @ViewBuilder
    private var content: some View {
        let river = River(report: budgets.report(categories: finance.categories))
        if !budgets.isLoaded && budgets.error == nil || budgets.isLoading && river.isEmpty {
            CardSkeleton(context: Self.card, title: String(localized: "Flujo de caja"), shape: .bars).frame(minHeight: 420)
        } else if budgets.error != nil && river.isEmpty {
            CardMessage(context: Self.card, kind: .budget, text: String(localized: "No llega tu flujo de caja"),
                        detail: String(localized: "Revisa la conexión."), action: String(localized: "Reintentar"), isError: true,
                        title: String(localized: "Flujo de caja")) { Task { await budgets.load() } }
        } else if river.isEmpty {
            CardMessage(context: Self.card, kind: .budget, text: String(localized: "Nada en \(periodName)"),
                        detail: String(localized: "Apunta un ingreso o un gasto y verás por dónde va el dinero."),
                        action: String(localized: "Añadir movimiento"), title: String(localized: "Flujo de caja")) { adding = true }
        } else {
            RiverCard(river: river, period: periodName, today: CalendarDay())
            if river.short > 0 { left(river) }
            if !river.inflows.isEmpty {
                rows(String(localized: "Entra"), river.inflows.indices.map { i in
                    let inflow = river.inflows[i]
                    return Row(name: inflow.name, detail: inflow.refund ? String(localized: "Dinero devuelto") : nil, amount: Money(minor: inflow.amount))
                })
            }
            if !river.outflows.isEmpty {
                rows(String(localized: "Sale"), river.outflows.map { outflow in
                    let share = String(localized: "\(river.percent(outflow.amount))\u{00A0}% del gasto")
                    return Row(name: outflow.name, detail: outflow.returned ? String(localized: "Ingreso devuelto · \(share)") : share,
                               amount: Money(minor: -outflow.amount))
                })
            }
            if river.short == 0 { left(river) }
            Text("No cuentan transferencias ni excluidos.").textStyle(.detalle).foregroundStyle(Palette.texto2)
                .padding(.horizontal, Spacing.s4)
            ErrorText(message: budgets.error)
        }
    }

    private static let card = CardContext(size: .large, tone: .normal, isFree: false)

    /// «diciembre» si el periodo es un mes natural; si no, «este periodo».
    private var periodName: String {
        let period = budgets.period
        let natural = period.start.day == 1 && period.end == BudgetPeriod(month: MonthKey(period.start)).end
        return natural ? MonthKey(period.start).name : String(localized: "este periodo")
    }

    /// Una fila de «Entra» o «Sale».
    private struct Row {
        var name: String
        var detail: String?
        var amount: Money
    }

    private func rows(_ title: String, _ items: [Row]) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s12) {
            Text(title).textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
            ForEach(items.indices, id: \.self) { i in
                BesideOrBelow {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(items[i].name).textStyle(.cuerpo).foregroundStyle(Palette.texto)
                        if let detail = items[i].detail { Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2) }
                    }
                    SignedAmount(amount: items[i].amount, tone: .normal)
                }
                .accessibilityElement(children: .combine)
            }
        }
        .card()
    }

    /// Lo que entra menos lo que sale; si sale más, lo que falta, en rojo.
    private func left(_ river: River) -> some View {
        let short = river.short > 0
        return VStack(alignment: .leading, spacing: Spacing.s4) {
            BesideOrBelow {
                Text(short ? String(localized: "Te faltan") : String(localized: "Te queda")).textStyle(.cuerpoFuerte)
                    .foregroundStyle(Palette.texto)
                AmountText(Money(minor: short ? river.short : river.left)).textStyle(.cifra)
                    .foregroundStyle(short ? Palette.error : Palette.texto)
            }
            Text(short ? String(localized: "Ha salido más de lo que ha entrado, hasta hoy")
                 : String(localized: "Lo que entra menos lo que sale, hasta hoy"))
                .textStyle(.detalle).foregroundStyle(Palette.texto2)
        }
        .accessibilityElement(children: .combine)
        .card()
    }
}

/// La tarjeta de contraste con lo que ha entrado y el río.
private struct RiverCard: View {
    let river: River
    let period: String
    let today: CalendarDay

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Ha entrado").textStyle(.detalle).foregroundStyle(Palette.sobreContraste2)
                AmountText(Money(minor: river.entered)).textStyle(.cifraGrande).foregroundStyle(Palette.sobreContraste)
                Text(river.short > 0 ? String(localized: "Faltan \(Money(minor: river.short).formatted()): es el hueco de la izquierda")
                     : String(localized: "Cuanto más ancho el río, más dinero"))
                    .textStyle(.detalle).foregroundStyle(Palette.sobreContraste2)
            }
            .accessibilityElement(children: .combine)
            RiverChart(river: river, speech: speech, today: today)
        }
        .padding(Spacing.s16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Palette.contraste, in: RoundedRectangle(cornerRadius: Radius.tarjeta, style: .continuous))
    }

    /// «Flujo de caja de diciembre. Han entrado 2.150,00 €, han salido 1.284,60 € y te quedan 865,40 €. El mayor gasto es
    /// Vivienda.»
    private var speech: String {
        let entered = ChartSpeech.amount(river.entered), spent = ChartSpeech.amount(river.spent)
        var text = if river.left > 0 {
            String(localized: "Flujo de caja de \(period). Han entrado \(entered), han salido \(spent) y te quedan \(ChartSpeech.amount(river.left)).")
        } else if river.short > 0 {
            String(localized: "Flujo de caja de \(period). Han entrado \(entered), han salido \(spent) y te faltan \(ChartSpeech.amount(river.short)).")
        } else {
            String(localized: "Flujo de caja de \(period). Han entrado \(entered) y han salido \(spent).")
        }
        if let largest = river.largest { text += " " + String(localized: "El mayor gasto es \(largest.name).") }
        return text
    }
}

/// El río (G18): a la izquierda, lo que ha entrado; cada cauce es una categoría, tan ancho como su importe, y «Te queda» va al
/// final, en lima. Si falta dinero, la barra de la izquierda deja hueca la parte que falta. Es un solo elemento para VoiceOver;
/// tocar un cauce enseña su nombre e importe debajo (G21).
struct RiverChart: View {
    let river: River
    let speech: String
    let today: CalendarDay
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var touch = ChartTouch()

    /// El agua corre 5 segundos y en el último se para poco a poco.
    static let duration = 5000.0
    static let height = 356.0
    static let labels = 112.0

    var body: some View {
        let large = dynamicTypeSize.isChartLarge
        VStack(alignment: .leading, spacing: 6) {
            GeometryReader { proxy in
                let layout = RiverLayout(river: river, width: proxy.size.width, height: Self.height, labels: large ? -8 : Self.labels)
                let drops = Self.drops(layout)
                ChartClock(key: "rio", today: today, duration: Self.duration) { ms in
                    ZStack(alignment: .topLeading) {
                        Canvas { context, _ in draw(&context, layout, drops, ms) }
                        if !large {
                            ForEach(layout.traces.indices, id: \.self) { i in
                                label(layout.traces[i])
                                    .frame(width: max(0, proxy.size.width - layout.xEnd - 14), alignment: .leading)
                                    .offset(x: layout.xEnd + 14, y: layout.traces[i].y1 - 18)
                                    .opacity(ChartCurve.quick(ms, from: 750 + Double(i) * 70) * touch.ink(i))
                            }
                        }
                    }
                }
                .chartTouch($touch) { layout.touched(x: $0.x, y: $0.y) }
            }
            .frame(height: Self.height)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(speech)
            let chosen = touch.chosen.flatMap { river.streams.indices.contains($0) ? river.streams[$0] : nil }
            ChartFooter(name: chosen.map(Self.name), amount: chosen.map(Self.amount), hint: String(localized: "Toca un cauce para ver su importe"),
                        color: Palette.sobreContraste, color2: Palette.sobreContraste2, all: river.streams.map { (Self.name($0), Self.amount($0)) })
        }
    }

    /// El nombre que se enseña de un cauce.
    static func name(_ stream: River.Stream) -> String { stream.name }

    /// Los gastos salen con su menos; lo que queda, sin signo.
    static func amount(_ stream: River.Stream) -> WrittenAmount {
        Money(minor: stream.kind == .left ? stream.amount : -stream.amount).written()
    }

    private func label(_ trace: RiverLayout.Trace) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(trace.stream.name).textStyle(.detalle).lineLimit(1)
            AmountText(Self.amount(trace.stream)).textStyle(.detalleFuerte)
        }
        .foregroundStyle(Palette.sobreContraste)
    }

    /// Un punto que baja por un cauce: dónde empieza (de 0 a 1) y cuánto se aparta del centro.
    private struct Drop {
        var stream: Int
        var start: Double
        var side: Double
    }

    private static func drops(_ layout: RiverLayout) -> [Drop] {
        layout.traces.enumerated().flatMap { i, trace in
            let apart = 0.5 * max(0, trace.thickness - 2 * trace.dropRadius - 4)
            return (0..<trace.drops).map { j in
                Drop(stream: i, start: (Double(j) + 0.5 * (sin(Double(j) * 12.9 + Double(i)) + 1)) / Double(trace.drops),
                     side: sin(Double(j) * 78.2 + Double(i) * 3) * apart)
            }
        }
    }

    /// Lo que ha corrido el agua a los `ms`: a su paso y, en el último segundo, frenando hasta pararse.
    private static func flow(_ ms: Double) -> Double {
        let s = min(duration, max(0, ms)) / 1000, end = duration / 1000
        return (s < end - 1 ? s : end - 0.5 - (end - s) * (end - s) / 2) * 0.085
    }

    /// El cuadro a los `ms` de empezar. Al final, el agua queda quieta con los puntos repartidos.
    private func draw(_ context: inout GraphicsContext, _ layout: RiverLayout, _ drops: [Drop], _ ms: Double) {
        let xa = layout.xa, span = layout.xb - layout.xa, cx = xa + span / 2
        func color(_ i: Int) -> Color { layout.traces[i].stream.kind == .left ? Palette.lima : Palette.acento }

        // La barra de lo que ha entrado se abre desde el centro.
        let open = ChartCurve.part(ms, from: 0, length: 400) * layout.mouthHeight
        let middle = layout.mouth + layout.mouthHeight / 2
        var bar = context
        bar.clip(to: Path(CGRect(x: 0, y: middle - open / 2, width: 8, height: open)))
        let filled = max(0, layout.filled - (layout.isShort ? 2 : 0))
        bar.fill(Path(roundedRect: CGRect(x: 0, y: layout.mouth, width: 6, height: filled), cornerRadius: 3), with: .color(Palette.sobreContraste))
        if layout.isShort {
            let gap = layout.mouthHeight - layout.filled
            bar.stroke(Path(roundedRect: CGRect(x: 0.5, y: layout.mouth + layout.filled + 0.5, width: 5, height: max(0, gap - 1)), cornerRadius: 3),
                       with: .color(Palette.sobreContraste), lineWidth: 1)
        }

        for (i, trace) in layout.traces.enumerated() {
            let ink = touch.ink(i)
            let grow = ChartCurve.part(ms, from: 150 + Double(i) * 70, length: 900)
            let m = trace.painted / 2
            var path = Path()
            path.move(to: CGPoint(x: xa, y: trace.y0 - m))
            path.addCurve(to: CGPoint(x: xa + span, y: trace.y1 - m), control1: CGPoint(x: cx, y: trace.y0 - m), control2: CGPoint(x: cx, y: trace.y1 - m))
            path.addLine(to: CGPoint(x: xa + span, y: trace.y1 + m))
            path.addCurve(to: CGPoint(x: xa, y: trace.y0 + m), control1: CGPoint(x: cx, y: trace.y1 + m), control2: CGPoint(x: cx, y: trace.y0 + m))
            path.closeSubpath()
            var stream = context
            stream.clip(to: Path(CGRect(x: xa, y: 0, width: span * grow, height: layout.height)))
            stream.fill(path, with: .color(color(i).opacity(0.28 * ink)))
            let cap = ChartCurve.part(ms, from: 850 + Double(i) * 70, length: 300) * trace.cap
            if cap > 0 {
                context.fill(Path(roundedRect: CGRect(x: layout.xEnd, y: trace.y1 - cap / 2, width: 6, height: cap), cornerRadius: min(3, cap / 2)),
                             with: .color(color(i).opacity(ink)))
            }
        }

        let moved = Self.flow(ms)
        for drop in drops {
            let trace = layout.traces[drop.stream]
            let grow = ChartCurve.part(ms, from: 150 + Double(drop.stream) * 70, length: 900)
            let p = (drop.start + moved).truncatingRemainder(dividingBy: 1), q = 1 - p
            let x = 1.5 * q * q * p + 1.5 * q * p * p + p * p * p
            guard x < grow - 0.02 || grow >= 1 else { continue }
            let r = trace.dropRadius * min(1, max(0, p * 14)) * min(1, max(0, q * 14))
            guard r > 0 else { continue }
            let y = trace.y0 + (trace.y1 - trace.y0) * (3 * q * p * p + p * p * p) + drop.side
            context.fill(Path(ellipseIn: CGRect(x: xa + span * x - r, y: y - r, width: 2 * r, height: 2 * r)),
                         with: .color(color(drop.stream).opacity(touch.ink(drop.stream))))
        }
    }
}
