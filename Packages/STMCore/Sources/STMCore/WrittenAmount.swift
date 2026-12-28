import Foundation

/// Un importe suelto ya escrito, por trozos (ORC-530). La regla del peso es la misma en iOS y en Android
/// (`testdata/vectors/amount_parts.json`): el signo, la parte entera y sus separadores de miles van en negrita; la coma, los
/// céntimos, el símbolo y lo que acompaña, en normal. El corte sale de lo que es cada trozo según el formato del número, nunca
/// de buscar una coma en el texto.
public struct WrittenAmount: Equatable, Sendable {
    public enum Kind: String, Sendable {
        case sign, integer, group, decimal, fraction, currency, space
        /// Lo que acompaña al importe: «de», «/mes».
        case text
    }

    public struct Part: Equatable, Sendable {
        public var kind: Kind
        public var text: String

        public init(_ kind: Kind, _ text: String) {
            self.kind = kind
            self.text = text
        }
    }

    public var parts: [Part]

    public init(parts: [Part]) { self.parts = parts }

    /// El importe entero, como lo lee VoiceOver y como lo da `Money.formatted`.
    public var text: String { parts.map(\.text).joined() }

    public static func isStrong(_ kind: Kind) -> Bool { kind == .sign || kind == .integer || kind == .group }

    /// El texto en tramos seguidos del mismo peso: `strong`, en negrita.
    public var runs: [(text: String, strong: Bool)] {
        var runs: [(text: String, strong: Bool)] = []
        for part in parts where !part.text.isEmpty {
            let strong = Self.isStrong(part.kind)
            if let last = runs.last, last.strong == strong {
                runs[runs.count - 1].text += part.text
            } else {
                runs.append((part.text, strong))
            }
        }
        return runs
    }

    /// Lo que acompaña a un importe, en normal: «de», «/mes».
    public static func text(_ text: String) -> WrittenAmount { WrittenAmount(parts: [Part(.text, text)]) }

    public static func + (lhs: WrittenAmount, rhs: WrittenAmount) -> WrittenAmount { WrittenAmount(parts: lhs.parts + rhs.parts) }

    /// Varios importes en una plantilla ya traducida («%@ de %@», «%@/mes», también «%2$@»): cada importe con sus pesos y el
    /// resto de la plantilla en normal.
    public static func template(_ format: String, _ amounts: WrittenAmount...) -> WrittenAmount {
        var parts: [Part] = []
        var rest = format[...]
        var next = 0
        while let hole = rest.firstMatch(of: #/%(?:(\d+)\$)?@/#) {
            if hole.range.lowerBound > rest.startIndex { parts.append(Part(.text, String(rest[..<hole.range.lowerBound]))) }
            let index = hole.output.1.flatMap { Int($0) }.map { $0 - 1 } ?? next
            next += 1
            if amounts.indices.contains(index) { parts += amounts[index].parts }
            rest = rest[hole.range.upperBound...]
        }
        if !rest.isEmpty { parts.append(Part(.text, String(rest))) }
        return WrittenAmount(parts: parts)
    }

    /// Sin el símbolo de la moneda ni el espacio que lo separa, para el primero de «982,90 de 1.500,00 €».
    public var withoutSymbol: WrittenAmount {
        var kept = parts.filter { $0.kind != .currency }
        while kept.first?.kind == .space { kept.removeFirst() }
        while kept.last?.kind == .space { kept.removeLast() }
        return WrittenAmount(parts: kept)
    }
}

extension WrittenAmount {
    /// Los trozos de un importe con el formato de moneda de `locale`: el signo y el símbolo donde los ponga esa región, su
    /// separador decimal y sus decimales (ninguno en yenes). Salen de los atributos del formato, no del texto.
    static func formatted(_ value: Decimal, currency: String, locale: Locale, fractionDigits: Int? = nil) -> WrittenAmount {
        var style = Decimal.FormatStyle.Currency(code: currency, locale: locale)
        if let fractionDigits { style = style.precision(.fractionLength(fractionDigits)) }
        // Formatear con atributos es unas cinco veces más lento que en texto plano. Dos importes con el mismo formato y las
        // mismas cifras en los mismos sitios («−0.000,00 €») tienen los mismos trozos: se piden los atributos una vez por forma
        // y el resto se escribe en plano.
        let text = value.formatted(style)
        let shape = ShapeKey(style: style, shape: String(text.map { $0.isNumber ? "0" : $0 }))
        shapesLock.lock()
        let known = shapes[shape]
        shapesLock.unlock()
        let kinds: [Kind]
        if let known {
            kinds = known
        } else {
            let attributed = attributedParts(value, style: style)
            kinds = attributed.parts.flatMap { part in part.text.map { _ in part.kind } }
            guard attributed.text == text, kinds.count == text.count else { return attributed.groupingFourDigits(locale: locale) }
            shapesLock.lock()
            shapes[shape] = kinds
            shapesLock.unlock()
        }
        var parts: [Part] = []
        for (character, kind) in zip(text, kinds) {
            if let last = parts.last, last.kind == kind {
                parts[parts.count - 1].text.append(character)
            } else {
                parts.append(Part(kind, String(character)))
            }
        }
        return WrittenAmount(parts: parts).groupingFourDigits(locale: locale)
    }

    private struct ShapeKey: Hashable {
        var style: Decimal.FormatStyle.Currency
        var shape: String
    }

    private static let shapesLock = NSLock()
    /// Los trozos de cada forma ya vista, carácter a carácter. Solo se lee y se escribe con el candado cogido.
    nonisolated(unsafe) private static var shapes: [ShapeKey: [Kind]] = [:]

    /// Los trozos según los atributos del formato.
    static func attributedParts(_ value: Decimal, style: Decimal.FormatStyle.Currency) -> WrittenAmount {
        let attributed = value.formatted(style.attributed)
        var parts: [Part] = []
        for run in attributed.runs {
            let text = String(attributed[run.range].characters)
            let kind: Kind = switch (run.numberSymbol, run.numberPart) {
            case (.sign?, _): .sign
            case (.groupingSeparator?, _): .group
            case (.decimalSeparator?, _): .decimal
            case (.currency?, _): .currency
            case (_, .fraction?): .fraction
            case (_, .integer?): .integer
            default: text.allSatisfy(\.isWhitespace) ? .space : .text
            }
            if let last = parts.last, last.kind == kind {
                parts[parts.count - 1].text += text
            } else {
                parts.append(Part(kind, text))
            }
        }
        return WrittenAmount(parts: parts)
    }

    /// Miles siempre agrupados, también con cuatro cifras («1.234»), como en Android: en España el formato del sistema no
    /// agrupa hasta las cinco.
    func groupingFourDigits(locale: Locale) -> WrittenAmount {
        guard !parts.contains(where: { $0.kind == .group }),
              let index = parts.firstIndex(where: { $0.kind == .integer }),
              parts[index].text.count == 4, parts[index].text.allSatisfy(\.isNumber),
              let separator = locale.groupingSeparator, !separator.isEmpty else { return self }
        let digits = parts[index].text
        var grouped = parts
        grouped.replaceSubrange(index...index, with: [
            Part(.integer, String(digits.prefix(1))), Part(.group, separator), Part(.integer, String(digits.dropFirst()))
        ])
        return WrittenAmount(parts: grouped)
    }
}
