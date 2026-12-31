import SwiftUI
import STMCore
import STMUI

/// «Quién puede usar mi clave»: el interruptor, lo gastado entre todos y las personas. Solo se llega si el servidor dice que la
/// cuenta es la del dueño, y cada llamada la vuelve a comprobar él.
struct AIPanelView: View {
    private enum Sheet: Identifiable {
        case add
        case person(SharedAIPerson)
        var id: String { if case .person(let person) = self { person.id.uuidString } else { "add" } }
    }

    @Environment(SessionModel.self) private var session
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var sheet: Sheet?
    @State private var isSwitching = false
    @State private var switchError: String?
    @State private var isReloading = false
    /// A quién se acaba de dar acceso, para decirlo.
    @State private var granted: SharedAIGrant?
    @State private var revokeError: String?

    private var ai: AIModel { session.ai }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                if let panel = ai.panel, !ai.panelFailed {
                    content(panel)
                } else if ai.panelFailed {
                    AINotice(systemImage: "exclamationmark.circle", title: String(localized: "No podemos cargar los accesos"),
                             detail: String(localized: "Los límites siguen activos. No ha cambiado nada.")) {
                        Button("Reintentar") { reload() }.buttonStyle(PillButtonStyle.contrast).disabled(isReloading)
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity, minHeight: 120)
                }
            }
            .pageLayout()
        }
        .background(Palette.fondo)
        .navigationTitle("Quién puede usar mi clave")
        #if os(iOS)
        // El título grande no pasa de una línea: con la letra más grande se cortaría.
        .navigationBarTitleDisplayMode(dynamicTypeSize.isAccessibilitySize ? .inline : .automatic)
        #endif
        .task { await ai.loadPanel() }
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .add: AIGrantView { granted = $0 }
            case .person(let person): AIPersonView(person: person, period: ai.panel?.period ?? SharedAIPeriod())
            }
        }
        .overlay(alignment: .bottom) { confirmation }
    }

    private func reload() {
        isReloading = true
        Task {
            await ai.loadPanel()
            isReloading = false
        }
    }

    @ViewBuilder
    private func content(_ panel: SharedAIPanel) -> some View {
        if panel.isKeyRejected {
            AINotice(systemImage: "exclamationmark.circle", title: String(localized: "Anthropic no acepta la clave del servidor"),
                     detail: String(localized: "Nadie puede usar la IA. Cambia la clave en el servidor; aquí no se puede."), tone: .error)
        }
        VStack(alignment: .leading, spacing: Spacing.s8) {
            AIToggle(title: String(localized: "Clave encendida"), detail: String(localized: "Al apagarla, nadie puede usarla. Tú tampoco."),
                     isOn: Binding { panel.isActive } set: { turn($0) })
                .disabled(isSwitching)
            ErrorText(message: switchError)
        }
        .card()
        if !panel.isActive {
            AINotice(systemImage: "info.circle", title: String(localized: "La IA está apagada para todos"),
                     detail: String(localized: "Siguen guardados los accesos y los límites. Quien tenga su propia clave puede seguir usándola."),
                     tone: .info)
        }
        spending(panel).card()
        people(panel).card()
    }

    private func turn(_ active: Bool) {
        guard !isSwitching else { return }
        isSwitching = true
        switchError = nil
        Task {
            let done = await ai.setActive(active)
            isSwitching = false
            if done {
                if !active { AccessibilityNotification.Announcement(String(localized: "La IA está apagada para todos")).post() }
                return
            }
            let message = active ? String(localized: "No se ha podido encender. Prueba otra vez.") : String(localized: "No se ha podido apagar. Prueba otra vez.")
            switchError = message
            AccessibilityNotification.Announcement(message).post()
        }
    }

    private func spending(_ panel: SharedAIPanel) -> some View {
        let isAlone = !panel.people.contains { !$0.isOwner }
        let renewal = panel.period.renewalSentence()
        return AISpending(title: panel.period.monthName.map { String(localized: "Gasto en \($0)") } ?? String(localized: "Gasto este mes"),
                          spentCents: panel.spentCents, limitCents: panel.limitCents,
                          note: (isAlone ? String(localized: "Quedan \(Dollars.text(panel.leftCents)).")
                              : String(localized: "Quedan \(Dollars.text(panel.leftCents)) entre todos.")) + renewal,
                          spokenNote: (isAlone ? String(localized: "Quedan \(Dollars.spoken(panel.leftCents)).")
                              : String(localized: "Quedan \(Dollars.spoken(panel.leftCents)) entre todos.")) + renewal)
    }

    @ViewBuilder
    private func people(_ panel: SharedAIPanel) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            if panel.people.contains(where: { !$0.isOwner }) {
                Text("Personas").textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
                ForEach(panel.people) { person in
                    if person.id != panel.people.first?.id { Divider().overlay(Palette.borde) }
                    if person.isOwner {
                        AIPersonRow(person: person)
                    } else {
                        Button { sheet = .person(person) } label: { AIPersonRow(person: person) }.buttonStyle(.plain)
                    }
                }
            } else {
                Text("Solo la usas tú").textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
                Text("Añade a alguien por su usuario. Podrá usar la IA sin poner ninguna clave.").textStyle(.cuerpo).foregroundStyle(Palette.texto2)
            }
            Button { sheet = .add } label: {
                Label("Añadir a alguien", systemImage: "person.badge.plus").frame(maxWidth: .infinity)
            }
            .buttonStyle(PillButtonStyle.contrast)
            .padding(.top, Spacing.s4)
        }
    }

    /// Quién ha entrado: el usuario es del primero que lo coge, así que se enseña su nombre y se puede quitar.
    @ViewBuilder private var confirmation: some View {
        if let revokeError {
            Snackbar(text: revokeError, isError: true) { self.revokeError = nil }
        } else if let granted {
            Snackbar(text: String(localized: "\(granted.name.map { "\($0) (\(granted.username))" } ?? granted.username) ya puede usar tu clave."),
                     isDone: true,
                     undo: {
                self.granted = nil
                Task {
                    do { try await ai.revoke(granted.id) } catch { revokeError = String(localized: "No se ha podido quitar el acceso. Prueba otra vez.") }
                }
            }, actionTitle: String(localized: "Quitar"), stays: true, close: { self.granted = nil })
        }
    }
}

