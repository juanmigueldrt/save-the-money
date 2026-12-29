import SwiftUI
import STMCore
import STMUI

/// Una tarjeta del panel. Una clase nueva se añade aquí, en `WidgetKind`, en `PanelCatalog.swift` y en `PanelCardData.swift`.
struct PanelCard: View {
    let kind: WidgetKind
    let context: CardContext
    /// Los paneles aún no han llegado: no se sabe si estas son las tarjetas.
    let isLoadingPanels: Bool
    let retry: () -> Void

    var body: some View {
        if isLoadingPanels {
            CardSkeleton(context: context, title: kind.title, shape: kind.skeleton)
        } else {
            switch kind {
            case .totalBalance: BalanceCard(context: context, retry: retry)
            case .payments: PaymentsPanelCard(context: context, retry: retry)
            case .budget: BudgetPanelCard(context: context, retry: retry)
            case .cards: CreditCardsPanelCard(context: context, retry: retry)
            case .loans: LoansPanelCard(context: context, retry: retry)
            case .compare: ComparePanelCard(context: context, retry: retry)
            case .savings: SavingsPanelCard(context: context, retry: retry)
            case .savingsPot: CirclePanelCard(kind: .pot, context: context, retry: retry)
            case .savingsTurns: CirclePanelCard(kind: .rotating, context: context, retry: retry)
            case .subscriptions: SubscriptionsPanelCard(context: context, retry: retry)
            }
        }
    }
}

// MARK: Saldo total

private struct BalanceCard: View {
    let context: CardContext
    let retry: () -> Void
    @Environment(FinanceModel.self) private var finance
    @Environment(InvestmentModel.self) private var investments
    @State private var addingAccount = false

    var body: some View {
        // La hoja cuelga de aquí y no del aviso: al guardar, el aviso desaparece y se la llevaría a medias.
        VStack(spacing: 0) { card }
            .sheet(isPresented: $addingAccount) { AccountFormView(account: nil) }
    }

    @ViewBuilder private var card: some View {
        switch BalanceCardData.state(finance, investments: investments) {
        case .loading:
            CardSkeleton(context: context, title: WidgetKind.totalBalance.title)
        case .failed:
            CardMessage(context: context, kind: .totalBalance, text: String(localized: "No llega tu saldo"),
                        detail: String(localized: "Revisa la conexión."), action: String(localized: "Reintentar"), isError: true, perform: retry)
        case .empty:
            CardMessage(context: context, kind: .totalBalance, text: String(localized: "Sin cuentas"),
                        detail: String(localized: "Añade una y verás tu saldo."), action: String(localized: "Añadir cuenta")) { addingAccount = true }
        case .ready(let data):
            CardFrame(context: context, title: WidgetKind.totalBalance.title) { content(data) }
        }
    }

    @ViewBuilder
    private func content(_ data: BalanceCardData) -> some View {
        // D4: las cifras cambian cuando llega la ficha.
        WhenArrived(value: data.total, figuresOnly: true) { MainFigure(amount: $0, context: context).rollingNumber($0) }
            .moneySpot(MoneyKeys.panelBalance)
        if context.isShort {
            Spacer(minLength: 0)
            // En 1x1 no caben los rótulos: el signo y la flecha dicen cuál es cuál.
            Group {
                SignedAmount(amount: data.income, tone: context.tone, style: .detalleFuerte, glyph: 8)
                    .accessibilityLabel("Ingresos: \(data.income.formatted())")
                SignedAmount(amount: -data.spent, tone: context.tone, style: .detalleFuerte, glyph: 8)
                    .accessibilityLabel("Gastos: \(data.spent.formatted())")
            }
            .minimumScaleFactor(0.7)
        } else {
            if context.size != .large, !context.isFree { Spacer(minLength: 0) }
            CardFacts(context: context) {
                CardFact(label: String(localized: "Ingresos de \(data.month.shortName)"), context: context) {
                    WhenArrived(value: data.income, figuresOnly: true) { SignedAmount(amount: $0, tone: context.tone).rollingNumber($0) }
                        .moneySpot(MoneyKeys.panelIncome)
                }
                CardFact(label: String(localized: "Gastos hasta hoy"), context: context) {
                    WhenArrived(value: data.spent, figuresOnly: true) { SignedAmount(amount: -$0, tone: context.tone).rollingNumber($0) }
                        .moneySpot(MoneyKeys.panelSpent)
                }
            }
            if context.size == .large { accounts(data) }
        }
    }

