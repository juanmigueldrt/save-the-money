import Foundation
import XCTest
@testable import STMCore

/// Como `as!`, sin `force_cast`: un vector mal escrito para la prueba con el valor que no encaja.
private func cast<T>(_ value: Any?, _: T.Type) -> T {
    guard let typed = value as? T else { preconditionFailure("\(String(describing: value)) no es \(T.self)") }
    return typed
}

/// Los gráficos nuevos (ORC-531) con los casos que comparte Android: `rio.json`, `escalera.json`, `te_queda.json`,
/// `monedas.json`, `mes_en_puntos.json` y `orbita.json` (RioTest.kt, EscaleraTest.kt, MonedasTest.kt, MesEnPuntosTest.kt y
/// OrbitaTest.kt). Si uno falla aquí y no allí, iPhone y Android ya no dibujan las mismas cifras.
final class GraficosVectorsTests: XCTestCase {
    private typealias Object = [String: Any]

    private static let directory = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("testdata/vectors")

    private func load(_ name: String) throws -> Object {
        let data = try Data(contentsOf: Self.directory.appendingPathComponent(name))
        return try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? Object)
    }

    private func vectors(_ file: Object) throws -> [Object] {
        let list = try XCTUnwrap(file["vectors"] as? [Object])
        XCTAssertFalse(list.isEmpty)
        return list
    }

    private func day(_ value: Any?) -> CalendarDay { CalendarDay(iso: cast(value, String.self))! }
    private func int(_ value: Any?) -> Int { (cast(value, NSNumber.self)).intValue }
    private func double(_ value: Any?) -> Double { (cast(value, NSNumber.self)).doubleValue }
    private func optionalInt(_ value: Any?) -> Int? { (value as? NSNumber)?.intValue }

    /// Las categorías y los movimientos de un caso, con un identificador estable por clave.
    private final class Household {
        let home = UUID()
        var ids: [String: UUID] = [:]
        var categories: [BudgetCategory] = []

        func id(_ key: String) -> UUID {
            if let known = ids[key] { return known }
            let new = UUID()
            ids[key] = new
            return new
        }

        init(_ file: [String: Any]) {
            for c in file["categories"] as? [[String: Any]] ?? [] {
                let group = (c["group"] as? String).flatMap { BudgetGroup(rawValue: $0) }
                categories.append(BudgetCategory(id: id(cast(c["id"], String.self)), householdId: home, name: cast(c["name"], String.self),
                                                 kind: CategoryKind(rawValue: cast(c["kind"], String.self))!, budgetGroup: group))
            }
        }

        func movements(_ vector: [String: Any]) -> [Movement] {
            let name = cast(vector["name"], String.self)
            return (cast(vector["movements"], [[String: Any]].self)).map { m in
                Movement(id: id("\(name)/\(cast(m["key"], String.self))"), householdId: home, accountId: id(cast(m["account"], String.self)),
                         categoryId: (m["category"] as? String).map(id), bookedOn: CalendarDay(iso: cast(m["day"], String.self))!,
                         amount: Money(minor: (cast(m["amount"], NSNumber.self)).intValue), description: cast(m["key"], String.self),
                         excluded: m["excluded"] as? Bool ?? false, transferId: (m["transfer"] as? String).map(id))
            }
        }

        /// Lo que va por categoría (`limits`, `carried`), con su id.
        private func byCategory(_ value: Any?) -> [UUID: Money]? {
            (value as? [String: NSNumber]).map { Dictionary(uniqueKeysWithValues: $0.map { (id($0.key), Money(minor: $0.value.intValue)) }) }
        }

        /// Sin `expectedIncome`, no hay presupuesto; `template`, 50/30/20 si no está. Con `carried`, el presupuesto arrastra.
        func budget(_ vector: [String: Any]) -> Budget? {
            let parts = (vector["template"] as? [NSNumber])?.map(\.intValue)
            let template = parts.map { BudgetTemplate(needs: $0[0], wants: $0[1], savings: $0[2]) } ?? .fiftyThirtyTwenty
            return (vector["expectedIncome"] as? NSNumber).map {
                Budget(householdId: home, period: BudgetPeriod(month: MonthKey(year: 2026, month: 12)), expectedIncome: Money(minor: $0.intValue),
                       template: template, limits: byCategory(vector["limits"]) ?? [:], carryOver: vector["carried"] != nil)
            }
        }

        func report(_ vector: [String: Any]) -> BudgetReport {
            BudgetReport(budget: budget(vector), period: BudgetPeriod(month: MonthKey(year: 2026, month: 12)), categories: categories,
                         movements: movements(vector), carried: byCategory(vector["carried"]) ?? [:])
        }
    }

    func testRio() throws {
        let file = try load("rio.json")
        let household = Household(file)
        for v in try vectors(file) {
            let name = cast(v["name"], String.self)
            let report = household.report(v)
            let river = River(report: report)
            XCTAssertEqual(river.entered, int(v["entrado"]), name)
            XCTAssertEqual(river.spent, int(v["salido"]), name)
            XCTAssertEqual(river.left, int(v["teQueda"]), name)
            XCTAssertEqual(river.short, int(v["teFaltan"]), name)
            XCTAssertEqual(report.income.minor, int(v["ingresos"]), name)
            XCTAssertEqual(report.totalSpent.minor, int(v["gastado"]), name)
            XCTAssertEqual(river.entered - river.spent, report.income.minor - report.totalSpent.minor, name)
            XCTAssertEqual((cast(v["entradas"], [[Any]].self)).map { "\($0[0])|\(int($0[1]))|\($0[2])" },
                           river.inflows.map { "\($0.name)|\($0.amount)|\($0.refund ? "reembolso" : "ingreso")" }, name)
            XCTAssertEqual((cast(v["gastos"], [[Any]].self)).map { "\($0[0])|\(int($0[1]))|\(int($0[2]))|\($0[3])" },
                           river.outflows.map {
                               "\($0.name)|\($0.amount)|\(river.percent($0.amount))|\($0.returned ? "devolucion" : "gasto")"
                           }, name)
            XCTAssertEqual((cast(v["cauces"], [[Any]].self)).map { "\($0[0])|\(int($0[1]))|\($0[2])" },
                           river.streams.map { "\($0.name)|\($0.amount)|\($0.kind.rawValue)" }, name)
        }
    }

    func testTeQueda() throws {
        let file = try load("te_queda.json")
        let household = Household(file)
        for v in try vectors(file) {
            let name = cast(v["name"], String.self)
            let report = household.report(v)
            XCTAssertEqual(report.base.minor, int(v["base"]), name)
            XCTAssertEqual(report.totalSpent.minor, int(v["gastado"]), name)
            XCTAssertEqual(report.remaining.minor, int(v["teQueda"]), name)
            // La escalera empieza y acaba en esas mismas cifras.
            let stairs = Stairs(report: report)
            XCTAssertEqual(stairs.bars.first?.amount, int(v["base"]), name)
            XCTAssertEqual(stairs.bars.last?.amount, int(v["teQueda"]), name)
        }
    }

    /// «Puedes gastar hoy»: «sin tocar el ahorro» solo si de verdad se deja fuera un ahorro, y «ya estás usando el ahorro» solo si
    /// lo que te pasas ya sale de él.
    func testGastarHoy() throws {
        let file = try load("gastar_hoy.json")
        let household = Household(file)
        for v in try vectors(file) {
            let name = cast(v["name"], String.self)
            let report = household.report(v)
            let insights = PeriodInsights(report: report, budget: household.budget(v), today: day("2026-12-10"))
            XCTAssertEqual(insights.left.minor, int(v["left"]), name)
            XCTAssertEqual(insights.keepsSavings, v["sinTocarElAhorro"] as? Bool, name)
            XCTAssertEqual(insights.usesSavings, v["usandoElAhorro"] as? Bool, name)
        }
    }

    func testEscalera() throws {
        let file = try load("escalera.json")
        let household = Household(file)
        for v in try vectors(file) {
            let name = cast(v["name"], String.self)
            let stairs = Stairs(report: household.report(v))
            XCTAssertEqual(stairs.income, int(v["ingresos"]), name)
            XCTAssertEqual(stairs.spent, int(v["gastado"]), name)
            XCTAssertEqual(stairs.isEmpty, v["vacia"] as? Bool, name)
            XCTAssertEqual((cast(v["barras"], [[Any]].self)).map { "\($0[0])|\(int($0[1]))|\($0[2])" },
                           stairs.bars.map { "\($0.name)|\($0.amount)|\($0.kind.rawValue)" }, name)
        }
    }

    func testEscaleraCifras() throws {
        let file = try load("escalera.json")
        let section = try XCTUnwrap(file["cifras"] as? Object)
        let cases = try XCTUnwrap(section["casos"] as? [Object])
        XCTAssertEqual(cases.count, 8)
        for c in cases {
            let name = cast(c["name"], String.self)
            let gastos = (cast(c["gastos"], [[Any]].self)).map {
                River.Outflow(categoryId: nil, name: cast($0[0], String.self), amount: int($0[1]))
            }
            let stairs = Stairs(income: int(c["ingresos"]), outflows: gastos, spent: gastos.reduce(0) { $0 + $1.amount })
            let widths = (cast(c["anchosCifra"], [Any].self)).map { double($0) }
            XCTAssertEqual(stairs.bars.count, widths.count, name)
            let layout = StairsLayout(stairs: stairs, width: double(c["ancho"]), height: double(c["alto"]), large: false,
                                      figureWidths: widths, figureHeight: double(c["altoCifra"]))
            let expected = cast(c["esperado"], Object.self)
            XCTAssertEqual(layout.topRoom, double(expected["arribaLibre"]), accuracy: 0.01, name)
            let expectedFigures = cast(expected["cifras"], [[Any]].self)
            XCTAssertEqual(layout.pieces.count, expectedFigures.count, name)
            for (i, xy) in expectedFigures.enumerated() {
                XCTAssertEqual(layout.pieces[i].figureX, double(xy[0]), accuracy: 0.01, "\(name), x de \(i)")
                XCTAssertEqual(layout.pieces[i].figure, double(xy[1]), accuracy: 0.01, "\(name), y de \(i)")
            }
            GraficosDibujoTests.assertStairsNoOverlap(name, layout)
        }
    }

    func testMonedas() throws {
        for v in try vectors(load("monedas.json")) {
            let name = cast(v["name"], String.self)
            let contributions = (cast(v["contributions"], [[Any]].self)).map { (amount: int($0[0]), day: day($0[1])) }
            let coins = GoalCoins(target: int(v["target"]), starting: int(v["starting"]), contributions: contributions)
            XCTAssertEqual(coins.saved, int(v["ahorrado"]), name)
            XCTAssertEqual(coins.filled, int(v["llenas"]), name)
            XCTAssertEqual(coins.coinValue, int(v["valorMoneda"]), name)
            XCTAssertEqual(coins.missing, int(v["teFalta"]), name)
            XCTAssertEqual(coins.isReached, v["conseguida"] as? Bool, name)
            XCTAssertEqual(coins.reachedOn?.iso, v["conseguidaEl"] as? String, name)
        }
    }

    func testMesEnPuntos() throws {
        let file = try load("mes_en_puntos.json")
        let household = Household(file)
        for v in try vectors(file) {
            let name = cast(v["name"], String.self)
            let parts = (cast(v["month"], String.self)).split(separator: "-").compactMap { Int($0) }
            let dots = MonthDots(movements: household.movements(v), categories: household.categories,
                                 month: MonthKey(year: parts[0], month: parts[1]), today: day(v["today"]),
                                 notCounted: (v["notCounted"] as? String).map(household.id), monthStartDay: int(v["startDay"]))
            XCTAssertEqual(dots.days.count, int(v["days"]), name)
            XCTAssertEqual(dots.firstColumn, int(v["first"]), name)
            XCTAssertEqual(dots.rows, int(v["rows"]), name)
            XCTAssertEqual(dots.days.filter(\.isFuture).count, int(v["future"]), name)
            XCTAssertEqual(dots.total, int(v["total"]), name)
            XCTAssertEqual(dots.top, int(v["top"]), name)
            XCTAssertEqual(dots.isEmpty, v["empty"] as? Bool, name)
            XCTAssertEqual(dots.emptiness?.rawValue, v["emptyWhy"] as? String, name)
            let spent = (cast(v["spent"], [String: Any].self)).mapValues { int($0) }
            XCTAssertEqual(Dictionary(uniqueKeysWithValues: dots.days.filter { $0.amount != 0 }.map { ($0.date.iso, $0.amount) }),
                           spent, name)
            XCTAssertEqual((cast(v["highest"], [[Any]].self)).map { "\($0[0])|\(int($0[1]))|\($0[2] as? String ?? "-")" },
                           dots.highs.map { "\($0.date.iso)|\($0.amount)|\($0.category ?? "-")" }, name)
        }
    }

    func testOrbita() throws {
        func entries(_ list: Any?) -> [PaymentOrbit.Entry] {
            (cast(list, [Object].self)).map { e in
                PaymentOrbit.Entry(name: cast(e["name"], String.self), amount: int(e["amount"]), day: day(e["day"]),
                                   source: PaymentOrbit.Source(rawValue: cast(e["source"], String.self))!,
                                   isPaid: e["paid"] as? Bool ?? false, isOverdue: e["overdue"] as? Bool ?? false)
            }
        }
        for v in try vectors(load("orbita.json")) {
            let name = cast(v["name"], String.self)
            let orbit = PaymentOrbit(entries: entries(v["entries"]), today: day(v["today"]), later: entries(v["later"]))
            XCTAssertEqual((cast(v["list"], [[Any]].self)).map { "\($0[0])|\(int($0[1]))|\(optionalInt($0[2]).map(String.init) ?? "-")" },
                           orbit.list.map { "\($0.name)|\($0.amount)|\($0.days.map(String.init) ?? "-")" }, name)
            XCTAssertEqual(cast(v["drawn"], [String].self), orbit.drawn.map(\.name), name)
            XCTAssertEqual(orbit.total, int(v["total"]), name)
            XCTAssertEqual(orbit.upcoming.count, int(v["count"]), name)
            XCTAssertEqual(orbit.isEmpty, v["empty"] as? Bool, name)
            let next = (v["next"] as? [Any]).map { "\($0[0])|\(int($0[1]))|\($0[2])" }
            XCTAssertEqual(orbit.next.map { "\($0.name)|\($0.amount)|\($0.day.iso)" }, next, name)
        }
    }
}
