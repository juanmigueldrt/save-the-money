import Foundation
import Observation
import STMCore
import STMUI

/// Lo que el dispositivo recuerda de la pareja de colores, para abrir sin ver otra un instante y para guardar sin conexión.
@MainActor
protocol ColorPairStore: AnyObject {
    /// La que se veía con sesión al cerrar la app; nil si se salió de la cuenta.
    var atLaunch: ColorPair? { get set }
    /// La última que se supo de esa cuenta.
    func last(_ user: UUID) -> ColorPair?
    func remember(_ user: UUID, _ pair: ColorPair)
    /// Si esa cuenta la cambió en este dispositivo y aún no ha llegado al servidor.
    func isPending(_ user: UUID) -> Bool
    func setPending(_ user: UUID, _ pending: Bool)
    /// Al borrar la cuenta: no queda nada de ella.
    func forget(_ user: UUID)
}

/// `ColorPairStore` en las preferencias del dispositivo.
final class DefaultsColorPairStore: ColorPairStore {
    private let defaults: UserDefaults
    private static let atLaunchKey = "stm.colors.atLaunch"

    init(defaults: UserDefaults = .standard) { self.defaults = defaults }

    private static func lastKey(_ user: UUID) -> String { "stm.colors.\(user.uuidString)" }
    private static func pendingKey(_ user: UUID) -> String { "stm.colors.pending.\(user.uuidString)" }

    var atLaunch: ColorPair? {
        get { defaults.string(forKey: Self.atLaunchKey).map { ColorPair(storedKey: $0) } }
        set { defaults.set(newValue?.rawValue, forKey: Self.atLaunchKey) }
    }

    func last(_ user: UUID) -> ColorPair? { defaults.string(forKey: Self.lastKey(user)).map { ColorPair(storedKey: $0) } }
    func remember(_ user: UUID, _ pair: ColorPair) { defaults.set(pair.rawValue, forKey: Self.lastKey(user)) }
    func isPending(_ user: UUID) -> Bool { defaults.bool(forKey: Self.pendingKey(user)) }
    func setPending(_ user: UUID, _ pending: Bool) { defaults.set(pending, forKey: Self.pendingKey(user)) }

    func forget(_ user: UUID) {
        defaults.removeObject(forKey: Self.lastKey(user))
        defaults.removeObject(forKey: Self.pendingKey(user))
    }
}

/// `ColorPairStore` que se pierde al cerrar: modo demo, capturas y pruebas.
final class MemoryColorPairStore: ColorPairStore {
    var atLaunch: ColorPair?
    private var lasts: [UUID: ColorPair] = [:]
    private var pendings: Set<UUID> = []

    func last(_ user: UUID) -> ColorPair? { lasts[user] }
    func remember(_ user: UUID, _ pair: ColorPair) { lasts[user] = pair }
    func isPending(_ user: UUID) -> Bool { pendings.contains(user) }
    func setPending(_ user: UUID, _ pending: Bool) { if pending { pendings.insert(user) } else { pendings.remove(user) } }

    func forget(_ user: UUID) {
        lasts[user] = nil
        pendings.remove(user)
    }
}

/// La pareja de colores de quien tiene la sesión (ORC-529). Se guarda en su cuenta, como el tema, así sale igual en el
/// móvil y en el Mac. Sin sesión, «Original». Cambia la app entera al momento (`PaletteChoice`); sin conexión se queda en
/// este dispositivo y sube al volver, y si hay dos cambios vale el último. Las reglas están en la página «Móvil · Colores»
/// del diseño; es el espejo de `ColoresModel` de Android.
///
/// Lee y escribe en tareas propias, no en las de ninguna pantalla: un guardado termina aunque se salga de ella, y nadie
/// espera por los colores.
@Observable
@MainActor
final class ColorsModel {
    /// La que pinta la app. Al abrir, la que se veía antes de cerrar, para no enseñar otra hasta que llegue la de la cuenta.
    private(set) var pair: ColorPair
    /// El último cambio no ha llegado al servidor: se ve aquí y se guarda al volver.
    private(set) var unsaved = false
    /// El servidor no aceptó el último cambio y volvió la de antes. Lo enseña la pantalla y lo borra con `forgetRejection`.
    private(set) var rejection: AppError?

    @ObservationIgnored private let service: any ColorPairService
    @ObservationIgnored private let store: any ColorPairStore
    @ObservationIgnored private var user: UUID?
    /// La que tiene el servidor de esta cuenta, si se sabe: la que vuelve si rechaza un cambio.
    @ObservationIgnored private var confirmed: ColorPair?
    /// Los cambios de cada cuenta: suben con cada elección. Una lectura que empezó antes de un cambio ya no pinta.
    @ObservationIgnored private var changes: [UUID: Int] = [:]
    @ObservationIgnored private var reading: (id: UUID, task: Task<Void, Never>)?
    /// Una escritura por cuenta: la que sigue en marcha de otra cuenta no frena a la de quien entra.
    @ObservationIgnored private var writes: [UUID: Task<Void, Never>] = [:]