/// Una persona con acceso: su nombre, su límite y lo gastado este mes.
private struct AIPersonRow: View {
    let person: SharedAIPerson

    private var title: String { person.isOwner ? String(localized: "\(person.displayName) (tú)") : person.displayName }

    /// Con nombre visible, también el usuario: es con el que se le da el acceso.
    private var detail: String {
        let limit = person.limitCents.map {
            person.isAtLimit ? String(localized: "Ha llegado a su límite de \(Dollars.short($0))") : String(localized: "Límite de \(Dollars.short($0))")
        } ?? String(localized: "Sin límite propio")
        return person.displayName == person.username ? limit : "\(person.username) · \(limit)"
    }

    private var spoken: String {
        let name = person.displayName == person.username ? title : "\(title), \(person.username)"
        guard let limit = person.limitCents else {
            return String(localized: "\(name). \(Dollars.spoken(person.spentCents)) gastados, sin límite propio.")
        }
        return person.isAtLimit ? String(localized: "\(name). Ha llegado a su límite de \(Dollars.spokenShort(limit)).")
            : String(localized: "\(name). \(Dollars.spoken(person.spentCents)) gastados, límite de \(Dollars.spokenShort(limit)).")
    }

    var body: some View {
        HStack(spacing: Spacing.s12) {
            Text(verbatim: String(person.displayName.prefix(1)).uppercased()).textStyle(.detalleFuerte).foregroundStyle(Palette.texto)
                .lineLimit(1).minimumScaleFactor(0.5)
                .frame(width: 36, height: 36)
                .background(Palette.relleno, in: Circle())
            BesideOrBelow {
                VStack(alignment: .leading, spacing: 2) {
                    WholeWordsText(title).textStyle(.cuerpoFuerte).foregroundStyle(Palette.texto)
                    Text(detail).textStyle(.detalle).foregroundStyle(person.isAtLimit ? Palette.error : Palette.texto2)
                }
                .multilineTextAlignment(.leading)
                WholeWordsText(Dollars.text(person.spentCents)).numberStyle(.cuerpoFuerte).foregroundStyle(Palette.texto)
            }
            if !person.isOwner {
                Image(systemName: "chevron.right").font(.system(size: 14, weight: .semibold)).foregroundStyle(Palette.texto2)
            }
        }
        .frame(minHeight: 52)
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken)
    }
}

