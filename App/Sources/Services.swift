import Foundation
import STMCore
import STMData

/// Servicios que usa la app. Sin clave de Supabase arranca en modo demo,
/// con datos en memoria que se pierden al cerrar la app.
struct AppServices: Sendable {
    let auth: any AuthService
    let households: any HouseholdService
    let finance: any FinanceService
    let budgets: any BudgetService
    let recurring: any RecurringService
    let goals: any GoalService
    let creditScores: any CreditScoreService
    let investments: any InvestmentService
    let creditCards: any CreditCardService
    let dashboards: any DashboardService
    let loans: any LoanService
    let circles: any SavingsCircleService
    /// La pareja de colores de la cuenta (ORC-529).
    let colors: any ColorPairService
    /// La IA al importar (ORC-550): la función del servidor, las llamadas con la clave propia y dónde se guarda esa clave. Lo que
    /// no se dice no llama a nadie: es lo del modo demo.
    var ai: any SharedAIService = InMemoryBackend()
    var aiTransport: any AITransport = NoAITransport()
    var aiKeys: any AIKeyStore = MemoryAIKeyStore()
    let isDemo: Bool

    static func make(config: AppConfig) -> AppServices {
        if config.isMissingSupabaseKey {
            let backend = InMemoryBackend()
            return AppServices(auth: backend, households: backend, finance: backend, budgets: backend,
                           recurring: backend, goals: backend, creditScores: backend,
                           investments: backend, creditCards: backend, dashboards: backend, loans: backend, circles: backend, colors: backend,
                           isDemo: true)
        }
        let backend = SupabaseBackend(url: config.supabaseURL, anonKey: config.supabaseAnonKey)
        return AppServices(auth: backend, households: backend, finance: backend, budgets: backend,
                           recurring: backend, goals: backend, creditScores: backend,
                           investments: backend, creditCards: backend, dashboards: backend, loans: backend, circles: backend, colors: backend,
                           ai: backend, aiTransport: AnthropicTransport(), aiKeys: KeychainAIKeyStore(), isDemo: false)
    }

    static func demo() -> AppServices {
        let backend = InMemoryBackend()
        return AppServices(auth: backend, households: backend, finance: backend, budgets: backend,
                           recurring: backend, goals: backend, creditScores: backend,
                           investments: backend, creditCards: backend, dashboards: backend, loans: backend, circles: backend, colors: backend,
                           isDemo: true)
    }
}