    init(service: any ColorPairService, store: any ColorPairStore) {
        self.service = service
        self.store = store
        pair = store.atLaunch ?? .original
        PaletteChoice.shared.pair = pair
    }

    private func changeCount(_ user: UUID) -> Int { changes[user] ?? 0 }

    private func paint(_ who: UUID, _ new: ColorPair) {
        store.remember(who, new)
        guard user == who else { return }
        show(new)
        store.atLaunch = new
    }

    private func show(_ new: ColorPair) {
        pair = new
        PaletteChoice.shared.pair = new
    }

    /// Al cargar el perfil de `user` y al volver a la app: trae la de la cuenta, que puede haber cambiado en otro
    /// dispositivo. Si esta cuenta cambió la suya aquí sin guardarla, la sube en su lugar: es la última. No espera ni lanza.
    func load(_ user: UUID) {
        if user != self.user {
            self.user = user
            confirmed = nil
            rejection = nil
            reading?.task.cancel()
            reading = nil
            // Otra cuenta en el mismo dispositivo: la suya, no la de la anterior.
            paint(user, store.last(user) ?? .original)
        }
        unsaved = store.isPending(user)
        if unsaved { upload(user) } else { read(user) }
    }

    private func read(_ user: UUID) {
        guard reading == nil else { return }
        let since = changeCount(user), id = UUID(), service = service
        let task = Task { [self] in
            // Sin red (o cualquier otro fallo al leer): se queda la última que se supo de esta cuenta.
            let stored = try? await service.colorPair()
            guard reading?.id == id else { return }
            reading = nil
            guard let stored, self.user == user, changeCount(user) == since, !store.isPending(user) else { return }
            let inAccount: ColorPair = if case .value(let key) = stored { ColorPair(storedKey: key) } else { .original }
            confirmed = inAccount
            paint(user, inAccount)
        }
        reading = (id, task)
    }

    /// Al elegir una pareja: la app cambia ya, sin botón de guardar, y se sube por detrás. No espera.
    func choose(_ new: ColorPair) {
        guard let user, new != pair else { return }
        changes[user] = changeCount(user) + 1
        rejection = nil
        paint(user, new)
        store.setPending(user, true)
        upload(user)
    }

    /// Al saber que vuelve a haber conexión (una carga de datos ha salido bien): sube lo pendiente, sin esperar a volver a la
    /// app. No lee la de la cuenta: eso lo hace `load`. No espera.
    func retryPending() {
        guard let user, store.isPending(user) else { return }
        unsaved = true
        upload(user)
    }

    func forgetRejection() { rejection = nil }

    /// Sube lo pendiente de `who`, de una escritura en una: si ya hay una en marcha, al acabar sube lo último elegido. Si no
    /// llega (sin red, un fallo pasajero), sigue pendiente para el próximo `load`. Si el servidor no lo va a aceptar nunca, se
    /// olvida y vuelve la de antes.
    private func upload(_ who: UUID) {
        guard writes[who] == nil else { return }
        let service = service
        writes[who] = Task { [self] in
            defer { writes[who] = nil }
            // Rechazado sin saber qué tiene la cuenta: se pregunta al acabar.
            var reread = false
            // Solo con su sesión: con otra cuenta dentro, se escribiría en la fila de esa. Lo que falte sube cuando vuelva.
            while user == who && store.isPending(who) {
                let sending = store.last(who) ?? .original
                let since = changeCount(who)
                var failure: AppError?
                do {
                    try await service.setColorPair(sending.rawValue)
                } catch {
                    failure = error as? AppError ?? .unknown("")
                }
                let here = user == who
                if let failure {
                    guard failure.isPermanentRejection else {
                        if here { unsaved = true }
                        return
                    }
                    if changeCount(who) == since {
                        paint(who, (here ? confirmed : nil) ?? .original)
                        if here { rejection = failure }
                        reread = here && confirmed == nil
                    }
                } else if here {
                    confirmed = sending
                }
                // Mientras subía se eligió otra: se sube esa. Si no, ya no queda nada, aunque entretanto haya entrado otra cuenta.
                if changeCount(who) == since { store.setPending(who, false) }
            }
            guard user == who else { return }
            unsaved = false
            if reread {
                writes[who] = nil
                read(who)
            }
        }
    }

    /// Al salir de la cuenta en este dispositivo: sin sesión, «Original». Lo de cada cuenta se recuerda para cuando vuelva.
    func signedOut() {
        user = nil
        confirmed = nil
        reading?.task.cancel()
        reading = nil
        show(.original)
        unsaved = false
        rejection = nil
        store.atLaunch = nil
    }

    /// Al borrar la cuenta: no queda nada suyo en el dispositivo.
    func forget(_ user: UUID) {
        store.forget(user)
        // Si ya hay otra cuenta dentro, los colores de ahora son los suyos.
        if self.user == nil || self.user == user { signedOut() }
    }

    /// Para las pruebas: espera a que acaben la lectura y las escrituras en marcha.
    func waitForIdle() async {
        while reading != nil || !writes.isEmpty {
            await reading?.task.value
            for write in Array(writes.values) { await write.value }
        }
    }
}
