import Foundation

// MARK: - Mes en puntos · Informes, vista «Por día»

/// El gasto de cada día de un mes del hogar (GRAFICOS.md, «Mes en puntos»), en céntimos. Cuenta como Informes
/// (`SpendingReport`): sin transferencias ni excluidos, y un reembolso resta en su día. `notCounted` es la categoría que no
/// cuenta («No cuenta»; al abrirlo, Vivienda). Si el mes es el de `today`, solo cuenta hasta hoy y los días que faltan van vacíos.
/// El mes empieza el `monthStartDay` del hogar. Casos en `testdata/vectors/mes_en_puntos.json`.
public struct MonthDots: Hashable, Sendable {
    /// Un día: lo gastado (cero o negativo, sin punto), si aún no ha llegado y si es hoy.
    public struct Day: Hashable, Sendable {
        public var date: CalendarDay
        public var amount: Int
        public var isFuture: Bool
        public var isToday: Bool
    }

    /// Por qué no hay ningún punto: no hay ningún gasto, solo los hay de la categoría que no cuenta, o lo devuelto deja cada día
    /// a cero o a favor. Cada uno se dice distinto: «no tiene gastos» solo es verdad en el primero.
    public enum Emptiness: String, Sendable { case nothing, notCounted, refunds }

    /// Uno de los días de más gasto, con la categoría que más pesa ese día.
    public struct High: Hashable, Sendable {
        public var date: CalendarDay
        public var amount: Int
        public var category: String?
    }

    public static let highest = 3

    public let month: MonthKey
    public let notCounted: UUID?
    public let range: ClosedRange<CalendarDay>
    public let days: [Day]
    /// Lo gastado en el mes, neto, sin `notCounted`.
    public let total: Int
    /// Lo del día de más gasto; cero si no hay ninguno con algo.
    public let top: Int
    /// Los días de más gasto, de mayor a menor; a igual importe, el primero.
    public let highs: [High]
    /// La columna del primer día: 0 el lunes, 6 el domingo.
    public let firstColumn: Int
    public let emptiness: Emptiness?
    /// El mes ya ha acabado: lo que se dice va en pasado.
    public let isPast: Bool

    /// Filas de la cuadrícula: de 4 a 6.
    public var rows: Int { (firstColumn + days.count + 6) / 7 }
    /// Sin un solo día con gasto: el mes con sus días vacíos y 0,00 €.
    public var isEmpty: Bool { top <= 0 }

    public init(movements: [Movement], categories: [BudgetCategory], month: MonthKey, today: CalendarDay,
                notCounted: UUID? = nil, monthStartDay: Int = 1) {
        self.month = month
        self.notCounted = notCounted
        range = month.period(startDay: monthStartDay)
        firstColumn = range.lowerBound.weekdayIndex
        isPast = today > range.upperBound
        let until = range.contains(today) ? today : range.upperBound
        let counted: ClosedRange<CalendarDay>? = today < range.lowerBound ? nil : range.lowerBound...until
        func report(_ range: ClosedRange<CalendarDay>, only: UUID? = nil) -> SpendingReport {
            SpendingReport(movements: movements, categories: categories, range: range, kind: .expense,
                           categoryIds: only.map { [$0] } ?? [], monthStartDay: monthStartDay)
        }
        let all = counted.map { report($0) }
        let out = counted.flatMap { range in notCounted.map { report(range, only: $0) } }
        let count = range.lowerBound.days(until: range.upperBound) + 1
        let start = range.lowerBound
        days = (0..<count).map { i in
            let date = start.adding(days: i)
            let amount = (all?.byDay[date]?.minor ?? 0) - (out?.byDay[date]?.minor ?? 0)
            return Day(date: date, amount: amount, isFuture: date > today, isToday: date == today)
        }
        total = (all?.total.minor ?? 0) - (out?.total.minor ?? 0)
        let top = max(0, days.map(\.amount).max() ?? 0)
        self.top = top
        // Una fila de una categoría es que tiene algún movimiento, aunque sume cero o quede a favor.
        let counts = (all?.byCategory ?? []).contains { $0.id != notCounted?.uuidString }
        let removed = !(out?.byCategory ?? []).isEmpty
        emptiness = top > 0 ? nil : counts ? .refunds : removed ? .notCounted : .nothing
        highs = days.filter { $0.amount > 0 }
            .sorted { $0.amount != $1.amount ? $0.amount > $1.amount : $0.date < $1.date }
            .prefix(Self.highest)
            .map { day in
                let category = report(day.date...day.date).byCategory.first {
                    $0.id != notCounted?.uuidString && $0.amount.minor > 0
                }
                return High(date: day.date, amount: day.amount, category: category?.title)
            }
    }

