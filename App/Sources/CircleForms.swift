import SwiftUI
import STMCore
import STMUI

/// Lo que se va escribiendo de una junta, antes de guardarla.
struct CircleDraft: Equatable {
    /// Cuántas personas propone una por turnos nueva.
    static let startingPeople = 5

    var kind: CircleKind
    var name: String
    /// «Tu parte» o, por turnos, el aporte de cada persona, como se ha escrito.
    var amount: String
    var cadence: CircleCadence
    var startsOn: CalendarDay
    /// Bote común: es opcional decirlo.
    var people: Int?
    private(set) var turns: [Turn]
    private(set) var mine: UUID

    /// Un hueco del orden; su `id` lo sigue cuando se mueve o cambia de nombre.
    struct Turn: Identifiable, Equatable {
        let id = UUID()
        var name: String
    }

    init(_ circle: SavingsCircle?, kind: CircleKind = .pot, today: CalendarDay) {
        self.kind = circle?.kind ?? kind
        name = circle?.name ?? ""
        amount = (circle?.myTarget ?? circle?.contribution)?.plainText ?? ""
        cadence = circle?.cadence ?? .month
        startsOn = circle?.startsOn ?? today
        people = circle?.people
        let names = circle?.turns ?? [String(localized: "Tú")] + (2...Self.startingPeople).map(Self.person)
        turns = names.map { Turn(name: $0) }
        let index = (circle?.myTurn ?? 1) - 1
        mine = turns[turns.indices.contains(index) ? index : 0].id
    }

    private static func person(_ number: Int) -> String { String(localized: "Persona \(number)") }

    var money: Money? { Money(entered: amount).flatMap { $0.minor > 0 ? $0 : nil } }
    var isRotating: Bool { kind == .rotating }
    var peopleCount: Int? { isRotating ? turns.count : people }

    /// `base` como quedaría ahora.
    func applied(to base: SavingsCircle, today: CalendarDay) -> SavingsCircle {
        var circle = base
        circle.name = name
        circle.kind = kind
        circle.cadence = cadence
        circle.startsOn = startsOn
        circle.myTarget = isRotating ? nil : money
        circle.people = isRotating ? nil : people
        circle.contribution = isRotating ? money : nil
        circle.turns = isRotating ? turns.map(\.name) : nil
        circle.myTurn = isRotating ? turns.firstIndex { $0.id == mine }.map { $0 + 1 } : nil
        // Si el turno propio pasa a ser más adelante, no puede estar cobrado.
        if let day = CircleProgress(circle, contributions: [], today: today).myDay, day > today { circle.payoutReceivedOn = nil }
        return circle
    }

    mutating func rename(_ id: UUID, _ name: String) {
        if let index = turns.firstIndex(where: { $0.id == id }) { turns[index].name = name }
    }

    mutating func move(_ index: Int, by step: Int) {
        if turns.indices.contains(index), turns.indices.contains(index + step) { turns.swapAt(index, index + step) }
    }

    mutating func addPerson() {
        if isRotating { turns.append(Turn(name: Self.person(turns.count + 1))) } else { people = people.map { $0 + 1 } ?? SavingsCircle.peopleRange.lowerBound }
    }

    /// Por turnos se quita la última que no sea la propia. En un bote común, bajar de dos es no decirlo.
    mutating func removePerson() {
        if isRotating {
            if let index = turns.lastIndex(where: { $0.id != mine }) { turns.remove(at: index) }
        } else {
            people = people.flatMap { $0 > SavingsCircle.peopleRange.lowerBound ? $0 - 1 : nil }
        }
    }

    var canAddPerson: Bool { (peopleCount ?? 0) < SavingsCircle.peopleRange.upperBound }
    var canRemovePerson: Bool { isRotating ? turns.count > SavingsCircle.peopleRange.lowerBound : people != nil }
}

/// Una junta nueva, por pasos: qué forma tiene, sus datos y, por turnos, quién cobra cuándo. Al editarla la forma no se puede cambiar.
struct CircleFormView: View {
    private enum Step: Int { case kind, details, order }

