import STMCore
import STMUI
import SwiftUI
import XCTest
@testable import SaveTheMoney

/// Lo que dicen y cómo se reparten los gráficos nuevos en la app (ORC-531, GRAFICOS.md). El cálculo y la geometría los prueban
/// los vectores compartidos y `GraficosDibujoTests` de STMCore.
@MainActor
final class GraficosAppTests: XCTestCase {
    private let today = CalendarDay(year: 2026, month: 12, day: 29)!

    override func tearDown() {
        Money.display = .standard
        super.tearDown()
    }

    /// Los importes llevan un espacio duro antes de «€».
    private func plain(_ text: String) -> String { text.replacingOccurrences(of: "\u{00A0}", with: " ") }

    private func entry(_ name: String, _ minor: Int, in days: Int, overdue: Bool = false) -> PaymentOrbit.Entry {
        PaymentOrbit.Entry(name: name, amount: -minor, day: today.adding(days: days), source: .fixed, isOverdue: overdue)
    }

    // MARK: Escalera

    func testConBarrasEstrechasLaEscaleraAcortaLoQueEntraYLoQueQueda() {
        let queda = Stairs(income: 100_000, outflows: [], spent: 40_000), faltan = Stairs(income: 100_000, outflows: [], spent: 140_000)
        XCTAssertEqual(queda.bars.map { StairsChart.name($0, narrow: true) }, ["Entra", "Otros", "Queda"])
        XCTAssertEqual(faltan.bars.map { StairsChart.name($0, narrow: true) }.last, "Faltan")
        // Al tocar, al pasar el puntero y en VoiceOver, el nombre entero.
        XCTAssertEqual(queda.bars.map { StairsChart.name($0) }, ["Ingresos", "Otros", "Te queda"])
        XCTAssertEqual(faltan.bars.map { StairsChart.name($0) }.last, "Te faltan")
    }

    // MARK: Lector

    func testLaOrbitaDiceCuantosCuantoYElPrimero() {
        let orbit = PaymentOrbit(entries: [entry("Luz", 6_420, in: 2), entry("Alquiler", 75_000, in: 4), entry("Seguro", 18_000, in: -3, overdue: true)],
                                 today: today)
        XCTAssertEqual(plain(UpcomingPayments.speech(orbit)), "Próximos 14 días: 2 pagos, 814,20 €. El primero es Luz, 64,20 €, dentro de 2 días.",
                       "lo vencido no suma ni cuenta")
        let one = PaymentOrbit(entries: [entry("Luz", 6_420, in: 1)], today: today)
        XCTAssertEqual(plain(UpcomingPayments.speech(one)), "Próximos 14 días: 1 pago, 64,20 €. El primero es Luz, 64,20 €, mañana.")
    }

    func testSinPagosLaOrbitaDiceElSiguiente() {
        let orbit = PaymentOrbit(entries: [], today: today, later: [entry("Luz", 6_420, in: 25)])
        XCTAssertEqual(UpcomingPayments.speech(orbit), "Próximos 14 días: sin pagos. El siguiente es Luz, el 23 de enero de 2027.",
                       "con el año, que no es el de hoy")
        XCTAssertEqual(UpcomingPayments.speech(PaymentOrbit(entries: [], today: today)), "Próximos 14 días: sin pagos.")
    }

    func testConLosImportesOcultosElLectorDiceImporteOculto() {
        Money.display = MoneyDisplayOptions(hidesAmounts: true)
        let orbit = PaymentOrbit(entries: [entry("Luz", 6_420, in: 0)], today: today)
        XCTAssertEqual(UpcomingPayments.speech(orbit),
                       "Próximos 14 días: 1 pago, importe oculto. El primero es Luz, importe oculto, hoy.")
    }

