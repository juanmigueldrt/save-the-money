import Foundation
import STMCore
import UserNotifications

/// Programa los avisos de pagos en el dispositivo.
protocol ReminderScheduling: Sendable {
    /// Sustituye los avisos pendientes que empiezan por `prefix` (pagos fijos o aportaciones).
    func replace(with reminders: [PlannedReminder], prefix: String) async
}

/// Si los avisos y el ⌘Z siguen siendo de la sesión que los puso. Se cierra al acabar la sesión o al abrir otro hogar: lo que
/// llegue tarde ya no programa nada.
@MainActor
final class NoticeGate {
    private(set) var isOpen = true
    private var onClose: [@MainActor () -> Void] = []

    nonisolated init() {}

    func close() {
        isOpen = false
        onClose.forEach { $0() }
        onClose = []
    }

    func whenClosed(_ action: @escaping @MainActor () -> Void) { onClose.append(action) }
}

/// Lo que la app usa de `UNUserNotificationCenter`; las pruebas ponen el suyo.
protocol NoticeCenter: Sendable {
    func pendingNotificationRequests() async -> [UNNotificationRequest]
    func shownRequests() async -> [UNNotificationRequest]
    func removePendingNotificationRequests(withIdentifiers identifiers: [String])
    func removeDeliveredNotifications(withIdentifiers identifiers: [String])
    func requestAuthorization(options: UNAuthorizationOptions) async throws -> Bool
    func add(_ request: UNNotificationRequest) async throws
}

extension UNUserNotificationCenter: NoticeCenter {
    func shownRequests() async -> [UNNotificationRequest] { await deliveredNotifications().map(\.request) }
}

private extension NoticeCenter {
    /// Añade el aviso si su sesión sigue abierta. Si se cierra mientras se añade, lo quita: la limpieza pudo no verlo.
    func add(_ request: UNNotificationRequest, while gate: NoticeGate) async {
        guard await gate.isOpen else { return }
        try? await add(request)
        guard await !gate.isOpen else { return }
        removePendingNotificationRequests(withIdentifiers: [request.identifier])
        removeDeliveredNotifications(withIdentifiers: [request.identifier])
    }
}

/// Para previews y pruebas: no avisa de nada.
struct NoReminders: ReminderScheduling {
    func replace(with reminders: [PlannedReminder], prefix: String) async {}
}

/// Avisos locales con UserNotifications. No hace falta cuenta de pago de Apple ni
/// servidor: el propio iPhone o Mac los lanza. Si el usuario los apaga en
/// Ajustes, o no da permiso, sólo se borran los pendientes.
struct LocalReminders: ReminderScheduling {
    static let enabledKey = "remindersEnabled"

    let gate: NoticeGate
    var center: any NoticeCenter = UNUserNotificationCenter.current()

    func replace(with reminders: [PlannedReminder], prefix: String) async {
        let pending = await center.pendingNotificationRequests()
        let ours = pending.map(\.identifier).filter { $0.hasPrefix(prefix) }
        guard await gate.isOpen else { return }
        center.removePendingNotificationRequests(withIdentifiers: ours)

        // Los de hábito tienen sus propios interruptores (HabitSettings); el resto, el de «Avisos de pagos fijos».
        let enabled = prefix == HabitReminderPlanner.prefix || (UserDefaults.standard.object(forKey: Self.enabledKey) as? Bool ?? true)
        guard enabled, !reminders.isEmpty else { return }
        let granted = (try? await center.requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        guard granted else { return }

        for reminder in reminders {
            let content = UNMutableNotificationContent()
            content.title = reminder.title
            content.body = reminder.body
            content.sound = .default
            var when = DateComponents()
            when.calendar = CalendarDay.gregorian
            when.year = reminder.fireOn.year
            when.month = reminder.fireOn.month
            when.day = reminder.fireOn.day
            when.hour = reminder.hour
            let trigger = UNCalendarNotificationTrigger(dateMatching: when, repeats: false)
            await center.add(UNNotificationRequest(identifier: reminder.id, content: content, trigger: trigger), while: gate)
        }
    }

    /// Tapa los importes de todos los avisos de la app que esperan, también los de lo que esta vez no se ha cargado. Los que ya
    /// se ven no se pueden cambiar sin que vuelvan a avisar: se retiran los que llevan importe.
    func hideAmounts() async {
        for request in await center.pendingNotificationRequests() where request.identifier.hasPrefix(LocalAccountData.reminderPrefix) {
            guard let content = request.content.hidingAmounts() else { continue }
            await center.add(UNNotificationRequest(identifier: request.identifier, content: content, trigger: request.trigger), while: gate)
        }
        let shown = await center.shownRequests().filter { $0.content.hidingAmounts() != nil }.map(\.identifier)
        guard await gate.isOpen else { return }
        center.removeDeliveredNotifications(withIdentifiers: LocalAccountData.ownIdentifiers(shown))
    }
}

extension UNNotificationContent {
    /// El mismo aviso con los importes tapados; nil si no lleva ninguno.
    func hidingAmounts() -> UNNotificationContent? {
        let title = Money.hidingAmounts(in: title), body = Money.hidingAmounts(in: body)
        guard title != self.title || body != self.body, let content = mutableCopy() as? UNMutableNotificationContent else { return nil }
        content.title = title
        content.body = body
        return content
    }
}

/// Recordatorio para apuntar gastos y resumen semanal: se eligen en Ajustes y se guardan
/// sólo en este dispositivo.
struct HabitSettings {
    enum LogReminder: String, CaseIterable, Identifiable {
        case off, daily, weekly

        var id: String { rawValue }

        var title: String {
            switch self {
            case .off: String(localized: "No")
            case .daily: String(localized: "Cada día")
            case .weekly: String(localized: "Los domingos")
            }
        }
    }

