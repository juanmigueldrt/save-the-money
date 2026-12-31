import SwiftUI
import STMCore
import STMUI

// Devolver un pago a «por pagar» (ORC-490, docs/decisiones/pagos.md): con qué movimiento se pagó, por qué y qué pasa si no lo está.
// Los textos son los de Android (`TextosPago.kt`, `PorPagar.kt`). Un ingreso habla de cobros.

/// Lo que se dice de un pago ya pagado. Los importes se escriben con `Money.display`: con los importes ocultos, también.
struct PaidText {
    let series: RecurringSeries
    let charge: RecurringCharge
    var today = CalendarDay()

    private var isIncome: Bool { series.kind == .income }
    private var name: String { series.trimmedName }
    private var hasMovement: Bool { charge.transactionId != nil }

    /// El movimiento lo apuntó la app: se borra al decir que no está pagado.
    var deletesMovement: Bool { hasMovement && charge.movementOrigin == .created }

    /// «Pagado» o «Cobrado», la etiqueta.
    var status: String { isIncome ? String(localized: "Cobrado") : String(localized: "Pagado") }

    /// «Pago del viernes 18 de diciembre · 55,00 €», o el previsto si se pagó otra cantidad.
    var detail: String {
        let day = fullDay(charge.dueOn)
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

    /// Lo que pasa al decir que sí. `movement`: el que se borra, si `deletesMovement`. `covered`: otro pago ya cubre su periodo, y
    /// no se puede deshacer.
    func consequence(_ movement: Movement?, covered: Bool) -> String {
        let changes = changes(movement)
        return covered ? "\(changes) \(String(localized: "No se puede deshacer."))" : changes
    }

    private func changes(_ movement: Movement?) -> String {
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

    /// Sin «Deshacer»: ya hay otro pagado en su periodo, el del día `day`.
    func alreadyPaid(_ day: CalendarDay) -> String {
        isIncome ? String(localized: "\(name) ya tiene otro cobro el \(date(day)).") : String(localized: "\(name) ya tiene otro pago el \(date(day)).")
    }

    /// El aviso de borrar el movimiento que lo pagaba, si ya hay otro pagado en su periodo.
    func deleted(alreadyPaid day: CalendarDay) -> String {
        isIncome ? String(localized: "Movimiento borrado. \(name) ya tiene otro cobro el \(date(day)).")
            : String(localized: "Movimiento borrado. \(name) ya tiene otro pago el \(date(day)).")
    }

    /// En la pregunta de borrar: «Comunidad vuelve a «Por pagar».».
    var returns: String {
        isIncome ? String(localized: "\(name) vuelve a estar por cobrar.") : String(localized: "\(name) vuelve a «Por\u{00A0}pagar».")
    }

    // La fila de la lista.

    /// El día y, si hace falta, con qué se pagó: «Viernes 18 · con Floristería El Patio». Sin `movement` cargado, solo el día. Si se
    /// llama como el pago, no se repite.
    func row(day: String, movement: Movement?) -> String {
        if !hasMovement { return String(localized: "\(day) · sin movimiento") }
        guard let movement else { return day }
        let shown = MovementText.display(movement.description)
        if Self.plain(shown) == Self.plain(name) { return day }
        return String(localized: "\(day) · con \(shown)")
    }

    // La tarjeta del día.

    /// «Floristería El Patio, sábado 19».
    func movementText(_ movement: Movement) -> String {
        let when = self.when(movement)
        return "\(MovementText.display(movement.description)), \(when.prefix(1).lowercased())\(when.dropFirst())"
    }

    /// «Hoy», «Sábado 19» o, si es de otro mes que el pago, «Sábado, 3 de octubre».
    func when(_ movement: Movement) -> String {
        let day = movement.bookedOn
        if day != today, MonthKey(day) == MonthKey(charge.dueOn) { return day.weekdayTitle }
        if day == today { return String(localized: "Hoy") }
        if day == today.adding(days: -1) { return String(localized: "Ayer") }
        return "\(day.weekdayName.capitalized), \(date(day))"
    }

    /// «Cambiar el pago» o, en un ingreso, «Cambiar el ingreso».
    var change: String { isIncome ? String(localized: "Cambiar el ingreso") : String(localized: "Cambiar el pago") }

    // El detalle del movimiento.

    /// «Es el pago de Comunidad».
    var isThePayment: String { isIncome ? String(localized: "Es el cobro de \(name)") : String(localized: "Es el pago de \(name)") }

    /// «Del viernes 18 de diciembre».
    var ofDay: String { String(localized: "Del \(fullDay(charge.dueOn))") }

    /// «18 de diciembre», con el año si no es el de hoy.
    private func date(_ day: CalendarDay) -> String { day.year == today.year ? day.longTitle : "\(day.longTitle) de \(day.year)" }

    /// «viernes 18 de diciembre», para dentro de una frase.
    private func fullDay(_ day: CalendarDay) -> String { "\(day.weekdayName) \(date(day))" }

    private static func plain(_ text: String) -> String {
        text.trimmingCharacters(in: .whitespaces).folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil)
    }
}

extension PlanningModel {
    /// El pago que paga el movimiento `movementId`, si paga alguno.
    func payment(paidWith movementId: UUID) -> ScheduledPayment? {
        guard let charge = charges.first(where: { $0.transactionId == movementId && $0.status == .confirmed }) else { return nil }
        return schedule.payments(from: charge.dueOn, through: charge.dueOn).first { $0.charge?.id == charge.id }
    }

