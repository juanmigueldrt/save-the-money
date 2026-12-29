import SwiftUI
import STMCore
import STMUI

/// Lo que hay que saber antes de mirar las cifras: que son viejas, que algo no está guardado o que están ocultas.
struct PanelNotices: View {
    let isWorking: Bool
    let reload: () -> Void
    let save: () -> Void

    @Environment(DashboardModel.self) private var dashboards
    @Environment(FinanceModel.self) private var finance
    @AppStorage(DisplayPreferences.incognitoKey) private var incognito = false

    var body: some View {
        let retry = String(localized: "Reintentar")
        StaleDataNotice(error: finance.loadError, isWorking: isWorking, reload: reload)
        // Sin datos, cada tarjeta ya dice que no llegan y deja reintentar.
        if dashboards.status == .failed, let error = dashboards.loadError, finance.loadError == nil {
            Notice(systemImage: "exclamationmark.circle", text: String(localized: "No llegan tus paneles. \(error)"),
                   action: retry, isWorking: isWorking, perform: reload)
        }
        if let reason = dashboards.unsaved?.reason {
            Notice(systemImage: "exclamationmark.circle", text: String(localized: "Cambios sin guardar. \(reason)"),
                   action: retry, isWorking: isWorking, perform: save)
        }
        if incognito {
            Notice(systemImage: "eye.slash", text: String(localized: "Importes ocultos"), action: String(localized: "Mostrar"),
                   isWorking: false, hasBorder: false) { incognito = false }
        }
    }
}

/// La última recarga falló, con `error`, y lo que se ve es de antes. Si nunca hubo datos no sale.
struct StaleDataNotice: View {
    let error: String?
    /// Cuándo llegaron; sin él, cuando las cuentas y los movimientos.
    var loadedAt: Date?
    let isWorking: Bool
    let reload: () -> Void
    @Environment(FinanceModel.self) private var finance

    var body: some View {
        if let error, let loadedAt = loadedAt ?? finance.loadedAt {
            let isOffline = error == AppError.network.text
            Notice(systemImage: isOffline ? "wifi.slash" : "exclamationmark.circle",
                   text: isOffline ? String(localized: "Sin conexión. Datos de \(moment(loadedAt)).")
                                   : error + " " + String(localized: "Datos de \(moment(loadedAt))."),
                   action: String(localized: "Reintentar"), isWorking: isWorking, perform: reload)
        }
    }

    /// «hoy a las 14:05» o «el 3 nov a las 14:05».
    private func moment(_ date: Date) -> String {
        let time = date.formatted(.dateTime.hour().minute().locale(AppRegion.locale))
        let day = CalendarDay(date)
        if day == CalendarDay() { return String(localized: "hoy a las \(time)") }
        return String(localized: "el \(day.shortText) a las \(time)")
    }
}

private struct Notice: View {
    let systemImage: String
    let text: String
    let action: String
    let isWorking: Bool
    var hasBorder = true
    let perform: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: Radius.interior, style: .continuous)
        HStack(spacing: Spacing.s12) {
            Image(systemName: systemImage).accessibilityHidden(true)
            Text(text).textStyle(.detalleFuerte).padding(.vertical, Spacing.s8)
            Spacer(minLength: 0)
            Button(action, action: perform).buttonStyle(TextButtonStyle()).disabled(isWorking)
        }
        .foregroundStyle(Palette.texto)
        .padding(.leading, Spacing.s16)
        .frame(minHeight: ControlSize.hitTarget)
        .transition(.opensGap(reduceMotion: reduceMotion))
        .background(Palette.superficie, in: shape)
        .overlay { if hasBorder { shape.strokeBorder(Palette.bordeControl, lineWidth: 1) } }
        .accessibilityElement(children: .contain)
    }
}

/// Algo que decir una vez, abajo: lo que se ha hecho, con su «Deshacer», o lo que no se ha podido hacer. Se va solo.
struct Snackbar: View {
    let text: String
    /// Se ha hecho, aunque no se pueda deshacer.
    var isDone = false
    /// No se ha podido deshacer: el botón sigue, para repetirlo.
    var isError = false
    var undo: (() -> Void)?
    /// Lo que dice el botón de `undo`: «Deshacer» o «Reintentar».
    var actionTitle = String(localized: "Deshacer")
    /// No se va solo: sin conexión, o mientras se deshace.
    var stays = false
    let close: () -> Void
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver

