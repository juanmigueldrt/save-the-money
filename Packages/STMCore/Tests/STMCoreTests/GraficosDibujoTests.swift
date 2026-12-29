import Foundation
import XCTest
@testable import STMCore

/// Dónde va cada forma de los gráficos nuevos (ORC-531): las mismas medidas que en Android (RioTest.kt, EscaleraTest.kt,
/// MesEnPuntosTest.kt, OrbitaTest.kt y MonedasTest.kt).
final class GraficosDibujoTests: XCTestCase {
    private func out(_ id: String, _ name: String, _ amount: Int) -> River.Outflow {
        River.Outflow(categoryId: nil, name: name, amount: amount)
    }

    // MARK: Río

    func testLosCaucesSumanLaBarraDeLaIzquierda() {
        let river = River(inflows: [.init(name: "Nómina", amount: 215_000)],
                          outflows: [out("v", "Vivienda", 69_500), out("s", "Súper", 31_240), out("x", "Suscripciones", 1_700)])
        let layout = RiverLayout(river: river, width: 300, height: 356, labels: 112)
        XCTAssertEqual(layout.mouthHeight, layout.traces.reduce(0) { $0 + $1.thickness }, accuracy: 1e-9)
        XCTAssertEqual(layout.mouthHeight, layout.filled, accuracy: 1e-9)
        XCTAssertFalse(layout.isShort)
        for (a, b) in zip(layout.traces, layout.traces.dropFirst()) {
            XCTAssertGreaterThanOrEqual(b.y1 - a.y1, RiverLayout.room / 2 + RiverLayout.gap)
        }
        let last = layout.traces[layout.traces.count - 1]
        XCTAssertLessThanOrEqual(last.y1 + max(last.thickness, RiverLayout.room) / 2, 356.5)
    }

    func testLoMuyPequenoDelRioTieneUnMinimo() {
        let river = River(inflows: [], outflows: [out("v", "Vivienda", 9_999_999_999_999), out("s", "Súper", 1)])
        let tiny = RiverLayout(river: river, width: 300, height: 356, labels: 112).traces[1]
        XCTAssertLessThan(tiny.thickness, RiverLayout.minimumStream)
        XCTAssertEqual(tiny.painted, RiverLayout.minimumStream)
        XCTAssertEqual(tiny.cap, 4)
        XCTAssertEqual(tiny.drops, 2)
    }

    func testSiFaltaLaBarraSeLlenaHastaLoQueHaEntrado() {
        let river = River(inflows: [.init(name: "Nómina", amount: 110_000)], outflows: [out("v", "Vivienda", 128_460)])
        let layout = RiverLayout(river: river, width: 300, height: 356, labels: 112)
        XCTAssertTrue(layout.isShort)
        XCTAssertEqual(layout.filled, layout.mouthHeight * 110_000 / 128_460, accuracy: 1e-9)
    }

    func testConLaLetraGrandeNoSeDejaSitioALosRotulos() {
        let river = River(inflows: [.init(name: "Nómina", amount: 100)], outflows: [out("v", "Vivienda", 50)])
        XCTAssertEqual(RiverLayout(river: river, width: 300, height: 356, labels: -8).xEnd, 294)
        XCTAssertEqual(RiverLayout(river: river, width: 300, height: 356, labels: 112).xEnd, 174)
    }

    func testAlTocarSeEligeElCauceQuePasaPorAhi() {
        let river = River(inflows: [.init(name: "Nómina", amount: 300)], outflows: [out("a", "A", 100), out("b", "B", 100)])
        let layout = RiverLayout(river: river, width: 300, height: 356, labels: 112)
        for (i, trace) in layout.traces.enumerated() {
            XCTAssertEqual(layout.touched(x: layout.xa, y: trace.y0), i)
            XCTAssertEqual(layout.touched(x: layout.xb, y: trace.y1), i)
        }
        XCTAssertNil(RiverLayout(river: River(inflows: [], outflows: []), width: 300, height: 356, labels: 112).touched(x: 10, y: 10))
    }

