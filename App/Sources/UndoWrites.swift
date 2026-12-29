import Foundation
import STMCore

// Escrituras que dejan su «Deshacer» o, si no hay nada que deshacer, olvidan el de antes: nunca hay dos avisos (regla 7 de
// docs/decisiones/deshacer.md). Las llaman las pantallas, y las pruebas recorren lo mismo. Como `ConDeshacer.kt` de Android.

extension PlanningModel {
    /// Marca un pago como hecho desde Pagos y deja su «Deshacer». Nil si no se ha guardado.
    func pay(_ payment: ScheduledPayment, from accountId: UUID, finance: FinanceModel, undo: UndoCenter) async -> PaidCharge? {
        guard let paid = await markPaid(payment, from: accountId, finance: finance) else { return nil }
        offer(paid, name: payment.series.trimmedName, isIncome: payment.series.kind == .income, finance: finance, undo: undo)
        return paid
    }

    /// «Marcado como pagado»: «Deshacer» suelta el cargo y borra su movimiento. Si el cargo ya no es de ese movimiento, ha cambiado.
    func offer(_ paid: PaidCharge, name: String, isIncome: Bool, finance: FinanceModel, undo: UndoCenter) {
        let text = isIncome ? String(localized: "Marcado como cobrado: \(name)") : String(localized: "Marcado como pagado: \(name)")
        undo.offer(text) { [self] in
            guard await undoPaid(paid, finance: finance) else {
                guard canUndo(paid) else { throw UndoChanged() }
                throw error == AppError.network.text ? AppError.network : AppError.unknown("undoPaid")
            }
        }
    }

    /// Aporta a una meta o, en negativo, saca de ella. true si se ha guardado: si después no se encuentra la aportación, no hay
    /// nada que deshacer, pero está guardada.
    func contribute(_ item: GoalContribution, to goal: Goal, undo: UndoCenter) async -> Bool {
        let amount = item.amount
        let reached = goals.first { $0.id == goal.id }?.completedAt
        guard await contribute(amount, to: goal, on: item.madeOn, note: item.note, id: item.id) else { return false }
        guard let contribution = contributions.first(where: { $0.id == item.id }) else {
            undo.forget()
            return true
        }
        let mark = reached == nil ? goals.first { $0.id == goal.id }?.completedAt : nil
        undo.offer(amount.isNegative ? String(localized: "Retirada apuntada") : String(localized: "Aporte apuntado")) { [self] in
            try await undoContribution(contribution, mark: mark)
        }
        return true
    }
}

extension CircleModel {
    /// Aporta a una junta. true si se ha guardado, aunque después no se encuentre el aporte (entonces no hay «Deshacer»).
    func contribute(_ amount: Money, to circle: SavingsCircle, on day: CalendarDay, id: UUID, undo: UndoCenter) async -> Bool {
        guard await contribute(amount, to: circle, on: day, id: id) else { return false }
        guard let contribution = contributions.first(where: { $0.id == id }) else {
            undo.forget()
            return true
        }
        // Un aporte no se cambia, así que no tiene versión: basta con su id.
        undo.offer(String(localized: "Aporte apuntado")) { [self] in try await undoContribution(contribution) }
        return true
    }
}

extension LoanModel {
    /// Guarda un préstamo. Si es nuevo se puede deshacer; si es un cambio, no, y se olvida el aviso de antes. Nil si no se guarda.
    func save(_ loan: Loan, undo: UndoCenter) async -> Loan? {
        guard let saved = await save(loan) else { return nil }
        if loan.updatedAt == nil {
            undo.offer(String(localized: "Préstamo apuntado")) { [self] in try await undoCreate(saved) }
        } else {
            undo.forget()
        }
        return saved
    }

