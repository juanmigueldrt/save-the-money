import SwiftUI
import STMCore
import STMUI

/// La rejilla del panel. Con `onMove` se está editando: mantener pulsada una tarjeta (iPhone) o arrastrarla (Mac) la levanta,
/// las demás se apartan mientras se mueve y al soltarla se llama con su puesto nuevo. `card` pinta una; sus dos últimos datos
/// dicen si la letra es grande y si es la que se arrastra.
struct PanelGrid<Card: View>: View {
    let widgets: [DashboardWidget]
    var onMove: ((UUID, Int) -> Void)?
    @Binding var isDragging: Bool
    @ViewBuilder let card: (DashboardWidget, Bool, Bool) -> Card

    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var width: CGFloat = 0
    /// Lo que mide cada tarjeta con letra grande.
    @State private var heights: [UUID: CGFloat] = [:]
    @State private var drag: Drag?
    /// La que acaba de soltarse: sigue por encima de las demás hasta llegar a su sitio.
    @State private var settling: UUID?
    @State private var surface = PanelSurface()

    /// La tarjeta que va bajo el dedo: de dónde salió, dónde está y a qué puesto iría.
    private struct Drag: Equatable {
        let id: UUID
        let from: Int
        let size: CGSize
        /// Del origen de la tarjeta al dedo.
        let grab: CGSize
        var point: CGPoint
        var place: Int
        var candidate: Int

        var origin: CGPoint { CGPoint(x: point.x - grab.width, y: point.y - grab.height) }
        var center: CGPoint { CGPoint(x: origin.x + size.width / 2, y: origin.y + size.height / 2) }
    }