    func testElPorcentajeNoLlegaA100SiFaltaAlgo() {
        XCTAssertEqual(Charts.wholePercent(999, of: 1000), 99)
        XCTAssertEqual(Charts.wholePercent(1000, of: 1000), 100)
        XCTAssertEqual(Charts.wholePercent(1500, of: 1000), 100)
        XCTAssertEqual(Charts.wholePercent(1, of: Int.max), 0)
        XCTAssertEqual(Charts.wholePercent(Int.max - 1, of: Int.max), 99)
        XCTAssertEqual(Charts.wholePercent(5, of: 0), 0)
        XCTAssertEqual(Charts.wholePercent(-5, of: 10), 0)
    }

    // MARK: Escalera

    private func design(_ income: Int = 215_000) -> Stairs {
        Stairs(income: income, outflows: [out("v", "Vivienda", 69_500), out("s", "Súper", 31_240), out("r", "Regalos", 14_200),
                                          out("o", "Ocio", 13_520)], spent: 128_460)
    }

    /// Ninguna cifra pisa una barra ni otra cifra, todas están enteras dentro del dibujo y la barra más alta tiene sitio arriba.
    static func assertStairsNoOverlap(_ name: String, _ layout: StairsLayout, file: StaticString = #filePath, line: UInt = #line) {
        func overlaps(_ a1: Double, _ a2: Double, _ b1: Double, _ b2: Double) -> Bool { min(a2, b2) - max(a1, b1) > 1e-6 }
        let h = layout.figureHeight
        for (i, p) in layout.pieces.enumerated() {
            let w = layout.figureWidths[i]
            let left = p.figureX - w / 2
            if w < layout.width {
                XCTAssertTrue(left >= -1e-6 && left + w <= layout.width + 1e-6, "\(name): la cifra \(i) se sale por los lados",
                              file: file, line: line)
            }
            XCTAssertGreaterThanOrEqual(p.figure, -1e-6, "\(name): la cifra \(i) se sale por arriba (\(p.figure))", file: file, line: line)
            for (j, b) in layout.pieces.enumerated() {
                let hitsBar = overlaps(left, left + w, b.x - layout.barWidth / 2, b.x + layout.barWidth / 2)
                    && overlaps(p.figure, p.figure + h, b.top, b.top + b.painted)
                XCTAssertFalse(hitsBar, "\(name): la cifra \(i) pisa la barra \(j)", file: file, line: line)
                if j != i {
                    let otherLeft = b.figureX - layout.figureWidths[j] / 2
                    let hitsFigure = overlaps(left, left + w, otherLeft, otherLeft + layout.figureWidths[j])
                        && overlaps(p.figure, p.figure + h, b.figure, b.figure + h)
                    XCTAssertFalse(hitsFigure, "\(name): la cifra \(i) pisa la cifra \(j)", file: file, line: line)
                }
            }
        }
        XCTAssertGreaterThanOrEqual(layout.pieces.map(\.top).min() ?? 0, -1e-6, "\(name): la barra más alta sin sitio arriba",
                                    file: file, line: line)
    }

    func testLaEscaleraDelDiseno() {
        let layout = StairsLayout(stairs: design(), width: 348, height: 252, large: false)
        XCTAssertNil(layout.zero)
        XCTAssertEqual(layout.step, 58, accuracy: 1e-9)
        for (a, b) in zip(layout.pieces, layout.pieces.dropFirst()) where b.bar.kind == .expense || b.bar.kind == .others {
            XCTAssertEqual(a.end, b.top, accuracy: 1e-9)
        }
        let last = layout.pieces[layout.pieces.count - 1]
        XCTAssertEqual(layout.pieces[layout.pieces.count - 2].end, last.top, accuracy: 1e-9)
        XCTAssertEqual(layout.base, last.top + last.height, accuracy: 1e-9)
        Self.assertStairsNoOverlap("diseño", layout)
    }

