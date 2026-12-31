import SwiftUI
import STMCore
import STMUI

/// Ajustes › IA (ORC-550): si se puede usar, con qué clave, lo gastado y qué se envía. Quien no tiene acceso a la compartida ve
/// solo lo de su clave: nada dice que otras personas lo tienen.
struct AISettingsView: View {
    @Environment(SessionModel.self) private var session
    @State private var puttingKey = false
    @State private var confirmingRemove = false
    @State private var checkError: String?
    @State private var isChecking = false

    private var ai: AIModel { session.ai }

    var body: some View {
        Group {
            if ai.source == nil, !ai.isUnknown {
                AIKeyView(pushed: true)
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: Spacing.s12) { content }
                        .pageLayout()
                }
            }
        }
        .background(Palette.fondo)
        .navigationTitle("IA")
        .task { await ai.loadStatus(); await ai.loadPanel() }
        .onDisappear { ai.dismissOffer() }
        .sheet(isPresented: $puttingKey) { AIKeySheet() }
        .alert("¿Quitar la clave?", isPresented: $confirmingRemove) {
            Button("Cancelar", role: .cancel) {}
            Button("Quitar", role: .destructive) { ai.removeKey() }
        } message: {
            Text(ai.isAuthorized
                 ? "La IA pasará a usar la compartida. En Anthropic la clave sigue activa: si ya no la usas, bórrala también allí."
                 : "La IA deja de funcionar en este dispositivo. En Anthropic la clave sigue activa: si ya no la usas, bórrala también allí.")
        }
    }

    @ViewBuilder private var content: some View {
        // Con clave propia sí hay qué enseñar, aunque no se sepa lo de la compartida.
        if ai.isUnknown, ai.ownKey == nil {
            if ai.statusFailed {
                notLoaded
                ownKeyRow
            } else {
                ProgressView().frame(maxWidth: .infinity, minHeight: 120)
            }
        } else {
            if ai.status == nil, ai.statusFailed { notLoaded }
            if ai.offersShared {
                AINotice(systemImage: "info.circle", title: String(localized: "Ya puedes usar la IA sin tu clave"),
                         detail: String(localized: "De momento sigues con la tuya. Cambia cuando quieras."), tone: .info)
            }
            if lostShared { lostSharedNotice }
            if ai.source == .own { AIAccountNotice(notice: ai.accountNotice, isSaved: true) }
            if ai.isAuthorized, ai.ownKey == nil { ready }
            if showsChoice { choice }
            if ai.source == .shared, ai.isAuthorized { spending }
            if ai.isOwner { ownerRow }
            if let key = ai.ownKey { keyCard(key) }
            if let source = ai.source, !lostShared { permission(source) }
            if ai.source == .own, !ai.isAuthorized { consoleLinks }
            if ai.isAuthorized, ai.ownKey == nil { ownKeyRow }
            AIFootnote(text: footnote).padding(.horizontal, Spacing.s4)
        }
    }

    /// No se sabe si tiene acceso, y la última vez no lo tenía o nunca se ha leído: nada puede dar a entender que hay una compartida.
    private var mustNotHint: Bool { ai.status == nil && !ai.hadAccess }

    /// No se ha podido saber: no se dice que no tenga acceso, ni que otras personas puedan tenerlo.
    private var notLoaded: some View {
        AINotice(systemImage: "exclamationmark.circle", title: ai.hadAccess ? String(localized: "No podemos cargar tu gasto.") : String(localized: "No podemos cargar la IA.")) {
            Button("Reintentar") { Task { await ai.loadStatus(); await ai.loadPanel() } }
                .buttonStyle(PillButtonStyle.contrast)
                .disabled(ai.isLoadingStatus)
        }
    }

    // MARK: La compartida

    /// Había elegido la compartida y ya no tiene acceso. No se pasa sola a la suya: lo toca ella.
    private var lostShared: Bool { ai.ownKey != nil && ai.chosen == .shared && ai.status?.isAuthorized == false }

    private var lostSharedNotice: some View {
        AINotice(systemImage: "lock", title: String(localized: "Ya no tienes acceso a la IA"),
                 detail: String(localized: "Tu clave sigue guardada. Si la usas, el gasto lo pagas tú.")) {
            Button("Usar mi clave") { ai.choose(.own) }.buttonStyle(PillButtonStyle.contrast)
        }
    }

    private var isOff: Bool { ai.status?.isActive == false }

    @ViewBuilder private var ready: some View {
        if isOff {
            AINotice(systemImage: "info.circle",
                     title: ai.isOwner ? String(localized: "La IA está apagada para todos") : String(localized: "La IA está apagada por ahora"))
        } else if ai.isOwner {
            AIReadyRow(title: String(localized: "La IA está lista"), detail: String(localized: "Usa tu clave, guardada en el servidor.")).card()
        } else {
            AIReadyRow(title: String(localized: "Ya puedes usar la IA"), detail: String(localized: "No necesitas poner ninguna clave.")).card()
        }
    }

    @ViewBuilder private var spending: some View {
        if ai.statusFailed {
            AINotice(systemImage: "exclamationmark.circle", title: String(localized: "No podemos cargar tu gasto.")) {
                Button("Reintentar") { Task { await ai.loadStatus() } }.buttonStyle(PillButtonStyle.contrast).disabled(ai.isLoadingStatus)
            }
        } else if let status = ai.status, let limit = status.limitCents {
            let renewal = status.period.renewalSentence()
            AISpending(title: status.period.monthName.map { String(localized: "Tu gasto en \($0)") } ?? String(localized: "Tu gasto este mes"),
                       spentCents: status.spentCents, limitCents: limit,
                       note: String(localized: "Te quedan \(Dollars.text(status.leftCents)).") + renewal,
                       spokenNote: String(localized: "Te quedan \(Dollars.spoken(status.leftCents)).") + renewal)
                .card()
        }
    }

    private var ownerRow: some View {
        NavigationLink { AIPanelView() } label: { AIRowLabel(title: String(localized: "Quién puede usar mi clave"), detail: ownerDetail(Dollars.text), spokenDetail: ownerDetail(Dollars.spoken)) }
            .buttonStyle(.plain)
            .card()
    }

    /// «2 personas y tú · 31,40 $ en diciembre»; VoiceOver lee «31,40 dólares».
    private func ownerDetail(_ amount: (Int) -> String) -> String {
        guard let panel = ai.panel else { return ai.panelFailed ? String(localized: "No podemos cargar los accesos") : "" }
        let others = panel.people.filter { !$0.isOwner }.count
        let who = others == 0 ? String(localized: "Solo la usas tú") : String(localized: "\(others) personas y tú")
        let spent = amount(panel.spentCents)
        return who + " · " + (panel.period.monthName.map { String(localized: "\(spent) en \($0)") } ?? spent)
    }

    // MARK: Qué clave se usa

    private var showsChoice: Bool { ai.ownKey != nil && (ai.isAuthorized || (ai.status == nil && ai.hadAccess && ai.chosen == .shared)) }

    private var choice: some View {
        VStack(alignment: .leading, spacing: Spacing.s4) {
            Text("Qué clave se usa").textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
            let limit = ai.status?.limitCents
            AIKeyOption(title: String(localized: "La compartida"),
                        detail: ai.isOwner ? String(localized: "Usa tu clave, guardada en el servidor.")
                            : limit.map { String(localized: "Hasta \(Dollars.short($0)) al mes. No pagas nada.") } ?? String(localized: "No pagas nada."),
                        spokenDetail: ai.isOwner ? nil : limit.map { String(localized: "Hasta \(Dollars.spokenShort($0)) al mes. No pagas nada.") },
                        position: 1, isSelected: ai.chosen == .shared) { ai.choose(.shared) }
            Divider().overlay(Palette.borde)
            AIKeyOption(title: String(localized: "La tuya"),
                        detail: String(localized: "Termina en \(ai.ownKey?.ending ?? ""). La pagas tú en Anthropic."),
                        position: 2, isSelected: ai.source == .own) { ai.choose(.own) }
        }
        .card()
    }

    // MARK: La propia

    private func keyCard(_ key: (ending: String, checkedOn: CalendarDay?)) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s12) {
            if showsChoice {
                Text("Tu clave").textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
            } else {
                AIReadyRow(title: String(localized: "Clave guardada"), detail: checkedText(key))
            }
            ButtonPair {
                Button { puttingKey = true } label: { WholeWordsText("Cambiar") }.buttonStyle(SecondaryButtonStyle())
                Button { confirmingRemove = true } label: { WholeWordsText("Quitar") }.buttonStyle(SecondaryButtonStyle(isDestructive: true))
            }
            if ai.accountNotice == .noCredit, ai.source == .own {
                Button { recheck() } label: { WholeWordsText(isChecking ? "Comprobando…" : "Volver a comprobar") }
                    .buttonStyle(SecondaryButtonStyle())
                    .disabled(isChecking)
                ErrorText(message: checkError)
            }
        }
        .card()
    }

    private func checkedText(_ key: (ending: String, checkedOn: CalendarDay?)) -> String {
        guard let day = key.checkedOn, day != CalendarDay() else { return String(localized: "Termina en \(key.ending) · Comprobada hoy") }
        return String(localized: "Termina en \(key.ending) · Comprobada el \(day.shortText)")
    }

    private func recheck() {
        guard !isChecking else { return }
        isChecking = true
        checkError = nil
        Task {
            checkError = await ai.checkAgain()?.message
            isChecking = false
        }
    }

    private var ownKeyRow: some View {
        Button { puttingKey = true } label: {
            if mustNotHint {
                AIRowLabel(title: String(localized: "Poner mi clave"),
                           detail: String(localized: "La IA funciona con tu propia cuenta de Anthropic. El uso lo cobra Anthropic a esa cuenta."))
            } else {
                AIRowLabel(title: ai.isOwner ? String(localized: "Usar otra clave en este dispositivo") : String(localized: "Usar mi propia clave"),
                           detail: ai.isOwner ? String(localized: "No cuenta en el límite de todos.")
                               : String(localized: "El gasto lo pagarías tú, en tu cuenta de Anthropic."))
            }
        }
        .buttonStyle(.plain)
        .card()
    }

    // MARK: Lo que ve

    private func permission(_ source: AIModel.Source) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            Text("Qué puede ver la IA").textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
            AIToggle(title: String(localized: "Las filas que importas"),
                     detail: String(localized: "Fecha, concepto e importe, con los números de cuenta y de tarjeta tapados."),
                     isOn: Binding { ai.hasPermission(source) } set: { ai.setPermission($0, for: source) })
        }
        .card()
    }

    private var consoleLinks: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("En tu cuenta de Anthropic").textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
            ForEach([(String(localized: "Ver lo que has gastado"), AnthropicConsole.usage),
                     (String(localized: "Poner un límite de gasto"), AnthropicConsole.limits)], id: \.0) { title, url in
                Link(destination: url) { AIRowLabel(title: title, detail: "", systemImage: "arrow.up.right") }
                    .buttonStyle(.plain)
                    .accessibilityHint("Se abre en el navegador")
            }
        }
        .card()
    }

    private var footnote: String {
        if ai.source == .own {
            return ai.isAuthorized
                ? String(localized: "La tuya se guarda cifrada en este dispositivo, y las filas van directas a Anthropic.")
                : String(localized: "Se guarda cifrada en este dispositivo. No sale en informes ni exportaciones.")
        }
        if lostShared || mustNotHint { return String(localized: "Se guarda cifrada en este dispositivo. No sale en informes ni exportaciones.") }
        if ai.isOwner {
            return String(localized: "La clave del servidor no se enseña ni se escribe en la app. El servidor no guarda tus filas ni tu petición. Solo apunta quién pide, cuándo y cuánto cuesta.")
        }
        return String(localized: "El servidor no guarda tus filas ni tu petición. Solo apunta quién pide, cuándo y cuánto cuesta. Quien te ha dado acceso ve cuánto gastas, pero no qué importas.")
    }
}

