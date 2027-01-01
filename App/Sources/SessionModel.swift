import Foundation
import Observation
#if os(macOS)
import AppKit
#endif
import STMCore

/// Estado de la sesión: quién ha entrado y en qué hogar está.
@Observable
@MainActor
final class SessionModel {
    enum State: Equatable {
        case loading
        case signedOut
        /// Hay sesión guardada pero no se ha podido cargar (sin red o fallo del servidor); el texto es el aviso.
        case offline(String)
        case needsHousehold(Profile)
        case ready(Profile, Household)
    }

    private(set) var state: State = .loading {
        didSet {
            if state == .signedOut { sessionUser = nil }
            updateModels()
        }
    }
    /// Los modelos del hogar abierto. Se crean una vez al entrar en él y siguen mientras esté abierto
    /// (refrescar, cambiar el tema o el nombre no los rehace); fuera de `.ready` no hay ninguno.
    /// Cambiar el día de inicio del mes sí los rehace: los periodos de presupuestos e informes son otros.
    private(set) var models: HouseholdModels? {
        didSet { if oldValue?.gate !== models?.gate { oldValue?.gate.close() } }
    }
    /// Los hogares de quien ha entrado, para elegir cuál abrir cuando hay más de uno.
    private(set) var households: [Household] = []
    /// Hogares de los que le han quitado y de los que aún puede exportar sus datos (ORC-56).
    private(set) var removedHouseholds: [RemovedHousehold] = []
    /// Código recibido por enlace o QR, pendiente de usar.
    var pendingInvite: InviteCode?
    /// Quién estaba dentro al abrir ese enlace; nil si nadie.
    private var inviteOwner: UUID?
    /// De quién es la sesión, también mientras se carga su perfil; nil si nadie ha entrado.
    private var sessionUser: UUID?
    /// Sube al acabar cada sesión: lo que llega tarde de una anterior se reconoce y se descarta.
    private var epoch = 0

    let services: AppServices
    /// Borra lo que queda en el dispositivo de la cuenta (avisos, preferencias, exportados).
    private let clearLocalData: @Sendable () async -> Void
    /// Quita sólo lo que se ve sin haber entrado (avisos y exportados): las preferencias esperan por si vuelve la misma cuenta.
    private let clearVisible: @Sendable () async -> Void
    /// Dónde se recuerda el hogar elegido en este dispositivo.
    private let defaults: UserDefaults

    /// La pareja de colores de quien tiene la sesión (ORC-529).
    let colors: ColorsModel
    /// La IA al importar: con qué clave se pide y lo que queda este mes (ORC-550).
    let ai: AIModel