    /// La parte del radio mayor que lleva `day`: el área es lo gastado, así que es la raíz. Cero si no tiene gasto.
    public func radius(_ day: Day) -> Double {
        day.amount <= 0 || top <= 0 ? 0 : (Double(day.amount) / Double(top)).squareRoot()
    }

    /// Lo que no cuenta al abrirlo por primera vez: la categoría de gasto «Vivienda», si el hogar la tiene (el alquiler, en un
    /// solo día, dejaría los demás en puntos mínimos). Después manda lo que elija cada uno en «No cuenta».
    public static func notCountedAtFirst(_ categories: [BudgetCategory]) -> UUID? {
        categories.first {
            $0.kind == .expense && $0.name.trimmingCharacters(in: .whitespaces).caseInsensitiveCompare("Vivienda") == .orderedSame
        }?.id
    }
}

/// Dónde va cada día en un dibujo de `width` × `height`: siete columnas, de lunes a domingo, bajo una fila de 22 con las
/// iniciales. El círculo de fondo tiene el radio que cabe; el punto, ese radio por `MonthDots.radius`, con un mínimo de 4 (8 de
/// diámetro). Si el punto es pequeño, baja al fondo del círculo y deja ver el número. Con la letra `large`, el número va encima
/// del círculo y el punto se queda en su centro.
public struct MonthDotsLayout: Sendable {
    public struct Piece: Sendable {
        public var day: MonthDots.Day
        public var column: Int
        public var row: Int
        public var x: Double
        public var y: Double
        public var radius: Double
        public var dotY: Double

        public var isSmall: Bool { radius > 0 && radius <= MonthDotsLayout.small }
        /// El número va sobre el punto solo si el punto es grande.
        public var numberInside: Bool { radius > MonthDotsLayout.small }
    }

    public static let header = 22.0
    public static let minimum = 4.0
    public static let small = 8.5

    public let dots: MonthDots
    public let width: Double
    public let height: Double
    public let columnWidth: Double
    public let rowHeight: Double
    /// El radio del círculo de fondo.
    public let background: Double
    public let pieces: [Piece]

    public init(dots: MonthDots, width: Double, height: Double, large: Bool) {
        self.dots = dots
        self.width = width
        self.height = height
        let columnWidth = width / 7
        let rowHeight = (height - Self.header) / Double(dots.rows)
        let background = min(min(columnWidth, large ? rowHeight - 24 : rowHeight), 60) / 2 - 1.5
        self.columnWidth = columnWidth
        self.rowHeight = rowHeight
        self.background = background
        pieces = dots.days.enumerated().map { i, day in
            let c = i + dots.firstColumn
            let x = columnWidth * (Double(c % 7) + 0.5)
            let y = Self.header + rowHeight * (Double(c / 7) + 0.5) + (large ? 11 : 0)
            let part = dots.radius(day)
            let r = part > 0 ? max(Self.minimum, background * part) : 0
            let small = !large && r > 0 && r <= Self.small
            return Piece(day: day, column: c % 7, row: c / 7, x: x, y: y, radius: r, dotY: small ? y + background - r - 3 : y)
        }
    }

