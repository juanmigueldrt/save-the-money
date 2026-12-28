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

    /// Los gastos de la escalera salen con su menos; lo que entra y lo que queda, sin signo.
    func testLosImportesDeLaEscaleraLlevanSuSigno() {
        let stairs = Stairs(income: 210_000, outflows: [River.Outflow(categoryId: nil, name: "Vivienda", amount: 83_450)], spent: 83_450)
        let texts = stairs.bars.map { plain(StairsChart.amount($0).text) }
        XCTAssertEqual(texts, ["2.100,00 €", "−834,50 €", "1.265,50 €"])
    }
}
