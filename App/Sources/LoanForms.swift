import SwiftUI
import STMCore
import STMUI

/// Apuntar un préstamo o editarlo: de quién es, cuánto, a quién, cuándo y si avisar.
struct LoanFormView: View {
    private enum DateKind { case lent, due }

    let loan: Loan?
    @Environment(LoanModel.self) private var loans
    @Environment(UndoCenter.self) private var undo
    @Environment(MoneyFlight.self) private var flight
    @Environment(\.dismiss) private var dismiss
    @AppStorage(LocalReminders.enabledKey) private var remindersEnabled = true
    @State private var direction: LoanDirection
    @State private var amount: String
    @State private var person: String
    @State private var lentOn: CalendarDay?
    @State private var dueOn: CalendarDay?
    @State private var remind: Bool
    /// El calendario abierto: solo uno cada vez.
    @State private var openDate: DateKind?
    /// Uno por formulario: reintentar el alta con el mismo no crea otro préstamo.
    @State private var newId = UUID()
    @State private var issue: Loan.Issue?
    @State private var error: String?
    @State private var isWorking = false
    @State private var isDone = false

    init(loan: Loan?, direction: LoanDirection) {
        self.loan = loan
        _direction = State(initialValue: direction)
        _amount = State(initialValue: loan?.amount.plainText ?? "")
        _person = State(initialValue: loan?.person ?? "")
        _lentOn = State(initialValue: loan?.lentOn)
        _dueOn = State(initialValue: loan?.dueOn)
        _remind = State(initialValue: loan?.remind ?? true)
    }

    private var lent: CalendarDay { lentOn ?? loans.day }
    private var isPersonIssue: Bool { issue == .personMissing || issue == .personTooLong }

    var body: some View {
        PanelSheet(title: loan == nil ? String(localized: "Apuntar préstamo") : String(localized: "Editar préstamo")) {
            VStack(alignment: .leading, spacing: Spacing.s16) {
                CapsuleSegmented(String(localized: "Tipo"), selection: $direction, options: LoanDirection.allCases) { $0.title }
                BigAmountField(text: $amount, hasError: issue == .amountNotPositive, startsFocused: loan == nil)
                NameField(label: String(localized: "Persona"), name: $person, help: String(localized: "Solo la ves tú. No se le avisa."),
                          systemImage: "person", startsFocused: false, error: isPersonIssue ? issue?.text : nil, submit: save)
                DateField(label: String(localized: "Fecha del préstamo"), day: Binding { lent } set: { lentOn = $0 }, isOpen: isOpen(.lent))
                VStack(alignment: .leading, spacing: 0) {
                    DateField(label: String(localized: "Fecha acordada"), day: $dueOn, start: max(lent, loans.day), isOpen: isOpen(.due))
                    if dueOn != nil {
                        Button("Quitar la fecha acordada") {
                            dueOn = nil
                            openDate = nil
                        }
                        .buttonStyle(TextButtonStyle())
                        .padding(.leading, -Spacing.s12)
                    }
                }
                // Sin fecha acordada no hay día del que avisar, y de lo devuelto no se avisa.
                if dueOn != nil, loan?.isSettled != true { reminder }
            }
        } footer: {
            VStack(spacing: Spacing.s12) {
                if !isPersonIssue { ErrorText(message: error ?? issue?.text) }
                SaveButton(title: String(localized: "Guardar"), isWorking: isWorking, isDone: isDone, action: save)
                    .buttonStyle(PrimaryButtonStyle()).keyboardShortcut(.defaultAction)
            }
        }
        .onChange(of: [amount, person, lentOn?.iso, dueOn?.iso]) {
            issue = nil
            error = nil
        }
        .asksBeforeLeaving(direction, FormAmount(amount), person, lentOn, dueOn, remind, saved: isDone)
    }

    @ViewBuilder private var reminder: some View {
        Toggle(isOn: $remind) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Recordármelo").textStyle(.cuerpoFuerte)
                Text("El día antes, a las 9:00").textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .toggleStyle(.switch)
        .tint(Palette.acento)
        .frame(minHeight: ControlSize.large)
        // Todos los avisos con fecha dependen del mismo ajuste: sin decirlo, este no llegaría y no se sabría por qué.
        if remind, !remindersEnabled {
            Text("Ahora no te llegará: enciende «Avisos de pagos fijos» en Ajustes.").textStyle(.detalle).foregroundStyle(Palette.texto2)
        }
    }

    private func isOpen(_ kind: DateKind) -> Binding<Bool> {
        Binding { openDate == kind } set: { openDate = $0 ? kind : nil }
    }

    private func save() {
        guard !isWorking else { return }
        var item = loan ?? Loan(id: newId, householdId: loans.household.id, direction: direction, person: person, amount: .zero, lentOn: lent)
        item.direction = direction
        item.person = person
        item.amount = Money(entered: amount) ?? .zero
        item.lentOn = lent
        item.dueOn = dueOn
        item.remind = remind && dueOn != nil
        issue = item.issue
        if issue == .amountNotPositive, !amount.isEmpty, Money(entered: amount) == nil { error = String(localized: "El importe no es válido.") }
        guard issue == nil else { return }
        isWorking = true
        Task {
            defer { isWorking = false }
            guard loan == nil else {
                // Un cambio no se deshace, y el aviso de antes ya no es de lo último.
                if await loans.save(item, undo: undo) != nil { dismiss() } else { error = loans.error }
                return
            }
            // D9: la fila de esa persona se abre y la ficha sube de ella al total.
            let saved = await flight.still {
                guard let saved = await loans.save(item, undo: undo) else { return false }
                await flight.close(showing: $isDone, trip: .loan(saved), undo: undo, dismiss: { dismiss() })
                return true
            }
            if !saved { error = loans.error }
        }
    }
}