    func testBarridoDeCifrasDeLaEscalera() {
        // 20.000 escaleras al azar (semilla fija) en anchos de 247 a 555, con cifras de 7 pt por carácter y de 16 a 22 de alto.
        func pow10(_ exp: Int) -> Int { (0..<exp).reduce(1) { a, _ in a * 10 } }
        var rng = FixedRng(state: 531)
        let widthsPool = [247.0, 296.0, 348.0, 536.0]
        for n in 0..<20_000 {
            let income = (1 + rng.int(9)) * pow10(2 + rng.int(8)) + rng.int(100_000)
            let count = 1 + rng.int(6)
            let outflows: [River.Outflow] = (0..<count).map { i in
                let scale = rng.int(5) == 0 ? 0.05 : 0.6
                let sign = rng.int(8) == 0 ? -1 : 1
                let amount = Int(Double(income) * rng.unit() * scale) * sign
                return out("g\(i)", "Gasto \(i)", amount)
            }
            let spent = outflows.reduce(0) { $0 + $1.amount }
            let stairs = Stairs(income: income, outflows: outflows, spent: spent)
            let width = widthsPool[rng.int(widthsPool.count)] + Double(rng.int(20))
            let figureWidths = stairs.bars.map { 7.0 * Double(Money(minor: abs($0.amount)).formatted().count) + 1 }
            let figureHeight = 16.0 + Double(rng.int(7))
            let layout = StairsLayout(stairs: stairs, width: width, height: 252, large: false,
                                      figureWidths: figureWidths, figureHeight: figureHeight)
            Self.assertStairsNoOverlap("caso \(n)", layout)
        }
    }

    func testSiFaltaLaUltimaBajaDeCero() {
        let layout = StairsLayout(stairs: design(110_000), width: 348, height: 252, large: false)
        let zero = try? XCTUnwrap(layout.zero)
        let last = layout.pieces[layout.pieces.count - 1]
        XCTAssertEqual(zero ?? -1, last.top, accuracy: 1e-9)
        XCTAssertEqual(layout.base, last.top + last.height, accuracy: 1e-9)
    }

    func testLoMuyPequenoDeLaEscaleraTieneUnMinimo() {
        let stairs = Stairs(income: 10_000_000_000_000, outflows: [out("v", "Vivienda", 9_999_999_999_999), out("s", "Súper", 1)],
                            spent: 10_000_000_000_000)
        let piece = StairsLayout(stairs: stairs, width: 348, height: 252, large: false).pieces.first { $0.bar.name == "Súper" }!
        XCTAssertLessThan(piece.height, StairsLayout.minimum)
        XCTAssertEqual(piece.painted, StairsLayout.minimum)
    }

    func testOtrosEnNegativoSubeSinSalirseDelDibujo() {
        let stairs = Stairs(income: 1_000, outflows: [out("v", "Vivienda", 300)], spent: -500)
        let layout = StairsLayout(stairs: stairs, width: 348, height: 252, large: false)
        for piece in layout.pieces {
            XCTAssertTrue(piece.top >= -1e-9 && piece.top + piece.height <= layout.base + 1e-9)
        }
        XCTAssertEqual(stairs.bars.last?.amount, 1_500)
    }

    func testLosNombresNoPisanAlDeAlLadoYEncogenHastaEl90() {
        // A 360 de ancho, la tarjeta deja 296 para seis barras: franjas de 49,3, nombres de 47,3 y 2 entre ellos.
        let narrow = StairsLayout(stairs: design(), width: 296, height: 252, large: false)
        XCTAssertTrue(narrow.isNarrow)
        XCTAssertEqual(narrow.nameWidth, 296.0 / 6 - 2, accuracy: 1e-9)
        XCTAssertEqual(StairsLayout(stairs: design(), width: 800, height: 252, large: false).nameWidth, 80, accuracy: 1e-9)
        // Entero si cabe, lo justo si basta con encoger un poco, y el 90 % (con «…») si ni así.
        XCTAssertEqual(StairsLayout.nameScale(width: 40, box: 47.3), 1)
        XCTAssertEqual(StairsLayout.nameScale(width: 49.8, box: 47.3), 47.3 / 49.8, accuracy: 1e-9)
        XCTAssertEqual(StairsLayout.nameScale(width: 79.7, box: 47.3), 0.9)
    }

