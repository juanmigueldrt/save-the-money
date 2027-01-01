import Foundation
import Observation
import STMCore

/// La IA al importar para quien tiene la sesión (ORC-518 y ORC-550): su clave de Anthropic, si la ha puesto, y lo que puede hacer
/// con la compartida. Es de `SessionModel` y no depende del hogar. Decisión: docs/decisiones/ia-al-importar.md.
///
/// Nunca cambia de clave sola: si la compartida falla o llega a su límite, se dice, y la persona elige.
@Observable
@MainActor
final class AIModel {
    /// Con qué clave se pide.
    enum Source: String { case shared = "compartida", own = "propia" }

    /// Lo último que ha dicho Anthropic de la cuenta de la persona.
    enum AccountNotice { case noCredit, spendCap, keyRejected }

    /// Lo que puede hacer con la compartida. Nulo hasta que se sabe: no es lo mismo que no tener acceso.
    private(set) var status: SharedAIStatus?
    /// La última lectura del estado ha fallado. `status` sigue siendo la de antes.
    private(set) var statusFailed = false
    private(set) var isLoadingStatus = false
    /// La última vez que se leyó el estado de esta cuenta tenía acceso. Si ahora no se puede leer, solo entonces se habla de «tu
    /// gasto»: a quien no lo tiene, nada le da a entender que hay una clave compartida.
    private(set) var hadAccess = false

    /// Cómo termina la clave guardada en este dispositivo y cuándo la aceptó Anthropic. La clave no sale de `keys`.
    private(set) var ownKey: (ending: String, checkedOn: CalendarDay?)?
    private(set) var accountNotice: AccountNotice?
    /// La clave que ha elegido la persona. Nulo si no ha tenido que elegir.
    private(set) var chosen: Source?
    private(set) var sharedPermission = false
    private(set) var ownPermission = false

    /// El panel del dueño y si la última lectura ha fallado.
    private(set) var panel: SharedAIPanel?
    private(set) var panelFailed = false

    @ObservationIgnored private let service: any SharedAIService
    @ObservationIgnored private let own: OwnAIClient
    @ObservationIgnored private let keys: any AIKeyStore
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private let sleep: AIRunner.Sleep
    @ObservationIgnored private(set) var account: UUID?
    /// Cambia con la cuenta: lo que se pidió con la de antes no cambia nada al llegar.
    @ObservationIgnored private var epoch = 0
    /// Cambia al poner o quitar la clave propia: lo que se pidió con la de antes no dice nada de la de ahora.
    @ObservationIgnored private var keyEpoch = 0
    @ObservationIgnored private var statusReading = 0
    @ObservationIgnored private var panelReading = 0
    /// Lo que se está pidiendo, para cortarlo si cambia la cuenta, el permiso o la clave.
    @ObservationIgnored private var running: [UUID: (source: Source, task: Task<AIOutcome, Never>)] = [:]
    /// Cuántas veces se ha cortado cada clave: lo que se pidió antes y aún espera su turno ya no sale.
    @ObservationIgnored private var cuts: [Source: Int] = [:]
    /// Un cambio del panel en marcha: otra pulsación no manda otra llamada.
    @ObservationIgnored private var isSwitching = false
    @ObservationIgnored private var revoking: Set<UUID> = []

    init(services: AppServices, defaults: UserDefaults = .standard, sleep: @escaping AIRunner.Sleep = AIRunner.realSleep) {
        service = services.ai
        own = OwnAIClient(transport: services.aiTransport)
        keys = services.aiKeys
        self.defaults = defaults
        self.sleep = sleep
    }

    /// Lo que se guarda por cuenta. `LocalAccountData` lo borra todo, también si no se sabe de quién es.
    nonisolated static let defaultsPrefix = "stm.ia."
    private static func permissionKey(_ user: UUID) -> String { "\(defaultsPrefix)permiso.\(user.uuidString)" }
    private static func chosenKey(_ user: UUID) -> String { "\(defaultsPrefix)clave.\(user.uuidString)" }
    private static func accessKey(_ user: UUID) -> String { "\(defaultsPrefix)acceso.\(user.uuidString)" }

    // MARK: La cuenta

