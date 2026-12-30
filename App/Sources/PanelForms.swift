import SwiftUI
import STMCore
import STMUI

/// «Nuevo panel»: su nombre y con qué empieza. Solo ofrece plantillas con tarjetas que ya existen.
struct NewPanelView: View {
    private enum Start: CaseIterable { case empty, template, copy }

    @Environment(UndoCenter.self) private var undo
    @Environment(DashboardModel.self) private var dashboards
    @Environment(\.dismiss) private var dismiss
    /// El mismo en cada intento: si se pierde la respuesta, repetir no crea dos.
    @State private var id = UUID()
    @State private var name = ""
    @State private var isTouched = false
    @State private var start = Start.template
    @State private var error: String?
    @State private var isWorking = false

    var body: some View {
        PanelSheet(title: String(localized: "Nuevo panel")) {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                NameField(label: String(localized: "Nombre"), name: $name, help: String(localized: "Hasta \(Dashboard.maxNameLength) letras."),
                               error: isTouched ? Dashboard.nameIssue(name)?.text : nil, submit: create)
                    .onChange(of: name) { isTouched = true }
                Text("Empezar con").textStyle(.cuerpoFuerte).accessibilityAddTraits(.isHeader)
                ForEach(Start.allCases, id: \.self) { option($0) }
                ErrorText(message: error)
            }
        } footer: {
            Button("Crear panel", action: create).buttonStyle(PrimaryButtonStyle()).disabled(isWorking)
        }
        .asksBeforeLeaving(name, start)
    }

    private func widgets(_ start: Start) -> [DashboardWidget] {
        switch start {
        case .empty: []
        case .template: DashboardModel.starterWidgets()
        case .copy: dashboards.current.widgets
        }
    }

    private func texts(_ start: Start) -> (title: String, detail: String) {
        switch start {
        case .empty: (String(localized: "Vacío"), String(localized: "Eliges tú cada widget"))
        case .template: (DashboardModel.starterName, String(localized: "Saldo, presupuesto y tarjetas"))
        case .copy: (String(localized: "Copia de «\(dashboards.current.name)»"), dashboards.current.widgetCount)
        }
    }

    private func option(_ option: Start) -> some View {
        let isChosen = start == option, texts = texts(option)
        let shape = RoundedRectangle(cornerRadius: Radius.interior, style: .continuous)
        return Button { start = option } label: {
            HStack(spacing: Spacing.s12) {
                if option == .empty {
                    Image(systemName: "plus").font(.system(size: 18)).frame(width: 52, height: 52).background(ControlFill(), in: Circle())
                } else {
                    PanelThumbnail(widgets: widgets(option), isActive: isChosen)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(texts.title).textStyle(.cuerpoFuerte)
                    Text(texts.detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                Image(systemName: isChosen ? "largecircle.fill.circle" : "circle")
                    .font(.system(size: 22))
                    .foregroundStyle(isChosen ? Palette.texto : Palette.bordeControl)
                    .accessibilityHidden(true)
            }
            .padding(Spacing.s12)
            .contentShape(shape)
            .overlay(shape.strokeBorder(isChosen ? Palette.texto : Palette.borde, lineWidth: isChosen ? 2 : 1))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isChosen ? .isSelected : [])
    }

    private func create() {
        isTouched = true
        guard Dashboard.nameIssue(name) == nil, !isWorking else { return }
        Task {
            isWorking = true
            defer { isWorking = false }
            if await dashboards.create(id: id, name: name, widgets: widgets(start)) {
                undo.forget()
                dismiss()
            } else {
                error = dashboards.error
            }
        }
    }
}

/// «Cambiar nombre».
struct RenamePanelSheet: View {
    let panelId: UUID

    @Environment(DashboardModel.self) private var dashboards
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var error: String?
    @State private var isWorking = false

    var body: some View {
        let issue = Dashboard.nameIssue(name)
        PanelSheet(title: String(localized: "Cambiar nombre"), detail: String(localized: "Solo lo ves tú.")) {
            NameField(label: String(localized: "Nombre del panel"), name: $name, error: error ?? issue?.text, submit: save)
        } footer: {
            ButtonPair {
                CancelButton { dismiss() } label: { WholeWordsText("Cancelar") }.buttonStyle(SecondaryButtonStyle())
                Button(action: save) { WholeWordsText("Guardar") }.buttonStyle(PrimaryButtonStyle()).disabled(issue != nil || isWorking)
            }
        }
        .onAppear { name = dashboards.all.first { $0.id == panelId }?.name ?? "" }
        .asksBeforeLeaving(name)
    }

    private func save() {
        guard Dashboard.nameIssue(name) == nil, !isWorking else { return }
        Task {
            isWorking = true
            defer { isWorking = false }
            if await dashboards.rename(panelId, to: name) { dismiss() } else { error = dashboards.error }
        }
    }
}

/// «Borrar panel»: siempre pregunta. Si falla sigue abierta, dice por qué y deja reintentar.
struct DeletePanelSheet: View {
    let panel: Dashboard
    /// Con lo que hay que decir cuando ya está borrado.
    let onDeleted: (String) -> Void

    @Environment(DashboardModel.self) private var dashboards
    @Environment(\.dismiss) private var dismiss
    @State private var error: String?
    @State private var isWorking = false

    var body: some View {
        PanelSheet(title: String(localized: "¿Borrar «\(panel.name)»?")) {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                Text(Self.warning(widgets: panel.visible.count)).textStyle(.cuerpo).foregroundStyle(Palette.texto2)
                if let error {
                    Label(error, systemImage: "exclamationmark.circle")
                        .textStyle(.detalleFuerte)
                        .foregroundStyle(Palette.error)
                        .padding(Spacing.s12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Palette.errorSuave, in: RoundedRectangle(cornerRadius: Radius.interior, style: .continuous))
                }
            }
        } footer: {
            ButtonPair {
                Button { dismiss() } label: { WholeWordsText("Cancelar") }.buttonStyle(SecondaryButtonStyle())
                Button(action: delete) { WholeWordsText(error == nil ? "Borrar" : "Reintentar") }
                    .buttonStyle(SecondaryButtonStyle(isDestructive: true))
                    .disabled(isWorking)
            }
        }
    }

    static func warning(widgets: Int) -> String {
        widgets == 0 ? String(localized: "Se borra el panel. Tus datos no se borran. No se puede deshacer.")
                     : String(localized: "Se borra el panel, con sus \(widgets) widgets. Tus datos no se borran. No se puede deshacer.")
    }

    private func delete() {
        guard !isWorking else { return }
        Task {
            isWorking = true
            defer { isWorking = false }
            let wasOpen = dashboards.current.id == panel.id
            guard await dashboards.delete(panel.id) else {
                let reason = dashboards.error == AppError.network.text ? String(localized: "Revisa la conexión.") : dashboards.error ?? ""
                let text = String(localized: "No se ha borrado. \(reason)")
                error = text
                AccessibilityNotification.Announcement(text).post()
                return
            }
            dismiss()
            onDeleted(wasOpen ? String(localized: "Panel «\(panel.name)» borrado. Ahora ves «\(dashboards.current.name)».")
                              : String(localized: "Panel «\(panel.name)» borrado"))
        }
    }
}