/// «Añadir a alguien»: su usuario exacto y su límite al mes.
struct AIGrantView: View {
    let onGranted: (SharedAIGrant) -> Void

    @Environment(SessionModel.self) private var session
    @Environment(\.dismiss) private var dismiss
    @State private var username = ""
    @State private var limit = "\(SharedAILimit.defaultDollars)"
    @State private var issue: (field: AIPanelIssue.Field, message: String)?
    @State private var isWorking = false
    @FocusState private var focus: AIPanelIssue.Field?

    var body: some View {
        PanelSheet(title: String(localized: "Añadir a alguien")) {
            VStack(alignment: .leading, spacing: Spacing.s16) {
                AIPanelField(label: String(localized: "Usuario"), text: $username, focus: $focus, field: .username, issue: issue,
                             help: String(localized: "El que usa para entrar en Save the Money."), submit: submit)
                AIPanelField(label: String(localized: "Límite al mes, en dólares"), text: $limit, focus: $focus, field: .limit, issue: issue,
                             help: String(localized: "Entre 1 y 100. Puedes cambiarlo cuando quieras."), submit: submit)
                AIFootnote(text: String(localized: "Verás cuánto gasta, pero no qué importa. Cada persona lo sabrá antes de usarla."), systemImage: "info.circle")
                if let issue, issue.field == .none { ErrorText(message: issue.message) }
            }
        } footer: {
            ButtonPair {
                CancelButton { dismiss() } label: { WholeWordsText("Cancelar") }.buttonStyle(SecondaryButtonStyle())
                Button(action: submit) { WholeWordsText(isWorking ? "Guardando…" : "Dar acceso") }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(isWorking || username.trimmingCharacters(in: .whitespaces).isEmpty)
            }
        }
        .asksBeforeLeaving(username, limit)
    }

    private func submit() {
        guard !isWorking else { return }
        issue = nil
        guard let name = try? Username(username, forSignIn: true) else { return show(AIPanelIssue.of(SharedAIPanelError.notFound)) }
        guard let cents = SharedAILimit.cents(limit) else { return show(AIPanelIssue.of(SharedAIPanelError.invalidAmount)) }
        isWorking = true
        Task {
            defer { isWorking = false }
            do {
                onGranted(try await session.ai.grant(to: name.value, limitCents: cents))
                dismiss()
            } catch {
                show(AIPanelIssue.of(error))
            }
        }
    }

    private func show(_ found: (field: AIPanelIssue.Field, message: String)) {
        issue = found
        if found.field != .none { focus = found.field }
        AccessibilityNotification.Announcement(found.message).post()
    }
}

/// Una persona con acceso: lo gastado, su límite y «Quitar acceso».
struct AIPersonView: View {
    let person: SharedAIPerson
    let period: SharedAIPeriod

    @Environment(SessionModel.self) private var session
    @Environment(\.dismiss) private var dismiss
    @State private var limit: String
    @State private var issue: (field: AIPanelIssue.Field, message: String)?
    @State private var isWorking = false
    @State private var confirmingRevoke = false
    @FocusState private var focus: AIPanelIssue.Field?

    init(person: SharedAIPerson, period: SharedAIPeriod) {
        self.person = person
        self.period = period
        _limit = State(initialValue: person.limitCents.map(Dollars.rounded) ?? "")
    }

