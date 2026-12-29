import SwiftUI
import STMCore
import STMUI

/// Pagos: el calendario por mes o por semana, lo que queda por pagar y el desglose de un día (docs/decisiones/pagos.md).
struct PaymentsView: View {
    private enum Span: CaseIterable {
        case month, week, upcoming

        var title: String {
            switch self {
            case .month: String(localized: "Mes")
            case .week: String(localized: "Semana")
            case .upcoming: String(localized: "Próximos")
            }
        }
    }

    private enum Sheet: Identifiable, Hashable {
        case add, account
        case edit(RecurringSeries)
        case movement(Movement)

        var id: Self { self }
    }

    private enum Notice {
        case marked(PaidMark)
        /// Con el pago que no se ha podido deshacer, si era eso.
        case failed(String, PaidMark? = nil)
    }

    @Environment(PlanningModel.self) private var planning
    @Environment(MoneyFlight.self) private var flight
    @Environment(FinanceModel.self) private var finance
    @Environment(CreditCardModel.self) private var cards
    @Environment(InvestmentModel.self) private var investments
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.undoManager) private var undoManager
    @State private var span = Span.month
    /// Un día del mes o la semana que se ve; nil, hoy.
    @State private var anchor: CalendarDay?
    /// El día que se ha tocado.
    @State private var touched: CalendarDay?
    @State private var sheet: Sheet?
    /// El pago que espera a que se elija su cuenta.
    @State private var choosingAccount: ScheduledPayment?
    /// Lo que se ha marcado desde que se abrió la pantalla, para poder deshacerlo.
    @State private var marked: [PaidMark] = []
    @State private var notice: Notice?
    /// El pago que se está guardando.
    @State private var working: String?
    @State private var isReloading = false
    @State private var width: CGFloat = 0

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                #if os(iOS)
                spanPicker()
                #endif
                StaleDataNotice(error: finance.loadError ?? planning.loadError, isWorking: isReloading, reload: retry)
                content
            }
            .pageLayout()
        }
        .background(Palette.fondo)
        .navigationTitle(AppSection.payments.title)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .toolbar { toolbar }
        .refreshable { await reload() }
        .overlay(alignment: .bottom) { snackbar }
        .sensoryFeedback(.success, trigger: marked.count) { $1 > $0 }
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .add: RecurringFormView(series: nil, initialKind: .essential)
            case .edit(let series): RecurringFormView(series: series)
            case .account: AccountFormView(account: nil)
            case .movement(let movement): MovementFormView(movement: movement, accountId: nil)
            }
        }
        // Una alerta y no un diálogo de confirmación: ese sale pegado a la vista de la que cuelga, lejos del pago tocado.
        .alert("Elige una cuenta", isPresented: Binding { choosingAccount != nil } set: { if !$0 { choosingAccount = nil } },
               presenting: choosingAccount) { payment in
            ForEach(finance.activeAccounts) { account in
                Button(account.name) { pay(payment, from: account.id) }
            }
            Button("Cancelar", role: .cancel) {}
        } message: { payment in
            Text(payment.series.trimmedName)
        }
        .onChange(of: span) { touched = nil }
        #if os(macOS)
        // Lo registrado apunta a estos pagos: sin ellos, ⌘Z no tendría qué deshacer.
        .onChange(of: marked.isEmpty) { if marked.isEmpty { undoManager?.removeAllActions() } }
        .onDisappear { undoManager?.removeAllActions() }
        #endif
    }

    // MARK: Cabecera

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        #if os(macOS)
        ToolbarItem(placement: .primaryAction) {
            // Liquid Glass desde macOS 26: los controles seguidos comparten una pieza.
            HStack(spacing: Spacing.s8) {
                spanPicker(onBar: true).frame(width: 270)
                Button { sheet = .add } label: { Label("Añadir pago", systemImage: "plus").labelStyle(.titleAndIcon) }
                    .buttonStyle(PillButtonStyle(fill: Palette.acento, foreground: Palette.sobreAcento, minHeight: STMUI.ControlSize.small,
                                                 glass: Palette.liquidoAcento))
            }
            .cristalGroup(spacing: Spacing.s8)
        }
        .withoutGlass()
        #else
        ToolbarItem(placement: .primaryAction) { Button("Añadir pago", systemImage: "plus") { sheet = .add } }
        #endif
    }

    /// En la barra de Mac (`onBar`), con cristal, la cápsula de fuera es de cristal y sólo la elegida va maciza.
    @ViewBuilder private func spanPicker(onBar: Bool = false) -> some View {
        let glass = onBar && Cristal.isOn
        let picker = CapsuleSegmented(String(localized: "Periodo"), selection: $span, options: Span.allCases,
                                      minHeight: CircleButtonStyle.side, fillsTrack: !glass) { $0.title }
        if glass { picker.cristalSelector() } else { picker }
    }

    // MARK: Contenido

    @ViewBuilder private var content: some View {
        switch PaymentsCardData.state(planning) {
        case .loading:
            CardSkeleton(context: CardContext(size: .large, tone: .contrast, isFree: false), title: AppSection.payments.title, shape: .days)
                .frame(maxWidth: 560, minHeight: 340)
        case .failed:
            message(String(localized: "No llegan tus pagos"), detail: String(localized: "Revisa la conexión."),
                    action: String(localized: "Reintentar"), isError: true, perform: retry)
        case .empty, .ready:
            loaded
        }
    }

    @ViewBuilder private var loaded: some View {
        if span == .upcoming { upcoming } else { calendarView }
    }

    /// «Próximos»: los 14 días que vienen, en órbita y en lista.
    private var upcoming: some View {
        let today = planning.day
        let orbit = PaymentOrbit(schedule: planning.schedule, calendar: PaymentCalendar(cards: cards, investments: investments), today: today)
        let actions = PaymentActions(today: today, working: working, marked: Set(marked.map(\.id)), toggle: { toggle($0, day: nil) },
                                     open: open, edit: { sheet = .edit($0) }, remind: remind)
        return VStack(alignment: .leading, spacing: Spacing.s12) {
            UpcomingPayments(orbit: orbit, actions: actions) { day in
                span = .month
                anchor = day
                // Después de que `onChange(of: span)` lo borre.
                DispatchQueue.main.async { touched = day }
            }
            fixedPayments
        }
        .frame(maxWidth: 560, alignment: .leading)
    }

    @ViewBuilder private var calendarView: some View {
        let today = planning.day
        let shown = anchor ?? today
        let days = span == .month ? MonthKey(shown).period() : shown.startOfWeek...shown.startOfWeek.adding(days: 6)
        let payments = span == .month ? planning.schedule.month(MonthKey(shown)) : planning.schedule.week(days.lowerBound)
        let others = PaymentCalendar(cards: cards, investments: investments).payments(from: days.lowerBound, through: days.upperBound)
        // Por semana siempre hay un día abierto; por mes, solo si se toca.
        let day = touched ?? (span == .month ? nil : openingDay(payments, week: days, today: today))
        let actions = PaymentActions(today: today, working: working, marked: Set(marked.map(\.id)), toggle: { toggle($0, day: day) },
                                     open: open, edit: { sheet = .edit($0) }, remind: remind)
        // Dos columnas en Mac si caben. No con `AdaptiveColumns`: guarda una copia de cada disposición, y la fila elegida con el
        // teclado se quedaría en la que no se ve.
        let layout = width >= 760 ? AnyLayout(HStackLayout(alignment: .top, spacing: Spacing.s12)) : AnyLayout(VStackLayout(spacing: Spacing.s12))
        layout {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                calendar(days, payments: payments, others: others, today: today, day: day)
                if day == nil, !payments.all.isEmpty || !others.isEmpty { PaymentTotals(payments: payments, others: others) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .leading, spacing: Spacing.s12) {
                if let day {
                    PaymentDayDetail(day: day, payments: payments, others: others.filter { $0.day == day }, actions: actions)
                    if span == .week, (payments.all.map(\.due) + others.map(\.day)).allSatisfy({ $0 == day }) {
                        PaymentNote(text: String(localized: "Los demás días no hay pagos."))
                    }
                } else if planning.activeSeries.isEmpty, payments.all.isEmpty, others.isEmpty {
                    message(String(localized: "Sin pagos este mes"), detail: String(localized: "Apunta el primero."),
                            action: String(localized: "Añadir pago")) { sheet = .add }
                } else {
                    PaymentLists(payments: payments, others: others, recent: recent, actions: actions) { touched = $0 }
                }
                fixedPayments
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
    }

    /// El que se acaba de marcar: no salta de lista mientras lo dice el aviso, para ver cómo queda hecho donde se ha tocado.
    private var recent: ScheduledPayment? {
        if case .marked(let mark) = notice { mark.payment } else { nil }
    }

    private func calendar(_ days: ClosedRange<CalendarDay>, payments: Payments, others: [CalendarPayment], today: CalendarDay,
                          day: CalendarDay?) -> some View {
        let month = MonthKey(days.lowerBound), isMonth = span == .month
        let otherDays = Set(others.map(\.day))
        return VStack(spacing: Spacing.s4) {
            HStack(spacing: Spacing.s8) {
                WholeWordsText(isMonth ? "\(month.shortName.capitalized) \(month.year)" : days.lowerBound.weekTitle)
                    .textStyle(.encabezado)
                    .accessibilityAddTraits([.isHeader, .updatesFrequently])
                Spacer(minLength: 0)
                Button(isMonth ? "Mes anterior" : "Semana anterior", systemImage: "chevron.left") { move(-1, from: days.lowerBound) }
                Button(isMonth ? "Mes siguiente" : "Semana siguiente", systemImage: "chevron.right") { move(1, from: days.lowerBound) }
            }
            .buttonStyle(CircleButtonStyle(fill: Palette.contrasteRelleno, foreground: Palette.sobreContraste))
            .padding(.leading, Spacing.s12)
            PaymentDays(weeks: isMonth ? month.weeks : [(0..<7).map { days.lowerBound.adding(days: $0) }], rowHeight: 48, today: today, tone: .contrast,
                        selected: day, select: { touched = isMonth && touched == $0 ? nil : $0 }, mark: { day in
                let mark = payments.mark(day)
                return mark == .none && otherDays.contains(day) ? .other : mark
            })
            if !isMonth {
                HStack(spacing: Spacing.s8) {
                    Text("Por pagar").textStyle(.detalle).foregroundStyle(Palette.sobreContraste2)
                    Spacer(minLength: 0)
                    SignedAmount(amount: payments.openTotal, tone: .contrast).rollingNumber(payments.openTotal).moneySpot(MoneyKeys.toPay)
                }
                .padding(.horizontal, Spacing.s12)
                .padding(.vertical, Spacing.s8)
            }
        }
        .foregroundStyle(Palette.sobreContraste)
        .padding(Spacing.s8)
        .background(Palette.contraste, in: CardShape.shape)
    }

    private var fixedPayments: some View {
        NavigationLink { RecurringView() } label: {
            HStack(spacing: Spacing.s12) {
                Image(systemName: "repeat").font(.system(size: 20)).frame(width: 32).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Pagos fijos").textStyle(.cuerpoFuerte)
                    Text("Todos, con lo que suman al mes y al año").textStyle(.detalle).foregroundStyle(Palette.texto2)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).accessibilityHidden(true)
            }
            .foregroundStyle(Palette.texto)
            .card()
            .contentShape(CardShape.shape)
        }
        .buttonStyle(.plain)
    }

    private func message(_ text: String, detail: String, action: String, isError: Bool = false, perform: @escaping () -> Void) -> some View {
        CardMessage(context: CardContext(size: .large, tone: .normal, isFree: false), kind: .payments, text: text, detail: detail, action: action,
                    isError: isError, perform: perform)
            .frame(maxWidth: 560)
    }

    @ViewBuilder private var snackbar: some View {
        switch notice {
        case .marked(let mark):
            Snackbar(text: mark.isIncome ? String(localized: "Marcado como cobrado: \(mark.name)") : String(localized: "Marcado como pagado: \(mark.name)"),
                     undo: { undo(mark) }, close: { setNotice(nil) })
                .id(mark.id)
        case .failed(let text, let mark):
            Snackbar(text: text, isError: true, undo: mark.map { mark in { undo(mark) } }, close: { setNotice(nil) })
        case nil: EmptyView()
        }
    }

    // MARK: Moverse

    /// El día que se abre solo en una semana: el primero con algo por pagar; si no, hoy; si no, el primero con pagos.
    private func openingDay(_ payments: Payments, week: ClosedRange<CalendarDay>, today: CalendarDay) -> CalendarDay {
        payments.open.first?.due ?? (week.contains(today) ? today : payments.all.first?.due ?? week.lowerBound)
    }

    private func move(_ step: Int, from start: CalendarDay) {
        anchor = span == .month ? start.adding(months: step) : start.adding(days: 7 * step)
        touched = nil
        // Al volver a lo de ahora, cambiar de mes a semana enseña la de hoy.
        if let anchor, span == .month ? MonthKey(anchor) == MonthKey(planning.day) : anchor == planning.day.startOfWeek { self.anchor = nil }
    }

    /// El pago tal como está ahora: el teclado de Mac puede traer el de antes del último cambio.
    private func current(_ payment: ScheduledPayment) -> ScheduledPayment {
        planning.schedule.payments(from: payment.due, through: payment.due).first { $0.id == payment.id } ?? payment
    }

    /// Abre el movimiento de un pago ya hecho, si está cargado; si no, su día.
    private func open(_ payment: ScheduledPayment) {
        let payment = current(payment)
        if payment.status == .paid, let movement = finance.recent.first(where: { $0.id == payment.charge?.transactionId }) {
            sheet = .movement(movement)
        } else {
            touched = payment.due
        }
    }

    // MARK: Marcar y deshacer

    private func toggle(_ payment: ScheduledPayment, day: CalendarDay?) {
        guard working == nil else { return }
        let payment = current(payment)
        // Por semana, el día abierto no cambia al dejar de estar pendiente.
        if span == .week { touched = day }
        if payment.status == .paid {
            if let mark = marked.first(where: { $0.id == payment.id }) { undo(mark) }
            return
        }
        let accounts = finance.activeAccounts
        if let account = accounts.first(where: { $0.id == payment.series.accountId }) ?? (accounts.count == 1 ? accounts.first : nil) {
            pay(payment, from: account.id)
        } else if accounts.isEmpty {
            sheet = .account
        } else {
            choosingAccount = payment
        }
    }

    private func pay(_ payment: ScheduledPayment, from accountId: UUID) {
        work(on: payment.id) {
            // D12: la ficha sale de «Por pagar» y espera sobre «Pagado» hasta que está guardado; si falla, vuelve.
            guard let paid = await flight.carry(.bill(payment.amount), ok: { $0 != nil }, {
                await planning.markPaid(payment, from: accountId, finance: finance)
            }) else { return fail() }
            let mark = PaidMark(payment, paid)
            // El mismo pago, si se había marcado antes: ese movimiento ya no está.
            marked.filter { $0.id == mark.id }.forEach(forget)
            marked.append(mark)
            setNotice(.marked(mark))
            registerUndo(mark)
        }
    }

    /// ⌘Z. Solo vale una vez: si falla, hay que volver a apuntarlo.
    private func registerUndo(_ mark: PaidMark) {
        #if os(macOS)
        undoManager?.removeAllActions(withTarget: mark)
        undoManager?.registerUndo(withTarget: mark) { mark in MainActor.assumeIsolated { undo(mark) } }
        undoManager?.setActionName(mark.isIncome ? String(localized: "Marcar como cobrado") : String(localized: "Marcar como pagado"))
        #endif
    }

    private func undo(_ mark: PaidMark) {
        guard working == nil else { return }
        work(on: mark.id) {
            // Si vuelve a fallar, el aviso sale otra vez entero.
            setNotice(nil)
            guard await flight.carry(MoneyTrip.bill(mark.payment.amount).reversed(), ok: { $0 }, {
                await planning.undoPaid(mark.paid, finance: finance)
            }) else {
                guard planning.canUndo(mark.paid) else {
                    forget(mark)
                    return fail()
                }
                registerUndo(mark)
                return fail(undoing: mark)
            }
            forget(mark)
        }
    }

    private func forget(_ mark: PaidMark) {
        undoManager?.removeAllActions(withTarget: mark)
        marked.removeAll { $0 === mark }
    }

    private func remind(_ series: RecurringSeries, _ days: Int?) {
        var changed = series
        changed.remindDaysBefore = days
        work(on: series.id.uuidString) { if !(await planning.save(changed)) { fail() } }
    }

    private func work(on id: String, _ operation: @escaping () async -> Void) {
        // Fuera de la tarea: un segundo toque que llegue antes de que empiece ya lo ve.
        working = id
        Task {
            await operation()
            working = nil
        }
    }

    private func fail(undoing mark: PaidMark? = nil) { setNotice(planning.error.map { .failed($0, mark) }) }

    private func setNotice(_ value: Notice?) { withAnimation(reduceMotion ? nil : .default) { notice = value } }

    private func retry() {
        Task {
            isReloading = true
            await reload()
            isReloading = false
        }
    }

    private func reload() async {
        await finance.load()
        await planning.load()
        await planning.syncCharges(movements: finance.recent)
        await investments.load()
    }
}

