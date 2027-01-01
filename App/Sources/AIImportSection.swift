import SwiftUI
import STMCore
import STMUI

/// La IA al importar: pedirlo con palabras, el permiso, cómo ha ido y la propuesta. Nada de esto guarda ni bloquea nada: solo
/// «Importar», que siempre está.
struct AIImportSection: View {
    let request: AIRequestModel
    let rows: [CSVImportRow]
    @Binding var marks: [Int: CSVRowMark]
    @Binding var review: CSVRowReview

    @Environment(SessionModel.self) private var session
    @Environment(FinanceModel.self) private var finance
    @Environment(PlanningModel.self) private var planning

    private var ai: AIModel { session.ai }
    private var source: AIModel.Source? { request.source(ai) }

    /// Las filas que salen: las válidas que no se han quitado.
    private var leaving: [CSVImportRow] { rows.filter { $0.draft != nil && !review.skipped.contains($0.line) } }
    /// Las marcadas o quitadas a mano: la IA no las mete en ningún pago.
    private var byHand: Set<Int> { Set(marks.filter { $0.value != .none }.keys).union(review.skipped) }

    var body: some View {
        let proposal = request.review.proposal
        Section {
            if proposal == nil || request.isAskingAgain { box }
            if let proposal { summary(proposal) }
            undoRow
        }
        if let proposal {
            payments(proposal)
        }
    }

    // MARK: Pedir

    /// Envía si ya ha dicho que sí con esa clave; si no, pregunta antes. `continuing`: solo lo que quedó sin mirar.
    private func ask(with source: AIModel.Source?, continuing: Bool = false) {
        // Sin acceso ya y sin clave, `ask` lo dice sin mandar nada.
        guard let source = source ?? (ai.isUnknown || ai.status == nil ? nil : .shared), request.canAsk(continuing: continuing),
              !leaving.isEmpty else { return }
        if ai.hasPermission(source) || (source == .shared && !ai.isAuthorized && ai.status != nil) {
            send(with: source, continuing: continuing)
        } else {
            request.asking = AIRequestModel.Asking(source: source, rows: leaving.count) {
                ai.setPermission(true, for: source)
                send(with: source, continuing: continuing)
            }
        }
    }

    private func send(with source: AIModel.Source, continuing: Bool) {
        request.ask(ai, with: source, rows: leaving, existing: planning.series, continuing: continuing, byHand: { byHand })
    }

    private func perform(_ action: AINoticeText.Action) {
        switch action {
        case .retry: ask(with: source, continuing: true)
        case .useOwnKey, .putKey:
            guard ai.ownKey != nil else { request.isPuttingKey = true; return }
            request.useOwnKey()
            ask(with: .own, continuing: true)
        case .changeKey: request.isPuttingKey = true
        case .openLimits, .openBilling: break
        }
    }

    private var hasFailed: Bool { if case .failed = request.phase { true } else { false } }

    @ViewBuilder private var box: some View {
        VStack(alignment: .leading, spacing: Spacing.s12) {
            Label("Pídeselo a la IA", systemImage: "sparkles").textStyle(.cabecera).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
            if source == nil, !hasFailed, !request.isThinking {
                withoutKey
            } else {
                AIRequestField(request: request) { ask(with: source) }
                answer
            }
        }
        .padding(.vertical, Spacing.s4)
    }

    @ViewBuilder private var withoutKey: some View {
        if !ai.isUnknown {
            Text("Di «marca mis suscripciones» y busca las filas por ti. Necesita tu clave de Anthropic.").textStyle(.cuerpo).foregroundStyle(Palette.texto)
            Button { request.isPuttingKey = true } label: { Label("Poner mi clave", systemImage: "key") }.buttonStyle(PillButtonStyle.contrast)
        } else if ai.statusFailed {
            AINotice(systemImage: "exclamationmark.circle", title: String(localized: "No podemos cargar la IA"),
                     detail: String(localized: "Mientras, sigue a mano.")) {
                AIButtons {
                    Button("Reintentar") { Task { await ai.loadStatus() } }.buttonStyle(PillButtonStyle.contrast).disabled(ai.isLoadingStatus)
                    // Había elegido la compartida: la suya solo se usa si la toca.
                    Button(ai.ownKey != nil ? "Usar mi clave" : ai.hadAccess ? "Usar mi propia clave" : "Poner mi clave") {
                        if ai.ownKey == nil { request.isPuttingKey = true } else { request.useOwnKey() }
                    }
                    .buttonStyle(TextButtonStyle())
                }
            }
        } else {
            ProgressView()
        }
    }

