import SwiftUI
import STMCore

// De dónde a dónde viaja el dinero en cada caso (D1 a D13). Como en Android (`ui/Traslados.kt`), con las mismas claves.

/// Las cifras de las que sale o a las que llega dinero. Cada una es un `moneySpot` de su pantalla.
enum MoneyKeys {
    static let panelBalance = "panel.saldo"
    static let panelIncome = "panel.ingresos"
    static let panelSpent = "panel.gastos"
    static let toPay = "pagos.porpagar"
    static let paid = "pagos.pagado"

    /// El saldo en grande, en la pantalla de la cuenta.
    static func account(_ id: UUID) -> String { "cuenta:\(id)" }
    /// El saldo en su fila de la lista de cuentas.
    static func accountRow(_ id: UUID) -> String { "saldo:\(id)" }
    static func movement(_ id: UUID) -> String { "movimiento:\(id)" }
    /// Lo que lleva una meta, en su pantalla.
    static func goal(_ id: UUID) -> String { "meta:\(id)" }
    static func loan(_ id: UUID) -> String { "prestamo:\(id)" }
    /// Tu parte de un bote común.
    static func circlePart(_ id: UUID) -> String { "junta:\(id)" }
    /// Su tarjeta en la lista de juntas.
    static func circleCard(_ id: UUID) -> String { "juntas:\(id)" }
    static func turn(_ circle: UUID, _ number: Int) -> String { "turno:\(circle):\(number)" }
    /// Tu aporte del mes en una junta por turnos.
    static func turnContribution(_ circle: UUID) -> String { "aporte:\(circle)" }
    /// Lo que cobras en tu turno.
    static func payout(_ circle: UUID) -> String { "cobro:\(circle)" }
    static func loans(_ direction: LoanDirection) -> String { "prestado:\(direction.rawValue)" }
    static func cardPays(_ id: UUID) -> String { "tarjeta.paga:\(id)" }
    static func trade(_ id: UUID) -> String { "operacion:\(id)" }
    static func value(_ holding: UUID) -> String { "valor:\(holding)" }
    static func cardAvailable(_ id: UUID) -> String { "tarjeta.disponible:\(id)" }
}

extension MoneyTrip {
    /// D1: de la cuenta que paga a la que recibe.
    static func betweenAccounts(_ amount: Money, from: UUID, to: UUID) -> MoneyTrip {
        MoneyTrip(amount: amount, routes: [MoneyRoute(from: MoneyStop(key: MoneyKeys.accountRow(from)),
                                                      to: MoneyStop(key: MoneyKeys.accountRow(to)))], isNeutral: true)
    }

    /// D2, D3 y D4: del saldo a la fila del gasto, o de la fila del ingreso al saldo. `onPanel`, si también cambia las cifras del
    /// panel: si no, el viaje diría algo que no ha pasado.
    static func movement(_ movement: Movement, onPanel: Bool) -> MoneyTrip {
        let balance = MoneyStop(key: MoneyKeys.account(movement.accountId), side: .beside)
        let total = MoneyStop(key: MoneyKeys.panelBalance, side: .beside)
        let row = MoneyStop(key: MoneyKeys.movement(movement.id), isGap: movement.amount.isNegative)
        let routes = movement.amount.isNegative
            ? [MoneyRoute(from: balance, to: row), MoneyRoute(from: total, to: MoneyStop(key: MoneyKeys.panelSpent, side: .leading))]
            : [MoneyRoute(from: row, to: balance), MoneyRoute(from: MoneyStop(key: MoneyKeys.panelIncome, side: .leading), to: total)]
        return MoneyTrip(amount: movement.amount, routes: onPanel ? routes : Array(routes.prefix(1)))
    }

    /// D5: de lo escrito a la meta. No sale de ninguna cuenta, así que al deshacer tampoco vuelve a ninguna.
    static func toGoal(_ amount: Money, goal: UUID) -> MoneyTrip {
        let goal = MoneyKeys.goal(goal)
        return MoneyTrip(amount: amount, routes: [MoneyRoute(from: MoneyStop(key: written, side: .leading),
                                                             to: MoneyStop(key: goal, side: .beside),
                                                             back: MoneyStop(key: goal, side: .beside, below: true))], isNeutral: true)
    }

