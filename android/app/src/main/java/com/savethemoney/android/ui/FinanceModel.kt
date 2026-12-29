package com.savethemoney.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.R
import com.savethemoney.android.ui.icons.Icono
import com.savethemoney.android.ui.icons.Iconos
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.BalanceAdjustment
import com.savethemoney.android.data.Comparison
import com.savethemoney.android.data.ComparisonSpan
import com.savethemoney.android.data.MovementFilter
import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.CardInstallment
import com.savethemoney.android.data.CardPurchase
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.Holding
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.ImportResult
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.MovementSearch
import com.savethemoney.android.data.MovementTags
import com.savethemoney.android.data.InvestmentBalance
import com.savethemoney.android.data.InvestmentPlan
import com.savethemoney.android.data.InvestmentTrade
import com.savethemoney.android.data.NetWorth
import com.savethemoney.android.data.NetWorthPoint
import com.savethemoney.android.data.Payee
import com.savethemoney.android.data.PendingCharge
import com.savethemoney.android.data.ReportPeriod
import com.savethemoney.android.data.ScheduledPayment
import com.savethemoney.android.data.defaultAccount
import com.savethemoney.android.data.NoNotifier
import com.savethemoney.android.data.Notifier
import com.savethemoney.android.ui.icons.StmIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.text.Collator
import com.savethemoney.android.data.MovementsCsv
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.SavingsCircle
import com.savethemoney.android.data.TradeCash
import com.savethemoney.android.ui.movimiento.Guardado
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Lo que trae escrito la pantalla 07 (sale de su ruta): un movimiento a editar, una cuenta preelegida o una transferencia. */
data class MovementForm(
    val movement: Movement? = null,
    val accountId: String? = null,
    val transfer: Boolean = false,
    val toAccountId: String? = null,
)

