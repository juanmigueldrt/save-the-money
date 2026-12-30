import SwiftUI
import STMCore
import STMUI

// Devolver un pago a «por pagar» (ORC-490, docs/decisiones/pagos.md): con qué movimiento se pagó, por qué y qué pasa si no lo está.
// Los textos son los de Android (`TextosPago.kt`, `PorPagar.kt`). Un ingreso habla de cobros.

/// Lo que se dice de un pago ya pagado. Los importes se escriben con `Money.display`: con los importes ocultos, también.
struct PaidText {
    let series: RecurringSeries
    let charge: RecurringCharge

    private var isIncome: Bool { series.kind == .income }
    private var name: String { series.trimmedName }
    private var hasMovement: Bool { charge.transactionId != nil }

    /// El movimiento lo apuntó la app: se borra al decir que no está pagado.
    var deletesMovement: Bool { hasMovement && charge.movementOrigin == .created }

    /// «Pagado» o «Cobrado», la etiqueta.
    var status: String { isIncome ? String(localized: "Cobrado") : String(localized: "Pagado") }

    /// «Pago del viernes 18 de diciembre · 55,00 €», o el previsto si se pagó otra cantidad.
    var detail: String {
        let day = "\(charge.dueOn.weekdayName) \(charge.dueOn.longTitle)"
        if charge.planned == charge.amount {
            let amount = charge.amount.unsigned.formatted()
            return isIncome ? String(localized: "Cobro del \(day) · \(amount)") : String(localized: "Pago del \(day) · \(amount)")
        }
        let planned = charge.planned.unsigned.formatted()
        return isIncome ? String(localized: "Cobro del \(day) · previsto \(planned)") : String(localized: "Pago del \(day) · previsto \(planned)")
    }

    /// Lo que sigue a la etiqueta.
    var withWhat: String { hasMovement ? String(localized: "con este movimiento") : String(localized: "sin movimiento") }

    /// Por qué está pagado. Nil si no se sabe: se pagó antes de guardarlo.
    var why: String? {
        if !hasMovement {
            return isIncome ? String(localized: "Su movimiento se borró. Si lo has cobrado, déjalo así.")
                : String(localized: "Su movimiento se borró. Si lo has pagado, déjalo así.")
        }
        switch charge.movementOrigin {
        case .matched: return String(localized: "La app los unió sola porque se parecen en el importe y en la fecha.")
        case .created:
            return isIncome ? String(localized: "La app lo apuntó cuando lo marcaste como cobrado.")
                : String(localized: "La app lo apuntó cuando lo marcaste como pagado.")
        case nil: return nil
        }
    }

    var button: String {
        if deletesMovement || !hasMovement { return isIncome ? String(localized: "No está cobrado") : String(localized: "No está pagado") }
        return String(localized: "No es este movimiento")
    }

    var question: String {
        isIncome ? String(localized: "¿Pasar \(name) a por cobrar?") : String(localized: "¿Pasar \(name) a «Por\u{00A0}pagar»?")
    }

    /// Lo que pasa al decir que sí. `movement`: el que se borra, si `deletesMovement`.
    func consequence(_ movement: Movement?) -> String {
        if deletesMovement {
            let amount = (movement?.amount ?? charge.amount).unsigned.formatted()
            return isIncome ? String(localized: "También se borra su movimiento de \(amount), que la app apuntó al marcarlo como cobrado.")
                : String(localized: "También se borra su movimiento de \(amount), que la app apuntó al marcarlo como pagado.")
        }
        if !hasMovement { return String(localized: "No se borra nada y tu saldo no cambia.") }
        return String(localized: "No se borra nada: el movimiento se queda en tu lista y tu saldo no cambia. La app no volverá a unirlos.")
    }

    var confirm: String {
        if deletesMovement { return String(localized: "Pasar y borrar el movimiento") }
        return isIncome ? String(localized: "Pasar a por cobrar") : String(localized: "Pasar a «Por\u{00A0}pagar»")
    }

    /// El aviso de después.
    var done: String {
        isIncome ? String(localized: "\(name) vuelve a estar por cobrar") : String(localized: "\(name) vuelve a «Por\u{00A0}pagar»")
    }

    /// Sin conexión: cómo queda.
    var offline: String {
        isIncome ? String(localized: "\(name) sigue como cobrado. Revisa la conexión.")
            : String(localized: "\(name) sigue como pagado. Revisa la conexión.")
    }

    /// El aviso de borrar el movimiento que lo pagaba.
    var deleted: String {
        isIncome ? String(localized: "Movimiento borrado. \(name) vuelve a estar por cobrar.")
            : String(localized: "Movimiento borrado. \(name) vuelve a «Por\u{00A0}pagar».")
    }

    var paidWith: String { isIncome ? String(localized: "Cobrado con") : String(localized: "Pagado con") }
}

