import STMCore
import STMUI
import SwiftUI

/// Informes, vista «Por día» (GRAFICOS.md, «Mes en puntos»): este mes o el pasado, sin la categoría de «No cuenta» (al abrirlo,
/// Vivienda), con su total, el dibujo y los días de más gasto. Lo elegido en «No cuenta» se guarda en este dispositivo y por
/// hogar, como «Ocultar importes». Como «Por día» de la pantalla 18 de Android.
struct DailySpendingView: View {
    let movements: [Movement]
    let categories: [BudgetCategory]
    let monthStartDay: Int
    /// El id de la categoría que no cuenta, "" si cuenta todo y `unset` si aún no se ha elegido.
    @AppStorage private var stored: String
    @State private var isLastMonth = false
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    static let unset = "-"
    static let keyPrefix = "stm.reports.notCounted."
    static func key(_ household: UUID) -> String { keyPrefix + household.uuidString }

    init(movements: [Movement], categories: [BudgetCategory], monthStartDay: Int, household: UUID) {
        self.movements = movements
        self.categories = categories
        self.monthStartDay = monthStartDay
        _stored = AppStorage(wrappedValue: Self.unset, Self.key(household))
    }

    /// Lo que no cuenta: lo elegido si la categoría sigue existiendo; sin elegir, Vivienda.
    private var notCounted: UUID? {
        let id = stored == Self.unset ? MonthDots.notCountedAtFirst(categories) : UUID(uuidString: stored)
        return id.flatMap { id in categories.contains { $0.id == id } ? id : nil }
    }

