#if DEBUG
import Foundation
import STMCore
import SwiftUI

/// Solo en compilaciones de depuración y con el modo demo: la IA al importar contra un servidor simulado, para las pruebas que tocan
/// la pantalla (`IAUITests`). Datos inventados; no llama a nadie. Se activa con el entorno:
///
/// - `STM_IA_GUION`: lo que contesta a cada tanda, separado por «|»: `bien:1,2`, `error:limite_persona`, `http:502`, `espera`
///   (no contesta hasta que se corta, y entonces apunta «cortada»). Cuando se acaba, que ninguna fila encaja.
/// - `STM_IA_APUNTES`: archivo donde apunta, una por línea, cada llamada y las filas que lleva.
/// - `STM_IA_CLAVE`: hay una clave propia guardada, y elegida la compartida; con `propia`, elegida la propia.
/// - `STM_IA_DUENO`: quien entra es el dueño.
enum AIRehearsal {
    static var isActive: Bool { value("GUION") != nil }
    static func value(_ name: String) -> String? { ProcessInfo.processInfo.environment["STM_IA_" + name] }

    static func services() -> AppServices {
        var services = AppServices.demo()
        let server = RehearsalServer()
        services.ai = server
        services.aiTransport = server
        return services
    }

    @MainActor
    static func prepare(_ ai: AIModel) async {
        guard isActive, value("CLAVE") != nil else { return }
        _ = await ai.saveKey(["clave", "inventada", "k7Qm"].joined(separator: "-"))
        if value("CLAVE") != "propia" { ai.choose(.shared) }
    }

    /// 160 filas: dos tandas, de 150 y 10. La 1 y la 2 son un pago, y la 151 y la 152 otro.
    static var file: CSVLoadedFile {
        let rows = (1...160).map { line in
            let (name, amount) = switch line {
            case 1, 2: ("Musica inventada", "-9,99")
            case 151, 152: ("Academia inventada", "-24,99")
            // Sin cifras: las que solo cambian en un número van juntas en la misma tanda.
            default: ("Tienda" + String(line).map { String("abcdefghij"[String.Index(utf16Offset: $0.wholeNumberValue ?? 0, in: "abcdefghij")]) }.joined(),
                      "-\(line),50")
            }
            return "05/\(line % 2 == 0 ? 11 : 10)/2026;\(name);\(amount)"
        }
        let text = rows.joined(separator: "\n"), table = CSVTable.parse(text)
        return CSVLoadedFile(fileName: "inventado.csv", text: text, table: table,
                             mapping: CSVMapping(headerRow: nil, date: 0, description: 1, amount: .signed(2)), usedSavedFormat: false, savedAccount: nil)
    }
}

/// Las tres pantallas de la IA, a un toque.
struct AIRehearsalView: View {
    var body: some View {
        List {
            NavigationLink { CSVImportView(pushed: true, opening: AIRehearsal.file) } label: { Text(verbatim: "Ensayo: importar") }
            NavigationLink { AISettingsView() } label: { Text(verbatim: "Ensayo: ajustes") }
            NavigationLink { AIPanelView() } label: { Text(verbatim: "Ensayo: panel") }
        }
    }
}

/// La función `ia-importar`, el panel y Anthropic, de mentira: contestan lo que dice el guion y apuntan lo que reciben.
private actor RehearsalServer: SharedAIService, AITransport {
    private var script = (AIRehearsal.value("GUION") ?? "").split(separator: "|").map(String.init)
    private var isActive = true
    private let period = SharedAIPeriod(month: 12, renews: nil)
    private let person = UUID()
    private var hasPerson = true

    private func note(_ line: String) {
        guard let path = AIRehearsal.value("APUNTES") else { return }
        let before = (try? String(contentsOfFile: path, encoding: .utf8)) ?? ""
        try? (before + line + "\n").write(toFile: path, atomically: true, encoding: .utf8)
    }

    /// Los números de fila que lleva el cuerpo, sea el de la función o el de Anthropic.
    private func rows(in body: Data) -> [String] {
        (String(bytes: body, encoding: .utf8) ?? "").matches(of: /\\?"fila\\?":\s*(\d+)/).map { String($0.1) }
    }

    private func answer() async throws -> (status: Int, body: String) {
        let step = (script.isEmpty ? "bien:" : script.removeFirst()).split(separator: ":", omittingEmptySubsequences: false).map(String.init)
        switch step[0] {
        case "espera":
            do { try await Task.sleep(for: .seconds(600)) } catch { note("cortada") }
            throw CancellationError()
        case "error": return (400, #"{"error":{"codigo":"\#(step[1])"}}"#)
        case "http": return (Int(step[1]) ?? 500, "<html></html>")
        default:
            let picks = step[1].split(separator: ",").map { #"{"fila":\#($0),"tipo":"suscripcion","seguridad":"alta"}"# }
            return (200, #"{"entendida":true,"filas":[\#(picks.joined(separator: ","))],"descartadas":0}"#)
        }
    }

    func sendSharedAIBatch(_ body: Data) async throws -> AIHTTPReply {
        note("compartida " + rows(in: body).joined(separator: ","))
        let answer = try await answer()
        return AIHTTPReply(status: answer.status, body: Data(answer.body.utf8))
    }

    func send(key: String, body: Data) async throws -> AIHTTPReply {
        let rows = rows(in: body)
        // Comprobar la clave: la acepta.
        guard !rows.isEmpty else { return AIHTTPReply(status: 200, body: Data("{}".utf8)) }
        note("propia " + rows.joined(separator: ","))
        let answer = try await answer()
        guard answer.status == 200 else { return AIHTTPReply(status: answer.status, body: Data(answer.body.utf8)) }
        let message: [String: Any] = ["stop_reason": "end_turn", "content": [["type": "text", "text": answer.body]]]
        return AIHTTPReply(status: 200, body: try JSONSerialization.data(withJSONObject: message))
    }

    func renewSession() async throws { note("renovar") }

    func sharedAIStatus() async throws -> SharedAIStatus {
        SharedAIStatus(isAuthorized: true, isActive: isActive, isOwner: AIRehearsal.value("DUENO") != nil, limitCents: 2000, spentCents: 880,
                       leftCents: 1120, period: period)
    }

    func sharedAIPanel() async throws -> SharedAIPanel {
        SharedAIPanel(isActive: isActive, limitCents: 10_000, spentCents: 880, leftCents: 9120, period: period,
                      people: [SharedAIPerson(username: "marta", isOwner: true, spentCents: 0)]
                          + (hasPerson ? [SharedAIPerson(id: person, username: "ivan", limitCents: 2000, spentCents: 880)] : []))
    }

    func grantSharedAI(to username: String, limitCents: Int) async throws -> SharedAIGrant {
        SharedAIGrant(id: UUID(), username: username, name: nil)
    }

    func setSharedAILimit(_ person: UUID, limitCents: Int) async throws {}

    func revokeSharedAI(_ person: UUID) async throws {
        note("quitar")
        try await Task.sleep(for: .seconds(4))
        hasPerson = false
    }

    func setSharedAIActive(_ active: Bool) async throws -> Bool {
        note(active ? "encender" : "apagar")
        try await Task.sleep(for: .seconds(4))
        isActive = active
        return active
    }
}
#endif
