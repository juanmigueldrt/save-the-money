import Foundation
import Observation
import STMCore
import STMData

/// Lo que se iba a deshacer ya no es lo que se guardó: no se toca (docs/decisiones/deshacer.md, regla 2).
struct UndoChanged: Error {}

/// Parte ya se ha deshecho y lo demás ha cambiado entre la lectura y el borrado: no se puede repetir.
struct UndoPartial: Error {}

/// «Deshacer» de lo último que se ha guardado (docs/decisiones/deshacer.md). Es del hogar abierto y solo está en memoria: se
/// olvida al cerrar la app, al cerrar sesión y al cambiar de hogar. Como en Android (`ui/Deshacer.kt`).
@Observable
@MainActor
final class UndoCenter {
    /// Por qué no se ha deshecho.
    enum Failure: Equatable {
        /// Ha cambiado desde entonces: no se toca nada y no se puede repetir.
        case changed
        /// Sin conexión: el aviso no se va solo y «Reintentar» sigue por donde se quedó.
        case offline
        /// No se puede, y repetirlo no lo arregla: lo dice el texto.
        case cannot(String)
        /// Parte se ha deshecho y lo demás ha cambiado desde entonces: no se puede repetir.
        case partial
        case other
    }

    /// Lo hecho: qué dice el aviso y cómo se deshace, si se puede.
    private final class Done {
        /// Quién es: un `ObjectIdentifier` se puede repetir al soltar el objeto.
        let id = UUID()
        let text: String
        let undo: (@MainActor () async throws -> Void)?
        /// No se hizo, por la conexión: el botón es «Reintentar» y lo repite.
        let isPending: Bool
        /// El viaje que hizo el dinero al guardarlo: al deshacer va al revés.
        var trip: MoneyTrip?

        init(text: String, undo: (@MainActor () async throws -> Void)?, isPending: Bool = false) {
            self.text = text
            self.undo = undo
            self.isPending = isPending
        }
    }

    /// La sesión y el hogar de los que es: al cerrarse, ⌘Z deja de ser suyo.
    @ObservationIgnored private let gate: NoticeGate?
    /// El de la ventana, que puede durar más que la sesión.
    @ObservationIgnored private weak var manager: UndoManager?

    init(gate: NoticeGate? = nil) { self.gate = gate }

    private var done: Done?
    private(set) var failure: Failure?
    /// Un guardado que no ha salido: su error se ve encima del aviso de antes, sin quitarlo. Al cerrarse, vuelve el de antes.
    private var saveError: (id: UUID, text: String)?
    /// Lo que se está deshaciendo, aunque mientras tanto se guarde otra cosa.
    private var running: Done?

    /// Mientras se deshace no se puede volver a tocar (regla 8).
    var isBusy: Bool { running != nil }
    /// Hay algo hecho en el aviso (con «Deshacer» o sin él), no solo un error.
    var hasDone: Bool { done != nil }
    /// Lo que se ve ahora es el error de un guardado que no ha salido.
    var showsSaveError: Bool { saveError != nil }
    /// Lo que dice el aviso de lo hecho; nulo si ya no hay nada que deshacer.
    var text: String? { done?.text }
    /// Falso: el aviso solo cuenta lo hecho.
    var canUndo: Bool { done?.undo != nil }
    /// Lo último no se pudo hacer, y el aviso ofrece repetirlo.
    var isPending: Bool { done?.isPending == true }
    /// Cambia con cada guardado que sale bien; un error encima no lo cambia.
    var signal: UUID? { done?.id }
    /// Cambia con cada aviso que se ve, para que dure lo suyo: también al volver el de antes tras un error.
    var noticeId: UUID? { saveError?.id ?? done?.id }

    /// El viaje del dinero de lo último. Se pone después de guardar.
    var trip: MoneyTrip? {
        get { done?.trip }
        set { done?.trip = newValue }
    }

    /// Un guardado nuevo sustituye al anterior: solo se deshace lo último (regla 7).
    func offer(_ text: String, undo: @escaping @MainActor () async throws -> Void) {
        failure = nil
        saveError = nil
        done = Done(text: text, undo: undo)
    }