    /// El día que hay bajo `x`, `y`, o nulo si es un hueco de la cuadrícula.
    public func touched(x: Double, y: Double) -> Int? {
        guard y >= Self.header, x >= 0, x < width else { return nil }
        let index = Int((y - Self.header) / rowHeight) * 7 + Int(x / columnWidth) - dots.firstColumn
        return dots.days.indices.contains(index) ? index : nil
    }
}

// MARK: - Órbita · Pagos, vista «Próximos»

/// Lo que vas a pagar en los próximos `window` días (GRAFICOS.md, «Órbita»), en céntimos: pagos fijos, cargos de tarjeta y
/// aportaciones automáticas. Fuera quedan los ingresos y lo ya pagado. Lo vencido no tiene distancia: va el primero en la lista y
/// no suma en el total (diseño). Se dibujan los `drawnCount` primeros; la lista los tiene todos y el total los suma todos.
/// `later` es lo que viene más tarde, hasta un año: de ahí sale el `next`. Casos en `testdata/vectors/orbita.json`.
public struct PaymentOrbit: Hashable, Sendable {
    public enum Source: String, Hashable, Sendable { case fixed = "fijo", card = "tarjeta", investment = "inversion" }

    /// Un cargo previsto. `amount` con signo: negativo si sale dinero. `overdue`: su día pasó y sigue sin pagar. `scheduled` es
    /// el cargo del pago fijo del que sale, para marcarlo como pagado desde la lista; `isEstimate`, un cargo de tarjeta con el
    /// extracto abierto.
    public struct Entry: Hashable, Sendable {
        public var name: String
        public var amount: Int
        public var day: CalendarDay
        public var source: Source
        public var isPaid: Bool
        public var isOverdue: Bool
        public var isEstimate: Bool
        public var scheduled: ScheduledPayment?
        public var calendar: CalendarPayment?

        public init(name: String, amount: Int, day: CalendarDay, source: Source, isPaid: Bool = false, isOverdue: Bool = false,
                    isEstimate: Bool = false, scheduled: ScheduledPayment? = nil, calendar: CalendarPayment? = nil) {
            self.name = name
            self.amount = amount
            self.day = day
            self.source = source
            self.isPaid = isPaid
            self.isOverdue = isOverdue
            self.isEstimate = isEstimate
            self.scheduled = scheduled
            self.calendar = calendar
        }
    }

    /// Un pago de la órbita: lo que sale, en positivo, y a cuántos días está (nulo si está vencido).
    public struct Payment: Hashable, Sendable {
        public var entry: Entry
        public var amount: Int
        public var days: Int?

        public var name: String { entry.name }
        public var day: CalendarDay { entry.day }
        public var isOverdue: Bool { days == nil }
    }

    public static let window = 14
    public static let drawnCount = 6

    public let today: CalendarDay
    /// Primero lo vencido, por día; después lo que viene, por día, de mayor a menor y por nombre.
    public let list: [Payment]
    /// Si no hay nada en el plazo, el primer pago después y hasta dentro de un año. Nulo si hay algo en el plazo.
    public let next: Payment?

    /// Lo que viene, sin lo vencido.
    public var upcoming: [Payment] { list.filter { !$0.isOverdue } }
    /// Los que salen en el dibujo: los primeros de `upcoming`, los mismos y en el mismo orden que en la lista.
    public var drawn: [Payment] { Array(upcoming.prefix(Self.drawnCount)) }
    /// Lo que suman los próximos, dibujados o no.
    public var total: Int { upcoming.reduce(0) { $0 + $1.amount } }
    public var isEmpty: Bool { upcoming.isEmpty }

