import XCTest
import STMCore
@testable import SaveTheMoney

/// Las frases de Comparar con los casos de `testdata/vectors/comparison.json`. Las mismas pruebas que `TextosCompararTest` en
/// Android. Datos inventados.
@MainActor
final class TextosCompararTests: XCTestCase {
    private struct File: Decodable { var categories: [Categoria]; var vectors: [Caso] }
    private struct Categoria: Decodable { var id: String; var kind: CategoryKind }
    private struct Apunte: Decodable { var day: String; var minor: Int; var category: String? }
    private struct Caso: Decodable { var name: String; var span: String; var monthStartDay: Int; var today: String; var movements: [Apunte] }

    private var file: File!
    private var categories: [BudgetCategory] = []

    override func setUp() async throws {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("testdata/vectors/comparison.json")
        file = try JSONDecoder().decode(File.self, from: Data(contentsOf: url))
        categories = file.categories.map { BudgetCategory(householdId: UUID(), name: $0.id, kind: $0.kind) }
    }

    private func day(_ iso: String) -> CalendarDay {
        let p = iso.split(separator: "-").compactMap { Int($0) }
        return CalendarDay(year: p[0], month: p[1], day: p[2])!
    }

    private func texts(_ name: String, _ filter: ComparisonFilter, _ options: MoneyDisplayOptions = .standard) throws -> ComparisonTexts {
        let v = try XCTUnwrap(file.vectors.first { $0.name == name }, name)
        let movements = v.movements.map { m in
            Movement(householdId: UUID(), accountId: UUID(), categoryId: categories.first { $0.name == m.category }?.id, bookedOn: day(m.day),
                     amount: Money(minor: m.minor), description: "Movimiento")
        }
        let comparison = Comparison(movements: movements, categories: categories, today: day(v.today), span: try XCTUnwrap(ComparisonSpan(rawValue: v.span)),
                                    monthStartDay: v.monthStartDay)
        return ComparisonTexts(comparison: comparison, filter: filter, options: options)
    }

    /// `NumberFormatter` separa el símbolo con un espacio que no se parte.
    private func plain(_ text: String) -> String { text.replacingOccurrences(of: "\u{A0}", with: " ") }

    private func check(_ name: String, _ filter: ComparisonFilter, _ headline: String, _ line: String, at source: UInt = #line) throws {
        let texts = try texts(name, filter)
        XCTAssertEqual(plain(texts.headline), headline, line: source)
        XCTAssertEqual(plain(texts.line), line, line: source)
    }

    private let mes = "example of the rule, month"
    private let trimestre = "example of the rule, quarter"
    private let ano = "example of the rule, year"

    func testLasNueveVistasDelEjemplo() throws {
        let tresMeses = "Del 1 de octubre al 21 de diciembre y del 1 de julio al 21 de septiembre"
        let cadaAno = "Del 1 de enero al 21 de diciembre de cada año"
        try check(mes, .expense, "61,50 € más que en noviembre", "Del 1 al 21 de cada mes: 1.284,60 € y 1.223,10 €.")
        try check(trimestre, .expense, "183,10 € menos que en los 3 meses anteriores", "\(tresMeses): 4.064,60 € y 4.247,70 €.")
        try check(ano, .expense, "231,85 € más que en 2025", "\(cadaAno): 17.208,15 € y 16.976,30 €.")
        try check(mes, .income, "Lo mismo que en noviembre", "Del 1 al 21 de cada mes: 2.150,00 € las dos veces.")
        try check(trimestre, .income, "1.075,00 € menos que en los 3 meses anteriores", "\(tresMeses): 6.450,00 € y 7.525,00 €.")
        try check(ano, .income, "1.250,00 € más que en 2025", "\(cadaAno): 26.875,00 € y 25.625,00 €.")
        try check(mes, .both, "En diciembre entra más de lo que sale", "Del 1 al 21 de diciembre.")
        try check(trimestre, .both, "Cada mes entra más de lo que sale", "De octubre a diciembre. Diciembre va por el día 21.")
        try check(ano, .both, "En 2026 entra más de lo que sale", "Del 1 de enero al 21 de diciembre.")
    }

    func testNombraLosMesesEnQueSaleMas() throws {
        XCTAssertEqual(try texts("quarter, one month spends more than it earns", .both).line,
                       "De octubre a diciembre. En noviembre sale más de lo que entra. Diciembre va por el día 21.")
        XCTAssertEqual(try texts("year, a finished group spends more than it earns and today's does not count", .both).line,
                       "Del 1 de enero al 21 de diciembre. De julio a septiembre sale más de lo que entra.")
    }

    func testRotulosYDetalleDeCadaGrupo() throws {
        let m = try texts(mes, .expense)
        XCTAssertEqual((0..<4).map(m.label), ["1–7", "8–14", "15–21", "22–31"])
        XCTAssertEqual(plain(m.spoken(1)), "Del 8 al 14: 214,75 € en diciembre y 286,40 € en noviembre")
        XCTAssertEqual(plain(m.spoken(3)), "Del 22 al 31: aún no ha llegado; 188,90 € en noviembre")
        XCTAssertEqual(m.figures(1), [.init(amount: Money(minor: -21_475), what: "en diciembre", isExpense: true),
                                      .init(amount: Money(minor: -28_640), what: "en noviembre", isExpense: true)])

        let t = try texts(trimestre, .expense)
        XCTAssertEqual((0..<3).map(t.label), ["Jul · Oct", "Ago · Nov", "Sep · Dic"])
        XCTAssertEqual(t.name(2), "Tercer mes, hasta el día 21")
        let dos = try texts(trimestre, .both)
        XCTAssertEqual((0..<3).map(dos.label), ["Oct", "Nov", "Dic"])
        XCTAssertEqual(dos.name(2), "Diciembre, hasta el día 21")
        XCTAssertEqual(plain(dos.spoken(0)), "Octubre: 2.150,00 € de ingresos y 1.368,00 € de gastos")

        let a = try texts(ano, .expense)
        XCTAssertEqual((0..<4).map(a.label), ["Ene–mar", "Abr–jun", "Jul–sep", "Oct–dic"])
        XCTAssertEqual(a.name(0), "De enero a marzo")
        XCTAssertEqual(a.name(3), "Del 1 de octubre al 21 de diciembre")
    }

