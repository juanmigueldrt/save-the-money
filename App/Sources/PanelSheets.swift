import SwiftUI
import STMCore
import STMUI

/// Hoja del rediseño: título, línea de detalle y «Cerrar». Mide lo que su contenido y se desplaza si no cabe.
struct PanelSheet<Content: View, Footer: View>: View {
    let title: String
    var detail: String?
    @ViewBuilder var content: Content
    @ViewBuilder var footer: Footer

    @Environment(\.dismiss) private var dismiss
    @Environment(\.leave) private var leave
    @State private var contentHeight: CGFloat = 320
    @State private var headerHeight: CGFloat = 68
    @State private var footerHeight: CGFloat = 0

    var body: some View {
        VStack(spacing: 0) {
            header.onGeometryChange(for: CGFloat.self) { $0.size.height } action: { headerHeight = $0 }
            ScrollView {
                content
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, Spacing.s16)
                    .padding(.vertical, Spacing.s8)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { contentHeight = $0 }
            }
            .scrollBounceBehavior(.basedOnSize)
            footer.padding(.horizontal, Spacing.s16).padding(.vertical, Spacing.s12)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { footerHeight = $0 }
        }
        .foregroundStyle(Palette.texto)
        // Con cristal, los grises de dentro pasan a `rellenoFuerte` (CRISTAL.md).
        .environment(\.strongFill, Cristal.isOn)
        // Liquid Glass del sistema con tinte `liquidoFuerte`; macizo, `superficie`.
        .background(Cristal.isOn ? Palette.liquidoFuerte : Palette.superficie)
        #if os(macOS)
        .frame(width: 420, height: min(600, height))
        #else
        .presentationDetents([.height(height), .large])
        .presentationDragIndicator(.visible)
        // Con cristal, el radio y la separación de los bordes los pone el sistema.
        .presentationCornerRadius(Cristal.isOn ? nil : Radius.tarjeta)
        #endif
    }

    private var height: CGFloat { headerHeight + contentHeight + footerHeight }

    private var header: some View {
        HStack(spacing: Spacing.s12) {
            VStack(alignment: .leading, spacing: 2) {
                WholeWordsText(title).textStyle(.encabezado).accessibilityAddTraits(.isHeader)
                if let detail { Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2) }
            }
            Spacer(minLength: 0)
            Button("Cerrar", systemImage: "xmark") { leave { dismiss() } }
                .buttonStyle(CircleButtonStyle(fill: Palette.relleno(strong: Cristal.isOn)))
                .keyboardShortcut(.cancelAction)
        }
        .padding(.horizontal, Spacing.s16)
        .padding(.top, Spacing.s20)
        .padding(.bottom, Spacing.s4)
    }
}

extension PanelSheet where Footer == EmptyView {
    init(title: String, detail: String? = nil, @ViewBuilder content: () -> Content) {
        self.init(title: title, detail: detail, content: content, footer: { EmptyView() })
    }
}

// MARK: Una tarjeta

/// «Más opciones» de una tarjeta en iPhone: todo lo que se hace arrastrando, sin arrastrar.
struct WidgetSheet: View {
    let widget: DashboardWidget
    let index: Int
    let count: Int
    let hasOtherPanels: Bool
    let choosePanel: () -> Void
    let apply: (WidgetActions.Change) -> Void

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        PanelSheet(title: widget.known?.title ?? "", detail: String(localized: "Tarjeta \(index + 1) de \(count)")) {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                HStack(spacing: Spacing.s8) {
                    ForEach(WidgetSize.allCases, id: \.self) { size in sizeOption(size) }
                }
                VStack(spacing: 0) {
                    row("Mover antes", "arrow.up", detail: index > 0 ? String(localized: "queda la \(index).ª") : nil, isEnabled: index > 0) {
                        apply(.move(index - 1))
                    }
                    row("Mover después", "arrow.down", detail: index < count - 1 ? String(localized: "queda la \(index + 2).ª") : nil,
                        isEnabled: index < count - 1) { apply(.move(index + 1)) }
                    row("Pasar a otro panel", "rectangle.3.group", detail: hasOtherPanels ? nil : String(localized: "Solo tienes un panel"),
                        isEnabled: hasOtherPanels, perform: choosePanel)
                    row("Quitar del panel", "trash", color: Palette.error) {
                        dismiss()
                        apply(.remove)
                    }
                }
            }
        }
    }

    private func sizeOption(_ size: WidgetSize) -> some View {
        let isChosen = size == widget.size
        let shape = RoundedRectangle(cornerRadius: Radius.interior, style: .continuous)
        return Button { apply(.resize(size)) } label: {
            VStack(spacing: Spacing.s4) {
                RoundedRectangle(cornerRadius: 5, style: .continuous)
                    .fill(isChosen ? Palette.texto : Palette.bordeControl)
                    .frame(width: size.columns == 1 ? 20 : 44, height: size.rows == 1 ? 20 : 44)
                    .frame(maxWidth: .infinity, minHeight: 64)
                    .background(ControlFill(), in: shape)
                    .overlay { if isChosen { shape.strokeBorder(Palette.texto, lineWidth: 2) } }
                Text(size.label + (isChosen ? " ✓" : "")).textStyle(isChosen ? .detalleFuerte : .detalle)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(size.spokenLabel)
        .accessibilityAddTraits(isChosen ? .isSelected : [])
    }

    private func row(_ title: LocalizedStringKey, _ systemImage: String, detail: String? = nil, color: Color = Palette.texto,
                     isEnabled: Bool = true, perform: @escaping () -> Void) -> some View {
        Button(action: perform) {
            HStack(spacing: Spacing.s12) {
                Image(systemName: systemImage).frame(width: 24)
                Text(title).textStyle(.cuerpo).multilineTextAlignment(.leading)
                Spacer(minLength: Spacing.s8)
                if let detail { Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2) }
            }
            .foregroundStyle(color)
            .frame(minHeight: ControlSize.hitTarget)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!isEnabled)
        .opacity(isEnabled ? 1 : 0.4)
    }
}