    @ViewBuilder
    private func accounts(_ data: BalanceCardData) -> some View {
        CardDivider(tone: context.tone)
        ForEach(data.accounts.prefix(3), id: \.account.id) { item in
            HStack(spacing: Spacing.s12) {
                Image(systemName: item.account.kind.systemImage)
                    .font(.system(size: 15))
                    .frame(width: 32, height: 32)
                    .background(context.tone.inner, in: Circle())
                    .accessibilityHidden(true)
                Text(item.account.name).textStyle(.cuerpo).lineLimit(context.isFree ? nil : 1)
                Spacer(minLength: Spacing.s8)
                AmountText(item.balance, shrinks: true).textStyle(.cuerpoFuerte).minimumScaleFactor(0.6)
            }
            .frame(maxHeight: context.isFree ? nil : 44)
        }
        Spacer(minLength: 0)
        CardFooter(label: String(localized: "Te queda de este mes"), context: context) {
            SignedAmount(amount: data.left, tone: context.tone)
        }
    }
}

extension MonthKey {
    /// «diciembre».
    var shortName: String { firstDay.date().formatted(.dateTime.month(.wide).locale(AppRegion.locale)) }
}

/// La cifra de cierre de un 2x2, sobre `relleno`.
private struct CardFooter<Value: View>: View {
    let label: String
    let context: CardContext
    @ViewBuilder var value: Value

    var body: some View {
        let layout = context.isFree ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2)) : AnyLayout(HStackLayout(spacing: Spacing.s8))
        layout {
            Text(label).textStyle(.detalle).foregroundStyle(context.tone.text2).frame(maxWidth: .infinity, alignment: .leading)
            value.textStyle(.cuerpoFuerte)
        }
        .padding(.horizontal, Spacing.s12)
        .padding(.vertical, Spacing.s8)
        .background(context.tone.inner, in: RoundedRectangle(cornerRadius: Radius.interior, style: .continuous))
    }
}

// MARK: Presupuesto

private struct BudgetPanelCard: View {
    let context: CardContext
    let retry: () -> Void
    @Environment(FinanceModel.self) private var finance
    @Environment(BudgetModel.self) private var budgets
    @State private var creating = false

    var body: some View {
        VStack(spacing: 0) { card }
            .sheet(isPresented: $creating) { BudgetFormView(initial: budgets.draft) }
    }

    @ViewBuilder private var card: some View {
        switch BudgetCardData.state(budgets, finance: finance) {
        case .loading:
            CardSkeleton(context: context, title: WidgetKind.budget.title)
        case .failed:
            CardMessage(context: context, kind: .budget, text: String(localized: "No llega tu presupuesto"),
                        detail: String(localized: "Revisa la conexión."), action: String(localized: "Reintentar"), isError: true, perform: retry)
        case .empty:
            CardMessage(context: context, kind: .budget, text: String(localized: "Sin presupuesto"),
                        detail: String(localized: "Crea uno y verás qué puedes gastar."), action: String(localized: "Crear")) { creating = true }
        case .ready(let data):
            CardFrame(context: context, title: context.isShort ? WidgetKind.budget.title : String(localized: "Puedes gastar hoy")) {
                MainFigure(amount: data.perDay, context: context)
                if context.isShort { short(data) } else { wide(data) }
            }
        }
    }

    @ViewBuilder
    private func short(_ data: BudgetCardData) -> some View {
        Text("para gastar hoy").textStyle(.detalle).foregroundStyle(context.tone.text2)
        Spacer(minLength: 0)
        if data.left.isNegative {
            CardNote(systemImage: "exclamationmark.circle", text: String(localized: "Te has pasado\n\((-data.left).formatted())"))
        } else {
            Text("Quedan \(data.left.formatted())").textStyle(.detalleFuerte).lineLimit(1).minimumScaleFactor(0.7)
            Text("para \(days(data))").textStyle(.detalle).foregroundStyle(context.tone.text2)
        }
    }

    @ViewBuilder
    private func wide(_ data: BudgetCardData) -> some View {
        if context.size != .large, !context.isFree { Spacer(minLength: 0) }
        CardFacts(context: context) {
            CardFact(label: data.left.isNegative ? String(localized: "Te has pasado") : String(localized: "Te quedan"), context: context,
                     isWarning: data.left.isNegative) {
                AmountText(Money(minor: abs(data.left.minor)))
            }
            CardFact(label: data.hasPayday ? String(localized: "Cobras en") : String(localized: "El mes acaba en"), context: context) {
                Text(days(data))
            }
        }
        if context.size == .large {
            CardDivider(tone: context.tone)
            ForEach(data.groups, id: \.group) { group in
                GroupBar(progress: group, context: context).frame(maxHeight: context.isFree ? nil : .infinity)
            }
        }
    }