    let circle: SavingsCircle?
    /// «Cambiar el orden»: solo eso.
    let isOrder: Bool
    let onCreated: (SavingsCircle) -> Void
    @Environment(UndoCenter.self) private var undo
    @Environment(CircleModel.self) private var circles
    @Environment(\.dismiss) private var dismiss
    @State private var step: Step
    @State private var draft: CircleDraft
    @State private var isDateOpen = false
    /// Uno por formulario: reintentar el alta con el mismo no crea otra junta.
    @State private var newId = UUID()
    @State private var issue: SavingsCircle.Issue?
    @State private var error: String?
    @State private var isWorking = false

    init(circle: SavingsCircle?, kind: CircleKind = .pot, isOrder: Bool = false, onCreated: @escaping (SavingsCircle) -> Void = { _ in }) {
        self.circle = circle
        self.isOrder = isOrder
        self.onCreated = onCreated
        _step = State(initialValue: circle == nil ? .kind : isOrder ? .order : .details)
        _draft = State(initialValue: CircleDraft(circle, kind: kind, today: CalendarDay()))
    }

    private var isLast: Bool { step == .order || (step == .details && (!draft.isRotating || circle != nil)) }
    private var isNameIssue: Bool { issue == .nameMissing || issue == .nameTooLong }
    private var isAmountIssue: Bool { issue == .targetNotPositive || issue == .contributionNotPositive }

    var body: some View {
        PanelSheet(title: title, detail: circle == nil ? String(localized: "Paso \(step.rawValue + 1) de \(draft.isRotating ? 3 : 2)") : nil) {
            VStack(alignment: .leading, spacing: Spacing.s16) {
                switch step {
                case .kind: kinds
                case .details: details
                case .order: order
                }
            }
        } footer: {
            VStack(spacing: Spacing.s12) {
                if !isNameIssue { ErrorText(message: error ?? issue?.text) }
                ButtonPair {
                    if circle == nil, step != .kind {
                        Button(action: back) { WholeWordsText("Atrás") }.buttonStyle(SecondaryButtonStyle()).disabled(isWorking)
                    }
                    Button(action: next) { WholeWordsText(isLast ? circle == nil ? "Crear junta" : "Guardar" : "Seguir") }
                        .buttonStyle(PrimaryButtonStyle()).keyboardShortcut(.defaultAction).disabled(isWorking)
                }
            }
        }
        .onChange(of: draft) {
            issue = nil
            error = nil
        }
        .asksBeforeLeaving(draft)
    }

    private var title: String {
        circle == nil ? String(localized: "Nueva junta") : isOrder ? String(localized: "Cambiar el orden") : String(localized: "Editar junta")
    }

    private func question(_ text: LocalizedStringResource) -> some View { WholeWordsText(text).textStyle(.titulo).accessibilityAddTraits(.isHeader) }

    // MARK: 1. Tipo