    var body: some View {
        let today = CalendarDay()
        let current = MonthKey.containing(today, startDay: monthStartDay)
        let notCounted = notCounted
        let dots = MonthDots(movements: movements, categories: categories, month: isLastMonth ? current.adding(months: -1) : current,
                             today: today, notCounted: notCounted, monthStartDay: monthStartDay)
        let name = notCounted.flatMap { id in categories.first { $0.id == id }?.trimmedName }
        VStack(alignment: .leading, spacing: Spacing.s16) {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                row("Periodo") {
                    Picker("Periodo", selection: $isLastMonth) {
                        Text(ReportPeriod.thisMonth.title).tag(false)
                        Text(ReportPeriod.lastMonth.title).tag(true)
                    }
                    .labelsHidden()
                }
                Divider()
                row("No cuenta") {
                    Picker("No cuenta", selection: $stored) {
                        Text("Nada").tag("")
                        ForEach(categories.filter { $0.kind == .expense }) { Text($0.trimmedName).tag($0.id.uuidString) }
                        if stored == Self.unset { Text(name ?? String(localized: "Nada")).tag(Self.unset) }
                    }
                    .labelsHidden()
                }
            }
            .card()
            card(dots, name)
            if !dots.highs.isEmpty {
                VStack(alignment: .leading, spacing: Spacing.s12) {
                    Text("Los días de más gasto").textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
                    ForEach(dots.highs, id: \.date) { high in
                        BesideOrBelow {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(high.date.weekdayTitle).textStyle(.cuerpo).foregroundStyle(Palette.texto)
                                if let category = high.category { Text(category).textStyle(.detalle).foregroundStyle(Palette.texto2) }
                            }
                            AmountText(Money(minor: -high.amount)).textStyle(.cuerpoFuerte).foregroundStyle(Palette.texto)
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
                .card()
            }
        }
    }

    /// Un selector con su nombre al lado; con la letra de accesibilidad, el nombre encima, para que lo elegido no parta palabras.
    @ViewBuilder
    private func row(_ title: LocalizedStringKey, @ViewBuilder picker: () -> some View) -> some View {
        if dynamicTypeSize.isAccessibilitySize {
            VStack(alignment: .leading, spacing: Spacing.s4) {
                Text(title)
                picker()
            }
        } else {
            LabeledContent(title) { picker() }
        }
    }

    private func card(_ dots: MonthDots, _ name: String?) -> some View {
        let month = dots.month.name
        let detail = Self.empty(dots, name) ?? (name.map { String(localized: "\(month.capitalized), sin contar \($0). Más grande, más gasto.") }
            ?? String(localized: "\(month.capitalized). Más grande, más gasto."))
        return VStack(alignment: .leading, spacing: Spacing.s4) {
            VStack(alignment: .leading, spacing: Spacing.s4) {
                Text("Gasto por día").textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
                AmountText(Money(minor: -dots.total)).textStyle(.cifraGrande).foregroundStyle(Palette.texto)
                Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
            .accessibilityElement(children: .combine)
            MonthDotsChart(dots: dots, speech: Self.speech(dots, name), today: CalendarDay()).padding(.top, Spacing.s4)
        }
        .card()
    }

    /// Lo que se dice de un mes sin puntos: «no tiene gastos» solo si no hay ninguno. En pasado si el mes ya acabó. Nulo si hay
    /// puntos.
    static func empty(_ dots: MonthDots, _ name: String?) -> String? {
        let month = dots.month.name, past = dots.isPast
        switch dots.emptiness {
        case nil: return nil
        case .refunds:
            return past ? String(localized: "En \(month), lo devuelto compensó lo gastado.") : String(localized: "En \(month), lo devuelto compensa lo gastado.")
        case .notCounted:
            let name = name ?? ""
            return past ? String(localized: "Sin contar \(name), \(month) no tuvo gastos.")
                : String(localized: "Sin contar \(name), \(month) no tiene gastos todavía.")
        case .nothing:
            return past ? String(localized: "\(month.capitalized) no tuvo gastos.")
                : String(localized: "\(month.capitalized) no tiene gastos todavía. Aquí saldrán por día.")
        }
    }

    /// «Gasto por día de diciembre, sin contar Vivienda: 589,60 €. El día de más gasto es el sábado 12, con 117,10 €.»
    static func speech(_ dots: MonthDots, _ name: String?) -> String {
        let month = dots.month.name
        if let empty = empty(dots, name) { return String(localized: "Gasto por día de \(month). \(empty)") }
        let total = ChartSpeech.amount(dots.total)
        let text = name.map { String(localized: "Gasto por día de \(month), sin contar \($0): \(total).") }
            ?? String(localized: "Gasto por día de \(month): \(total).")
        guard let high = dots.highs.first else { return text }
        return text + " " + String(localized: "El día de más gasto es el \(high.date.weekdayTitle.lowercased()), con \(ChartSpeech.amount(high.amount)).")
    }
}

/// El mes en puntos (G19): un círculo por día, de lunes a domingo, y dentro un punto cuya área es lo gastado. Los días que faltan
/// van más claros y hoy lleva un aro. Un solo elemento para VoiceOver; tocar un día enseña su gasto debajo (G21). Con la letra
/// grande, el número va encima del círculo.
struct MonthDotsChart: View {
    let dots: MonthDots
    let speech: String
    let today: CalendarDay
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var touch = ChartTouch()

    /// 1,9 s. Los días salen en diagonal, 55 ms por paso; cada punto crece con el muelle «soltar»; el aro de hoy, al final.
    static let duration = 1900.0
    static let step = 55.0
    static let initials = ["L", "M", "X", "J", "V", "S", "D"]

    private static func start(_ piece: MonthDotsLayout.Piece) -> Double { Double(piece.column + piece.row) * step }

    var body: some View {
        let large = dynamicTypeSize.isChartLarge
        let height = large ? 342.0 : 300.0
        VStack(alignment: .leading, spacing: 6) {
            GeometryReader { proxy in
                let layout = MonthDotsLayout(dots: dots, width: proxy.size.width, height: height, large: large)
                ChartClock(key: "mesEnPuntos", today: today, duration: Self.duration) { ms in
                    ZStack(alignment: .topLeading) {
                        Canvas { context, _ in draw(&context, layout, ms) }
                        ForEach(Self.initials.indices, id: \.self) { i in
                            Text(Self.initials[i]).textStyle(.micro).foregroundStyle(Palette.texto2)
                                .frame(width: layout.columnWidth)
                                .offset(x: layout.columnWidth * Double(i))
                        }
                        ForEach(layout.pieces.indices, id: \.self) { i in
                            let piece = layout.pieces[i]
                            let y = large ? piece.y - layout.background - 23 : piece.y - 8 - (piece.isSmall ? 5 : 0)
                            Text(verbatim: "\(piece.day.date.day)").numberStyle(.micro)
                                .foregroundStyle(piece.numberInside && !large ? Palette.sobreAcento
                                                 : piece.day.isFuture ? Palette.texto2 : Palette.texto)
                                .lineLimit(1)
                                .frame(width: layout.columnWidth)
                                .offset(x: piece.x - layout.columnWidth / 2, y: y)
                                .opacity(ChartCurve.quick(ms, from: 450 + Self.start(piece) * 1.3) * touch.ink(i))
                        }
                    }
                }
                .dynamicTypeSize(...DynamicTypeSize.chartLabels)
                .chartTouch($touch) { layout.touched(x: $0.x, y: $0.y) }
            }
            .frame(height: height)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(speech)
            let chosen = touch.chosen.flatMap { dots.days.indices.contains($0) ? dots.days[$0] : nil }
            ChartFooter(name: chosen?.date.weekdayTitle,
                        amount: chosen.flatMap { $0.isFuture ? nil : Money(minor: -$0.amount).written() },
                        hint: String(localized: "Toca un día para ver su gasto"),
                        all: dots.days.map { ($0.date.weekdayTitle, $0.isFuture ? nil : Money(minor: -$0.amount).written()) })
        }
    }

    /// El cuadro a los `ms` de empezar.
    private func draw(_ context: inout GraphicsContext, _ layout: MonthDotsLayout, _ ms: Double) {
        func circle(_ x: Double, _ y: Double, _ r: Double) -> Path { Path(ellipseIn: CGRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r)) }
        for (i, piece) in layout.pieces.enumerated() {
            let ink = touch.ink(i), start = Self.start(piece)
            let background = layout.background * ChartCurve.part(ms, from: 50 + start * 0.7, length: 400)
            if background > 0 {
                context.fill(circle(piece.x, piece.y, background),
                             with: .color((piece.day.isFuture ? Palette.relleno : Palette.rellenoFuerte).opacity(ink)))
            }
            if piece.radius > 0 {
                let grown = ms >= Self.duration ? 1 : ChartCurve.spring(ms - (350 + start * 1.3))
                context.fill(circle(piece.x, piece.dotY, max(0, piece.radius * grown)), with: .color(Palette.acento.opacity(ink)))
            }
            if piece.day.isToday {
                let ring = (layout.background + 0.5) * ChartCurve.part(ms, from: 1100, length: 400)
                if ring > 0 { context.stroke(circle(piece.x, piece.y, ring), with: .color(Palette.texto), lineWidth: 2) }
            }
        }
    }
}
