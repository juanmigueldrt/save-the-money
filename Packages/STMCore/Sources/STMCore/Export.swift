import Foundation

/// Movimientos en un CSV que Excel en español abre bien a la primera:
/// separador ";", coma decimal, fechas dd/mm/aaaa, saltos de línea CRLF y BOM UTF-8.
public enum MovementsCSV {
    public static let header = ["Fecha", "Cuenta", "Categoría", "Descripción", "Importe", "Moneda", "Notas"]

    public static func text(_ movements: [Movement], accounts: [Account], categories: [BudgetCategory]) -> String {
        let accountNames = Dictionary(accounts.map { ($0.id, $0.name) }, uniquingKeysWith: { first, _ in first })
        let categoryNames = Dictionary(categories.map { ($0.id, $0.name) }, uniquingKeysWith: { first, _ in first })
        let sorted = movements.sorted { ($0.bookedOn, $0.description) < ($1.bookedOn, $1.description) }
        var lines = [header.map(field).joined(separator: ";")]
        for movement in sorted {
            let row = [
                field(dayText(movement.bookedOn)),
                field(accountNames[movement.accountId] ?? ""),
                field(movement.categoryId.flatMap { categoryNames[$0] } ?? ""),
                field(movement.description),
                amountText(movement.amount),
                field(movement.amount.currency),
                field(movement.notes ?? ""),
            ]
            lines.append(row.joined(separator: ";"))
        }
        return text(lines)
    }

    private static func text(_ lines: [String]) -> String { lines.joined(separator: "\r\n") + "\r\n" }

    /// Los bytes del fichero, con BOM para que Excel lo lea como UTF-8 (tildes y "€").
    public static func data(_ movements: [Movement], accounts: [Account], categories: [BudgetCategory]) -> Data {
        withBOM(text(movements, accounts: accounts, categories: categories))
    }

    /// Lo mismo para otras filas, con sus campos ya preparados con `field`, `amountText` o `dayText`.
    static func data(rows: [[String]]) -> Data { withBOM(text(rows.map { $0.joined(separator: ";") })) }

    private static func withBOM(_ text: String) -> Data { Data([0xEF, 0xBB, 0xBF]) + Data(text.utf8) }

    public static func fileName(on day: CalendarDay = CalendarDay()) -> String {
        "movimientos-\(day.iso).csv"
    }

    /// "1234,56" o "-12,05": sin separador de miles, para que Excel lo tome como número.
    public static func amountText(_ money: Money) -> String {
        let magnitude = money.minor.magnitude
        let cents = magnitude % 100
        return (money.isNegative ? "-" : "") + "\(magnitude / 100)," + (cents < 10 ? "0\(cents)" : "\(cents)")
    }

    public static func dayText(_ day: CalendarDay) -> String {
        String(format: "%02d/%02d/%04d", day.day, day.month, day.year)
    }

    /// Entrecomilla si hace falta y desactiva fórmulas: un texto que empieza por
    /// "=", "+", "-" o "@" se abriría en Excel como fórmula.
    public static func field(_ value: String) -> String {
        var text = value
        if let first = text.unicodeScalars.first, "=+-@\t\r".unicodeScalars.contains(first) {
            text = "'" + text
        }
        let needsQuotes = text.contains(where: { $0 == ";" || $0 == "\"" || $0 == "\n" || $0 == "\r" })
        guard needsQuotes else { return text }
        return "\"" + text.replacingOccurrences(of: "\"", with: "\"\"") + "\""
    }
}

/// Los gastos de un mes para el PDF: los mismos que enseña Pagos (`PaymentSchedule.month`), con lo que arrastra el mes en
/// curso. Los importes van en positivo.
public struct MonthlyBills: Hashable, Sendable {
    public struct Line: Hashable, Sendable, Identifiable {
        public var name: String
        public var kind: RecurringKind
        public var due: CalendarDay
        public var amount: Money
        public var accountName: String?
        public var status: PaymentStatus
        public var id: String
    }

    public var month: MonthKey
    public var lines: [Line]
    /// Lo que queda por pagar; nunca más que `total`.
    public var open: Money

    public init(schedule: PaymentSchedule, month: MonthKey, accounts: [Account] = []) {
        let payments = schedule.month(month)
        self.month = month
        lines = payments.all.filter(\.isExpense).map { payment in
            Line(name: payment.series.trimmedName, kind: payment.series.kind, due: payment.due, amount: -payment.amount,
                 accountName: accounts.first { $0.id == payment.series.accountId }?.name, status: payment.status, id: payment.id)
        }
        open = -payments.openTotal
    }

    public var total: Money { lines.reduce(Money.zero) { $0 + $1.amount } }

    public func total(of kind: RecurringKind) -> Money {
        lines.filter { $0.kind == kind }.reduce(Money.zero) { $0 + $1.amount }
    }

    public var fileName: String {
        String(format: "pagos-%04d-%02d.pdf", month.year, month.month)
    }
}