    private func thinking(_ count: Int, _ batch: Int, _ total: Int, color: Color = Palette.texto2) -> some View {
        let looking = String(localized: "Mirando \(count) filas…")
        let text = total > 1 ? String(localized: "\(looking) (\(batch + 1) de \(total))") : looking
        return BesideOrBelow {
            HStack(spacing: Spacing.s8) {
                ProgressView().controlSize(.small).accessibilityHidden(true)
                Text(text).textStyle(.detalle).foregroundStyle(color)
            }
            Button("Cancelar") { request.cancel() }.buttonStyle(PillButtonStyle.secondary)
        }
        .announces(text)
    }

    @ViewBuilder private var answer: some View {
        switch request.phase {
        case .thinking(let count, let batch, let total): thinking(count, batch, total)
        case .partial(let unseen, let actions) where request.review.proposal == nil:
            // Con otra clave tras fallar la de antes a mitad, sin que encajara nada todavía.
            stillUnseen(unseen, actions)
        case .idle, .partial:
            if request.text.isEmpty {
                examples
            } else {
                Text("Se envían la fecha, el concepto y el importe de las \(leaving.count) filas.").textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
        case .noMatch:
            notice("info.circle", String(localized: "Ninguna fila encaja"),
                   String(localized: "No veo filas así en este archivo. Prueba con otras palabras o marca las filas a mano."))
        case .notUnderstood:
            notice("info.circle", String(localized: "No sé qué filas buscas"), String(localized: "Di qué son, como en estos ejemplos."))
            examples
        case .failed(let problem):
            failure(AINoticeText(problem, hasOwnKey: ai.ownKey != nil))
        }
    }

    private func notice(_ systemImage: String, _ title: String, _ detail: String) -> some View {
        AINotice(systemImage: systemImage, title: title, detail: detail).announces("\(title). \(detail)")
    }

    private func failure(_ text: AINoticeText) -> some View {
        AINotice(systemImage: text.systemImage, title: text.title, detail: text.detail.isEmpty ? nil : text.detail, spokenTitle: text.spokenTitle, spokenDetail: text.spokenDetail,
                 tone: text.tone == .error ? .error : .plain) {
            if !text.actions.isEmpty {
                AIButtons {
                    ForEach(text.actions, id: \.self) { action in
                        let title = action.title(hasOwnKey: ai.ownKey != nil)
                        switch action {
                        case .openLimits: AIConsoleLink(title: title, url: AnthropicConsole.limits)
                        case .openBilling: AIConsoleLink(title: title, url: AnthropicConsole.billing)
                        case .useOwnKey: Button(title) { perform(action) }.buttonStyle(.plain).textStyle(.cuerpoFuerte).underline()
                            .frame(minHeight: ControlSize.hitTarget)
                        default: Button(title) { perform(action) }.buttonStyle(PillButtonStyle.contrast)
                        }
                    }
                }
            }
        }
        .announces(text.announcement)
    }

    /// Tocar un ejemplo lo escribe, no lo envía.
    private var examples: some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            Text("Por ejemplo").textStyle(.detalle).foregroundStyle(Palette.texto2)
            AIFlow {
                ForEach([String(localized: "Marca mis suscripciones"), String(localized: "Busca los impuestos"),
                         String(localized: "Recibos que se repiten")], id: \.self) { example in
                    Button(example) { request.text = example }.buttonStyle(ChipButtonStyle())
                }
            }
        }
    }

    // MARK: La propuesta

    /// Lo que no se ha podido mirar y con qué seguir.
    @ViewBuilder
    private func stillUnseen(_ unseen: Int, _ actions: [AINoticeText.Action]) -> some View {
        Text("No se han podido mirar \(unseen) filas. Vuelve a pedirlo o márcalas a mano.").textStyle(.detalleFuerte)
        ForEach(actions, id: \.self) { action in
            Button(action.title(hasOwnKey: ai.ownKey != nil)) { perform(action) }.buttonStyle(PillButtonStyle.contrast)
        }
    }

    private func summary(_ proposal: AIReviewedProposal) -> some View {
        let count = proposal.created.count, taxes = proposal.looseTaxes
        let title = count == 0 ? String(localized: "Ningún pago nuevo")
            : String(localized: "\(String(localized: "\(count) pagos")) en \(String(localized: "\(proposal.createdRows) filas"))")
        let saved = String(localized: "Nada se guarda hasta que toques «Importar».")
        let loose = taxes == 0 ? nil : count == 0 ? String(localized: "Hay \(taxes) impuestos sueltos.") : String(localized: "Y \(taxes) impuestos sueltos.")
        return VStack(alignment: .leading, spacing: Spacing.s8) {
            Label("Propuesta de la IA", systemImage: "sparkles").textStyle(.detalleFuerte)
            WholeWordsText(title).textStyle(.encabezado).accessibilityAddTraits(.isHeader)
            Text([loose, saved].compactMap { $0 }.joined(separator: " ")).textStyle(.detalle)
            if case .partial(let unseen, let actions) = request.phase {
                stillUnseen(unseen, actions)
            } else if case .thinking(let count, let batch, let total) = request.phase, !request.isAskingAgain {
                // «Reintentar» lo que faltaba, con la caja cerrada.
                thinking(count, batch, total, color: Palette.sobreLima)
            }
            AIButtons {
                Button("Pedir otra cosa") { request.isAskingAgain = true }.buttonStyle(PillButtonStyle.contrast)
                Button("Deshacer todo") { request.undoAll(&review) }.buttonStyle(.plain).textStyle(.cuerpoFuerte).underline()
                    .frame(minHeight: ControlSize.hitTarget)
            }
        }
        .foregroundStyle(Palette.sobreLima)
        .frame(maxWidth: .infinity, alignment: .leading)
        #if os(macOS)
        // Los formularios de Mac no pintan `listRowBackground`.
        .padding(Spacing.s16)
        .background(Palette.lima, in: RoundedRectangle(cornerRadius: Radius.interior, style: .continuous))
        #else
        .listRowBackground(Palette.lima)
        #endif
        .announces(title)
    }

    /// «Recuperar» la propuesta deshecha y «Deshacer» el pago quitado.
    @ViewBuilder private var undoRow: some View {
        if let removed = request.review.removed {
            BesideOrBelow {
                Text("«\(removed.payment.group.name)» ya no es un pago").textStyle(.cuerpo)
                Button("Deshacer") { request.review.undoRemove(&review, byHand: byHand, rows: rows) }.buttonStyle(PillButtonStyle.secondary)
            }
        } else if request.review.undone != nil {
            BesideOrBelow {
                Text("Propuesta deshecha").textStyle(.cuerpo)
                Button("Recuperar") { request.review.recover(&review, byHand: byHand, rows: rows) }.buttonStyle(PillButtonStyle.secondary)
            }
        }
    }

    @ViewBuilder
    private func payments(_ proposal: AIReviewedProposal) -> some View {
        let clear = proposal.payments.filter { !$0.isDoubtful }, doubtful = proposal.payments.filter(\.isDoubtful)
        group(String(localized: "Suscripciones"), clear.filter { $0.kind == .subscription })
        group(String(localized: "Pagos recurrentes"), clear.filter { $0.kind == .recurring })
        group(String(localized: "Impuestos"), clear.filter { $0.kind == .tax })
        group(String(localized: "No lo tengo claro"), doubtful, footer: String(localized: "Sin marcar, se importan como movimientos normales."))
    }

    @ViewBuilder
    private func group(_ title: String, _ payments: [ProposedPayment], footer: String? = nil) -> some View {
        if !payments.isEmpty {
            Section {
                ForEach(payments) { payment in
                    AIPaymentRow(payment: payment) {
                        // Un dudoso se marca diciendo antes qué es.
                        if payment.isDoubtful { request.opened = payment } else { request.review.change(payment.id) { $0.mark(!payment.isMarked) } }
                    } open: {
                        request.opened = payment
                    }
                }
            } header: {
                Text(title)
            } footer: {
                if let footer { Text(footer) }
            }
        }
    }
}

