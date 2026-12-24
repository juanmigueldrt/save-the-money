import Foundation
import STMCore

extension ComparisonFilter {
    var title: String {
        switch self {
        case .expense: SpendingReport.Kind.expense.title
        case .income: SpendingReport.Kind.income.title
        case .both: String(localized: "Los dos")
        }
    }
}

extension ComparisonSpan {
    var title: String {
        switch self {
        case .month: String(localized: "Mes")
        case .quarter: String(localized: "Trimestre")
        case .year: String(localized: "Año")
        }
    }
}

/// Las frases de Comparar (docs/decisiones/comparar.md), las mismas que en Android.
struct ComparisonTexts {
    /// Una cifra de un grupo, con su signo, y de cuándo o de qué es.
    struct Figure: Equatable {
        var amount: Money
        var what: String
        var isExpense: Bool
    }

    let comparison: Comparison
    let filter: ComparisonFilter
    /// Cómo se enseñan los importes.
    var options = Money.display

    private var side: Comparison.Side { comparison.side(filter) }
    private var isBoth: Bool { filter == .both }
    /// Con el mes del hogar empezado otro día, los números de los días no dicen de qué mes son.
    private var isCalendarMonth: Bool { comparison.monthStartDay == 1 }
    private var endsToday: Bool { comparison.groups[comparison.currentGroup].days.upperBound == comparison.today }
    private var hasNothing: Bool { side.total.minor == 0 && side.previousTotal.minor == 0 }

    /// Hay barras y cifras de antes.
    var isCompared: Bool { !isBoth && comparison.data != .notComparable }

    private func text(_ amount: Money) -> String { amount.formatted(options: options) }

    // MARK: El titular y su línea

    /// «en diciembre», «en estos 3 meses» o «en 2026».
    var now: String {
        switch comparison.span {
        case .month: String(localized: "en \(comparison.month.shortName)")
        case .quarter: String(localized: "en estos 3 meses")
        case .year: String(localized: "en \(String(comparison.month.year))")
        }
    }

    /// «que en noviembre», «que en los 3 meses anteriores» o «que en 2025».
    private var thanBefore: String {
        switch comparison.span {
        case .month: String(localized: "que en \(comparison.month.adding(months: -1).shortName)")
        case .quarter: String(localized: "que en los 3 meses anteriores")
        case .year: String(localized: "que en \(String(comparison.month.year - 1))")
        }
    }

    /// «61,50 € más» o «61,50 € menos»; sin cambio, «Igual».
    func change(_ difference: Money) -> String {
        difference.minor == 0 ? String(localized: "Igual") : moreOrLess(text(difference.magnitude), difference)
    }

    private func moreOrLess(_ amount: String, _ difference: Money) -> String {
        difference.isNegative ? String(localized: "\(amount) menos") : String(localized: "\(amount) más")
    }

    /// «Aún no hay gastos», sin decir cuándo.
    private var nothing: String { filter == .income ? String(localized: "Aún no hay ingresos") : String(localized: "Aún no hay gastos") }

    var headline: String {
        if isBoth { return balance }
        if !isCompared { return "\(text(side.total)) \(now)" }
        if hasNothing { return "\(nothing) \(now)" }
        if side.difference.minor == 0 { return "\(String(localized: "Lo mismo")) \(thanBefore)" }
        // «Sin céntimos»: «0 € más» no dice nada.
        if options.roundsToUnits, !options.hidesAmounts, abs(side.difference.minor) < 50 { return "\(String(localized: "Casi lo mismo")) \(thanBefore)" }
        return "\(change(side.difference)) \(thanBefore)"
    }

    private var balance: String {
        switch comparison.balance {
        case .everyMonthMoreIn: String(localized: "Cada mes entra más de lo que sale")
        case .everyMonthMoreOut: String(localized: "Cada mes sale más de lo que entra")
        case .moreIn: String(localized: "\(now.sentence) entra más de lo que sale")
        case .moreOut: String(localized: "\(now.sentence) sale más de lo que entra")
        case .same: String(localized: "\(now.sentence) entra lo mismo que sale")
        case .noIncome: "\(String(localized: "Aún no hay ingresos")) \(now)"
        case .nothing: "\(String(localized: "Aún no hay movimientos")) \(now)"
        }
    }

    /// La línea de debajo del titular.
    var line: String {
        if isBoth { return balanceLine }
        let start = comparison.firstDay.map { day($0, withYear: $0.year != comparison.today.year) } ?? ""
        if !isCompared { return String(localized: "Tus datos empiezan el \(start): aún no se puede comparar.") }
        let figures = side.difference.minor == 0 ? String(localized: "\(ranges): \(text(side.total)) las dos veces.")
                                                 : String(localized: "\(ranges): \(text(side.total)) y \(text(side.previousTotal)).")
        return comparison.data == .partial ? "\(figures) \(String(localized: "Tus datos empiezan el \(start)."))" : figures
    }

