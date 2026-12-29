import SwiftUI
import STMCore
import STMUI

/// Una junta: la parte propia en un bote común o, por turnos, a quién le toca y cuándo se cobra.
struct CircleView: View {
    private enum Sheet: Identifiable {
        case edit, order, contribute, note

        var id: Self { self }
    }

    private enum Notice {
        case removed(CircleContribution)
        /// Con el aporte que no se ha podido devolver, si era eso.
        case failed(String, CircleContribution? = nil)
    }

    let circleId: UUID
    @Environment(CircleModel.self) private var circles
    @Environment(UndoCenter.self) private var undo
    @Environment(MoneyFlight.self) private var flight
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.dismiss) private var dismiss
    @State private var sheet: Sheet?
    @State private var isDeleting = false
    @State private var isWorking = false
    @State private var notice: Notice?
    @State private var receivedCount = 0

    var body: some View {
        Group {
            if let circle = circles.circle(circleId) {
                content(circles.progress(circle))
            } else {
                EmptyHint(text: String(localized: "Esta junta ya no existe.")).padding(Spacing.s16)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Palette.fondo)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .overlay(alignment: .bottom) { snackbar }
        .sensoryFeedback(.success, trigger: receivedCount)
    }

    private func content(_ item: CircleProgress) -> some View {
        let circle = item.circle
        return ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                if circle.kind == .pot {
                    yourPart(item)
                } else {
                    if item.awaitsPayout { yourTurn(item) } else { payout(item) }
                    turns(item)
                    yourContribution(item)
                    accounts(item)
                }
                if !item.contributions.isEmpty { contributions(item) }
                note(circle)
                PaymentNote(text: String(localized: "Save the Money no mueve el dinero: solo lo apunta."))
            }
            .foregroundStyle(Palette.texto)
            .frame(maxWidth: 640)
            .pageLayout()
            .animation(reduceMotion ? nil : .default, value: item)
        }
        .navigationTitle(circle.trimmedName)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Menu("Más opciones", systemImage: "ellipsis") { options(circle) }.disabled(isWorking)
            }
        }
        .refreshable { await circles.load() }
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .edit: CircleFormView(circle: circle)
            case .order: CircleFormView(circle: circle, isOrder: true)
            case .contribute: CircleContributionView(circle: circle)
            case .note: CircleNoteView(circle: circle)
            }
        }
        .alert("¿Borrar «\(circle.trimmedName)»?", isPresented: $isDeleting) {
            Button("Borrar", role: .destructive) { work { if await circles.delete(circle) { dismiss() } else { fail() } } }
            Button("Cancelar", role: .cancel) {}
        } message: {
            Text("Se borran también sus aportes. No se puede deshacer.")
        }
    }

    @ViewBuilder private func options(_ circle: SavingsCircle) -> some View {
        Button("Editar", systemImage: "pencil") { sheet = .edit }
        if circle.payoutReceivedOn != nil {
            Button("Aún no me ha llegado", systemImage: "clock") { save { await circles.setReceived(circle, false) } }
        }
        Button(circle.isArchived ? "Desarchivar" : "Archivar", systemImage: "archivebox") {
            save {
                let text = circle.isArchived ? String(localized: "Junta recuperada") : String(localized: "Junta archivada")
                return await undo.archive(circle, !circle.isArchived, text: text, save: { await circles.save($0) },
                                          read: { circles.circle(circle.id) })
            }
        }
        Button("Borrar", systemImage: "trash", role: .destructive) { isDeleting = true }
    }

    // MARK: Bote común

    /// Lo puesto, lo que queda y el próximo aporte.
    private func yourPart(_ item: CircleProgress) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s12) {
            header("Tu parte")
            WhenArrived(value: item.put, figuresOnly: true) { AmountText($0).textStyle(.cifraGrande).rollingNumber($0) }
                .moneySpot(MoneyKeys.circlePart(item.circle.id))
            CardBar(fraction: item.fraction, fill: Palette.lima, tone: .normal)
            PairRow {
                Text(item.isComplete ? String(localized: "Ya has puesto tu parte") : String(localized: "Te quedan \(item.remaining.formatted())"))
                    .textStyle(.detalleFuerte)
            } trailing: {
                AmountText(.template(String(localized: "de %@"), item.target.written())).textStyle(.detalle).foregroundStyle(Palette.texto2)
            }
            if !item.isComplete {
                if let next = item.nextText { Text(next).textStyle(.detalle).foregroundStyle(Palette.texto2) }
                contributeButton(item)
            }
        }
        .card()
    }

    private func contributeButton(_ item: CircleProgress) -> some View {
        Button(item.contributeTitle) { sheet = .contribute }.buttonStyle(PrimaryButtonStyle())
    }

    // MARK: Por turnos

    /// Cuándo se cobra y cuánto. Una vez cobrado, el día en que llegó.
    private func payout(_ item: CircleProgress) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s4) {
            Text(item.payoutText).textStyle(.cabecera)
            SignedAmount(amount: item.payout, tone: .contrast, style: .cifraGrande, glyph: 13).minimumScaleFactor(0.4)
            Text(item.payoutDetail).textStyle(.detalle).foregroundStyle(Palette.sobreContraste2)
        }
        .foregroundStyle(Palette.sobreContraste)
        .padding(Spacing.s16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Palette.contraste, in: CardShape.shape)
        .accessibilityElement(children: .combine)
    }

    /// Ha llegado el turno propio: se pregunta si ya se tiene el dinero.
    private func yourTurn(_ item: CircleProgress) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s12) {
            Label(item.payoutText, systemImage: "banknote").textStyle(.cabecera).accessibilityAddTraits(.isHeader)
            AmountText(item.payout).textStyle(.cifraEnorme).moneySpot(MoneyKeys.payout(item.circle.id))
            Text("Confirma cuando tengas el dinero.").textStyle(.cuerpo)
            Button {
                received(item)
            } label: { Text("Ya lo he recibido").frame(maxWidth: .infinity) }
                .buttonStyle(PillButtonStyle.contrast)
                .disabled(isWorking)
        }
        .foregroundStyle(Palette.sobreLima)
        .padding(Spacing.s20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Palette.lima, in: CardShape.shape)
    }

    private func turns(_ item: CircleProgress) -> some View {
        let columns = Array(repeating: GridItem(.flexible(), spacing: 0, alignment: .top), count: typeSize >= .xxxLarge ? 3 : 5)
        return VStack(alignment: .leading, spacing: Spacing.s12) {
            header("Turnos")
            LazyVGrid(columns: columns, spacing: Spacing.s12) {
                ForEach(1..<(item.turnCount + 1), id: \.self) {
                    TurnCell(item: item, number: $0, side: 40, caption: .name).moneySpot(MoneyKeys.turn(item.circle.id, $0))
                }
            }
            Text(item.orderText).textStyle(.detalle).foregroundStyle(Palette.texto2)
            Button("Cambiar el orden") { sheet = .order }.buttonStyle(SecondaryButtonStyle())
        }
        .card()
    }

    /// Lo que toca poner en el turno en curso, con lo que faltara de los anteriores.
    @ViewBuilder private func yourContribution(_ item: CircleProgress) -> some View {
        if item.isComplete {
            EmptyView()
        } else if item.currentTurn == 0 {
            // Aún no ha empezado: se puede aportar por adelantado, pero no toca todavía.
            contributeButton(item)
        } else {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                PairRow {
                    VStack(alignment: .leading, spacing: 2) {
                        WholeWordsText(item.dueTitle).textStyle(.cuerpoFuerte)
                        if let detail = item.dueDetail { Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2) }
                    }
                } trailing: {
                    VStack(alignment: typeSize >= .xxxLarge ? .leading : .trailing, spacing: Spacing.s4) {
                        SignedAmount(amount: -item.dueAmount, tone: .normal).moneySpot(MoneyKeys.turnContribution(item.circle.id))
                        dueTag(item)
                    }
                }
                if item.due.minor > 0 { contributeButton(item) }
            }
            .card()
        }
    }

    @ViewBuilder private func dueTag(_ item: CircleProgress) -> some View {
        if item.due.minor == 0 {
            StatusTag(systemImage: "checkmark", text: String(localized: "Aportado"), foreground: Palette.sobreLima, fill: Palette.lima, hasBorder: true)
        } else if item.late.minor > 0 {
            StatusTag(systemImage: "exclamationmark.circle", text: String(localized: "Atrasado"), foreground: Palette.error, fill: Palette.errorSuave)
        } else if let end = item.turnEnds {
            StatusTag(systemImage: "clock", text: end.dueText(from: item.today), foreground: Palette.texto, fill: Palette.acentoSuave)
        }
    }

    private func accounts(_ item: CircleProgress) -> some View {
        PaymentSection(title: "Tus cuentas") {
            account("Has puesto hasta hoy", item.put)
            Divider().overlay(Palette.borde)
            account("Te falta por poner", item.remaining)
        }
    }

    private func account(_ label: LocalizedStringResource, _ amount: Money) -> some View {
        PairRow { WholeWordsText(label).textStyle(.cuerpo) } trailing: { SignedAmount(amount: -amount, tone: .normal) }
            .frame(minHeight: ControlSize.hitTarget)
            .accessibilityElement(children: .combine)
    }

    // MARK: Aportes y nota

    /// Tocar uno abre su opción: borrarlo. No se cambian.
    private func contributions(_ item: CircleProgress) -> some View {
        PaymentSection(title: "Tus aportes") {
            ForEach(item.contributions) { contribution in
                if contribution.id != item.contributions.first?.id { Divider().overlay(Palette.borde) }
                Menu {
                    Button("Borrar este aporte", systemImage: "trash", role: .destructive) { remove(contribution) }
                } label: {
                    PairRow { Text(contribution.madeOn.title(from: item.today)).textStyle(.cuerpo) } trailing: {
                        AmountText(contribution.amount).textStyle(.cuerpoFuerte)
                    }
                    .foregroundStyle(Palette.texto)
                    .frame(minHeight: ControlSize.hitTarget)
                    .contentShape(Rectangle())
                    .accessibilityElement(children: .combine)
                }
                .menuStyle(.button)
                .menuIndicator(.hidden)
                .buttonStyle(.plain)
                .disabled(isWorking)
                .accessibilityHint("Abre sus opciones")
            }
        }
    }

    /// El apunte libre de quien creó la junta: nombres, fechas o lo que quiera recordar.
    private func note(_ circle: SavingsCircle) -> some View {
        HStack(spacing: Spacing.s12) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Tu nota").textStyle(.cuerpoFuerte)
                Text(circle.note ?? String(localized: "Con quién es, fechas o lo que quieras recordar.")).textStyle(.cuerpo).foregroundStyle(Palette.texto2)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Button("Editar tu nota", systemImage: "pencil") { sheet = .note }.buttonStyle(CircleButtonStyle(fill: Palette.relleno))
        }
        .card()
    }

    private func header(_ title: LocalizedStringKey) -> some View { Text(title).textStyle(.cabecera).accessibilityAddTraits(.isHeader) }

    // MARK: Guardar y deshacer

    @ViewBuilder private var snackbar: some View {
        switch notice {
        case .removed(let contribution):
            Snackbar(text: String(localized: "Aporte de \(contribution.amount.formatted()) borrado"), undo: { restore(contribution) }, close: { setNotice(nil) })
                .id(contribution.id)
        case .failed(let text, let contribution):
            Snackbar(text: text, isError: true, undo: contribution.map { item in { restore(item) } }, close: { setNotice(nil) })
        case nil: EmptyView()
        }
    }

    private func remove(_ contribution: CircleContribution) {
        work { if await circles.delete(contribution) { setNotice(.removed(contribution)) } else { fail() } }
    }

    private func restore(_ contribution: CircleContribution) {
        work {
            // Si vuelve a fallar, el aviso sale otra vez entero.
            setNotice(nil)
            if !(await circles.restore(contribution)) { fail(restoring: contribution) }
        }
    }

    /// D8: la ficha sale ya de la cifra grande y espera sobre tu turno hasta que está guardado. Se puede deshacer.
    private func received(_ item: CircleProgress) {
        work {
            do {
                try await undo.change(String(localized: "Cobro apuntado"), save: {
                    guard let saved = await flight.carry(.payout(item), ok: { $0 != nil }, { await circles.setReceived(item.circle, true) })
                    else { throw CancellationError() }
                    return saved
                }, read: { circles.circle(item.circle.id) }, asBefore: { $0.payoutReceivedOn == nil },
                   revert: { try await circles.undoReceived($0) })
                receivedCount += 1
            } catch {
                fail()
            }
        }
    }

    private func save(_ operation: @escaping () async -> SavingsCircle?) {
        work { if await operation() == nil { fail() } }
    }

    private func work(_ operation: @escaping () async -> Void) {
        guard !isWorking else { return }
        isWorking = true
        Task {
            await operation()
            isWorking = false
        }
    }

    private func fail(restoring contribution: CircleContribution? = nil) {
        setNotice(circles.error.map { .failed($0, contribution) })
    }

    private func setNotice(_ value: Notice?) { withAnimation(reduceMotion ? nil : .default) { notice = value } }
}
