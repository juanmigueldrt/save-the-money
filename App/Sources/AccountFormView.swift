import SwiftUI
import Charts
import STMCore
import STMUI

// MARK: Formularios

/// Crear o editar una cuenta.
struct AccountFormView: View {
    let account: Account?
    /// Tipo con el que empieza una cuenta nueva (p. ej. tarjeta, desde la pantalla de tarjetas).
    var initialKind: AccountKind = .checking

    @Environment(FinanceModel.self) private var finance
    @Environment(BudgetModel.self) private var budgets
    @Environment(PlanningModel.self) private var planning
    @Environment(InvestmentModel.self) private var investments
    @Environment(CreditCardModel.self) private var cards
    @Environment(TrackingModel.self) private var tracking
    @Environment(DashboardModel.self) private var dashboards
    @Environment(LoanModel.self) private var loans
    @Environment(CircleModel.self) private var circles
    @Environment(SessionModel.self) private var session
    @Environment(UndoCenter.self) private var undo
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var kind: AccountKind = .checking
    @State private var openingBalance = ""
    @State private var isDefault = false
    @State private var includeInNetWorth = true
    /// Identificador de la cuenta nueva, uno por formulario: reintentar el alta con el mismo no crea otra.
    @State private var newAccountId = UUID()
    @State private var error: String?
    @State private var isWorking = false
    @State private var confirmingDelete = false
    @State private var debtFit = DebtWarningFit()
    /// Cuántas veces se ha tocado «Ponerle el menos»: con cada una, VoiceOver vuelve al campo.
    @State private var minusApplied = 0

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Nombre, p. ej. Cuenta nómina", text: $name)
                    Picker("Tipo", selection: $kind) {
                        ForEach(AccountKind.allCases, id: \.self) { Text($0.title).tag($0) }
                    }
                    .disabled(isCardLocked)
                    // Con las teclas de cuentas, que traen el menos: en el iPhone es como se escribe una deuda.
                    AmountField(String(localized: "Saldo inicial, p. ej. 1.250,00"), text: $openingBalance,
                                replacingKeys: minusKey(DebtWarning(field: .opening, kind: kind, text: openingBalance)),
                                voiceOverReturn: minusApplied)
                        .measuresDebtField($debtFit)
                } footer: {
                    VStack(alignment: .leading, spacing: Spacing.s4) {
                        if isCardLocked {
                            Text("Una tarjeta de crédito no puede cambiar de tipo.")
                        }
                        // El aviso de una deuda sin el menos va en el sitio de la ayuda (ORC-502).
                        DebtWarningView(field: .opening, kind: kind, text: $openingBalance, fit: $debtFit,
                                        opened: account.flatMap { DebtWarning(field: .opening, kind: $0.kind, text: Self.openingText($0)) },
                                        applied: { minusApplied += 1 })
                        if DebtWarning(field: .opening, kind: kind, text: openingBalance) == nil {
                            Text(kind.isLiability
                                 ? "Lo que debías antes del primer movimiento, en negativo."
                                 : "El saldo inicial es lo que había en la cuenta antes del primer movimiento que apuntes o importes.")
                        }
                        Text("Solo tú ves esta cuenta.")
                    }
                }
                Section {
                    Toggle("Cuenta predeterminada", isOn: $isDefault)
                    Toggle("Contar en el patrimonio", isOn: $includeInNetWorth)
                } footer: {
                    Text("La predeterminada sale elegida al apuntar un movimiento. Sin «Contar en el patrimonio», la cuenta sigue con su saldo pero no suma en «Saldo total» ni en el patrimonio neto.")
                }
                if let account {
                    Section {
                        Button(account.isArchived ? "Desarchivar" : "Archivar") { Task { await toggleArchive() } }
                        Button("Borrar cuenta y sus movimientos", role: .destructive) { confirmingDelete = true }
                    }
                }
                if let error {
                    Section { ErrorText(message: error) }
                }
            }
            .formStyle(.grouped)
            .measuresDebtWarningFit($debtFit)
            .sheetBackground()
            .navigationTitle(account == nil ? "Nueva cuenta" : "Editar cuenta")
            .formToolbar(isWorking: isWorking, cancel: { dismiss() }, save: { await save() })
            .confirmationDialog("¿Borrar esta cuenta?", isPresented: $confirmingDelete, titleVisibility: .visible) {
                Button("Borrar cuenta y movimientos", role: .destructive) { Task { await delete() } }
            } message: {
                Text("Se borran también todos sus movimientos. No se puede deshacer.")
            }
        }
        .frame(minWidth: 360, minHeight: 360)
        .onAppear(perform: fill)
        .asksBeforeLeaving(name, kind, FormAmount(openingBalance, blankIsZero: true), isDefault, includeInNetWorth)
    }

    /// «Ponerle el menos» en la barra del teclado, si el aviso no cabe encima.
    private func minusKey(_ warning: DebtWarning?) -> (title: String, action: () -> Void)? {
        guard let warning, !debtFit.fits else { return nil }
        return (String(localized: "Ponerle el menos"), { openingBalance = warning.withMinus; minusApplied += 1 })
    }

    /// Una tarjeta ya creada no puede cambiar de tipo (el servidor también lo rechaza).
    private var isCardLocked: Bool { account?.kind == .creditCard }

    private func fill() {
        guard let account else {
            kind = initialKind
            return
        }
        name = account.name
        kind = account.kind
        openingBalance = Self.openingText(account)
        isDefault = account.isDefault
        includeInNetWorth = account.includeInNetWorth
    }

    /// El saldo inicial guardado, como sale en el campo al editar.
    static func openingText(_ account: Account) -> String {
        account.openingBalance.minor == 0 ? "" : account.openingBalance.plainText
    }

    private var parsedOpening: Money? {
        openingBalance.trimmingCharacters(in: .whitespaces).isEmpty ? .zero : Money(entered: openingBalance)
    }

    /// Quién la ve lo decide quien la crea (`created_by`): al editar se queda como estaba; una nueva es de quien la crea.
    private var ownerId: UUID? {
        if let account { return account.ownerId }
        if case .ready(let profile, _) = session.state { return profile.id }
        return nil
    }

    private func save() async {
        guard let opening = parsedOpening else { error = String(localized: "El saldo inicial no es un importe válido."); return }
        let draft = AccountDraft(id: newAccountId, name: name, kind: kind, openingBalance: opening, ownerId: ownerId)
        if let issue = draft.issue { error = issue.text; return }
        isWorking = true
        defer { isWorking = false }
        let ok: Bool
        if var updated = account {
            updated.name = draft.trimmedName
            updated.kind = kind
            updated.openingBalance = opening
            updated.ownerId = draft.ownerId
            updated.isDefault = isDefault
            updated.includeInNetWorth = includeInNetWorth
            ok = await finance.updateAccount(updated)
        } else {
            ok = await finance.createAccount(draft)
            // Las dos opciones nuevas se guardan después de crearla (el alta sólo lleva lo básico).
            if ok, isDefault || !includeInNetWorth, var created = finance.account(draft.id) {
                created.isDefault = isDefault
                created.includeInNetWorth = includeInNetWorth
                await finance.updateAccount(created)
            }
        }
        if ok {
            undo.forget()
            dismiss()
        } else {
            error = finance.error
        }
    }

    private func toggleArchive() async {
        guard let account else { return }
        let text = switch (account.kind == .creditCard, account.isArchived) {
        case (true, false): String(localized: "Tarjeta archivada")
        case (true, true): String(localized: "Tarjeta recuperada")
        case (false, false): String(localized: "Cuenta archivada")
        case (false, true): String(localized: "Cuenta recuperada")
        }
        let saved = await undo.archive(account, !account.isArchived, text: text, save: { [finance] item in
            await finance.updateAccount(item) ? finance.accounts.first { $0.id == item.id } : nil
        }, read: { finance.accounts.first { $0.id == account.id } })
        if saved != nil { dismiss() } else { error = finance.error }
    }

    private func delete() async {
        guard let account else { return }
        // Recarga también lo que usaba la cuenta: el servidor lo ha dejado sin ella y con versión nueva.
        let reload = HouseholdReload(finance: finance, budgets: budgets, planning: planning, investments: investments,
                                 cards: cards, tracking: tracking, dashboards: dashboards, loans: loans, circles: circles)
        if await reload.deleteAccount(account) {
            undo.forget()
            dismiss()
        } else {
            error = finance.error
        }
    }
}