    func testUnMesSinGastosLoDiceSegunPorQue() {
        let month = MonthKey(year: 2026, month: 12)
        let now = MonthDots(movements: [], categories: [], month: month, today: today)
        XCTAssertEqual(DailySpendingView.speech(now, nil), "Gasto por día de diciembre. Diciembre no tiene gastos todavía. Aquí saldrán por día.")
        let past = MonthDots(movements: [], categories: [], month: month.adding(months: -1), today: today)
        XCTAssertEqual(DailySpendingView.empty(past, nil), "Noviembre no tuvo gastos.", "en pasado si el mes ya acabó")
    }

    func testLaFechaDeUnaMetaLlevaElAnoSiNoEsEste() {
        XCTAssertEqual(GoalCoinsCard.date(CalendarDay(year: 2026, month: 12, day: 21)!, today: today), "21 de diciembre")
        XCTAssertEqual(GoalCoinsCard.date(CalendarDay(year: 2027, month: 6, day: 30)!, today: today), "30 de junio de 2027")
    }

    // MARK: Dibujo

    /// Seis pagos en los primeros días, todos cerca de «Hoy»: ningún rótulo pisa otro, ni un pago, ni «Hoy», ni los días de un aro.
    func testLosRotulosDeLaOrbitaNoSePisan() {
        let names = ["Alquiler", "Matrícula", "Fondo indexado mundial", "Luz", "Tarjeta de crédito", "Gimnasio"]
        let orbit = PaymentOrbit(entries: names.enumerated().map { entry($1, [75_000, 25_000, 15_000, 6_420, 23_720, 2_499][$0], in: $0 % 4) },
                                 today: today)
        let layout = PaymentOrbitLayout(orbit: orbit, width: 320, height: 320, large: false)
        let labels = PaymentOrbitChart.labels(layout)
        XCTAssertFalse(labels.isEmpty)
        func box(_ x: Double, _ y: Double, _ r: Double) -> CGRect { CGRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r) }
        var rects: [CGRect] = []
        for (i, above) in labels {
            let piece = layout.pieces[i]
            let width = min(PaymentOrbitChart.labelWidth, Double(max(piece.payment.name.count, 9)) * 6 + 10)
            let y = above ? piece.y - piece.radius - 2 - PaymentOrbitLayout.label : piece.y + piece.radius + 2
            let rect = CGRect(x: piece.x - width / 2, y: y, width: width, height: PaymentOrbitLayout.label)
            XCTAssertFalse(rect.intersects(box(layout.cx, layout.cy, layout.center)), "\(piece.payment.name) pisa «Hoy»")
            for (j, other) in layout.pieces.enumerated() where j != i {
                XCTAssertFalse(rect.intersects(box(other.x, other.y, other.radius)), "\(piece.payment.name) pisa \(other.payment.name)")
            }
            XCTAssertFalse(rects.contains { $0.intersects(rect) }, "\(piece.payment.name) pisa otro rótulo")
            rects.append(rect)
        }
    }

    /// Ninguna cifra de la escalera se sale del dibujo ni pisa una barra ni otra cifra (iPhone SE a Mac).
    func testLasCifrasDeLaEscaleraNoSeSalenDelDibujo() {
        let gastos = [("Vivienda", 83_450), ("Restaurantes", 53_409), ("Impuestos", 22_668), ("Seguros", 18_000), ("Salud", 9_438)]
        let outflows = gastos.map { River.Outflow(categoryId: nil, name: $0.0, amount: $0.1) }
        let stairs = Stairs(income: 210_000, outflows: outflows, spent: gastos.map(\.1).reduce(0, +))
        let figure = 80.0
        for width in [311.0, 343.0, 600.0] {
            let layout = StairsLayout(stairs: stairs, width: width, height: 252, large: false,
                                      figureWidths: Array(repeating: figure, count: stairs.bars.count))
            for piece in layout.pieces {
                let left = piece.figureX - figure / 2
                XCTAssertGreaterThanOrEqual(left, -1e-6, "\(piece.bar.name) se sale por la izquierda en \(width)")
                XCTAssertLessThanOrEqual(left + figure, width + 1e-6, "\(piece.bar.name) se sale por la derecha en \(width)")
                XCTAssertGreaterThanOrEqual(piece.figure, -1e-6, "\(piece.bar.name) se sale por arriba en \(width)")
            }
        }
    }

    /// Los gastos de la escalera salen con su menos; lo que entra y lo que queda, sin signo.
    func testLosImportesDeLaEscaleraLlevanSuSigno() {
        let stairs = Stairs(income: 210_000, outflows: [River.Outflow(categoryId: nil, name: "Vivienda", amount: 83_450)], spent: 83_450)
        let texts = stairs.bars.map { plain(StairsChart.amount($0).text) }
        XCTAssertEqual(texts, ["2.100,00 €", "−834,50 €", "1.265,50 €"])
    }

    // MARK: Puedes gastar hoy

    /// Noviembre con 2.000 € previstos y 400 € gastados (o `spent`), a día 10, con el reparto `template`.
    private func insights(_ template: BudgetTemplate, day: Int = 10, spent: Int = 40_000) -> PeriodInsights {
        let home = UUID()
        let food = BudgetCategory(householdId: home, name: "Comida", kind: .expense, budgetGroup: .needs)
        let period = BudgetPeriod(start: CalendarDay(year: 2026, month: 11, day: 1)!, end: CalendarDay(year: 2026, month: 11, day: 30)!)
        let budget = Budget(householdId: home, period: period, expectedIncome: Money(minor: 200_000), template: template)
        let spend = Movement(householdId: home, accountId: UUID(), categoryId: food.id, bookedOn: CalendarDay(year: 2026, month: 11, day: 3)!,
                             amount: Money(minor: -spent), description: "GASTO")
        let report = BudgetReport(budget: budget, period: period, categories: [food], movements: [spend])
        return PeriodInsights(report: report, budget: budget, today: CalendarDay(year: 2026, month: 11, day: day)!)
    }

    func testPuedesGastarHoyDiceSinTocarElAhorroSoloSiLoDeja() {
        XCTAssertEqual(plain(SpendTodayCard.detail(insights(.fiftyThirtyTwenty))),
                       "Para gastar te quedan 1.200,00 €, sin tocar el ahorro. Faltan 21 días para cobrar.")
        XCTAssertEqual(plain(SpendTodayCard.detail(insights(BudgetTemplate(needs: 60, wants: 40, savings: 0)))),
                       "Te quedan 1.600,00 €. Faltan 21 días para cobrar.", "sin ahorro en el reparto, la frase de siempre")
        XCTAssertTrue(plain(SpendTodayCard.detail(insights(.fiftyThirtyTwenty, day: 30))).hasSuffix("sin tocar el ahorro. Falta 1 día para cobrar."))
        Money.display = MoneyDisplayOptions(hidesAmounts: true)
        XCTAssertEqual(plain(SpendTodayCard.detail(insights(.fiftyThirtyTwenty))),
                       "Para gastar te quedan •••• €, sin tocar el ahorro. Faltan 21 días para cobrar.", "con el importe oculto, entera")
    }

    /// Las tres frases, como en Android: con punto, y «Falta 1 día» en singular cuando solo queda uno.
    func testPuedesGastarHoyDiceFalta1Dia() {
        let flexible = BudgetTemplate(needs: 60, wants: 40, savings: 0)
        XCTAssertEqual(plain(SpendTodayCard.detail(insights(flexible, day: 30))), "Te quedan 1.600,00 €. Falta 1 día para cobrar.")
        XCTAssertEqual(plain(SpendTodayCard.detail(insights(.fiftyThirtyTwenty, day: 30))),
                       "Para gastar te quedan 1.200,00 €, sin tocar el ahorro. Falta 1 día para cobrar.")
        XCTAssertEqual(plain(SpendTodayCard.detail(insights(.fiftyThirtyTwenty, day: 30, spent: 250_000))),
                       "Te has pasado 900,00 €. Falta 1 día para cobrar.")
        XCTAssertEqual(plain(SpendTodayCard.detail(insights(.fiftyThirtyTwenty, spent: 250_000))),
                       "Te has pasado 900,00 €. Faltan 21 días para cobrar.")
    }

    /// Pasado de lo del reparto, pero aún con «Te queda» en la Escalera: lo que falta sale del ahorro (decisión del dueño, 29-dic).
    func testPuedesGastarHoyDiceYaEstasUsandoElAhorro() {
        let savingMost = BudgetTemplate(needs: 10, wants: 0, savings: 90)
        XCTAssertEqual(plain(SpendTodayCard.detail(insights(savingMost, day: 5, spent: 30_014))),
                       "Te has pasado 100,14 € y ya estás usando el ahorro. Faltan 26 días para cobrar.")
        XCTAssertEqual(plain(SpendTodayCard.detail(insights(savingMost, day: 30, spent: 30_014))),
                       "Te has pasado 100,14 € y ya estás usando el ahorro. Falta 1 día para cobrar.")
        Money.display = MoneyDisplayOptions(hidesAmounts: true)
        XCTAssertEqual(plain(SpendTodayCard.detail(insights(savingMost, day: 30, spent: 30_014))),
                       "Te has pasado •••• € y ya estás usando el ahorro. Falta 1 día para cobrar.", "con el importe oculto, entera")
    }

    #if canImport(UIKit)
    /// Al 200 % se lee entera: baja de línea y no se sale de una tarjeta de un iPhone de 375 puntos.
    /// La frase de debajo de un gráfico, al elegir una barra (ORC-531): con la letra más grande, en el ancho de un iPhone SE, el
    /// nombre no se aprieta al lado del importe partiendo sus palabras; el importe baja a la línea siguiente.
    func testLaFraseDeDebajoNoPartePalabrasConLetraGrande() {
        let width: CGFloat = 311
        func size<V: View>(_ view: V, _ proposal: CGFloat) -> CGSize {
            UIHostingController(rootView: view.textStyle(.detalle).environment(\.dynamicTypeSize, .accessibility5))
                .sizeThatFits(in: CGSize(width: proposal, height: .greatestFiniteMagnitude))
        }
        let amount = Money(minor: -1_234_567).signedWritten()
        let line = size(Text(verbatim: "Restaurantes").fontWeight(.semibold), 10_000)
        let amountLine = size(AmountText(amount), 10_000)
        XCTAssertLessThan(line.width, width, "el nombre cabe solo en una línea")
        XCTAssertLessThan(amountLine.width, width, "el importe cabe solo en una línea")
        let footer = size(ChartFooter(name: "Restaurantes", amount: amount, hint: ""), width)
        XCTAssertLessThanOrEqual(footer.width, width)
        // Entero: una línea de nombre y otra de importe. Apretado, «Restaurantes» se partiría en varias.
        XCTAssertLessThanOrEqual(footer.height, line.height + amountLine.height + 6, "el nombre se parte al lado del importe")
        // Si los dos caben en una línea, van juntos.
        let short = size(ChartFooter(name: "Luz", amount: Money(minor: -500).signedWritten(), hint: ""), width)
        XCTAssertLessThanOrEqual(short.height, max(line.height, amountLine.height) + 2, "«Luz · −5,00 €» cabe en una línea")
    }

    /// La frase de debajo tiene siempre el alto de lo más alto que puede enseñar: al tocar, lo de debajo no salta (como Android).
    func testLaFraseDeDebajoNoCambiaDeAltoAlTocar() {
        let width: CGFloat = 311
        func height<V: View>(_ view: V) -> CGFloat {
            UIHostingController(rootView: view.environment(\.dynamicTypeSize, .accessibility3))
                .sizeThatFits(in: CGSize(width: width, height: .greatestFiniteMagnitude)).height
        }
        let all: [(name: String, amount: WrittenAmount?)] = [("Luz", Money(minor: -500).signedWritten()),
                                                             ("Restaurantes y cafeterías", Money(minor: -1_234_567).signedWritten())]
        let hint = "Toca una barra para ver su importe"
        let none = height(ChartFooter(name: nil, amount: nil, hint: hint, all: all))
        let short = height(ChartFooter(name: all[0].name, amount: all[0].amount, hint: hint, all: all))
        let long = height(ChartFooter(name: all[1].name, amount: all[1].amount, hint: hint, all: all))
        XCTAssertGreaterThan(long, height(ChartFooter(name: all[0].name, amount: all[0].amount, hint: hint)), "el largo baja de línea")
        XCTAssertEqual(none, long, accuracy: 0.5, "la pista ya tiene el alto del más largo")
        XCTAssertEqual(short, long, accuracy: 0.5, "uno corto, también")
    }

    /// La cifra más larga de la escalera cabe entera en el dibujo con la letra más grande a la que aún se pinta.
    func testLaCifraLargaDeLaEscaleraCabeEnteraEnElDibujo() {
        let amount = Money(minor: -1_234_567).signedWritten()
        let measured = UIHostingController(rootView: AmountText(amount).textStyle(.micro).environment(\.dynamicTypeSize, .xxxLarge))
            .sizeThatFits(in: CGSize(width: 10_000, height: 10_000))
        let needed = Double(measured.width)
        XCTAssertGreaterThan(needed, 80, "con la letra más grande, «−12.345,67 €» no cabe en una caja de 80")
        let stairs = Stairs(income: 1_234_567, outflows: [River.Outflow(categoryId: nil, name: "Vivienda", amount: 500_000)], spent: 500_000)
        let width = 311.0
        let layout = StairsLayout(stairs: stairs, width: width, height: 252, large: false,
                                  figureWidths: Array(repeating: needed, count: stairs.bars.count),
                                  figureHeight: Double(measured.height))
        for piece in layout.pieces {
            XCTAssertGreaterThanOrEqual(piece.figureX - needed / 2, -1e-6, "se sale por la izquierda en \(piece.bar.name)")
            XCTAssertLessThanOrEqual(piece.figureX + needed / 2, width + 1e-6, "se sale por la derecha en \(piece.bar.name)")
            XCTAssertGreaterThanOrEqual(piece.figure, -1e-6, "se sale por arriba en \(piece.bar.name)")
        }
    }

    func testPuedesGastarHoyConLetraGrandeSeLeeEntera() throws {
        for hides in [false, true] {
            Money.display = MoneyDisplayOptions(hidesAmounts: hides)
            let text = Text(SpendTodayCard.detail(insights(.fiftyThirtyTwenty))).font(Typography.subheadline)
                .environment(\.dynamicTypeSize, .accessibility5)
            let host = UIHostingController(rootView: text)
            let fitted = host.sizeThatFits(in: CGSize(width: 311, height: CGFloat.greatestFiniteMagnitude))
            let line = UIHostingController(rootView: Text(verbatim: "Para").font(Typography.subheadline)
                .environment(\.dynamicTypeSize, .accessibility5)).sizeThatFits(in: CGSize(width: 10_000, height: 10_000)).height
            XCTAssertLessThanOrEqual(fitted.width, 311)
            XCTAssertGreaterThanOrEqual(fitted.height, 4 * line, "varias líneas, sin cortar")
            if let dir = ProcessInfo.processInfo.environment["STM_CAPTURAS"] {
                let renderer = ImageRenderer(content: text.frame(width: 311).padding().background(Color.white))
                renderer.scale = 2
                try renderer.uiImage?.pngData()?.write(to: URL(fileURLWithPath: "\(dir)/gastar-hoy-200-\(hides ? "oculto" : "visible").png"))
            }
        }
    }
    #endif
}
