import XCTest
import STMCore
@testable import SaveTheMoney

/// El servidor en memoria con un cerrojo en lo que lee Comparar.
private actor ServidorDeComparar: BudgetService {
    let real: InMemoryBackend
    private(set) var lecturas: [ClosedRange<CalendarDay>] = []
    private var sinRed = false
    private var espera: CheckedContinuation<Void, Never>?
    private var cerrado = false

    init(_ real: InMemoryBackend) { self.real = real }

    func sinRed(_ value: Bool) { sinRed = value }
    func cierra() { cerrado = true }
    func abre() {
        cerrado = false
        espera?.resume()
        espera = nil
    }

    func movements(in householdId: UUID, from: CalendarDay, through: CalendarDay) async throws -> [Movement] {
        if cerrado { await withCheckedContinuation { espera = $0 } }
        if sinRed { throw AppError.network }
        lecturas.append(from...through)
        return try await real.movements(in: householdId, from: from, through: through)
    }

    func budget(startingOn day: CalendarDay, in householdId: UUID) async throws -> Budget? { nil }
    func latestBudget(before day: CalendarDay, in householdId: UUID) async throws -> Budget? { nil }
    func saveBudget(_ budget: Budget) async throws -> Budget { budget }
    func paySchedule() async throws -> PaySchedule? { nil }
    func savePaySchedule(_ schedule: PaySchedule) async throws -> PaySchedule { schedule }
    func extraBudgets(in householdId: UUID) async throws -> [ExtraBudget] { [] }
    func saveExtraBudget(_ budget: ExtraBudget) async throws -> ExtraBudget { budget }
    func deleteExtraBudget(_ id: UUID) async throws {}
}

/// Comparar, con el servidor en memoria. Las mismas pruebas que `CompararTest` en Android; la cuenta está en
/// `testdata/vectors/comparison.json`. Datos inventados.
@MainActor
final class CompararTests: XCTestCase {
    private var backend = InMemoryBackend()
    private var servidor: ServidorDeComparar!
    private var finance: FinanceModel!
    private var tracking: TrackingModel!
    private var cuenta = UUID()
    private let hoy = CalendarDay(year: 2026, month: 12, day: 21)!

    override func setUp() async throws {
        backend = InMemoryBackend()
        _ = try await backend.signUp(username: Username("ana"), password: "contrasena-de-prueba", displayName: nil)
        let casa = try await backend.createHousehold(name: "Casa")
        cuenta = try await backend.createAccount(AccountDraft(name: "Cuenta"), in: casa.id).id
        servidor = ServidorDeComparar(backend)
        finance = FinanceModel(household: casa, service: backend)
        let hoy = hoy
        tracking = TrackingModel(household: casa, finance: backend, budgets: servidor, scores: backend, today: { hoy })
    }

    private func dia(_ year: Int, _ month: Int, _ day: Int) -> CalendarDay { CalendarDay(year: year, month: month, day: day)! }

    private func gasto(_ day: CalendarDay, _ minor: Int, _ kind: CategoryKind? = nil) async {
        let category = kind.flatMap { finance.categories(for: $0).first?.id }
        await finance.add(MovementDraft(accountId: cuenta, categoryId: category, bookedOn: day, amount: Money(minor: -minor), description: "Compra"))
    }

    private func compara(force: Bool = false) async { await tracking.loadComparison(tracking.comparisonSource(finance), force: force) }

    /// El estado, en una palabra, o la comparación.
    private var estado: String {
        switch Comparison.state(tracking, finance: finance) {
        case .loading: "cargando"
        case .empty: "vacía"
        case .failed: "error"
        case .ready: "lista"
        }
    }

    private func datos() throws -> Comparison {
        var comparison: Comparison?
        if case .ready(let ready) = Comparison.state(tracking, finance: finance) { comparison = ready }
        return try XCTUnwrap(comparison, estado)
    }

