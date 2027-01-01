import Foundation

/// La clave de Anthropic de una persona en este dispositivo (ORC-518). Su descripción no la lleva: no puede acabar en un registro.
public struct StoredAIKey: Codable, Hashable, Sendable, CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    public var key: String
    /// De quién es: en otra cuenta del mismo dispositivo no vale.
    public var account: UUID
    /// El día en que Anthropic la aceptó, en ISO.
    public var checkedOn: String
    /// Ya ha dicho que sí a enviar las filas a Anthropic con ella. El permiso de la compartida es otro.
    public var hasPermission: Bool

    public init(key: String, account: UUID, checkedOn: CalendarDay, hasPermission: Bool = false) {
        self.key = key
        self.account = account
        self.checkedOn = checkedOn.iso
        self.hasPermission = hasPermission
    }

    /// Cómo termina: es lo único que se vuelve a enseñar.
    public var ending: String { String(key.suffix(4)) }
    public var checkedDay: CalendarDay? { CalendarDay(iso: checkedOn) }

    public var description: String { "StoredAIKey" }
    public var debugDescription: String { description }
    public var customMirror: Mirror { Mirror(self, children: [:]) }
}

/// Dónde se guarda. En la app, el Llavero; en modo demo y en las pruebas, la memoria.
public protocol AIKeyStore: AnyObject, Sendable {
    func load() -> StoredAIKey?
    /// False si no se ha podido guardar: entonces no queda nada guardado de la nueva.
    func save(_ key: StoredAIKey) -> Bool
    func delete()
}

public final class MemoryAIKeyStore: AIKeyStore, @unchecked Sendable {
    private let lock = NSLock()
    private var stored: StoredAIKey?

    public init(_ stored: StoredAIKey? = nil) { self.stored = stored }

    public func load() -> StoredAIKey? { lock.withLock { stored } }
    public func save(_ key: StoredAIKey) -> Bool {
        lock.withLock { stored = key }
        return true
    }
    public func delete() { lock.withLock { stored = nil } }
}