    private func days(_ data: BudgetCardData) -> String { String(localized: "\(data.daysToPayday) días") }
}

/// Un grupo del reparto. Pasarse solo es malo en lo que se gasta: ahorrar de más, no.
private struct GroupBar: View {
    let progress: GroupProgress
    let context: CardContext

    var body: some View {
        let isOver = progress.isOver && progress.group != .savings
        VStack(alignment: .leading, spacing: Spacing.s4) {
            let line = context.isFree ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2)) : AnyLayout(HStackLayout(spacing: Spacing.s8))
            line {
                HStack(spacing: Spacing.s4) {
                    if isOver { Image(systemName: "exclamationmark.circle").accessibilityHidden(true) }
                    Text(progress.group.title)
                }
                .textStyle(.cuerpo)
                if !context.isFree { Spacer(minLength: 0) }
                Text(isOver ? String(localized: "\((progress.spent - progress.allocated).formatted()) de más")
                            : String(localized: "\(progress.spent.withoutSymbol) de \(progress.allocated.formatted())"))
                    .textStyle(.detalleFuerte)
                    .lineLimit(context.isFree ? nil : 1)
                    .minimumScaleFactor(context.isFree ? 1 : 0.7)
            }
            CardBar(fraction: isOver ? 1 : progress.fraction, fill: isOver ? Palette.error : Palette.lima, tone: context.tone)
        }
    }
}

/// La línea de abajo de un 1x1, con su icono.
struct CardNote: View {
    let systemImage: String
    let text: String

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Spacing.s4) {
            Image(systemName: systemImage).accessibilityHidden(true)
            Text(text).minimumScaleFactor(0.7)
        }
        .textStyle(.detalleFuerte)
    }
}

extension Money {
    /// «517,10», para la primera cifra de «517,10 de 1.500,00 €». Oculto, «••••».
    var withoutSymbol: String {
        let text = formatted()
        return text.lastIndex(where: \.isWhitespace).map { String(text[..<$0]) } ?? text
    }
}

// MARK: Tarjetas

private struct CreditCardsPanelCard: View {
    let context: CardContext
    let retry: () -> Void
    @Environment(FinanceModel.self) private var finance
    @Environment(CreditCardModel.self) private var cards
    @State private var adding = false
    @State private var configuring: Account?

    var body: some View {
        VStack(spacing: 0) { card }
            .sheet(isPresented: $adding) { AccountFormView(account: nil, initialKind: .creditCard) }
            .sheet(item: $configuring) { CardTermsFormView(account: $0) }
    }

    @ViewBuilder private var card: some View {
        switch CardsCardData.state(cards, finance: finance) {
        case .loading:
            CardSkeleton(context: context, title: WidgetKind.cards.title)
        case .failed:
            CardMessage(context: context, kind: .cards, text: String(localized: "No llegan tus cargos"),
                        detail: String(localized: "Revisa la conexión."), action: String(localized: "Reintentar"), isError: true, perform: retry)
        case .empty:
            CardMessage(context: context, kind: .cards, text: String(localized: "Sin tarjetas"),
                        detail: String(localized: "Añade una y verás qué te cobran."), action: String(localized: "Añadir tarjeta")) { adding = true }
        case .ready(let data) where data.configured.isEmpty:
            CardMessage(context: context, kind: .cards, text: String(localized: "Faltan datos de tu tarjeta"),
                        detail: String(localized: "Pon el límite y cómo la pagas."), action: String(localized: "Configurar")) { configuring = data.rows.first?.account }
        case .ready(let data):
            CardFrame(context: context, title: context.isShort ? WidgetKind.cards.title : data.charges.count > 1
                      ? String(localized: "Próximos cargos") : String(localized: "Próximo cargo"),
                      systemImage: context.isShort ? nil : WidgetKind.cards.systemImage) {
                SignedAmount(amount: -data.total, tone: context.tone, style: context.isShort ? .cifra : context.isFree ? .encabezado : .cifraGrande,
                             glyph: context.isShort ? 11 : 13)
                    .minimumScaleFactor(0.4)
                if context.isShort { short(data) } else if context.size == .large { large(data) } else { wide(data) }
            }
        }
    }