/** Cuentas, saldos, categorías y movimientos del hogar abierto (FinanceModel de iOS). */
class FinanceModel(
    household: Household,
    internal val service: FinanceService,
    val today: () -> LocalDate = LocalDate::now,
    notifier: Notifier = NoNotifier,
    openPanel: OpenPanel = OpenPanel(),
) {
    /** Cambia si el dueño le pone otro nombre; el id es siempre el mismo. */
    var household by mutableStateOf(household)

    val budgets = BudgetModel(household, service, notifier, today)
    val planning = PlanningModel(household, service, notifier, today)
    val cards = CreditCardModel(household, service, notifier, today)
    val tracking = TrackingModel(household, service, today)
    val investments = InvestmentModel(household, service, notifier, today)
    val dashboards = DashboardModel(household, service, openPanel)
    val loans = LoanModel(household, service, notifier, today)
    val circles = CircleModel(household, service, today)

    /** «Deshacer» de lo último que se ha guardado en este hogar. */
    val deshacer = Deshacer()

    /** Los cargos y movimientos de lo que se está guardando, antes de que haya aviso. */
    private var enMedio = emptyList<Set<String>>()

    init {
        planning.apartados = { enMedio.flatten().toSet() + deshacer.apartados }
    }

    /** Hace [block] sin que la app empareje sola [ids] mientras tanto. Se les pueden añadir más por el camino. */
    internal suspend fun <T> apartando(ids: Set<String>, block: suspend () -> T): T {
        enMedio = enMedio.plusElement(ids)
        try {
            return block()
        } finally {
            enMedio = enMedio.minusElement(ids)
        }
    }

    var accounts by mutableStateOf(emptyList<Account>())
        private set
    var balances by mutableStateOf(emptyMap<String, Long>())
        private set
    var categories by mutableStateOf(emptyList<BudgetCategory>())
        private set
    var recent by mutableStateOf(emptyList<Movement>())
        private set

    /**
     * La lista de Movimientos que se ve (la general o la de una cuenta), por páginas y con la búsqueda hecha en el servidor
     * (ORC-85). Va aparte de [recent]: saldos, resúmenes y sugerencias siguen viendo lo mismo que antes.
     */
    var list by mutableStateOf(MovementList())
        private set

    /** Por qué no se ha podido cargar la lista o su página siguiente. Lo ya cargado se queda. */
    var listError by mutableStateOf<String?>(null)
        private set
    private var listLoads by mutableStateOf(0)

    /** Se está cargando la lista o una página. */
    val isLoadingList: Boolean get() = listLoads > 0

    /** La lista se ha abierto alguna vez: desde entonces se recarga con cada cambio. */
    private var listShown = false
    var error by mutableStateOf<String?>(null)
        private set

    /** Qué lectura gana cuando dos se cruzan (ORC-122). */
    private val turns = ReadTurns()
    private var loads by mutableStateOf(0)

    /** Cuándo llegaron las cuentas y los movimientos que se ven; nulo si aún no han llegado nunca. */
    var loadedAt by mutableStateOf<LocalDateTime?>(null)
        private set

    /** Hay una carga completa en marcha. */
    val isLoading: Boolean get() = loads > 0

    /**
     * El último movimiento que se tocó, tal cual salía en su lista: la de una cuenta puede traer movimientos que no están en
     * [recent]. Qué movimiento abrir lo dice la ruta; esto solo guarda sus datos (ver [movement]).
     */
    var tappedMovement by mutableStateOf<Movement?>(null)

    /** El archivo del banco que se está importando, mientras su pantalla esté abierta. Aquí para que siga al girar el móvil. */
    var importacion: ImportacionCsv? = null

    val activeAccounts: List<Account> get() = accounts.filter { !it.isArchived }
    val archivedAccounts: List<Account> get() = accounts.filter { it.isArchived }

    /** Filtros de la lista de Movimientos; se mantienen al ir y volver de un movimiento. */
    var movementFilter by mutableStateOf(MovementFilter())
    /**
     * «Saldo total» y «En tus cuentas»: lo que hay en las cuentas, sin inversiones ni deudas ([NetWorth.current]). Nulo hasta que
     * llegan los activos y sus operaciones: sin ellos no se sabe si el saldo de una cuenta de inversión suma.
     */
    val totalBalance: Long? get() = netWorth?.inAccounts

    /** El patrimonio de hoy, con la cartera. Nulo hasta que llegan las cuentas y los activos. */
    val netWorth: NetWorthPoint? get() =
        if (loadedAt == null || !investments.isLoaded) null else NetWorth.current(accounts, balances, today(), investments.holdings, investments.trades)

    /** Las cuentas que suman en [totalBalance], con su saldo. */
    val countedAccounts: List<Pair<Account, Long>> get() = NetWorth.inAccounts(accounts, balances, investments.holdings, investments.trades)

    /** Las cuentas de inversión de las que falta saber si su saldo ya incluye la cartera. Ninguna hasta que llegan los activos. */
    val unansweredAccounts: List<Account> get() =
        if (loadedAt == null || !investments.isLoaded) emptyList() else NetWorth.unanswered(accounts, investments.holdings, investments.trades)

    /** Si el saldo de [account] suma en el patrimonio ([NetWorth.counts]). */
    fun counts(account: Account): Boolean = NetWorth.counts(account, accounts, investments.holdings, investments.trades)

    /** El movimiento [id], con lo último de [recent] o de la lista si está ahí; nunca otro. Nulo si no está cargado o se borró. */
    fun movement(id: String): Movement? =
        recent.firstOrNull { it.id == id } ?: tappedMovement?.takeIf { it.id == id } ?: list.rows.firstOrNull { it.id == id } ?: dePagos[id]

    /** Movimientos de pagos que no estaban cargados, pedidos con [traeDePagos]. */
    private var dePagos by mutableStateOf(emptyMap<String, Movement>())

    /** Pide de una vez los movimientos [ids] que aún no estén cargados. Lanza si no llegan; los que ya no existen no vienen. */
    suspend fun traeDePagos(ids: Collection<String>) {
        val faltan = ids.filter { movement(it) == null }.distinct()
        for (tanda in faltan.chunked(POR_TANDA)) dePagos = dePagos + service.movements(household.id, tanda).associateBy { it.id }
    }

    /** Vuelve a leer los que ya se pidieron: con una versión vieja no se podrían tocar. Si no se puede, se piden otra vez al verlos. */
    private suspend fun releeDePagos() {
        val ids = dePagos.keys
        if (ids.isEmpty()) return
        val leidos = mutableMapOf<String, Movement>()
        val fallo = reloadAfterSave { for (tanda in ids.chunked(POR_TANDA)) leidos += service.movements(household.id, tanda).associateBy { it.id } }
        dePagos = if (fallo == null) dePagos - ids + leidos else dePagos - ids
    }

    fun balance(account: Account): Long = balances[account.id] ?: account.openingMinor
    fun account(id: String?): Account? = accounts.firstOrNull { it.id == id }
    fun category(id: String?): BudgetCategory? = categories.firstOrNull { it.id == id }

    fun categories(kind: CategoryKind): List<BudgetCategory> {
        val collator = Collator.getInstance(com.savethemoney.android.data.Region.locale)
        return categories.filter { it.kind == kind }.sortedWith(compareBy(collator) { it.name })
    }

    /**
     * Cambio del patrimonio en el mes del hogar: lo que ha entrado menos lo que ha salido en las cuentas que cuentan;
     * las transferencias se compensan. Una cuenta archivada cuenta hasta el día en que se archivó (como en iOS).
     */
    val netThisMonth: Long get() {
        val period = ReportPeriod.ThisMonth.range(today(), household.monthStartDay)
        val counted = accounts.filter { it.includeInNetWorth }.associateBy { it.id }
        return recent.filter { m ->
            val account = counted[m.accountId] ?: return@filter false
            m.day in period && (account.archivedAt?.let { m.day < LocalDate.parse(it.take(10)) } ?: true)
        }.sumOf { it.amountMinor }
    }

    /** Gasto del mes del hogar sin contar transferencias entre cuentas. */
    val spentThisMonth: Long get() {
        val period = ReportPeriod.ThisMonth.range(today(), household.monthStartDay)
        return -recent
            .filter { it.day in period && it.isExpense && !it.excluded && category(it.categoryId)?.kind != CategoryKind.Transfer }
            .sumOf { it.amountMinor }
    }

    /** Nunca lanza: si falla, se quedan los datos que había y [error] dice por qué. */
    suspend fun load() = coroutineScope {
        // Aparte: que falten los paneles, los préstamos o las juntas no toca los datos, ni al revés.
        launch { dashboards.load() }
        launch { loans.load() }
        launch { circles.load() }
        loadData()
    }

    private suspend fun loadData() {
        val turn = turns.next()
        loads++
        try {
            val id = household.id
            coroutineScope {
                val a = async { service.accounts(id) }
                val b = async { service.balances(id) }
                val c = async { service.categories(id) }
                val r = async { service.movements(id, null, RECENT_LIMIT) }
                // Todo o nada: se espera a las cuatro antes de guardar ninguna.
                val newAccounts = a.await()
                val newBalances = b.await()
                val newCategories = c.await()
                val newRecent = r.await()
                turns.store(::accounts, newAccounts, turn)
                turns.store(::balances, newBalances, turn)
                turns.store(::categories, newCategories, turn)
                turns.store(::recent, newRecent, turn)
            }
            turns.store(::error, null, turn)
            turns.store(::loadedAt, LocalDateTime.now(), turn)
            reloadList()
            releeDePagos()
            planning.load()
            planning.syncCharges(recent)
            budgets.load()
            budgets.checkAlerts(categories)
            cards.load(accounts, balances, categories)
            investments.load()
        } catch (e: Exception) {
            turns.fallaCarga(::error, turn, e)
        } finally {
            loads--
        }
    }

    /**
     * Lo que compara Comparar. El panel y «Más» lo piden cada vez que se abren: solo se vuelve a leer cuando cambian los
     * movimientos o las categorías de transferencia, se recarga todo o pasa el día. Con [siempre], se lee sin mirar.
     */
    suspend fun loadComparison(siempre: Boolean = false) {
        val transferencias = categories.filter { it.kind == CategoryKind.Transfer }.mapTo(mutableSetOf()) { it.id }
        tracking.loadComparison(transferencias, listOf(recent, loadedAt, today(), transferencias), siempre)
    }

    private val comparisons = mutableMapOf<ComparisonSpan, Pair<List<Any>, Comparison>>()

    /** La comparación de ese tramo. Recorre todos los movimientos: solo se rehace si cambia algo de lo que depende. */
    fun comparison(span: ComparisonSpan): Comparison {
        val from = listOf(tracking.reportMovements, categories, today(), household.monthStartDay, tracking.hasOlderMovements)
        comparisons[span]?.let { (key, saved) -> if (key == from) return saved }
        return Comparison(tracking.reportMovements, categories, today(), span, household.monthStartDay, tracking.hasOlderMovements)
            .also { comparisons[span] = from to it }
    }

    /** Vuelve a escribir los avisos con lo ya cargado. Lo que no ha llegado no se toca: sus avisos se perderían. */
    fun reschedule() {
        if (planning.seriesLoaded) planning.reschedule()
        if (cards.isLoaded) cards.reschedule()
        if (investments.isLoaded) investments.reschedule()
        if (loans.isLoaded) loans.reschedule()
    }

    /** Los últimos movimientos de la cuenta, para su gráfico. */
    suspend fun movements(account: Account): List<Movement> = service.movements(household.id, account.id, RECENT_LIMIT)

    /** Enseña la lista de esa cuenta (nula: todas) con esa búsqueda. Si es otra lista empieza de cero; si es la misma, vuelve a cargar lo que ya se veía. */
    suspend fun showList(accountId: String?, search: String) {
        listShown = true
        if (list.accountId != accountId || list.search != search) {
            // Desde aquí, una lectura de la lista anterior que llegue tarde ya no la pisa.
            turns.changed(::list, MovementList(accountId, search))
            turns.changed(::listError, null)
        }
        reloadList()
    }

    /**
     * La página siguiente, al llegar al final. Si falla, lo cargado se queda, [listError] lo dice y se puede volver a pedir.
     * No pide nada mientras otra lectura de la lista está en marcha: empezaría en un sitio viejo.
     */
    suspend fun loadMoreList() {
        val base = list
        val last = base.rows.lastOrNull() ?: return
        if (!base.hasMore || listLoads > 0) return
        readList {
            val (rows, hasMore) = fetchList(base, last, LIST_PAGE_SIZE)
            base.copy(rows = base.rows + rows, hasMore = hasMore)
        }
    }

    /** «Reintentar»: vuelve a cargar lo que había y una página más. */
    suspend fun retryList() = reloadList(LIST_PAGE_SIZE)

    /** Vuelve a pedir la lista abierta desde el principio, tantas filas como se veían (como poco una página). */
    private suspend fun reloadList(extra: Int = 0) {
        if (!listShown) return
        val current = list
        readList {
            val (rows, hasMore) = fetchList(current, null, maxOf(current.rows.size + extra, LIST_PAGE_SIZE))
            current.copy(rows = rows, hasMore = hasMore)
        }
    }

    /** Una lectura de la lista con su turno: lo que trae (o su error) sólo se guarda si nada que empezó después lo ha guardado ya. */
    private suspend fun readList(read: suspend () -> MovementList) {
        val turn = turns.next()
        listLoads++
        try {
            val loaded = read()
            turns.store(::list, loaded, turn)
            turns.store(::listError, null, turn)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = (e as? AppError)?.message ?: AppError.Unknown("app").message
            turns.store(::listError, message, turn)
        } finally {
            listLoads--
        }
    }

    /**
     * Pide al menos [count] filas detrás de [after], página a página, hasta tenerlas o llegar al final. Una página que llega
     * incompleta es el final; una llena dice que puede haber más.
     */
    private suspend fun fetchList(list: MovementList, after: Movement?, count: Int): Pair<List<Movement>, Boolean> {
        val search = MovementSearch.of(list.search, categories)
        val rows = mutableListOf<Movement>()
        var cursor = after
        while (true) {
            val page = service.movements(household.id, list.accountId, search, cursor, LIST_PAGE_SIZE)
            rows += page
            if (page.size < LIST_PAGE_SIZE) return rows to false
            if (rows.size >= count) return rows to true
            cursor = page.last()
        }
    }

    // Escrituras: cada una corre como [escritura], así que termina (y recarga) aunque se salga de la pantalla.

    /** Una escritura falló cuando su pantalla ya no estaba: el aviso sale en el error del modelo. */
    internal fun sinPantalla(e: Exception) {
        turns.changed(::error, (e as? AppError)?.message ?: AppError.Unknown("app").message)
    }

    suspend fun createAccount(draft: AccountDraft): Account = escritura(::sinPantalla) { guardarYRecargar(::reloadAccounts) { service.createAccount(draft, household.id).also { Guardado.apunta(it.id) } } }
    suspend fun updateAccount(account: Account): Account = escritura(::sinPantalla) {
        val saved = guardarYRecargar(::reloadAccounts) {
            // Se ve ya, aunque falle la recarga.
            service.updateAccount(account).also { nueva -> turns.changed(::accounts, accounts.map { if (it.id == nueva.id) nueva else it }) }
        }
        Guardado.apunta(saved.id)
        saved
    }

    /** Archiva [account], o la recupera si ya lo estaba, con «Deshacer». */
    suspend fun cambiaArchivado(account: Account): Unit = escritura(::sinPantalla) {
        val tarjeta = account.kind == AccountKind.CreditCard
        val texto = when {
            account.isArchived -> if (tarjeta) R.string.deshacer_tarjeta_recuperada else R.string.deshacer_cuenta_recuperada
            tarjeta -> R.string.deshacer_tarjeta_archivada
            else -> R.string.deshacer_cuenta_archivada
        }
        deshacer.archiva(account, texto, { account(account.id) }, { it.archivedAt }, { it.updatedAt }) { a, fecha -> updateAccount(a.copy(archivedAt = fecha)) }
    }

    suspend fun cambiaArchivado(series: RecurringSeries): Unit = escritura(::sinPantalla) {
        val texto = if (series.isArchived) R.string.deshacer_pago_recuperado else R.string.deshacer_pago_archivado
        val lee = { planning.series.firstOrNull { it.id == series.id } }
        deshacer.archiva(series, texto, lee, { it.archivedAt }, { it.updatedAt }) { s, fecha ->
            planning.save(s.copy(archivedAt = fecha))
            lee() ?: s
        }
    }

    suspend fun cambiaArchivado(goal: Goal): Unit = escritura(::sinPantalla) {
        val texto = if (goal.isArchived) R.string.deshacer_meta_recuperada else R.string.deshacer_meta_archivada
        val lee = { planning.goal(goal.id) }
        deshacer.archiva(goal, texto, lee, { it.archivedAt }, { it.updatedAt }) { g, fecha ->
            planning.save(g.copy(archivedAt = fecha))
            lee() ?: g
        }
    }

    suspend fun cambiaArchivado(circle: SavingsCircle): Unit = escritura(::sinPantalla) {
        val texto = if (circle.isArchived) R.string.deshacer_junta_recuperada else R.string.deshacer_junta_archivada
        deshacer.archiva(circle, texto, { circles.circle(circle.id) }, { it.archivedAt }, { it.updatedAt }) { c, fecha -> circles.save(c.copy(archivedAt = fecha)) }
    }

    suspend fun cambiaArchivado(holding: Holding): Unit = escritura(::sinPantalla) {
        val texto = if (holding.isArchived) R.string.deshacer_inversion_recuperada else R.string.deshacer_inversion_archivada
        deshacer.archiva(holding, texto, { investments.holdings.firstOrNull { it.id == holding.id } }, { it.archivedAt }, { it.updatedAt }) { h, fecha ->
            investments.save(h.copy(archivedAt = fecha))
        }
    }

    /**
     * Guarda qué incluye el saldo de [account] (nulo: sin contestar) y da la cuenta guardada. Si falla pero al recargar ya
     * está como se pedía, no es un fallo: se guardó y se perdió la respuesta.
     */
    suspend fun setBalanceIncludes(account: Account, includes: InvestmentBalance?): Account = escritura(::sinPantalla) {
        try {
            guardarYRecargar(::reloadAccounts) { service.setBalanceIncludes(account, includes) }
        } catch (e: AppError) {
            account(account.id)?.takeIf { it.updatedAt != account.updatedAt && it.investmentBalance == includes } ?: throw e
        }
    }

    suspend fun deleteAccount(account: Account): Unit = escritura(::sinPantalla) {
        service.deleteAccount(account.id)
        // Sus movimientos caen con ella, y los cargos que pagaban cambian en el servidor.
        reloadAll(conCargos = true)
        reloadReferences()
    }

    /**
     * «Actualizar saldo»: apunta hoy un ajuste para que el saldo de la cuenta sea [actual]. Con el mismo [id], repetirlo no lo
     * apunta dos veces. Si falla se recarga igual: si se guardó y se perdió la respuesta, el saldo nuevo ya se ve.
     */
    suspend fun adjustBalance(account: Account, actual: Long, id: String): Unit = escritura(::sinPantalla) {
        val ajuste = BalanceAdjustment.draft(account, balance(account), actual, today(), categories) ?: return@escritura
        val guardado = guardarYRecargar(::reloadAll) { service.addMovement(ajuste.copy(id = id), household.id).also { Guardado.apunta(id) } }
        ofreceQuitar(R.string.deshacer_saldo_actualizado, listOf(guardado))
    }

    suspend fun add(draft: MovementDraft): Unit = escritura(::sinPantalla) {
        val guardado = apunta(draft)
        ofreceQuitar(if (guardado.isExpense) R.string.deshacer_gasto_apuntado else R.string.deshacer_ingreso_apuntado, listOf(guardado))
    }

    /** Lo de [add], sin ofrecer deshacerlo. */
    private suspend fun apunta(draft: MovementDraft): Movement {
        val guardado = service.addMovement(draft, household.id)
        Guardado.apunta(draft.id)
        reloadAll()
        return guardado
    }

    /** Las dos patas de una transferencia (o el pago de una tarjeta): se guardan las dos o ninguna, y repetirla no duplica. */
    suspend fun transfer(draft: com.savethemoney.android.data.TransferDraft): Unit = escritura(::sinPantalla) {
        val patas = try {
            service.addTransfer(draft, household.id)
        } catch (e: AppError) {
            // Puede que ya estuviera guardada (con otros datos): se recarga para que se vea detrás del aviso.
            reloadAll()
            throw e
        }
        reloadAll()
        Guardado.apunta(*patas.map { it.id }.toTypedArray())
        ofreceQuitar(if (account(draft.toAccountId)?.kind == AccountKind.CreditCard) R.string.deshacer_pago_apuntado else R.string.deshacer_transferencia_apuntada, patas)
    }

    /** Una compra o venta y, con [cash], su movimiento en la cuenta: los dos o ninguno, y repetirla no duplica. */
    suspend fun addTrade(trade: InvestmentTrade, cash: TradeCash?) {
        addTrade(trade, cash, null)
    }

    /**
     * Lo mismo y, con [plan], la aportación mensual que sale de la compra. false si la compra ha quedado apuntada pero el plan no: repetirlo
     * todo no la duplica, pero tampoco hace falta.
     */
    suspend fun addTrade(trade: InvestmentTrade, cash: TradeCash?, plan: InvestmentPlan?): Boolean = escritura(::sinPantalla) {
        val guardada = try {
            investments.apunta(trade, cash)
        } finally {
            // Saldos y movimientos al día; también si falla, por si se guardó y no llegó la respuesta.
            if (cash != null) reloadAll()
        }
        if (plan != null) {
            try {
                investments.save(plan)
            } catch (_: AppError) {
                // Tras el fallo se ha vuelto a leer: si está, solo se perdió la respuesta.
            }
        }
        val suyo = plan?.let { investments.plans.firstOrNull { p -> p.id == it.id } }
        ofreceQuitar(guardada, suyo, conCuenta = cash != null)
        plan == null || suyo != null
    }

    suspend fun update(movement: Movement) { update(listOf(movement)) }

    /** Guarda varios movimientos ya cambiados (edición masiva, «cambiar similares»). Recarga una vez al final. */
    suspend fun update(movements: List<Movement>): Unit = escritura(::sinPantalla) {
        if (movements.isEmpty()) return@escritura
        try {
            // Guardar una pata de transferencia cambia también la otra (importe y día): si la otra también está en la lista,
            // se guarda sobre su versión nueva, que ya trae lo mismo, en vez de fallar como si la hubiera cambiado otro dispositivo.
            val versions = mutableMapOf<String, String?>()
            movements.forEach { m ->
                val saved = service.updateMovement(if (m.id in versions) m.copy(updatedAt = versions[m.id]) else m)
                if (saved.id == tappedMovement?.id) tappedMovement = saved
                val pairs = movements.filter { it.transferId != null && it.transferId == saved.transferId && it.id != saved.id }
                if (pairs.isNotEmpty()) service.movements(household.id, pairs.map { it.id }).forEach { versions[it.id] = it.updatedAt }
            }
        } catch (e: AppError.MovementChanged) {
            // Otro dispositivo lo cambió antes: se recarga (también el que está abierto) para que se vea lo nuevo detrás del aviso.
            reloadAll(conCargos = true)
            try {
                tappedMovement = tappedMovement?.let { service.movements(household.id, listOf(it.id)).firstOrNull() }
            } catch (_: AppError) {
            }
            throw e
        }
        // Al cambiar varios, las filas cambian a la vez y no hay una que buscar.
        movements.singleOrNull()?.let { Guardado.apunta(it.id) }
        reloadAll(conCargos = true)
    }

    /** Los movimientos que se están borrando: su fila se cierra ya y, si no se puede, vuelve. */
    var borrando by mutableStateOf(emptySet<String>())
        private set

    /** Quita las filas de [borrados] en el acto; [block] los borra en el servidor. */
    internal suspend fun cerrando(borrados: List<Movement>, block: suspend () -> Unit) {
        val transferencias = borrados.mapNotNull { it.transferId }.toSet()
        val ids = borrados.map { it.id }.toSet() + list.rows.filter { it.transferId in transferencias }.map { it.id }
        borrando = borrando + ids
        try {
            block()
            // Aunque falle la recarga, ya no están.
            turns.changed(::list, list.copy(rows = list.rows.filter { it.id !in ids }))
            dePagos = dePagos - ids
            reloadAll(conCargos = true)
        } catch (e: AppError) {
            // De varios puede que alguno sí se borrara: al volver las filas, que no vuelva la suya.
            reloadAll(conCargos = true)
            throw e
        } finally {
            borrando = borrando - ids
        }
    }

    /** Borra varios a la vez (sin «Deshacer»: la pantalla pide confirmación antes). Una pata de transferencia se lleva la otra. */
    suspend fun delete(movements: List<Movement>): Unit = escritura(::sinPantalla) {
        val transfers = mutableSetOf<String>()
        cerrando(movements) {
            movements.forEach { m ->
                val transferId = m.transferId
                if (transferId == null) service.deleteMovement(m.id) else if (transfers.add(transferId)) service.deleteTransfer(transferId)
            }
            if (movements.any { it.id == tappedMovement?.id || (it.transferId != null && it.transferId == tappedMovement?.transferId) }) {
                tappedMovement = null
            }
        }
    }

    /** La cuenta que sale elegida al apuntar: la predeterminada o la primera activa. */
    val defaultAccount: Account? get() = accounts.defaultAccount()

    /** Etiquetas y beneficiarios usados, para sugerir al escribir. */
    val knownTags: List<String> get() = MovementTags.all(recent)
    val knownPayees: List<String> get() = Payee.all(recent)

    /** Lo que pagaba cada movimiento que se está borrando, por si hay que repetirlo ([borra]). */
    internal val antesDeBorrar = mutableMapOf<String, AntesDeBorrar>()

    /** Una pata de transferencia se borra con la otra y sin «Deshacer», que solo volvería a apuntar una. */
    suspend fun delete(movement: Movement): Unit = escritura(::sinPantalla) {
        val transferId = movement.transferId
        if (transferId != null) {
            cerrando(listOf(movement)) {
                service.deleteTransfer(transferId)
                if (movement.id == tappedMovement?.id) tappedMovement = null
            }
            return@escritura deshacer.olvida()
        }
        borra(movement)
    }

    /** Varios movimientos de golpe (CSV). Las transferencias van por [transfer]. */
    suspend fun importMovements(drafts: List<MovementDraft>): ImportResult =
        escritura(::sinPantalla) { service.importMovements(drafts, household.id).also { reloadAll() } }

    /**
     * Una categoría sin versión ([BudgetCategory.updatedAt]) aún no se ha leído del servidor: es un alta, con el id que le dio
     * el formulario, y guardarla otra vez con el mismo no crea otra. Con versión es un cambio sobre esa versión.
     */
    suspend fun save(category: BudgetCategory): Unit = escritura(::sinPantalla) {
        category.issue(categories)?.let { throw AppError.InvalidInput(it) }
        val saved = try {
            if (category.updatedAt == null) service.createCategory(category) else service.updateCategory(category)
        } catch (e: AppError) {
            // Si otro dispositivo la cambió antes, se recarga para que se vea lo nuevo detrás del aviso.
            reloadAfterSave { reloadCategories() }
            throw e
        }
        Guardado.apunta(saved.id)
        // Se ve ya, aunque falle la recarga.
        turns.changed(::categories, categories.filter { it.id != category.id && it.id != saved.id } + saved)
        reloadAfterSave { reloadCategories() }?.let { turns.changed(::error, it) }
    }

    suspend fun delete(category: BudgetCategory): Unit = escritura(::sinPantalla) {
        service.deleteCategory(category.id)
        turns.changed(::categories, categories.filter { it.id != category.id })
        reloadAfterSave { reloadCategories() }?.let { turns.changed(::error, it) }
        reloadAll()
        reloadReferences()
    }

    /** El CSV con todos los movimientos del hogar, listo para Excel. */
    suspend fun exportCsv(): ByteArray =
        MovementsCsv.bytes(service.movements(household.id, LocalDate.of(1900, 1, 1), LocalDate.of(2999, 12, 31)), accounts, categories)

    /** Borra todo lo apuntado en el hogar y vuelve a cargar. */
    suspend fun resetHousehold(): Unit = escritura(::sinPantalla) {
        service.resetHousehold(household.id)
        load()
    }

    /** Tras guardar. Nunca lanza: lo guardado sigue guardado y, si falla, [error] lo dice como problema de carga. */
    private suspend fun reloadAccounts() {
        reloadAfterSave { fetchAccounts() }?.let { turns.changed(::error, it) }
    }

    /**
     * Como [reloadAccounts], con los movimientos. Con [conCargos], tras cambiar o borrar movimientos: el servidor cambia el
     * cargo que pagaban (su importe, ORC-465, o vuelve a «por pagar», ORC-490) y hay que leerlo para no enseñar el de antes.
     */
    internal suspend fun reloadAll(conCargos: Boolean = false) {
        reloadAfterSave {
            fetchAccounts()
            val turn = turns.next()
            turns.store(::recent, service.movements(household.id, null, RECENT_LIMIT), turn)
            // Pagos fijos: apunta los cargos que han llegado y empareja los que ya entraron por CSV.
            planning.syncCharges(recent, reread = conCargos)
        }?.let { turns.changed(::error, it) }
        releeDePagos()
        // Lo cambiado puede estar en una página de la lista que no entra en [recent].
        reloadList()
    }

    /**
     * Tras borrar una cuenta o una categoría. El servidor deja sin ella (`on delete set null`, con versión nueva) los pagos
     * fijos, las metas, las inversiones, sus aportaciones y las tarjetas que la usaban, y el presupuesto pierde su límite.
     * Se recargan para que la siguiente edición no dé un falso «ha cambiado en otro dispositivo». Cada carga guarda su error.
     */
    private suspend fun reloadReferences() {
        planning.load()
        budgets.load()
        cards.load(accounts, balances, categories)
        investments.load()
    }

    private suspend fun fetchAccounts() {
        val turn = turns.next()
        val newAccounts = service.accounts(household.id)
        val newBalances = service.balances(household.id)
        turns.store(::accounts, newAccounts, turn)
        turns.store(::balances, newBalances, turn)
        cards.load(accounts, balances, categories)
    }

    private suspend fun reloadCategories() {
        val turn = turns.next()
        turns.store(::categories, service.categories(household.id), turn)
    }

    /**
     * Gasto nuevo en una tarjeta: lo apunta y, según [purchase], lo aplaza con el TIN de la tarjeta
     * o crea su pago fijo. Se valida todo antes de guardar nada. Si el gasto se guarda y lo segundo no, el «Deshacer» es del gasto,
     * que es lo que se ha apuntado, y el formulario dice qué falta. Si solo se perdió la respuesta, se sigue como si hubiera salido.
     */
    suspend fun addCardPurchase(draft: MovementDraft, purchase: CardPurchase): Unit = escritura(::sinPantalla) {
        draft.issue?.let { throw AppError.InvalidInput(it) }
        val rate = cards.terms[draft.accountId]?.installmentRate ?: 14.0
        val check = Movement("", household.id, draft.accountId, draft.categoryId, draft.bookedOn.toString(), draft.amountMinor, draft.description)
        when (purchase) {
            is CardPurchase.Installments -> CardPurchase.installment(check, purchase.months, rate).issue
            is CardPurchase.Recurring -> CardPurchase.series(check, purchase.recurrence).issue
            CardPurchase.Normal -> null
        }?.let { throw AppError.InvalidInput(it) }
        val movement = service.addMovement(draft, household.id)
        var aplazado: CardInstallment? = null
        var fijo: RecurringSeries? = null
        var falta: String? = null
        when (purchase) {
            is CardPurchase.Installments -> aplazado = try {
                service.saveInstallment(CardPurchase.installment(movement, purchase.months, rate))
            } catch (e: AppError) {
                // Puede que se guardara y se perdiera la respuesta: entonces está hecho.
                val hay = try {
                    service.cardInstallments(household.id).firstOrNull { it.movementId == movement.id }
                } catch (_: AppError) {
                    null
                }
                if (hay == null) falta = "El gasto se ha guardado, pero no se ha podido aplazar: ${e.message}"
                hay
            }
            is CardPurchase.Recurring -> {
                val nuevo = CardPurchase.series(movement, purchase.recurrence)
                val fallo = try {
                    planning.save(nuevo)
                    null
                } catch (e: AppError) {
                    e
                }
                // Si falla, se ha vuelto a leer: si el pago fijo está, solo se perdió la respuesta.
                fijo = planning.series.firstOrNull { it.id == nuevo.id }
                if (fijo == null && fallo != null) falta = "El gasto se ha guardado, pero no se ha podido crear el pago fijo: ${fallo.message}"
            }
            CardPurchase.Normal -> Unit
        }
        reloadAll()
        Guardado.apunta(movement.id)
        // El servidor borra el aplazado con su movimiento; sin pago fijo, deshacer quita solo el gasto.
        ofreceQuitar(movement, aplazado, fijo)
        falta?.let { throw AppError.InvalidInput(it) }
    }

    /** Confirma un pago fijo pendiente: crea su movimiento y recarga saldos y movimientos. */
    suspend fun confirm(item: PendingCharge, draft: MovementDraft): Unit = escritura(::sinPantalla) {
        val movimiento = planning.confirm(item, draft)
        reloadAll()
        if (movimiento == null) return@escritura deshacer.olvida()
        val texto = if (item.series.kind == RecurringKind.Income) R.string.pagos_marcado_como_cobrado else R.string.pagos_marcado_como_pagado
        deshacer.ofrece(texto, item.series.trimmedName) { undoPaid(PaidCharge(item.id, movimiento.id, movimiento.updatedAt)) }
    }

    /** Los pagos se marcan y se deshacen de uno en uno, aunque se toquen dos seguidos. */
    internal val pagando = Mutex()

    /** Marca un pago fijo como pagado, con su «Deshacer», y recarga saldos y movimientos. Nulo si no hay nada que deshacer. */
    suspend fun markPaid(payment: ScheduledPayment, accountId: String): PaidCharge? = escritura(::sinPantalla) {
        pagando.withLock { planning.markPaid(payment, accountId) }.also { paid ->
            val texto = if (payment.amount > 0) R.string.pagos_marcado_como_cobrado else R.string.pagos_marcado_como_pagado
            val nombre = payment.series.trimmedName
            if (paid == null) deshacer.avisa(texto, nombre, payment.id) else deshacer.ofrece(texto, nombre, payment.id) { undoPaid(paid) }
            reloadAll()
        }
    }

    /** «Deshacer» de [markPaid]. */
    suspend fun undoPaid(paid: PaidCharge): Unit = escritura(::sinPantalla) {
        guardarYRecargar({ reloadAll(conCargos = true) }) { pagando.withLock { planning.undo(paid) } }
    }

    companion object {
        /** Movimientos recientes que se cargan para resúmenes, sugerencias y pagos fijos (la lista va por páginas). */
        private const val RECENT_LIMIT = 500

        /** Movimientos por petición al pedirlos por id, para que la dirección no se haga demasiado larga. */
        private const val POR_TANDA = 100

        /** Filas por página de la lista de Movimientos. */
        const val LIST_PAGE_SIZE = 200
    }
}