/// Las hojas de la petición y la de cada pago. Van en el formulario entero: colgadas de la fila de la caja, que se va al llegar la
/// propuesta, no salen; y colgada de la fila de un pago, que se va al quitarlo o cambia de sección, la suya se queda vacía o no cierra.
struct AIRequestSheets: ViewModifier {
    @Bindable var request: AIRequestModel
    let rows: [CSVImportRow]
    @Binding var review: CSVRowReview
    @Environment(SessionModel.self) private var session
    @Environment(FinanceModel.self) private var finance

    func body(content: Content) -> some View {
        content
            .sheet(item: $request.asking) { asking in
                AIPermissionSheet(source: asking.source, isOwner: session.ai.isOwner, rows: asking.rows) {
                    request.asking = nil
                    asking.allow()
                }
                // Cerrar esta hoja no es salir de la importación: sin esto, su X preguntaba «¿Salir sin guardar?».
                .environment(\.leave, LeaveAction())
            }
            .sheet(isPresented: $request.isPuttingKey) { AIKeySheet() }
            .sheet(item: $request.opened) { payment in
                AIPaymentSheet(request: request, opened: payment, rows: rows, review: $review, categories: finance.categories(for: .expense)) {
                    request.opened = nil
                }
                .environment(\.leave, LeaveAction())
            }
            .onChange(of: session.ai.ownKey?.ending) { request.keyChanged() }
    }
}