/// Un pago marcado en esta pantalla. Es una clase porque es a quien apunta el «Deshacer» de Mac.
final class PaidMark {
    let payment: ScheduledPayment
    let paid: PaidCharge

    init(_ payment: ScheduledPayment, _ paid: PaidCharge) {
        var payment = payment
        payment.status = .paid
        self.payment = payment
        self.paid = paid
    }

    var id: String { payment.id }
    var name: String { payment.series.trimmedName }
    var isIncome: Bool { !payment.isExpense }
}

/// Lo que se puede hacer con un pago desde sus filas y su desglose.
struct PaymentActions {
    let today: CalendarDay
    /// El que se está guardando.
    let working: String?
    /// Los que se han marcado aquí: son los que se pueden desmarcar.
    let marked: Set<String>
    let toggle: (ScheduledPayment) -> Void
    let open: (ScheduledPayment) -> Void
    let edit: (RecurringSeries) -> Void
    let remind: (RecurringSeries, Int?) -> Void

    func canToggle(_ payment: ScheduledPayment) -> Bool { payment.isOpen || (payment.status == .paid && marked.contains(payment.id)) }
}

extension PaymentCalendar {
    /// Lo que también se espera y no sale de los pagos fijos: cargos de tarjeta y aportaciones a inversiones.
    @MainActor
    init(cards: CreditCardModel, investments: InvestmentModel) {
        self.init(cardPayments: cards.cardAccounts.flatMap { account in
            (cards.summary(for: account)?.payments ?? []).map { CardDue(name: account.name, accountId: account.id, payment: $0) }
        }, plans: investments.plans.map { plan in
            PlanEntry(name: investments.holding(plan.holdingId)?.name ?? String(localized: "Inversión"), plan: plan)
        })
    }
}