    func testEscaleraConLetraGrandeYFranjas() {
        XCTAssertEqual(StairsLayout(stairs: design(), width: 348, height: 252, large: true).base, 248)
        let layout = StairsLayout(stairs: design(), width: 348, height: 252, large: false)
        XCTAssertEqual(layout.base, 228)
        XCTAssertEqual(layout.touched(x: 1), 0)
        XCTAssertEqual(layout.touched(x: 347), 5)
        XCTAssertNil(layout.touched(x: -1))
    }

    // MARK: Monedas

    func testLasMonedasSeLlenanDeAbajoArribaYDeIzquierdaADerecha() {
        XCTAssertTrue(GoalCoins.place(0) == (0, 0))
        XCTAssertTrue(GoalCoins.place(9) == (9, 0))
        XCTAssertTrue(GoalCoins.place(10) == (0, 1))
        XCTAssertTrue(GoalCoins.place(99) == (9, 9))
    }

    // MARK: Mes en puntos

    private func december(_ spending: [(day: Int, amount: Int)]) -> MonthDots {
        let home = UUID(), account = UUID()
        let category = BudgetCategory(householdId: home, name: "Supermercado", kind: .expense, budgetGroup: .needs)
        let movements = spending.map {
            Movement(householdId: home, accountId: account, categoryId: category.id,
                     bookedOn: CalendarDay(year: 2026, month: 12, day: $0.day)!, amount: Money(minor: -$0.amount), description: "m")
        }
        return MonthDots(movements: movements, categories: [category], month: MonthKey(year: 2026, month: 12),
                         today: CalendarDay(year: 2026, month: 12, day: 21)!)
    }

    func testElAreaEsLoGastado() {
        let layout = MonthDotsLayout(dots: december([(12, 40_000), (15, 10_000)]), width: 350, height: 300, large: false)
        XCTAssertEqual(layout.pieces[11].radius, layout.background, accuracy: 1e-9)
        XCTAssertEqual(layout.pieces[14].radius, layout.background / 2, accuracy: 1e-9)
    }

    func testLoDiminutoSeVeYBajaParaDejarElNumero() {
        let layout = MonthDotsLayout(dots: december([(1, 1), (2, 99_999_999_999)]), width: 350, height: 300, large: false)
        let one = layout.pieces[0]
        XCTAssertEqual(one.radius, MonthDotsLayout.minimum, accuracy: 1e-9)
        XCTAssertTrue(one.isSmall)
        XCTAssertFalse(one.numberInside)
        XCTAssertGreaterThan(one.dotY, one.y)
        XCTAssertTrue(layout.pieces[1].numberInside)
        XCTAssertEqual(layout.pieces[1].y, layout.pieces[1].dotY, accuracy: 1e-9)
        XCTAssertEqual(layout.pieces[2].radius, 0)
        let large = MonthDotsLayout(dots: december([(1, 1), (2, 99_999_999_999)]), width: 350, height: 342, large: true)
        XCTAssertEqual(large.pieces[0].y, large.pieces[0].dotY, accuracy: 1e-9)
        XCTAssertGreaterThan(large.background, 0)
    }