/** Lo que se ve en la lista de Movimientos: de qué cuenta (nula: todas), qué se busca y las filas cargadas, en el orden del servidor. */
data class MovementList(
    val accountId: String? = null,
    val search: String = "",
    val rows: List<Movement> = emptyList(),
    /** Puede haber más en el servidor: la última página llegó llena. */
    val hasMore: Boolean = false,
)

/** Fechas en español con los textos del diseño ("Hoy", "3 de noviembre", "5 nov 2026"). */
object Fechas {
    private val meses = listOf(
        "enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre",
    )

    fun mes(d: LocalDate): String = meses[d.monthValue - 1]
    fun mesTitulo(d: LocalDate): String = mes(d).replaceFirstChar { it.uppercase() }
    fun corto(d: LocalDate) = "${d.dayOfMonth} ${mes(d).take(3)}"

    /** Cabecera de grupo: "Hoy", "Ayer", "3 de noviembre", y el año si no es el actual. */
    fun dia(d: LocalDate, hoy: LocalDate): String = when (d) {
        hoy -> "Hoy"
        hoy.minusDays(1) -> "Ayer"
        else -> "${d.dayOfMonth} de ${mes(d)}" + if (d.year != hoy.year) " de ${d.year}" else ""
    }

    /** "31 dic"; con el año si queda a once meses o más, cuando el mes solo ya no dice cuál es. */
    fun cercana(d: LocalDate, hoy: LocalDate): String =
        if (abs(ChronoUnit.MONTHS.between(hoy, d)) >= 11) "${corto(d)} ${d.year}" else corto(d)

