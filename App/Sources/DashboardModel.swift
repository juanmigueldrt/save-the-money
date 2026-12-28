import Foundation
import Observation
import STMCore

/// Los paneles de quien ha entrado (docs/decisiones/paneles.md): cuál se ve, la edición con su «Deshacer» y el guardado.
///
/// Mientras se edita, los cambios son de este dispositivo; `finishEditing` los guarda de una vez. Si no se pueden guardar se
/// siguen viendo, pero `unsaved` lo dice: nunca se dan por guardados.
@Observable
@MainActor
final class DashboardModel: ServerModel {
    enum Status {
        case loading, ready
        /// No se han podido leer: se ve el de partida, pero sin editar, porque puede haber otros guardados.
        case failed
        /// El servidor aún no tiene las tablas: se ve y se edita el de partida, sin poder guardarlo.
        case missing
    }

    /// Un cambio que no ha llegado al servidor, con la versión sobre la que se hizo y por qué no se guardó.
    struct Unsaved: Equatable {
        var dashboard: Dashboard
        var reason: String?
    }

    let household: Household
    private let service: any DashboardService
    /// Qué panel quedó abierto: es de cada dispositivo y no se guarda en el servidor.
    private let openKey: String?
    private let defaults: UserDefaults

    private(set) var status = Status.loading
    private var saved: [Dashboard] = []
    /// El panel de partida: se enseña sin guardarlo hasta que la persona lo cambia. Su id no cambia, para poder reintentar.
    private let starter: Dashboard
    private var openId: UUID?
    private var unsavedById: [UUID: Unsaved] = [:]
    /// El panel que se edita, con sus cambios; nil en modo ver.
    private var draft: Dashboard?
    private var history: [[DashboardWidget]] = []
    /// Algo que decir una vez: el panel cambió en otro dispositivo y se ha vuelto a cargar.
    var notice: String?
    /// Por qué no se han podido leer los paneles.
    private(set) var loadError: String?
    var isLoading = false
    /// El fallo del último cambio pedido: nombre, panel nuevo o pasar una tarjeta.
    var error: String?
    @ObservationIgnored var turns = ReadTurns()
    /// La última escritura pedida: cada una espera a la anterior, porque necesita la versión que deja.
    @ObservationIgnored private var lastWrite: Task<Void, Never>?
    /// Altas que se han mandado y puede que llegaran aunque no llegara su respuesta.
    @ObservationIgnored private var attempted: Set<UUID> = []

    init(household: Household, service: any DashboardService, openKey: String? = nil, defaults: UserDefaults = .standard) {
        self.household = household
        self.service = service
        self.openKey = openKey
        self.defaults = defaults
        starter = Dashboard(householdId: household.id, name: Self.starterName, widgets: Self.starterWidgets())
        openId = openKey.flatMap { defaults.string(forKey: $0) }.flatMap(UUID.init(uuidString:))
    }

    static let starterName = "Diario"
    /// «Diario»: también es la plantilla de «Nuevo panel».
    static func starterWidgets() -> [DashboardWidget] {
        [DashboardWidget(.totalBalance, .wide), DashboardWidget(.payments, .large), DashboardWidget(.budget, .wide), DashboardWidget(.cards, .wide)]
    }
    /// Las tablas aún no están en el servidor.
    static let notAvailable = String(localized: "Todavía no se pueden guardar los cambios de los paneles. Vuelve a probar más adelante.")
    static let lostChanges = String(localized: "Los paneles han cambiado en otro dispositivo. Lo que no se había guardado en este se ha descartado.")
    static let onlyOne = String(localized: "Es el único que tienes")
    /// El tope de `position` en el servidor.
    private static let maxPosition = 999

    /// «Mis paneles», con los cambios sin guardar puestos.
    var all: [Dashboard] { (saved.isEmpty ? [starter] : saved).map { unsavedById[$0.id]?.dashboard ?? $0 } }
    var current: Dashboard { draft ?? all.first { $0.id == openId } ?? all[0] }
    var isEditing: Bool { draft != nil }
    var canEdit: Bool { status == .ready || status == .missing }
    var canUndo: Bool { !history.isEmpty }
    var unsaved: Unsaved? { unsavedById[current.id] }