    var body: some View {
        PanelSheet(title: person.displayName, detail: String(localized: "Puede usar tu clave")) {
            VStack(alignment: .leading, spacing: Spacing.s16) {
                if let current = person.limitCents {
                    let left = max(0, current - person.spentCents), renewal = period.renewalSentence()
                    AISpending(title: period.monthName.map { String(localized: "Gasto en \($0)") } ?? String(localized: "Gasto este mes"),
                               spentCents: person.spentCents, limitCents: current,
                               note: String(localized: "Le quedan \(Dollars.text(left)).") + renewal,
                               spokenNote: String(localized: "Le quedan \(Dollars.spoken(left)).") + renewal)
                }
                AIPanelField(label: String(localized: "Límite al mes, en dólares"), text: $limit, focus: $focus, field: .limit, issue: issue,
                             help: period.nextMonthName.map { String(localized: "Si pones menos de lo gastado, no podrá pedir más hasta \($0).") }
                                 ?? String(localized: "Si pones menos de lo gastado, no podrá pedir más hasta el mes que viene."), submit: save)
                if let issue, issue.field == .none { ErrorText(message: issue.message) }
            }
        } footer: {
            ButtonPair {
                Button { confirmingRevoke = true } label: { WholeWordsText("Quitar acceso") }
                    .buttonStyle(SecondaryButtonStyle(isDestructive: true))
                    .disabled(isWorking)
                Button(action: save) { WholeWordsText(isWorking ? "Guardando…" : "Guardar") }.buttonStyle(PrimaryButtonStyle()).disabled(isWorking)
            }
        }
        .alert("¿Quitar el acceso a \(person.displayName)?", isPresented: $confirmingRevoke) {
            Button("Cancelar", role: .cancel) {}
            Button("Quitar", role: .destructive) { run { try await session.ai.revoke(person.id) } }
        } message: {
            Text(period.monthName.map {
                String(localized: "Dejará de usar tu clave al momento. Sus datos no cambian. Lo que ha gastado sigue contando en \($0).")
            } ?? String(localized: "Dejará de usar tu clave al momento. Sus datos no cambian. Lo que ha gastado sigue contando este mes."))
        }
        .asksBeforeLeaving(FormAmount(limit))
    }

    private func save() {
        guard let cents = SharedAILimit.cents(limit) else { return show(AIPanelIssue.of(SharedAIPanelError.invalidAmount)) }
        run { try await session.ai.setLimit(person.id, limitCents: cents) }
    }

    private func run(_ change: @escaping () async throws -> Void) {
        guard !isWorking else { return }
        issue = nil
        isWorking = true
        Task {
            defer { isWorking = false }
            do {
                try await change()
                dismiss()
            } catch SharedAIPanelError.notFound {
                show((.none, String(localized: "Esta persona ya no tiene acceso.")))
                await session.ai.loadPanel()
            } catch {
                show(AIPanelIssue.of(error))
            }
        }
    }

    private func show(_ found: (field: AIPanelIssue.Field, message: String)) {
        issue = found
        if found.field != .none { focus = found.field }
        AccessibilityNotification.Announcement(found.message).post()
    }
}

/// Lo que no ha aceptado el servidor al cambiar los accesos, y en qué campo se dice.
enum AIPanelIssue {
    enum Field { case username, limit, none }

    static func of(_ error: any Error) -> (field: Field, message: String) {
        switch error {
        case SharedAIPanelError.notFound: (.username, String(localized: "No hay ninguna cuenta con ese usuario."))
        case SharedAIPanelError.alreadyHasAccess: (.username, String(localized: "Esta persona ya tiene acceso."))
        case SharedAIPanelError.invalidAmount: (.limit, String(localized: "Pon una cantidad entre 1 y 100."))
        case AppError.network: (.none, AppError.network.text ?? "")
        default: (.none, String(localized: "No se ha podido guardar. Prueba otra vez."))
        }
    }
}

/// Un campo de las hojas del panel: con su error debajo o, si no hay, su ayuda.
private struct AIPanelField: View {
    let label: String
    @Binding var text: String
    var focus: FocusState<AIPanelIssue.Field?>.Binding
    let field: AIPanelIssue.Field
    let issue: (field: AIPanelIssue.Field, message: String)?
    let help: String
    let submit: () -> Void

    var body: some View {
        let error = issue?.field == field ? issue?.message : nil
        VStack(alignment: .leading, spacing: Spacing.s8) {
            LabeledField(label: label) {
                TextField(label, text: $text, prompt: Text(verbatim: ""))
                    .plainIdentifierInput()
                    #if os(iOS)
                    .keyboardType(field == .limit ? .decimalPad : .default)
                    #endif
                    .focused(focus, equals: field)
                    .onSubmit(submit)
                    .accessibilityLabel(error.map { "\(label). \($0)" } ?? label)
            }
            if let error { ErrorText(message: error) } else { Text(help).textStyle(.detalle).foregroundStyle(Palette.texto2) }
        }
    }
}