    private val semana = listOf("Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado", "Domingo")

    /** Cabecera de grupo con su día de la semana: "Hoy", "Ayer", "Sábado, 19 de diciembre". */
    fun diaLargo(d: LocalDate, hoy: LocalDate): String =
        if (d == hoy || d == hoy.minusDays(1)) dia(d, hoy) else "${semana[d.dayOfWeek.value - 1]}, ${dia(d, hoy)}"

    /** "Miércoles 23". */
    fun diaSemana(d: LocalDate): String = "${semana[d.dayOfWeek.value - 1]} ${d.dayOfMonth}"

    /** "18 de diciembre", también si es hoy; con el año si no es el actual. */
    fun fecha(d: LocalDate, hoy: LocalDate): String = "${d.dayOfMonth} de ${mes(d)}" + if (d.year != hoy.year) " de ${d.year}" else ""

    /** "viernes 18 de diciembre", para dentro de una frase. */
    fun diaCompleto(d: LocalDate, hoy: LocalDate): String = "${semana[d.dayOfWeek.value - 1].lowercase()} ${fecha(d, hoy)}"

    /** "21 a 27 dic" o "28 dic a 3 ene": la semana que empieza ese lunes. */
    fun semana(lunes: LocalDate): String {
        val domingo = lunes.plusDays(6)
        return (if (lunes.month == domingo.month) "${lunes.dayOfMonth}" else corto(lunes)) + " a " + corto(domingo)
    }