    /// Al entrar o volver a cargar el perfil de `user`. No espera.
    func open(_ user: UUID) {
        if user != account {
            forgetAccount()
            account = user
            if let stored = keys.load() {
                // La de otra cuenta que se quedó en este dispositivo: no vale ni se enseña.
                if stored.account == user { show(stored) } else { keys.delete() }
            }
            sharedPermission = defaults.bool(forKey: Self.permissionKey(user))
            hadAccess = defaults.bool(forKey: Self.accessKey(user))
            chosen = defaults.string(forKey: Self.chosenKey(user)).flatMap(Source.init(rawValue:))
        }
        Task { await loadStatus() }
    }

    /// Al cerrar sesión o borrar la cuenta: no queda la clave, ni los permisos, ni lo elegido. `user`: de quién es la sesión, por si
    /// no se ha llegado a cargar su perfil.
    func signOut(_ user: UUID? = nil) {
        if let account = account ?? user {
            defaults.removeObject(forKey: Self.permissionKey(account))
            defaults.removeObject(forKey: Self.chosenKey(account))
            defaults.removeObject(forKey: Self.accessKey(account))
        }
        keys.delete()
        forgetAccount()
    }

    /// La sesión ha caducado: se vuelve a entrar con la misma cuenta y lo suyo sigue ahí. Con otra, `SessionModel.claimDevice` lo
    /// borra antes de cargar nada.
    func sessionEnded() { forgetAccount() }

    /// Si la clave guardada es de otra cuenta. El Llavero sobrevive a borrar la app; las preferencias, no.
    func hasKey(ofOthersThan user: UUID) -> Bool { keys.load().map { $0.account != user } ?? false }

    /// Corta lo que se está pidiendo con `source` (con las dos si no se dice), también la espera entre tandas: la siguiente ya no
    /// sale. Al cerrar sesión se llama antes de cerrarla, para que ninguna salga con la sesión de otra cuenta.
    func cut(_ source: Source? = nil) {
        for one in [Source.shared, .own] where source == nil || one == source { cuts[one, default: 0] += 1 }
        for item in running.values where source == nil || item.source == source { item.task.cancel() }
    }

    private func forgetAccount() {
        cut()
        epoch += 1
        keyEpoch += 1
        account = nil
        status = nil
        statusFailed = false
        isLoadingStatus = false
        hadAccess = false
        ownKey = nil
        accountNotice = nil
        chosen = nil
        sharedPermission = false
        ownPermission = false
        panel = nil
        panelFailed = false
    }

    private func show(_ stored: StoredAIKey) {
        ownKey = (stored.ending, stored.checkedDay)
        ownPermission = stored.hasPermission
    }

    // MARK: Qué clave se usa

    var isAuthorized: Bool { status?.isAuthorized == true }
    var isOwner: Bool { status?.isAuthorized == true && status?.isOwner == true }

    /// Por dónde va lo que se pide.
    var route: AIRoute { AIRoute(status: status, hasOwnKey: ownKey != nil, choseShared: chosen.map { $0 == .shared }) }

    /// Nulo si no hay con qué pedir: sin clave propia y sin acceso, o sin saber si lo tiene.
    var source: Source? {
        switch route {
        case .own: .own
        // Con el acceso retirado, pedirlo solo lo dice: no manda nada ni pasa a la suya.
        case .shared, .withdrawn: .shared
        case .needsKey, .unknown: nil
        }
    }

    /// No hay con qué pedir porque no se ha podido saber. No es «sin acceso».
    var isUnknown: Bool { route == .unknown }

    /// Tiene la suya y ahora también la compartida, y aún no ha dicho cuál quiere.
    var offersShared: Bool { ownKey != nil && isAuthorized && chosen == nil }

    func choose(_ source: Source) {
        guard let account else { return }
        chosen = source
        defaults.set(source.rawValue, forKey: Self.chosenKey(account))
    }

    /// Se cierra la pantalla sin elegir: sigue con la suya y ya no se vuelve a ofrecer.
    func dismissOffer() {
        if offersShared { choose(.own) }
    }

    // MARK: Permisos, uno por clave

    func hasPermission(_ source: Source) -> Bool { source == .shared ? sharedPermission : ownPermission }

    func setPermission(_ allowed: Bool, for source: Source) {
        guard let account else { return }
        if !allowed { cut(source) }
        switch source {
        case .shared:
            sharedPermission = allowed
            defaults.set(allowed, forKey: Self.permissionKey(account))
        case .own:
            guard var stored = keys.load(), stored.account == account else { return }
            stored.hasPermission = allowed
            // Si el Llavero no lo guarda, se vuelve a preguntar la próxima vez.
            _ = keys.save(stored)
            ownPermission = allowed
        }
    }