    private var balanceLine: String {
        let byMonth = comparison.span == .quarter
        var parts = [(byMonth ? months(comparison.groups.map(\.months[0])) : days(comparison.range)) + "."]
        let bad = comparison.moreOutGroups.map { index in
            let group = comparison.groups[index].months
            return byMonth ? String(localized: "en \(group[0].shortName)") : months(group).inner
        }
        if let first = bad.first {
            let all = bad.dropFirst().reduce(first) { String(localized: "\($0) y \($1)") }
            parts.append(String(localized: "\(all.sentence) sale más de lo que entra") + ".")
        }
        if byMonth, !endsToday {
            parts.append(String(localized: "\(comparison.month.shortName.sentence) va por el día \(comparison.today.day)."))
        }
        return parts.joined(separator: " ")
    }

    // MARK: Fechas

    /// «21 de diciembre», con el año si se pide.
    private func day(_ day: CalendarDay, withYear: Bool) -> String {
        withYear ? String(localized: "\(day.longTitle) de \(String(day.year))") : day.longTitle
    }

    /// «Del 1 al 21 de diciembre», «Del 1 de octubre al 21 de diciembre» o «El 1 de diciembre». Llevan el año las fechas de los
    /// que diga `withYear`, una sola vez si las dos son del mismo.
    private func days(_ range: ClosedRange<CalendarDay>, withYear: (Int) -> Bool = { _ in false }) -> String {
        let (from, through) = (range.lowerBound, range.upperBound)
        let end = day(through, withYear: withYear(through.year))
        if from == through { return String(localized: "El \(end)") }
        if MonthKey(from) == MonthKey(through) { return String(localized: "Del \(from.day) al \(end)") }
        return String(localized: "Del \(day(from, withYear: from.year != through.year && withYear(from.year))) al \(end)")
    }

    /// «De octubre a diciembre».
    private func months(_ months: [MonthKey]) -> String {
        String(localized: "De \(months[0].shortName) a \(months[months.count - 1].shortName)")
    }

    /// Los dos tramos en una frase, sin cifras: «Del 1 al 21 de cada mes». Si no son los mismos días, los dos enteros.
    var ranges: String {
        let now = comparison.range, before = comparison.previousRange
        let (end, endBefore) = (now.upperBound, before.upperBound)
        let isYear = comparison.span == .year
        if isCalendarMonth, end.day == endBefore.day {
            if comparison.span == .month {
                return end.day == 1 ? String(localized: "El día 1 de cada mes") : String(localized: "Del 1 al \(end.day) de cada mes")
            }
            if isYear, end.month == endBefore.month { return String(localized: "\(days(now)) de cada año") }
        }
        // En «Año», siempre; en los demás, solo lo que no es de este año.
        let withYear = { year in isYear || year != comparison.today.year }
        return String(localized: "\(days(now, withYear: withYear)) y \(days(before, withYear: withYear).inner)")
    }

    // MARK: Un grupo de barras

    /// Lo que va debajo de cada grupo.
    func label(_ index: Int) -> String {
        let group = comparison.groups[index]
        func short(_ month: MonthKey?) -> String { String((month?.shortName ?? "").prefix(3)) }
        let first = short(group.months.first).sentence
        return switch comparison.span {
        case .month: "\(group.days.lowerBound.day)–\(group.days.upperBound.day)"
        case .quarter: isCompared ? "\(short(group.previousMonths.first).sentence) · \(first)" : first
        case .year: "\(first)–\(short(group.months.last))"
        }
    }

    /// De qué días es un grupo. El de hoy llega hasta hoy.
    func name(_ index: Int) -> String {
        let group = comparison.groups[index], today = comparison.today
        let isOpen = index == comparison.currentGroup && !endsToday
        let range = group.days.lowerBound...(isOpen ? today : group.days.upperBound)
        switch comparison.span {
        case .month:
            if !isCalendarMonth { return days(range) }
            let (from, through) = (range.lowerBound.day, range.upperBound.day)
            return from == through ? String(localized: "El día \(from)") : String(localized: "Del \(from) al \(through)")
        case .quarter:
            let ordinals = [String(localized: "Primer mes"), String(localized: "Segundo mes"), String(localized: "Tercer mes")]
            let month = isCompared ? ordinals[index] : group.months[0].shortName.sentence
            return isOpen ? String(localized: "\(month), hasta el día \(today.day)") : month
        case .year: return isOpen ? days(range) : months(group.months)
        }
    }

