import Foundation

/// Paneles en memoria, con las mismas reglas que las funciones del servidor.
extension InMemoryBackend: DashboardService {
    public func dashboards(in householdId: UUID) async throws -> [Dashboard] {
        let user = try requireUser()
        return dashboardList.filter { $0.householdId == householdId && isMine($0.id, in: householdId, user: user) }
            .sorted { $0.position < $1.position }
    }

    public func createDashboard(_ dashboard: Dashboard) async throws -> Dashboard {
        let user = try requireUser()
        guard isMember(user, of: dashboard.householdId) else { throw AppError.unknown("no es miembro") }
        if let issue = dashboard.issue { throw AppError.validation(.dashboard(issue)) }
        if let stored = try replayed(dashboardList.first(where: { $0.id == dashboard.id }), by: user, same: {
            $0.householdId == dashboard.householdId && $0.name == dashboard.trimmedName
        }) { return stored }
        var created = dashboard
        created.name = dashboard.trimmedName
        created.updatedAt = nextVersion()
        dashboardList.append(created)
        creators[created.id] = user
        return created
    }

    public func renameDashboard(_ dashboard: Dashboard) async throws -> Dashboard {
        try change(dashboard) { $0.name = dashboard.trimmedName }
    }

    public func saveDashboardWidgets(_ dashboard: Dashboard) async throws -> Dashboard {
        let saved = try change(dashboard) { $0.widgets = dashboard.widgets }
        // «Pasar a otro panel»: la tarjeta sale del que la tenía, que cambia de versión.
        let moved = Set(saved.widgets.map(\.id))
        for index in dashboardList.indices
        where dashboardList[index].id != saved.id && dashboardList[index].widgets.contains(where: { moved.contains($0.id) }) {
            dashboardList[index].widgets.removeAll { moved.contains($0.id) }
            dashboardList[index].updatedAt = nextVersion()
        }
        return saved
    }

    public func deleteDashboard(_ dashboardId: UUID) async throws {
        let user = try requireUser()
        dashboardList.removeAll { $0.id == dashboardId && isMine($0.id, in: $0.householdId, user: user) }
    }

    private func change(_ dashboard: Dashboard, operation: String = #function, _ edit: (inout Dashboard) -> Void) throws -> Dashboard {
        if let issue = dashboard.issue { throw AppError.validation(.dashboard(issue)) }
        guard let index = dashboardList.firstIndex(where: { $0.id == dashboard.id }) else { throw AppError.movementChanged }
        _ = try requireCurrent(dashboard.id, seen: dashboard.updatedAt, stored: dashboardList[index].updatedAt,
                               in: dashboardList[index].householdId, operation)
        edit(&dashboardList[index])
        dashboardList[index].updatedAt = nextVersion()
        return dashboardList[index]
    }
}