    /// Dónde ha quedado un cargo que ha dejado de estar pagado.
    enum Returned: Equatable {
        /// Por pagar, en su día o en el nuevo de su pago. El id es el de su `ScheduledPayment`.
        case open(String)
        /// No hay nada que pagar: ya lo cubre otro, el de ese día.
        case covered(CalendarDay)
    }

    func returned(_ charge: RecurringCharge) -> Returned {
        let own = charges.filter { $0.seriesId == charge.seriesId }
        let id = { (day: CalendarDay) in "\(charge.seriesId.uuidString)|\(day.iso)" }
        guard let item = series.first(where: { $0.id == charge.seriesId }),
              !own.contains(where: { $0.id == charge.id && $0.status != .skipped }) else { return .open(id(charge.dueOn)) }
        let near = own.filter { $0.id != charge.id && item.samePayment($0.dueOn, charge.dueOn) }
            .sorted { abs(charge.dueOn.days(until: $0.dueOn)) < abs(charge.dueOn.days(until: $1.dueOn)) }
        if let open = near.first(where: \.isPending) { return .open(id(open.dueOn)) }
        if let paid = near.first(where: { $0.status == .confirmed }) { return .covered(paid.dueOn) }
        return .open(id(charge.dueOn))
    }

    /// Si al dejar de estar pagado `charge` no queda nada por pagar, porque su periodo ya lo cubre otro: no se puede deshacer.
    func isCovered(_ charge: RecurringCharge) -> Bool {
        guard let item = series.first(where: { $0.id == charge.seriesId }) else { return false }
        return UnpaidDay.of(charge, series: item, others: charges.filter { $0.seriesId == charge.seriesId && $0.id != charge.id }, today: day) == .covered
    }

    /// La frase de la pregunta de borrar `movements` (con la otra pata de sus transferencias, de entre `loaded`): qué pagos vuelven a
    /// «Por pagar». Nil si ninguno. No, los que ya cubre otro pago.
    func returning(_ movements: [Movement], loaded: [Movement]) -> String? {
        let transfers = Set(movements.compactMap(\.transferId))
        let ids = Set(movements.map(\.id) + loaded.filter { $0.transferId.map(transfers.contains) == true }.map(\.id))
        let back = charges.filter { $0.status == .confirmed && $0.transactionId.map(ids.contains) == true && !isCovered($0) }
        let named = back.compactMap { charge in series.first { $0.id == charge.seriesId }.map { (charge, $0) } }
        let income = named.filter { $0.1.kind == .income }, expenses = named.filter { $0.1.kind != .income }
        let parts: [String?] = [
            expenses.count == 1 ? PaidText(series: expenses[0].1, charge: expenses[0].0).returns
                : expenses.count > 1 ? String(localized: "\(expenses.count) pagos vuelven a «Por\u{00A0}pagar».") : nil,
            income.count == 1 ? PaidText(series: income[0].1, charge: income[0].0).returns
                : income.count > 1 ? String(localized: "\(income.count) cobros vuelven a estar por cobrar.") : nil
        ]
        let text = parts.compactMap { $0 }.joined(separator: " ")
        return text.isEmpty ? nil : text
    }

