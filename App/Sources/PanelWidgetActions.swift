import SwiftUI
import STMCore
import STMUI

/// Todo lo que se hace con una tarjeta arrastrando, sin arrastrar: lo usan el menú de Mac, el teclado y VoiceOver. En iPhone,
/// el dedo tiene lo mismo en `WidgetSheet`.
struct WidgetActions {
    enum Change {
        case move(Int), resize(WidgetSize), transfer(UUID), remove
    }

    let widget: DashboardWidget
    let title: String
    /// Su puesto entre las que se ven, desde 0.
    let index: Int
    let count: Int
    /// Los otros paneles de la persona.
    let others: [Dashboard]
    let apply: (Change, UUID) -> Void

    func callAsFunction(_ change: Change) { apply(change, widget.id) }
}

/// Las opciones de una tarjeta, con sus atajos. Los atajos los atiende `WidgetAccess` en la tarjeta que tiene el foco: aquí solo
/// se enseñan.
struct WidgetMenu: View {
    let actions: WidgetActions

    var body: some View {
        Button("Mover antes", systemImage: "arrow.up") { actions(.move(actions.index - 1)) }
            .keyboardShortcut(.leftArrow, modifiers: .option)
            .disabled(actions.index == 0)
        Button("Mover después", systemImage: "arrow.down") { actions(.move(actions.index + 1)) }
            .keyboardShortcut(.rightArrow, modifiers: .option)
            .disabled(actions.index == actions.count - 1)
        Divider()
        ForEach(Array(WidgetSize.allCases.enumerated()), id: \.element) { index, size in
            Toggle("Tamaño \(size.label)", isOn: Binding { actions.widget.size == size } set: { _ in actions(.resize(size)) })
                .keyboardShortcut(KeyEquivalent(Character("\(index + 1)")), modifiers: .option)
        }
        Divider()
        Menu("Pasar a otro panel", systemImage: "rectangle.3.group") {
            ForEach(actions.others) { panel in
                Button(panel.name) { actions(.transfer(panel.id)) }
            }
        }
        .disabled(actions.others.isEmpty)
        Button("Quitar del panel", systemImage: "trash", role: .destructive) { actions(.remove) }
    }
}

/// Los mandos de la cabecera de una tarjeta mientras se edita: su tamaño y «Más opciones». En 1x1 solo cabe el segundo.
struct CardControls: View {
    let actions: WidgetActions
    let tone: CardTone
    /// En iPhone, las opciones van en una hoja.
    let openSheet: () -> Void

    var body: some View {
        if actions.widget.size != .small {
            control { WidgetMenu(actions: actions) } label: {
                HStack(spacing: Spacing.s4) {
                    Image(systemName: "arrow.up.left.and.arrow.down.right").font(.system(size: 11, weight: .semibold))
                    Text("\(actions.widget.size.columns)×\(actions.widget.size.rows)").textStyle(.detalleFuerte).fixedSize()
                }
                .padding(.horizontal, Spacing.s12)
                .frame(height: ControlSize.small)
                .background(tone.inner, in: Capsule())
            }
            .accessibilityLabel("Tamaño de \(actions.title): \(actions.widget.size.spokenLabel). Cambiar")
        }
        control { WidgetMenu(actions: actions) } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 14, weight: .semibold))
                .frame(width: ControlSize.small, height: ControlSize.small)
                .background(tone.inner, in: Circle())
        }
        .accessibilityLabel("Más opciones de \(actions.title)")
    }

    private func control(@ViewBuilder menu: () -> some View, @ViewBuilder label: () -> some View) -> some View {
        #if os(macOS)
        Menu(content: menu, label: label)
            .menuStyle(.button)
            .buttonStyle(.plain)
            .menuIndicator(.hidden)
            .fixedSize()
        #else
        // Se ven de 32 y su zona táctil es de 44.
        Button(action: openSheet) { label().contentShape(Rectangle().inset(by: -6)) }
            .buttonStyle(.plain)
        #endif
    }
}