    // MARK: El estado de la compartida

    func loadStatus() async {
        guard let account else { return }
        let mine = epoch
        statusReading += 1
        let reading = statusReading
        isLoadingStatus = true
        let loaded = try? await service.sharedAIStatus()
        // Otra cuenta, u otra lectura más nueva.
        guard mine == epoch, reading == statusReading else { return }
        isLoadingStatus = false
        statusFailed = loaded == nil
        if let loaded {
            status = loaded
            hadAccess = loaded.isAuthorized
            defaults.set(hadAccess, forKey: Self.accessKey(account))
        }
        if loaded?.isOwner == false || loaded?.isAuthorized == false { panel = nil }
    }

    // MARK: La clave propia

    enum SaveResult: Equatable {
        case saved
        case bad
        case offline, busy
        /// El Llavero no la ha guardado.
        case notStored
    }

    /// Comprueba `text` con Anthropic y, si la acepta (aunque no haya saldo), la guarda y pasa a usarla. Nulo si se ha cortado.
    func saveKey(_ text: String) async -> SaveResult? {
        guard let account else { return nil }
        let mine = epoch, before = keyEpoch
        let key = text.trimmingCharacters(in: .whitespacesAndNewlines)
        // Si entretanto se ha quitado o cambiado la clave, esta respuesta no la devuelve.
        guard let check = try? await own.check(key), mine == epoch, before == keyEpoch, !Task.isCancelled else { return nil }
        switch check {
        case .bad: return .bad
        case .unknown(.offline): return .offline
        case .unknown: return .busy
        case .good, .noCredit, .spendCap: break
        }
        // Cambiar la clave no vuelve a preguntar: el permiso es para mandar las filas a Anthropic, no para una clave concreta.
        let stored = StoredAIKey(key: key, account: account, checkedOn: CalendarDay(), hasPermission: ownPermission)
        // Con otra clave, lo que se pide con la de antes no sigue. «Volver a comprobar» guarda la misma.
        let isOther = keys.load()?.key != key
        guard keys.save(stored) else { return .notStored }
        if isOther { cut(.own) }
        keyEpoch += 1
        show(stored)
        accountNotice = check == .noCredit ? .noCredit : check == .spendCap ? .spendCap : nil
        choose(.own)
        return .saved
    }

    /// «Volver a comprobar» tras añadir saldo: la guardada, otra vez.
    func checkAgain() async -> SaveResult? {
        guard let stored = keys.load(), stored.account == account else { return .bad }
        let result = await saveKey(stored.key)
        if result == .bad { accountNotice = .keyRejected }
        return result
    }

    /// Quita la clave y su permiso. Con acceso, la IA pasa a la compartida: lo dice la pregunta antes de quitarla.
    func removeKey() {
        cut(.own)
        keys.delete()
        keyEpoch += 1
        ownKey = nil
        ownPermission = false
        accountNotice = nil
        chosen = nil
        if let account { defaults.removeObject(forKey: Self.chosenKey(account)) }
    }

    // MARK: Pedir

    /// Con qué clave se pide y cuántas veces se había cortado. Se guarda al pedir: deja de valer con otra cuenta, sin el permiso o con
    /// otra clave propia.
    struct Ticket: Equatable {
        let source: Source
        fileprivate let cuts: Int
    }

    func ticket(_ source: Source) -> Ticket { Ticket(source: source, cuts: cuts[source, default: 0]) }

