import Foundation

// Paneles de inicio de cada persona (docs/decisiones/paneles.md). Se guarda el orden de las tarjetas, no coordenadas.

/// Tamaño de una tarjeta, en columnas por filas de la rejilla.
public enum WidgetSize: String, CaseIterable, Codable, Sendable {
    case small = "1x1"
    case wide = "2x1"
    case large = "2x2"

    public var columns: Int { self == .small ? 1 : 2 }
    public var rows: Int { self == .large ? 2 : 1 }
}

/// Las tarjetas que esta versión sabe pintar. El servidor admite cualquier nombre corto: una nueva no necesita migración.
public enum WidgetKind: String, CaseIterable, Sendable {
    case totalBalance = "total_balance"
    case payments
    case budget
    case cards
}

/// Una tarjeta de un panel.
public struct DashboardWidget: Identifiable, Hashable, Sendable {
    public let id: UUID
    /// El texto del servidor: un tipo que esta versión no conoce no se pinta, pero se conserva.
    public var kind: String
    public var size: WidgetSize
    /// Los ajustes de la tarjeta, como texto JSON (un objeto). Se devuelven tal cual llegaron.
    public var settings: String

    public init(id: UUID = UUID(), kind: String, size: WidgetSize, settings: String = "{}") {
        self.id = id
        self.kind = kind
        self.size = size
        self.settings = settings
    }

    public init(_ kind: WidgetKind, _ size: WidgetSize) {
        self.init(kind: kind.rawValue, size: size)
    }

    public var known: WidgetKind? { WidgetKind(rawValue: kind) }
}

/// Un panel propio con sus tarjetas en orden.
public struct Dashboard: Identifiable, Hashable, Sendable, Named {
    public let id: UUID
    public var householdId: UUID
    public var name: String
    public var position: Int
    public var widgets: [DashboardWidget]
    /// Versión de la fila: el `updated_at` del servidor tal cual llegó (como `Movement.updatedAt`). Nil en uno que aún
    /// no se ha guardado.
    public var updatedAt: String?

    public init(id: UUID = UUID(), householdId: UUID, name: String, position: Int = 0, widgets: [DashboardWidget] = [],
                updatedAt: String? = nil) {
        self.id = id
        self.householdId = householdId
        self.name = name
        self.position = position
        self.widgets = widgets
        self.updatedAt = updatedAt
    }

    /// Las que se ven, en orden.
    public var visible: [DashboardWidget] { widgets.filter { $0.known != nil } }

    public static let maxNameLength = 24
    public static let maxWidgets = 50

    public enum Issue: Equatable, Sendable {
        case nameMissing
        case nameTooLong
        case tooManyWidgets
    }

    public static func nameIssue(_ name: String) -> Issue? {
        // Como `length` en el servidor: cuenta puntos de código, no letras compuestas.
        let length = name.trimmingCharacters(in: .whitespacesAndNewlines).unicodeScalars.count
        if length == 0 { return .nameMissing }
        return length > maxNameLength ? .nameTooLong : nil
    }

    public var issue: Issue? {
        Self.nameIssue(name) ?? (widgets.count > Self.maxWidgets ? .tooManyWidgets : nil)
    }
}

extension AppError {
    /// El servidor aún no tiene las tablas o las funciones de los paneles (su migración está sin aplicar).
    public var isMissingDashboards: Bool {
        guard case .unknown(let code) = self else { return false }
        return ["PGRST205", "PGRST202", "42P01", "42883"].contains(code)
    }
}

/// Dónde cae una tarjeta en la rejilla.
public struct GridCell: Hashable, Sendable {
    public var column: Int
    public var row: Int
    public var columns: Int
    public var rows: Int

    public init(column: Int, row: Int, columns: Int, rows: Int) {
        self.column = column
        self.row = row
        self.columns = columns
        self.rows = rows
    }
}

/// Las reglas de la rejilla, sin pantalla. Casos compartidos con Android: `testdata/vectors/dashboard_grid.json`.
public enum DashboardGrid {
    /// Coloca las tarjetas por orden: cada una, en el primer hueco libre que no quede antes que la anterior (de izquierda a
    /// derecha y de arriba abajo). Así lo que se ve sigue siempre el orden guardado, que es el que lee VoiceOver, aunque
    /// quede un hueco. Una más ancha que la rejilla ocupa todo el ancho.
    public static func place(_ sizes: [WidgetSize], columns: Int) -> [GridCell] {
        precondition(columns > 0, "Una rejilla sin columnas")
        // Casillas ocupadas, contadas de izquierda a derecha y de arriba abajo.
        var taken = Set<Int>()
        var slot = 0
        return sizes.map { size in
            let width = min(size.columns, columns)
            func slots(from start: Int) -> [Int] {
                (0..<size.rows).flatMap { row in (0..<width).map { start + row * columns + $0 } }
            }
            while slot % columns + width > columns || !taken.isDisjoint(with: slots(from: slot)) { slot += 1 }
            taken.formUnion(slots(from: slot))
            return GridCell(column: slot % columns, row: slot / columns, columns: width, rows: size.rows)
        }
    }

    /// Lleva la tarjeta `id` al puesto `index` (desde 0) entre las que se ven. Lo que esta versión no conoce se queda en su
    /// sitio de la lista.
    public static func move(_ widgets: [DashboardWidget], _ id: UUID, to index: Int) -> [DashboardWidget] {
        var visible = widgets.filter { $0.known != nil }
        guard let from = visible.firstIndex(where: { $0.id == id }) else { return widgets }
        let moved = visible.remove(at: from)
        visible.insert(moved, at: min(max(index, 0), visible.count))
        var next = visible.makeIterator()
        return widgets.map { $0.known == nil ? $0 : next.next() ?? $0 }
    }

    public static func resize(_ widgets: [DashboardWidget], _ id: UUID, to size: WidgetSize) -> [DashboardWidget] {
        widgets.map { widget in
            guard widget.id == id else { return widget }
            var resized = widget
            resized.size = size
            return resized
        }
    }

    public static func remove(_ widgets: [DashboardWidget], _ id: UUID) -> [DashboardWidget] {
        widgets.filter { $0.id != id }
    }
}

/// Los paneles de quien ha entrado. Nadie más los ve, tampoco el resto del hogar.
public protocol DashboardService: Sendable {
    /// En el orden de «Mis paneles», cada uno con sus tarjetas.
    func dashboards(in householdId: UUID) async throws -> [Dashboard]
    /// Crea el panel con sus tarjetas. Repetirlo devuelve el guardado **sin tocar sus tarjetas**; con otro nombre u otro
    /// hogar falla con `TransferDraft.storedWithOtherData`. Como los otros cambios, devuelve el panel con su versión nueva.
    func createDashboard(_ dashboard: Dashboard) async throws -> Dashboard
    /// Cambia el nombre si el panel sigue en la versión leída; si no, `AppError.movementChanged`.
    func renameDashboard(_ dashboard: Dashboard) async throws -> Dashboard
    /// Sustituye todas las tarjetas del panel, con la misma regla de versión. Una que estuviera en otro panel propio se
    /// mueve a este, y aquel cambia de versión.
    func saveDashboardWidgets(_ dashboard: Dashboard) async throws -> Dashboard
}
