import XCTest
@testable import STMCore

/// Fila de los vectores. `category` ausente = categoría por defecto; `null` = sin categoría.
private struct Row: Decodable {
    var line: Int; var day: String?; var amount: Int?; var description: String?; var category: String??; var issue: Bool?
    enum CodingKeys: String, CodingKey { case line, day, amount, description, category, issue }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        line = try c.decode(Int.self, forKey: .line)
        day = try c.decodeIfPresent(String.self, forKey: .day)
        amount = try c.decodeIfPresent(Int.self, forKey: .amount)
        description = try c.decodeIfPresent(String.self, forKey: .description)
        issue = try c.decodeIfPresent(Bool.self, forKey: .issue)
        category = c.contains(.category) ? .some(try c.decodeIfPresent(String.self, forKey: .category)) : nil
    }
}

/// Vectores de la importación con IA y de las marcas (`testdata/vectors/ai_*.json` e `import_marks.json`), compartidos
/// con Android (AiImportVectorsTest.kt).
final class AIImportVectorsTests: XCTestCase {
    private static let directory = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("testdata/vectors")

    private func data(_ name: String) throws -> Data { try Data(contentsOf: Self.directory.appendingPathComponent(name)) }
    private func load<T: Decodable>(_ name: String, as type: T.Type = T.self) throws -> T { try JSONDecoder().decode(T.self, from: data(name)) }

    private func day(_ iso: String) -> CalendarDay { CalendarDay(iso: iso)! }

    /// Un UUID fijo por cada nombre de cuenta o categoría del vector.
    private var ids: [String: UUID] = [:]
    private func id(_ key: String) -> UUID {
        if let known = ids[key] { return known }
        let new = UUID()
        ids[key] = new
        return new
    }

    private func rows(_ list: [Row]) -> [CSVImportRow] {
        list.map { r in
            guard r.issue != true else { return CSVImportRow(line: r.line, draft: nil, issue: .invalidAmount) }
            let category: String? = r.category ?? "cat"
            return CSVImportRow(line: r.line,
                                draft: MovementDraft(accountId: id("banco"), categoryId: category.map(id), bookedOn: day(r.day!),
                                                     amount: Money(minor: r.amount!, currency: "EUR"), description: r.description!),
                                issue: nil)
        }
    }

    private struct Rec: Decodable, Equatable { var every: Int; var unit: String }
    private func recurrence(_ r: Rec?) -> Recurrence? { r.map { Recurrence(every: $0.every, unit: RecurrenceUnit(rawValue: $0.unit)!) } }
    private func kind(_ text: String) -> CSVImportPaymentKind { CSVImportPaymentKind(rawValue: text)! }
    private struct Existing: Decodable { var name: String; var archived: Bool }
    private func existing(_ list: [Existing]) -> [RecurringSeries] {
        list.map { RecurringSeries(householdId: id("h"), name: $0.name, kind: .essential, amount: Money(minor: 100),
                                   startsOn: day("2026-01-01"), archivedAt: $0.archived ? Date(timeIntervalSince1970: 0) : nil) }
    }

    func testMasking() throws {
        struct File: Decodable { var vectors: [Vector] }
        struct Vector: Decodable { var name: String; var input: String; var output: String }
        for v in try load("ai_mask.json", as: File.self).vectors {
            XCTAssertEqual(ConceptMask.mask(v.input), v.output, v.name)
        }
    }

    /// El texto sin ninguno de los separadores que admite `ConceptMask`: lo que quede pegado son cifras seguidas.
    private func withoutSeparators(_ text: String) -> String {
        let separators = Set(" \u{00A0}\u{2007}\u{2009}\u{202F}./_-\u{2212}\u{2010}\u{2011}\u{2012}\u{2013}\u{2014}\u{2015}".unicodeScalars)
        return String(String.UnicodeScalarView(text.unicodeScalars.filter { !separators.contains($0) }))
    }

    func testMaskingCoversEverySeparator() throws {
        struct Number: Decodable { var groups: [String]; var output: String }
        struct Sweep: Decodable { var separators: [String]; var numbers: [Number] }
        struct File: Decodable { var separators: Sweep }
        let sweep = try load("ai_mask.json", as: File.self).separators
        for sep in sweep.separators {
            for number in sweep.numbers {
                let input = "PAGO " + number.groups.joined(separator: sep) + " FIN"
                let out = ConceptMask.mask(input)
                XCTAssertEqual(out, "PAGO " + number.output + " FIN", input)
                XCTAssertNil(withoutSeparators(out).range(of: "[0-9]{10,}", options: .regularExpression), input)
            }
        }
    }

