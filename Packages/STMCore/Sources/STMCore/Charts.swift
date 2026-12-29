import Foundation

// Cuentas que comparten los gráficos nuevos (GRAFICOS.md del diseño, ORC-531). El dinero va en céntimos; solo el dibujo pasa a
// Double. Cada gráfico separa su cálculo, con sus casos en `testdata/vectors`, de dónde va cada forma (`…Layout`), que se prueba
// sin SwiftUI. Los mismos casos los lee Android.

public enum Charts {
    /// `part` de `total`, de 0 a 100, redondeado hacia abajo: 99,9 % es 99. Sin desbordar con importes enormes. Cero si el total
    /// no es positivo; nunca más de 100 ni menos de 0.
    public static func wholePercent(_ part: Int, of total: Int) -> Int {
        guard total > 0, part > 0 else { return 0 }
        if part >= total { return 100 }
        let product = part.multipliedFullWidth(by: 100)
        return total.dividingFullWidth((high: product.high, low: product.low)).quotient
    }

    /// El orden por nombre de las listas de los gráficos: el de España, como en Android.
    static func ordered(_ lhs: String, _ rhs: String) -> ComparisonResult {
        lhs.compare(rhs, options: [], range: nil, locale: AppRegion.locale)
    }
}

// MARK: - Río · Flujo de caja

/// El río de Flujo de caja (GRAFICOS.md, «Río»): lo que ha entrado, a dónde ha ido y lo que queda, en céntimos y con movimientos
/// reales. Transferencias y excluidos ya no llegan: los quita `BudgetReport`. Cada categoría cuenta lo neto: una de gasto con
/// saldo a favor (un reembolso de más) sale en lo que ha entrado, con su nombre, y una fuente de ingreso que queda en negativo
/// (un ingreso devuelto) sale en lo que ha salido. Así `entered − spent` es siempre lo que entra menos lo gastado en el informe
/// del periodo. Casos en `testdata/vectors/rio.json`.
public struct River: Hashable, Sendable {
    /// Lo que ha entrado por una fuente; `refund` si es una categoría de gasto que ha quedado a favor.
    public struct Inflow: Hashable, Sendable {
        public var name: String
        public var amount: Int
        public var refund: Bool

        public init(name: String, amount: Int, refund: Bool = false) {
            self.name = name
            self.amount = amount
            self.refund = refund
        }
    }

    /// Lo que ha salido por una categoría; `categoryId` nulo es «Sin categoría» o una fuente de ingreso. `returned` si es un
    /// ingreso que ha quedado en negativo.
    public struct Outflow: Hashable, Sendable {
        public var categoryId: UUID?
        public var name: String
        public var amount: Int
        public var returned: Bool

        public init(categoryId: UUID?, name: String, amount: Int, returned: Bool = false) {
            self.categoryId = categoryId
            self.name = name
            self.amount = amount
            self.returned = returned
        }
    }

    public enum Kind: String, Sendable { case expense = "gasto", others = "otros", left = "teQueda" }

    /// Un cauce del dibujo, de arriba abajo.
    public struct Stream: Hashable, Sendable {
        public var name: String
        public var amount: Int
        public var kind: Kind
    }

    /// Más de cinco categorías no caben: las cuatro mayores y «Otros».
    public static let maximum = 5

    /// Lo que ha entrado, de mayor a menor; a igual importe, por nombre. Es la lista de «Entra».
    public let inflows: [Inflow]
    /// Todas las categorías con gasto, de mayor a menor; a igual importe, por nombre. Es la lista de «Sale».
    public let outflows: [Outflow]
    public let entered: Int
    public let spent: Int
    /// Las categorías, con «Otros» si hay más de `maximum`, y «Te queda» al final si sobra algo.
    public let streams: [Stream]

    /// Lo que entra menos lo que sale, si sobra.
    public var left: Int { max(0, entered - spent) }
    /// Lo que sale de más: el hueco de la izquierda y «Te faltan».
    public var short: Int { max(0, spent - entered) }
    public var isEmpty: Bool { entered == 0 && spent == 0 }
    /// «El mayor gasto es Vivienda». Nulo si no ha salido nada.
    public var largest: Outflow? { outflows.first }