    /// Pide `request` sobre `rows`. `ticket`: el de cuando se pidió. Nulo si se ha cortado desde entonces, si no ha dado
    /// permiso para esa clave (no sale nada, lo pida quien lo pida) o si entretanto ha cambiado la cuenta.
    func ask(_ request: String, rows: [CSVImportRow], currency: String, with ticket: Ticket,
             progress: @escaping AIRunner.Progress) async -> AIOutcome? {
        guard ticket == self.ticket(ticket.source) else { return nil }
        let mine = epoch
        switch ticket.source {
        case .shared:
            // Se sabe que ya no tiene acceso: las filas no salen para nada.
            if let status, !status.isAuthorized {
                return AIOutcome(answer: nil, problem: .shared(.notAuthorized), unseen: rows.filter { $0.draft != nil }.map(\.line))
            }
            guard hasPermission(.shared) else { return nil }
            let client = SharedAIClient(service: service, sleep: sleep)
            let outcome = await run(.shared) { await client.ask(request: request, rows: rows, currency: currency, progress: progress) }
            guard mine == epoch else { return nil }
            // Lo que queda ha cambiado, y puede que el acceso también. No espera.
            Task { await loadStatus() }
            return outcome
        case .own:
            guard let stored = keys.load(), stored.account == account else {
                return AIOutcome(answer: nil, problem: .own(.invalidKey), unseen: rows.filter { $0.draft != nil }.map(\.line))
            }
            guard hasPermission(.own) else { return nil }
            let key = keyEpoch, client = own
            let outcome = await run(.own) { await client.ask(key: stored.key, request: request, rows: rows, currency: currency, progress: progress) }
            guard mine == epoch else { return nil }
            // Se ha cambiado o quitado la clave: lo ya mirado vale, y lo que dijera Anthropic era de la de antes.
            guard key == keyEpoch else { return AIOutcome(answer: outcome.answer, problem: nil, unseen: outcome.unseen, wasCancelled: true) }
            switch outcome.problem {
            case .own(.invalidKey): accountNotice = .keyRejected
            case .own(.noCredit): accountNotice = .noCredit
            case .own(.spendCap): accountNotice = .spendCap
            default: if outcome.answer != nil { accountNotice = nil }
            }
            return outcome
        }
    }

    /// Hace `work` de forma que lo corten `cut` y quien lo ha pedido.
    private func run(_ source: Source, _ work: @escaping @Sendable () async -> AIOutcome) async -> AIOutcome {
        let id = UUID(), task = Task { await work() }
        running[id] = (source, task)
        defer { running[id] = nil }
        return await withTaskCancellationHandler { await task.value } onCancel: { task.cancel() }
    }

    // MARK: El panel del dueño

    func loadPanel() async {
        guard isOwner else { return }
        let mine = epoch
        panelReading += 1
        let reading = panelReading
        let loaded = try? await service.sharedAIPanel()
        guard mine == epoch, reading == panelReading else { return }
        panelFailed = loaded == nil
        if let loaded { panel = loaded }
    }

    /// False si no se ha podido: el interruptor vuelve a su sitio.
    func setActive(_ active: Bool) async -> Bool {
        guard !isSwitching, let before = panel?.isActive, before != active else { return true }
        isSwitching = true
        defer { isSwitching = false }
        let mine = epoch
        panelReading += 1
        panel?.isActive = active
        let now = try? await service.setSharedAIActive(active)
        guard mine == epoch else { return true }
        // Lo que se estuviera leyendo es de antes del cambio.
        panelReading += 1
        panel?.isActive = now ?? before
        if let now { status?.isActive = now }
        return now == active
    }

    func grant(to username: String, limitCents: Int) async throws -> SharedAIGrant {
        let grant = try await service.grantSharedAI(to: username, limitCents: limitCents)
        await loadPanel()
        return grant
    }

    func setLimit(_ person: UUID, limitCents: Int) async throws {
        try await service.setSharedAILimit(person, limitCents: limitCents)
        await loadPanel()
    }

    func revoke(_ person: UUID) async throws {
        guard revoking.insert(person).inserted else { return }
        defer { revoking.remove(person) }
        // `notFound`: ya no lo tenía (la respuesta de antes se perdió). Es lo que se quería.
        do { try await service.revokeSharedAI(person) } catch SharedAIPanelError.notFound {}
        await loadPanel()
    }
}

/// Lo que se ha pedido a la IA en una importación y lo que ha propuesto (`PeticionIa` en Android). Nada se guarda hasta «Importar».
@Observable
@MainActor
final class AIRequestModel {
    enum Phase: Equatable {
        case idle
        /// `batch` de `of`: más de una si el archivo es largo.
        case thinking(rows: Int, batch: Int, of: Int)
        case failed(AIProblem)
        /// Lo ha entendido, pero ninguna fila encaja.
        case noMatch
        case notUnderstood
        /// Estas filas no se han podido mirar; en las demás puede haber propuesta o no. `actions`: con qué se sigue por donde se quedó.
        case partial(unseen: Int, actions: [AINoticeText.Action])
    }

    var text = ""
    private(set) var phase = Phase.idle
    var review = AIReviewState()
    /// «Pedir otra cosa»: vuelve la caja encima de la propuesta.
    var isAskingAgain = false
    /// La clave para la que se pide permiso, con cuántas filas salen y qué se hace si lo da.
    struct Asking: Identifiable {
        let source: AIModel.Source
        let rows: Int
        let allow: @MainActor () -> Void
        var id: String { source.rawValue }
    }