    /// No se ha podido hacer, por la conexión: `text` dice cómo queda y «Reintentar» llama a `retry`. No se va solo.
    func offerRetry(_ text: String, retry: @escaping @MainActor () async throws -> Void) {
        failure = nil
        saveError = nil
        done = Done(text: text, undo: retry, isPending: true)
    }

    /// No se ha podido deshacer, y repetirlo no lo arregla: ya no queda nada que deshacer.
    func cannot(_ reason: String) {
        done = nil
        saveError = nil
        failure = .cannot(reason)
    }

    /// Un guardado no ha salido: se ve su error, pero lo de antes sigue (solo un guardado que sale bien lo sustituye, regla 7).
    func failed(_ text: String) {
        saveError = (UUID(), text)
    }

    /// Se cierra el aviso, a mano o porque se acaba su tiempo. Si era el error de un guardado, vuelve el de antes.
    func close() {
        if saveError != nil { saveError = nil } else { forget() }
    }

    /// Lo hecho, sin «Deshacer». También sustituye a lo anterior.
    func notify(_ text: String) {
        failure = nil
        saveError = nil
        done = Done(text: text, undo: nil)
    }

    func forget() {
        done = nil
        failure = nil
        saveError = nil
    }

    /// En Mac, mientras se escribe en un campo de texto ⌘Z es de lo escrito, también cuando ya no queda nada que borrar.
    @ObservationIgnored private var isEditingText = false

    /// En Mac, ⌘Z deshace lo último, como el botón del aviso: `perform` es lo que hace ese botón. Sin nada que deshacer, ⌘Z
    /// vuelve a ser de lo demás. Se llama cada vez que cambia el aviso.
    func register(on manager: UndoManager?, perform: @escaping @MainActor () -> Void) {
        manager?.removeAllActions(withTarget: self)
        guard gate?.isOpen != false else { return }
        if let manager, manager !== self.manager {
            self.manager = manager
            gate?.whenClosed { [weak manager, weak self] in
                if let self { manager?.removeAllActions(withTarget: self) }
            }
        }
        guard canUndo, !isPending, !isEditingText, let text else { return }
        manager?.registerUndo(withTarget: self) { _ in MainActor.assumeIsolated { perform() } }
        manager?.setActionName(text)
    }

    /// Se empieza o se deja de escribir en un campo de texto: mientras tanto ⌘Z no deshace lo guardado, que si no, borrado lo
    /// escrito, el siguiente ⌘Z quitaba el gasto sin querer.
    func editingText(_ editing: Bool, on manager: UndoManager?, perform: @escaping @MainActor () -> Void) {
        isEditingText = editing
        register(on: manager, perform: perform)
    }

    /// Deshace lo último. Termina aunque se salga de la pantalla; si no se puede, `failure` dice por qué. true si lo ha deshecho.
    @discardableResult
    func undo() async -> Bool {
        guard let current = done, let undo = current.undo, !isBusy else { return false }
        running = current
        saveError = nil
        let result: Failure?
        do {
            try await undo()
            result = nil
        } catch is UndoChanged {
            result = .changed
        } catch is UndoPartial {
            result = .partial
        } catch AppError.movementChanged {
            result = .changed
        } catch AppError.invalidInput(let reason) {
            result = .cannot(reason)
        } catch AppError.validation(let issue) {
            // Como una venta posterior que necesita la compra (STM03): repetirlo no lo arregla.
            result = .cannot(issue.text)
        } catch AppError.notSignedIn {
            result = .cannot(AppError.notSignedIn.text ?? "")
        } catch AppError.network {
            result = .offline
        } catch is AppError {
            result = .other
        } catch {
            ErrorLog.record(error, in: "UndoCenter.undo")
            result = .other
        }
        running = nil
        // Si mientras tanto se ha guardado otra cosa, el aviso ya es de esa.
        guard done === current else { return result == nil }
        if current.isPending {
            // Sin conexión sigue el mismo aviso; lo demás ya no es de algo que se repita.
            switch result {
            case nil: done = nil
            case .changed: cannot(Self.changedText)
            case .cannot(let reason): cannot(reason)
            case .partial: cannot(Self.partialText)
            case .offline, .other: break
            }
        } else {
            switch result {
            case nil, .changed, .cannot, .partial: done = nil
            case .offline, .other: break
            }
            failure = result
        }
        return result == nil
    }

