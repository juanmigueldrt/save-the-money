import SwiftUI
import STMCore
import STMUI

/// Hogares de los que te han quitado (ORC-56): hasta cuándo se guardan tus datos y cómo llevártelos.
/// No pinta nada si no hay ninguno.
struct RemovedHouseholdRows: View {
    @Environment(SessionModel.self) private var session

    var body: some View {
        ForEach(session.removedHouseholds) { removed in
            RemovedHouseholdRow(removed: removed)
        }
    }
}

private struct RemovedHouseholdRow: View {
    let removed: RemovedHousehold

    @Environment(SessionModel.self) private var session
    @State private var csvFiles: [URL] = []
    @State private var isExporting = false
    @State private var error: String?

    private var untilText: String {
        removed.exportUntil.formatted(.dateTime.day().month(.wide).year().locale(AppRegion.locale))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.s8) {
            Text("Ya no estás en \(removed.name)")
                .font(Typography.headline)
                .foregroundStyle(Palette.label)
            Text("Lo que apuntaste allí se guarda hasta el \(untilText) y después se borra. Hasta entonces puedes exportar tus movimientos, tus préstamos y tus juntas.")
                .font(Typography.footnote)
                .foregroundStyle(Palette.labelSecondary)
            ForEach(csvFiles, id: \.self) { file in
                ShareLink(item: file) {
                    Label("Compartir \(file.lastPathComponent)", systemImage: "square.and.arrow.up")
                }
            }
            if csvFiles.isEmpty {
                Button {
                    Task { await export() }
                } label: {
                    HStack {
                        Label("Exportar mis datos (CSV)", systemImage: "tablecells")
                        if isExporting { ProgressView() }
                    }
                }
                .disabled(isExporting)
            }
            ErrorText(message: error)
        }
    }

    private func export() async {
        isExporting = true
        defer { isExporting = false }
        error = nil
        do {
            let export = try await session.services.households.removedHouseholdExport(removed.householdId)
            // Ha llegado con la sesión ya acabada: no deja un fichero de esa cuenta.
            guard session.removedHouseholds.contains(where: { $0.householdId == removed.householdId }) else { return }
            let data = MovementsCSV.data(export.movements, accounts: export.accounts, categories: export.categories)
            var files = [try ExportFiles.write(data, named: MovementsCSV.fileName())]
            if let loans = export.loans, !loans.isEmpty {
                files.append(try ExportFiles.write(LoansCSV.data(loans), named: LoansCSV.fileName(), keeping: true))
            }
            if let circles = export.circles, !circles.isEmpty {
                let data = SavingsCirclesCSV.data(circles, contributions: export.circleContributions ?? [])
                files.append(try ExportFiles.write(data, named: SavingsCirclesCSV.fileName(), keeping: true))
            }
            csvFiles = files
        } catch let appError as AppError {
            error = appError.text ?? String(localized: "No se han podido exportar los datos.")
        } catch {
            self.error = String(localized: "No se ha podido crear el fichero.")
        }
    }
}
