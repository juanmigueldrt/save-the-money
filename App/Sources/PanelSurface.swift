import SwiftUI

// Lo que SwiftUI no da en iOS 17 y macOS 14: mantener pulsado y arrastrar sin estropear el desplazamiento, y desplazar el
// panel mientras se arrastra. Es una vista invisible del tamaño de la rejilla, así que sus puntos son los de la rejilla.

/// El trozo de panel que se ve y cómo desplazarlo.
@MainActor
final class PanelSurface {
    enum Press {
        case began(CGPoint), moved(CGPoint), ended, cancelled
    }

    #if os(macOS)
    weak var view: NSView?

    var visible: CGRect { view?.visibleRect ?? .infinite }

    /// Desplaza el panel sin pasarse de sus extremos y devuelve lo que se ha movido.
    func scroll(by delta: CGFloat) -> CGFloat {
        guard let clip = view?.enclosingScrollView?.contentView, let scroll = clip.superview as? NSScrollView else { return 0 }
        let before = clip.bounds.origin
        let target = clip.constrainBoundsRect(clip.bounds.offsetBy(dx: 0, dy: delta)).origin
        clip.scroll(to: target)
        scroll.reflectScrolledClipView(clip)
        return target.y - before.y
    }
    #else
    weak var view: UIView?

    fileprivate var scrollView: UIScrollView? {
        var ancestor = view?.superview
        while let current = ancestor {
            if let scrollView = current as? UIScrollView { return scrollView }
            ancestor = current.superview
        }
        return nil
    }

    var visible: CGRect {
        guard let view, let scrollView else { return .infinite }
        return view.convert(scrollView.bounds.inset(by: scrollView.adjustedContentInset), from: scrollView)
    }

    /// Desplaza el panel sin pasarse de sus extremos y devuelve lo que se ha movido.
    func scroll(by delta: CGFloat) -> CGFloat {
        guard let scrollView else { return 0 }
        let inset = scrollView.adjustedContentInset, before = scrollView.contentOffset.y
        let last = max(-inset.top, scrollView.contentSize.height + inset.bottom - scrollView.bounds.height)
        scrollView.contentOffset.y = min(max(before + delta, -inset.top), last)
        return scrollView.contentOffset.y - before
    }
    #endif
}

#if os(macOS)
struct PanelSurfaceView: NSViewRepresentable {
    let surface: PanelSurface
    /// En Mac el arrastre es un gesto de SwiftUI.
    let onPress: ((PanelSurface.Press) -> Bool)?

    func makeNSView(context: Context) -> NSView { FlippedView() }
    func updateNSView(_ view: NSView, context: Context) { surface.view = view }

    /// Con el origen arriba, como la rejilla.
    private final class FlippedView: NSView {
        override var isFlipped: Bool { true }
    }
}
#else
struct PanelSurfaceView: UIViewRepresentable {
    let surface: PanelSurface
    /// Nil: no se puede arrastrar. Devuelve false al empezar si no hay ninguna tarjeta debajo.
    let onPress: ((PanelSurface.Press) -> Bool)?

    func makeCoordinator() -> Coordinator { Coordinator(surface: surface) }

    func makeUIView(context: Context) -> UIView {
        let view = AttachingView()
        view.isUserInteractionEnabled = false
        let coordinator = context.coordinator
        view.onAttach = { [weak coordinator] in coordinator?.attach() }
        return view
    }

    func updateUIView(_ view: UIView, context: Context) {
        surface.view = view
        context.coordinator.onPress = onPress
        context.coordinator.recognizer.isEnabled = onPress != nil
    }

    static func dismantleUIView(_ view: UIView, coordinator: Coordinator) {
        coordinator.recognizer.view?.removeGestureRecognizer(coordinator.recognizer)
    }

    /// Avisa cuando ya está dentro del desplazamiento.
    private final class AttachingView: UIView {
        var onAttach: () -> Void = {}

        override func didMoveToWindow() {
            super.didMoveToWindow()
            if window != nil { onAttach() }
        }
    }

    @MainActor
    final class Coordinator: NSObject {
        let surface: PanelSurface
        var onPress: ((PanelSurface.Press) -> Bool)?
        private(set) lazy var recognizer: UILongPressGestureRecognizer = {
            let recognizer = UILongPressGestureRecognizer(target: self, action: #selector(pressed))
            recognizer.minimumPressDuration = 0.4
            return recognizer
        }()

        init(surface: PanelSurface) { self.surface = surface }

        /// En el UIScrollView y no en esta vista, que está detrás de las tarjetas y no recibe los toques.
        func attach() { surface.scrollView?.addGestureRecognizer(recognizer) }

        @objc private func pressed() {
            let point = recognizer.location(in: surface.view)
            switch recognizer.state {
            case .began:
                // Si no hay tarjeta debajo, se suelta el gesto para que el dedo pueda desplazar.
                if onPress?(.began(point)) != true {
                    recognizer.isEnabled = false
                    recognizer.isEnabled = true
                }
            case .changed: _ = onPress?(.moved(point))
            case .ended: _ = onPress?(.ended)
            case .cancelled, .failed: _ = onPress?(.cancelled)
            default: break
            }
        }
    }
}
#endif