extension PlanningModel {
    /// Devuelve `charge` a «por pagar» y deja su «Deshacer». Sin conexión, el aviso dice cómo queda y ofrece «Reintentar». true si
    /// está hecho.
    func giveBack(_ charge: RecurringCharge, movement: Movement?, finance: FinanceModel, undo: UndoCenter) async -> Bool {
        guard let item = series.first(where: { $0.id == charge.seriesId }) else { return false }
        let text = PaidText(series: item, charge: charge)
        // La misma copia en cada intento de deshacerlo: si se pierde la respuesta, repetir no lo apunta dos veces.
        let copy = text.deletesMovement ? movement.map(FinanceModel.copy(of:)) : nil
        do {
            try await unpay(current(charge), movement: movement)
        } catch AppError.network {
            undo.offerRetry(text.offline) { [self] in
                guard await giveBack(charge, movement: movement, finance: finance, undo: undo) else { throw AppError.network }
            }
            return false
        } catch {
            undo.cannot((error as? AppError)?.text ?? AppError.unknown("unpay").text ?? "")
            return false
        }
        if text.deletesMovement { await finance.load() }
        undo.offer(text.done) { [self] in
            if let copy {
                guard let again = await finance.addMovement(copy) else { throw AppError.network }
                try await relink(charge, movement: again.id)
            } else {
                try await relink(charge, movement: charge.transactionId)
            }
            await finance.load()
        }
        return true
    }
}

/// La hoja de un pago ya pagado: con qué se pagó, por qué y el botón para devolverlo a «por pagar» (láminas 54 a 56).
struct PaidPaymentSheet: View {
    let payment: ScheduledPayment

    @Environment(PlanningModel.self) private var planning
    @Environment(FinanceModel.self) private var finance
    @Environment(UndoCenter.self) private var undo
    @Environment(\.dismiss) private var dismiss
    @State private var movement: Movement?
    @State private var loadFailed = false
    @State private var asking = false
    @State private var working = false

    private var charge: RecurringCharge? { payment.charge.map(planning.current) }

    var body: some View {
        NavigationStack {
            Form {
                if let charge {
                    let text = PaidText(series: payment.series, charge: charge)
                    Section {
                        HStack(spacing: Spacing.s8) {
                            Label(text.status, systemImage: "checkmark").labelStyle(.titleAndIcon)
                                .font(Typography.footnote.weight(.semibold))
                                .padding(.horizontal, Spacing.s8).padding(.vertical, 2)
                                .background(Palette.acentoSuave, in: Capsule())
                            Text(text.withWhat).font(Typography.footnote)
                        }
                        if charge.transactionId != nil {
                            movementRow(text)
                        }
                    } header: {
                        Text(text.detail)
                    } footer: {
                        if let why = text.why { Label(why, systemImage: "info.circle").font(Typography.footnote) }
                    }
                    Section {
                        Button(text.button) { asking = true }
                            .frame(maxWidth: .infinity)
                            .disabled(working || (charge.transactionId != nil && movement == nil))
                    }
                    .alert(text.question, isPresented: $asking) {
                        Button("Cancelar", role: .cancel) {}
                        Button(text.confirm, role: text.deletesMovement ? .destructive : nil) { Task { await giveBack(charge) } }
                    } message: {
                        Text(text.consequence(movement))
                    }
                }
            }
            .formStyle(.grouped)
            .sheetBackground()
            .navigationTitle(payment.series.trimmedName)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cerrar") { dismiss() } } }
            .task { await loadMovement() }
        }
        .frame(minWidth: 360, minHeight: 320)
    }

    @ViewBuilder private func movementRow(_ text: PaidText) -> some View {
        if let movement {
            MovementRow(movement: movement, showsAccount: true)
                .accessibilityLabel("\(text.paidWith) \(MovementText.display(movement.description))")
        } else if loadFailed {
            HStack {
                Text("No llega el movimiento").foregroundStyle(Palette.texto2)
                Spacer()
                Button("Reintentar") { Task { await loadMovement() } }
            }
        } else {
            ProgressView().frame(maxWidth: .infinity)
        }
    }

    /// El movimiento, de los cargados o, si es de hace tiempo, pedido por su id.
    private func loadMovement() async {
        guard let id = charge?.transactionId else { return }
        loadFailed = false
        if let loaded = finance.recent.first(where: { $0.id == id }) { movement = loaded; return }
        do {
            movement = try await finance.movement(id)
            loadFailed = movement == nil
        } catch {
            loadFailed = true
        }
    }

    private func giveBack(_ charge: RecurringCharge) async {
        working = true
        defer { working = false }
        let done = await planning.giveBack(charge, movement: movement, finance: finance, undo: undo)
        // Sin conexión también se cierra: el aviso dice cómo queda y ofrece «Reintentar».
        if done || undo.isPending { dismiss() }
    }
}

private extension Money {
    /// Sin signo: en los textos el gasto y el ingreso ya lo dicen las palabras.
    var unsigned: Money { Money(minor: abs(minor), currency: currency) }
}
