import SwiftUI
import STMCore
import STMUI

/// Prestado en el panel: cuánto me deben y cuánto debo; en 2x1, además quién, y en 2x2, uno a uno.
struct LoansPanelCard: View {
    let context: CardContext
    let retry: () -> Void
    @Environment(LoanModel.self) private var loans
    @State private var adding = false

    var body: some View {
        // La hoja cuelga de aquí y no del aviso: al guardar, el aviso desaparece y se la llevaría a medias.
        VStack(spacing: 0) { card }
            .sheet(isPresented: $adding) { LoanFormView(loan: nil, direction: .owedToMe) }
    }

    @ViewBuilder private var card: some View {
        switch LoansCardData.state(loans) {
        case .loading:
            CardSkeleton(context: context, title: WidgetKind.loans.title)
        case .failed:
            CardMessage(context: context, kind: .loans, text: loans.failure.text, detail: loans.failure.detail,
                        action: String(localized: "Reintentar"), isError: true, perform: retry)
        case .empty:
            CardMessage(context: context, kind: .loans, text: String(localized: "Nadie debe nada"), detail: String(localized: "Apunta lo que prestes."),
                        action: String(localized: "Apuntar")) { adding = true }
        case .ready(let data):
            CardFrame(context: context, title: WidgetKind.loans.title) {
                if context.size == .large { oneByOne(data) } else { totals(data) }
            }
            // Encima y no dentro: toda la tarjeta es un botón.
            .overlay(alignment: .bottom) { if context.size == .large { addButton } }
        }
    }

    private var addButton: some View {
        Button { adding = true } label: { addLabel }
            .buttonStyle(PillButtonStyle.secondary)
            .disabled(context.isEditing)
            .padding(Spacing.s16)
    }

    private var addLabel: some View { Label("Apuntar préstamo", systemImage: "plus").frame(maxWidth: .infinity) }

    // MARK: 1x1 y 2x1

    @ViewBuilder
    private func totals(_ data: LoansCardData) -> some View {
        if context.isFree {
            side(data.owedToMe, style: .encabezado)
            side(data.iOwe, style: .encabezado)
        } else if context.isShort {
            Spacer(minLength: 0)
            side(data.owedToMe, style: .cuerpoFuerte)
            side(data.iOwe, style: .cuerpoFuerte)
        } else {
            Spacer(minLength: 0)
            HStack(alignment: .top, spacing: Spacing.s16) {
                side(data.owedToMe, style: .cifra)
                Rectangle().fill(context.tone.divider).frame(width: 1, height: 72)
                side(data.iOwe, style: .cifra)
            }
        }
    }

    private func side(_ book: LoanBook, style: TextStyle) -> some View {
        VStack(alignment: .leading, spacing: context.isShort ? 0 : Spacing.s4) {
            Text(book.direction.title).textStyle(.detalle).foregroundStyle(context.tone.text2)
            SignedAmount(amount: book.signedTotal, tone: context.tone, style: style, glyph: context.isShort ? 9 : 11).minimumScaleFactor(0.4)
            if !context.isShort, !book.open.isEmpty {
                Text(book.who).textStyle(.detalle).foregroundStyle(context.tone.text2).lineLimit(context.isFree ? nil : 1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: 2x2

    @ViewBuilder
    private func oneByOne(_ data: LoansCardData) -> some View {
        let (owed, owe) = (data.owedToMe, data.iOwe)
        // Caben tres filas. Cada lado con algo enseña al menos una.
        let top = min(owed.open.count, 3 - min(owe.open.count, 1))
        list(owed, shown: top)
        CardDivider(tone: context.tone)
        list(owe, shown: min(owe.open.count, 3 - top))
        Spacer(minLength: 0)
        // El sitio de `addButton`.
        addLabel.textStyle(.detalleFuerte).padding(.horizontal, Spacing.s16).frame(minHeight: ControlSize.hitTarget).hidden()
            .padding(.top, context.isFree ? Spacing.s12 : 0)
    }

    @ViewBuilder
    private func list(_ book: LoanBook, shown: Int) -> some View {
        let more = book.open.count - shown
        HStack(spacing: Spacing.s8) {
            // El total suma también los que no caben.
            Text(more > 0 ? "\(book.direction.title) · " + String(localized: "y \(more) más") : book.direction.title)
                .textStyle(.detalleFuerte)
                .lineLimit(context.isFree ? nil : 1)
            Spacer(minLength: 0)
            SignedAmount(amount: book.signedTotal, tone: context.tone, style: .detalleFuerte, glyph: 8).layoutPriority(1)
        }
        ForEach(book.open.prefix(shown)) { row($0, today: book.today) }
    }

    private func row(_ loan: Loan, today: CalendarDay) -> some View {
        let isOverdue = loan.status(on: today) == .overdue
        let layout = context.isFree ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2)) : AnyLayout(HStackLayout(spacing: Spacing.s8))
        return HStack(spacing: Spacing.s12) {
            LoanAvatar(loan: loan, side: 36)
            layout {
                VStack(alignment: .leading, spacing: 0) {
                    Text(loan.trimmedPerson).textStyle(.cuerpoFuerte).lineLimit(context.isFree ? nil : 1)
                    HStack(spacing: Spacing.s4) {
                        if isOverdue { Image(systemName: "exclamationmark.circle").accessibilityHidden(true) }
                        Text(when(loan, today: today)).lineLimit(context.isFree ? nil : 1)
                    }
                    .textStyle(.detalle)
                    .foregroundStyle(isOverdue ? Palette.error : context.tone.text2)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                SignedAmount(amount: loan.signedAmount, tone: context.tone).minimumScaleFactor(0.5).layoutPriority(1)
            }
        }
        .frame(minHeight: 40)
    }

    /// «Vuelve el 31 dic», «Devuélvelo el 5 ene» o «Venció ayer».
    private func when(_ loan: Loan, today: CalendarDay) -> String {
        guard let due = loan.dueOn else { return String(localized: "Sin fecha acordada") }
        if due <= today { return due.dueText(from: today) }
        let day = due.nearText(from: today)
        return loan.direction == .owedToMe ? String(localized: "Vuelve el \(day)") : String(localized: "Devuélvelo el \(day)")
    }
}