    public init(inflows: [Inflow], outflows: [Outflow]) {
        self.inflows = inflows.filter { $0.amount > 0 }.sorted {
            $0.amount != $1.amount ? $0.amount > $1.amount : Charts.ordered($0.name, $1.name) == .orderedAscending
        }
        self.outflows = outflows.filter { $0.amount > 0 }.sorted {
            if $0.amount != $1.amount { return $0.amount > $1.amount }
            let byName = Charts.ordered($0.name, $1.name)
            if byName != .orderedSame { return byName == .orderedAscending }
            return ($0.categoryId?.uuidString ?? "") < ($1.categoryId?.uuidString ?? "")
        }
        entered = self.inflows.reduce(0) { $0 + $1.amount }
        spent = self.outflows.reduce(0) { $0 + $1.amount }
        let main = self.outflows.count > Self.maximum ? Array(self.outflows.prefix(Self.maximum - 1)) : self.outflows
        let rest = self.outflows.dropFirst(main.count).reduce(0) { $0 + $1.amount }
        var streams = main.map { Stream(name: $0.name, amount: $0.amount, kind: .expense) }
        if rest > 0 { streams.append(Stream(name: localized("Otros"), amount: rest, kind: .others)) }
        let left = max(0, entered - spent)
        if left > 0 { streams.append(Stream(name: localized("Te queda"), amount: left, kind: .left)) }
        self.streams = streams
    }

    /// Parte de lo que ha salido, de 0 a 100, redondeada hacia abajo: «54 % del gasto».
    public func percent(_ amount: Int) -> Int { Charts.wholePercent(amount, of: spent) }

    /// Del informe del periodo: lo neto de cada fuente de ingreso y de cada categoría de gasto, con o sin grupo, y lo que no
    /// tiene categoría. Lo que queda del lado contrario cambia de lista.
    public init(report: BudgetReport) {
        let withoutGroup = report.lines.filter { $0.category.budgetGroup == nil }
        // `uncategorized` junta lo que no tiene categoría con las categorías sin grupo: aquí van aparte.
        let loose = report.uncategorized.minor - withoutGroup.reduce(0) { $0 + $1.spent.minor }
        let lines = report.lines
        var inflows = report.incomeTotals.filter { $0.amount.minor > 0 }.map { Inflow(name: $0.title, amount: $0.amount.minor) }
        inflows += lines.filter { $0.spent.minor < 0 }.map { Inflow(name: $0.category.name, amount: -$0.spent.minor, refund: true) }
        var outflows = lines.filter { $0.spent.minor > 0 }.map {
            Outflow(categoryId: $0.category.id, name: $0.category.name, amount: $0.spent.minor)
        }
        if loose > 0 { outflows.append(Outflow(categoryId: nil, name: localized("Sin categoría"), amount: loose)) }
        outflows += report.incomeTotals.filter { $0.amount.minor < 0 }.map {
            Outflow(categoryId: nil, name: $0.title, amount: -$0.amount.minor, returned: true)
        }
        self.init(inflows: inflows, outflows: outflows)
    }
}

/// Dónde va cada parte del río para un tamaño dado, en puntos (mismas medidas que en Android): el ancho de cada cauce es su
/// importe, con un mínimo de `minimumStream`; a la derecha, cada cauce acaba en un hueco de al menos `room` para su rótulo.
/// `labels` es el ancho que se deja para ellos; con la letra grande, ninguno (−8). Si sale más de lo que entra, la barra de la
/// izquierda se llena hasta lo que ha entrado y el resto queda hueco.
public struct RiverLayout: Sendable {
    public struct Trace: Sendable {
        public var stream: River.Stream
        /// Centro y grosor a la izquierda, donde sale de la barra.
        public var y0: Double
        public var thickness: Double
        /// Centro a la derecha, en su hueco.
        public var y1: Double
        /// Puntos que bajan por él: de 2 en adelante, más cuanto más dinero.
        public var drops: Int
        public var dropRadius: Double

        /// Grosor que se pinta: nunca menos de `minimumStream`.
        public var painted: Double { max(thickness, RiverLayout.minimumStream) }
        /// Alto de la marca del final.
        public var cap: Double { max(4, thickness) }
    }

    public static let minimumStream = 1.5
    public static let room = 40.0
    public static let gap = 8.0
    /// Puntos de todo el río: con 2.150 €, uno por cada 17 €, como en el diseño.
    public static let drops = 126.0

