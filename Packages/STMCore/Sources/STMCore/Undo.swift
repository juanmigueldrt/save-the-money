/// Qué hacer con una fila al deshacer lo último que se ha guardado (docs/decisiones/deshacer.md, reglas 1 a 4): quitarla o
/// devolverla a como estaba, nada porque ya está, o parar porque ha cambiado. Las versiones (`updated_at`) se comparan como
/// texto, nunca como fecha. Los casos están en `testdata/vectors/undo.json`, compartidos con Android (`data/Undo.kt`).
public enum UndoStep: String, Sendable, Equatable {
    case undo, done, changed

    /// Una fila que creó el guardado con la versión `saved`. `exists` y `now` son lo que hay en el servidor.
    public static func created(saved: String?, exists: Bool, now: String?) -> UndoStep {
        guard exists else { return .done }
        return now == saved ? .undo : .changed
    }

    /// Una fila que ya estaba y a la que el guardado cambió el estado. `asBefore`: ya vuelve a estar como antes.
    public static func changed(saved: String?, exists: Bool, now: String?, asBefore: Bool) -> UndoStep {
        guard exists else { return .changed }
        if asBefore { return .done }
        return now == saved ? .undo : .changed
    }
}
