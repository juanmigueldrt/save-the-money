import SwiftUI
import STMCore
import STMUI

/// Prestado: lo que me deben y lo que debo, con lo pendiente primero (docs/decisiones/prestamos.md). En iPhone se ve un lado cada
/// vez; en Mac, los dos en columnas.
struct LoansView: View {
    private enum Sheet: Identifiable, Hashable {
        case add
        case edit(Loan), date(Loan)

        var id: Self { self }
    }

    private enum Notice {
        case settled(SettledMark)
        /// Con el préstamo que no se ha podido dejar pendiente, si era eso.
        case failed(String, UUID? = nil)
    }

    @Environment(LoanModel.self) private var loans
    @Environment(MoneyFlight.self) private var flight
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.undoManager) private var undoManager
    /// Hasta que se toca, se abre el lado que tiene algo; si los dos, «Me deben».
    @State private var picked: LoanDirection?
    @State private var sheet: Sheet?
    @State private var deleting: Loan?
    /// Lo que se ha marcado desde que se abrió la pantalla: a quien apunta el «Deshacer» de Mac.
    @State private var marks: [UUID: SettledMark] = [:]
    @State private var notice: Notice?
    @State private var isWorking = false
    @State private var settledCount = 0
    /// En Mac, el préstamo elegido con el ratón o las flechas.
    @State private var chosen: UUID?
    @FocusState private var isFocused: Bool
    @State private var width: CGFloat = 0

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s12) {
                #if os(iOS)
                CapsuleSegmented(AppSection.loans.title, selection: Binding { side } set: { picked = $0 }, options: LoanDirection.allCases) { $0.title }
                #endif
                if let loadedAt = loans.loadedAt {
                    StaleDataNotice(error: loans.loadError, loadedAt: loadedAt, isWorking: loans.isLoading, reload: reload)
                }
                content
            }
            .pageLayout()
            .animation(reduceMotion ? nil : .default, value: loans.loans)
        }
        .background(Palette.fondo)
        .navigationTitle(AppSection.loans.title)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .toolbar { toolbar }
        .refreshable { await loans.load() }
        .overlay(alignment: .bottom) { snackbar }
        .sensoryFeedback(.success, trigger: settledCount)
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .add: LoanFormView(loan: nil, direction: side)
            case .edit(let loan): LoanFormView(loan: loan, direction: loan.direction)
            case .date(let loan): LoanDateView(loan: loan)
            }
        }
        .alert("¿Borrar el préstamo de \(deleting?.trimmedPerson ?? "")?", isPresented: Binding { deleting != nil } set: { if !$0 { deleting = nil } },
               presenting: deleting) { loan in
            Button("Borrar", role: .destructive) { delete(loan) }
            Button("Cancelar", role: .cancel) {}
        } message: { _ in
            Text("Se quita de la lista y no se puede deshacer.")
        }
        #if os(macOS)
        // Lo registrado apunta a estos préstamos: sin ellos, ⌘Z no tendría qué deshacer.
        .onChange(of: marks.isEmpty) { if marks.isEmpty { undoManager?.removeAllActions() } }
        .onDisappear { undoManager?.removeAllActions() }
        #endif
    }

    private var side: LoanDirection {
        picked ?? (loans.book(.owedToMe).open.isEmpty && !loans.book(.iOwe).open.isEmpty ? .iOwe : .owedToMe)
    }

    // MARK: Cabecera

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        #if os(macOS)
        ToolbarItem(placement: .primaryAction) {
            Button(action: add) { Label("Apuntar préstamo", systemImage: "plus").labelStyle(.titleAndIcon) }
                .buttonStyle(PillButtonStyle(fill: Palette.acento, foreground: Palette.sobreAcento, minHeight: STMUI.ControlSize.small,
                                             glass: Palette.liquidoAcento))
                .disabled(!loans.isLoaded)
        }
        .withoutGlass()
        #else
        ToolbarItem(placement: .primaryAction) { Button("Apuntar préstamo", systemImage: "plus", action: add).disabled(!loans.isLoaded) }
        #endif
    }

    // MARK: Contenido

    @ViewBuilder private var content: some View {
        if case .loading = LoansCardData.state(loans) {
            CardSkeleton(context: CardContext(size: .large, tone: .normal, isFree: false), title: AppSection.loans.title)
                .frame(maxWidth: 560, minHeight: 340)
        } else if !loans.isLoaded {
            message(loans.failure.text, detail: loans.failure.detail, action: String(localized: "Reintentar"), isError: true, perform: reload)
        } else if loans.loans.isEmpty {
            empty(String(localized: "Nadie debe nada"))
        } else {
            #if os(macOS)
            columns
            #else
            let book = loans.book(side)
            if book.open.isEmpty, book.settled.isEmpty {
                empty(nothing(side))
            } else {
                summary(book)
                if !book.open.isEmpty { PaymentSection(title: book.open.count == 1 ? "Pendiente" : "Pendientes") { rows(book.open) } }
                if !book.settled.isEmpty { PaymentSection(title: "Ya devueltos") { rows(book.settled) } }
            }
            #endif
        }
    }

    private func nothing(_ side: LoanDirection) -> String {
        side == .owedToMe ? String(localized: "Nadie te debe nada") : String(localized: "No debes nada")
    }

    private func empty(_ text: String) -> some View {
        message(text, detail: String(localized: "Apunta lo que prestes o te presten para no perder la fecha."), action: String(localized: "Apuntar préstamo"),
                perform: add)
    }

    private func message(_ text: String, detail: String, action: String, isError: Bool = false, perform: @escaping () -> Void) -> some View {
        CardMessage(context: CardContext(size: .large, tone: .normal, isFree: false), kind: .loans, text: text, detail: detail, action: action,
                    isError: isError, perform: perform)
            .frame(maxWidth: 560)
    }

    /// El total de un lado, de cuántas personas y lo que más urge.
    private func summary(_ book: LoanBook) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s4) {
            Text(book.direction == .owedToMe ? "Te tienen que devolver" : "Tienes que devolver").textStyle(.detalle).foregroundStyle(Palette.texto2)
            total(book)
            Text(book.summary).textStyle(.detalle).foregroundStyle(Palette.texto2)
        }
        .card()
        .accessibilityElement(children: .combine)
    }

    /// D9 y D10: cambia cuando llega la ficha.
    private func total(_ book: LoanBook) -> some View {
        WhenArrived(value: book.signedTotal, figuresOnly: true) {
            SignedAmount(amount: $0, tone: .normal, style: .cifraGrande, glyph: 13).minimumScaleFactor(0.4).rollingNumber($0)
        }
        .moneySpot(MoneyKeys.loans(book.direction))
    }

    private func rows(_ list: [Loan]) -> some View {
        let actions = LoanActions(today: loans.day, isWorking: isWorking, toggle: toggle, changeDate: { sheet = .date($0) },
                                  edit: { sheet = .edit($0) }, delete: { deleting = $0 })
        return VStack(alignment: .leading, spacing: 0) {
            ForEach(list) { loan in
                if loan.id != list.first?.id { Divider().overlay(Palette.borde) }
                LoanRow(loan: loan, actions: actions)
                    .moneySpot(MoneyKeys.loan(loan.id))
                    #if os(macOS)
                    .modifier(ChosenRow(isChosen: chosen == loan.id, isFocused: isFocused))
                    .onTapGesture {
                        chosen = loan.id
                        // Pulsar ya da el foco; ponerlo dos veces lo quita.
                        if !isFocused { isFocused = true }
                    }
                    .simultaneousGesture(TapGesture(count: 2).onEnded { sheet = .edit(loan) })
                    #endif
            }
        }
        // La última ya tiene debajo el margen de la tarjeta.
        .padding(.bottom, -Spacing.s12)
    }

    #if os(macOS)
    /// Como en Pagos, las listas son una sola parada del tabulador.
    private var columns: some View {
        // Dos columnas si caben, como en Pagos.
        let layout = width >= 760 ? AnyLayout(HStackLayout(alignment: .top, spacing: Spacing.s12)) : AnyLayout(VStackLayout(spacing: Spacing.s12))
        return VStack(alignment: .leading, spacing: Spacing.s12) {
            layout {
                ForEach(LoanDirection.allCases, id: \.self) { column(loans.book($0)) }
            }
            PaymentNote(text: String(localized: "Espacio marca el elegido como devuelto o pendiente, Intro lo edita y ⌘Z deshace."))
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .focusable()
        .focused($isFocused)
        .focusEffectDisabled()
        .onChange(of: isFocused) { if isFocused, chosen.flatMap(loans.loan) == nil { chosen = listed.first?.id } }
        .onKeyPress(keys: [.space, .return, .upArrow, .downArrow, Self.backspace, .deleteForward], action: press)
    }

    private func column(_ book: LoanBook) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s12) {
            VStack(alignment: .leading, spacing: Spacing.s4) {
                Text(book.direction.title).textStyle(.cabecera).accessibilityAddTraits(.isHeader)
                total(book)
                if book.open.isEmpty { Text(nothing(book.direction)).textStyle(.detalle).foregroundStyle(Palette.texto2) }
            }
            .foregroundStyle(Palette.texto)
            .card()
            // Sin título encima, el hueco de la primera fila sobra.
            if !book.open.isEmpty { rows(book.open).padding(.top, -Spacing.s12).card() }
            if !book.settled.isEmpty { PaymentSection(title: "Ya devueltos") { rows(book.settled) } }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// Lo que manda la tecla de borrar: `.delete` es otro carácter y no llega.
    private static let backspace = KeyEquivalent("\u{7F}")

    /// En el orden en que se ven, columna por columna.
    private var listed: [Loan] { LoanDirection.allCases.map(loans.book).flatMap { $0.open + $0.settled } }

    private func press(_ press: KeyPress) -> KeyPress.Result {
        let list = listed
        guard let index = list.firstIndex(where: { $0.id == chosen }) else { return .ignored }
        switch press.key {
        case .space: toggle(list[index])
        case .return: sheet = .edit(list[index])
        case Self.backspace, .deleteForward: deleting = list[index]
        default:
            let next = index + (press.key == .upArrow ? -1 : 1)
            guard list.indices.contains(next) else { return .ignored }
            chosen = list[next].id
        }
        return .handled
    }
    #endif

    @ViewBuilder private var snackbar: some View {
        switch notice {
        case .settled(let mark):
            Snackbar(text: String(localized: "Marcado como devuelto: \(mark.person)"), undo: { undo(mark.id) }, close: { setNotice(nil) }).id(mark.id)
        case .failed(let text, let id):
            Snackbar(text: text, isError: true, undo: id.map { id in { undo(id) } }, close: { setNotice(nil) })
        case nil: EmptyView()
        }
    }

    // MARK: Marcar y deshacer

    private func add() { sheet = .add }

    /// El que llega puede ser el de antes del último cambio: manda el que hay ahora.
    private func toggle(_ loan: Loan) {
        guard let loan = loans.loan(loan.id) else { return }
        if loan.isSettled { return undo(loan.id) }
        work {
            // D10: la ficha sale de lo que te deben y espera sobre esa persona hasta que está guardado.
            guard let settled = await flight.carry(.settle(loan), ok: { $0 != nil }, { await loans.settle(loan) }) else { return fail() }
            let mark = SettledMark(settled)
            marks[mark.id] = mark
            settledCount += 1
            setNotice(.settled(mark))
            registerUndo(mark)
        }
    }

    /// ⌘Z. Solo vale una vez: si falla, hay que volver a apuntarlo.
    private func registerUndo(_ mark: SettledMark) {
        #if os(macOS)
        undoManager?.removeAllActions(withTarget: mark)
        undoManager?.registerUndo(withTarget: mark) { mark in MainActor.assumeIsolated { undo(mark.id) } }
        undoManager?.setActionName(String(localized: "Marcar como devuelto"))
        #endif
    }

    private func undo(_ id: UUID) {
        work {
            // Si vuelve a fallar, el aviso sale otra vez entero.
            setNotice(nil)
            guard let loan = loans.loan(id) else { return }
            guard await loans.reopen(loan) != nil else {
                if let mark = marks[id] { registerUndo(mark) }
                return fail(reopening: id)
            }
            forget(id)
        }
    }

    private func delete(_ loan: Loan) {
        work {
            guard await loans.delete(loan) else { return fail() }
            forget(loan.id)
        }
    }

    /// Ya no hay nada que deshacer de ese préstamo.
    private func forget(_ id: UUID) {
        if let mark = marks.removeValue(forKey: id) { undoManager?.removeAllActions(withTarget: mark) }
        setNotice(nil)
    }

    private func work(_ operation: @escaping () async -> Void) {
        guard !isWorking else { return }
        isWorking = true
        // El lado que se ve no cambia al quedarse sin nada pendiente.
        picked = side
        Task {
            await operation()
            isWorking = false
        }
    }

    private func fail(reopening id: UUID? = nil) { setNotice(loans.error.map { .failed($0, id) }) }

    private func setNotice(_ value: Notice?) { withAnimation(reduceMotion ? nil : .default) { notice = value } }

    private func reload() { Task { await loans.load() } }
}

/// Un préstamo marcado en esta pantalla. Es una clase porque es a quien apunta el «Deshacer» de Mac.
private final class SettledMark {
    let id: UUID
    let person: String

    init(_ loan: Loan) {
        id = loan.id
        person = loan.trimmedPerson
    }
}