    public let width: Double
    public let height: Double
    /// Donde empieza la barra de la izquierda y lo que mide entera (lo que ha entrado más lo que falta).
    public let mouth: Double
    public let mouthHeight: Double
    /// De la barra, lo que está lleno: lo que ha entrado.
    public let filled: Double
    public let isShort: Bool
    /// x donde sale el agua, donde llega y donde acaba cada cauce.
    public let xa = 10.0
    public let xb: Double
    public let xEnd: Double
    public let traces: [Trace]

    public init(river: River, width: Double, height: Double, labels: Double) {
        self.width = width
        self.height = height
        let reserved = max(labels, -8)
        xEnd = width - reserved - 14
        xb = xEnd - 4
        let values = river.streams.map { Double($0.amount) }
        let total = values.reduce(0, +)
        var k = total > 0 ? (height - 8) / total : 0
        if total > 0 {
            for _ in 0..<30 {
                let extra = values.reduce(0) { $0 + max(0, Self.room - $1 * k) }
                k = max(0, (height - extra - Double(values.count - 1) * Self.gap) / total)
            }
        }
        mouth = (height - total * k) / 2
        mouthHeight = total * k
        isShort = river.short > 0
        filled = (isShort ? Double(river.entered) : total) * k
        var a = mouth, b = 0.0
        traces = river.streams.map { stream in
            let g = Double(stream.amount) * k
            let room = max(g, Self.room)
            let trace = Trace(stream: stream, y0: a + g / 2, thickness: g, y1: b + room / 2,
                              drops: max(2, Int((Double(stream.amount) * Self.drops / max(total, 1)).rounded())),
                              dropRadius: min(4.5, max(2, g * 0.3)))
            a += g
            b += room + Self.gap
            return trace
        }
    }

    /// El cauce más cercano a un punto tocado: el que pasa por esa altura en esa x.
    public func touched(x: Double, y: Double) -> Int? {
        guard !traces.isEmpty else { return nil }
        let s = min(1, max(0, (x - xa) / (xb - xa)))
        let smooth = s * s * (3 - 2 * s)
        return traces.indices.min { abs(y - Self.center(traces[$0], smooth)) < abs(y - Self.center(traces[$1], smooth)) }
    }

    /// Altura del centro de un cauce en la parte `smooth` (0 a 1, ya suavizada) de su recorrido.
    public static func center(_ trace: Trace, _ smooth: Double) -> Double { trace.y0 + (trace.y1 - trace.y0) * smooth }
}

// MARK: - Escalera · Presupuesto

/// La escalera de Presupuesto (GRAFICOS.md, «Escalera»): de los ingresos con los que se calcula «Te queda» a lo que queda, en
/// céntimos. La primera barra son esos ingresos (`BudgetReport.base`: los previstos o, si no hay, los cobrados), después los tres
/// gastos mayores y «Otros», y al final «Te queda» = ingresos − gastado (decisión del dueño del 28-dic). Las categorías de Ahorro
/// cuentan como gasto; transferencias y excluidos, no. «Otros» es todo lo demás que se ha gastado, neto: con un reembolso que
/// deja una categoría a favor puede quedar en negativo y entonces sube. Casos en `testdata/vectors/escalera.json`.
public struct Stairs: Hashable, Sendable {
    public enum Kind: String, Sendable { case income = "ingresos", expense = "gasto", others = "otros", left = "teQueda" }

    /// Una barra; `amount` positivo baja (o sube, si es de ingresos o «Te queda»). «Otros» en negativo sube.
    public struct Bar: Hashable, Sendable {
        public var name: String
        public var amount: Int
        public var kind: Kind
    }

    public static let largest = 3

    public let income: Int
    public let spent: Int
    /// Los gastos con algo, de mayor a menor; a igual importe, por nombre.
    public let top: [River.Outflow]
    public let bars: [Bar]

    /// Ingresos − gastado: negativo si sale más de lo que entra («Te faltan»).
    public var left: Int { income - spent }
    /// Sin ingresos no hay dibujo: se pide el primero.
    public var isEmpty: Bool { income <= 0 }