/// «Pasar a otro panel»: a cuál.
struct DestinationSheet: View {
    let panels: [Dashboard]
    let pick: (Dashboard) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        PanelSheet(title: String(localized: "Pasar a otro panel")) {
            VStack(spacing: 0) {
                ForEach(panels) { panel in
                    Button {
                        dismiss()
                        pick(panel)
                    } label: { PanelRow(panel: panel) }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

// MARK: Mis paneles

/// «Mis paneles»: abrir otro, cambiarle el nombre, borrarlo o crear uno.
struct PanelsSheet: View {
    @Binding var sheet: PanelView.Sheet?
    @Environment(DashboardModel.self) private var dashboards
    /// Vibra al elegir otro panel (A4).
    @State private var chosen = 0

    var body: some View {
        PanelSheet(title: String(localized: "Mis paneles")) {
            VStack(spacing: 0) {
                ForEach(dashboards.all) { panel in
                    let isOpen = panel.id == dashboards.current.id
                    HStack(spacing: Spacing.s12) {
                        Button {
                            if !isOpen { chosen += 1 }
                            dashboards.open(panel.id)
                            sheet = nil
                        } label: { PanelRow(panel: panel, isOpen: isOpen) }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(isOpen ? .isSelected : [])
                        Menu {
                            Button("Cambiar nombre", systemImage: "pencil") { sheet = .rename(panel.id) }
                                .disabled(!dashboards.canEdit)
                            DeletePanelButton(panel: panel, sheet: $sheet)
                        } label: {
                            Label("Más opciones de \(panel.name)", systemImage: "ellipsis")
                        }
                        .menuStyle(.button)
                        .buttonStyle(CircleButtonStyle(fill: Palette.relleno))
                    }
                }
            }
            .haptic(.selection, trigger: chosen)
        } footer: {
            Button { sheet = .new } label: { Label("Nuevo panel", systemImage: "plus") }
                .buttonStyle(PrimaryButtonStyle())
        }
    }
}

/// «Borrar panel» en un menú. El último no se puede borrar, y lo dice.
struct DeletePanelButton: View {
    let panel: Dashboard
    @Binding var sheet: PanelView.Sheet?
    @Environment(DashboardModel.self) private var dashboards

    var body: some View {
        let isOnly = dashboards.all.count == 1
        Button(role: .destructive) { sheet = .delete(panel) } label: {
            Label("Borrar panel", systemImage: "trash")
            if isOnly, dashboards.canEdit { Text(DashboardModel.onlyOne) }
        }
        .disabled(isOnly || !dashboards.canEdit)
    }
}

private struct PanelRow: View {
    let panel: Dashboard
    var isOpen = false

    var body: some View {
        HStack(spacing: Spacing.s12) {
            PanelThumbnail(widgets: panel.widgets, isActive: isOpen)
            VStack(alignment: .leading, spacing: 2) {
                Text(panel.name).textStyle(.cuerpoFuerte)
                Text(isOpen ? String(localized: "\(panel.widgetCount) · abierto") : panel.widgetCount)
                    .textStyle(.detalle)
                    .foregroundStyle(Palette.texto2)
            }
            Spacer(minLength: 0)
            if isOpen { Image(systemName: "checkmark").font(.system(size: 17, weight: .semibold)).accessibilityHidden(true) }
        }
        .frame(minHeight: 68)
        .contentShape(Rectangle())
    }
}

extension Dashboard {
    /// «3 widgets».
    var widgetCount: String { String(localized: "\(visible.count) widgets") }
}

// MARK: Añadir widget

/// Las tarjetas que se pueden añadir, con su buscador. Solo las que esta versión sabe pintar.
struct WidgetCatalog: View {
    let added: Set<WidgetKind>
    let add: (WidgetKind) -> Void
    @State private var search = ""

    private var found: [WidgetKind] {
        let text = search.trimmingCharacters(in: .whitespaces)
        return WidgetKind.allCases.filter { text.isEmpty || "\($0.title) \($0.detail)".localizedStandardContains(text) }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            HStack(spacing: Spacing.s8) {
                Image(systemName: "magnifyingglass").foregroundStyle(Palette.texto2).accessibilityHidden(true)
                TextField("Buscar", text: $search, prompt: Text("Buscar").foregroundStyle(Palette.texto2))
                    .textFieldStyle(.plain)
                    .font(TextStyle.cuerpo.font)
                    .accessibilityLabel("Buscar")
            }
            .padding(.horizontal, Spacing.s16)
            .frame(minHeight: CircleButtonStyle.side)
            .background(ControlFill(), in: Capsule())
            ForEach(found, id: \.self) { kind in row(kind) }
            if found.isEmpty {
                Text("Ningún widget se llama así.").textStyle(.cuerpo).foregroundStyle(Palette.texto2).padding(.vertical, Spacing.s12)
            }
        }
    }

    private func row(_ kind: WidgetKind) -> some View {
        let isAdded = added.contains(kind)
        return HStack(spacing: Spacing.s12) {
            HStack(spacing: Spacing.s8) {
                #if os(macOS)
                DragGrip().foregroundStyle(Palette.texto2)
                #endif
                Image(systemName: kind.systemImage).font(.system(size: 20)).frame(width: 32).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(kind.title).textStyle(.cuerpoFuerte)
                    Text(kind.detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
                }
                Spacer(minLength: 0)
                #if os(iOS)
                if isAdded { Text("Ya está").textStyle(.detalle).foregroundStyle(Palette.texto2) }
                #endif
            }
            .contentShape(Rectangle())
            .accessibilityElement(children: .combine)
            #if os(macOS)
            .draggable(kind.rawValue)
            #endif
            Button("Añadir \(kind.title)", systemImage: "plus") { add(kind) }
                .buttonStyle(isAdded ? CircleButtonStyle(fill: Palette.relleno)
                                     : CircleButtonStyle(fill: Palette.acento, foreground: Palette.sobreAcento))
        }
        .frame(minHeight: CircleButtonStyle.side + Spacing.s16)
    }
}

/// «Añadir widget» en iPhone.
struct AddWidgetSheet: View {
    let added: Set<WidgetKind>
    let add: (WidgetKind) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        PanelSheet(title: String(localized: "Añadir widget"), detail: String(localized: "Puedes poner el mismo dos veces")) {
            WidgetCatalog(added: added) { kind in
                dismiss()
                add(kind)
            }
        }
    }
}

#if os(macOS)
/// La biblioteca de tarjetas, a la derecha mientras se edita.
struct WidgetLibrary: View {
    let added: Set<WidgetKind>
    let add: (WidgetKind, Int?) -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                Text("Widgets").textStyle(.cabecera).accessibilityAddTraits(.isHeader)
                WidgetCatalog(added: added) { add($0, nil) }
                Text("Arrastra uno al panel o pulsa «+».").textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
            .foregroundStyle(Palette.texto)
            .padding(Spacing.s16)
        }
        .frame(width: 280)
        .background(Palette.superficie)
    }
}

/// Soltar en la rejilla una tarjeta de la biblioteca: cae en el puesto más cercano.
struct LibraryDrop: ViewModifier {
    let isEnabled: Bool
    let widgets: [DashboardWidget]
    let add: (WidgetKind, Int?) -> Void
    @State private var width: CGFloat = 0

    func body(content: Content) -> some View {
        content
            .frame(minHeight: PanelGeometry.cellHeight)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            .dropDestination(for: String.self) { items, point in
                guard isEnabled, let kind = items.first.flatMap(WidgetKind.init(rawValue:)) else { return false }
                let sizes = widgets.map(\.size) + [.wide]
                let last = sizes.count - 1
                add(kind, PanelGeometry(width: width, columns: PanelGeometry.columns(for: width)).target(sizes, from: last, now: last, center: point))
                return true
            }
    }
}
#endif