    @ViewBuilder
    private func short(_ data: CardsCardData) -> some View {
        Text(data.charges.count > 1 ? "próximos cargos" : "próximo cargo").textStyle(.detalle).foregroundStyle(context.tone.text2)
        Spacer(minLength: 0)
        if let near = data.nearLimit {
            CardNote(systemImage: "exclamationmark.circle",
                     text: near.summary?.available.isNegative == true ? String(localized: "Límite superado") : String(localized: "Límite cerca"))
                .foregroundStyle(Palette.error)
        } else if let due = data.charges.first?.charge?.due {
            CardNote(systemImage: "calendar", text: due.longTitle)
        } else {
            CardNote(systemImage: "checkmark", text: String(localized: "Sin cargos"))
        }
    }

    @ViewBuilder
    private func wide(_ data: CardsCardData) -> some View {
        if !context.isFree { Spacer(minLength: 0) }
        CardFacts(context: context) {
            CardFact(label: firstLabel(data), context: context) {
                Text((data.charges.first ?? data.configured.first)?.account.name ?? "")
            }
            if let near = data.nearLimit, let available = near.summary?.available {
                CardFact(label: near.account.name, context: context, isWarning: true) {
                    Text(available.isNegative ? "Pasada \((-available).formatted())" : "Quedan \(available.formatted())")
                }
            } else {
                CardFact(label: String(localized: "Disponible"), context: context) { AmountText(data.available) }
            }
        }
    }

    private func firstLabel(_ data: CardsCardData) -> String {
        guard let due = data.charges.first?.charge?.due else { return String(localized: "Sin cargos") }
        return data.charges.count > 1 ? String(localized: "Primero, \(due.longTitle)") : due.longTitle
    }

    @ViewBuilder
    private func large(_ data: CardsCardData) -> some View {
        let shown = data.shown
        ForEach(shown.rows) { row in
            CardDivider(tone: context.tone)
            CreditCardRow(row: row, showsAmount: data.charges.count > 1, context: context)
        }
        if shown.more > 0 {
            CardDivider(tone: context.tone)
            Text("y \(shown.more) más").textStyle(.detalle).foregroundStyle(context.tone.text2)
        }
        Spacer(minLength: 0)
        // Con tres tarjetas ya no cabe.
        if shown.rows.count < 3, shown.more == 0 {
            CardFooter(label: String(localized: "Disponible"), context: context) { AmountText(data.available) }
        }
    }
}

/// Una tarjeta de crédito dentro del 2x2: cuándo se cobra y cuánto lleva usado del límite.
private struct CreditCardRow: View {
    let row: CardsCardData.Row
    let showsAmount: Bool
    let context: CardContext

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s4) {
            line {
                Text(row.account.name).textStyle(.cuerpoFuerte).lineLimit(context.isFree ? nil : 1)
            } trailing: {
                if let charge = row.charge {
                    HStack(spacing: Spacing.s8) {
                        Text(showsAmount ? charge.due.shortText : charge.due.longTitle).textStyle(.detalle).foregroundStyle(context.tone.text2)
                        if showsAmount { SignedAmount(amount: -charge.amount, tone: context.tone, style: .detalleFuerte, glyph: 8) }
                    }
                }
            }
            if let summary = row.summary {
                CardBar(fraction: summary.usedFraction, fill: row.isNearLimit ? Palette.error : Palette.acento, tone: context.tone)
                line {
                    if row.isNearLimit {
                        HStack(spacing: Spacing.s4) {
                            Image(systemName: "exclamationmark.circle").accessibilityHidden(true)
                            Text(summary.available.isNegative ? "Te has pasado \((-summary.available).formatted())" : "Te quedan \(summary.available.formatted())")
                        }
                        .textStyle(.detalleFuerte)
                    } else {
                        Text("Usado \(summary.used.withoutSymbol) de \(summary.terms.creditLimit.formatted())").textStyle(.detalle)
                    }
                } trailing: {
                    Text("\(Int((summary.usedFraction * 100).rounded())) %").numberStyle(.detalleFuerte)
                        .foregroundStyle(row.isNearLimit ? Palette.error : context.tone.text)
                }
                .foregroundStyle(row.isNearLimit ? Palette.error : context.tone.text2)
            } else {
                Text("Falta poner el límite y cómo la pagas").textStyle(.detalle).foregroundStyle(context.tone.text2)
            }
        }
    }

    /// Dos textos a los lados o, con letra grande, uno debajo de otro.
    private func line(@ViewBuilder leading: () -> some View, @ViewBuilder trailing: () -> some View) -> some View {
        let layout = context.isFree ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2)) : AnyLayout(HStackLayout(spacing: Spacing.s8))
        return layout {
            leading()
            if !context.isFree { Spacer(minLength: 0) }
            // Lo que se corta es el nombre, no la fecha ni el importe.
            trailing().layoutPriority(context.isFree ? 0 : 1)
        }
    }
}