    func testDistingueCargarFallarVacioYLista() async throws {
        XCTAssertEqual(estado, "cargando", "aún no han llegado las cuentas")
        await compara()
        var lecturas = await servidor.lecturas
        XCTAssertTrue(lecturas.isEmpty, "sin las categorías no se sabe qué cuenta")
        await finance.load()
        XCTAssertEqual(estado, "cargando", "aún no se ha pedido")
        await servidor.sinRed(true)
        await compara()
        XCTAssertEqual(estado, "error")

        await servidor.sinRed(false)
        await gasto(hoy, 1_000)
        await compara()
        XCTAssertEqual(estado, "vacía", "no llega a un mes de datos")
        lecturas = await servidor.lecturas
        XCTAssertEqual(lecturas, [dia(2025, 1, 1)...hoy], "solo lo que se compara")

        await gasto(dia(2026, 11, 1), 400)
        await compara()
        XCTAssertEqual(estado, "lista")
        let mes = try datos().expense
        XCTAssertEqual(mes.total.minor, 1_000)
        XCTAssertEqual(mes.previousTotal.minor, 400)

        // Las mismas cifras que Informes.
        await tracking.loadReport()
        XCTAssertEqual(tracking.report(categories: finance.categories).total, mes.total)
        XCTAssertEqual(tracking.previousReport(categories: finance.categories).total, mes.previousTotal)
    }

    /// Patrimonio, el score e Informes tienen su propio error: ni tapan el de Comparar ni se lo ponen.
    func testElErrorDeOtraCargaNoEsElSuyo() async {
        await finance.load()
        await servidor.sinRed(true)
        await compara()
        await tracking.loadScores()
        XCTAssertNil(tracking.error, "la otra carga ha ido bien")
        XCTAssertEqual(estado, "error", "sigue sin llegar")

        await servidor.sinRed(false)
        await servidor.cierra()
        let lectura = Task { await compara() }
        while !tracking.isLoadingComparison { await Task.yield() }
        XCTAssertEqual(estado, "cargando", "se está leyendo otra vez")
        // Que la lectura haya llegado al cerrojo.
        try? await Task.sleep(for: .milliseconds(50))
        await servidor.abre()
        await lectura.value
        XCTAssertEqual(estado, "vacía")

        await servidor.sinRed(true)
        await tracking.loadReport()
        XCTAssertEqual(tracking.error, AppError.network.text)
        XCTAssertNil(tracking.comparisonError, "Informes no ha podido leer, Comparar sí")
    }

    /// Se leen dos años: si hay algo más antiguo, los datos no empiezan en el primero que llega.
    func testPreguntaSiHayAlgoMasAntiguo() async throws {
        await finance.load()
        await gasto(hoy, 1_000)
        await gasto(dia(2015, 3, 1), 400)
        await compara()
        XCTAssertEqual(tracking.comparisonMovements.count, 1)
        let comparison = try datos()
        XCTAssertEqual(comparison.data, .full)
        XCTAssertEqual(comparison.expense.previousTotal, .zero)
    }

    /// Una transferencia antigua no es un dato: si contara, se compararía con un cero que no es de verdad.
    func testLoMasAntiguoNoCuentaSiEsUnaTransferencia() async throws {
        await finance.load()
        await gasto(hoy, 1_000)
        let antiguo = dia(2015, 3, 1)
        await gasto(antiguo, 400, .transfer)
        let otra = try await backend.createAccount(AccountDraft(name: "Otra"), in: finance.household.id).id
        _ = try await backend.addTransfer(TransferDraft(fromAccountId: cuenta, toAccountId: otra, bookedOn: antiguo, amount: Money(minor: 500),
                                                        fromDescription: "Sale", toDescription: "Entra"), in: finance.household.id)
        await compara()
        XCTAssertEqual(estado, "vacía", "solo hay transferencias, una de ellas sin categoría")

        await gasto(antiguo, 400, .expense)
        await compara()
        XCTAssertEqual(try datos().data, .full)
    }

    /// El panel y «Más» la piden al abrirse: sin cambios no se vuelve a leer. La pantalla, siempre.
    func testSoloSeVuelveALeerSiAlgoCambia() async {
        await finance.load()
        await compara()
        await compara()
        var lecturas = await servidor.lecturas.count
        XCTAssertEqual(lecturas, 1)
        await compara(force: true)
        lecturas = await servidor.lecturas.count
        XCTAssertEqual(lecturas, 2)
        await gasto(hoy, 1_000)
        await compara()
        XCTAssertEqual(tracking.comparisonMovements.count, 1)
    }

    /// Lo que ya se veía se queda si la recarga falla.
    func testSiFallaLaRecargaSeQuedaLoQueHabia() async {
        await finance.load()
        await gasto(dia(2026, 11, 1), 400)
        await compara()
        await servidor.sinRed(true)
        await compara(force: true)
        XCTAssertEqual(estado, "lista")
        XCTAssertEqual(tracking.comparisonError, AppError.network.text)
    }
}