    /// El aviso de haber borrado el movimiento que pagaba `deleted`: vuelve a «por pagar» o ya tiene otro pagado. Nil si no pagaba nada.
    func deletedText(_ deleted: DeletedPaid) -> String? {
        guard let charge = deleted.charges.first, let item = series.first(where: { $0.id == charge.seriesId }) else { return nil }
        let text = PaidText(series: item, charge: charge, today: day)
        if case .covered(let paid) = returned(charge) { return text.deleted(alreadyPaid: paid) }
        return text.deleted
    }

    /// Devuelve `charge` a «por pagar» y deja su «Deshacer». Sin conexión, el aviso dice cómo queda y ofrece «Reintentar». true si
    /// está hecho.
    func giveBack(_ charge: RecurringCharge, movement: Movement?, finance: FinanceModel, undo: UndoCenter) async -> Bool {
        guard let item = series.first(where: { $0.id == charge.seriesId }) else { return false }
        let text = PaidText(series: item, charge: charge, today: day)
        // Como se veía pagado: su fila espera ahí mientras se ve el aviso.
        let paid = schedule.payments(from: charge.dueOn, through: charge.dueOn).first { $0.charge?.id == charge.id }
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
        let now = current(charge)
        if case .covered(let other) = returned(now) {
            // Sin «Deshacer»: serían dos pagados en el mismo periodo, y el servidor no lo acepta. La pregunta ya lo ha dicho.
            undo.notify(text.alreadyPaid(other))
            return true
        }
        undo.offer(text.done) { [self] in
            if let copy {
                // Como Android: si otro dispositivo ya lo ha pagado, o la app lo ha unido a otro movimiento, apuntarlo otra vez lo cobraría
                // dos veces. La copia se borra siempre, también si se apuntó en un intento anterior que se cortó.
                try await setAside(copy.id) {
                    do {
                        try await requireFree(charge, movement: copy.id)
                        guard let again = await finance.addMovement(copy) else { throw AppError.network }
                        try await relink(charge, movement: again.id)
                    } catch AppError.movementChanged {
                        // Entre intentos, la recarga puede haber unido la copia al cargo del día nuevo, si el pago cambió de día: ya
                        // paga el pago, y borrarla lo devolvería a «por pagar».
                        if try await pays(copy.id, samePaymentAs: charge) { return }
                        guard await finance.deleteMovement(copy.id) else { throw AppError.network }
                        // Si la recarga la unió a otro cargo, el servidor lo devuelve a «por pagar» al borrarla.
                        await reloadCharges()
                        throw AppError.movementChanged
                    }
                }
            } else {
                try await relink(charge, movement: charge.transactionId)
            }
            await finance.load()
        }
        if let paid, case .open(let id) = returned(now) { returnedPayment = ReturnedPayment(paid: paid, openId: id, signal: undo.signal) }
        return true
    }
}

/// «Es el pago de Comunidad · Del viernes 18 de diciembre», en el detalle de su movimiento. Abre con qué se pagó.
struct IsThePaymentRow: View {
    let payment: ScheduledPayment
    let today: CalendarDay
    let open: () -> Void

    var body: some View {
        if let charge = payment.charge {
            let text = PaidText(series: payment.series, charge: charge, today: today)
            Button(action: open) {
                HStack(spacing: Spacing.s12) {
                    Image(systemName: "calendar.badge.checkmark").font(.system(size: 18)).frame(width: 40, height: 40)
                        .background(Palette.relleno, in: Circle()).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(text.isThePayment).textStyle(.cuerpoFuerte)
                        Text(text.ofDay).textStyle(.detalle).foregroundStyle(Palette.texto2)
                    }
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Palette.texto2)
                        .accessibilityHidden(true)
                }
                .foregroundStyle(Palette.texto)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(text.isThePayment), \(text.ofDay.prefix(1).lowercased())\(text.ofDay.dropFirst())")
            .accessibilityHint(payment.isExpense ? String(localized: "ver con qué se pagó") : String(localized: "ver con qué se cobró"))
            .accessibilityAddTraits(.isButton)
        }
    }
}

/// En la tarjeta del día: «Pagado con · Floristería El Patio, sábado 19». Mientras no llega su movimiento, una barra gris. Abre con
/// qué se pagó.
struct PaidWithBox: View {
    let text: PaidText
    let movement: Movement?
    let open: () -> Void