    public init(income: Int, outflows: [River.Outflow], spent: Int) {
        self.income = income
        self.spent = spent
        top = Array(River(inflows: [], outflows: outflows).outflows.prefix(Self.largest))
        let others = spent - top.reduce(0) { $0 + $1.amount }
        var bars = [Bar(name: localized("Ingresos"), amount: income, kind: .income)]
        bars += top.map { Bar(name: $0.name, amount: $0.amount, kind: .expense) }
        if others != 0 { bars.append(Bar(name: localized("Otros"), amount: others, kind: .others)) }
        let left = income - spent
        bars.append(Bar(name: left < 0 ? localized("Te faltan") : localized("Te queda"), amount: left, kind: .left))
        self.bars = bars
    }

    /// Del informe del periodo, con las mismas cifras que «Tus cifras».
    public init(report: BudgetReport) {
        let withoutGroup = report.lines.filter { $0.category.budgetGroup == nil }
        let loose = report.uncategorized.minor - withoutGroup.reduce(0) { $0 + $1.spent.minor }
        var outflows = report.lines.map { River.Outflow(categoryId: $0.category.id, name: $0.category.name, amount: $0.spent.minor) }
        if loose > 0 { outflows.append(River.Outflow(categoryId: nil, name: localized("Sin categoría"), amount: loose)) }
        self.init(income: report.base.minor, outflows: outflows, spent: report.totalSpent.minor)
    }
}

/// Dónde va cada barra para un tamaño dado, en puntos: todas a la misma escala; si algo baja de cero, una raya marca el cero y
/// el dibujo deja sitio debajo. Con `large` (letra grande), sin sitio para cifras ni nombres.
///
/// Cada cifra mide `figureWidths` de ancho (una por barra; si faltan, lo que mide su franja) por `figureHeight`. Va centrada
/// encima de su barra sin salirse del dibujo (`figureCenter`); si así pisa otra barra, sube hasta quedar `figureGap` por encima,
/// y si pisa otra cifra, sube por encima de ella. Si las cifras no caben arriba, se deja más sitio libre (`topRoom`) y la escala
/// baja. Regla y casos en `testdata/vectors/escalera.json` («cifras»), con Android.
public struct StairsLayout: Sendable {
    public struct Piece: Sendable {
        public var bar: Stairs.Bar
        /// Centro de la barra.
        public var x: Double
        public var top: Double
        public var height: Double
        /// Donde acaba el nivel tras esta barra: de ahí sale la raya a la siguiente.
        public var end: Double
        /// Largo de esa raya; cero en la última.
        public var link: Double
        /// Arriba de su cifra, ya por encima de las barras y cifras que pisaría.
        public var figure: Double
        /// Centro de su cifra, dentro del dibujo.
        public var figureX: Double

        /// Lo que se pinta: nunca menos de `minimum`.
        public var painted: Double { max(height, StairsLayout.minimum) }
    }

    public static let minimum = 3.0
    /// Lo alto de una cifra con la letra normal, y lo que queda entre ella y la barra de debajo.
    public static let figureHeight = 16.0
    public static let figureGap = 3.0
    /// Lo más ancho que es un nombre, y lo que queda entre uno y el de al lado.
    public static let nameMaximum = 80.0
    public static let betweenNames = 2.0
    /// Lo más que encoge la letra de un nombre antes de cortarse con «…».
    public static let nameShrink = 0.9

    /// A qué parte de su tamaño va la letra de un nombre que mide `width` en una caja de `box`: entero si cabe; si no, lo justo
    /// para caber, pero no menos de `nameShrink` (ahí se corta con «…»). Es lo que hace `minimumScaleFactor(nameShrink)` en la
    /// app; como `escalaDelNombre` de Android.
    public static func nameScale(width: Double, box: Double) -> Double { width <= box ? 1 : max(nameShrink, box / width) }

    public let width: Double
    public let height: Double
    public let step: Double
    public let barWidth: Double
    public let base: Double
    /// Lo que se deja libre encima de la barra más alta: lo de siempre, o más si las cifras no caben.
    public let topRoom: Double
    /// Altura de la línea de cero; nula si nada baja de ella.
    public let zero: Double?
    public let pieces: [Piece]
    /// Si las barras son estrechas: la primera dice «Entra» en vez de «Ingresos», y la última, «Queda» o «Faltan».
    public let isNarrow: Bool
    /// Lo ancho de cada cifra.
    public let figureWidths: [Double]
    /// Lo alto de las cifras.
    public let figureHeight: Double
    /// Lo ancho del nombre de cada barra: nunca más que su franja, con `betweenNames` hasta la de al lado.
    public var nameWidth: Double { min(Self.nameMaximum, step - Self.betweenNames) }