    var body: some View {
        let order = drag.map { widgets.moving($0.from, to: $0.place) } ?? widgets
        PanelLayout(isFree: isFree) {
            if let drag, let widget = widgets.first(where: { $0.id == drag.id }) {
                DropHole(size: widget.size)
                    .layoutValue(key: PanelLayout.Role.self, value: .hole)
                    .transition(.identity)
            }
            ForEach(order) { widget in
                let isLifted = drag?.id == widget.id
                card(widget, isFree, isLifted)
                    .scaleEffect(isLifted && !reduceMotion ? 1.03 : 1)
                    .rotationEffect(.degrees(isLifted && !reduceMotion ? 2 : 0))
                    // Sin esto, la sombra la echaría cada texto por su cuenta.
                    .compositingGroup()
                    .shadow(color: isLifted ? Palette.sombraFuerte : .clear, radius: 16, y: 12)
                    .animation(reduceMotion ? nil : Motion.levantar, value: isLifted)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { heights[widget.id] = $0 }
                    .layoutValue(key: PanelLayout.Role.self, value: .card(widget.size, floating: isLifted ? drag?.origin : nil))
                    .zIndex(isLifted ? 2 : settling == widget.id ? 1 : 0)
                    .transition(.opacity)
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .background(PanelSurfaceView(surface: surface, onPress: onMove == nil ? nil : pressed))
        #if os(macOS)
        .gesture(mouse, including: onMove == nil ? .subviews : .all)
        #else
        .sensoryFeedback(.impact, trigger: drag?.id) { _, new in new != nil }
        #endif
        .onChange(of: drag?.id) { _, id in isDragging = id != nil }
        // Si se deja de editar o el panel cambia a mitad de un arrastre, se olvida.
        .onChange(of: widgets) { if drag != nil { drop(saving: false) } }
        .onChange(of: onMove == nil) { if drag != nil { drop(saving: false) } }
        .task(id: drag?.candidate) { await reflow() }
        .task(id: drag?.id) { await scrollNearEdges() }
    }

    /// Desde el 130 %, lo de una celda ya no cabe en sus 176 puntos: una sola columna y alto libre.
    private var isFree: Bool { typeSize >= .xxxLarge }

    private var geometry: PanelGeometry { PanelGeometry(width: width, columns: isFree ? 1 : PanelGeometry.columns(for: width)) }
    private var freeHeights: [CGFloat]? { isFree ? widgets.map { heights[$0.id] ?? 0 } : nil }

    // MARK: Arrastre

    private func pressed(_ phase: PanelSurface.Press) -> Bool {
        switch phase {
        case .began(let point): return lift(at: point)
        case .moved(let point): follow(point)
        case .ended: drop(saving: true)
        case .cancelled: drop(saving: false)
        }
        return true
    }

    #if os(macOS)
    private var mouse: some Gesture {
        DragGesture(minimumDistance: 4)
            .onChanged { value in
                if drag == nil { _ = lift(at: value.startLocation) }
                follow(value.location)
            }
            .onEnded { _ in drop(saving: true) }
    }
    #endif

    private func lift(at point: CGPoint) -> Bool {
        let rects = geometry.rects(widgets.map(\.size), heights: freeHeights)
        guard onMove != nil, let index = rects.firstIndex(where: { $0.contains(point) }) else { return false }
        let rect = rects[index]
        settling = nil
        drag = Drag(id: widgets[index].id, from: index, size: rect.size,
                    grab: CGSize(width: point.x - rect.minX, height: point.y - rect.minY), point: point, place: index, candidate: index)
        return true
    }

    /// La tarjeta va siempre bajo el dedo, sin animación.
    private func follow(_ point: CGPoint) {
        guard var moved = drag else { return }
        moved.point = point
        moved.candidate = geometry.target(widgets.map(\.size), heights: freeHeights, from: moved.from, now: moved.place, center: moved.center)
        drag = moved
    }

    private func drop(saving: Bool) {
        guard let done = drag else { return }
        withAnimation(reduceMotion ? nil : Motion.soltar) {
            settling = done.id
            drag = nil
            if saving, done.place != done.from { onMove?(done.id, done.place) }
        } completion: {
            if settling == done.id { settling = nil }
        }
    }

    /// Las vecinas se apartan cuando la tarjeta lleva un momento sobre otro puesto.
    private func reflow() async {
        guard let candidate = drag?.candidate, candidate != drag?.place else { return }
        try? await Task.sleep(for: .milliseconds(120))
        guard !Task.isCancelled else { return }
        withAnimation(reduceMotion ? nil : Motion.reacomodo) { drag?.place = candidate }
    }

    /// Con el dedo cerca de un borde, el panel se desplaza y la tarjeta sigue bajo el dedo.
    private func scrollNearEdges() async {
        let edge: CGFloat = 80, step: CGFloat = 9
        while let point = drag?.point, !Task.isCancelled {
            let visible = surface.visible
            let above = (visible.minY + edge - point.y) / edge, below = (point.y - visible.maxY + edge) / edge
            let force = min(max(below, 0), 1) - min(max(above, 0), 1)
            let moved = force == 0 ? 0 : surface.scroll(by: force * step)
            if moved != 0 { follow(CGPoint(x: point.x, y: point.y + moved)) }
            try? await Task.sleep(for: .milliseconds(16))
        }
    }
}

/// Coloca las tarjetas en su sitio; la que se arrastra, donde esté el dedo, y el hueco, en el sitio que tendrá al soltarla.
private struct PanelLayout: Layout {
    enum Role: LayoutValueKey {
        static let defaultValue = Role.hole

        case hole
        case card(WidgetSize, floating: CGPoint?)
    }

    private struct Card {
        let view: LayoutSubview
        let size: WidgetSize
        let floating: CGPoint?
    }

    let isFree: Bool

    private func cards(_ subviews: Subviews) -> [Card] {
        subviews.compactMap { view in
            guard case .card(let size, let floating) = view[Role.self] else { return nil }
            return Card(view: view, size: size, floating: floating)
        }
    }

    private func rects(_ subviews: Subviews, width: CGFloat) -> [CGRect] {
        let cards = cards(subviews)
        let geometry = PanelGeometry(width: width, columns: isFree ? 1 : PanelGeometry.columns(for: width))
        let heights = isFree ? cards.map { $0.view.sizeThatFits(ProposedViewSize(width: width, height: nil)).height } : nil
        return geometry.rects(cards.map(\.size), heights: heights)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) -> CGSize {
        let width = proposal.replacingUnspecifiedDimensions().width
        return CGSize(width: width, height: rects(subviews, width: width).map(\.maxY).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) {
        let cards = cards(subviews), rects = rects(subviews, width: bounds.width)
        func put(_ view: LayoutSubview, _ rect: CGRect, at origin: CGPoint) {
            // Con alto libre, el que pida: si se le diera hecho, el texto se cortaría en vez de pasar de línea.
            view.place(at: CGPoint(x: bounds.minX + origin.x, y: bounds.minY + origin.y),
                       proposal: ProposedViewSize(width: rect.width, height: isFree ? nil : rect.height))
        }
        for (card, rect) in zip(cards, rects) {
            put(card.view, rect, at: card.floating ?? rect.origin)
            guard card.floating != nil, let hole = subviews.first(where: { if case .hole = $0[Role.self] { true } else { false } }) else { continue }
            hole.place(at: CGPoint(x: bounds.minX + rect.minX, y: bounds.minY + rect.minY), proposal: ProposedViewSize(rect.size))
        }
    }
}