    static let logReminderKey = "habitLogReminder"
    static let logHourKey = "habitLogHour"
    static let weeklySummaryKey = "habitWeeklySummary"

    var logReminder: LogReminder
    var logHour: Int
    var weeklySummary: Bool

    static var current: HabitSettings {
        let defaults = UserDefaults.standard
        return HabitSettings(
            logReminder: LogReminder(rawValue: defaults.string(forKey: logReminderKey) ?? "") ?? .off,
            logHour: defaults.object(forKey: logHourKey) as? Int ?? 21,
            weeklySummary: defaults.object(forKey: weeklySummaryKey) as? Bool ?? true)
    }
}

/// Avisa de que una categoría o grupo del presupuesto llega al 80 % o se pasa.
protocol BudgetAlerting: Sendable {
    func notify(_ alerts: [BudgetAlert]) async
}

struct NoBudgetAlerts: BudgetAlerting {
    func notify(_ alerts: [BudgetAlert]) async {}
}

/// Lo que una cuenta deja en el dispositivo: avisos de la app (pendientes y ya mostrados), sus
/// preferencias, los ficheros exportados y las cachés. Se borra al cerrar sesión y al entrar otra cuenta.
enum LocalAccountData {
    /// Prefijo de todos los identificadores de aviso que crea la app.
    static let reminderPrefix = "stm."

    /// Preferencias de avisos de esta cuenta. Se quedan en el dispositivo a propósito: el tema
    /// (`SessionModel.themeKey`), la vista de importes (`DisplayPreferences`) y los formatos de CSV guardados.
    static let accountKeys = [
        LocalReminders.enabledKey, LocalBudgetAlerts.enabledKey, LocalBudgetAlerts.sentKey,
        HabitSettings.logReminderKey, HabitSettings.logHourKey, HabitSettings.weeklySummaryKey,
        // Qué gráficos han entrado hoy: la siguiente cuenta los ve dibujarse.
        FirstTimeToday.defaultsKey,
        BudgetView.modeKey
    ]

    /// Qué panel quedó abierto: una clave por persona y hogar, con sus identificadores.
    static let openPanelPrefix = "stm.panel.open."

    /// Si queda un panel abierto de otra persona. Al cerrar sesión se borran, así que la suya se rechazó y lo demás puede ser suyo.
    static func hasTraces(ofOthersThan user: UUID, in defaults: UserDefaults) -> Bool {
        defaults.dictionaryRepresentation().keys.contains { $0.hasPrefix(openPanelPrefix) && !$0.hasPrefix(openPanelPrefix + user.uuidString) }
    }

    /// Sólo los identificadores que son de la app: el centro de notificaciones puede tener otros.
    static func ownIdentifiers(_ identifiers: [String]) -> [String] {
        identifiers.filter { $0.hasPrefix(reminderPrefix) }
    }

    static func clearPreferences(in defaults: UserDefaults = .standard) {
        let perHousehold = defaults.dictionaryRepresentation().keys.filter {
            $0.hasPrefix(openPanelPrefix) || $0.hasPrefix(DailySpendingView.keyPrefix) || $0.hasPrefix(AIModel.defaultsPrefix)
        }
        (accountKeys + perHousehold).forEach { defaults.removeObject(forKey: $0) }
    }

    /// Lo que enseña importes sin haber entrado: los avisos y los ficheros exportados.
    static func clearVisible(center: any NoticeCenter = UNUserNotificationCenter.current()) async {
        let pending = await center.pendingNotificationRequests().map(\.identifier)
        center.removePendingNotificationRequests(withIdentifiers: ownIdentifiers(pending))
        let delivered = await center.shownRequests().map(\.identifier)
        center.removeDeliveredNotifications(withIdentifiers: ownIdentifiers(delivered))
        ExportFiles.clear()
    }

    static func clear(center: any NoticeCenter = UNUserNotificationCenter.current(), defaults: UserDefaults = .standard) async {
        await clearVisible(center: center)
        clearPreferences(in: defaults)
        await MainActor.run { FirstTimeToday.app?.forget() }
        await clearCaches()
    }

    static func clearCaches() async {
        // El sistema guarda en disco las respuestas del servidor, con sus importes.
        URLCache.shared.removeAllCachedResponses()
        await LogoCache.shared.clear()
    }
}

/// Avisos inmediatos en el dispositivo. Cada aviso (mes, categoría y umbral) sale una sola vez.
struct LocalBudgetAlerts: BudgetAlerting {
    static let enabledKey = "budgetAlertsEnabled"
    static let sentKey = "budgetAlertsSent"

    let gate: NoticeGate
    var center: any NoticeCenter = UNUserNotificationCenter.current()

    func notify(_ alerts: [BudgetAlert]) async {
        let defaults = UserDefaults.standard
        guard defaults.object(forKey: Self.enabledKey) as? Bool ?? true else { return }
        var sent = Set(defaults.stringArray(forKey: Self.sentKey) ?? [])
        let fresh = alerts.filter { !sent.contains($0.id) }
        guard !fresh.isEmpty else { return }
        let granted = (try? await center.requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        guard granted else { return }
        for alert in fresh {
            let content = UNMutableNotificationContent()
            content.title = alert.title
            content.body = alert.body
            content.sound = .default
            await center.add(UNNotificationRequest(identifier: alert.id, content: content, trigger: nil), while: gate)
            sent.insert(alert.id)
        }
        guard await gate.isOpen else { return }
        // Sólo se guardan los de los últimos meses para que la lista no crezca sin fin.
        let recent = sent.sorted().suffix(300)
        defaults.set(Array(recent), forKey: Self.sentKey)
    }
}