    var asking: Asking?
    var isPuttingKey = false
    /// El pago que tiene la hoja abierta.
    var opened: ProposedPayment?
    /// «Usar mi clave» tras un aviso de la compartida: vale para este archivo y no cambia lo elegido en Ajustes.
    private(set) var usesOwnKey = false

    /// Lo último que se ha pedido y lo que ha contestado hasta ahora, para que «Reintentar» siga por donde se quedó.
    private struct Asked {
        var text: String
        var seen: Set<Int> = []
        var unseen = 0
        var answer: AIAnswer?
        /// Las filas que sus respuestas han dejado en la propuesta: las que ya no estén, las ha quitado la persona.
        var proposed: Set<Int> = []
    }

    @ObservationIgnored private var asked: Asked?

    /// Una petición parada cuando lo mirado no traía ningún pago: al volver a pedir lo mismo, eso no se paga otra vez.
    private struct Paused {
        var asked: Asked
        let lines: Set<Int>
        let source: AIModel.Source
        let account: UUID?
    }

    @ObservationIgnored private var paused: Paused?

    @ObservationIgnored private var task: Task<Void, Never>?
    /// Cambia con cada petición, archivo o cierre: una respuesta de antes no pisa nada.
    @ObservationIgnored private var turn = 0
    /// Lo que se veía antes de pedir, para dejarlo igual si se corta.
    @ObservationIgnored private var before = Phase.idle

    var isThinking: Bool { if case .thinking = phase { true } else { false } }
    var canSend: Bool { canAsk() }

