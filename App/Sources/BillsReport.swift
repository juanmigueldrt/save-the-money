import SwiftUI
import STMCore
import STMUI

/// Los gastos del mes, los mismos que en Pagos, con vista previa y PDF para compartir o imprimir.
struct BillsReportView: View {
    @Environment(SessionModel.self) private var session
    @Environment(FinanceModel.self) private var finance
    @Environment(PlanningModel.self) private var planning
    @State private var monthOffset = 0
    @State private var pdf: URL?
    @State private var error: String?

    private var bills: MonthlyBills {
        MonthlyBills(schedule: planning.schedule, month: MonthKey(planning.day).adding(months: monthOffset), accounts: finance.accounts)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s24) {
                CapsuleSegmented(String(localized: "Mes"), selection: $monthOffset, options: [0, 1]) { $0 == 0 ? String(localized: "Este mes") : String(localized: "El mes que viene") }

                // Sin los cargos, lo ya pagado parecería vencido.
                if planning.isLoaded {
                    BillsSummary(bills: bills, showsOpen: monthOffset == 0).card()
                } else if let failure = planning.loadError {
                    ErrorText(message: failure)
                    Button("Reintentar") { Task { await planning.load() } }.buttonStyle(PillButtonStyle.secondary).disabled(planning.isLoading)
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }

                if let pdf {
                    ShareLink(item: pdf) {
                        Label("Compartir o imprimir el PDF", systemImage: "square.and.arrow.up")
                    }
                    .buttonStyle(PrimaryButtonStyle())
                } else {
                    Button("Crear PDF") { makePDF() }
                        .buttonStyle(PrimaryButtonStyle())
                        .disabled(!planning.isLoaded || bills.lines.isEmpty)
                }
                ErrorText(message: error)
                Text("Salen los cargos de suscripciones y gastos esenciales que tienes en Pagos fijos. El PDF se crea en este dispositivo.")
                    .font(Typography.footnote)
                    .foregroundStyle(Palette.labelSecondary)
            }
            .pageLayout()
        }
        .background(Palette.bgGrouped)
        .navigationTitle("Pagos del mes")
        .onChange(of: bills) { _, _ in pdf = nil }
    }

    private func makePDF() {
        error = nil
        do {
            // El nombre del hogar abierto, al día aunque se haya cambiado después de crear los modelos.
            let name = if case .ready(_, let household) = session.state { household.name } else { finance.household.name }
            pdf = try BillsPDF.render(bills, householdName: name, today: planning.day)
        } catch {
            self.error = String(localized: "No se ha podido crear el PDF.")
        }
    }
}

/// Resumen en pantalla de lo que hay que pagar.
struct BillsSummary: View {
    let bills: MonthlyBills
    /// Lo que queda por pagar: solo en el mes en curso.
    let showsOpen: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s16) {
            Eyebrow(String(localized: "Pagos de \(bills.month.title.lowercased())"))
            Text(bills.total.formatted())
                .titleFont(.largeTitle)
                .foregroundStyle(Palette.label)
            if showsOpen {
                Text("Quedan \(bills.open.formatted()) por pagar")
                    .font(Typography.subheadline)
                    .foregroundStyle(Palette.labelSecondary)
            }
            if bills.lines.isEmpty {
                EmptyHint(text: String(localized: "No hay pagos fijos este mes. Añádelos en Pagos fijos."))
            }
            ForEach(bills.lines) { line in
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading, spacing: Spacing.s8) {
                        Text(line.name)
                            .font(Typography.headline)
                            .foregroundStyle(Palette.label)
                        Text([line.due.longTitle, line.accountName].compactMap { $0 }.joined(separator: " · "))
                            .font(Typography.footnote)
                            .foregroundStyle(Palette.labelSecondary)
                    }
                    Spacer()
                    VStack(alignment: .trailing, spacing: Spacing.s8) {
                        Text(line.amount.formatted())
                            .font(Typography.subheadlineEmphasis)
                            .foregroundStyle(Palette.label)
                        PaymentStatusTag(status: line.status)
                    }
                }
                .accessibilityElement(children: .combine)
            }
        }
    }
}

/// La hoja A4 del PDF. Siempre en claro, para imprimir.
struct BillsPDFPage: View {
    let bills: MonthlyBills
    let householdName: String
    let today: CalendarDay