    func testImportMarks() throws {
        struct File: Decodable { var vectors: [Vector] }
        struct Payment: Decodable { var kind: String; var every: Int?; var unit: String? }
        struct Series: Decodable { var name: String; var kind: String; var amount: Int; var startsOn: String; var every: Int; var unit: String; var category: String? }
        struct Skipped: Decodable { var line: Int; var name: String; var reason: String; var takenBy: String }
        struct Draft: Decodable { var line: Int; var account: String; var category: String? }
        struct Expected: Decodable { var series: [Series]; var skipped: [Skipped]; var drafts: [Draft] }
        struct Vector: Decodable {
            var name: String; var rows: [Row]; var marks: [String: String]; var payments: [String: Payment]
            var card: String?; var taxCategory: String?; var existing: [Existing]; var expected: Expected
        }
        for v in try load("import_marks.json", as: File.self).vectors {
            var marks: [Int: CSVRowMark] = [:]
            for (line, mark) in v.marks {
                switch mark {
                case "subscription": marks[Int(line)!] = .subscription
                case "recurring": marks[Int(line)!] = .recurring
                case "card": if let card = v.card { marks[Int(line)!] = .creditCard(accountId: id(card)) }
                default: XCTFail(mark)
                }
            }
            var payments: [Int: CSVImportPayment] = [:]
            for (line, p) in v.payments {
                payments[Int(line)!] = CSVImportPayment(kind: kind(p.kind), recurrence: p.every.map { Recurrence(every: $0, unit: RecurrenceUnit(rawValue: p.unit!)!) })
            }
            let plan = CSVImportPlan.make(rows: rows(v.rows), marks: marks, householdId: id("h"), existing: existing(v.existing),
                                          payments: CSVImportPayments(lines: payments, taxCategoryId: v.taxCategory.map(id)))
            XCTAssertEqual(plan.newSeries.map { [$0.name, $0.kind == .subscription ? "subscription" : "essential", "\($0.amount.minor)",
                                                 $0.startsOn.iso, "\($0.recurrence.every)", $0.recurrence.unit.rawValue] },
                           v.expected.series.map { [$0.name, $0.kind, "\($0.amount)", $0.startsOn, "\($0.every)", $0.unit] }, v.name)
            XCTAssertEqual(plan.newSeries.map(\.categoryId), v.expected.series.map { $0.category.map(id) }, v.name)
            XCTAssertTrue(plan.newSeries.allSatisfy { $0.accountId == id("banco") && $0.remindDaysBefore == 1 }, v.name)
            XCTAssertEqual(plan.skipped.map { [String($0.line), $0.name, $0.reason.rawValue, $0.takenBy] },
                           v.expected.skipped.map { [String($0.line), $0.name, $0.reason, $0.takenBy] }, v.name)
            XCTAssertEqual(plan.drafts.map(\.accountId), v.expected.drafts.map { id($0.account) }, v.name)
            XCTAssertEqual(plan.drafts.map(\.categoryId), v.expected.drafts.map { $0.category.map(id) }, v.name)
        }
    }

    func testRequestConstantsMatchTheVector() throws {
        struct File: Decodable {
            var model: String; var maxTokens: Int; var effort: String; var maxRows: Int; var maxRequest: Int
            var url: String; var version: String; var system: String
        }
        let f = try load("ai_request.json", as: File.self)
        XCTAssertEqual(AIRequest.model, f.model)
        XCTAssertEqual(AIRequest.maxTokens, f.maxTokens)
        XCTAssertEqual(AIRequest.effort, f.effort)
        XCTAssertEqual(AIRequest.maxRows, f.maxRows)
        XCTAssertEqual(AIRequest.maxRequest, f.maxRequest)
        XCTAssertEqual(AIRequest.url.absoluteString, f.url)
        XCTAssertEqual(AIRequest.version, f.version)
        XCTAssertEqual(AIRequest.system, f.system)
        let whole = try JSONDecoder().decode([String: JSONValue].self, from: data("ai_request.json"))
        XCTAssertEqual(JSONValue.parse(AIRequest.schemaJSON), whole["schema"])
    }

    func testRequestTextAndChunks() throws {
        struct File: Decodable { var vectors: [Vector] }
        struct Chunk: Decodable { var maxRows: Int; var lines: [[Int]] }
        struct Vector: Decodable { var name: String; var currency: String; var request: String; var rows: [Row]; var userText: String; var chunks: [Chunk] }
        for v in try load("ai_request.json", as: File.self).vectors {
            let rows = rows(v.rows)
            XCTAssertEqual(AIRequest.userText(request: v.request, rows: rows, currency: v.currency), v.userText, v.name)
            for c in v.chunks {
                XCTAssertEqual(AIRequest.chunks(rows, maxRows: c.maxRows).map { $0.map(\.line) }, c.lines, v.name)
            }
            let body = String(bytes: AIRequest.body(request: v.request, rows: rows, currency: v.currency), encoding: .utf8).flatMap(JSONValue.parse)
            XCTAssertEqual(body?["model"]?.string, AIRequest.model)
            if case .array(let messages) = body?["messages"] ?? .null {
                XCTAssertEqual(messages.first?["content"]?.string, v.userText)
            } else {
                XCTFail("sin mensajes")
            }
            XCTAssertEqual(body?["output_config"]?["format"]?["schema"], JSONValue.parse(AIRequest.schemaJSON))
        }
    }