    @ViewBuilder private var kinds: some View {
        let isPot = !draft.isRotating
        question("¿Cómo será?")
        VStack(spacing: Spacing.s12) {
            option(.pot, "banknote", String(localized: "Varias personas ahorran para un mismo objetivo."))
            option(.rotating, "arrow.triangle.2.circlepath", String(localized: "Cada uno pone lo mismo y cada vez cobra una persona."))
        }
        VStack(alignment: .leading, spacing: Spacing.s4) {
            Text(isPot ? "Ejemplo de bote común" : "Ejemplo por turnos").textStyle(.cuerpoFuerte)
            Text(isPot ? "Un viaje entre 4 personas. Apuntas solo tu parte: 200,00 €. Vas sumando lo que pones hasta llegar."
                       : "5 personas ponen 50,00 € al mes. Cada mes una cobra 250,00 €. En 5 meses han cobrado todas.")
                .textStyle(.cuerpo).foregroundStyle(Palette.texto2)
        }
        .padding(Spacing.s16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(ControlFill(), in: RoundedRectangle(cornerRadius: Radius.interior, style: .continuous))
        .accessibilityElement(children: .combine)
        Label("Es un apunte solo tuyo: no se avisa a nadie. El tipo no se puede cambiar después.", systemImage: "info.circle")
            .textStyle(.detalle).foregroundStyle(Palette.texto2)
    }

    private func option(_ kind: CircleKind, _ systemImage: String, _ detail: String) -> some View {
        let isChosen = draft.kind == kind
        let shape = RoundedRectangle(cornerRadius: Radius.interior, style: .continuous)
        return Button { draft.kind = kind } label: {
            HStack(spacing: Spacing.s12) {
                SavingsIcon(systemImage: systemImage)
                VStack(alignment: .leading, spacing: 2) {
                    Text(kind.title).textStyle(.cuerpoFuerte)
                    Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
                }
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                Circle().strokeBorder(isChosen ? Palette.texto : Palette.bordeControl, lineWidth: 2)
                    .overlay { if isChosen { Circle().fill(Palette.texto).padding(7) } }
                    .frame(width: 24, height: 24)
            }
            .padding(Spacing.s12)
            .overlay(shape.strokeBorder(isChosen ? Palette.texto : Palette.borde, lineWidth: isChosen ? 2 : 1))
            .contentShape(shape)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isChosen ? .isSelected : [])
    }

    // MARK: 2. Datos

    @ViewBuilder private var details: some View {
        let isRotating = draft.isRotating
        if circle == nil, !isRotating { question("¿Qué pones tú?") }
        NameField(label: String(localized: "Nombre"), name: $draft.name, startsFocused: circle == nil, error: isNameIssue ? issue?.text : nil, submit: next)
        VStack(alignment: .leading, spacing: Spacing.s8) {
            BigAmountField(label: isRotating ? String(localized: "Aporte de cada persona") : String(localized: "Tu parte"), text: $draft.amount,
                           hasError: isAmountIssue, startsFocused: false)
            if !isRotating { help("Lo que pones tú en total. No hace falta saber el resto.") }
        }
        VStack(alignment: .leading, spacing: Spacing.s8) {
            Text(isRotating ? "Cada cuánto" : "Cada cuánto aportas").textStyle(.detalleFuerte).accessibilityHidden(true)
            CapsuleSegmented(isRotating ? String(localized: "Cada cuánto") : String(localized: "Cada cuánto aportas"), selection: $draft.cadence,
                             options: CircleCadence.allCases) { $0.title }
            if !isRotating { help("Cuánto pones cada vez lo eliges al aportar.") }
        }
        DateField(label: isRotating ? String(localized: "Primer turno") : String(localized: "Primer aporte"),
                  day: Binding { draft.startsOn } set: { if let day = $0 { draft.startsOn = day } }, isOpen: $isDateOpen)
        people
        if isRotating, let money = draft.money { result(money) }
    }

    private func help(_ text: LocalizedStringKey) -> some View { Text(text).textStyle(.detalle).foregroundStyle(Palette.texto2) }

    /// Cuántas personas son. Sin decirlo, una raya.
    private var people: some View {
        let count = draft.peopleCount
        return HStack(spacing: Spacing.s8) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Personas").textStyle(.cuerpoFuerte)
                help(draft.isRotating ? "Contigo incluido" : "Contigo incluido. Es opcional.")
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Button("Una persona menos", systemImage: "minus") { draft.removePerson() }.disabled(!draft.canRemovePerson)
            Text(count.map(String.init) ?? "–").textStyle(.cifra).frame(minWidth: 32)
                .accessibilityLabel(count.map { String(localized: "\($0) personas") } ?? String(localized: "Sin decir"))
            Button("Una persona más", systemImage: "plus") { draft.addPerson() }.disabled(!draft.canAddPerson)
        }
        .buttonStyle(CircleButtonStyle(fill: Palette.relleno))
    }

