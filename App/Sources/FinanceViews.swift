import SwiftUI
import STMCore
import STMUI

/// Las cuentas con su saldo, para abrirlas, y las archivadas. Va en Patrimonio.
struct AccountsCard: View {
    @Environment(FinanceModel.self) private var finance
    @State private var addingAccount = false

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s16) {
            HStack {
                WholeWordsText("Cuentas")
                    .titleFont(.title2)
                    .foregroundStyle(Palette.label)
                Spacer()
                Button("Añadir", systemImage: "plus") { addingAccount = true }
                    .labelStyle(.titleAndIcon)
                    .font(Typography.subheadlineEmphasis)
            }
            if finance.activeAccounts.isEmpty {
                EmptyHint(text: finance.isLoading ? String(localized: "Cargando…") : String(localized: "Añade tu primera cuenta para empezar a apuntar movimientos o importar un CSV del banco."))
            }
            ForEach(finance.activeAccounts) { link(to: $0) }
            if !finance.archivedAccounts.isEmpty {
                DisclosureGroup("Archivadas (\(finance.archivedAccounts.count))") {
                    ForEach(finance.archivedAccounts) { link(to: $0).padding(.top, Spacing.s8) }
                }
                .font(Typography.subheadlineEmphasis)
                .foregroundStyle(Palette.labelSecondary)
            }
        }
        .card()
        .sheet(isPresented: $addingAccount) { AccountFormView(account: nil) }
    }

    private func link(to account: Account) -> some View {
        NavigationLink { AccountDetailView(account: account) } label: {
            AccountRow(account: account, balance: finance.balance(of: account))
        }
        .buttonStyle(.plain)
    }
}

struct AccountRow: View {
    let account: Account
    let balance: Money

    var body: some View {
        BesideOrBelow {
            HStack(spacing: Spacing.s16) {
                Image(systemName: account.kind.systemImage)
                    .frame(width: 32, height: 32)
                    .foregroundStyle(Palette.label)
                    .background(Palette.bgGrouped, in: RoundedRectangle(cornerRadius: Radius.input))
                VStack(alignment: .leading, spacing: 2) {
                    WholeWordsText(account.name)
                        .font(Typography.headline)
                        .foregroundStyle(Palette.label)
                    Text(account.kind.title)
                        .font(Typography.footnote)
                        .foregroundStyle(Palette.labelSecondary)
                        .lineLimit(1)
                }
                .layoutPriority(1)
            }
            // D1: el saldo cambia cuando llega la ficha.
            WhenArrived(value: balance, figuresOnly: true) { balance in
                AmountText(balance)
                    .textStyle(.cuerpoFuerte)
                    .foregroundStyle(balance.isNegative ? Palette.negativeText : Palette.label)
                    .lineLimit(1)
                    .fixedSize()
                    .rollingNumber(balance)
            }
            .moneySpot(MoneyKeys.accountRow(account.id))
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}

struct MovementRow: View {
    let movement: Movement
    var showsAccount = false
    /// En la lista agrupada por día la fecha ya está en la cabecera.
    var showsDate = true

    @Environment(FinanceModel.self) private var finance

    private var subtitle: String {
        var parts = showsDate ? [movement.bookedOn.shortText] : []
        if let category = finance.category(movement.categoryId) { parts.append(category.name) }
        if showsAccount, let account = finance.account(movement.accountId) { parts.append(account.name) }
        if let counterpart = transferCounterpart { parts.append(counterpart) }
        if let payee = movement.payee { parts.append(payee) }
        if !movement.tags.isEmpty { parts.append(movement.tags.map { "#" + $0 }.joined(separator: " ")) }
        return parts.joined(separator: " · ")
    }

    /// En una pata de transferencia, la cuenta de la otra pata: «Hacia Ahorro» o «Desde Nómina». La otra pata se
    /// busca en los recientes y en las páginas cargadas de la lista; si no está en ninguno, no se pone.
    private var transferCounterpart: String? {
        guard let transferId = movement.transferId,
              let other = finance.recent.first(where: { $0.transferId == transferId && $0.id != movement.id })
                ?? finance.list.rows.first(where: { $0.transferId == transferId && $0.id != movement.id }),
              let account = finance.account(other.accountId) else { return nil }
        return (movement.isExpense ? String(localized: "Hacia ") : String(localized: "Desde ")) + account.name
    }

    @AppStorage(DisplayPreferences.plusSignKey) private var showsPlusSign = false
    @AppStorage(DisplayPreferences.colorAmountsKey) private var colorsAmounts = true

    /// Ingresos en verde y gastos en tinta; con «Colorear importes» apagado, todo en tinta.
    private var amountColor: Color {
        guard colorsAmounts else { return Palette.label }
        return movement.isExpense ? Palette.label : Palette.positiveText
    }

    var body: some View {
        HStack(spacing: Spacing.s16) {
            MerchantBadge(description: movement.description, categoryIcon: finance.category(movement.categoryId)?.icon)
            // Si el importe no cabe al lado, va debajo: nunca se parte ni encoge (ORC-530).
            BesideOrBelow {
                VStack(alignment: .leading, spacing: 2) {
                    Text(MovementText.display(movement.description))
                        .font(Typography.body)
                        .foregroundStyle(Palette.label)
                        .lineLimit(1)
                    Text(subtitle)
                        .font(Typography.footnote)
                        .foregroundStyle(Palette.labelSecondary)
                        .lineLimit(1)
                }
                VStack(alignment: .trailing, spacing: 2) {
                    AmountText(movement.amount, signed: showsPlusSign)
                        .textStyle(.cuerpoFuerte)
                        .foregroundStyle(movement.excluded ? Palette.labelSecondary : amountColor)
                        .strikethrough(movement.excluded)
                        .moneySpot(MoneyKeys.movement(movement.id))
                    if movement.excluded || movement.isReviewed {
                        HStack(spacing: Spacing.s4) {
                            if movement.excluded {
                                Image(systemName: "eye.slash")
                                    .accessibilityLabel("Excluido del presupuesto")
                            }
                            if movement.isReviewed {
                                Image(systemName: "checkmark.circle.fill")
                                    .foregroundStyle(Palette.positiveText)
                                    .accessibilityLabel("Revisado")
                            }
                        }
                        .font(Typography.footnote)
                        .foregroundStyle(Palette.labelSecondary)
                    }
                }
            }
        }
        .accessibilityElement(children: .combine)
    }
}

/// Texto gris para listas vacías.
struct EmptyHint: View {
    let text: String

    var body: some View {
        Text(text)
            .font(Typography.subheadline)
            .foregroundStyle(Palette.labelSecondary)
    }
}

extension Money {
    /// "1250,5" -> "1250,50" sin símbolo, para rellenar un campo editable.
    var plainText: String {
        let sign = minor < 0 ? "-" : ""
        let value = abs(minor)
        return "\(sign)\(value / 100),\(String(format: "%02d", value % 100))"
    }
}

extension View {
    /// Concepto de un movimiento: se escribe en mayúsculas, como se enseña.
    func conceptInput() -> some View {
        #if os(iOS)
        self.textInputAutocapitalization(.characters)
        #else
        self
        #endif
    }

    /// Teclado numérico con coma en iPhone.
    func decimalInput() -> some View {
        #if os(iOS)
        self.keyboardType(.decimalPad)
        #else
        self
        #endif
    }

    /// Teclado de números enteros en iPhone.
    func numberInput() -> some View {
        #if os(iOS)
        self.keyboardType(.numberPad)
        #else
        self
        #endif
    }
}
