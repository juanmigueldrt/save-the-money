import SwiftUI
import STMCore
import STMUI

/// Apunta el pago de la tarjeta como una transferencia: sale de la cuenta de pago y entra en la tarjeta.
struct CardPaymentFormView: View {
    let account: Account

    @Environment(CreditCardModel.self) private var cards
    @Environment(FinanceModel.self) private var finance
    @Environment(UndoCenter.self) private var undo
    @Environment(MoneyFlight.self) private var flight
    @Environment(\.dismiss) private var dismiss
    @State private var amount = ""
    @State private var day = Date()
    @State private var from: UUID?
    @State private var error: String?
    @State private var isWorking = false
    @State private var isDone = false
    /// Uno por formulario: si «Apuntar» se repite tras un fallo de red, el pago no se guarda dos veces.
    @State private var transferId = UUID()

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Importe", text: $amount)
                        .decimalInput()
                    DatePicker("Día", selection: $day, displayedComponents: .date)
                    Picker("Desde", selection: $from) {
                        Text("Elige una cuenta").tag(UUID?.none)
                        ForEach(finance.activeAccounts.filter { $0.id != account.id && !$0.kind.isLiability }) {
                            Text($0.name).tag(Optional($0.id))
                        }
                    }
                } footer: {
                    Text("Se apuntan dos movimientos de transferencia: la salida de la cuenta y la entrada en la tarjeta.")
                }
                if let error {
                    Section { ErrorText(message: error) }
                }
            }
            .formStyle(.grouped)
            .sheetBackground()
            .navigationTitle("Pago de \(account.name)")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { CancelButton { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    SaveButton(title: String(localized: "Apuntar"), isWorking: isWorking, isDone: isDone) { Task { await save() } }
                        .disabled(from == nil)
                }
            }
        }
        .frame(minWidth: 360, minHeight: 320)
        .onAppear {
            let summary = cards.summary(for: account)
            from = summary?.terms.payFromAccountId
            if let next = summary?.next, next.amount.minor > 0 {
                amount = next.amount.plainText
                if next.due <= CalendarDay() { day = next.due.date() }
            }
        }
        .asksBeforeLeaving(FormAmount(amount), day, from, saved: isDone)
    }

    private func save() async {
        guard let money = Money(entered: amount), money.minor > 0 else { error = String(localized: "El importe no es válido."); return }
        guard let source = finance.accounts.first(where: { $0.id == from }) else {
            error = String(localized: "Elige la cuenta desde la que pagas.")
            return
        }
        isWorking = true
        defer { isWorking = false }
        // D11: la ficha sale de la cuenta y va a lo que queda disponible en la tarjeta.
        let paid = await flight.still {
            guard await finance.transfer(id: transferId, from: source, to: account, amount: money, on: CalendarDay(day),
                                         description: "Pago de \(account.name)", toDescription: "Pago de la tarjeta") else { return false }
            let legs = finance.savedLegs
            undo.offer(String(localized: "Pago apuntado")) { try await finance.removeSaved(legs) }
            await flight.close(showing: $isDone, trip: .cardPayment(money, card: account.id), undo: undo, dismiss: { dismiss() })
            return true
        }
        if !paid { error = finance.error }
    }
}
