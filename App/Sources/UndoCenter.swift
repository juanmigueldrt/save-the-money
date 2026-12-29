import Foundation
import Observation
import STMCore
import STMData

/// Lo que se iba a deshacer ya no es lo que se guardó: no se toca (docs/decisiones/deshacer.md, regla 2).
struct UndoChanged: Error {}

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
        case other
    }

    /// Lo hecho: qué dice el aviso y cómo se deshace, si se puede.
    private final class Done {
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

    private var done: Done?
    private(set) var failure: Failure?
    /// Lo que se está deshaciendo, aunque mientras tanto se guarde otra cosa.
    private var running: Done?

    /// Mientras se deshace no se puede volver a tocar (regla 8).
    var isBusy: Bool { running != nil }
    var hasNotice: Bool { done != nil || failure != nil }
    /// Lo que dice el aviso de lo hecho; nulo si ya no hay nada que deshacer.
    var text: String? { done?.text }
    /// Falso: el aviso solo cuenta lo hecho.
    var canUndo: Bool { done?.undo != nil }
    /// Lo último no se pudo hacer, y el aviso ofrece repetirlo.
    var isPending: Bool { done?.isPending == true }
    /// Cambia con cada guardado, para que su aviso dure lo suyo.
    var signal: ObjectIdentifier? { done.map(ObjectIdentifier.init) }

    /// El viaje del dinero de lo último. Se pone después de guardar.
    var trip: MoneyTrip? {
        get { done?.trip }
        set { done?.trip = newValue }
    }

    /// Un guardado nuevo sustituye al anterior: solo se deshace lo último (regla 7).
    func offer(_ text: String, undo: @escaping @MainActor () async throws -> Void) {
        failure = nil
        done = Done(text: text, undo: undo)
    }

    /// No se ha podido hacer, por la conexión: `text` dice cómo queda y «Reintentar» llama a `retry`. No se va solo.
    func offerRetry(_ text: String, retry: @escaping @MainActor () async throws -> Void) {
        failure = nil
        done = Done(text: text, undo: retry, isPending: true)
    }

    /// No se ha podido hacer, y repetirlo no lo arregla.
    func cannot(_ reason: String) {
        done = nil
        failure = .cannot(reason)
    }

    /// Lo hecho, sin «Deshacer». También sustituye a lo anterior.
    func notify(_ text: String) {
        failure = nil
        done = Done(text: text, undo: nil)
    }

    func forget() {
        done = nil
        failure = nil
    }

    /// Deshace lo último. Termina aunque se salga de la pantalla; si no se puede, `failure` dice por qué. true si lo ha deshecho.
    @discardableResult
    func undo() async -> Bool {
        guard let current = done, let undo = current.undo, !isBusy else { return false }
        running = current
        let result: Failure?
        do {
            try await undo()
            result = nil
        } catch is UndoChanged {
            result = .changed
        } catch AppError.movementChanged {
            result = .changed
        } catch AppError.invalidInput(let reason) {
            result = .cannot(reason)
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
            case .offline, .other: break
            }
        } else {
            switch result {
            case nil, .changed, .cannot: done = nil
            case .offline, .other: break
            }
            failure = result
        }
        return result == nil
    }

    static let changedText = String(localized: "No se ha deshecho: ha cambiado desde entonces.")

    /// Lo que dice el aviso ahora, con su botón, o nulo si no hay aviso.
    var notice: (text: String, action: String?, isError: Bool, stays: Bool)? {
        switch failure {
        case .changed: return (Self.changedText, nil, true, false)
        case .cannot(let reason): return (reason, nil, true, false)
        case .offline: return (String(localized: "No se ha deshecho. Revisa la conexión."), String(localized: "Reintentar"), true, true)
        case .other: return (String(localized: "No se ha deshecho. Inténtalo de nuevo."), String(localized: "Reintentar"), true, true)
        case nil:
            guard let done else { return nil }
            if done.isPending { return (done.text, String(localized: "Reintentar"), true, true) }
            return (done.text, done.undo == nil ? nil : String(localized: "Deshacer"), false, false)
        }
    }
}

extension UndoCenter {
    /// Cambia el estado de algo que ya estaba con `save` y deja «Deshacer» preparado: `revert` escribe el de antes sobre la
    /// versión guardada. `read` da lo que hay cargado, que tras un fallo es lo del servidor, y `asBefore` dice si ya está como
    /// antes. Si el servidor rechaza la versión y lo cargado sigue igual, no se sabe qué hay: es un fallo de conexión (regla 6).
    func change<T>(_ text: String, save: () async throws -> T, read: @escaping @MainActor () -> T?,
                   asBefore: @escaping (T) -> Bool, version: @escaping (T) -> String?,
                   revert: @escaping @MainActor (T) async throws -> Void) async throws {
        let saved = try await save()
        offer(text) {
            do {
                try await revert(saved)
            } catch {
                let now = read()
                switch UndoStep.changed(saved: version(saved), exists: now != nil, now: now.flatMap(version),
                                        asBefore: now.map(asBefore) ?? false) {
                case .done: return
                case .changed: throw UndoChanged()
                case .undo: throw (error as? AppError) == .movementChanged ? AppError.network : error
                }
            }
        }
    }
}