    public init(entries: [Entry], today: CalendarDay, later: [Entry] = []) {
        self.today = today
        let until = today.adding(days: Self.window)
        let yearLater = today.adding(months: 12)
        func payment(_ entry: Entry) -> Payment {
            Payment(entry: entry, amount: -entry.amount, days: entry.isOverdue ? nil : today.days(until: entry.day))
        }
        func ordered(_ a: Payment, _ b: Payment) -> Bool {
            if a.isOverdue != b.isOverdue { return a.isOverdue }
            if a.day != b.day { return a.day < b.day }
            if a.amount != b.amount { return a.amount > b.amount }
            return Charts.ordered(a.name, b.name) == .orderedAscending
        }
        list = entries.filter { $0.amount < 0 && !$0.isPaid && ($0.isOverdue || (today...until).contains($0.day)) }
            .map(payment).sorted(by: ordered)
        next = list.contains { !$0.isOverdue } ? nil : later
            .filter { $0.amount < 0 && !$0.isPaid && !$0.isOverdue && $0.day > until && $0.day <= yearLater }
            .map(payment).sorted(by: ordered).first
    }

    /// De lo que ya sabe Pagos: lo vencido y los cargos de los pagos fijos (`schedule`), y los cargos de tarjeta y las
    /// aportaciones de los planes de inversión (`calendar`, sin sus pagos fijos, que ya trae `schedule`). Para el siguiente, el
    /// día del próximo pago fijo con todos los de ese día, y lo de `calendar` hasta dentro de un año.
    public init(schedule: PaymentSchedule, calendar: PaymentCalendar, today: CalendarDay) {
        let until = today.adding(days: Self.window)
        func fixed(_ payment: ScheduledPayment, overdue: Bool = false) -> Entry {
            Entry(name: payment.series.trimmedName, amount: payment.amount.minor, day: payment.due, source: .fixed,
                  isOverdue: overdue, scheduled: payment)
        }
        func other(_ payment: CalendarPayment) -> Entry {
            Entry(name: payment.title, amount: payment.amount.minor, day: payment.day,
                  source: payment.source == .investment ? .investment : .card, isEstimate: payment.isEstimate, calendar: payment)
        }
        var others = calendar
        others.series = []
        let overdue = schedule.overdue.map { fixed($0, overdue: true) }
        let open = schedule.payments(from: today, through: until).filter { $0.isExpense && $0.isOpen }.map { fixed($0) }
        let nextFixed = schedule.next.map { next in
            schedule.payments(from: next.due, through: next.due).filter { $0.isExpense && $0.isOpen }.map { fixed($0) }
        } ?? []
        let later = others.payments(from: until.adding(days: 1), through: today.adding(months: 12)).map(other)
        self.init(entries: overdue + open + others.payments(from: today, through: until).map(other), today: today,
                  later: nextFixed + later)
    }
}

/// Dónde va cada pago en un dibujo de `width` × `height`: «Hoy» en el centro y dos aros, a 7 y a 14 días. La distancia al centro
/// son los días que faltan; el área, el importe, con 10 de diámetro como mínimo. El ángulo no significa nada: reparte los pagos a
/// partes iguales, sin ninguno arriba del todo (ahí van los rótulos de los aros), y dos seguidos quedan lejos. Ningún pago pisa
/// «Hoy» ni a otro pago, y ningún rótulo tapa «Hoy»: si a su distancia chocan, el pago se aparta hacia fuera, sin pasar del aro de
/// `PaymentOrbit.window` días; antes de apartarlo se prueba con el rótulo encima. Un pago que vence antes nunca queda más lejos
/// que uno que vence después. Si no caben, encogen todos los círculos a la vez, hasta el mínimo. Como `OrbitaDibujo` de Android.
public struct PaymentOrbitLayout: Sendable {
    public struct Piece: Sendable {
        public var payment: PaymentOrbit.Payment
        public var angle: Double
        public var distance: Double
        public var x: Double
        public var y: Double
        public var radius: Double
        /// Su rótulo va encima: abajo no cabe, o tapa «Hoy» y encima no.
        public var labelAbove: Bool
    }