    /// Lo que sale de esos datos: cuánto cobra cada persona, cuánto se pone en total y cuándo acaba.
    private func result(_ money: Money) -> some View {
        let count = draft.turns.count, total = Money(minor: money.minor * count)
        let last = draft.cadence.recurrence.occurrence(count - 1, from: draft.startsOn)
        return VStack(spacing: 0) {
            fact("Cobra cada persona") { SignedAmount(amount: total, tone: .normal) }
            Divider().overlay(Palette.borde)
            fact("Pones en total") { SignedAmount(amount: -total, tone: .normal) }
            Divider().overlay(Palette.borde)
            fact("Último turno") { Text("\(last.shortText) \(String(last.year))").textStyle(.cuerpoFuerte) }
        }
        .padding(.horizontal, Spacing.s16)
        .background(ControlFill(), in: RoundedRectangle(cornerRadius: Radius.interior, style: .continuous))
    }

    private func fact(_ label: LocalizedStringResource, @ViewBuilder value: () -> some View) -> some View {
        PairRow { WholeWordsText(label).textStyle(.cuerpo) } trailing: { value() }
            .frame(minHeight: ControlSize.hitTarget)
            .accessibilityElement(children: .combine)
    }

    // MARK: 3. Orden

    @ViewBuilder private var order: some View {
        if circle == nil { question("¿Quién cobra cuándo?") }
        VStack(spacing: 0) {
            ForEach(Array(draft.turns.enumerated()), id: \.element.id) { index, turn in
                if index > 0 { Divider().overlay(Palette.borde) }
                turnRow(index, turn)
            }
        }
        help("Usa las flechas para cambiar el orden. Toca un nombre para cambiarlo. Son notas tuyas: no se avisa a nadie.")
    }

    private func turnRow(_ index: Int, _ turn: CircleDraft.Turn) -> some View {
        let isMine = turn.id == draft.mine
        let who = isMine ? String(localized: "Tú") : turn.name
        let day = draft.cadence.recurrence.occurrence(index, from: draft.startsOn)
        return HStack(spacing: Spacing.s8) {
            Text("\(index + 1)").textStyle(.cuerpoFuerte).foregroundStyle(Palette.texto2).frame(minWidth: 20)
            VStack(alignment: .leading, spacing: 2) {
                if isMine {
                    Text(who).textStyle(.cuerpoFuerte)
                } else {
                    TextField("Persona \(index + 1)", text: Binding { turn.name } set: { draft.rename(turn.id, $0) })
                        .textFieldStyle(.plain)
                        .font(TextStyle.cuerpoFuerte.font)
                        .submitLabel(.done)
                }
                Text(draft.cadence == .month ? "\(MonthKey(day).shortName.capitalized) \(String(day.year))" : "\(day.shortText) \(String(day.year))")
                    .textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Button("Subir: \(who)", systemImage: "arrow.up") { draft.move(index, by: -1) }.disabled(index == 0)
            Button("Bajar: \(who)", systemImage: "arrow.down") { draft.move(index, by: 1) }.disabled(index == draft.turns.count - 1)
        }
        .buttonStyle(CircleButtonStyle(fill: Palette.relleno))
        .frame(minHeight: 60)
    }

    // MARK: Pasos

    private func back() { step = Step(rawValue: step.rawValue - 1) ?? .kind }

    private func next() {
        guard !isWorking else { return }
        guard step != .kind else { return step = .details }
        let item = draft.applied(to: circle ?? SavingsCircle(id: newId, householdId: circles.household.id, name: draft.name, kind: draft.kind,
                                                             startsOn: draft.startsOn), today: circles.day)
        issue = item.issue
        if isAmountIssue, !draft.amount.isEmpty, Money(entered: draft.amount) == nil { error = String(localized: "El importe no es válido.") }
        guard issue == nil else { return }
        guard isLast else { return step = .order }
        isWorking = true
        Task {
            if let saved = await circles.save(item) {
                undo.forget()
                dismiss()
                if circle == nil { onCreated(saved) }
            } else {
                error = circles.error
            }
            isWorking = false
        }
    }
}

/// Apuntar un aporte a una junta: cuánto, ya escrito si se sabe, y qué día.
struct CircleContributionView: View {
    let circle: SavingsCircle
    @Environment(CircleModel.self) private var circles
    @Environment(UndoCenter.self) private var undo
    @Environment(MoneyFlight.self) private var flight
    @Environment(\.dismiss) private var dismiss
    /// Nil hasta que se toca: se ve lo propuesto.
    @State private var typed: String?
    @State private var picked: CalendarDay?
    @State private var isDateOpen = false
    /// Uno por formulario: repetir el aporte con el mismo no lo apunta dos veces.
    @State private var newId = UUID()
    @State private var error: String?
    @State private var isWorking = false
    @State private var isDone = false