/// Una de las dos claves: botón de opción.
private struct AIKeyOption: View {
    let title: String
    let detail: String
    var spokenDetail: String?
    let position: Int
    let isSelected: Bool
    let choose: () -> Void

    var body: some View {
        Button(action: choose) {
            HStack(spacing: Spacing.s12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).textStyle(.cuerpoFuerte).foregroundStyle(Palette.texto)
                    Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                Image(systemName: isSelected ? "largecircle.fill.circle" : "circle").font(.system(size: 22)).foregroundStyle(Palette.texto)
            }
            .frame(minHeight: ControlSize.hitTarget)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(title). \(spokenDetail ?? detail)")
        .accessibilityValue(isSelected ? String(localized: "Seleccionada, \(position) de 2") : String(localized: "Sin seleccionar, \(position) de 2"))
        .accessibilityAddTraits(isSelected ? [.isButton, .isSelected] : .isButton)
        .accessibilityAction(.default, choose)
    }
}

/// Lo último que ha dicho Anthropic de la cuenta de la persona: sin saldo, en su tope o con una clave que ya no vale.
struct AIAccountNotice: View {
    let notice: AIModel.AccountNotice?
    let isSaved: Bool

    var body: some View {
        switch notice {
        case .keyRejected:
            AINotice(systemImage: "exclamationmark.circle", title: String(localized: "Anthropic ya no acepta tu clave"),
                     detail: String(localized: "Puede que la hayas borrado allí. Pon otra o sigue a mano."), tone: .error)
        case .noCredit:
            AINotice(systemImage: "exclamationmark.triangle", title: String(localized: "Tu cuenta de Anthropic no tiene saldo"),
                     detail: String(localized: "La clave es buena y está guardada. Añade saldo para usar la IA."), tone: .info) {
                AIConsoleLink(title: String(localized: "Añadir saldo"), url: AnthropicConsole.billing)
            }
        case .spendCap:
            AINotice(systemImage: "exclamationmark.triangle", title: String(localized: "Has llegado a tu tope de gasto"),
                     detail: String(localized: "Es el que tiene tu cuenta de Anthropic. Hasta que lo subas o se renueve, sigue a mano."), tone: .info) {
                AIConsoleLink(title: String(localized: "Ver mi tope"), url: AnthropicConsole.limits)
            }
        case nil: EmptyView()
        }
    }
}