    func testSiElMesDelHogarNoEmpiezaElDiaUno() throws {
        let t = try texts("the household month starts on the 25th", .expense)
        XCTAssertEqual(t.ranges, "Del 25 de octubre al 10 de noviembre y del 25 de septiembre al 11 de octubre")
        XCTAssertEqual((0..<4).map(t.label), ["25–31", "1–7", "8–14", "15–24"])
        XCTAssertEqual(t.name(0), "Del 25 al 31 de octubre")
        XCTAssertEqual(t.figures(0).map(\.what), ["este mes", "el mes anterior"])
    }

    func testSiLosDatosEmpiezanDespues() throws {
        let partial = try texts("data starts inside the first group", .expense).line
        XCTAssertTrue(partial.hasSuffix(". Tus datos empiezan el 3 de noviembre."), partial)
        let t = try texts("data starts after the first group", .expense)
        XCTAssertEqual(t.line, "Tus datos empiezan el 10 de noviembre: aún no se puede comparar.")
        XCTAssertFalse(t.isCompared)
        XCTAssertEqual(t.short.what, "en diciembre")
        XCTAssertEqual(t.groups.map(\.bars.count), [1, 1, 1, 1], "solo las barras de ahora")
    }

    func testLasFechasDeOtroAnoLoDicen() throws {
        func ranges(_ name: String) throws -> String { try texts(name, .expense).ranges }
        XCTAssertEqual(try ranges("quarter across two years"), "Del 1 de noviembre de 2026 al 21 de enero y del 1 de agosto al 21 de octubre de 2026")
        XCTAssertEqual(try ranges("quarter, the household month starts on the 25th"),
                       "Del 25 de agosto al 10 de noviembre y del 25 de mayo al 10 de agosto", "todo de este año")
        XCTAssertEqual(try ranges("february 29 against february 28, year"), "Del 1 de enero al 29 de febrero de 2028 y del 1 de enero al 28 de febrero de 2027")
        XCTAssertEqual(try ranges("january 1, year"), "El 1 de enero de cada año")
        XCTAssertEqual(try ranges("january 1, month"), "El día 1 de cada mes")
    }

    /// El 1x1 y la fila de «Más» dicen lo mismo que la pantalla.
    func testSinNadaEnNingunTramo() throws {
        let gastos = try texts("no data", .expense)
        XCTAssertEqual(gastos.headline, "Aún no hay gastos en diciembre")
        XCTAssertEqual("\(gastos.short.amount) \(gastos.short.what)", gastos.headline)
        XCTAssertEqual(try texts("no data", .income).headline, "Aún no hay ingresos en diciembre")
        XCTAssertEqual(try texts("no data", .both).headline, "Aún no hay movimientos en diciembre")
    }

    func testOcultosSinCentimosYCorto() throws {
        let hidden = try texts(mes, .expense, MoneyDisplayOptions(hidesAmounts: true))
        XCTAssertEqual(hidden.headline, "•••• € más que en noviembre")
        XCTAssertEqual(hidden.line, "Del 1 al 21 de cada mes: •••• € y •••• €.")
        XCTAssertEqual("\(hidden.short.amount) \(hidden.short.what)", "5 % más que en noviembre", "el porcentaje sigue a la vista")
        XCTAssertEqual(plain(try texts(mes, .expense, MoneyDisplayOptions(roundsToUnits: true)).headline), "62 € más que en noviembre")
        // Ni VoiceOver ni lo que se comparte dicen una cifra.
        XCTAssertEqual(hidden.spoken(1), "Del 8 al 14: •••• € en diciembre y •••• € en noviembre")
        for name in [mes, trimestre, ano] {
            for filter in ComparisonFilter.allCases {
                let shared = try texts(name, filter, MoneyDisplayOptions(hidesAmounts: true)).shared
                XCTAssertNil(shared.range(of: #"\d[  ]?€"#, options: .regularExpression), shared)
            }
        }
    }

    func testCompartir() throws {
        XCTAssertEqual(plain(try texts(mes, .expense).shared), """
        Comparar · Gastos
        61,50 € más que en noviembre
        Del 1 al 21 de cada mes: 1.284,60 € y 1.223,10 €.

        gifts: 142,00 € (96,00 € más)
        food: 312,40 € (18,30 € más)
        transport: 118,20 € (52,80 € menos)
        """)
        let both = plain(try texts(trimestre, .both).shared).components(separatedBy: "\n")
        XCTAssertEqual(both[4], "Octubre: ingresos 2.150,00 €, gastos 1.368,00 €")
        XCTAssertEqual(both.last, "Diferencia: 2.385,40 €")
    }
}