/// Un botón y un enlace a la par si caben; si no, uno debajo del otro.
struct AIButtons<Content: View>: View {
    @ViewBuilder var content: Content

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Spacing.s16) { content }.fixedSize(horizontal: true, vertical: false)
            VStack(alignment: .leading, spacing: Spacing.s8) { content }
        }
    }
}

/// Chips en una fila si caben; si no, uno debajo de otro.
private struct AIFlow<Content: View>: View {
    @ViewBuilder var content: Content

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Spacing.s8) { content }.fixedSize(horizontal: true, vertical: false)
            VStack(alignment: .leading, spacing: Spacing.s12) { content }
        }
    }
}

/// La petición: crece hasta cuatro líneas y la flecha la envía; mientras piensa, el cuadrado la corta.
private struct AIRequestField: View {
    @Bindable var request: AIRequestModel
    let send: () -> Void

    var body: some View {
        HStack(spacing: Spacing.s8) {
            TextField("Di qué filas buscas y qué son", text: $request.text, prompt: Text("Di qué filas buscas y qué son"), axis: .vertical)
                .textFieldStyle(.plain)
                // En un formulario de Mac, el título sale al lado del campo.
                .labelsHidden()
                .lineLimit(1...4)
                .textStyle(.cuerpo)
                .foregroundStyle(Palette.texto)
                .submitLabel(.send)
                .onSubmit(send)
                .disabled(request.isThinking)
                .padding(.vertical, Spacing.s8)
                .accessibilityLabel("Di qué filas buscas y qué son")
                .onChange(of: request.text) { old, new in
                    guard new.contains("\n") else { return }
                    // En un campo de varias líneas, «Enviar» del teclado escribe un salto.
                    let isReturn = new == old + "\n"
                    request.text = isReturn ? old : new.replacingOccurrences(of: "\n", with: " ")
                    if isReturn { send() }
                }
            if request.isThinking {
                Button("Parar", systemImage: "stop.fill") { request.cancel() }.buttonStyle(Self.round)
            } else {
                Button("Enviar", systemImage: "arrow.up", action: send).buttonStyle(Self.round).disabled(!request.canSend)
            }
        }
        .padding(.leading, Spacing.s16)
        .padding(.trailing, Spacing.s4)
        .frame(minHeight: 52)
        .background(Palette.superficie, in: RoundedRectangle(cornerRadius: Radius.tarjeta, style: .continuous))
        .overlay { RoundedRectangle(cornerRadius: Radius.tarjeta, style: .continuous).strokeBorder(Palette.bordeControl, lineWidth: 1) }
    }

    private static var round: CircleButtonStyle { CircleButtonStyle(fill: Palette.contraste, foreground: Palette.sobreContraste) }
}

/// Un pago de la propuesta: su marca, nombre, cada cuánto y cuántas filas, el importe y quién lo ha marcado.
private struct AIPaymentRow: View {
    let payment: ProposedPayment
    let mark: () -> Void
    let open: () -> Void