    /** "Hoy, 5 nov 2026" o "3 nov 2026". */
    fun largo(d: LocalDate, hoy: LocalDate): String = (if (d == hoy) "Hoy, " else "") + "${corto(d)} ${d.year}"

    /** "03/10/2026", como en la vista previa del CSV. */
    fun numerica(d: LocalDate): String = "%02d/%02d/%d".format(d.dayOfMonth, d.monthValue, d.year)
}

/** Icono del diseño para el nombre de símbolo que guarda la base de datos. */
fun iconoCategoria(category: BudgetCategory?): Icono = when (category?.icon) {
    "banknote" -> if (category.kind == CategoryKind.Income) StmIcons.work else StmIcons.savings
    "plus.circle" -> StmIcons.add
    "house" -> StmIcons.home
    "cart" -> Iconos.cart
    "bag" -> Iconos.tag
    "bolt" -> StmIcons.bolt
    "car" -> StmIcons.directionsCar
    "cross.case" -> Iconos.heart
    "shield" -> Iconos.shield
    "building.columns" -> StmIcons.accountBalance
    "exclamationmark.triangle" -> Iconos.triangleAlert
    "doc.text" -> StmIcons.description
    "fork.knife" -> Iconos.utensils
    "ticket" -> Iconos.music
    "airplane" -> StmIcons.flight
    "repeat" -> StmIcons.subscriptions
    "chart.line.uptrend.xyaxis" -> StmIcons.trendingUp
    "creditcard" -> StmIcons.creditCard
    "arrow.left.arrow.right" -> StmIcons.syncAlt
    "bus" -> Iconos.bus
    "tv" -> Iconos.tv
    "dumbbell" -> Iconos.dumbbell
    "gift" -> Iconos.gift
    "heart" -> Iconos.heart
    "drop" -> Iconos.droplets
    "wifi" -> Iconos.wifi
    "cloud" -> Iconos.cloud
    "briefcase" -> Iconos.briefcase
    "umbrella" -> Iconos.umbrella
    "flag" -> Iconos.flag
    "newspaper" -> Iconos.newspaper
    else -> StmIcons.category
}

fun iconoCuenta(kind: AccountKind): Icono = when (kind) {
    AccountKind.Checking -> Iconos.wallet
    AccountKind.Savings -> StmIcons.savings
    AccountKind.CreditCard -> StmIcons.creditCard
    AccountKind.Investment -> Iconos.briefcase
    AccountKind.Loan -> Iconos.landmark
    AccountKind.Cash -> Iconos.banknote
    AccountKind.Other -> Iconos.wallet
}