    var body: some View {
        let hasMovement = text.charge.transactionId != nil
        let which = hasMovement ? movement.map(text.movementText) : String(localized: "Sin movimiento")
        Button(action: open) {
            HStack(spacing: Spacing.s12) {
                VStack(alignment: .leading, spacing: 2) {
                    if hasMovement { Text(text.paidWith).textStyle(.detalle).foregroundStyle(Palette.texto2) }
                    if let which {
                        Text(which).textStyle(.cuerpoFuerte)
                    } else {
                        RoundedRectangle(cornerRadius: 4).fill(Palette.relleno).frame(width: 140, height: 16)
                    }
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Palette.texto2)
                    .accessibilityHidden(true)
            }
            .foregroundStyle(Palette.texto)
            .padding(.horizontal, Spacing.s12)
            .padding(.vertical, Spacing.s8)
            .frame(minHeight: 56)
            .background(Palette.fondo, in: RoundedRectangle(cornerRadius: Radius.interior, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel([hasMovement ? text.paidWith : nil, which].compactMap { $0 }.joined(separator: " "))
        .accessibilityHint(text.series.kind == .income ? String(localized: "ver con qué se cobró") : String(localized: "ver con qué se pagó"))
        .accessibilityAddTraits(.isButton)
    }
}

/// La pregunta antes de borrar movimientos: lo de antes, qué pagos vuelven a «Por pagar» y que no se puede deshacer.
enum DeleteWarning {
    static func text(before: String?, returning: String?) -> String {
        [before, returning, String(localized: "No se puede deshacer.")].compactMap { $0 }.joined(separator: " ")
    }
}

/// La hoja de un pago ya pagado: con qué se pagó, por qué y el botón para devolverlo a «por pagar» (láminas 54 a 56).
struct PaidPaymentSheet: View {
    let payment: ScheduledPayment
    /// Se ha borrado su movimiento: quien la abrió desde la ficha de ese movimiento la cierra también, como Android.
    var deletedMovement: () -> Void = {}

    @Environment(PlanningModel.self) private var planning
    @Environment(FinanceModel.self) private var finance
    @Environment(UndoCenter.self) private var undo
    @Environment(\.dismiss) private var dismiss
    @State private var movement: Movement?
    @State private var loadFailed = false
    @State private var asking = false
    @State private var working = false
    @State private var showsMovement: Movement?

    private var charge: RecurringCharge? { payment.charge.map(planning.current) }

    var body: some View {
        NavigationStack {
            Form {
                if let charge {
                    let text = PaidText(series: payment.series, charge: charge, today: planning.day)
                    Section {
                        ViewThatFits(in: .horizontal) {
                            HStack(spacing: Spacing.s8) { statusTag(text); Text(text.withWhat).textStyle(.cuerpoFuerte) }
                            VStack(alignment: .leading, spacing: Spacing.s4) { statusTag(text); Text(text.withWhat).textStyle(.cuerpoFuerte) }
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
                        Text(text.consequence(movement, covered: planning.isCovered(charge)))
                    }
                }
            }
            .formStyle(.grouped)
            .sheetBackground()
            .navigationTitle(payment.series.trimmedName)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cerrar") { dismiss() } } }
            .task { await loadMovement() }
            .sheet(item: $showsMovement) { MovementFormView(movement: $0, accountId: nil) }
        }
        .frame(minWidth: 360, minHeight: 320)
    }

    private func statusTag(_ text: PaidText) -> some View {
        PaymentStatusTag(status: .paid, text: text.status).fixedSize()
    }

    @ViewBuilder private func movementRow(_ text: PaidText) -> some View {
        if let movement {
            Button { showsMovement = movement } label: {
                HStack(spacing: Spacing.s8) {
                    MovementRow(movement: movement, showsAccount: true)
                    Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Palette.texto2)
                        .accessibilityHidden(true)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(text.paidWith) \(MovementText.display(movement.description))")
            .accessibilityHint(String(localized: "ver el movimiento"))
            .accessibilityAddTraits(.isButton)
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
        let deletes = PaidText(series: payment.series, charge: charge, today: planning.day).deletesMovement
        let done = await planning.giveBack(charge, movement: movement, finance: finance, undo: undo)
        // Sin conexión también se cierra: el aviso dice cómo queda y ofrece «Reintentar».
        if done || undo.isPending { dismiss() }
        if done, deletes { deletedMovement() }
    }
}

private extension Money {
    /// Sin signo: en los textos el gasto y el ingreso ya lo dicen las palabras.
    var unsigned: Money { Money(minor: abs(minor), currency: currency) }
}