    /// Las cifras de un grupo. Sin la de ahora si no ha llegado.
    func figures(_ index: Int) -> [Figure] {
        if isBoth {
            return [comparison.income.current[index].map { Figure(amount: $0, what: String(localized: "de ingresos"), isExpense: false) },
                    comparison.expense.current[index].map { Figure(amount: -$0, what: String(localized: "de gastos"), isExpense: true) }].compactMap { $0 }
        }
        let group = comparison.groups[index], isExpense = filter == .expense
        let when: (now: String, before: String) = switch comparison.span {
        case .month where !isCalendarMonth: (String(localized: "este mes"), String(localized: "el mes anterior"))
        case .month, .quarter: (String(localized: "en \(group.months[0].shortName)"), String(localized: "en \(group.previousMonths[0].shortName)"))
        case .year: (now, String(localized: "en \(String(comparison.month.year - 1))"))
        }
        func figure(_ amount: Money, _ what: String) -> Figure { Figure(amount: isExpense ? -amount : amount, what: what, isExpense: isExpense) }
        return [side.current[index].map { figure($0, when.now) }, isCompared ? figure(side.previous[index], when.before) : nil].compactMap { $0 }
    }

    func hasArrived(_ index: Int) -> Bool { index <= comparison.currentGroup }

    /// Lo que lee VoiceOver de un grupo: «Del 8 al 14: 214,75 € en diciembre y 286,40 € en noviembre».
    func spoken(_ index: Int) -> String {
        // Los gastos van sin el menos, pero si las devoluciones ganan hay que decirlo.
        let figures = figures(index).map { "\(text($0.isExpense ? -$0.amount : $0.amount)) \($0.what)" }
        guard hasArrived(index) else { return ([String(localized: "\(name(index)): aún no ha llegado")] + figures).joined(separator: "; ") }
        return "\(name(index)): " + figures.dropFirst().reduce(figures.first ?? "") { String(localized: "\($0) y \($1)") }
    }

    /// Los nombres de las dos barras, la de la izquierda primero.
    var legend: (left: String, right: String) {
        if isBoth { return (ComparisonFilter.income.title, ComparisonFilter.expense.title) }
        let month = comparison.month
        return switch comparison.span {
        case .month: (month.adding(months: -1).shortName.sentence, month.shortName.sentence)
        case .quarter: (months(comparison.groups.map(\.previousMonths[0])), months(comparison.groups.map(\.months[0])))
        case .year: (String(month.year - 1), String(month.year))
        }
    }

    // MARK: En corto y para compartir

    /// «5 % más» y «que en noviembre», para el 1x1 y para «Más». Si el porcentaje no dice nada, en euros sin céntimos.
    var short: (amount: String, what: String) {
        if !isCompared { return (text(side.total), now) }
        // Lo mismo que dice la pantalla: «Lo mismo que en noviembre» parecería que hay algo.
        if hasNothing { return (nothing, now) }
        if side.difference.minor == 0 { return (String(localized: "Lo mismo"), thanBefore) }
        if side.percent == 0 { return (String(localized: "Casi igual"), thanBefore) }
        let rounded = MoneyDisplayOptions(hidesAmounts: options.hidesAmounts, roundsToUnits: true)
        let amount = side.percent.flatMap { $0 <= 999 ? "\($0) %" : nil } ?? side.difference.magnitude.formatted(options: rounded)
        return (moreOrLess(amount, side.difference), thanBefore)
    }

    /// «Otras 4 categorías».
    func others(_ count: Int) -> String { String(localized: "Otras \(count) categorías") }

    /// Todo en texto, para compartirlo.
    var shared: String {
        var lines = [String(localized: "Comparar · \(filter.title)"), headline, line]
        if isBoth {
            lines.append("")
            for index in 0...comparison.currentGroup {
                let entered = text(comparison.income.current[index] ?? .zero), out = text(comparison.expense.current[index] ?? .zero)
                lines.append(String(localized: "\(name(index)): ingresos \(entered), gastos \(out)"))
            }
            lines.append(String(localized: "Diferencia: \(text(comparison.left))"))
        } else if isCompared, !side.changes.isEmpty {
            lines.append("")
            lines += side.rows(self).map { "\($0.title): \(text($0.amount)) (\(change($0.difference)))" }
        }
        return lines.joined(separator: "\n")
    }
}

extension Comparison.Side {
    /// Las filas de «Dónde cambia», con «Otras» al final. Suman la diferencia del titular.
    func rows(_ texts: ComparisonTexts) -> [Comparison.Change] {
        changes + (others.map { [Comparison.Change(id: "otras", title: texts.others($0.count), amount: $0.amount, difference: $0.difference)] } ?? [])
    }
}

private extension Money {
    var magnitude: Money { Money(minor: abs(minor), currency: currency) }
}

extension String {
    /// Al empezar una frase: «En diciembre».
    var sentence: String { prefix(1).uppercased() + dropFirst() }
    /// En medio de una frase: «del 1 al 21».
    var inner: String { prefix(1).lowercased() + dropFirst() }
}