/// Lo que se puede hacer con una tarjeta sin tocarla ni arrastrarla: acciones de VoiceOver, y en Mac además el menú
/// contextual, el foco y los atajos.
struct WidgetAccess: ViewModifier {
    let actions: WidgetActions
    let isEditing: Bool
    let isLifted: Bool
    let canEdit: Bool
    @FocusState.Binding var focused: UUID?
    let open: () -> Void
    let openOptions: () -> Void

    func body(content: Content) -> some View {
        #if os(macOS)
        // Al arrastrarla manda el borde de acento.
        let isFocused = focused == actions.widget.id && !isLifted
        accessible(content)
            .contextMenu { if canEdit { WidgetMenu(actions: actions) } }
            .focusable()
            .focused($focused, equals: actions.widget.id)
            .focusEffectDisabled()
            .overlay {
                // Anillo de 3 a 2 puntos de la tarjeta.
                if isFocused {
                    RoundedRectangle(cornerRadius: Radius.tarjeta + 5, style: .continuous)
                        .strokeBorder(Palette.foco, lineWidth: 3).padding(-5).allowsHitTesting(false)
                }
            }
            .help(isEditing ? "" : String(localized: "Abrir \(actions.title)\nCon el teclado: Intro abre, ⌥ y flechas mueven, ⌥ 1, 2 y 3 cambian el tamaño."))
            .onKeyPress(phases: .down) { press in handle(press) ? .handled : .ignored }
        #else
        accessible(content)
        #endif
    }

    @ViewBuilder
    private func accessible(_ content: Content) -> some View {
        if isEditing || (canEdit && !Self.needsEditing) {
            content.modifier(EditingElement(actions: actions, isEditing: isEditing, openOptions: openOptions)).accessibilityActions {
                if actions.index > 0 { Button("Mover antes") { actions(.move(actions.index - 1)) } }
                if actions.index < actions.count - 1 { Button("Mover después") { actions(.move(actions.index + 1)) } }
                ForEach(WidgetSize.allCases.filter { $0 != actions.widget.size }, id: \.self) { size in
                    Button("Tamaño: \(size.spokenLabel)") { actions(.resize(size)) }
                }
                ForEach(actions.others) { panel in
                    Button("Pasar a \(panel.name)") { actions(.transfer(panel.id)) }
                }
                Button("Quitar del panel") { actions(.remove) }
            }
            .accessibilityValue("Tarjeta \(actions.index + 1) de \(actions.count)")
        } else {
            content
        }
    }

    #if os(macOS)
    private static let needsEditing = false

    private func handle(_ press: KeyPress) -> Bool {
        if press.key == .return, !isEditing {
            open()
            return true
        }
        guard canEdit, press.modifiers.contains(.option) else { return false }
        switch press.key {
        case .leftArrow, .upArrow: if actions.index > 0 { actions(.move(actions.index - 1)) }
        case .rightArrow, .downArrow: if actions.index < actions.count - 1 { actions(.move(actions.index + 1)) }
        case "1": actions(.resize(.small))
        case "2": actions(.resize(.wide))
        case "3": actions(.resize(.large))
        default: return false
        }
        return true
    }
    #else
    /// En iPhone solo se cambia el panel desde «Editar panel».
    private static let needsEditing = true
    #endif
}

/// Al editar, una tarjeta es un solo elemento: importa cuál es, cuánto ocupa y dónde está. En iPhone, activarla abre sus opciones.
private struct EditingElement: ViewModifier {
    let actions: WidgetActions
    let isEditing: Bool
    let openOptions: () -> Void

    func body(content: Content) -> some View {
        if isEditing {
            content
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(actions.title), \(actions.widget.size.spokenLabel)")
                #if os(iOS)
                .accessibilityAddTraits(.isButton)
                .accessibilityAction(.default, openOptions)
                #endif
        } else {
            content
        }
    }
}