    func testCadaDiaEnSuColumnaDeLunesADomingo() {
        let layout = MonthDotsLayout(dots: december([]), width: 350, height: 300, large: false)
        // El 1 de diciembre de 2026 es martes; el 7, lunes.
        XCTAssertEqual([layout.pieces[0].column, layout.pieces[0].row], [1, 0])
        XCTAssertEqual([layout.pieces[6].column, layout.pieces[6].row], [0, 1])
        XCTAssertEqual([layout.pieces[30].column, layout.pieces[30].row], [3, 4])
        let twelve = layout.pieces[11]
        XCTAssertEqual(layout.touched(x: twelve.x, y: twelve.y), 11)
        XCTAssertNil(layout.touched(x: layout.columnWidth * 0.5, y: MonthDotsLayout.header + 1))
        XCTAssertNil(layout.touched(x: twelve.x, y: 10))
        XCTAssertTrue(layout.pieces.allSatisfy { $0.y + layout.background <= 300 })
    }

    // MARK: Órbita

    private let today = CalendarDay(year: 2026, month: 12, day: 21)!

    private func payments(_ list: [(days: Int, amount: Int)]) -> PaymentOrbit {
        PaymentOrbit(entries: list.enumerated().map {
            PaymentOrbit.Entry(name: "P\($0.offset)", amount: -$0.element.amount, day: today.adding(days: $0.element.days), source: .fixed)
        }, today: today)
    }

    func testLaDistanciaSonLosDiasYElAreaElImporte() {
        let layout = PaymentOrbitLayout(orbit: payments([(0, 64_000), (7, 16_000), (14, 1)]), width: 356, height: 356, large: false)
        let distances = layout.pieces.map { hypot($0.x - layout.cx, $0.y - layout.cy) }
        // El de hoy no cabe a su distancia sin pisar «Hoy»: se aparta lo justo.
        XCTAssertGreaterThanOrEqual(distances[0], layout.center + layout.pieces[0].radius + PaymentOrbitLayout.gap - 1e-6)
        XCTAssertEqual(distances[1], layout.ring(7), accuracy: 1e-6)
        XCTAssertEqual(distances[2], layout.ring(14), accuracy: 1e-6)
        XCTAssertEqual(layout.r1, layout.ring(14), accuracy: 1e-9)
        XCTAssertEqual(layout.pieces[0].radius, layout.r1 * 0.235, accuracy: 1e-6)
        XCTAssertEqual(layout.pieces[1].radius, layout.pieces[0].radius / 2, accuracy: 1e-6)
        XCTAssertEqual(layout.pieces[2].radius, PaymentOrbitLayout.minimum, accuracy: 1e-9)
    }

    func testLosAngulosSeRepartenYNingunoVaArriba() {
        for n in 1...PaymentOrbit.drawnCount {
            let angles = (0..<n).map { PaymentOrbitLayout.angle($0, n).truncatingRemainder(dividingBy: 2 * .pi) }
            XCTAssertEqual(Set(angles.map { Int(($0 * 1000).rounded()) }).count, n, "\(n)")
            XCTAssertFalse(angles.contains { abs($0 - .pi / 2) < 1e-6 }, "\(n)")
            if n > 4 {
                for (a, b) in zip(angles, angles.dropFirst()) {
                    XCTAssertGreaterThan(abs(remainder(a - b, 2 * .pi)), 2 * .pi / Double(n) + 1e-6, "\(n)")
                }
            }
        }
    }

    /// Ningún pago tapa «7 días» ni «14 días», con letra normal o grande, en un iPhone SE (311) o más ancho.
    func testOrbitaNingunPagoTapaLosDiasDeUnAro() {
        let amounts = [75_000, 25_000, 15_000, 6_420, 23_720, 2_499]
        var checked = 0
        for width in [311.0, 356.0] {
            for large in [false, true] {
                for n in 1...6 {
                    for shift in 0..<15 {
                        let list = (0..<n).map { (days: ($0 * 3 + shift) % 15, amount: amounts[$0]) }
                        let layout = PaymentOrbitLayout(orbit: payments(list), width: width, height: width, large: large)
                        for days in PaymentOrbitLayout.rings {
                            let box = layout.ringLabel(days)
                            for piece in layout.pieces {
                                let nx = min(max(piece.x, box.x1), box.x2), ny = min(max(piece.y, box.y1), box.y2)
                                let gap = ((nx - piece.x) * (nx - piece.x) + (ny - piece.y) * (ny - piece.y)).squareRoot()
                                XCTAssertGreaterThanOrEqual(gap, piece.radius - 1e-6,
                                                            "\(piece.payment.name) tapa «\(days) días» (n \(n), desde \(shift), \(width), grande \(large))")
                                checked += 1
                            }
                        }
                    }
                }
            }
        }
        XCTAssertGreaterThan(checked, 0)
    }

