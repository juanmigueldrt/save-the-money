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

    init(services: AppServices, defaults: UserDefaults = .standard, sleep: @escaping AIRunner.Sleep = AIRunner.realSleep) {
        service = services.ai
        own = OwnAIClient(transport: services.aiTransport)
        keys = services.aiKeys
        self.defaults = defaults
        self.sleep = sleep
    }

    private static func permissionKey(_ user: UUID) -> String { "stm.ia.permiso.\(user.uuidString)" }
    private static func chosenKey(_ user: UUID) -> String { "stm.ia.clave.\(user.uuidString)" }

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
            chosen = defaults.string(forKey: Self.chosenKey(user)).flatMap(Source.init(rawValue:))
        }
        Task { await loadStatus() }
    }

    /// Al cerrar sesión o borrar la cuenta: no queda la clave, ni los permisos, ni lo elegido.
    func signOut() {
        if let account {
            defaults.removeObject(forKey: Self.permissionKey(account))
            defaults.removeObject(forKey: Self.chosenKey(account))
        }
        keys.delete()
        forgetAccount()
    }

    /// La sesión ha caducado: se vuelve a entrar con la misma cuenta y lo suyo sigue ahí. Con otra, `open` borra la clave.
    func sessionEnded() { forgetAccount() }

    private func forgetAccount() {
        epoch += 1
        keyEpoch += 1
        account = nil
        status = nil
        statusFailed = false
        isLoadingStatus = false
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

    /// Nulo si no hay con qué pedir: sin clave propia y sin acceso, o sin saber si lo tiene.
    var source: Source? {
        if ownKey != nil { return chosen == .shared ? .shared : .own }
        return isAuthorized ? .shared : nil
    }

    /// No hay con qué pedir porque no se ha podido saber. No es «sin acceso».
    var isUnknown: Bool { source == nil && status == nil }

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
        guard account != nil else { return }
        let mine = epoch
        statusReading += 1
        let reading = statusReading
        isLoadingStatus = true
        let loaded = try? await service.sharedAIStatus()
        // Otra cuenta, u otra lectura más nueva.
        guard mine == epoch, reading == statusReading else { return }
        isLoadingStatus = false
        statusFailed = loaded == nil
        if let loaded { status = loaded }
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
        guard keys.save(stored) else { return .notStored }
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
        keys.delete()
        keyEpoch += 1
        ownKey = nil
        ownPermission = false
        accountNotice = nil
        chosen = nil
        if let account { defaults.removeObject(forKey: Self.chosenKey(account)) }
    }

    // MARK: Pedir

    /// Pide `request` sobre `rows` con `source`. Nulo si entretanto ha cambiado la cuenta o la clave con la que se pidió.
    func ask(_ request: String, rows: [CSVImportRow], currency: String, with source: Source,
             progress: @escaping AIRunner.Progress) async -> AIOutcome? {
        let mine = epoch
        switch source {
        case .shared:
            // Se sabe que ya no tiene acceso: las filas no salen para nada.
            if let status, !status.isAuthorized {
                return AIOutcome(answer: nil, problem: .shared(.notAuthorized), unseen: rows.filter { $0.draft != nil }.map(\.line))
            }
            let outcome = await SharedAIClient(service: service, sleep: sleep)
                .ask(request: request, rows: rows, currency: currency, progress: progress)
            guard mine == epoch else { return nil }
            // Lo que queda ha cambiado, y puede que el acceso también. No espera.
            Task { await loadStatus() }
            return outcome
        case .own:
            guard let stored = keys.load(), stored.account == account else {
                return AIOutcome(answer: nil, problem: .own(.invalidKey), unseen: rows.filter { $0.draft != nil }.map(\.line))
            }
            let key = keyEpoch
            let outcome = await own.ask(key: stored.key, request: request, rows: rows, currency: currency, progress: progress)
            guard mine == epoch, key == keyEpoch else { return nil }
            switch outcome.problem {
            case .own(.invalidKey): accountNotice = .keyRejected
            case .own(.noCredit): accountNotice = .noCredit
            case .own(.spendCap): accountNotice = .spendCap
            default: if outcome.answer != nil { accountNotice = nil }
            }
            return outcome
        }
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
        guard let before = panel?.isActive, before != active else { return true }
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
        /// Hay propuesta, y estas filas no se han podido mirar.
        case partial(unseen: Int)
    }

    var text = ""
    private(set) var phase = Phase.idle
    var review = AIReviewState()
    /// «Pedir otra cosa»: vuelve la caja encima de la propuesta.
    var isAskingAgain = false

    @ObservationIgnored private var task: Task<Void, Never>?
    /// Cambia con cada petición, archivo o cierre: una respuesta de antes no pisa nada.
    @ObservationIgnored private var turn = 0
    /// Lo que se veía antes de pedir, para dejarlo igual si se corta.
    @ObservationIgnored private var before = Phase.idle

    var isThinking: Bool { if case .thinking = phase { true } else { false } }
    var canSend: Bool { !isThinking && !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    /// Pide lo escrito sobre `rows` (las que no se han quitado). `byHand` se mira al llegar la respuesta: lo marcado o quitado
    /// mientras pensaba tampoco entra en ningún pago.
    func ask(_ ai: AIModel, with source: AIModel.Source, rows: [CSVImportRow], existing: [RecurringSeries],
             byHand: @escaping @MainActor () -> Set<Int>) {
        let valid = rows.filter { $0.draft != nil }
        guard canSend, let currency = valid.first?.draft?.amount.currency else { return }
        turn += 1
        let mine = turn, request = text
        before = phase
        phase = .thinking(rows: valid.count, batch: 0, of: 1)
        task = Task { [weak self] in
            let outcome = await ai.ask(request, rows: valid, currency: currency, with: source) { [weak self] batch, total in
                await self?.advance(mine, rows: valid.count, batch: batch, of: total)
            }
            guard let self else { return }
            finish(mine, outcome, source: source) { self.review.apply($0, rows: valid, existing: existing, byHand: byHand()) }
        }
    }

    private func advance(_ mine: Int, rows: Int, batch: Int, of total: Int) {
        guard mine == turn, isThinking else { return }
        phase = .thinking(rows: rows, batch: batch, of: total)
    }

    /// `apply` pone la respuesta en la propuesta; falso si ninguna fila encaja.
    private func finish(_ mine: Int, _ outcome: AIOutcome?, source: AIModel.Source, apply: (AIAnswer) -> Bool) {
        guard mine == turn else { return }
        task = nil
        // Cortada antes de mirar nada, o con la clave de la persona: todo sigue como antes de pedirlo.
        guard let outcome, !(outcome.wasCancelled && (source == .own || outcome.answer == nil)) else { phase = before; return }
        guard let answer = outcome.answer else { phase = .failed(outcome.problem ?? .offline); return }
        if apply(answer) {
            isAskingAgain = false
            phase = outcome.unseen.isEmpty ? .idle : .partial(unseen: outcome.unseen.count)
        } else if !outcome.unseen.isEmpty {
            // Lo que no se ha podido mirar podría encajar: no se dice que no encaja nada.
            phase = outcome.problem.map(Phase.failed) ?? before
        } else {
            phase = answer.understood ? .noMatch : .notUnderstood
        }
    }

    /// «Cancelar»: corta la petición. Con la compartida, lo ya mirado se queda.
    func cancel() { task?.cancel() }

    /// Al importar o cerrar la pantalla: se corta y lo que llegue ya no cuenta.
    func stop() {
        turn += 1
        task?.cancel()
        task = nil
        if isThinking { phase = before }
    }

    /// Con otras filas (otro archivo, separador, columnas o cuenta), lo pedido ya no vale. Lo escrito se queda.
    func otherRows() {
        stop()
        phase = .idle
        review = AIReviewState()
        isAskingAgain = false
    }

    /// Tras poner la clave o elegir otra: el aviso era de la de antes.
    func forgetFailure() {
        if case .failed = phase { phase = .idle }
    }

    func undoAll(_ rows: inout CSVRowReview) {
        review.undoAll(&rows)
        phase = .idle
    }
}