    /// `continuing`: lo que se repite es lo que se pidió, aunque el campo esté vacío o diga otra cosa.
    func canAsk(continuing: Bool = false) -> Bool { !isThinking && !wording(continuing).trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    private func wording(_ continuing: Bool) -> String { continuing ? asked?.text ?? text : text }

    /// Con qué clave se pide en esta importación.
    func source(_ ai: AIModel) -> AIModel.Source? { usesOwnKey && ai.ownKey != nil ? .own : ai.source }
    func useOwnKey() { usesOwnKey = true }

    /// Pide lo escrito sobre `rows` (las que no se han quitado). `byHand` se mira al llegar la respuesta: lo marcado o quitado
    /// mientras pensaba tampoco entra en ningún pago. `continuing` («Reintentar»): repite lo último que se pidió, pero solo se manda
    /// lo que quedó sin mirar, y se junta con lo de antes. Si no, se manda todo lo escrito, salvo lo ya mirado de una igual parada sin pagos.
    /// Nunca hay dos en marcha: la nueva espera a que la anterior, cortada, haya terminado del todo.
    func ask(_ ai: AIModel, with source: AIModel.Source, rows: [CSVImportRow], existing: [RecurringSeries], continuing: Bool = false,
             byHand: @escaping @MainActor () -> Set<Int>) {
        let all = rows.filter { $0.draft != nil }
        guard canAsk(continuing: continuing) else { return }
        let lines = Set(all.map(\.line)), account = ai.account
        let same = paused.flatMap { $0.asked.text == text && $0.lines == lines && $0.source == source && $0.account == account ? $0.asked : nil }
        let earlier = continuing ? (asked?.answer != nil ? asked : nil) : same
        let valid = all.filter { earlier?.seen.contains($0.line) != true }
        guard let currency = valid.first?.draft?.amount.currency else {
            // Lo que faltaba se ha quitado a mano.
            if earlier != nil { phase = .idle }
            return
        }
        turn += 1
        let mine = turn, request = wording(continuing), previous = task, ticket = ai.ticket(source)
        previous?.cancel()
        before = phase
        phase = .thinking(rows: valid.count, batch: 0, of: 1)
        task = Task { [weak self] in
            await previous?.value
            let outcome = await ai.ask(request, rows: valid, currency: currency, with: ticket) { [weak self] batch, total in
                await self?.advance(mine, rows: valid.count, batch: batch, of: total)
            }
            guard let self else { return }
            let kept = self.asked
            finish(mine, outcome, from: earlier ?? Asked(text: request)) { new, unseen in
                var asked = earlier ?? Asked(text: request)
                // Lo quitado de la propuesta entre medias no vuelve. Se mira cada vez y sigue en la respuesta: «Deshacer» puede recuperarlo.
                let gone = asked.proposed.subtracting(self.review.proposal?.lines ?? [])
                let answer = AIResponse.merge([asked.answer, new].compactMap { $0 })
                let hasNew = self.review.apply(answer, rows: all, existing: existing, byHand: byHand().union(gone))
                asked.seen.formUnion(Set(valid.map(\.line)).subtracting(unseen))
                asked.unseen = unseen.count
                asked.answer = answer
                // Si no ha encajado nada, la propuesta a la vista es de otra petición.
                if hasNew { asked.proposed.formUnion(self.review.proposal?.lines ?? []) }
                self.asked = asked
                return hasNew || (continuing && earlier != nil && self.review.proposal != nil)
            } pause: {
                self.paused = self.asked.map { Paused(asked: $0, lines: lines, source: source, account: account) }
                if !continuing { self.asked = kept }
            }
        }
    }

    private func advance(_ mine: Int, rows: Int, batch: Int, of total: Int) {
        guard mine == turn, isThinking else { return }
        phase = .thinking(rows: rows, batch: batch, of: total)
    }

    /// `start`: lo que se ha pedido, con lo que ya estaba mirado. `apply` pone la respuesta en la propuesta; falso si ninguna fila
    /// encaja. `pause` guarda lo mirado sin que se vea.
    private func finish(_ mine: Int, _ outcome: AIOutcome?, from start: Asked, apply: (AIAnswer, [Int]) -> Bool, pause: () -> Void) {
        guard mine == turn else { return }
        // Cortada antes de mirar nada: todo sigue como antes de pedirlo.
        guard let outcome, !(outcome.wasCancelled && outcome.answer == nil) else { phase = before; return }
        asked = start
        paused = nil
        // «Reintentar» lo que falta, también si la ha cortado la persona, salvo que haga falta otra clave.
        var actions = outcome.wasCancelled ? [] : outcome.problem.map { AINoticeText($0).actions.filter(\.continues) } ?? []
        if actions.isEmpty { actions = [.retry] }
        guard let answer = outcome.answer else {
            // Al seguir con lo que faltaba, la propuesta de antes se queda a la vista y su aviso también.
            if case .partial = before, !isAskingAgain, review.proposal != nil {
                phase = .partial(unseen: outcome.unseen.count, actions: actions)
            } else {
                phase = .failed(outcome.problem ?? .offline)
            }
            return
        }
        if apply(answer, outcome.unseen) {
            isAskingAgain = false
            phase = outcome.unseen.isEmpty ? .idle : .partial(unseen: outcome.unseen.count, actions: actions)
        } else if outcome.wasCancelled, !outcome.unseen.isEmpty {
            pause()
            phase = before
        } else if !outcome.unseen.isEmpty {
            // Lo que no se ha podido mirar podría encajar: no se dice que no encaja nada.
            phase = .failed(outcome.problem ?? .offline)
        } else {
            phase = answer.understood ? .noMatch : .notUnderstood
        }
    }

    /// «Cancelar», «Parar» y salir de la pantalla: corta la petición. Lo ya mirado se queda.
    func cancel() { task?.cancel() }

    /// Al importar, deshacer o cambiar de filas: se corta y lo que llegue ya no cuenta.
    func stop() {
        turn += 1
        task?.cancel()
        if isThinking { phase = before }
    }

    /// Con otras filas (otro archivo, separador, columnas o cuenta), lo pedido ya no vale. Lo escrito se queda.
    func otherRows() {
        stop()
        phase = .idle
        review = AIReviewState()
        isAskingAgain = false
        asked = nil
        paused = nil
    }

    /// Otro archivo es otra importación: también se olvida «Usar mi clave».
    func newFile() {
        usesOwnKey = false
        otherRows()
    }

    /// Tras poner la clave o cambiarla: lo que se decía de la de antes ya no vale, y se puede seguir con lo que quedó sin mirar. Los
    /// avisos de la compartida se quedan: su botón ya es «Usar mi clave».
    func keyChanged() {
        switch phase {
        case .failed(.own): phase = asked?.answer == nil ? .idle : .partial(unseen: asked?.unseen ?? 0, actions: [.retry])
        case .partial(let unseen, [.changeKey]): phase = .partial(unseen: unseen, actions: [.retry])
        default: break
        }
    }

    /// «Deshacer todo»: también lo que se esté pidiendo y lo ya mirado.
    func undoAll(_ rows: inout CSVRowReview) {
        stop()
        review.undoAll(&rows)
        phase = .idle
        asked = nil
        paused = nil
    }
}