    /// D6 y D7: de lo escrito a tu parte o, por turnos, a quien cobra este mes. Nulo si aún no ha empezado o ya han pasado todos.
    static func toCircle(_ amount: Money, _ progress: CircleProgress) -> MoneyTrip? {
        let id = progress.circle.id
        if progress.circle.kind == .pot {
            // A tu parte, en su pantalla; si no, a su tarjeta en la lista.
            let routes = [MoneyKeys.circlePart(id), MoneyKeys.circleCard(id)].map { key in
                MoneyRoute(from: MoneyStop(key: written, side: .leading), to: MoneyStop(key: key, side: .beside),
                           back: MoneyStop(key: key, side: .beside, below: true))
            }
            return MoneyTrip(amount: amount, routes: routes, isNeutral: true)
        }
        guard progress.collector != nil else { return nil }
        return MoneyTrip(amount: amount, routes: [MoneyRoute(from: MoneyStop(key: written, side: .leading),
                                                             to: MoneyStop(key: MoneyKeys.turn(id, progress.currentTurn), side: .center),
                                                             back: MoneyStop(key: MoneyKeys.turnContribution(id)))], isNeutral: true)
    }

    /// D8: lo que se cobra va al turno propio.
    static func payout(_ progress: CircleProgress) -> MoneyTrip {
        let id = progress.circle.id
        return MoneyTrip(amount: progress.payout, routes: [MoneyRoute(from: MoneyStop(key: MoneyKeys.payout(id), side: .beside),
                                                                      to: MoneyStop(key: MoneyKeys.turn(id, progress.myTurn), side: .center))])
    }

    /// D9: de la fila de esa persona al total. Con signo y su color, como el total: lo que te deben suma y lo que debes resta.
    static func loan(_ loan: Loan) -> MoneyTrip {
        MoneyTrip(amount: loan.signedAmount, routes: [MoneyRoute(from: MoneyStop(key: MoneyKeys.loan(loan.id)),
                                                                 to: MoneyStop(key: MoneyKeys.loans(loan.direction), side: .beside))])
    }

    /// D10: de lo que te deben a esa persona.
    static func settle(_ loan: Loan) -> MoneyTrip {
        MoneyTrip(amount: loan.amount, routes: [MoneyRoute(from: MoneyStop(key: MoneyKeys.loans(loan.direction), side: .beside),
                                                           to: MoneyStop(key: MoneyKeys.loan(loan.id)))], isNeutral: true)
    }

    /// D13: la compra sube de su fila a «Valor» y la venta baja de «Valor» a la suya.
    static func trade(_ trade: InvestmentTrade) -> MoneyTrip {
        let value = MoneyStop(key: MoneyKeys.value(trade.holdingId))
        let row = MoneyStop(key: MoneyKeys.trade(trade.id), isGap: trade.side == .sell)
        let amount = Money(minor: abs(trade.cashImpact.minor), currency: trade.cashImpact.currency)
        return MoneyTrip(amount: amount, routes: [trade.side == .buy ? MoneyRoute(from: row, to: value) : MoneyRoute(from: value, to: row)],
                         isNeutral: true)
    }

    /// D11: de la cuenta a lo que queda disponible en la tarjeta.
    static func cardPayment(_ amount: Money, card: UUID) -> MoneyTrip {
        MoneyTrip(amount: amount, routes: [MoneyRoute(from: MoneyStop(key: MoneyKeys.cardPays(card)),
                                                      to: MoneyStop(key: MoneyKeys.cardAvailable(card)))], isNeutral: true)
    }

    /// D12: de «Por pagar» a «Pagado». Las cifras no esperan: las da el servidor al guardar.
    static func bill(_ amount: Money) -> MoneyTrip {
        MoneyTrip(amount: amount, routes: [MoneyRoute(from: MoneyStop(key: MoneyKeys.toPay, side: .leading),
                                                      to: MoneyStop(key: MoneyKeys.paid, side: .leading))],
                  isNeutral: true, holdsFigures: false)
    }
}

extension FinanceModel {
    /// Si un movimiento cambia a la vez «Saldo total» y lo gastado o ingresado este mes en el panel.
    func countsOnPanel(_ movement: Movement, today: CalendarDay = CalendarDay()) -> Bool {
        guard let account = account(movement.accountId), account.kind != .creditCard, account.kind != .investment,
              account.includeInNetWorth, !account.isArchived, !movement.excluded,
              category(movement.categoryId)?.kind != .transfer else { return false }
        return ReportPeriod.thisMonth.range(today: today, monthStartDay: household.monthStartDay).contains(movement.bookedOn)
    }
}

extension MoneyFlight {
    /// Lo último de un formulario que mueve dinero, ya guardado: deja ver el ✓ del botón, apunta el viaje para «Deshacer», suelta
    /// la ficha y cierra. Va dentro de `still`, para que lo de detrás no cambie antes de que llegue el dinero.
    func close(showing isDone: Binding<Bool>, trip: MoneyTrip?, undo: UndoCenter, dismiss: () -> Void) async {
        undo.trip = trip
        isDone.wrappedValue = true
        await sleep(SavePhase.doneTime)
        if let trip { release(trip) }
        dismiss()
    }
}