    /// Si falla se quedan los paneles que había y `status` dice qué pasa.
    func load() async {
        let turn = nextTurn()
        beginLoad()
        defer { endLoad() }
        do {
            try await read(turn)
            store(nil, in: \.loadError, turn: turn)
        } catch {
            guard let message = Self.message(for: error), mayStore(\.loadError, turn: turn) else { return }
            Self.record(error, in: #function)
            loadError = message
            // Leídos una vez, sirven: la versión de cada uno evita pisar lo de otro dispositivo.
            if status != .ready { status = (error as? AppError)?.isMissingOnServer == true ? .missing : .failed }
        }
    }

    /// Los cambios sin guardar de un panel que ya no está (otro dispositivo lo borró, o creó los suyos y el de partida sobra) no
    /// se verían en ningún sitio: se quitan y se dice.
    private func read(_ turn: Int) async throws {
        let rows = try await service.dashboards(in: household.id)
        guard mayStore(\.saved, turn: turn) else { return }
        saved = rows
        status = .ready
        let shown = Set(all.map(\.id))
        guard !shown.isSuperset(of: unsavedById.keys) else { return }
        unsavedById = unsavedById.filter { shown.contains($0.key) }
        notice = Self.lostChanges
    }

    func open(_ id: UUID) {
        guard !isEditing, all.contains(where: { $0.id == id }) else { return }
        openId = id
        if let openKey { defaults.set(id.uuidString, forKey: openKey) }
    }

    // MARK: Edición: solo cambia el borrador

    func startEditing() {
        guard canEdit, !isEditing else { return }
        draft = current
        history = []
    }

    private func edit(_ change: ([DashboardWidget]) -> [DashboardWidget]) {
        guard let now = draft?.widgets else { return }
        let widgets = change(now)
        guard widgets != now else { return }
        history.append(now)
        draft?.widgets = widgets
    }

    func move(_ id: UUID, to index: Int) { edit { DashboardGrid.move($0, id, to: index) } }
    func resize(_ id: UUID, to size: WidgetSize) { edit { DashboardGrid.resize($0, id, to: size) } }
    func remove(_ id: UUID) { edit { DashboardGrid.remove($0, id) } }

    /// Añade una tarjeta en el puesto `index` entre las que se ven; sin él, al final. False si el panel ya está lleno.
    @discardableResult
    func add(_ kind: WidgetKind, _ size: WidgetSize = .wide, at index: Int? = nil) -> Bool {
        guard let draft, draft.widgets.count < Dashboard.maxWidgets else { return false }
        let widget = DashboardWidget(kind, size)
        edit { DashboardGrid.move($0 + [widget], widget.id, to: index ?? draft.visible.count) }
        return true
    }

    /// «+» en «Añadir widget» (A18): la añade y devuelve la que hay que señalar, la nueva, si ha ido al final. Si no cabe, lo
    /// avisa y no señala ninguna.
    func addCard(_ kind: WidgetKind, at index: Int?) -> UUID? {
        guard add(kind, at: index) else {
            notice = Dashboard.Issue.tooManyWidgets.text
            return nil
        }
        return index == nil ? current.visible.last?.id : nil
    }

    /// «Deshacer» de «Quitar del panel»: la misma tarjeta, con sus ajustes, en el sitio de la lista que tenía.
    func restore(_ widget: DashboardWidget, at index: Int) {
        edit { widgets in
            guard widgets.count < Dashboard.maxWidgets, !widgets.contains(where: { $0.id == widget.id }) else { return widgets }
            var widgets = widgets
            widgets.insert(widget, at: min(index, widgets.count))
            return widgets
        }
    }

    /// «Usar una plantilla» en un panel vacío: sus tarjetas, de una vez.
    func fill(_ widgets: [DashboardWidget]) { edit { $0 + widgets } }

    func undo() {
        guard let last = history.popLast() else { return }
        draft?.widgets = last
    }

    // MARK: Guardar

    /// «Listo»: sale de la edición y guarda. Si no se guarda queda en `unsaved` o, si cambió en otro sitio, en `notice`.
    func finishEditing() async {
        if let id = closeDraft() { await retry(id) }
    }

    /// La app pasa a segundo plano, donde el sistema puede cerrarla, o se cierra: guarda como «Listo» y espera a lo que ya se
    /// estuviera guardando.
    func saveOnLeave() async {
        await finishEditing()
        await lastWrite?.value
    }

    /// Sale de la edición y deja los cambios por guardar. Devuelve el panel que hay que guardar, o nil si no ha cambiado.
    func closeDraft() -> UUID? {
        guard let done = draft else { return nil }
        endEditing()
        if unsavedById[done.id] == nil, (stored(done.id) ?? starter).widgets == done.widgets { return nil }
        unsavedById[done.id] = Unsaved(dashboard: done)
        return done.id
    }

    private func endEditing() {
        draft = nil
        history = []
    }

    /// Vuelve a guardar lo que quedó sin guardar.
    func retry(_ id: UUID? = nil) async {
        let id = id ?? current.id
        await afterLastWrite { [self] in
            guard let pending = unsavedById[id] else { return }
            do {
                try await persist(pending.dashboard)
            } catch {
                Self.record(error, in: "retry")
                let message = Self.message(for: error)
                // `recovering` ya lo ha quitado si no se puede guardar encima de lo que hay.
                if unsavedById[id] == nil { notice = message } else { unsavedById[id]?.reason = message }
            }
        }
    }

    /// «Pasar a otro panel»: guarda antes lo que se estaba editando, porque el servidor mueve la tarjeta entre los dos.
    @discardableResult
    func moveWidget(_ widgetId: UUID, toPanel targetId: UUID) async -> Bool {
        await afterLastWrite { [self] in
            await perform {
                let origin = draft ?? current
                guard let widget = origin.widgets.first(where: { $0.id == widgetId }),
                      var target = all.first(where: { $0.id == targetId && $0.id != origin.id }) else { return }
                guard target.widgets.count < Dashboard.maxWidgets else { throw AppError.validation(.dashboard(.tooManyWidgets)) }
                if origin.updatedAt == nil || unsavedById[origin.id] != nil || stored(origin.id)?.widgets != origin.widgets {
                    try await persist(origin)
                }
                target.widgets.append(widget)
                try await persist(target)
                // El de origen tiene versión nueva: se lee. Si no se pudiera, se ve ya sin la tarjeta y la versión vieja no
                // pisará nada.
                saved = saved.map { panel in
                    var panel = panel
                    if panel.id == origin.id { panel.widgets = DashboardGrid.remove(panel.widgets, widgetId) }
                    return panel
                }
                // También en lo que se edita: si la app sale de aquí antes de leerlo, no hay nada más que guardar.
                if let editing = draft, editing.id == origin.id { draft?.widgets = DashboardGrid.remove(editing.widgets, widgetId) }
                await load()
                history = []
                if draft?.id == origin.id { draft = stored(origin.id) }
            }
        }
    }

    /// Cambia el nombre; si es el de partida, lo crea ya con el nuevo.
    @discardableResult
    func rename(_ id: UUID, to name: String) async -> Bool {
        await afterLastWrite { [self] in
            await perform {
                if let issue = Dashboard.nameIssue(name) { throw AppError.validation(.dashboard(issue)) }
                guard var panel = all.first(where: { $0.id == id }) else { throw AppError.movementChanged }
                let old = panel.trimmedName
                panel.name = name
                guard panel.trimmedName != old else { return }
                try await requireTables()
                if panel.updatedAt == nil {
                    try await persist(panel)
                } else {
                    // Solo el nombre: las tarjetas sin guardar siguen sin guardar.
                    panel.widgets = stored(id)?.widgets ?? panel.widgets
                    store(try await recovering(panel) { try await service.renameDashboard(panel) })
                }
            }
        }
    }

    /// Crea un panel y lo abre. `id` es del formulario: repetir «Crear panel» no crea dos. Si aún se veía el de partida, se
    /// guarda antes; si no, desaparecería al haber ya uno guardado.
    @discardableResult
    func create(id: UUID, name: String, widgets: [DashboardWidget]) async -> Bool {
        let created = await afterLastWrite { [self] in
            await perform {
                if let issue = Dashboard.nameIssue(name) { throw AppError.validation(.dashboard(issue)) }
                try await requireTables()
                if saved.isEmpty { try await read(nextTurn()) }
                if saved.isEmpty { try await persist(all[0]) }
                let position = min(Self.maxPosition, (saved.map(\.position).max() ?? 0) + 1)
                // Cada tarjeta copiada es otra: con el mismo id, el servidor la quitaría del panel de donde sale.
                let copies = widgets.map { DashboardWidget(kind: $0.kind, size: $0.size, settings: $0.settings) }
                try await persist(Dashboard(id: id, householdId: household.id, name: name, position: position, widgets: copies))
            }
        }
        if created { open(id) }
        return created
    }

    /// Borra el panel, nunca los datos que enseña. Siempre queda uno. Si era el abierto, se abre el primero de la lista. Si falla
    /// no cambia nada, y repetirlo sirve aunque el primer intento llegara.
    @discardableResult
    func delete(_ id: UUID) async -> Bool {
        await afterLastWrite { [self] in
            await perform {
                guard all.contains(where: { $0.id == id }) else { return }
                guard all.count > 1 else { throw AppError.invalidInput(Self.onlyOne + ".") }
                try await requireTables()
                try await service.deleteDashboard(id)
                let wasOpen = current.id == id
                markChanged(\.saved)
                saved.removeAll { $0.id == id }
                unsavedById[id] = nil
                if wasOpen { open(all[0].id) }
            }
        }
    }

    private func stored(_ id: UUID) -> Dashboard? { saved.first { $0.id == id } }

    /// Una escritura detrás de otra, y en su propia tarea: cerrar la pantalla no la corta a medias.
    private func afterLastWrite<Output: Sendable>(_ write: @escaping @MainActor () async -> Output) async -> Output {
        let previous = lastWrite
        let task = Task {
            await previous?.value
            return await write()
        }
        lastWrite = Task { _ = await task.value }
        return await task.value
    }

    /// Las tablas pueden haber llegado desde la última vez: se comprueba antes de decir que no se puede guardar.
    private func requireTables() async throws {
        if status != .ready { await load() }
        switch status {
        case .ready: return
        case .missing: throw AppError.invalidInput(Self.notAvailable)
        case .loading, .failed: throw loadError.map(AppError.invalidInput) ?? .network
        }
    }

    /// Guarda el panel entero: lo crea si no tiene versión; si no, sustituye sus tarjetas sobre la versión que se leyó.
    private func persist(_ panel: Dashboard) async throws {
        try await requireTables()
        let isFirst = panel.id == starter.id && panel.updatedAt == nil
        // Se mira otra vez justo antes de crearlo: si no, cada dispositivo crearía su «Diario».
        if isFirst, saved.isEmpty { try await read(nextTurn()) }
        // Otro dispositivo creó los suyos mientras tanto: el de partida ya no pinta nada.
        if isFirst, !saved.isEmpty, stored(panel.id) == nil {
            discard(panel.id)
            throw AppError.movementChanged
        }
        store(try await recovering(panel) {
            guard panel.updatedAt == nil else { return try await service.saveDashboardWidgets(panel) }
            let again = !attempted.insert(panel.id).inserted
            var created = try await service.createDashboard(panel)
            guard again else { return created }
            // Repetir el alta devuelve lo guardado sin tocar sus tarjetas, y pueden haber cambiado desde el primer intento.
            created.widgets = panel.widgets
            return try await service.saveDashboardWidgets(created)
        })
    }

    /// Hace la escritura. Si el servidor dice que el panel ya no es el que se leyó, lo vuelve a cargar: puede que lo que hay
    /// sea justo esto (llegó y se perdió la respuesta), y entonces está guardado. Si no, el cambio se descarta y se avisa.
    private func recovering(_ panel: Dashboard, _ write: () async throws -> Dashboard) async throws -> Dashboard {
        do {
            return try await write()
        } catch let error as AppError where error == .movementChanged || error == .invalidInput(TransferDraft.storedWithOtherData) {
            let turn = nextTurn()
            let rows = try await service.dashboards(in: household.id)
            store(rows, in: \.saved, turn: turn)
            guard let now = rows.first(where: { $0.id == panel.id }), now.widgets == panel.widgets, now.name == panel.trimmedName else {
                discard(panel.id)
                throw error
            }
            return now
        }
    }

    private func discard(_ id: UUID) {
        unsavedById[id] = nil
        if draft?.id == id { endEditing() }
    }

    /// Lo que acaba de guardar el servidor: se ve ya, y lo que se esté editando encima sigue desde esta versión.
    private func store(_ panel: Dashboard) {
        markChanged(\.saved)
        if let index = saved.firstIndex(where: { $0.id == panel.id }) { saved[index] = panel } else { saved.append(panel) }
        if var pending = unsavedById[panel.id]?.dashboard {
            pending.name = panel.name
            pending.updatedAt = panel.updatedAt
            unsavedById[panel.id] = pending.widgets == panel.widgets ? nil : Unsaved(dashboard: pending)
        }
        if draft?.id == panel.id {
            draft?.name = panel.name
            draft?.updatedAt = panel.updatedAt
        }
    }
}
