import SwiftUI
@testable import SaveTheMoney
import STMCore
import STMUI

/// La función `ia-importar` y el panel, de mentira: contestan lo que se les diga. Datos inventados.
actor ServidorIAFalso: SharedAIService {
    var estado: SharedAIStatus?
    var panel: SharedAIPanel?
    /// Lo que contesta a cada tanda, por orden; cuando se acaban, que ninguna fila encaja.
    var respuestas: [String]
    var falloAlCambiar: (any Error)?
    /// Las tandas esperan aquí hasta que se abre.
    var retenida = false
    /// Retenida, no se entera de que la han cortado.
    var sorda = false
    private(set) var tandas = 0
    /// De quién es la sesión y, por cada tanda, con cuál ha salido y qué filas lleva.
    var sesion = "ana"
    private(set) var sesiones: [String] = []
    private(set) var filas: [[Int]] = []
    private(set) var cambios: [String] = []
    private(set) var lecturas = 0

    init(estado: SharedAIStatus? = nil, panel: SharedAIPanel? = nil, respuestas: [String] = []) {
        self.estado = estado
        self.panel = panel
        self.respuestas = respuestas
    }

    func pon(estado: SharedAIStatus?) { self.estado = estado }
    func pon(panel: SharedAIPanel?) { self.panel = panel }
    func pon(falloAlCambiar: (any Error)?) { self.falloAlCambiar = falloAlCambiar }
    func retiene(_ si: Bool) { retenida = si }
    func pon(sorda: Bool) { self.sorda = sorda }
    func pon(sesion: String) { self.sesion = sesion }
    func pon(respuestas: [String]) { self.respuestas = respuestas }

    static func bien(_ filas: [Int], tipo: String = "suscripcion") -> String {
        let lista = filas.map { #"{"fila":\#($0),"tipo":"\#(tipo)","seguridad":"alta"}"# }.joined(separator: ",")
        return #"{"entendida":true,"filas":[\#(lista)],"descartadas":0,"queda_centimos":1120}"#
    }

    static func error(_ codigo: String, _ datos: String = "") -> String { #"{"error":{"codigo":"\#(codigo)"\#(datos)}}"# }

    func sharedAIStatus() async throws -> SharedAIStatus {
        lecturas += 1
        guard let estado else { throw AppError.network }
        return estado
    }

    func sendSharedAIBatch(_ body: Data) async throws -> AIHTTPReply {
        tandas += 1
        sesiones.append(sesion)
        let raiz = try? JSONSerialization.jsonObject(with: body) as? [String: Any]
        filas.append((raiz?["filas"] as? [[String: Any]])?.compactMap { $0["fila"] as? Int } ?? [])
        let texto = respuestas.isEmpty ? Self.bien([]) : respuestas.removeFirst()
        while retenida {
            if sorda { await Task.detached { try? await Task.sleep(for: .milliseconds(5)) }.value } else { try await Task.sleep(for: .milliseconds(5)) }
        }
        return AIHTTPReply(status: texto.contains("\"error\"") ? 400 : 200, body: Data(texto.utf8))
    }

    func renewSession() async throws {}

    func sharedAIPanel() async throws -> SharedAIPanel {
        guard let panel else { throw AppError.network }
        return panel
    }

    func grantSharedAI(to username: String, limitCents: Int) async throws -> SharedAIGrant {
        if let falloAlCambiar { throw falloAlCambiar }
        cambios.append("dar \(username) \(limitCents)")
        return SharedAIGrant(id: UUID(), username: username, name: "Lucía Inventada")
    }

    func setSharedAILimit(_ person: UUID, limitCents: Int) async throws {
        if let falloAlCambiar { throw falloAlCambiar }
        cambios.append("limite \(limitCents)")
    }

    func revokeSharedAI(_ person: UUID) async throws {
        if let falloAlCambiar { throw falloAlCambiar }
        cambios.append("quitar")
        while retenida { try await Task.sleep(for: .milliseconds(5)) }
    }

    func setSharedAIActive(_ active: Bool) async throws -> Bool {
        if let falloAlCambiar { throw falloAlCambiar }
        cambios.append("activa \(active)")
        while retenida { try await Task.sleep(for: .milliseconds(5)) }
        return active
    }
}

/// Anthropic de mentira para la clave propia.
actor AnthropicFalso: AITransport {
    var estado = 200
    var cuerpo = #"{"stop_reason":"end_turn","content":[{"type":"text","text":"{\"entendida\":true,\"filas\":[]}"}]}"#
    /// Las llamadas esperan aquí hasta que se abre.
    var retenida = false
    /// Solo espera la llamada con este número.
    var soloLa: Int?
    private(set) var llamadas = 0
    /// Lo que contesta a cada tanda, por orden, como lo daría el servidor; vacío, un 529. Cuando se acaban, `estado` y `cuerpo`.
    private var respuestas: [String] = []
    /// Las filas de cada llamada que lleva alguna: la que comprueba la clave no lleva.
    private(set) var filas: [[Int]] = []

    func retiene(_ si: Bool, soloLa: Int? = nil) {
        retenida = si
        self.soloLa = soloLa
    }
    func pon(estado: Int, cuerpo: String = "{}") {
        self.estado = estado
        self.cuerpo = cuerpo
    }

    func pon(respuestas: [String]) { self.respuestas = respuestas }

    func send(key: String, body: Data) async throws -> AIHTTPReply {
        llamadas += 1
        let numero = llamadas, lleva = (String(bytes: body, encoding: .utf8) ?? "").matches(of: /\\?"fila\\?":\s*(\d+)/).compactMap { Int($0.1) }
        if !lleva.isEmpty { filas.append(lleva) }
        while retenida, soloLa == nil || soloLa == numero { try await Task.sleep(for: .milliseconds(5)) }
        if !lleva.isEmpty, !respuestas.isEmpty {
            let texto = respuestas.removeFirst()
            guard !texto.isEmpty else { return AIHTTPReply(status: 529, body: Data("{}".utf8)) }
            return AIHTTPReply(status: 200, body: try JSONSerialization.data(withJSONObject: ["stop_reason": "end_turn", "content": [["type": "text", "text": texto]]] as [String: Any]))
        }
        return AIHTTPReply(status: estado, body: Data(cuerpo.utf8))
    }
}

extension AIModel {
    /// Lee el estado y espera también a la lectura que lanza `open`, que puede ser la última.
    func lee() async {
        await loadStatus()
        while isLoadingStatus { try? await Task.sleep(for: .milliseconds(2)) }
    }
}

/// Datos de las pantallas de la IA: los de las láminas, inventados.
enum IAMuestras {
    static let periodo = SharedAIPeriod(month: 12, renews: ISO8601DateFormatter().date(from: "2027-01-01T00:00:00Z"))
    static let conAcceso = SharedAIStatus(isAuthorized: true, isActive: true, limitCents: 2000, spentCents: 880, leftCents: 1120, period: periodo)
    static let dueno = SharedAIStatus(isAuthorized: true, isActive: true, isOwner: true, spentCents: 1260, leftCents: 6860, period: periodo)
    static let personas = [
        SharedAIPerson(username: "marta", isOwner: true, spentCents: 1260), SharedAIPerson(username: "ivan", limitCents: 2000, spentCents: 880),
        SharedAIPerson(username: "nora", name: "Nora", limitCents: 1000, spentCents: 1000, isAtLimit: true)
    ]
    static let panel = SharedAIPanel(isActive: true, limitCents: 10_000, spentCents: 3140, leftCents: 6860, period: periodo, people: personas)

    static func clave(_ cuenta: UUID, permiso: Bool = false) -> StoredAIKey {
        // Partida para que gitleaks no la tome por una de verdad.
        StoredAIKey(key: ["clave", "inventada", "k7Qm"].joined(separator: "-"), account: cuenta, checkedOn: CalendarDay(), hasPermission: permiso)
    }

    static func fila(_ linea: Int, _ dia: String, _ concepto: String, _ importe: Int) -> CSVImportRow {
        let importe = String(format: "%@%d,%02d", importe < 0 ? "-" : "", abs(importe) / 100, abs(importe) % 100)
        var fila = CSVImporter.rows(in: CSVTable(rows: [[dia, concepto, importe]], delimiter: ";"),
                                    mapping: CSVMapping(headerRow: nil, date: 0, description: 1, amount: .signed(2)), accountId: UUID())[0]
        fila.line = linea
        return fila
    }

    static var filas: [CSVImportRow] {
        [fila(1, "2026-10-05", "Musica inventada", -999), fila(2, "2026-11-05", "Musica inventada", -999), fila(3, "2026-12-05", "Musica inventada", -999),
         fila(4, "2026-12-15", "Devolución", 1990), fila(5, "2026-12-16", "Zapatillas", -5990), fila(6, "2026-12-17", "Academia", -2499),
         fila(7, "2026-12-18", "Supermercado", -6415)]
    }

    @MainActor
    static func servicios(_ servidor: ServidorIAFalso, _ anthropic: AnthropicFalso = AnthropicFalso(), llaves: MemoryAIKeyStore = MemoryAIKeyStore()) -> AppServices {
        var servicios = AppServices.demo()
        servicios.ai = servidor
        servicios.aiTransport = anthropic
        servicios.aiKeys = llaves
        return servicios
    }

    /// Las pantallas de las láminas, con su nombre, para verlas como imagen y comprobar que se pintan.
    @MainActor
    static func pantallas() async -> [(nombre: String, vista: AnyView)] {
        var todas: [(String, AnyView)] = []
        func pon(_ nombre: String, _ sesion: SessionModel, _ vista: some View) {
            todas.append((nombre, AnyView(vista.environment(sesion).environment(\.locale, AppRegion.locale).tint(Palette.texto)
                .toggleStyle(AccentToggleStyle()).font(TextStyle.cuerpo.font))))
        }
        func ajustes(_ nombre: String, _ estado: SharedAIStatus?, clave: Bool = false, panel: SharedAIPanel? = nil) async {
            let sesion = await sesion(estado, clave: clave, panel: panel)
            pon(nombre, sesion, NavigationStack { AISettingsView() })
        }
        await ajustes("02-con-acceso", conAcceso)
        await ajustes("03-sin-acceso", .unauthorized)
        await ajustes("03b-sin-acceso-con-clave", .unauthorized, clave: true)
        await ajustes("03c-sin-cargar", nil)
        await ajustes("04-dueno", dueno, panel: panel)
        await ajustes("15-ya-tenia-clave", conAcceso, clave: true)
        let deDueno = await sesion(dueno, panel: panel)
        pon("05-panel", deDueno, NavigationStack { AIPanelView() })
        var apagado = panel
        apagado.isActive = false
        apagado.isKeyRejected = true
        pon("05b-panel-apagado", await sesion(dueno, panel: apagado), NavigationStack { AIPanelView() })
        pon("06-anadir", deDueno, AIGrantView { _ in })
        pon("07-persona", deDueno, AIPersonView(person: personas[1], period: periodo))
        pon("08-tu-clave", deDueno, AIKeySheet())
        pon("09-permiso", deDueno, AIPermissionSheet(source: .shared, isOwner: false, rows: 118) {})
        let limite = #","tope_centimos":2000,"queda_centimos":0,"coste_maximo_centimos":9,"mes":"2026-12","renueva":"2027-01-01T00:00:00Z""#
        for (nombre, codigo, datos) in [("10-tu-limite", "limite_persona", limite), ("11-limite-de-todos", "limite_total", limite),
                                        ("12-acceso-retirado", "sin_autorizar", ""), ("13-apagada", "ia_desactivada", ""),
                                        ("14-sin-respuesta", "ia_no_disponible", "")] {
            await importar(nombre, ServidorIAFalso.error(codigo, datos), pon)
        }
        await importar("16-propuesta", ServidorIAFalso.bien([1, 2, 3, 6]), pon)
        return todas.map { (nombre: $0.0, vista: $0.1) }
    }

    @MainActor
    static func sesion(_ estado: SharedAIStatus?, clave: Bool = false, panel: SharedAIPanel? = nil, respuestas: [String] = []) async -> SessionModel {
        let cuenta = UUID(), defaults = UserDefaults(suiteName: "ia-muestras")!
        let llaves = MemoryAIKeyStore(clave ? Self.clave(cuenta, permiso: true) : nil)
        let sesion = SessionModel(services: servicios(ServidorIAFalso(estado: estado, panel: panel, respuestas: respuestas), llaves: llaves),
                                  defaults: defaults, colorStore: MemoryColorPairStore())
        sesion.ai.open(cuenta)
        sesion.ai.setPermission(true, for: .shared)
        await sesion.ai.lee()
        await sesion.ai.loadPanel()
        return sesion
    }

    @MainActor
    private static func importar(_ nombre: String, _ respuesta: String, _ pon: (String, SessionModel, AnyView) -> Void) async {
        let sesion = await sesion(conAcceso, respuestas: [respuesta]), hogar = Household(name: "Casa")
        let peticion = AIRequestModel()
        peticion.text = "Marca mis suscripciones y recibos, y busca impuestos"
        peticion.ask(sesion.ai, with: .shared, rows: filas, existing: [], byHand: { [] })
        for _ in 0..<400 where peticion.isThinking { try? await Task.sleep(for: .milliseconds(5)) }
        let modelos = HouseholdModels(household: hogar, userId: UUID(), services: sesion.services)
        pon(nombre, sesion, AnyView(ImportacionDeMuestra(peticion: peticion).environment(modelos.finance).environment(modelos.planning)))
    }
}

/// La parte de «Importar CSV» que cambia con la IA: la caja, la propuesta y las filas.
private struct ImportacionDeMuestra: View {
    let peticion: AIRequestModel
    @State private var marcas: [Int: CSVRowMark] = [:]
    @State private var revision = CSVRowReview()

    var body: some View {
        NavigationStack {
            Form {
                AIImportSection(request: peticion, rows: IAMuestras.filas, marks: $marcas, review: $revision)
                PreviewSection(rows: IAMuestras.filas, marks: $marcas, review: $revision, cards: [], categories: [],
                               inPayments: peticion.review.proposal?.lines ?? [])
                Section {
                    Button("Importar 7 movimientos") {}.buttonStyle(PrimaryButtonStyle()).listRowBackground(Color.clear).listRowInsets(EdgeInsets())
                }
            }
            .formStyle(.grouped)
            .brandBackground()
            .navigationTitle("Importar CSV")
        }
    }
}