    static let width: CGFloat = 595 // A4 en puntos
    static let minHeight: CGFloat = 842

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s24) {
            VStack(alignment: .leading, spacing: Spacing.s8) {
                Eyebrow(householdName)
                Text("Pagos de \(bills.month.title.lowercased())")
                    .titleFont(.title1)
                    .foregroundStyle(Palette.label)
                Text("Total: \(bills.total.formatted())")
                    .font(Typography.headline)
                    .foregroundStyle(Palette.label)
            }

            VStack(spacing: 0) {
                row(day: String(localized: "Día"), name: String(localized: "Concepto"), account: String(localized: "Cuenta"), amount: String(localized: "Importe"), paid: String(localized: "Pagado"), header: true)
                ForEach(bills.lines) { line in
                    Divider().overlay(Palette.separator)
                    row(day: line.due.longTitle, name: line.name, account: line.accountName ?? "",
                        amount: line.amount.formatted(), paid: line.status == .paid ? "checkmark.square" : "square", header: false)
                }
            }

            HStack {
                ForEach([RecurringKind.subscription, .essential], id: \.self) { kind in
                    VStack(alignment: .leading, spacing: Spacing.s8) {
                        Text(kind.pluralTitle)
                            .font(Typography.footnote)
                            .foregroundStyle(Palette.labelSecondary)
                        Text(bills.total(of: kind).formatted())
                            .font(Typography.subheadlineEmphasis)
                            .foregroundStyle(Palette.label)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }

            Spacer(minLength: 0)
            Text("Creado con Save the Money el \(today.longTitle) de \(String(today.year)).")
                .font(Typography.footnote)
                .foregroundStyle(Palette.labelSecondary)
        }
        .padding(Spacing.s40)
        .frame(width: Self.width, alignment: .topLeading)
        .frame(minHeight: Self.minHeight, alignment: .topLeading)
        .background(Color.white)
        .environment(\.colorScheme, .light)
    }

    /// `paid`: el título de la columna o, en las filas, el símbolo de su casilla.
    private func row(day: String, name: String, account: String, amount: String, paid: String, header: Bool) -> some View {
        HStack(spacing: Spacing.s8) {
            Text(day).frame(width: 96, alignment: .leading)
            Text(name).frame(maxWidth: .infinity, alignment: .leading)
            Text(account).frame(width: 110, alignment: .leading)
            Text(amount).frame(width: 84, alignment: .trailing)
            (header ? Text(paid) : Text(Image(systemName: paid))).frame(width: 48, alignment: .center)
        }
        .font(header ? Typography.footnote.weight(.medium) : Typography.subheadline)
        .foregroundStyle(header ? Palette.labelSecondary : Palette.label)
        .lineLimit(2)
        .padding(.vertical, Spacing.s8)
    }
}

enum BillsPDF {
    enum Failure: Error { case render }

    @MainActor
    static func render(_ bills: MonthlyBills, householdName: String, today: CalendarDay) throws -> URL {
        // El PDF lleva siempre los importes reales, aunque la app esté en modo incógnito o sin céntimos.
        let shown = Money.display
        Money.display = .standard
        defer { Money.display = shown }
        let renderer = ImageRenderer(content: BillsPDFPage(bills: bills, householdName: householdName, today: today))
        renderer.proposedSize = ProposedViewSize(width: BillsPDFPage.width, height: nil)
        // Se dibuja en memoria y se escribe con ExportFiles, que pone la protección completa del fichero.
        let pdf = NSMutableData()
        var written = false
        renderer.render { size, draw in
            var box = CGRect(x: 0, y: 0, width: BillsPDFPage.width, height: max(BillsPDFPage.minHeight, size.height))
            guard let consumer = CGDataConsumer(data: pdf as CFMutableData),
                  let context = CGContext(consumer: consumer, mediaBox: &box, nil) else { return }
            context.beginPDFPage(nil)
            context.translateBy(x: 0, y: box.height - size.height)
            draw(context)
            context.endPDFPage()
            context.closePDF()
            written = true
        }
        guard written else { throw Failure.render }
        return try ExportFiles.write(pdf as Data, named: bills.fileName)
    }
}