    static let changedText = String(localized: "No se ha deshecho: ha cambiado desde entonces.")
    static let partialText = String(localized: "Se ha deshecho solo una parte: algo ha cambiado desde entonces.")

    /// Lo que dice el aviso: su texto y su botón, si lo tiene. `stays`: no se va solo.
    struct Notice: Equatable {
        var text: String
        var action: String?
        var isError = false
        var stays = false
    }

    /// El aviso de ahora, o nulo si no hay.
    var notice: Notice? {
        let retry = String(localized: "Reintentar")
        if let saveError { return Notice(text: saveError.text, isError: true) }
        switch failure {
        case .changed: return Notice(text: Self.changedText, isError: true)
        case .cannot(let reason): return Notice(text: reason, isError: true)
        case .partial: return Notice(text: Self.partialText, isError: true)
        case .offline: return Notice(text: String(localized: "No se ha deshecho. Revisa la conexión."), action: retry, isError: true, stays: true)
        case .other: return Notice(text: String(localized: "No se ha deshecho. Inténtalo de nuevo."), action: retry, isError: true, stays: true)
        case nil:
            guard let done else { return nil }
            if done.isPending { return Notice(text: done.text, action: retry, isError: true, stays: true) }
            return Notice(text: done.text, action: done.undo == nil ? nil : String(localized: "Deshacer"))
        }
    }
}

/// Una fila con versión (`updated_at`, como texto).
protocol Versioned {
    var updatedAt: String? { get }
}

extension SavingsCircle: Versioned {}
extension Loan: Versioned {}

extension UndoCenter {
    /// Cambia el estado de algo que ya estaba con `save` y deja «Deshacer» preparado: `revert` escribe el de antes sobre la
    /// versión guardada. `read` da lo que hay cargado, que tras un fallo es lo del servidor, y `asBefore` dice si ya está como
    /// antes. Si el servidor rechaza la versión y lo cargado sigue igual, no se sabe qué hay: es un fallo de conexión (regla 6).
    func change<T: Versioned>(_ text: String, save: () async throws -> T, read: @escaping @MainActor () -> T?,
                              asBefore: @escaping (T) -> Bool, revert: @escaping @MainActor (T) async throws -> Void) async throws {
        let saved = try await save()
        offer(text) {
            do {
                try await revert(saved)
            } catch {
                let now = read()
                switch UndoStep.changed(saved: saved.updatedAt, exists: now != nil, now: now?.updatedAt,
                                        asBefore: now.map(asBefore) ?? false) {
                case .done: return
                case .changed: throw UndoChanged()
                case .undo: throw (error as? AppError) == .movementChanged ? AppError.network : error
                }
            }
        }
    }
}

/// Lo que se archiva y se recupera con «Deshacer» (docs/decisiones/deshacer.md): archivar no borra nada, así que deshacerlo solo
/// vuelve `archivedAt` a como estaba.
protocol Archiving: Versioned {
    var archivedAt: Date? { get set }
}

extension Account: Archiving {}
extension RecurringSeries: Archiving {}
extension Goal: Archiving {}
extension SavingsCircle: Archiving {}
extension Holding: Archiving {}

extension UndoCenter {
    /// Archiva (`archived`) o recupera `item` con `save`, que devuelve lo guardado o nil si falla, y deja «Deshacer» preparado
    /// sobre la versión que dejó el guardado. Si otro dispositivo ya lo dejó como estaba, está deshecho. Nil si no se ha guardado.
    func archive<T: Archiving>(_ item: T, _ archived: Bool, text: String, save: @escaping @MainActor (T) async -> T?,
                               read: @escaping @MainActor () -> T?) async -> T? {
        let before = item.archivedAt
        var changed = item
        changed.archivedAt = archived ? Date() : nil
        var result: T?
        try? await change(text, save: {
            guard let saved = await save(changed) else { throw CancellationError() }
            result = saved
            return saved
        }, read: read, asBefore: { ($0.archivedAt != nil) == (before != nil) }, revert: { saved in
            var back = saved
            back.archivedAt = before
            // Si el servidor rechaza la versión, el modelo recarga y `read` lo dice.
            guard await save(back) != nil else { throw AppError.network }
        })
        return result
    }
}