    /// Dónde va el centro de la cifra de una barra centrada en `x` y de `figureWidth`: encima de su barra, sin salirse del dibujo
    /// ni por la izquierda ni por la derecha. Si la cifra es más ancha que el dibujo, centrada.
    public func figureCenter(x: Double, figureWidth: Double) -> Double {
        Self.figureCenter(x: x, figureWidth: figureWidth, width: width)
    }

    fileprivate static func figureCenter(x: Double, figureWidth: Double, width: Double) -> Double {
        guard figureWidth < width else { return width / 2 }
        return min(max(x, figureWidth / 2), width - figureWidth / 2)
    }

    public init(stairs: Stairs, width: Double, height: Double, large: Bool,
                figureWidths: [Double] = [], figureHeight: Double = StairsLayout.figureHeight) {
        self.width = width
        self.height = height
        self.figureHeight = figureHeight
        let bars = stairs.bars
        let step = width / Double(max(1, bars.count)), barWidth = min(84, step * 0.74)
        self.step = step
        self.barWidth = barWidth
        let base = height - (large ? 4 : 24)
        self.base = base
        isNarrow = step < 54
        let widths = bars.indices.map { i in i < figureWidths.count ? figureWidths[i] : step }
        self.figureWidths = widths

        let box = StairsBox(width: width, step: step, barWidth: barWidth, base: base, figureWidths: widths, figureHeight: figureHeight)
        var free = large ? 4.0 : (step < 66 ? 38.0 : 22.0)
        var placed = box.place(bars, free: free)
        // Si alguna cifra se sale por arriba, más sitio libre; con la escala más baja vuelven a bajar, así que se repite.
        var turns = 0
        while !large && turns < 20 {
            turns += 1
            let excess = -(placed.pieces.map(\.figure).min() ?? 0)
            if excess <= 1e-9 || free + excess >= base { break }
            free += excess
            placed = box.place(bars, free: free)
        }
        topRoom = free
        zero = placed.zero
        pieces = placed.pieces
    }

    /// La barra de esa x: cada una tiene su franja.
    public func touched(x: Double) -> Int? {
        guard !pieces.isEmpty, x >= 0, x <= width else { return nil }
        return min(pieces.count - 1, max(0, Int(x / step)))
    }
}

/// Medidas fijas de una escalera mientras se tantea cuánto sitio libre (`free`) hace falta arriba.
private struct StairsBox {
    let width: Double
    let step: Double
    let barWidth: Double
    let base: Double
    let figureWidths: [Double]
    let figureHeight: Double

    /// La línea de cero y las piezas, dejando `free` encima de la barra más alta.
    func place(_ bars: [Stairs.Bar], free: Double) -> (zero: Double?, pieces: [StairsLayout.Piece]) {
        var level = 0, lowest = 0, highest = 0
        for bar in bars {
            level = bar.kind == .income || bar.kind == .left ? bar.amount : level - bar.amount
            lowest = min(lowest, level)
            highest = max(highest, level)
        }
        let below = -Double(lowest)
        let topValue = Double(highest)
        let k = topValue + below > 0 ? (base - free) / (topValue + below) : 0
        let y0 = base - below * k
        var n = 0.0
        let raw: [StairsLayout.Piece] = bars.enumerated().map { i, bar in
            let h = Double(abs(bar.amount)) * k
            let top: Double
            switch bar.kind {
            case .income, .left:
                top = y0 - Double(max(bar.amount, 0)) * k
                n = Double(bar.amount) * k
            default:
                if bar.amount >= 0 {
                    top = y0 - n
                    n -= h
                } else {
                    n += h
                    top = y0 - n
                }
            }
            let x = step * (Double(i) + 0.5)
            let figureX = StairsLayout.figureCenter(x: x, figureWidth: figureWidths[i], width: width)
            return StairsLayout.Piece(bar: bar, x: x, top: top, height: h, end: y0 - n,
                                      link: i < bars.count - 1 ? step - barWidth - 4 : 0,
                                      figure: top - StairsLayout.figureGap - figureHeight, figureX: figureX)
        }
        return (below > 0 ? y0 : nil, withFigures(raw))
    }