/// Un nombre o una nota, con su etiqueta encima y la ayuda o el error debajo.
struct NameField: View {
    let label: String
    @Binding var name: String
    var help: String?
    var systemImage: String?
    /// Se escribe nada más abrir la hoja.
    var startsFocused = true
    /// Más de una: crece con lo que se escribe, hasta estas líneas.
    var maxLines = 1
    let error: String?
    let submit: () -> Void
    @FocusState private var isFocused: Bool

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: Radius.interior, style: .continuous)
        VStack(alignment: .leading, spacing: Spacing.s8) {
            Text(label).textStyle(.detalleFuerte).accessibilityHidden(true)
            HStack(spacing: Spacing.s8) {
                if let systemImage { Image(systemName: systemImage).frame(width: 20).accessibilityHidden(true) }
                TextField(label, text: $name, prompt: Text(verbatim: ""), axis: maxLines > 1 ? .vertical : .horizontal)
                    .textFieldStyle(.plain)
                    .lineLimit(maxLines)
                    .padding(.vertical, maxLines > 1 ? Spacing.s12 : 0)
                    .font(TextStyle.cuerpo.font)
                    .submitLabel(.done)
                    .accessibilityLabel(label)
                    .focused($isFocused)
                    .onSubmit(submit)
                if error != nil { Image(systemName: "exclamationmark.circle").foregroundStyle(Palette.error).accessibilityHidden(true) }
            }
            .padding(.horizontal, Spacing.s16)
            .frame(minHeight: ControlSize.large)
            .overlay(shape.strokeBorder(error != nil ? Palette.error : isFocused ? Palette.foco : Palette.bordeControl,
                                        lineWidth: isFocused || error != nil ? 2 : 1))
            if let text = error ?? help {
                Text(text).textStyle(.detalle).foregroundStyle(error == nil ? Palette.texto2 : Palette.error)
            }
        }
        .onAppear { if startsFocused { isFocused = true } }
    }
}