extension AIModel.SaveResult {
    /// Lo que se dice si la clave no se ha guardado; nulo si sí.
    var message: String? {
        switch self {
        case .saved: nil
        case .bad: String(localized: "Anthropic no reconoce esta clave. Cópiala entera o crea otra.")
        case .offline: String(localized: "No he podido comprobarla. Revisa la conexión.")
        case .busy: String(localized: "Anthropic está ocupado ahora mismo. Prueba en un minuto.")
        case .notStored: String(localized: "Este dispositivo no puede guardar la clave cifrada. No se ha guardado.")
        }
    }
}

/// Poner la clave en una hoja: desde «Usar mi propia clave», «Cambiar» o al importar.
struct AIKeySheet: View {
    var body: some View {
        NavigationStack {
            AIKeyView(pushed: false)
                .background(Palette.fondo)
                .navigationTitle("Tu clave")
        }
        #if os(macOS)
        .frame(width: 460, height: 460)
        #endif
    }
}

/// Pegar la clave de Anthropic y comprobarla. Dentro de Ajustes › IA (`pushed`) o en su hoja. Lo escrito no sale del campo.
struct AIKeyView: View {
    let pushed: Bool

    @Environment(SessionModel.self) private var session
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @State private var key = ""
    @State private var isShown = false
    @State private var error: String?
    @State private var checking: Task<Void, Never>?
    @FocusState private var isFocused: Bool

