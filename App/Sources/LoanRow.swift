import SwiftUI
import STMCore
import STMUI

/// Lo que se puede hacer con un préstamo desde su fila.
struct LoanActions {
    let today: CalendarDay
    let isWorking: Bool
    /// Lo marca como devuelto o, si ya lo estaba, vuelve a dejarlo pendiente.
    let toggle: (Loan) -> Void
    let changeDate: (Loan) -> Void
    let edit: (Loan) -> Void
    let delete: (Loan) -> Void
}

/// Un préstamo: quién, cuánto, cuándo y cómo está. En iPhone, tocarlo abre sus opciones; en Mac están en «···» y en el menú
/// contextual. Lo vencido pide hacer algo: sus dos salidas van a la vista.
struct LoanRow: View {
    let loan: Loan
    let actions: LoanActions
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s12) {
            #if os(macOS)
            HStack(spacing: Spacing.s8) {
                info
                Menu { options } label: { Label("Más opciones de \(loan.trimmedPerson)", systemImage: "ellipsis") }
                    .menuStyle(.button)
                    .menuIndicator(.hidden)
                    .buttonStyle(CircleButtonStyle(fill: Palette.relleno))
                    .fixedSize()
            }
            .contentShape(Rectangle())
            .contextMenu { options }
            #else
            Menu { options } label: { info }
                .menuStyle(.button)
                .buttonStyle(.plain)
                .accessibilityHint("Abre sus opciones")
            #endif
            if loan.status(on: actions.today) == .overdue { overdueButtons }
        }
        .foregroundStyle(Palette.texto)
        .padding(.vertical, Spacing.s12)
        .disabled(actions.isWorking)
    }

    @ViewBuilder private var options: some View {
        if loan.isSettled {
            Button("Aún no está devuelto", systemImage: "clock") { actions.toggle(loan) }
        } else {
            Button(loan.settleTitle, systemImage: "checkmark") { actions.toggle(loan) }
            Button(loan.dateTitle, systemImage: "calendar") { actions.changeDate(loan) }
        }
        Button("Editar", systemImage: "pencil") { actions.edit(loan) }
        Button("Borrar", systemImage: "trash", role: .destructive) { actions.delete(loan) }
    }

    private var overdueButtons: some View {
        #if os(macOS)
        let layout = isLarge ? AnyLayout(VStackLayout(spacing: Spacing.s8)) : AnyLayout(HStackLayout(spacing: Spacing.s8))
        #else
        let layout = AnyLayout(ButtonPairLayout())
        #endif
        return layout {
            Button { actions.toggle(loan) } label: { wide(loan.settleTitle) }
                .buttonStyle(PillButtonStyle(fill: Palette.acento, foreground: Palette.sobreAcento, minHeight: CircleButtonStyle.side))
            Button { actions.changeDate(loan) } label: { wide(loan.dateTitle) }
                .buttonStyle(PillButtonStyle(fill: Palette.relleno, foreground: Palette.texto, minHeight: CircleButtonStyle.side))
        }
        #if os(macOS)
        .padding(.leading, Self.avatarSide + Spacing.s12)
        #else
        .environment(\.fillsPairHeight, true)
        #endif
    }

    /// En iPhone se reparten el ancho; en Mac miden lo que su texto.
    private func wide(_ title: String) -> some View {
        #if os(macOS)
        Text(title).lineLimit(1)
        #else
        WholeWordsText(title).frame(maxWidth: .infinity)
        #endif
    }

    private static let avatarSide: CGFloat = 44
    private var isLarge: Bool { typeSize >= .xxxLarge }

    private var info: some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            HStack(spacing: Spacing.s12) {
                LoanAvatar(loan: loan, side: Self.avatarSide)
                VStack(alignment: .leading, spacing: 2) {
                    Text(loan.trimmedPerson).textStyle(.cuerpoFuerte)
                    Text(loan.lentText(actions.today)).textStyle(.detalle).foregroundStyle(Palette.texto2)
                }
                Spacer(minLength: 0)
                if !isLarge { amount.layoutPriority(1) }
            }
            if isLarge {
                amount.minimumScaleFactor(0.5)
                term
                LoanStatusTag(loan: loan, today: actions.today)
            } else {
                HStack(spacing: Spacing.s8) {
                    term
                    Spacer(minLength: 0)
                    LoanStatusTag(loan: loan, today: actions.today).fixedSize()
                }
                .padding(.leading, Self.avatarSide + Spacing.s12)
            }
        }
        .multilineTextAlignment(.leading)
        // El nombre baja de línea antes que cortarse.
        .fixedSize(horizontal: false, vertical: true)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }

    private var term: some View { Text(loan.termText(actions.today)).textStyle(.detalle).foregroundStyle(Palette.texto2) }

    /// Lo devuelto ya no entra ni sale: va sin signo ni color.
    @ViewBuilder private var amount: some View {
        if loan.isSettled {
            AmountText(loan.amount).textStyle(.cuerpoFuerte).lineLimit(1)
        } else {
            SignedAmount(amount: loan.signedAmount, tone: .normal)
        }
    }
}

/// «Devuelto», «Venció ayer», «En 10 días» o «Pendiente».
struct LoanStatusTag: View {
    let loan: Loan
    let today: CalendarDay

    var body: some View {
        let when = loan.dueOn?.dueText(from: today) ?? ""
        switch loan.status(on: today) {
        case .settled:
            StatusTag(systemImage: "checkmark", text: String(localized: "Devuelto"), foreground: Palette.sobreLima, fill: Palette.lima, hasBorder: true)
        case .overdue: StatusTag(systemImage: "exclamationmark.circle", text: when, foreground: Palette.error, fill: Palette.errorSuave)
        case .due: StatusTag(systemImage: "clock", text: when, foreground: Palette.texto, fill: Palette.acentoSuave)
        case .pending: StatusTag(systemImage: "clock", text: String(localized: "Pendiente"), foreground: Palette.texto, fill: Palette.relleno)
        }
    }
}