/// «Cambiar fecha» o «Poner fecha», sin pasar por el formulario entero.
struct LoanDateView: View {
    let loan: Loan
    @Environment(LoanModel.self) private var loans
    @Environment(UndoCenter.self) private var undo
    @Environment(\.dismiss) private var dismiss
    @State private var picked: CalendarDay?
    @State private var error: String?
    @State private var isWorking = false

    var body: some View {
        // Volver a acordar una fecha ya pasada no tiene sentido: empieza en hoy.
        let day = picked ?? max(loan.dueOn ?? loans.day, loans.day)
        PanelSheet(title: loan.dateTitle, detail: loan.trimmedPerson) {
            DayPicker(label: String(localized: "Fecha acordada"), day: Binding { day } set: { picked = $0 })
        } footer: {
            VStack(spacing: Spacing.s12) {
                ErrorText(message: error)
                Button("Guardar") { save(day) }.buttonStyle(PrimaryButtonStyle()).keyboardShortcut(.defaultAction).disabled(isWorking)
            }
        }
        .asksBeforeLeaving(day)
    }

    private func save(_ day: CalendarDay) {
        var changed = loan
        changed.dueOn = day
        isWorking = true
        Task {
            if await loans.save(changed, undo: undo) != nil { dismiss() } else { error = loans.error }
            isWorking = false
        }
    }
}

/// El importe en grande, con su moneda detrás y la línea de debajo. También hace cuentas, como `AmountField`.
struct BigAmountField: View {
    var label = String(localized: "Importe")
    @Binding var text: String
    let hasError: Bool
    let startsFocused: Bool
    @FocusState private var isFocused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s4) {
            Text(label).textStyle(.detalleFuerte).accessibilityHidden(true)
            AmountField(label, text: $text, prompt: Text(verbatim: ""), showsKeysBelow: true)
                .textFieldStyle(.plain)
                .textStyle(.cifraEnorme)
                .focused($isFocused)
                .padding(.trailing, Spacing.s40)
                .overlay(alignment: .topLeading) { currency }
            Rectangle()
                .fill(hasError ? Palette.error : isFocused ? Palette.foco : Palette.bordeControl)
                .frame(height: hasError || isFocused ? 2 : 1)
        }
        .onAppear { if startsFocused { isFocused = true } }
    }

    /// Detrás de lo escrito, que repetido e invisible la empuja; sin nada escrito, el ejemplo se ve.
    private var currency: some View {
        HStack(spacing: Spacing.s8) {
            Text(verbatim: text.isEmpty ? "0,00" : text).opacity(text.isEmpty ? 1 : 0)
            Text(verbatim: "€").fixedSize()
        }
        .foregroundStyle(text.isEmpty ? Palette.texto2 : Palette.texto)
        // La misma letra que el campo: lo escrito, repetido e invisible, empuja el €.
        .font(TextStyle.cifraEnorme.numbers)
        .textStyle(.cifraEnorme)
        .lineLimit(1)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// Una fecha con su etiqueta encima; al tocarla se abre el calendario debajo.
struct DateField: View {
    let label: String
    @Binding var day: CalendarDay?
    /// El día que se pone al abrirla sin ninguno: el calendario no avisa si se toca el que ya marca.
    var start: CalendarDay?
    @Binding var isOpen: Bool

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: Radius.interior, style: .continuous)
        VStack(alignment: .leading, spacing: Spacing.s8) {
            Text(label).textStyle(.detalleFuerte).accessibilityHidden(true)
            Button {
                if day == nil { day = start }
                isOpen.toggle()
            } label: {
                HStack(spacing: Spacing.s8) {
                    Image(systemName: "calendar").frame(width: 20).accessibilityHidden(true)
                    Text(text).textStyle(.cuerpo)
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, Spacing.s16)
                .frame(minHeight: ControlSize.large)
                .overlay(shape.strokeBorder(isOpen ? Palette.foco : Palette.bordeControl, lineWidth: isOpen ? 2 : 1))
                .contentShape(shape)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(label)
            .accessibilityValue(text)
            .accessibilityHint(isOpen ? "Cierra el calendario" : "Abre el calendario")
            if isOpen, let day { DayPicker(label: label, day: Binding { day } set: { self.day = $0 }) }
        }
    }

    /// «21 dic 2026».
    private var text: String { day.map { "\($0.shortText) \($0.year)" } ?? String(localized: "Sin fecha") }
}

struct DayPicker: View {
    let label: String
    @Binding var day: CalendarDay

    var body: some View {
        DatePicker(label, selection: Binding { day.date() } set: { day = CalendarDay($0) }, displayedComponents: .date)
            .datePickerStyle(.graphical)
            .labelsHidden()
            .frame(maxWidth: .infinity)
    }
}