    private var isWorking: Bool { checking != nil }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s16) {
                AIBadge(systemImage: "key")
                Text("La IA funciona con tu propia cuenta de Anthropic. El uso lo cobra Anthropic a esa cuenta.")
                    .textStyle(.cuerpo).foregroundStyle(Palette.texto)
                VStack(alignment: .leading, spacing: Spacing.s8) {
                    LabeledField(label: String(localized: "Clave")) { field }
                    ErrorText(message: error)
                }
                if isWorking {
                    Button { cancelCheck() } label: { WholeWordsText("Cancelar") }.buttonStyle(SecondaryButtonStyle())
                } else {
                    Button { paste() } label: { Label("Pegar", systemImage: "doc.on.clipboard") }.buttonStyle(SecondaryButtonStyle())
                }
                AIConsoleLink(title: String(localized: "Crear una clave en Anthropic"), url: AnthropicConsole.keys)
                AIFootnote(text: String(localized: "Se guarda cifrada en este dispositivo. No sale en informes ni exportaciones."))
                Button(action: submit) { WholeWordsText(isWorking ? "Comprobando…" : "Comprobar y guardar") }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(isWorking || key.isEmpty)
            }
            .frame(maxWidth: 560, alignment: .leading)
            .pageLayout()
        }
        .toolbar {
            if !pushed { ToolbarItem(placement: .cancellationAction) { CancelButton { dismiss() } } }
        }
        .onDisappear { checking?.cancel() }
        // Que la imagen del selector de apps no enseñe la clave.
        .onChange(of: scenePhase) { if scenePhase != .active { isShown = false } }
        // Solo si hay algo escrito: la clave no se copia a ningún otro sitio.
        .asksBeforeLeaving(key.isEmpty ? nil : true, pushed: pushed)
    }

    private var field: some View {
        HStack(spacing: Spacing.s8) {
            Group {
                if isShown { TextField("Pega aquí tu clave", text: $key) } else { SecureField("Pega aquí tu clave", text: $key) }
            }
            .plainIdentifierInput()
            .focused($isFocused)
            .disabled(isWorking)
            .onSubmit(submit)
            .accessibilityLabel("Clave")
            .privacySensitive()
            if !key.isEmpty {
                Button(isShown ? "Ocultar la clave" : "Ver la clave", systemImage: isShown ? "eye.slash" : "eye") { isShown.toggle() }
                    .labelStyle(.iconOnly)
                    .buttonStyle(.plain)
                    .frame(minWidth: 32, minHeight: ControlSize.regular)
            }
        }
        .onChange(of: key) { error = nil }
    }

    private func paste() {
        #if os(iOS)
        let copied = UIPasteboard.general.string
        #else
        let copied = NSPasteboard.general.string(forType: .string)
        #endif
        guard let text = copied?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty else { return }
        key = text
    }

    private func submit() {
        guard !isWorking, !key.isEmpty else { return }
        error = nil
        checking = Task {
            let result = await session.ai.saveKey(key)
            // Cortada: quien la cortó ya lo ha dejado listo, y puede haber otra en marcha.
            guard !Task.isCancelled else { return }
            checking = nil
            guard let result else { return }
            if let message = result.message {
                error = message
                isFocused = true
                AccessibilityNotification.Announcement(message).post()
            } else {
                key = ""
                // Dentro de Ajustes, la pantalla pasa sola a la clave guardada.
                if !pushed { dismiss() }
            }
        }
    }

    private func cancelCheck() {
        checking?.cancel()
        checking = nil
    }
}