    func testOrbitaConMasDeSeisRotulosYLetraGrande() {
        let many = PaymentOrbitLayout(orbit: payments((1...9).map { ($0, 100) }), width: 356, height: 356, large: false)
        XCTAssertEqual(many.pieces.count, PaymentOrbit.drawnCount)
        XCTAssertEqual(payments((1...9).map { ($0, 100) }).total, 900)
        XCTAssertTrue(PaymentOrbitLayout(orbit: payments([(14, 100)]), width: 356, height: 356, large: false).pieces[0].labelAbove)
        XCTAssertFalse(PaymentOrbitLayout(orbit: payments([(1, 100)]), width: 356, height: 356, large: false).pieces[0].labelAbove)
        let large = PaymentOrbitLayout(orbit: payments([(0, 100), (0, 200)]), width: 356, height: 356, large: true)
        XCTAssertTrue(large.pieces.allSatisfy { $0.distance >= large.center + 10 })
    }

    func testTocarUnPago() {
        let layout = PaymentOrbitLayout(orbit: payments([(2, 6_420), (9, 2_499)]), width: 356, height: 356, large: false)
        XCTAssertEqual(layout.touched(x: layout.pieces[0].x, y: layout.pieces[0].y), 0)
        XCTAssertEqual(layout.touched(x: layout.pieces[1].x + 3, y: layout.pieces[1].y), 1)
        XCTAssertNil(layout.touched(x: 0, y: 0))
    }

    func testUnoSoloDeHoySeApartaLoJusto() {
        for large in [false, true] {
            let layout = PaymentOrbitLayout(orbit: payments([(0, 65_000)]), width: 356, height: 356, large: large)
            let piece = layout.pieces[0]
            XCTAssertEqual(piece.distance, layout.center + piece.radius + PaymentOrbitLayout.gap, accuracy: 1e-9)
            XCTAssertFalse(piece.labelAbove)
        }
    }

    /// Pagos de hoy y mañana, uno o muchos, grandes al lado de pequeños, y los del diseño (los de `OrbitaTest.kt`).
    private var together: [PaymentOrbit] {
        [payments([(0, 65_000)]),
         payments([(0, 64_000), (0, 6_420), (0, 699), (0, 2_499), (0, 28_016), (0, 100)]),
         payments([(0, 64_000), (1, 6_420), (0, 699), (1, 2_499), (0, 28_016), (1, 3_000)]),
         payments([(0, 300), (1, 64_000)]),
         payments(Array(repeating: (1, 100), count: 6)),
         payments([(2, 6_420), (7, 699), (9, 2_499), (11, 64_000), (11, 28_016)]),
         payments(Array(repeating: (14, 50_000), count: 9)),
         // Seis grandes el mismo día: en una tarjeta de 200 no caben y tienen que encoger.
         payments(Array(repeating: (13, 64_000), count: 6))]
    }

