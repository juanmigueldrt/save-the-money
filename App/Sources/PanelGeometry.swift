import Foundation
import STMCore
import STMUI

/// Pasa el orden de las tarjetas a rectángulos. Con `heights` es la columna única de la letra grande, donde cada tarjeta
/// mide lo que necesita; sin ellas, la rejilla del diseño, con celdas iguales.
struct PanelGeometry {
    var width: CGFloat
    var columns: Int

    static let gap = Spacing.s12
    static let cellHeight: CGFloat = 176

    #if os(macOS)
    /// Con la ventana de 1280 salen 5 columnas y con la biblioteca abierta, 4 de 175, como en el diseño. En la ventana mínima
    /// salen 3 y, con la biblioteca, 2: tres celdas de 112 no dejarían leer las cifras.
    private static let minCellWidth: CGFloat = 170
    private static let columnRange = 2...6
    #else
    /// En un iPhone siempre dos, aunque la celda baje de los 184 del diseño.
    private static let minCellWidth: CGFloat = 184
    private static let columnRange = 2...2
    #endif

    static func columns(for width: CGFloat) -> Int {
        let fitting = Int((width + gap) / (minCellWidth + gap))
        return min(max(fitting, columnRange.lowerBound), columnRange.upperBound)
    }

    func rects(_ sizes: [WidgetSize], heights: [CGFloat]? = nil) -> [CGRect] {
        if let heights {
            var top: CGFloat = 0
            return heights.map { height in
                defer { top += height + Self.gap }
                return CGRect(x: 0, y: top, width: width, height: height)
            }
        }
        let cellWidth = (width - Self.gap * CGFloat(columns - 1)) / CGFloat(columns)
        func length(_ cells: Int, _ cell: CGFloat) -> CGFloat { CGFloat(cells) * (cell + Self.gap) - Self.gap }
        return DashboardGrid.place(sizes, columns: columns).map { cell in
            CGRect(x: CGFloat(cell.column) * (cellWidth + Self.gap), y: CGFloat(cell.row) * (Self.cellHeight + Self.gap),
                   width: length(cell.columns, cellWidth), height: length(cell.rows, Self.cellHeight))
        }
    }

    /// A qué puesto va la tarjeta `from` si se suelta con su centro en `center`: aquel cuyo hueco queda más cerca. Con el
    /// hueco de `now` igual de cerca no se mueve, para que no baile; entre dos puestos con el mismo hueco gana el que deja el
    /// panel más corto.
    func target(_ sizes: [WidgetSize], heights: [CGFloat]? = nil, from: Int, now: Int, center: CGPoint) -> Int {
        let options = sizes.indices.map { place in
            let rects = rects(sizes.moving(from, to: place), heights: heights?.moving(from, to: place))
            let rect = rects[place]
            return (place: place, distance: hypot(rect.midX - center.x, rect.midY - center.y), bottom: rects.map(\.maxY).max() ?? 0)
        }
        guard let best = options.min(by: { ($0.distance, $0.bottom) < ($1.distance, $1.bottom) }) else { return now }
        return options[now].distance - best.distance < 1 ? now : best.place
    }
}

extension Array {
    /// La lista con el elemento `from` llevado al puesto `place`.
    func moving(_ from: Int, to place: Int) -> [Element] {
        guard indices.contains(from), indices.contains(place) else { return self }
        var list = self
        list.insert(list.remove(at: from), at: place)
        return list
    }
}