    var body: some View {
        let suggested = circles.progress(circle).suggested?.plainText
        let amount = typed ?? suggested ?? "", day = picked ?? circles.day
        PanelSheet(title: String(localized: "Aportar a \(circle.trimmedName)")) {
            VStack(alignment: .leading, spacing: Spacing.s16) {
                BigAmountField(text: Binding { amount } set: { typed = $0 }, hasError: error != nil, startsFocused: suggested == nil)
                    .moneySpot(MoneyTrip.written)
                DateField(label: String(localized: "Fecha"), day: Binding { day } set: { picked = $0 }, isOpen: $isDateOpen)
                PaymentNote(text: String(localized: "Save the Money no mueve el dinero: solo lo apunta."))
            }
        } footer: {
            VStack(spacing: Spacing.s12) {
                ErrorText(message: error)
                SaveButton(title: String(localized: "Guardar"), isWorking: isWorking, isDone: isDone) { save(amount, day) }
                    .buttonStyle(PrimaryButtonStyle()).keyboardShortcut(.defaultAction)
            }
        }
        .onChange(of: typed) { error = nil }
        .asksBeforeLeaving(FormAmount(amount), day, saved: isDone)
    }

    private func save(_ amount: String, _ day: CalendarDay) {
        guard !isWorking else { return }
        guard let money = Money(entered: amount), money.minor > 0 else { return error = String(localized: "El importe no es válido.") }
        isWorking = true
        // Lo propuesto cambia en cuanto se guarda: mientras se cierra la hoja se sigue viendo lo escrito.
        typed = amount
        // D6 y D7: la ficha sale de lo escrito y va a tu parte o a quien cobra este mes.
        let trip = MoneyTrip.toCircle(money, circles.progress(circle))
        Task {
            defer { isWorking = false }
            let saved = await flight.still {
                // Guardado, se cierra aunque no se encuentre después: entonces no hay «Deshacer».
                guard await circles.contribute(money, to: circle, on: day, id: newId, undo: undo) else { return false }
                await flight.close(showing: $isDone, trip: trip, undo: undo, dismiss: { dismiss() })
                return true
            }
            if !saved { error = circles.error }
        }
    }
}

/// «Tu nota», sin pasar por el formulario entero.
struct CircleNoteView: View {
    let circle: SavingsCircle
    @Environment(UndoCenter.self) private var undo
    @Environment(CircleModel.self) private var circles
    @Environment(\.dismiss) private var dismiss
    @State private var text: String
    @State private var error: String?
    @State private var isWorking = false

    init(circle: SavingsCircle) {
        self.circle = circle
        _text = State(initialValue: circle.note ?? "")
    }

    var body: some View {
        PanelSheet(title: String(localized: "Tu nota"), detail: circle.trimmedName) {
            NameField(label: String(localized: "Tu nota"), name: $text, help: String(localized: "Solo la ves tú."), maxLines: 6, error: error, submit: save)
        } footer: {
            Button("Guardar", action: save).buttonStyle(PrimaryButtonStyle()).keyboardShortcut(.defaultAction).disabled(isWorking)
        }
        .onChange(of: text) { error = nil }
        .asksBeforeLeaving(text)
    }

    private func save() {
        guard !isWorking else { return }
        var changed = circle
        changed.note = text
        isWorking = true
        Task {
            if await circles.save(changed) != nil {
                undo.forget()
                dismiss()
            } else {
                error = circles.error
            }
            isWorking = false
        }
    }
}
