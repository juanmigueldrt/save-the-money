import SwiftUI
import STMCore
import STMUI

/// Suscripciones: cuánto suman y cuáles son, de más cara a más barata. Son pagos fijos: se apuntan y se cambian en su formulario
/// (docs/decisiones/suscripciones.md).
struct SubscriptionsView: View {
    private enum Sheet: Identifiable, Hashable {
        case add, edit(RecurringSeries)

        var id: Self { self }
    }

    private enum Notice {
        case archived(RecurringSeries)
        /// Con la que no se ha podido devolver, si era eso.
        case failed(String, RecurringSeries? = nil)
    }

    @Environment(PlanningModel.self) private var planning
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var cycle = SubscriptionCycle.all
    @State private var sheet: Sheet?
    @State private var notice: Notice?
    @State private var isWorking = false
    #if os(macOS)
    /// La fila que tiene el cursor encima.
    @State private var hovered: UUID?
    @State private var width: CGFloat = 0
    /// Con la ventana mínima no caben ni la tabla ni los filtros en su barra: se ve como en iPhone.
    private var isNarrow: Bool { width < 760 }
    #endif

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.s12) { content }
                .pageLayout()
        }
        .background(Palette.fondo)
        .navigationTitle(AppSection.subscriptions.title)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #else
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        #endif
        .toolbar { toolbar }
        .refreshable { await planning.load() }
        .overlay(alignment: .bottom) { snackbar }
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .add: RecurringFormView(series: nil, initialKind: .subscription)
            case .edit(let series): RecurringFormView(series: series)
            }
        }
    }

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        #if os(macOS)
        // Aparte: el sistema no vuelve a medir uno que cambia de ancho.
        if !isNarrow, planning.isLoaded, !planning.subscriptions.ranking.isEmpty {
            ToolbarItem(placement: .primaryAction) { filters(onBar: true) }.withoutGlass()
        }
        ToolbarItem(placement: .primaryAction) {
            Button { sheet = .add } label: { Label("Añadir", systemImage: "plus").labelStyle(.titleAndIcon) }
                .buttonStyle(PillButtonStyle(fill: Palette.acento, foreground: Palette.sobreAcento, minHeight: STMUI.ControlSize.small,
                                             glass: Palette.liquidoAcento))
                .disabled(!planning.isLoaded)
        }
        .withoutGlass()
        #else
        ToolbarItem(placement: .primaryAction) {
            Button("Añadir suscripción", systemImage: "plus") { sheet = .add }.disabled(!planning.isLoaded)
        }
        #endif
    }

    private func reload() { Task { await planning.load() } }

    // MARK: Contenido

    @ViewBuilder private var content: some View {
        let card = CardContext(size: .large, tone: .normal, isFree: false)
        switch SubscriptionList.state(planning) {
        case .loading:
            CardSkeleton(context: card, title: AppSection.subscriptions.title).frame(maxWidth: 560, minHeight: 340)
        case .failed:
            CardMessage(context: card, kind: .subscriptions, text: String(localized: "No llegan tus suscripciones"),
                        detail: String(localized: "Revisa la conexión."), action: String(localized: "Reintentar"), isError: true, perform: reload)
                .frame(maxWidth: 560)
        case .empty:
            stale
            CardMessage(context: card, kind: .subscriptions, text: String(localized: "Sin suscripciones"),
                        detail: String(localized: "Añade una y verás cuánto suman al mes."), action: String(localized: "Añadir suscripción")) { sheet = .add }
                .frame(maxWidth: 560)
        case .ready(let list):
            stale
            if !list.ranking.isEmpty {
                totals(list)
                ranking(list)
            }
            if !list.later.isEmpty {
                PaymentSection(title: "Empiezan más adelante") {
                    rows(list.later) { row($1, position: nil, detail: $1.startText(on: planning.day)) }
                }
            }
        }
    }

    @ViewBuilder private var stale: some View {
        if let error = planning.loadError { StaleDataNotice(error: error, isWorking: planning.isLoading, reload: reload) }
    }

    @ViewBuilder private func totals(_ list: SubscriptionList) -> some View {
        #if os(macOS)
        HStack(spacing: Spacing.s12) {
            total("Total al mes", list.monthly)
            total("Total al año", list.yearly)
        }
        #else
        total("Total al mes", list.monthly, note: String(localized: "\(list.yearly.formatted()) al año.") + " " + String(localized: "Son \(list.ranking.count)."))
        #endif
    }

    private func total(_ title: LocalizedStringKey, _ amount: Money, note: String? = nil) -> some View {
        VStack(alignment: .leading, spacing: Spacing.s4) {
            Text(title).textStyle(.detalle).foregroundStyle(Palette.texto2)
            SignedAmount(amount: -amount, tone: .normal, style: .cifraGrande, glyph: 13).minimumScaleFactor(0.4)
            if let note { Text(note).textStyle(.detalle).foregroundStyle(Palette.texto2) }
        }
        .card()
        .accessibilityElement(children: .combine)
    }

    /// «Todas», «Mensuales» y «Anuales». Si no caben, se deslizan. En la barra de Mac (`onBar`), con cristal, la cápsula de
    /// fuera es de cristal y sólo la elegida va maciza.
    @ViewBuilder private func filters(onBar: Bool = false) -> some View {
        let onGlass = onBar && Cristal.isOn
        let chips = HStack(spacing: Spacing.s8) {
            ForEach(SubscriptionCycle.allCases, id: \.self) { option in
                Button(option.title) { cycle = option }
                    .buttonStyle(ChipButtonStyle(isSelected: option == cycle, onGlass: onGlass))
                    .accessibilityAddTraits(option == cycle ? .isSelected : [])
                    .fixedSize()
            }
        }
        let fitted = ViewThatFits(in: .horizontal) {
            chips
            ScrollView(.horizontal) { chips }.scrollIndicators(.hidden)
        }
        if onGlass { fitted.padding(2).cristalSelector() } else { fitted }
    }

    @ViewBuilder private func ranking(_ list: SubscriptionList) -> some View {
        let shown = list.ranking(cycle)
        #if os(macOS)
        if isNarrow {
            filters()
            rankingList(shown)
        } else {
            Text("De más cara a más barata").textStyle(.cabecera).foregroundStyle(Palette.texto).padding(.horizontal, Spacing.s4)
                .accessibilityAddTraits(.isHeader)
            table(shown)
        }
        #else
        filters()
        rankingList(shown)
        #endif
    }

    private func rankingList(_ shown: [Subscription]) -> some View {
        PaymentSection(title: "De más cara a más barata") {
            if shown.isEmpty { nothing }
            rows(shown) { row($1, position: $0 + 1, detail: $1.detail(on: planning.day)) }
        }
    }

    private var nothing: some View {
        Text(cycle.nothing).textStyle(.cuerpo).foregroundStyle(Palette.texto2).frame(minHeight: STMUI.ControlSize.hitTarget)
    }

    private func rows(_ items: [Subscription], @ViewBuilder row: @escaping (Int, Subscription) -> some View) -> some View {
        ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
            if index > 0 { Divider().overlay(Palette.borde) }
            row(index, item)
        }
    }

    /// Su puesto, qué es, cuándo se cobra y lo que supone al mes. Con la letra grande, el importe va debajo.
    private func row(_ item: Subscription, position: Int?, detail: String) -> some View {
        Button { sheet = .edit(item.series) } label: {
            HStack(spacing: Spacing.s12) {
                if let position { Text("\(position)").textStyle(.detalle).foregroundStyle(Palette.texto2).frame(minWidth: 16) }
                PaymentIcon(series: item.series, side: 40)
                PairRow {
                    VStack(alignment: .leading, spacing: 2) {
                        WholeWordsText(item.series.trimmedName).textStyle(.cuerpoFuerte)
                        Text(detail).textStyle(.detalle).foregroundStyle(Palette.texto2)
                    }
                    .multilineTextAlignment(.leading)
                } trailing: {
                    VStack(alignment: typeSize >= .xxxLarge ? .leading : .trailing, spacing: 2) {
                        SignedAmount(amount: -item.monthly, tone: .normal).minimumScaleFactor(0.5)
                        Text("al mes").textStyle(.detalle).foregroundStyle(Palette.texto2)
                    }
                }
            }
            .padding(.vertical, Spacing.s8)
            .frame(minHeight: 60)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityHint("Abre para editarla")
        .contextMenu { options(item.series) }
    }

    // MARK: Tabla de Mac

    #if os(macOS)
    private func table(_ shown: [Subscription]) -> some View {
        VStack(spacing: 0) {
            columns {
                Text("N.º")
            } name: {
                Text("Nombre")
            } dates: {
                Text("Ciclo")
                Text("Próximo cobro")
            } amounts: {
                Text("Al mes")
                Text("Al año")
            }
            .textStyle(.detalle)
            .foregroundStyle(Palette.texto2)
            .padding(.trailing, Self.menuWidth + Spacing.s12)
            .padding(.bottom, Spacing.s8)
            .accessibilityHidden(true)
            Divider().overlay(Palette.borde)
            if shown.isEmpty { nothing.frame(maxWidth: .infinity, alignment: .leading) }
            ForEach(Array(shown.enumerated()), id: \.element.id) { index, item in tableRow(item, position: index + 1) }
        }
        .foregroundStyle(Palette.texto)
        .card()
    }

    private static let menuWidth: CGFloat = 32

    private func tableRow(_ item: Subscription, position: Int) -> some View {
        let isHovered = hovered == item.id
        return HStack(spacing: Spacing.s12) {
            Button { sheet = .edit(item.series) } label: {
                columns {
                    Text("\(position)").foregroundStyle(Palette.texto2)
                } name: {
                    HStack(spacing: Spacing.s12) {
                        PaymentIcon(series: item.series, side: 32)
                        Text(item.series.trimmedName).textStyle(.cuerpoFuerte).lineLimit(1)
                    }
                } dates: {
                    Text(item.cycleTitle)
                    Text(item.next?.nearText(from: planning.day) ?? String(localized: "Sin más cobros"))
                } amounts: {
                    SignedAmount(amount: -item.monthly, tone: .normal).accessibilityElement(children: .combine).accessibilityHint("Al mes")
                    SignedAmount(amount: -item.yearly, tone: .normal).accessibilityElement(children: .combine).accessibilityHint("Al año")
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .help(item.detail(on: planning.day))
            Menu { options(item.series) } label: { Label("Más opciones", systemImage: "ellipsis").labelStyle(.iconOnly) }
                .menuStyle(.button)
                .buttonStyle(.plain)
                .menuIndicator(.hidden)
                .frame(width: Self.menuWidth)
                // Se ve al pasar, como en el diseño; VoiceOver lo encuentra siempre.
                .opacity(isHovered ? 1 : 0.001)
        }
        .textStyle(.cuerpo)
        .frame(minHeight: 48)
        .background {
            if isHovered { RoundedRectangle(cornerRadius: Radius.interior, style: .continuous).fill(Palette.relleno).padding(.horizontal, -Spacing.s8) }
        }
        .contentShape(Rectangle())
        .onHover { hovered = $0 ? item.id : hovered == item.id ? nil : hovered }
        .contextMenu { options(item.series) }
    }

    private func columns(@ViewBuilder position: () -> some View, @ViewBuilder name: () -> some View, @ViewBuilder dates: () -> some View,
                         @ViewBuilder amounts: () -> some View) -> some View {
        HStack(spacing: Spacing.s12) {
            position().frame(width: 28, alignment: .leading)
            name().frame(maxWidth: .infinity, alignment: .leading)
            Group { dates() }
                .frame(width: 110, alignment: .leading)
            Group { amounts() }
                .frame(width: 112, alignment: .trailing)
        }
        .lineLimit(1)
        .minimumScaleFactor(0.7)
    }
    #endif

    // MARK: Opciones

    @ViewBuilder private func options(_ series: RecurringSeries) -> some View {
        Button("Editar", systemImage: "pencil") { sheet = .edit(series) }
        Button("Archivar (ya no se paga)", systemImage: "archivebox") { archive(series, true) }.disabled(isWorking)
    }

    /// Archivada deja de verse aquí: el aviso lo dice y la devuelve.
    private func archive(_ series: RecurringSeries, _ archived: Bool) {
        guard !isWorking else { return }
        var item = series
        item.archivedAt = archived ? Date() : nil
        isWorking = true
        // Si «Deshacer» vuelve a fallar, el aviso sale otra vez entero.
        if !archived { setNotice(nil) }
        Task {
            let isSaved = await planning.save(item), stored = planning.series.first { $0.id == item.id }
            if !isSaved {
                setNotice(planning.error.map { .failed($0, archived ? nil : stored) })
            } else if archived {
                setNotice(stored.map(Notice.archived))
            }
            isWorking = false
        }
    }

    @ViewBuilder private var snackbar: some View {
        switch notice {
        case .archived(let series):
            Snackbar(text: String(localized: "Archivada: \(series.trimmedName)"), undo: { archive(series, false) }, close: { setNotice(nil) }).id(series.id)
        case .failed(let text, let series):
            Snackbar(text: text, isError: true, undo: series.map { item in { archive(item, false) } }, close: { setNotice(nil) })
        case nil: EmptyView()
        }
    }

    private func setNotice(_ value: Notice?) { withAnimation(reduceMotion ? nil : .default) { notice = value } }
}