    /// Sube cada cifra lo justo para no pisar ninguna barra ni ninguna otra cifra.
    private func withFigures(_ pieces: [StairsLayout.Piece]) -> [StairsLayout.Piece] {
        func overlaps(_ a1: Double, _ a2: Double, _ b1: Double, _ b2: Double) -> Bool { min(a2, b2) - max(a1, b1) > 1e-9 }
        let left = pieces.indices.map { pieces[$0].figureX - figureWidths[$0] / 2 }
        let right = pieces.indices.map { pieces[$0].figureX + figureWidths[$0] / 2 }
        // Primero, por encima de toda barra que pisaría (la suya ya lo está).
        var y = pieces.indices.map { i in
            pieces.indices.filter { j in overlaps(left[i], right[i], pieces[j].x - barWidth / 2, pieces[j].x + barWidth / 2) }
                .reduce(pieces[i].figure) { min($0, pieces[$1].top - StairsLayout.figureGap - figureHeight) }
        }
        // Después, por orden: las que no han subido antes que las que sí; de abajo arriba; a igual altura, la de la derecha
        // antes. Cada una sube por encima de las ya puestas que pisa.
        let order = pieces.indices.sorted { a, b in
            let ra = y[a] < pieces[a].figure, rb = y[b] < pieces[b].figure
            if ra != rb { return !ra }
            if y[a] != y[b] { return y[a] > y[b] }
            return a > b
        }
        var placed: [Int] = []
        for i in order {
            while let hit = placed.first(where: { j in
                overlaps(left[i], right[i], left[j], right[j]) && overlaps(y[i], y[i] + figureHeight, y[j], y[j] + figureHeight)
            }) {
                y[i] = y[hit] - figureHeight
            }
            placed.append(i)
        }
        return pieces.indices.map { i in
            var piece = pieces[i]
            piece.figure = y[i]
            return piece
        }
    }
}

// MARK: - Monedas · una meta

/// Las monedas de una meta (GRAFICOS.md, «Monedas»), en céntimos. Siempre cien: cada una es el 1 % del objetivo y vale
/// objetivo ÷ 100, redondeado hacia abajo al céntimo. Las llenas son el porcentaje de lo ahorrado (lo que había al empezar más los
/// aportes), redondeado hacia abajo y nunca más de cien. Se llenan de abajo arriba y de izquierda a derecha. El saldo de la cuenta
/// asociada no cuenta. Casos en `testdata/vectors/monedas.json`.
public struct GoalCoins: Hashable, Sendable {
    public static let total = 100
    public static let perRow = 10

    public let target: Int
    public let saved: Int
    /// De 0 a `total`.
    public let filled: Int
    /// Lo que vale cada moneda: «Cada moneda son 12,00 €».
    public let coinValue: Int
    public let missing: Int
    public let isReached: Bool
    /// El día del aporte con el que llegó al objetivo, si sigue ahí. Si una retirada la dejó por debajo, cuenta la última vez que
    /// volvió a llegar. Nulo si no ha llegado o si ya bastaba con lo que había al empezar.
    public let reachedOn: CalendarDay?

    public init(target: Int, starting: Int, contributions: [(amount: Int, day: CalendarDay)]) {
        self.target = target
        saved = starting + contributions.reduce(0) { $0 + $1.amount }
        filled = Charts.wholePercent(saved, of: target)
        coinValue = max(0, target / Self.total)
        missing = max(0, target - saved)
        isReached = target > 0 && saved >= target
        var reachedOn: CalendarDay?
        if isReached {
            var sum = starting
            // Estable: a igual día, en el orden en que llegan.
            for item in contributions.enumerated().sorted(by: { ($0.element.day, $0.offset) < ($1.element.day, $1.offset) }) {
                let before = sum
                sum += item.element.amount
                if before < target && sum >= target { reachedOn = item.element.day }
                if sum < target { reachedOn = nil }
            }
        }
        self.reachedOn = reachedOn
    }

    public init(goal: Goal, contributions: [GoalContribution]) {
        self.init(target: goal.target.minor, starting: goal.starting.minor,
                  contributions: contributions.filter { $0.goalId == goal.id }.map { ($0.amount.minor, $0.madeOn) })
    }

    /// Si la moneda `index` (de 0 a 99) está llena.
    public func isFilled(_ index: Int) -> Bool { index < filled }

    /// Columna (de izquierda a derecha) y fila (de abajo arriba) de la moneda `index`.
    public static func place(_ index: Int) -> (column: Int, row: Int) { (index % perRow, index / perRow) }
}