    init(services: AppServices, clearLocalData: @escaping @Sendable () async -> Void = {},
         clearVisible: @escaping @Sendable () async -> Void = {}, defaults: UserDefaults = .standard, colorStore: (any ColorPairStore)? = nil) {
        self.services = services
        self.clearLocalData = clearLocalData
        self.clearVisible = clearVisible
        self.defaults = defaults
        // En modo demo las cuentas se pierden al cerrar: sus colores también.
        colors = ColorsModel(service: services.colors,
                             store: colorStore ?? (services.isDemo ? MemoryColorPairStore() : DefaultsColorPairStore(defaults: defaults)))
        ai = AIModel(services: services, defaults: defaults)
        #if os(macOS)
        // En Mac la ventana puede seguir activa horas y `scenePhase` no cambia al pasar a otra app y volver: el aviso de la app
        // sí llega cada vez.
        // shortcut: el observador no se quita; con `weak self` no hace nada al irse la sesión, que vive lo que la app.
        _ = NotificationCenter.default.addObserver(forName: NSApplication.didBecomeActiveNotification, object: nil,
                                                   queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.refreshColors() }
        }
        #endif
    }

    var isDemo: Bool { services.isDemo }

    private func updateModels() {
        guard case .ready(let profile, let household) = state else {
            models = nil
            return
        }
        if models?.householdId != household.id || models?.monthStartDay != household.monthStartDay {
            models = HouseholdModels(household: household, userId: profile.id, services: services)
            // Con conexión otra vez, lo pendiente de los colores sube ya: «Al volver la conexión se guardan en tu perfil».
            models?.finance.onLoaded = { [weak self] in self?.colors.retryPending() }
        }
    }

    /// Clave del hogar elegido por cada persona en este dispositivo.
    static func openHouseholdKey(_ userId: UUID) -> String { "stm.household.open.\(userId.uuidString)" }

    /// Tema elegido en el perfil; antes de entrar, el último que se usó en este dispositivo.
    var theme: AppTheme {
        switch state {
        case .ready(let profile, _), .needsHousehold(let profile): profile.theme
        case .loading, .signedOut, .offline: AppTheme(rawValue: UserDefaults.standard.string(forKey: Self.themeKey) ?? "") ?? .system
        }
    }

    static let themeKey = "lastTheme"

    /// De qué cuenta es lo guardado en este dispositivo: su id, o «» si no se sabe.
    static let ownerKey = "stm.account.owner"

    /// Guarda el tema en el perfil (se aplica en todos los dispositivos de esa persona).
    func setTheme(_ theme: AppTheme) async throws {
        guard case .ready(let profile, let household) = state else { return }
        let mine = epoch
        let updated = try await services.households.updateProfile(displayName: profile.displayName, theme: theme)
        guard mine == epoch else { return }
        UserDefaults.standard.set(updated.theme.rawValue, forKey: Self.themeKey)
        state = .ready(updated, household)
    }

    /// Al abrir la app y en «Reintentar».
    func start() async {
        try? await refresh()
    }

    /// Sólo `AppError.notSignedIn` (no hay sesión o el servidor la rechaza) lleva al login.
    /// Cualquier otro fallo no descarta la sesión guardada: se lanza para avisar y, si aún no
    /// había un hogar abierto, se pasa a «sin conexión» con reintento.
    func refresh() async throws {
        signOutError = nil
        let mine = epoch
        guard let userId = await services.auth.currentUserId() else {
            guard mine == epoch else { return }
            await sessionLost()
            state = .signedOut
            colors.signedOut()
            ai.sessionEnded()
            return
        }
        // Antes de pedir nada: sin conexión, lo de otra cuenta tampoco se queda.
        await claimDevice(for: userId)
        do {
            let profile = try await services.households.myProfile()
            let households = try await services.households.households()
            // Si falla (sin red, o un servidor que aún no tiene la función) no se bloquea la entrada: no se enseña la lista.
            let removed = (try? await services.households.removedHouseholds()) ?? []
            guard mine == epoch else { return }
            self.households = households
            removedHouseholds = removed
            let chosen = defaults.string(forKey: Self.openHouseholdKey(profile.id)).flatMap(UUID.init(uuidString:))
            if let home = households.first(where: { $0.id == chosen })
                ?? households.first(where: { $0.id == profile.defaultHouseholdId }) ?? households.first {
                state = .ready(profile, home)
            } else {
                state = .needsHousehold(profile)
            }
            // Después de enseñar la app, que ya sale con la última pareja de esta cuenta: la de la cuenta llega por detrás,
            // sin que nadie espere. Lo pendiente sube ahora.
            colors.load(profile.id)
            ai.open(profile.id)
        } catch AppError.notSignedIn {
            guard mine == epoch else { return }
            await sessionLost()
            state = .signedOut
            colors.signedOut()
            ai.sessionEnded()
        } catch let cancelled as CancellationError {
            throw cancelled
        } catch {
            guard mine == epoch else { return }
            // Con un hogar ya abierto se queda donde estaba; quien llamó enseña el aviso.
            if case .ready = state { throw error }
            state = .offline(((error as? AppError) ?? .unknown("")).text ?? "")
            throw error
        }
    }

    /// Nada de lo que llegue tarde de esta sesión vale ya: ni cargas, ni cambios, ni avisos.
    private func closeSession() {
        epoch += 1
        models?.gate.close()
    }

    /// No hay sesión, o el servidor la ha rechazado. Las preferencias se quedan por si vuelve la misma cuenta; `claimDevice` las
    /// borra si entra otra.
    private func sessionLost() async {
        closeSession()
        // Guardado por una versión que no apuntaba de quién era: ya no hay forma de saberlo.
        if defaults.string(forKey: Self.ownerKey) == nil { defaults.set("", forKey: Self.ownerKey) }
        await clearVisible()
        households = []
        removedHouseholds = []
    }

    /// Apunta que lo guardado en este dispositivo es de `user` y, si era de otra cuenta, lo borra antes. Sin apuntar y con la
    /// sesión abierta (la primera vez con esta versión), es de quien está dentro, salvo que quede rastro de otra.
    private func claimDevice(for user: UUID) async {
        sessionUser = user
        if let inviteOwner, inviteOwner != user { pendingInvite = nil }
        inviteOwner = user
        let owner = defaults.string(forKey: Self.ownerKey)
        guard owner != user.uuidString else { return }
        if owner != nil || LocalAccountData.hasTraces(ofOthersThan: user, in: defaults) || ai.hasKey(ofOthersThan: user) {
            // Ya, y no al cargar el perfil: sin conexión, la clave de la otra seguiría en el Llavero.
            ai.signOut(owner.flatMap(UUID.init(uuidString:)))
            await clearLocalData()
        } else {
            // Las cachés pueden ser de otra y se vuelven a llenar solas.
            await LocalAccountData.clearCaches()
        }
        defaults.set(user.uuidString, forKey: Self.ownerKey)
    }

    func signIn(username: String, password: String) async throws {
        let user = try Username(username, forSignIn: true)
        _ = try await services.auth.signIn(username: user, password: password)
        try await refresh()
    }

    func signUp(_ form: SignUpForm) async throws {
        let user = try Username(form.username)
        _ = try await services.auth.signUp(username: user, password: form.password, displayName: form.trimmedDisplayName)
        try await refresh()
    }

    /// La sesión de este dispositivo sigue abierta; el servidor cierra las de los demás.
    func changePassword(_ form: ChangePasswordForm) async throws {
        if let issue = form.firstIssue { throw AppError.invalidInput(issue.message) }
        try await services.auth.changePassword(currentPassword: form.currentPassword, newPassword: form.newPassword)
    }

    /// Borra la cuenta en el servidor y, si ha ido bien, lo que queda de ella en este dispositivo.
    /// Si falla no se borra nada y la sesión sigue como estaba.
    func deleteAccount(currentPassword: String) async throws {
        let mine = epoch
        var userId: UUID?
        if case .ready(let profile, _) = state { userId = profile.id } else if case .needsHousehold(let profile) = state { userId = profile.id }
        do {
            try await services.auth.deleteAccount(currentPassword: currentPassword)
        } catch {
            // Pudo borrarse y perderse la respuesta; al reintentar, la contraseña tampoco valdría.
            guard (try? await services.auth.accountExists()) == false else { throw error }
            try? await services.auth.signOut()
        }
        if let userId {
            defaults.removeObject(forKey: Self.openHouseholdKey(userId))
            colors.forget(userId)
        }
        guard mine == epoch else {
            // Otra carga vio antes que ya no hay sesión y dejó las preferencias por si volvía. Si ya ha entrado otra cuenta, lo
            // de ahora es suyo.
            guard sessionUser == nil || sessionUser == userId else { return }
            defaults.set("", forKey: Self.ownerKey)
            ai.signOut(userId)
            await clearLocalData()
            return
        }
        closeSession()
        defaults.set("", forKey: Self.ownerKey)
        if userId == nil { colors.signedOut() }
        ai.signOut(userId)
        await clearLocalData()
        households = []
        removedHouseholds = []
        state = .signedOut
    }

    /// Si el cierre no llegó al servidor. Este dispositivo ya está desconectado; el aviso se ve en la pantalla de entrar.
    private(set) var signOutError: String?

    func signOut() async {
        closeSession()
        let mine = epoch
        // Desde ya: si esto se queda a medias, quien entre después lo borra.
        defaults.set("", forKey: Self.ownerKey)
        signOutError = nil
        ai.cut()
        // Sin conexión, el perfil puede no haberse cargado: `ai` no sabe de quién es lo que hay que borrar.
        let user = await services.auth.currentUserId()
        // Antes de esperar al servidor: si la app se cierra a medias, la clave no se queda en el Llavero.
        ai.signOut(user)
        do {
            try await services.auth.signOut()
        } catch {
            signOutError = String(localized: "No se ha podido cerrar la sesión en el servidor. ") + ((error as? AppError)?.text ?? "")
        }
        // Otra salida acabó antes y ya puede haber entrado otra cuenta: lo de ahora es suyo.
        guard mine == epoch else { return }
        // Se borra aunque el servidor no haya contestado: el dispositivo ya no es de esa cuenta.
        await clearLocalData()
        households = []
        removedHouseholds = []
        state = .signedOut
        colors.signedOut()
    }

    /// Al volver a la app: la pareja puede haber cambiado en otro dispositivo, y lo pendiente sube ahora. No espera.
    func refreshColors() {
        switch state {
        case .ready(let profile, _), .needsHousehold(let profile): colors.load(profile.id)
        case .loading, .signedOut, .offline: break
        }
    }

    func createHousehold(name: String) async throws {
        _ = try await services.households.createHousehold(name: name)
        try await refresh()
    }

    /// Tras unirse se abre el hogar nuevo; si ya tenía otro, sigue en los dos y puede volver a él con `open`.
    func join(_ code: InviteCode) async throws {
        let mine = epoch
        let joined = try await services.households.acceptInvite(code)
        guard mine == epoch else { return }
        pendingInvite = nil
        switch state {
        case .ready(let profile, _), .needsHousehold(let profile):
            defaults.set(joined.id.uuidString, forKey: Self.openHouseholdKey(profile.id))
        case .loading, .signedOut, .offline: break
        }
        try await refresh()
    }

    /// Abre otro de sus hogares y lo recuerda en este dispositivo. Los modelos son nuevos: nada del anterior se ve.
    func open(_ household: Household) {
        guard case .ready(let profile, let current) = state, current.id != household.id,
              let chosen = households.first(where: { $0.id == household.id }) else { return }
        defaults.set(chosen.id.uuidString, forKey: Self.openHouseholdKey(profile.id))
        state = .ready(profile, chosen)
    }

    /// Nombre visible: vacío vuelve al nombre de usuario; como al crear la cuenta, como mucho 60 caracteres.
    func setDisplayName(_ name: String) async throws {
        guard case .ready(let profile, let household) = state else { return }
        let mine = epoch
        let updated = try await services.households.updateProfile(
            displayName: SignUpForm(displayName: name).trimmedDisplayName, theme: profile.theme)
        if mine == epoch, case .ready(_, let current) = state, current.id == household.id { state = .ready(updated, current) }
    }

    /// Sólo el dueño. No cambia ningún dato guardado: los modelos se rehacen y todo se recalcula con los meses nuevos.
    func setMonthStartDay(_ day: Int) async throws {
        guard case .ready(_, let household) = state else { return }
        let updated = try await services.households.setMonthStartDay(household.id, to: day)
        if case .ready(let profile, let current) = state, current.id == updated.id {
            replaceHousehold(updated)
            state = .ready(profile, updated)
        }
    }

    private func replaceHousehold(_ updated: Household) {
        households = households.map { $0.id == updated.id ? updated : $0 }
    }

    func renameHousehold(_ household: Household, to name: String) async throws {
        let renamed = try await services.households.renameHousehold(household.id, to: name)
        if case .ready(let profile, let current) = state, current.id == renamed.id {
            replaceHousehold(renamed)
            state = .ready(profile, renamed)
        }
    }

    func handle(url: URL) {
        if let action = QuickAction(url: url) {
            QuickActionRouter.shared.open(action)
        } else if let code = InviteCode(url.absoluteString) {
            pendingInvite = code
            inviteOwner = sessionUser
        }
    }
}