    func testLongFilesAreSplitWithoutLosingOrRepeatingRows() {
        var rows = (1...1000).map { i in
            CSVImportRow(line: i, draft: MovementDraft(accountId: id("banco"), bookedOn: day("2026-01-01").adding(days: i % 300),
                                                      amount: Money(minor: -100 - i), description: "Concepto \(i % 37) tienda \(i % 11)"), issue: nil)
        }
        rows.append(CSVImportRow(line: 1001, draft: nil, issue: .invalidAmount))
        for max in [1, 7, 150, 2000] {
            let chunks = AIRequest.chunks(rows, maxRows: max)
            XCTAssertEqual(chunks.flatMap { $0.map(\.line) }.sorted(), Array(1...1000))
            XCTAssertTrue(chunks.allSatisfy { (1...max).contains($0.count) })
        }
    }

    private func name(_ failure: AIFailure) -> (String, Int?) {
        switch failure {
        case .invalidKey: ("invalidKey", nil)
        case .noCredit: ("noCredit", nil)
        case .spendCap: ("spendCap", nil)
        case .busy(let seconds): ("busy", seconds)
        case .rejected: ("rejected", nil)
        case .refused: ("refused", nil)
        case .badAnswer: ("badAnswer", nil)
        }
    }

    func testResponses() throws {
        struct Kind: Decodable { var kind: String; var retryAfter: Int? }
        struct Failure: Decodable { var name: String; var status: Int; var body: String?; var retryAfter: String?; var expected: Kind }
        struct MessageExpected: Decodable { var text: String?; var failure: String? }
        struct Message: Decodable { var name: String; var body: String; var expected: MessageExpected }
        struct Pick: Decodable { var line: Int; var kind: String; var sure: Bool }
        struct AnswerExpected: Decodable { var understood: Bool?; var picks: [Pick]?; var discarded: Int?; var failure: String? }
        struct Answer: Decodable { var name: String; var text: String; var expected: AnswerExpected }
        struct File: Decodable { var failures: [Failure]; var messages: [Message]; var sent: [String: Int]; var answers: [Answer] }
        let f = try load("ai_response.json", as: File.self)
        for v in f.failures {
            let got = name(AIResponse.failure(status: v.status, body: v.body, retryAfter: v.retryAfter))
            XCTAssertEqual(got.0, v.expected.kind, v.name)
            XCTAssertEqual(got.1, v.expected.retryAfter, v.name)
        }
        for v in f.messages {
            switch AIResponse.text(v.body) {
            case .success(let text): XCTAssertEqual(text, v.expected.text, v.name)
            case .failure(let failure): XCTAssertEqual(name(failure).0, v.expected.failure, v.name)
            }
        }
        var sent: [Int: Int] = [:]
        for (line, amount) in f.sent { sent[Int(line)!] = amount }
        for v in f.answers {
            switch AIResponse.answer(v.text, sent: sent) {
            case .success(let a):
                XCTAssertEqual(a.understood, v.expected.understood, v.name)
                XCTAssertEqual(a.picks, v.expected.picks?.map { AIPick(line: $0.line, kind: kind($0.kind), sure: $0.sure) }, v.name)
                XCTAssertEqual(a.discarded, v.expected.discarded, v.name)
            case .failure(let failure):
                XCTAssertEqual(name(failure).0, v.expected.failure, v.name)
            }
        }
    }