    /// Un rectángulo: de `x1`, `y1` a `x2`, `y2`.
    public struct Box: Sendable { public var x1, y1, x2, y2: Double }

    public static let minimum = 5.0
    public static let label = 32.0
    /// Lo que queda entre un pago y lo que tiene al lado: «Hoy», otro pago o su rótulo.
    public static let gap = 2.0
    /// Lo más ancho que es un rótulo: el nombre largo se corta.
    public static let maxLabelWidth = 120.0
    /// Medio dedo: un pago pequeño también se puede tocar.
    public static let touch = 22.0

    public let width: Double
    public let height: Double
    public let cx: Double
    public let cy: Double
    public let r1: Double
    /// El círculo de «Hoy».
    public let center: Double
    public let large: Bool
    public private(set) var pieces: [Piece] = []

    public init(orbit: PaymentOrbit, width: Double, height: Double, large: Bool) {
        self.width = width
        self.height = height
        self.large = large
        cx = width / 2
        cy = height / 2 - (large || orbit.isEmpty ? 0 : 8)
        r1 = min(width, height) / 2 - 20
        center = large ? 24.0 : 19.0
        let payments = orbit.drawn
        let biggest = payments.map(\.amount).max() ?? 1
        var k = r1 * 0.235 / Double(max(biggest, 1)).squareRoot()
        var placed = Self.place(payments, k: k, layout: self)
        // Si alguno no cabe sin pisar, encogen todos a la vez, hasta que quepan o todos estén en el mínimo.
        while !placed.fits, payments.contains(where: { Double($0.amount).squareRoot() * k > Self.minimum }) {
            k *= 0.9
            placed = Self.place(payments, k: k, layout: self)
        }
        pieces = placed.pieces
    }

    /// Los pagos con radio `√importe × k`, por orden, y si todos han cabido sin pisar nada.
    private static func place(_ payments: [PaymentOrbit.Payment], k: Double, layout: PaymentOrbitLayout) -> (pieces: [Piece], fits: Bool) {
        var placed: [Piece] = []
        var fits = true
        let limit = layout.ring(PaymentOrbit.window)
        for (i, payment) in payments.enumerated() {
            let angle = angle(i, payments.count)
            let r = max(minimum, Double(payment.amount).squareRoot() * k)
            let width = labelWidth(payment)
            // El rótulo va debajo, como en el diseño; encima si abajo no cabe o si abajo tapa «Hoy» y encima no.
            func at(_ d: Double) -> Piece {
                let x = layout.cx + cos(angle) * d, y = layout.cy - sin(angle) * d
                var piece = Piece(payment: payment, angle: angle, distance: d, x: x, y: y, radius: r,
                                  labelAbove: y + r + gap + label > layout.height)
                if !layout.large, !piece.labelAbove, layout.labelCoversToday(piece, width: width), y - r - gap - label >= 0 {
                    var above = piece
                    above.labelAbove = true
                    if !layout.labelCoversToday(above, width: width) { piece = above }
                }
                return piece
            }
            func hits(_ p: Piece) -> Bool {
                (!layout.large && layout.labelCoversToday(p, width: width)) || layout.coversRingLabel(p)
                    || placed.contains { ((p.x - $0.x) * (p.x - $0.x) + (p.y - $0.y) * (p.y - $0.y)).squareRoot() < p.radius + $0.radius + gap }
            }
            // Nunca más cerca que uno que vence antes.
            let earlier = placed.filter { ($0.payment.days ?? 0) < (payment.days ?? 0) }.map(\.distance).max() ?? 0
            var d = max(layout.ring(payment.days ?? 0), layout.center + r + gap, earlier)
            while d < limit && hits(at(d)) { d += 1 }
            let piece = at(min(d, limit))
            if hits(piece) || d > limit { fits = false }
            placed.append(piece)
        }
        return (placed, fits)
    }

