import SwiftUI
import STMCore
import STMUI

#if os(macOS)
/// La barra de la ventana: qué panel se ve, editarlo o apuntar algo; al editar, «Deshacer» y «Listo».
struct PanelToolbar: ToolbarContent {
    @Binding var sheet: PanelView.Sheet?
    @Binding var addingMovement: Bool

    @Environment(DashboardModel.self) private var dashboards
    @Environment(FinanceModel.self) private var finance

    var body: some ToolbarContent {
        ToolbarItem(placement: .navigation) { title }.withoutGlass()
        // Sin el título de la ventana, los botones se quedarían pegados al nombre.
        ToolbarItem(placement: .principal) { Spacer() }.withoutGlass()
        ToolbarItem(placement: .primaryAction) {
            // Liquid Glass desde macOS 26: los botones seguidos comparten una pieza.
            HStack(spacing: Spacing.s8) {
                if dashboards.isEditing { editing } else { viewing }
            }
            .cristalGroup(spacing: Spacing.s8)
        }
        .withoutGlass()
    }

    @ViewBuilder private var title: some View {
        let name = dashboards.current.name
        if dashboards.isEditing {
            Text("Editar «\(name)»").textStyle(.cabecera).padding(.horizontal, Spacing.s8)
        } else {
            Menu { PanelMenu(sheet: $sheet) } label: {
                HStack(spacing: Spacing.s4) {
                    Text(name).textStyle(.cabecera)
                    Image(systemName: "chevron.down").font(.system(size: 11, weight: .semibold)).accessibilityHidden(true)
                }
                .foregroundStyle(Palette.texto)
                .padding(.horizontal, Spacing.s8)
                .frame(height: STMUI.ControlSize.small)
                .contentShape(Rectangle())
            }
            .menuStyle(.button)
            .buttonStyle(.plain)
            .menuIndicator(.hidden)
            .help("Elegir panel")
        }
    }

    @ViewBuilder private var editing: some View {
        Button("Deshacer", systemImage: "arrow.uturn.backward") { dashboards.undoAnimated() }
            .buttonStyle(CircleButtonStyle(glass: true))
            .help("Deshacer")
            .disabled(!dashboards.canUndo)
        Button("Listo") { Task { await dashboards.finishEditing() } }
            .buttonStyle(PillButtonStyle(fill: Palette.contraste, foreground: Palette.sobreContraste, minHeight: STMUI.ControlSize.small))
    }

    @ViewBuilder private var viewing: some View {
        IncognitoButton()
            .buttonStyle(CircleButtonStyle(glass: true))
        Button("Editar") { dashboards.startEditing() }
            .buttonStyle(PillButtonStyle(fill: Palette.superficie, foreground: Palette.texto, minHeight: STMUI.ControlSize.small, glass: Palette.liquido))
            .help("Editar panel")
            .disabled(!dashboards.canEdit)
        Button { addingMovement = true } label: { Label("Añadir", systemImage: "plus").labelStyle(.titleAndIcon) }
            .buttonStyle(PillButtonStyle(fill: Palette.acento, foreground: Palette.sobreAcento, minHeight: STMUI.ControlSize.small,
                                         glass: Palette.liquidoAcento))
            .help("Nuevo movimiento")
            .accessibilityLabel("Nuevo movimiento")
            .disabled(finance.activeAccounts.isEmpty)
    }
}

extension ToolbarContent {
    /// Los botones ya traen su fondo: desde macOS 26 el sistema les pondría otro de vidrio detrás.
    @ToolbarContentBuilder
    func withoutGlass() -> some ToolbarContent {
        // CI compila con Xcode 16, que no conoce este modificador.
        #if compiler(>=6.2)
        if #available(macOS 26.0, *) { sharedBackgroundVisibility(.hidden) } else { self }
        #else
        self
        #endif
    }
}

extension View {
    /// El nombre del panel ya sale como menú. En macOS 14 no se puede quitar el título: ahí dice la sección.
    @ViewBuilder
    func panelWindowTitle(_ name: String) -> some View {
        if #available(macOS 15.0, *) {
            navigationTitle(name).toolbar(removing: .title)
        } else {
            navigationTitle(AppSection.summary.title)
        }
    }
}

/// «Mis paneles» en Mac: el menú del nombre.
struct PanelMenu: View {
    @Binding var sheet: PanelView.Sheet?
    @Environment(DashboardModel.self) private var dashboards

