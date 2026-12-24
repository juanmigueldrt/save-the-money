import Foundation
import STMCore
import Supabase

/// Paneles de quien ha entrado (docs/decisiones/paneles.md).
extension SupabaseBackend: DashboardService {
    private static let dashboardColumns = "id,household_id,name,position,updated_at"

    public func dashboards(in householdId: UUID) async throws -> [Dashboard] {
        let rows: [DashboardRow] = try await allRows {
            client.from("dashboards")
                .select(Self.dashboardColumns + ",dashboard_widgets(id,kind,size,settings,position)")
                .eq("household_id", value: householdId.uuidString)
                .order("position")
                .order("created_at")
                .order("id")
        }
        return rows.map(\.dashboard)
    }

    public func createDashboard(_ dashboard: Dashboard) async throws -> Dashboard {
        try await savedDashboard(Self.createDashboardCall(dashboard), sent: dashboard)
    }

    static func createDashboardCall(_ dashboard: Dashboard) throws -> RpcCall {
        RpcCall(function: "create_dashboard", params: [
            "dashboard": .uuid(dashboard.id), "household": .uuid(dashboard.householdId), "label": .string(dashboard.trimmedName),
            "place": .integer(dashboard.position), "widgets": try widgetList(dashboard)
        ])
    }

    public func renameDashboard(_ dashboard: Dashboard) async throws -> Dashboard {
        try await savedDashboard(Self.renameDashboardCall(dashboard), sent: dashboard)
    }

    /// Solo el nombre: con `place` nulo, el servidor deja la posición que había.
    static func renameDashboardCall(_ dashboard: Dashboard) -> RpcCall {
        RpcCall(function: "update_dashboard", params: [
            "dashboard": .uuid(dashboard.id), "seen": .text(dashboard.updatedAt), "label": .string(dashboard.trimmedName), "place": .null
        ])
    }

    public func saveDashboardWidgets(_ dashboard: Dashboard) async throws -> Dashboard {
        try await savedDashboard(Self.saveDashboardWidgetsCall(dashboard), sent: dashboard)
    }

    static func saveDashboardWidgetsCall(_ dashboard: Dashboard) throws -> RpcCall {
        RpcCall(function: "save_dashboard_widgets", params: [
            "dashboard": .uuid(dashboard.id), "seen": .text(dashboard.updatedAt), "widgets": try widgetList(dashboard)
        ])
    }

    public func deleteDashboard(_ dashboardId: UUID) async throws {
        try await mapped {
            try await client.from("dashboards").delete().eq("id", value: dashboardId.uuidString).execute()
        }
    }

    private static func widgetList(_ dashboard: Dashboard) throws -> AnyJSON {
        .array(try dashboard.widgets.map { widget in
            .object(["id": .uuid(widget.id), "kind": .string(widget.kind), "size": .string(widget.size.rawValue),
                     "settings": try JSONDecoder().decode(AnyJSON.self, from: Data(widget.settings.utf8))])
        })
    }

    /// Las tarjetas guardadas son las enviadas: la respuesta de la función solo trae la fila del panel.
    private func savedDashboard(_ call: @autoclosure () throws -> RpcCall, sent: Dashboard) async throws -> Dashboard {
        if let issue = sent.issue { throw AppError.validation(.dashboard(issue)) }
        let row: DashboardRow = try await saved(call(), columns: Self.dashboardColumns)
        var dashboard = row.dashboard
        dashboard.widgets = sent.widgets
        return dashboard
    }
}

/// Una fila de `dashboards`; al leer, con las de `dashboard_widgets` dentro.
struct DashboardRow: Decodable, Sendable {
    struct Widget: Decodable {
        var id: UUID
        var kind: String
        var size: WidgetSize
        var settings: AnyJSON
        var position: Int

        var widget: DashboardWidget {
            // Con las claves en orden, los mismos ajustes dan siempre el mismo texto.
            let encoder = JSONEncoder()
            encoder.outputFormatting = .sortedKeys
            let text = (try? encoder.encode(settings)).flatMap { String(data: $0, encoding: .utf8) }
            return DashboardWidget(id: id, kind: kind, size: size, settings: text ?? "{}")
        }
    }

    var id: UUID
    var householdId: UUID
    var name: String
    var position: Int
    var updatedAt: String?
    var widgets: [Widget]?

    enum CodingKeys: String, CodingKey {
        case id, name, position
        case householdId = "household_id"
        case updatedAt = "updated_at"
        case widgets = "dashboard_widgets"
    }

    var dashboard: Dashboard {
        Dashboard(id: id, householdId: householdId, name: name, position: position,
                  widgets: (widgets ?? []).sorted { $0.position < $1.position }.map(\.widget), updatedAt: updatedAt)
    }
}
