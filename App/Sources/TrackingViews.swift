import SwiftUI
import Charts
import STMCore
import STMUI

// MARK: - Patrimonio neto

/// Lo que tiene el hogar menos lo que debe, y cómo ha ido en los últimos 12 meses.
struct NetWorthView: View {
    @Environment(FinanceModel.self) private var finance
    @Environment(TrackingModel.self) private var tracking
    @State private var range: NetWorthRange = .sixMonths

    var body: some View {
        let now = NetWorth.current(accounts: finance.accounts, balances: finance.balances)
        let history = tracking.history(accounts: finance.accounts, range: range)
        let rangeChange = NetWorthRange.change(history)
        let projection = NetWorthProjection(history: tracking.history(accounts: finance.accounts, months: 7))
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s24) {
                VStack(alignment: .leading, spacing: Spacing.s16) {
                    Eyebrow(String(localized: "Patrimonio neto"))
                    AmountText(now.net)
                        .titleFont(.largeTitle)
                        .foregroundStyle(now.net.isNegative ? Palette.negativeText : Palette.label)
                        .contentTransition(.numericText())
                    HStack(spacing: Spacing.s16) {
                        figure(String(localized: "Lo que tienes"), now.assets)
                        figure(String(localized: "Lo que debes"), now.liabilities)
                    }
                    if history.count >= 2 {
                        Text((rangeChange.isNegative ? "−" : "+") + Money(minor: abs(rangeChange.minor)).formatted() + " " + range.caption)
                            .font(Typography.subheadlineEmphasis)
                            .foregroundStyle(rangeChange.isNegative ? Palette.negativeText : Palette.positiveText)
                    }
                }
                .card()

                VStack(alignment: .leading, spacing: Spacing.s16) {
                    WholeWordsText("Evolución")
                        .titleFont(.title2)
                        .foregroundStyle(Palette.label)
                    CapsuleSegmented(String(localized: "Tramo"), selection: $range, options: NetWorthRange.allCases) { $0.title }
                    if finance.accounts.isEmpty {
                        EmptyHint(text: String(localized: "Añade tus cuentas para ver cómo evoluciona tu patrimonio."))
                    } else {
                        Chart(history) { point in
                            AreaMark(x: .value("Mes", point.month.firstDay.date(), unit: .month),
                                     y: .value("Patrimonio", point.net.decimal))
                                .foregroundStyle(Palette.accent.opacity(0.12))
                            LineMark(x: .value("Mes", point.month.firstDay.date(), unit: .month),
                                     y: .value("Patrimonio", point.net.decimal))
                                .foregroundStyle(Palette.accent)
                                .lineStyle(StrokeStyle(lineWidth: 2))
                        }
                        .chartXAxis {
                            AxisMarks(values: .stride(by: .month, count: max(1, history.count / 4))) { _ in
                                AxisValueLabel(format: .dateTime.month(.abbreviated))
                            }
                        }
                        .chartHeight(200)
                        .accessibilityLabel("Gráfico del patrimonio neto, \(range.caption)")
                    }
                }
                .card()

                if let projection, !finance.accounts.isEmpty {
                    projectionCard(projection)
                }

                AccountsCard()

                SectionLinks(sections: AppSection.insideNetWorth, detail: detail) { section in
                    switch section {
                    case .investments: InvestmentsView()
                    case .reports: ReportsView()
                    default: CreditScoreView()
                    }
                }

                Text("Se calcula con el saldo inicial de cada cuenta y sus movimientos. Las cuentas archivadas no cuentan.")
                    .font(Typography.footnote)
                    .foregroundStyle(Palette.labelSecondary)
                ErrorText(message: tracking.error)
            }
            .pageLayout()
        }
        .background(Palette.bgGrouped)
        .navigationTitle("Patrimonio")
        .task(id: finance.recent) { await tracking.loadHistory() }
        .task { await tracking.loadScores() }
        .refreshable {
            await finance.load()
            await tracking.loadHistory()
        }
    }

    private func detail(_ section: AppSection) -> String {
        switch section {
        case .investments: String(localized: "Cartera, compras y aportaciones")
        case .reports: String(localized: "Por categoría, etiqueta o beneficiario")
        default: tracking.latestScore.map { String(localized: "\($0.score) de \($0.maxScore) · \($0.rating.title)") } ?? String(localized: "Apunta el que te da tu banco")
        }
    }

    /// "A final de año: 12.400 €", con la línea discontinua de la predicción.
    private func projectionCard(_ projection: NetWorthProjection) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s16) {
            BesideOrBelow {
                HStack(alignment: .firstTextBaseline) {
                    WholeWordsText("A final de año")
                        .titleFont(.title2)
                        .foregroundStyle(Palette.label)
                }
                AmountText(projection.endOfYear)
                    .textStyle(.cuerpoFuerte)
                    .foregroundStyle(projection.endOfYear.isNegative ? Palette.negativeText : Palette.label)
            }
            Chart(projection.points) { point in
                LineMark(x: .value("Mes", point.month.firstDay.date(), unit: .month),
                         y: .value("Patrimonio", point.net.decimal))
                    .foregroundStyle(Palette.accent)
                    .lineStyle(StrokeStyle(lineWidth: 2, dash: [5, 4]))
                PointMark(x: .value("Mes", point.month.firstDay.date(), unit: .month),
                          y: .value("Patrimonio", point.net.decimal))
                    .foregroundStyle(Palette.accent)
                    .symbolSize(20)
            }
            .chartXAxis {
                AxisMarks(values: .stride(by: .month)) { _ in
                    AxisValueLabel(format: .dateTime.month(.abbreviated))
                }
            }
            .frame(height: 120)
            .accessibilityLabel("Predicción del patrimonio hasta diciembre")
            Text("Si sigue como los últimos meses (\(projection.monthlyChange.signedText()) al mes de media). Es una estimación, no una promesa.")
                .font(Typography.footnote)
                .foregroundStyle(Palette.labelSecondary)
        }
        .card()
    }

    private func figure(_ title: String, _ amount: Money) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            Text(title)
                .font(Typography.footnote)
                .foregroundStyle(Palette.labelSecondary)
            AmountText(amount)
                .textStyle(.cuerpoFuerte)
                .foregroundStyle(Palette.label)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }
}