    var body: some View {
        ForEach(dashboards.all) { panel in
            Toggle(panel.name, isOn: Binding { panel.id == dashboards.current.id } set: { _ in dashboards.open(panel.id) })
        }
        Divider()
        Button("Cambiar nombre") { sheet = .rename(dashboards.current.id) }
            .disabled(!dashboards.canEdit)
        Button("Nuevo panel") { sheet = .new }
        Divider()
        DeletePanelButton(panel: dashboards.current, sheet: $sheet)
    }
}
#else
/// Cabecera del panel: su nombre abre «Mis paneles». Al editar, «Listo» guarda.
struct PanelHeader: View {
    @Binding var sheet: PanelView.Sheet?

    @Environment(DashboardModel.self) private var dashboards
    @AppStorage(DisplayPreferences.incognitoKey) private var incognito = false

    var body: some View {
        HStack(spacing: Spacing.s8) {
            if dashboards.isEditing {
                VStack(alignment: .leading, spacing: 2) {
                    WholeWordsText("Editar panel").textStyle(.encabezado).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
                    Text(dashboards.current.name).textStyle(.detalle).foregroundStyle(Palette.texto2)
                }
                Spacer(minLength: Spacing.s8)
                Button("Listo") { Task { await dashboards.finishEditing() } }
                    .buttonStyle(PillButtonStyle.contrast)
            } else {
                Button { sheet = .panels } label: {
                    HStack(spacing: Spacing.s8) {
                        WholeWordsText(dashboards.current.name).textStyle(.titulo).lineLimit(2).multilineTextAlignment(.leading)
                        Image(systemName: "chevron.down").font(.system(size: 17, weight: .semibold)).accessibilityHidden(true)
                    }
                    .foregroundStyle(Palette.texto)
                    .frame(minHeight: ControlSize.hitTarget)
                    // Con cristal, la cabecera no lleva banda: el nombre es un botón suelto de cristal.
                    .padding(.horizontal, Cristal.isOn ? Spacing.s16 : 0)
                    .cristal(Palette.liquido, solid: .clear, in: Capsule(), interactive: true)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(.isHeader)
                .accessibilityHint("Elegir panel")
                Spacer(minLength: Spacing.s8)
                moreMenu
            }
        }
        .padding(.horizontal, Spacing.s16)
        .padding(.top, Spacing.s8)
        .frame(minHeight: 56)
    }

    private var moreMenu: some View {
        Menu {
            Button("Editar panel", systemImage: "rectangle.3.group") { dashboards.startEditing() }
                .disabled(!dashboards.canEdit)
            Button("Cambiar nombre", systemImage: "pencil") { sheet = .rename(dashboards.current.id) }
                .disabled(!dashboards.canEdit)
            Divider()
            // Va separado porque cambia toda la app, no solo este panel.
            Button(incognito ? "Mostrar importes" : "Ocultar importes", systemImage: incognito ? "eye" : "eye.slash") { incognito.toggle() }
        } label: {
            Label("Más opciones de \(dashboards.current.name)", systemImage: "ellipsis")
        }
        .menuStyle(.button)
        .buttonStyle(CircleButtonStyle(glass: true))
    }
}

/// Abajo mientras se edita, en lugar de la barra de navegación.
struct PanelEditBar: View {
    let add: () -> Void
    @Environment(DashboardModel.self) private var dashboards

    var body: some View {
        HStack(spacing: Spacing.s8) {
            Button(action: add) { Label("Añadir widget", systemImage: "plus") }
                .buttonStyle(PrimaryButtonStyle())
            Button("Deshacer", systemImage: "arrow.uturn.backward") { dashboards.undoAnimated() }
                .buttonStyle(CircleButtonStyle())
                .disabled(!dashboards.canUndo)
        }
        .padding(.horizontal, Spacing.s16)
        .padding(.vertical, Spacing.s12)
    }
}
#endif

extension DashboardModel {
    /// Lo deshecho vuelve a su sitio con el mismo movimiento con el que se fue.
    func undoAnimated() {
        #if os(macOS)
        let reduceMotion = NSWorkspace.shared.accessibilityDisplayShouldReduceMotion
        #else
        let reduceMotion = UIAccessibility.isReduceMotionEnabled
        #endif
        withAnimation(reduceMotion ? nil : Motion.reacomodo) { undo() }
    }
}