    var body: some View {
        HStack(spacing: Spacing.s8) {
            Button(action: mark) {
                HStack(spacing: Spacing.s12) {
                    Image(systemName: payment.group.existing ? "calendar.badge.checkmark" : payment.isMarked ? "checkmark.circle.fill" : "circle")
                        .font(.system(size: 22)).foregroundStyle(payment.group.existing ? Palette.texto2 : Palette.texto)
                        .accessibilityHidden(true)
                    BesideOrBelow {
                        VStack(alignment: .leading, spacing: 2) {
                            WholeWordsText(payment.group.name).textStyle(.cuerpoFuerte)
                            Text(payment.detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
                        }
                        .multilineTextAlignment(.leading)
                        VStack(alignment: .trailing, spacing: 2) {
                            AmountText(Money(minor: -payment.group.amount.minor, currency: payment.group.amount.currency)).textStyle(.cuerpoFuerte)
                            if !payment.group.existing { author }
                        }
                    }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(payment.group.existing)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(payment.isMarked && !payment.group.existing ? .isSelected : [])
            Button("Opciones de \(payment.group.name)", systemImage: "chevron.right", action: open)
                .labelStyle(.iconOnly)
                .buttonStyle(.plain)
                .foregroundStyle(Palette.texto2)
                .frame(minWidth: ControlSize.hitTarget, minHeight: ControlSize.hitTarget)
        }
        .foregroundStyle(Palette.texto)
        .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
    }

    /// «IA» con el destello o «Tú» con la persona.
    private var author: some View {
        HStack(spacing: Spacing.s4) {
            Image(systemName: payment.isYours ? "person" : "sparkles")
            Text(payment.isYours ? "Tú" : "IA")
        }
        .textStyle(.detalle)
        .foregroundStyle(Palette.texto2)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(payment.isYours ? "Lo has cambiado tú" : "Lo ha propuesto la IA")
    }
}

/// La hoja de un pago: qué es, cada cuánto, su categoría y sus filas. Lo que se toca vale al momento; «Listo» lo deja marcado y
/// «Quitar» lo saca de la propuesta.
private struct AIPaymentSheet: View {
    let request: AIRequestModel
    /// El pago como estaba al abrirla.
    let opened: ProposedPayment
    let rows: [CSVImportRow]
    @Binding var review: CSVRowReview
    let categories: [BudgetCategory]
    let close: () -> Void

    /// Lo último que se vio: si el pago deja de estar, la hoja lo enseña mientras se cierra, en vez de quedarse vacía.
    @State private var last: ProposedPayment?
    private var id: String { opened.id }

    var body: some View {
        let payment = request.review.proposal?.payments.first { $0.id == id }
        sheet(payment ?? last ?? opened)
            .onChange(of: payment) { _, new in
                if let new { last = new } else { close() }
            }
    }

    private func sheet(_ payment: ProposedPayment) -> some View {
        let drafts = rows.drafts, count = payment.lines.count
        return PanelSheet(title: payment.group.name,
                          detail: count == 1 ? String(localized: "\(count) filas") : String(localized: "\(count) filas, un solo pago")) {
            VStack(alignment: .leading, spacing: Spacing.s16) {
                AIFootnote(text: payment.group.existing ? payment.detail : payment.isDoubtful ? payment.doubt(inSheet: true) : payment.reason,
                           systemImage: payment.isDoubtful ? "info.circle" : "sparkles")
                if !payment.group.existing { choices(payment, drafts) }
                VStack(alignment: .leading, spacing: Spacing.s8) {
                    Text("Filas de este pago").textStyle(.detalleFuerte).accessibilityAddTraits(.isHeader)
                    ForEach(payment.lines.reversed(), id: \.self) { line in
                        if let draft = drafts[line] {
                            BesideOrBelow {
                                Text(draft.bookedOn.shortText).textStyle(.cuerpo)
                                AmountText(draft.amount).textStyle(.cuerpo)
                            }
                            .frame(minHeight: 36)
                            .accessibilityElement(children: .combine)
                        }
                    }
                }
            }
        } footer: {
            ButtonPair {
                Button {
                    close()
                    request.review.remove(id, &review)
                } label: { WholeWordsText("Quitar") }
                    .buttonStyle(SecondaryButtonStyle(isDestructive: true))
                Button {
                    request.review.change(id) { $0.accept() }
                    close()
                } label: { WholeWordsText("Listo") }
                    .buttonStyle(PrimaryButtonStyle())
            }
        }
    }

    @ViewBuilder
    private func choices(_ payment: ProposedPayment, _ drafts: [Int: MovementDraft]) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            Text("Qué es").textStyle(.detalleFuerte).accessibilityAddTraits(.isHeader)
            AIFlow {
                ForEach([(CSVImportPaymentKind.subscription, String(localized: "Suscripción")), (.recurring, String(localized: "Pago recurrente")),
                         (.tax, String(localized: "Impuesto"))], id: \.0) { kind, title in
                    Button(title) { request.review.change(id) { $0.setKind(kind) } }
                        .buttonStyle(ChipButtonStyle(isSelected: payment.kind == kind))
                        .accessibilityAddTraits(payment.kind == kind ? .isSelected : [])
                }
            }
        }
        Picker("Se repite", selection: Binding { payment.recurrence } set: { new in request.review.change(id) { $0.setRecurrence(new) } }) {
            if payment.kind == .tax { Text("Una vez").tag(Recurrence?.none) }
            // La que ha calculado la app puede no estar entre las habituales.
            ForEach(Recurrence.common + [payment.recurrence].compactMap { $0 }.filter { !Recurrence.common.contains($0) }, id: \.self) {
                Text($0.title).tag(Optional($0))
            }
        }
        .pickerStyle(.menu)
        // Un impuesto lleva siempre la suya.
        if payment.kind != .tax, let line = payment.lines.last, let draft = drafts[line] {
            Picker("Categoría", selection: Binding { review.apply(to: draft, line: line).categoryId } set: { new in
                request.review.change(id) { $0.setCategory(new, in: &review) }
            }) {
                Text("Sin categoría").tag(UUID?.none)
                ForEach(categories) { Text($0.name).tag(Optional($0.id)) }
            }
            .pickerStyle(.menu)
        }
    }
}

/// «Antes de enviar nada»: sale una vez con cada clave, después de escribir y antes de enviar. «Ahora no» cierra y deja lo escrito.
struct AIPermissionSheet: View {
    let source: AIModel.Source
    let isOwner: Bool
    let rows: Int
    let allow: () -> Void

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        PanelSheet(title: String(localized: "Antes de enviar nada")) {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                Text(source == .shared
                     ? "Para buscar, Save the Money envía esto a su servidor. De ahí va a Anthropic, la empresa que hace la IA:"
                     : "Para buscar, Save the Money envía esto a Anthropic, la empresa que hace la IA:").textStyle(.cuerpo)
                item("list.bullet", String(localized: "Las \(rows) filas del archivo"),
                     String(localized: "Fecha, concepto e importe. Los números de cuenta y de tarjeta van tapados."))
                item("pencil", String(localized: "Lo que has escrito"), String(localized: "Tu petición, tal cual"))
                AINotice(systemImage: "info.circle", title: String(localized: "Los conceptos pueden llevar nombres"),
                         detail: String(localized: "Por ejemplo, el de quien te hizo una transferencia."), tone: .info)
                if source == .shared {
                    AIFootnote(text: String(localized: "No se envían tus saldos, tus categorías ni tus otros movimientos. El servidor no guarda tus filas ni tu petición. Solo apunta quién pide, cuándo y cuánto cuesta."))
                    if !isOwner {
                        AIFootnote(text: String(localized: "Quien te ha dado acceso ve cuánto gastas, pero no qué importas."), systemImage: "eye")
                    }
                } else {
                    AIFootnote(text: String(localized: "No se envían tu nombre, tus saldos, tus categorías ni tus otros movimientos."))
                }
                Text("Se pregunta una vez. Puedes cambiarlo en «Ajustes › IA».").textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
        } footer: {
            ButtonPair {
                Button { dismiss() } label: { WholeWordsText("Ahora no") }.buttonStyle(SecondaryButtonStyle())
                Button(action: allow) { WholeWordsText("Enviar") }.buttonStyle(PrimaryButtonStyle())
            }
        }
    }

    private func item(_ systemImage: String, _ title: String, _ detail: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: Spacing.s12) {
            Image(systemName: systemImage).frame(width: 24).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).textStyle(.cuerpoFuerte)
                Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
        }
        .accessibilityElement(children: .combine)
    }
}