    func testNingunoPisaHoyNiAOtroNiSeSaleDelPlazo() {
        // 312, 356 y 380: la tarjeta en un móvil de 360 y de 412 de ancho, y el diseño.
        for side in [312.0, 356.0, 380.0] {
            for large in [false, true] {
                for (n, orbit) in together.enumerated() {
                    let layout = PaymentOrbitLayout(orbit: orbit, width: side, height: side, large: large)
                    let name = "caso \(n), \(side), grande=\(large)"
                    for (i, p) in layout.pieces.enumerated() {
                        let d = hypot(p.x - layout.cx, p.y - layout.cy)
                        XCTAssertGreaterThanOrEqual(d, layout.center + p.radius + PaymentOrbitLayout.gap - 1e-6, "\(name): el pago \(i) pisa «Hoy»")
                        XCTAssertLessThanOrEqual(d, layout.ring(PaymentOrbit.window) + 1e-6, "\(name): el pago \(i) pasa del aro de 14 días")
                        XCTAssertGreaterThanOrEqual(d, layout.ring(p.payment.days!) - 1e-6, "\(name): el pago \(i) está más cerca que sus días")
                        XCTAssertGreaterThanOrEqual(p.radius, PaymentOrbitLayout.minimum, name)
                        if !large {
                            let width = PaymentOrbitLayout.labelWidth(p.payment)
                            XCTAssertFalse(layout.labelCoversToday(p, width: width), "\(name): el rótulo \(i) tapa «Hoy»")
                            let rect = layout.labelRect(p, width: width)
                            XCTAssertTrue(rect.y1 >= 0 && rect.y2 <= side, "\(name): el rótulo \(i) se sale")
                        }
                        for q in layout.pieces[..<i] {
                            XCTAssertGreaterThanOrEqual(hypot(p.x - q.x, p.y - q.y), p.radius + q.radius + PaymentOrbitLayout.gap - 1e-6,
                                                        "\(name): el pago \(i) pisa a otro")
                            if (q.payment.days ?? 0) < (p.payment.days ?? 0) {
                                XCTAssertLessThanOrEqual(q.distance, p.distance + 1e-9, "\(name): uno que vence antes queda más lejos")
                            }
                        }
                    }
                }
            }
        }
    }

    func testSiNoCabenEncogenTodosALaVez() {
        let layout = PaymentOrbitLayout(orbit: together[7], width: 200, height: 200, large: false)
        let radii = Set(layout.pieces.map { Int(($0.radius * 1000).rounded()) })
        XCTAssertEqual(radii.count, 1, "mismo importe, mismo radio")
        XCTAssertLessThan(layout.pieces[0].radius, layout.r1 * 0.235, "han encogido")
    }

    func testLosDelDisenoNoSeApartan() {
        // Con el rótulo encima cuando abajo tapa «Hoy», cada pago del diseño queda a la distancia de sus días.
        let layout = PaymentOrbitLayout(orbit: together[5], width: 356, height: 356, large: false)
        for piece in layout.pieces { XCTAssertEqual(piece.distance, layout.ring(piece.payment.days!), accuracy: 1e-9) }
        XCTAssertTrue(layout.pieces[0].labelAbove, "a 2 días, el rótulo encima")
    }

    func testElAnchoDelRotuloEsElDeLargo() {
        XCTAssertEqual(PaymentOrbitLayout.textWidth("Luz"), 0.68 + 0.58 + 0.58, accuracy: 1e-9)
        let light = payments([(2, 6_420)]).drawn[0]
        XCTAssertEqual(PaymentOrbitLayout.labelWidth(light), PaymentOrbitLayout.textWidth("\u{2212}64,20\u{00A0}€") * 12 + 10, accuracy: 1e-9)
        let long = PaymentOrbit(entries: [PaymentOrbit.Entry(name: "Seguro del hogar de la casa del pueblo", amount: -100, day: today, source: .fixed)],
                                today: today).drawn[0]
        XCTAssertEqual(PaymentOrbitLayout.labelWidth(long), PaymentOrbitLayout.maxLabelWidth, accuracy: 1e-9)
    }
}

/// Generador determinista con semilla fija para el barrido de la escalera.
private struct FixedRng {
    var state: UInt64
    mutating func next() -> UInt64 {
        state = state &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
        return state
    }
    mutating func int(_ bound: Int) -> Int { Int(next() % UInt64(bound)) }
    mutating func unit() -> Double { Double(next() >> 11) / Double(1 << 53) }
}