    /// «Ya me lo devolvió» y «Ya lo devolví». «Deshacer» lo deja pendiente sobre la versión que dejó el guardado (regla 2).
    func settle(_ loan: Loan, undo: UndoCenter) async -> Loan? {
        var result: Loan?
        try? await undo.change(String(localized: "Marcado como devuelto: \(loan.trimmedPerson)"), save: {
            guard let saved = await settle(loan) else { throw CancellationError() }
            result = saved
            return saved
        }, read: { [self] in self.loan(loan.id) }, asBefore: { $0.settledOn == nil }, revert: { [self] saved in
            // Si el servidor rechaza la versión, se recarga y `read` lo dice.
            guard await reopen(saved) != nil else { throw AppError.network }
        })
        return result
    }
}

/// Cómo se apunta una compra con `card`: normal, a `months` plazos o repitiéndose cada `recurrence`.
struct CardPurchase {
    let card: Account
    let kind: CardPurchaseKind
    let months: Int
    let recurrence: Recurrence
}

/// Lo que ha pasado al apuntar una compra con tarjeta a plazos o que se repite.
struct CardPurchaseResult {
    let saved: Movement?
    /// Lo que no se ha podido hacer. Con el gasto ya guardado, dice qué falta.
    let error: String?
}

extension FinanceModel {
    /// Gasto nuevo en una tarjeta, a plazos o que se repite (como `addCardPurchase` de Android). Con todo guardado, «Deshacer» quita
    /// el gasto y lo que cuelga de él. Si el gasto se guarda y lo demás no, el aviso es del gasto, que es lo que se ha apuntado.
    func addCardPurchase(_ draft: MovementDraft, as purchase: CardPurchase, cards: CreditCardModel, planning: PlanningModel,
                         undo: UndoCenter) async -> CardPurchaseResult {
        guard let created = await addMovement(draft) else { return CardPurchaseResult(saved: nil, error: error) }
        let text = String(localized: "Gasto apuntado")
        switch purchase.kind {
        case .installments:
            let deferred = await cards.deferPurchase(created, months: purchase.months, in: purchase.card)
            // Si falla, se ha vuelto a leer: si el aplazado está, solo se perdió la respuesta y está hecho (como `addPlan`).
            guard let plan = cards.installment(for: created) else {
                undo.offer(text) { [self] in try await removeSaved([created]) }
                let reason = cards.error ?? String(localized: "inténtalo desde la tarjeta.")
                return CardPurchaseResult(saved: created, error: String(localized: "El gasto se ha guardado, pero no se ha podido aplazar: \(reason)"))
            }
            if !deferred { cards.error = nil }
            // El servidor borra el aplazado con su movimiento.
            undo.offer(text) { [self] in
                try await removeSaved([created], check: { try await cards.requireUnchanged(plan) })
            }
        case .recurring:
            let series = RecurringSeries.fromPurchase(created, recurrence: purchase.recurrence)
            let stored = await planning.save(series)
            // Si falla, se ha vuelto a leer: si el pago fijo está, solo se perdió la respuesta y se sigue como si hubiera salido.
            guard let saved = planning.series.first(where: { $0.id == series.id }) else {
                if stored {
                    undo.forget()
                    return CardPurchaseResult(saved: created, error: nil)
                }
                undo.offer(text) { [self] in try await removeSaved([created]) }
                let reason = planning.error ?? String(localized: "créalo en Pagos fijos.")
                return CardPurchaseResult(saved: created,
                                          error: String(localized: "El gasto se ha guardado, pero no se ha podido crear el pago fijo: \(reason)"))
            }
            if !stored { planning.error = nil }
            // Como `reloadAll` de Android: se crean y emparejan sus cargos antes de apuntar los cerrados. Lo que la propia app
            // empareja al guardar no es un cambio; si se emparejara después, deshacer diría que ha cambiado sin que nadie lo tocara.
            await planning.syncCharges(movements: recent, reread: true)
            let settled = planning.settledCharges(saved.id)
            undo.offer(text) { [self] in
                try await removeSaved([created], check: { try await planning.requireUnchanged(saved, settled: settled) },
                                      before: { try await planning.undo(saved) })
            }
        case .normal:
            undo.offer(text) { [self] in try await removeSaved([created]) }
        }
        return CardPurchaseResult(saved: created, error: nil)
    }
}