    /// Propiedad de `AIProposal.build` con recibos, números y fechas al azar (semilla fija), como en Android: ninguna fila
    /// se pierde ni se repite, y dos filas con números distintos solo acaban en el mismo pago sin duda por la regla de la
    /// referencia que cambia: tres filas o más, en fechas distintas, cada mes o menos a menudo, y sin ningún número (de
    /// los que no llevan todas) que se repita en dos fechas.
    func testDifferentNumbersNeverJoinSilently() {
        var random = SplitMix(seed: 518)
        let receipts = ["SEGURO POLIZA", "LUZ FRA", "CUOTA"]
        let pool = ["123", "456", "2026", "99", "7001", "45/67"]
        let days = ["2026-09-01", "2026-10-01", "2026-10-15", "2026-11-01", "2026-12-01", "2027-01-01"].map(day)
        for round in 0..<3_000 {
            let rows = (1...(2 + random.next(7))).map { line -> CSVImportRow in
                var numbers = pool
                for i in stride(from: numbers.count - 1, to: 0, by: -1) { numbers.swapAt(i, random.next(i + 1)) }
                let text = ([receipts[random.next(receipts.count)]] + numbers.prefix(random.next(3))).joined(separator: " ")
                let draft = MovementDraft(accountId: id("c"), categoryId: nil, bookedOn: days[random.next(days.count)],
                                          amount: Money(minor: -1_000 * (1 + random.next(2)), currency: "EUR"), description: text)
                return CSVImportRow(line: line, draft: draft, issue: nil)
            }
            let picks = rows.map { AIPick(line: $0.line, kind: .recurring, sure: true) }
            let groups = AIProposal.build(rows: rows, picks: picks, existing: [])
            XCTAssertEqual(groups.flatMap(\.lines).sorted(), rows.map(\.line), "ronda \(round)")
            for group in groups where group.doubt == nil {
                let drafts = group.lines.map { line in rows.first { $0.line == line }!.draft! }
                let sets = drafts.map { AIProposal.numbers($0.description) }
                guard Set(sets).count > 1 else { continue }
                let common = sets.dropFirst().reduce(sets[0]) { $0.intersection($1) }
                let dates = drafts.map(\.bookedOn)
                let fixed = Set(sets.flatMap { $0 }).subtracting(common).filter { number in
                    Set(drafts.indices.filter { sets[$0].contains(number) }.map { dates[$0] }).count >= 2
                }
                let rhythm = AIProposal.recurrence(dates)
                let ruleTwo = group.lines.count >= 3 && Set(dates).count == dates.count && rhythm != nil && rhythm?.unit != .week && fixed.isEmpty
                XCTAssertTrue(ruleTwo, "ronda \(round): \(drafts.map { "\($0.bookedOn.iso) \($0.description)" })")
            }
        }
    }

    func testProposal() throws {
        struct Pick: Decodable { var line: Int; var kind: String; var sure: Bool }
        struct Group: Decodable {
            var id: String; var kind: String; var lines: [Int]; var name: String; var amount: Int; var recurrence: Rec?
            var guessed: Bool; var existing: Bool; var doubt: String?; var existingName: String?; var sameConcept: Bool; var sameAmount: Bool
            var day: Int?
        }
        struct Payment: Decodable { var kind: String; var recurrence: Rec? }
        struct Case: Decodable { var days: [String]; var expected: Rec? }
        struct File: Decodable {
            var rows: [Row]; var picks: [Pick]; var skipLines: [Int]; var existing: [Existing]; var groups: [Group]
            var payments: [String: Payment]; var recurrences: [Case]
        }
        let f = try load("ai_proposal.json", as: File.self)
        let groups = AIProposal.build(rows: rows(f.rows), picks: f.picks.map { AIPick(line: $0.line, kind: kind($0.kind), sure: $0.sure) },
                                      existing: existing(f.existing), skipLines: Set(f.skipLines))
        XCTAssertEqual(groups.map(\.id), f.groups.map(\.id))
        for (e, g) in zip(f.groups, groups) {
            XCTAssertEqual(g.kind, kind(e.kind), e.id)
            XCTAssertEqual(g.lines, e.lines, e.id)
            XCTAssertEqual(g.name, e.name, e.id)
            XCTAssertEqual(g.amount.minor, e.amount, e.id)
            XCTAssertEqual(g.recurrence, recurrence(e.recurrence), e.id)
            XCTAssertEqual(g.recurrenceGuessed, e.guessed, e.id)
            XCTAssertEqual(g.existing, e.existing, e.id)
            XCTAssertEqual(g.doubt?.rawValue, e.doubt, e.id)
            XCTAssertEqual(g.existingName, e.existingName, e.id)
            XCTAssertEqual(g.reason, ProposalReason(sameConcept: e.sameConcept, sameAmount: e.sameAmount, dayOfMonth: e.day), e.id)
        }
        var expected: [Int: CSVImportPayment] = [:]
        for (line, p) in f.payments { expected[Int(line)!] = CSVImportPayment(kind: kind(p.kind), recurrence: recurrence(p.recurrence)) }
        XCTAssertEqual(AIProposal.payments(groups), expected)
        for c in f.recurrences {
            XCTAssertEqual(AIProposal.recurrence(c.days.map(day)), recurrence(c.expected), c.days.joined(separator: " "))
        }
    }
}

/// Generador con semilla fija (SplitMix64), para que la prueba de propiedad salga igual en cada pasada.
private struct SplitMix {
    var state: UInt64
    init(seed: UInt64) { state = seed }
    /// Un entero de 0 a `bound` - 1.
    mutating func next(_ bound: Int) -> Int {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return Int((z ^ (z >> 31)) % UInt64(bound))
    }
}