    /// El rectángulo del rótulo de `piece`, de `width`, debajo o encima del pago.
    public func labelRect(_ piece: Piece, width: Double) -> Box {
        let top = piece.labelAbove ? piece.y - piece.radius - Self.gap - Self.label : piece.y + piece.radius + Self.gap
        return Box(x1: piece.x - width / 2, y1: top, x2: piece.x + width / 2, y2: top + Self.label)
    }

    /// Si el rótulo de `piece`, de `width`, pisa el círculo de «Hoy».
    public func labelCoversToday(_ piece: Piece, width: Double) -> Bool {
        let rect = labelRect(piece, width: width)
        let nx = min(max(cx, rect.x1), rect.x2), ny = min(max(cy, rect.y1), rect.y2)
        return ((nx - cx) * (nx - cx) + (ny - cy) * (ny - cy)).squareRoot() < center
    }

    /// Lo ancho del rótulo de `payment` en Micro (12): el nombre o el importe, el más largo, con 5 de margen a cada lado.
    public static func labelWidth(_ payment: PaymentOrbit.Payment) -> Double {
        let amount = Money(minor: -payment.amount).signedWritten(options: .standard).text
        return min(maxLabelWidth, max(textWidth(payment.name), textWidth(amount)) * 12 + 10)
    }

    /// El ancho aproximado de `text` en em, como `largo()` de `nucleo.py`: solo para saber si cabe.
    public static func textWidth(_ text: String) -> Double {
        text.reduce(0) { sum, c in
            sum + (" .,·:ijlíI\u{00A0}".contains(c) ? 0.27
                : "frt-".contains(c) ? 0.4
                : "mMwW".contains(c) ? 0.88
                : c.isUppercase || "–−+€".contains(c) ? 0.68
                : c.isNumber ? 0.63
                : 0.58)
        }
    }

    /// Los aros que llevan sus días escritos arriba: «7 días» y «14 días».
    public static let rings = [7, PaymentOrbit.window]

    /// Donde van escritos los días del aro de `days`: arriba, sobre él. Con la letra grande, más ancho y más alto.
    public func ringLabel(_ days: Int) -> Box {
        let width = large ? 74.0 : 56.0, height = large ? 22.0 : 18.0, y = cy - ring(days)
        return Box(x1: cx - width / 2, y1: y - height / 2, x2: cx + width / 2, y2: y + height / 2)
    }

    /// Si `piece` tapa los días escritos de algún aro: se pinta encima de ellos.
    func coversRingLabel(_ piece: Piece) -> Bool {
        Self.rings.contains { days in
            let box = ringLabel(days)
            let nx = min(max(piece.x, box.x1), box.x2), ny = min(max(piece.y, box.y1), box.y2)
            return ((nx - piece.x) * (nx - piece.x) + (ny - piece.y) * (ny - piece.y)).squareRoot() < piece.radius
        }
    }

    /// El radio de los `days` que faltan.
    public func ring(_ days: Int) -> Double { 30 + Double(days) / Double(PaymentOrbit.window) * (r1 - 30) }

    /// El pago que hay bajo `x`, `y`, o nulo. Si se pisan, gana el de encima, que es el último dibujado.
    public func touched(x: Double, y: Double) -> Int? {
        pieces.indices.last { i in
            let piece = pieces[i], reach = max(piece.radius, Self.touch)
            return (piece.x - x) * (piece.x - x) + (piece.y - y) * (piece.y - y) <= reach * reach
        }
    }

    /// El ángulo del pago `index` de `count`: huecos iguales, empezando medio hueco a la izquierda de arriba. Los pares van en
    /// orden y los impares, en la otra mitad, así que dos días seguidos quedan separados.
    public static func angle(_ index: Int, _ count: Int) -> Double {
        let slot = index / 2 + (index % 2 == 1 ? (count + 1) / 2 : 0)
        return Double.pi / 2 + Double.pi / Double(count) + Double(slot) * 2 * Double.pi / Double(count)
    }
}