    var body: some View {
        HStack(spacing: Spacing.s12) {
            Image(systemName: !isError && (isDone || undo != nil) ? "checkmark.circle" : "exclamationmark.circle").accessibilityHidden(true)
            Text(text).textStyle(.cuerpo).frame(maxWidth: .infinity, alignment: .leading)
            if let undo {
                Button(action: undo) {
                    Text(actionTitle).textStyle(.cuerpoFuerte).underline().frame(minHeight: ControlSize.hitTarget).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.trailing, Spacing.s16)
            } else {
                Button("Cerrar", systemImage: "xmark", action: close)
                    .labelStyle(.iconOnly)
                    .buttonStyle(.plain)
                    .frame(width: ControlSize.hitTarget, height: ControlSize.hitTarget)
            }
        }
        .foregroundStyle(Palette.sobreContraste)
        .padding(.leading, Spacing.s16)
        .padding(.vertical, Spacing.s4)
        .background(Palette.contraste, in: RoundedRectangle(cornerRadius: Radius.interior, style: .continuous))
        .shadow(color: Palette.sombraFuerte, radius: 16, y: 12)
        .frame(maxWidth: 480)
        .padding(Spacing.s16)
        .transition(.opacity)
        .task(id: text) { AccessibilityNotification.Announcement(text).post() }
        .task(id: "\(text)\(stays)") {
            guard !stays else { return }
            try? await Task.sleep(for: Self.duration(voiceOver: voiceOver))
            if !Task.isCancelled { close() }
        }
    }

    /// Con VoiceOver hace falta más tiempo para oírlo y llegar a su botón.
    static func duration(voiceOver: Bool) -> Duration { .seconds(voiceOver ? 30 : 6) }
}

/// Un panel sin tarjetas.
struct EmptyPanel: View {
    let add: () -> Void
    let useTemplate: () -> Void
    @Environment(DashboardModel.self) private var dashboards

    var body: some View {
        VStack(spacing: Spacing.s12) {
            PanelThumbnail(cells: [.init(column: 0, row: 0, columns: 2, rows: 1), .init(column: 0, row: 1, columns: 1, rows: 1),
                                   .init(column: 1, row: 1, columns: 1, rows: 1)].map { ($0, Palette.bordeControl) }, side: 88)
            WholeWordsText("Este panel está vacío").textStyle(.encabezado).foregroundStyle(Palette.texto).accessibilityAddTraits(.isHeader)
            Text("Añade lo que quieras ver cada día. Puedes moverlo después.").textStyle(.cuerpo).foregroundStyle(Palette.texto2)
            Button(action: add) { Label("Añadir widget", systemImage: "plus") }
                .buttonStyle(PrimaryButtonStyle())
                .padding(.top, Spacing.s4)
            Button("Usar una plantilla", action: useTemplate)
                .buttonStyle(TextButtonStyle())
        }
        .multilineTextAlignment(.center)
        .disabled(!dashboards.canEdit)
        .padding(Spacing.s24)
        .frame(maxWidth: 420)
        .background(Palette.superficie, in: CardShape.shape)
        .frame(maxWidth: .infinity)
    }
}

/// Un panel en pequeño: sus tres primeras filas a dos columnas. Es un dibujo, VoiceOver no lo lee.
struct PanelThumbnail: View {
    private let cells: [(cell: GridCell, color: Color)]
    private let side: CGFloat
    private let isActive: Bool

    init(cells: [(GridCell, Color)], side: CGFloat, isActive: Bool = false) {
        self.cells = cells.map { ($0.0, $0.1) }
        self.side = side
        self.isActive = isActive
    }

    init(widgets: [DashboardWidget], isActive: Bool = false) {
        let known = widgets.compactMap { widget in widget.known.map { (kind: $0, size: widget.size) } }
        let cells = zip(DashboardGrid.place(known.map(\.size), columns: 2), known).map { ($0, $1.kind.thumbnailColor) }
        self.init(cells: cells, side: 52, isActive: isActive)
    }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 10, style: .continuous)
        let rows = min(3, cells.map { $0.cell.row + $0.cell.rows }.max() ?? 1)
        Canvas { context, size in
            let margin: CGFloat = 6, gap: CGFloat = 3
            let width = (size.width - 2 * margin - gap) / 2
            let height = (size.height - 2 * margin - gap * CGFloat(rows - 1)) / CGFloat(rows)
            for (cell, color) in cells where cell.row < rows {
                let span = CGFloat(min(cell.rows, rows - cell.row)), columns = CGFloat(cell.columns)
                let rect = CGRect(x: margin + CGFloat(cell.column) * (width + gap), y: margin + CGFloat(cell.row) * (height + gap),
                                  width: columns * (width + gap) - gap, height: span * (height + gap) - gap)
                context.fill(Path(roundedRect: rect, cornerRadius: 3), with: .color(color))
            }
        }
        .frame(width: side, height: side)
        .background(Palette.relleno, in: shape)
        .overlay(shape.strokeBorder(isActive ? Palette.texto : Palette.borde, lineWidth: isActive ? 2 : 1))
        .accessibilityHidden(true)
    }
}

private extension WidgetKind {
    var thumbnailColor: Color {
        switch self {
        case .totalBalance: Palette.texto
        case .payments, .budget: Palette.acento
        case .cards, .loans, .compare, .subscriptions: Palette.bordeControl
        case .savings, .savingsPot, .savingsTurns: Palette.lima
        }
    }
}
