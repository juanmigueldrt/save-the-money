package com.savethemoney.android.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.math.sign

// Finance.swift y FinanceService de STMCore, con los mismos nombres de columna que Supabase.

@Serializable
enum class AccountKind {
    @SerialName("checking") Checking,
    @SerialName("savings") Savings,
    @SerialName("credit_card") CreditCard,
    @SerialName("cash") Cash,
    @SerialName("investment") Investment,
    @SerialName("loan") Loan,
    @SerialName("other") Other;

    val isLiability: Boolean get() = this == CreditCard || this == Loan
}

/** Cuenta de un hogar. `ownerId` nulo significa compartida. */
@Serializable
data class Account(
    val id: String,
    @SerialName("household_id") val householdId: String,
    val name: String,
    val kind: AccountKind = AccountKind.Checking,
    val currency: String = Region.CURRENCY,
    @SerialName("opening_balance_minor") val openingMinor: Long = 0,
    @SerialName("owner_id") val ownerId: String? = null,
    @SerialName("archived_at") val archivedAt: String? = null,
    /** Cuándo se dio de alta: el saldo inicial es el que tenía ese día. Null si no se sabe: cuenta desde siempre. */
    @SerialName("created_at") val createdAt: String? = null,
    /** La que sale elegida al apuntar un movimiento. */
    @SerialName("is_default") val isDefault: Boolean = false,
    /** Si suma en el patrimonio neto. */
    @SerialName("include_in_net_worth") val includeInNetWorth: Boolean = true,
    /** Versión de la fila: el `updated_at` del servidor tal cual llegó (como [Movement.updatedAt]). Se devuelve igual al cambiarla. */
    @SerialName("updated_at") val updatedAt: String? = null,
    /** Solo en las de tipo «Inversión»: qué incluye su saldo, tal cual llega ("cash" o "everything"). Nulo = sin contestar. */
    @SerialName("balance_includes") val balanceIncludes: String? = null,
) {
    val isArchived: Boolean get() = archivedAt != null

    /** Un valor que esta versión no conoce cuenta como sin contestar: no se infla el patrimonio. */
    val investmentBalance: InvestmentBalance? get() = InvestmentBalance.entries.firstOrNull { it.wire == balanceIncludes }
}

/**
 * Qué incluye el saldo de una cuenta de tipo «Inversión» (regla del patrimonio:
 * docs/decisiones/patrimonio-con-inversiones.md). Sin contestar se trata como [Everything].
 */
enum class InvestmentBalance(val wire: String) {
    /** Solo el efectivo sin invertir: suman el saldo y la cartera. */
    Cash("cash"),

    /** Todo, también lo invertido: el saldo no suma; suma la cartera. */
    Everything("everything"),
}

@Serializable
enum class CategoryKind(val title: String) {
    @SerialName("income") Income("Ingreso"),
    @SerialName("expense") Expense("Gasto"),
    @SerialName("transfer") Transfer("Transferencia"),
}

@Serializable
enum class BudgetGroup(val title: String) {
    @SerialName("needs") Needs("Necesidades"),
    @SerialName("wants") Wants("Deseos"),
    @SerialName("savings") Savings("Ahorro"),
}

@Serializable
data class BudgetCategory(
    val id: String,
    @SerialName("household_id") val householdId: String,
    val name: String,
    val kind: CategoryKind = CategoryKind.Expense,
    @SerialName("budget_group") val budgetGroup: BudgetGroup? = null,
    val icon: String? = null,
    /** Versión de la fila: el `updated_at` del servidor tal cual llegó (como [Movement.updatedAt]). Se devuelve igual al cambiarla. */
    @SerialName("updated_at") val updatedAt: String? = null,
) {
    val trimmedName: String get() = name.trim()

    /** Qué falla antes de guardarla, mirando también las demás categorías del hogar. */
    fun issue(among: List<BudgetCategory>): String? {
        if (trimmedName.isEmpty()) return "Ponle un nombre a la categoría."
        if (trimmedName.length > MAX_NAME) return "El nombre es demasiado largo (máximo $MAX_NAME letras)."
        if (kind != CategoryKind.Expense && budgetGroup != null) return "Sólo los gastos van en un grupo del 50/30/20."
        val repeated = among.any {
            it.id != id && it.householdId == householdId && it.kind == kind && it.trimmedName.equals(trimmedName, ignoreCase = true)
        }
        return if (repeated) "Ya hay una categoría de ${kind.title.lowercase()} con ese nombre." else null
    }

    companion object {
        const val MAX_NAME = 40

        /** Las mismas que crea el servidor para cada hogar nuevo. */
        fun defaults(householdId: String): List<BudgetCategory> {
            val e = CategoryKind.Expense
            val n = BudgetGroup.Needs
            val w = BudgetGroup.Wants
            val s = BudgetGroup.Savings
            return listOf(
                Triple("Nómina", CategoryKind.Income, null) to "banknote",
                Triple("Otros ingresos", CategoryKind.Income, null) to "plus.circle",
                Triple("Vivienda", e, n) to "house",
                Triple("Supermercado", e, n) to "cart",
                Triple("Suministros", e, n) to "bolt",
                Triple("Transporte", e, n) to "car",
                Triple("Salud", e, n) to "cross.case",
                Triple("Seguros", e, n) to "shield",
                Triple("Impuestos", e, n) to "building.columns",
                Triple("Multas y sanciones", e, n) to "exclamationmark.triangle",
                Triple("Tasas y trámites", e, n) to "doc.text",
                Triple("Restaurantes", e, w) to "fork.knife",
                Triple("Ocio", e, w) to "ticket",
                Triple("Compras", e, w) to "bag",
                Triple("Viajes", e, w) to "airplane",
                Triple("Suscripciones", e, w) to "repeat",
                Triple("Ahorro", e, s) to "banknote",
                Triple("Inversión", e, s) to "chart.line.uptrend.xyaxis",
                Triple("Deudas", e, s) to "creditcard",
                Triple("Transferencia entre cuentas", CategoryKind.Transfer, null) to "arrow.left.arrow.right",
            ).map { (row, icon) ->
                BudgetCategory(UUID.randomUUID().toString(), householdId, row.first, row.second, row.third, icon)
            }
        }
    }
}

/** Lo que el patrimonio necesita de un movimiento: en qué cuenta, qué día y cuánto. */
interface AccountAmount {
    val accountId: String
    val day: LocalDate
    val amountMinor: Long
}

/**
 * Un movimiento con sólo lo que usa el patrimonio (ORC-149): la descarga completa pesa un tercio que con todas las
 * columnas. [id] sólo sirve para pedir la página siguiente.
 */
@Serializable
data class MovementAmount(
    val id: String,
    @SerialName("account_id") override val accountId: String,
    @SerialName("booked_on") val bookedOn: String,
    @SerialName("amount_minor") override val amountMinor: Long,
) : AccountAmount {
    @kotlinx.serialization.Transient override val day: LocalDate = LocalDate.parse(bookedOn.take(10))

    constructor(movement: Movement) : this(movement.id, movement.accountId, movement.bookedOn, movement.amountMinor)
}

/** Movimiento de una cuenta. Importe negativo = gasto, positivo = ingreso. */
@Serializable
data class Movement(
    val id: String,
    @SerialName("household_id") val householdId: String,
    @SerialName("account_id") override val accountId: String,
    @SerialName("category_id") val categoryId: String? = null,
    @SerialName("booked_on") val bookedOn: String,
    @SerialName("amount_minor") override val amountMinor: Long,
    val description: String,
    val notes: String? = null,
    @SerialName("import_hash") val importHash: String? = null,
    /** No cuenta en presupuesto, informes ni flujo (sí en el saldo). */
    val excluded: Boolean = false,
    /** Cuándo se marcó como revisado (ISO 8601); nulo = sin revisar. */
    @SerialName("reviewed_at") val reviewedAt: String? = null,
    /** A quién se paga o quién paga. */
    val payee: String? = null,
    /** Etiquetas en minúsculas, sin «#». */
    val tags: List<String> = emptyList(),
    /** Versión de la fila: el `updated_at` del servidor tal cual llegó, sin convertirlo a fecha. Se devuelve igual al cambiar el movimiento. */
    @SerialName("updated_at") val updatedAt: String? = null,
    /**
     * El mismo en las dos patas de una transferencia (la salida es la negativa); nulo en el resto de movimientos y en las
     * transferencias apuntadas antes de que existiera. Lo pone el servidor al crearla; no se cambia.
     */
    @SerialName("transfer_id") val transferId: String? = null,
    /** La compra o venta que lo apuntó, si salió de una. Lo pone el servidor; no se cambia. */
    @SerialName("trade_id") val tradeId: String? = null,
) : AccountAmount {
    /** Se analiza una vez al crear el movimiento: los informes la leen miles de veces. */
    @kotlinx.serialization.Transient override val day: LocalDate = LocalDate.parse(bookedOn.take(10))
    val isExpense: Boolean get() = amountMinor < 0
    val isReviewed: Boolean get() = reviewedAt != null

    fun toDraft() = MovementDraft(accountId, categoryId, day, amountMinor, description, notes, importHash, excluded, payee, tags)
}

/**
 * Lo que se apunta o se importa, antes de guardarlo. [id] lo genera la app una vez por formulario: reintentar tras un
 * fallo de red no apunta el movimiento dos veces.
 */
data class MovementDraft(
    val accountId: String,
    val categoryId: String? = null,
    val bookedOn: LocalDate,
    val amountMinor: Long,
    val description: String,
    val notes: String? = null,
    val importHash: String? = null,
    val excluded: Boolean = false,
    val payee: String? = null,
    val tags: List<String> = emptyList(),
    val id: String = UUID.randomUUID().toString(),
) {
    /** Problema que impide guardarlo, en español, o nulo si es válido. */
    val issue: String? get() {
        val text = description.trim()
        return when {
            text.isEmpty() -> "Escribe un concepto."
            text.length > 200 -> "El concepto es demasiado largo (máximo 200 caracteres)."
            amountMinor == 0L -> "El importe no puede ser cero."
            notes != null && notes.length > 500 -> "Las notas son demasiado largas (máximo 500 caracteres)."
            payee != null && payee.trim().length > 80 -> "El beneficiario es demasiado largo (máximo 80 caracteres)."
            else -> MovementTags.issue(tags)
        }
    }
}

/**
 * Una transferencia entre dos cuentas, antes de guardarla: sale [amountMinor] (siempre positivo) de una y entra en la otra.
 * Por ejemplo el pago de una tarjeta. [id] lo genera la app una vez por formulario: reintentar tras un fallo de red no duplica.
 */
data class TransferDraft(
    val id: String,
    val fromAccountId: String,
    val toAccountId: String,
    val categoryId: String? = null,
    val bookedOn: LocalDate,
    val amountMinor: Long,
    val fromDescription: String,
    val toDescription: String,
    val notes: String? = null,
    val excluded: Boolean = false,
    val payee: String? = null,
    val tags: List<String> = emptyList(),
) {
    /** Las dos patas: la salida de una cuenta y la entrada en la otra. */
    val legs: List<MovementDraft> get() = listOf(
        MovementDraft(fromAccountId, categoryId, bookedOn, -amountMinor, fromDescription, notes, excluded = excluded, payee = payee, tags = tags),
        MovementDraft(toAccountId, categoryId, bookedOn, amountMinor, toDescription, notes, excluded = excluded, payee = payee, tags = tags),
    )

    /** Problema que impide guardarla, en español, o nulo si es válida. */
    val issue: String? get() = when {
        fromAccountId == toAccountId -> "Elige dos cuentas distintas."
        amountMinor <= 0L -> "El importe tiene que ser mayor que cero."
        else -> legs.firstNotNullOfOrNull { it.issue }
    }

    companion object {
        /** Lo que ve quien repite una transferencia ya guardada después de cambiar cuenta, importe o día. */
        const val STORED_WITH_OTHER_DATA = "Esto ya se guardó con otros datos. Cierra el formulario y revisa lo guardado antes de repetirlo."

        /** Lo que ve quien cambia o borra una pata cuando la otra no se puede cambiar con ella. */
        const val OTHER_LEG_LOCKED = "No se puede cambiar la otra parte de la transferencia. Recarga e inténtalo de nuevo."
    }
}

data class AccountDraft(
    val name: String,
    val kind: AccountKind = AccountKind.Checking,
    val openingMinor: Long = 0,
    val ownerId: String? = null,
    /** Lo genera la app una vez por formulario: reintentar el alta con el mismo no crea otra cuenta. */
    val id: String = UUID.randomUUID().toString(),
) {
    val trimmedName: String get() = name.trim()

    val issue: String? get() = when {
        trimmedName.isEmpty() -> "Ponle un nombre a la cuenta."
        trimmedName.length > 60 -> "El nombre es demasiado largo (máximo 60 caracteres)."
        else -> null
    }
}

/** «Actualizar saldo»: escribes lo que hay de verdad en la cuenta y se apunta un ajuste por la diferencia. */
object BalanceAdjustment {
    const val DESCRIPTION = "AJUSTE DE SALDO"

    /**
     * El movimiento de ajuste, o nulo si el saldo ya coincide.
     * Va con la categoría de transferencia (si la hay) para que no cuente como gasto ni ingreso.
     */
    fun draft(account: Account, current: Long, actual: Long, day: LocalDate, categories: List<BudgetCategory>): MovementDraft? {
        val difference = actual - current
        if (difference == 0L) return null
        val transfer = categories.firstOrNull { it.kind == CategoryKind.Transfer && it.householdId == account.householdId }
            ?: categories.firstOrNull { it.kind == CategoryKind.Transfer }
        return MovementDraft(account.id, transfer?.id, day, difference, DESCRIPTION)
    }
}

data class ImportResult(val inserted: Int, val duplicates: Int)

/**
 * Saldo al final de cada uno de los últimos [months] meses, el más antiguo primero:
 * se parte del saldo actual y se deshacen los movimientos posteriores.
 */
fun monthEndBalances(current: Long, movements: List<Movement>, today: LocalDate, months: Int = 6): List<Long> =
    (months - 1 downTo 0).map { back ->
        val end = today.minusMonths(back.toLong()).withDayOfMonth(1).plusMonths(1)
        current - movements.filter { !it.day.isBefore(end) }.sumOf { it.amountMinor }
    }

/** Cuentas, saldos, categorías y movimientos de un hogar (FinanceService de iOS). */
interface FinanceService {
    /**
     * Borra la fila [id] solo si sigue en la versión [seen]; la comprobación va en el mismo borrado. Si ya no está, no hace nada; si
     * ha cambiado, falla con [AppError.MovementChanged] (docs/decisiones/deshacer.md).
     */
    suspend fun deleteUnchanged(table: UndoTable, id: String, seen: String)

    /** Borra todo lo apuntado en el hogar (RPC `reset_household`). */
    suspend fun resetHousehold(householdId: String)

    suspend fun accounts(householdId: String): List<Account>
    suspend fun balances(householdId: String): Map<String, Long>
    suspend fun createAccount(draft: AccountDraft, householdId: String): Account
    suspend fun updateAccount(account: Account): Account

    /** Qué incluye el saldo de una cuenta de inversión, sobre la versión de [account]; nulo la deja sin contestar. */
    suspend fun setBalanceIncludes(account: Account, includes: InvestmentBalance?): Account
    suspend fun deleteAccount(accountId: String)

    suspend fun categories(householdId: String): List<BudgetCategory>
    suspend fun createCategory(category: BudgetCategory): BudgetCategory
    suspend fun updateCategory(category: BudgetCategory): BudgetCategory
    suspend fun deleteCategory(categoryId: String)

    suspend fun movements(householdId: String, accountId: String?, limit: Int): List<Movement>

    /**
     * Una página de la lista de movimientos (ORC-85): más recientes primero por día y, dentro del día, por id descendente,
     * como mucho [limit], empezando justo después de [after] (la última fila de la página anterior). Con [accountId], sólo
     * los de esa cuenta; con [search], sólo los que encuentra la búsqueda.
     */
    suspend fun movements(householdId: String, accountId: String?, search: MovementSearch?, after: Movement?, limit: Int): List<Movement>

    /** Movimientos por id, sean o no de los más recientes. Los que ya no existen no vienen. */
    suspend fun movements(householdId: String, ids: List<String>): List<Movement>

    /** Movimientos de la cuenta desde ese día (incluido), más recientes primero, como mucho [limit]. */
    suspend fun movements(householdId: String, accountId: String, since: LocalDate, limit: Int): List<Movement>

    /**
     * Repetir la llamada con el mismo [MovementDraft.id] devuelve el movimiento ya guardado y no apunta nada nuevo (RPC
     * `create_movement`); si se repite con otra cuenta, otro importe u otro día falla con [TransferDraft.STORED_WITH_OTHER_DATA].
     */
    suspend fun addMovement(draft: MovementDraft, householdId: String): Movement

    /**
     * Guarda las dos patas de una transferencia (primero la salida), o ninguna si algo falla (RPC `create_transfer`).
     * Repetir la llamada con el mismo id devuelve las ya guardadas y no apunta nada nuevo; si se repite con otra cuenta,
     * otro importe u otro día falla con [TransferDraft.STORED_WITH_OTHER_DATA].
     */
    suspend fun addTransfer(draft: TransferDraft, householdId: String): List<Movement>

    /**
     * Solo cambia el movimiento si sigue en la versión leída ([Movement.updatedAt], RPC `update_movement`). Si otro
     * dispositivo lo cambió o lo borró antes, no guarda nada y falla con [AppError.MovementChanged]. Devuelve la versión nueva.
     */
    suspend fun updateMovement(movement: Movement): Movement
    suspend fun deleteMovement(movementId: String)

    /**
     * Borra las dos patas de una transferencia ([Movement.transferId]) en una sola llamada, o ninguna (RPC `delete_transfer`).
     * Si la otra pata ya no existe borra la que queda; si ya no queda ninguna no hace nada.
     */
    suspend fun deleteTransfer(transferId: String)

    /** Guarda varios de golpe. Los que ya estaban (misma huella en la cuenta) se ignoran. */
    suspend fun importMovements(drafts: List<MovementDraft>, householdId: String): ImportResult

    /** El presupuesto propio que empieza ese día, o nulo si aún no se ha hecho. */
    suspend fun budget(householdId: String, startingOn: LocalDate): Budget?

    /** El último presupuesto propio que empieza antes de ese día, para proponerlo. */
    suspend fun latestBudget(householdId: String, before: LocalDate): Budget?
    suspend fun saveBudget(budget: Budget): Budget

    /** Cuándo cobra quien ha entrado (nulo si aún no lo ha dicho). Es privado de cada persona. */
    suspend fun paySchedule(): PaySchedule?
    suspend fun savePaySchedule(schedule: PaySchedule): PaySchedule

    /** Presupuestos extra propios del hogar, el favorito primero. */
    suspend fun extraBudgets(householdId: String): List<ExtraBudget>
    suspend fun saveExtraBudget(budget: ExtraBudget): ExtraBudget
    suspend fun deleteExtraBudget(id: String)
    suspend fun movements(householdId: String, from: LocalDate, through: LocalDate): List<Movement>

    /**
     * Si hay algún movimiento anterior a [day] que cuente en los informes: los datos ya habían empezado. No cuentan los excluidos,
     * los de una categoría de [transferCategoryIds] ni, sin categoría, las transferencias enlazadas.
     */
    suspend fun hasMovementsBefore(householdId: String, day: LocalDate, transferCategoryIds: Set<String>): Boolean =
        movements(householdId, LocalDate.of(1900, 1, 1), day.minusDays(1)).any { m ->
            !m.excluded && (m.categoryId?.let { it !in transferCategoryIds } ?: (m.transferId == null))
        }

    /** Todos los movimientos del hogar con sólo cuenta, día e importe, para rehacer el patrimonio (ORC-149). */
    suspend fun movementAmounts(householdId: String): List<MovementAmount> =
        movements(householdId, LocalDate.of(1900, 1, 1), LocalDate.of(2999, 12, 31)).map(::MovementAmount)

    suspend fun recurringSeries(householdId: String): List<RecurringSeries>
    suspend fun createRecurring(series: RecurringSeries): RecurringSeries
    suspend fun updateRecurring(series: RecurringSeries): RecurringSeries
    suspend fun deleteRecurring(seriesId: String)

    /**
     * Cambia solo el icono de un pago fijo, si sigue en la versión leída; si no, [AppError.MovementChanged]. [createRecurring] y
     * [updateRecurring] no lo guardan ni lo quitan.
     */
    suspend fun setRecurringIcon(series: RecurringSeries, icon: String?): RecurringSeries

    /** Cargos propios de los pagos fijos (pendientes, confirmados y saltados). */
    suspend fun recurringCharges(householdId: String): List<RecurringCharge>

    /** Apunta cargos pendientes; los que ya existen (misma serie y día) se ignoran. */
    suspend fun createCharges(charges: List<RecurringCharge>): List<RecurringCharge>

    /** Crea el movimiento del cargo y lo marca como confirmado. Devuelve el movimiento. */
    suspend fun confirmCharge(chargeId: String, draft: MovementDraft): Movement

    /**
     * Enlaza el cargo con un movimiento que ya existe (confirmado) o lo salta. [charge] es el cargo tal como se leyó: solo se
     * cambia si sigue en esa versión ([RecurringCharge.updatedAt]); si no, [AppError.MovementChanged]. Devuelve el cargo con
     * su versión nueva.
     */
    suspend fun updateCharge(charge: RecurringCharge, status: ChargeStatus, transactionId: String?): RecurringCharge

    /**
     * Devuelve a «por pagar» el cargo que se vio pagado con [movementId] (nulo: sin movimiento) en la versión [seen] y con el
     * origen [origin]. Si el movimiento lo apuntó la app se borra; si ya estaba se queda, y no se vuelven a unir. Repetirlo no hace
     * nada más. Falla con [AppError.MovementChanged] si algo ha cambiado, también el origen: de él depende si se borra. Como las dos
     * de abajo, devuelve los cargos que cambian (docs/decisiones/pagos.md, ORC-490).
     */
    suspend fun unpayCharge(chargeId: String, movementId: String?, seen: String?, origin: MovementOrigin?): List<RecurringCharge>

    /** Lo mismo con el cargo que tenga [movementId]: «Deshacer» un pago recién marcado. Vacío si el movimiento ya no existe. */
    suspend fun undoCharge(movementId: String, seen: String?): List<RecurringCharge>

    /**
     * Vuelve a pagar el cargo con [movementId] y quita su rechazo. [origin] es el que se leyó en el cargo; [amount], el importe que
     * tenía, solo sin movimiento.
     */
    suspend fun relinkCharge(chargeId: String, movementId: String?, origin: MovementOrigin?, amount: Long?): List<RecurringCharge>

    /** De qué cargos se ha dicho que no es ese movimiento. */
    suspend fun chargeRejections(householdId: String, movementId: String): List<ChargeRejection>

    /** Los apunta para un movimiento propio; los que ya están se ignoran. */
    suspend fun addRejections(rejections: List<ChargeRejection>)
    suspend fun goals(householdId: String): List<Goal>
    suspend fun createGoal(goal: Goal): Goal
    suspend fun updateGoal(goal: Goal): Goal
    suspend fun deleteGoal(goalId: String)
    suspend fun contributions(householdId: String): List<GoalContribution>
    suspend fun addContribution(contribution: GoalContribution): GoalContribution
    suspend fun deleteContribution(contributionId: String)

    suspend fun creditCards(householdId: String): List<CreditCardTerms>

    /**
     * Crea o cambia las condiciones de una tarjeta (una por cuenta). Sin versión ([CreditCardTerms.updatedAt] nulo) es un alta:
     * repetirla devuelve las guardadas y, si ya había otras distintas, falla con [TransferDraft.STORED_WITH_OTHER_DATA]. Con
     * versión es un cambio: solo entra si siguen en esa versión; si no, [AppError.MovementChanged].
     */
    suspend fun saveCreditCard(terms: CreditCardTerms): CreditCardTerms
    suspend fun cardInstallments(householdId: String): List<CardInstallment>

    /**
     * Crea o cambia el aplazado de un movimiento (uno por movimiento), con las mismas reglas que [saveCreditCard]: sin versión
     * es un alta con el `id` que trae; con versión, un cambio de plazo e interés sobre esa versión.
     */
    suspend fun saveInstallment(installment: CardInstallment): CardInstallment
    suspend fun deleteInstallment(installmentId: String)

    suspend fun holdings(householdId: String): List<Holding>
    suspend fun createHolding(holding: Holding): Holding
    suspend fun updateHolding(holding: Holding): Holding
    suspend fun deleteHolding(holdingId: String)
    suspend fun holdingPrices(householdId: String): List<HoldingPrice>

    /** Apunta el precio de un día (sustituye al de ese día) y devuelve el activo; uno antiguo no cambia el actual. */
    suspend fun recordPrice(price: java.math.BigDecimal, day: LocalDate, holdingId: String): Holding
    suspend fun trades(householdId: String): List<InvestmentTrade>

    /**
     * Guarda una compra o venta y, con [cash], su movimiento en la cuenta: los dos o ninguno (RPC `create_trade`).
     * Repetir la llamada con el mismo id devuelve la operación ya guardada y no apunta nada nuevo; con otros datos
     * falla con [TransferDraft.STORED_WITH_OTHER_DATA]. Una venta que deje la posición en negativo en cualquier
     * fecha falla con [InvestmentTrade.NOT_ENOUGH_SHARES].
     */
    suspend fun addTrade(trade: InvestmentTrade, cash: TradeCash? = null): InvestmentTrade

    /** Borrar una compra de la que depende una venta posterior falla con [InvestmentTrade.NEEDED_BY_LATER_SALE]. */
    suspend fun deleteTrade(tradeId: String)
    suspend fun investmentPlans(householdId: String): List<InvestmentPlan>
    suspend fun createPlan(plan: InvestmentPlan): InvestmentPlan
    suspend fun updatePlan(plan: InvestmentPlan): InvestmentPlan
    suspend fun deletePlan(planId: String)

    /** Los del usuario con sesión, del más reciente al más antiguo. */
    suspend fun creditScores(): List<CreditScore>
    suspend fun addCreditScore(score: CreditScore): CreditScore
    suspend fun deleteCreditScore(scoreId: String)

    /** Los paneles propios del hogar, en el orden de «Mis paneles», con sus tarjetas en orden. */
    suspend fun dashboards(householdId: String): List<Dashboard>

    /**
     * Crea un panel con sus tarjetas (RPC `create_dashboard`). Repetirlo devuelve el guardado **sin tocar sus tarjetas**; con otro
     * nombre falla con [TransferDraft.STORED_WITH_OTHER_DATA]. Como los otros cambios, devuelve el panel con su versión nueva.
     */
    suspend fun createDashboard(dashboard: Dashboard): Dashboard

    /**
     * Crea el primer panel (RPC `create_first_dashboard`), solo si la persona no tiene ninguno en ese hogar. Si tiene, no crea nada y
     * devuelve el primero: con otro id es de otro dispositivo, y sus tarjetas hay que leerlas; con el mismo, es el de un intento anterior.
     */
    suspend fun createFirstDashboard(dashboard: Dashboard): Dashboard

    /** Cambia el nombre si el panel sigue en la versión leída; si no, [AppError.MovementChanged]. */
    suspend fun renameDashboard(dashboard: Dashboard): Dashboard

    /**
     * Sustituye todas las tarjetas del panel, con la misma regla de versión. Una que estuviera en otro panel propio se mueve a
     * este, y aquel cambia de versión.
     */
    suspend fun saveDashboardWidgets(dashboard: Dashboard): Dashboard

    /** Borra el panel con sus tarjetas, nunca los datos que enseñan. Repetirlo no falla. */
    suspend fun deleteDashboard(id: String)

    /** Los préstamos propios del hogar, pendientes y devueltos. */
    suspend fun loans(householdId: String): List<Loan>

    /**
     * Apunta un préstamo (RPC `create_loan`). Repetirlo devuelve el guardado sin tocarlo si coinciden tipo, persona, importe y
     * fecha; si no, falla con [TransferDraft.STORED_WITH_OTHER_DATA].
     */
    suspend fun createLoan(loan: Loan): Loan

    /** Cambia el préstamo, también para marcarlo como devuelto, si sigue en la versión leída; si no, [AppError.MovementChanged]. */
    suspend fun updateLoan(loan: Loan): Loan

    /** Repetirlo no falla. */
    suspend fun deleteLoan(id: String)

    /** Las juntas propias del hogar, también las archivadas. */
    suspend fun savingsCircles(householdId: String): List<SavingsCircle>

    /**
     * Crea una junta (RPC `create_savings_circle`). Repetirlo devuelve la guardada sin tocarla si coinciden nombre y tipo; si no,
     * falla con [TransferDraft.STORED_WITH_OTHER_DATA].
     */
    suspend fun createSavingsCircle(circle: SavingsCircle): SavingsCircle

    /** Cambia la junta, también su orden, su cobro y si está archivada, si sigue en la versión leída; si no, [AppError.MovementChanged]. */
    suspend fun updateSavingsCircle(circle: SavingsCircle): SavingsCircle

    /** Borra la junta con sus aportes. Repetirlo no falla. */
    suspend fun deleteSavingsCircle(id: String)

    /** Los aportes propios a todas las juntas del hogar. */
    suspend fun circleContributions(householdId: String): List<CircleContribution>

    /** Apunta un aporte. Repetirlo vale con la misma junta, importe y día. */
    suspend fun createCircleContribution(contribution: CircleContribution): CircleContribution

    /** Repetirlo no falla. */
    suspend fun deleteCircleContribution(id: String)
}

/**
 * Modo demo y capturas: todo en memoria, con las reglas de borrado del servidor.
 * Con `backend` (la demo), cada miembro ve y toca solo lo que ha creado, como el RLS del servidor.
 * shortcut: sin `backend` (pruebas de una sola persona) no comprueba quién eres ni que seas del hogar.
 */
class InMemoryFinance(
    private val backend: Backend? = null,
    /** El «hoy» del servidor, en UTC: lo usa el cambio de día de un pago que se repite (ORC-497). */
    private val today: () -> LocalDate = { LocalDate.now(ZoneOffset.UTC) },
) : FinanceService {
    init {
        // Salir de un hogar, o que se acabe el plazo de quien fue quitado, borra datos de aquí (ORC-56).
        (backend as? InMemoryBackend)?.finance = this
    }

    private val accounts = mutableListOf<Account>()
    private val categories = mutableListOf<BudgetCategory>()

    /** Hogar y persona que ya tienen sus categorías de partida. */
    private val seeded = mutableSetOf<Pair<String, String?>>()
    private val movements = mutableListOf<Movement>()

    /** Quién creó cada fila, por su id (el `created_by` del servidor). */
    private val creators = mutableMapOf<String, String?>()

    /** Las patas de cada transferencia guardada, por su id: repetirla no la duplica. */
    private val transferLegs = mutableMapOf<String, List<String>>()

    private fun id() = UUID.randomUUID().toString()
    private fun fail(text: String): Nothing = throw AppError.InvalidInput(text)

    private suspend fun me() = backend?.currentUserId()

    private suspend fun isMember(householdId: String) =
        backend == null || (backend.currentUserId() != null && backend.households().any { it.id == householdId })

    /** Como `private.is_mine` del servidor: la fila es de quien la creó mientras siga en ese hogar. */
    private suspend fun mine(householdId: String): (String) -> Boolean {
        if (backend == null) return { true }
        val user = backend.currentUserId()
        val member = isMember(householdId)
        return { id -> member && creators[id] == user }
    }

    /** Quien crea una fila tiene que ser del hogar; devuelve quién es, para apuntarlo. */
    private suspend fun creator(householdId: String): String? {
        if (!isMember(householdId)) throw AppError.Unknown("no es miembro")
        return me()
    }

    /** Lo que ve quien usa un id que ya es de otra persona (el 23505 del servidor). */
    private fun idUsed(): Nothing = fail("Ya hay un registro igual guardado. Revisa el formulario.")

    /** Contador para la versión de cada fila: cambia en cada escritura, como `updated_at` en el servidor. */
    private var movementVersion = 0

    private fun nextVersion() = "v${++movementVersion}"

    override suspend fun deleteUnchanged(table: UndoTable, id: String, seen: String) {
        val stored = when (table) {
            UndoTable.Movements -> movements.firstOrNull { it.id == id }?.let { it.householdId to it.updatedAt }
            UndoTable.Series -> series.firstOrNull { it.id == id }?.let { it.householdId to it.updatedAt }
            UndoTable.Loans -> loans.firstOrNull { it.id == id }?.let { it.householdId to it.updatedAt }
            UndoTable.Trades -> trades.firstOrNull { it.id == id }?.let { it.householdId to it.updatedAt }
            UndoTable.Plans -> plans.firstOrNull { it.id == id }?.let { it.householdId to it.updatedAt }
        } ?: return
        // Como el RLS: lo de otra persona no se ve.
        if (!mine(stored.first)(id)) return
        if (stored.second != seen) throw AppError.MovementChanged
        when (table) {
            UndoTable.Movements -> deleteMovement(id)
            UndoTable.Series -> deleteRecurring(id)
            UndoTable.Loans -> deleteLoan(id)
            UndoTable.Trades -> deleteTrade(id)
            UndoTable.Plans -> deletePlan(id)
        }
    }

    /**
     * Un alta con un id que ya está guardado, como las funciones `create_…` del servidor (ORC-142): si es de otra persona no
     * vale (23505); si es propia y [same] dice que trae los mismos datos, devuelve la guardada y no se crea nada; con otros
     * datos falla (STM01). Nulo si ese id aún no está guardado.
     */
    private fun <T> replayed(stored: T?, id: String, mine: (String) -> Boolean, same: (T) -> Boolean): T? {
        if (stored == null) return null
        if (!mine(id)) idUsed()
        if (!same(stored)) fail(TransferDraft.STORED_WITH_OTHER_DATA)
        return stored
    }

    /**
     * Como las funciones `update_…` del servidor (ORC-142): una fila borrada ([stored] nulo), ajena o en otra versión que la
     * leída no se cambia (STM05). [creator] es el id de la fila que dice de quién es.
     */
    private suspend fun <T> requireCurrent(stored: T?, creator: String, household: (T) -> String, version: (T) -> String?, seen: String?): T {
        if (stored == null || !mine(household(stored))(creator) || version(stored) != seen) throw AppError.MovementChanged
        return stored
    }

    /** La cuenta y la categoría tienen que ser propias, como pide el RLS al apuntar. */
    private fun build(draft: MovementDraft, householdId: String, mine: (String) -> Boolean): Movement {
        draft.issue?.let(::fail)
        if (!mine(draft.accountId)) throw AppError.Unknown("cuenta de otra persona")
        if (draft.categoryId?.let(mine) == false) throw AppError.Unknown("categoría de otra persona")
        return Movement(
            draft.id, householdId, draft.accountId, draft.categoryId, draft.bookedOn.toString(), draft.amountMinor,
            draft.description.trim(), draft.notes, draft.importHash, draft.excluded, null, Payee.clean(draft.payee), draft.tags,
            nextVersion(),
        )
    }

    /** Como el servidor: borra solo lo tuyo de ese hogar y te repone tus categorías de partida. */
    override suspend fun resetHousehold(householdId: String) = purgeData(creator(householdId), householdId, withDashboards = false)

    /**
     * Borra todo lo que [user] creó en ese hogar, como `private.purge_member_data` en el servidor. «Empezar de cero» deja los
     * paneles: son cómo quiere ver la app, no datos.
     */
    internal fun purgeData(user: String?, householdId: String, withDashboards: Boolean = true) {
        val mine = { id: String -> creators[id] == user }
        fun <T> MutableList<T>.dropMine(household: (T) -> String, id: (T) -> String) = removeAll { household(it) == householdId && mine(id(it)) }
        accounts.dropMine({ it.householdId }, { it.id })
        categories.dropMine({ it.householdId }, { it.id })
        seeded -= householdId to user
        movements.dropMine({ it.householdId }, { it.id })
        budgets[user]?.removeAll { it.householdId == householdId }
        extras.dropMine({ it.householdId }, { it.id })
        series.dropMine({ it.householdId }, { it.id })
        rejections.removeAll { it.householdId == householdId && mine(it.seriesId) }
        charges.dropMine({ it.householdId }, { it.id })
        goals.dropMine({ it.householdId }, { it.id })
        contributions.dropMine({ it.householdId }, { it.id })
        // Las condiciones de una tarjeta son de quien creó su cuenta.
        cards.dropMine({ it.householdId }, { it.accountId })
        installments.dropMine({ it.householdId }, { it.id })
        holdings.dropMine({ it.householdId }, { it.id })
        prices.dropMine({ it.householdId }, { it.id })
        trades.dropMine({ it.householdId }, { it.id })
        plans.dropMine({ it.householdId }, { it.id })
        loans.dropMine({ it.householdId }, { it.id })
        circles.dropMine({ it.householdId }, { it.id })
        circleContributions.dropMine({ it.householdId }, { it.id })
        if (withDashboards) dashboards.dropMine({ it.householdId }, { it.id })
    }

    /** Las cuentas, categorías y movimientos que [user] creó en ese hogar: lo que exporta quien ha sido quitado. */
    internal fun exportOf(user: String, householdId: String): RemovedHouseholdExport {
        val mine = { id: String -> creators[id] == user }
        return RemovedHouseholdExport(
            accounts.filter { it.householdId == householdId && mine(it.id) },
            categories.filter { it.householdId == householdId && mine(it.id) },
            movements.filter { it.householdId == householdId && mine(it.id) },
        )
    }

    override suspend fun accounts(householdId: String): List<Account> {
        val mine = mine(householdId)
        return accounts.filter { it.householdId == householdId && mine(it.id) }
    }

    override suspend fun balances(householdId: String) = accounts(householdId).associate { a ->
        a.id to a.openingMinor + movements.filter { it.accountId == a.id }.sumOf { it.amountMinor }
    }

    override suspend fun createAccount(draft: AccountDraft, householdId: String): Account {
        val user = creator(householdId)
        draft.issue?.let(::fail)
        // Repetir el alta solo vale con el mismo hogar, nombre, tipo y saldo inicial.
        replayed(accounts.firstOrNull { it.id == draft.id }, draft.id, mine(householdId)) {
            it.householdId == householdId && it.name == draft.trimmedName && it.kind == draft.kind && it.openingMinor == draft.openingMinor
        }?.let { return it }
        return Account(
            draft.id, householdId, draft.trimmedName, draft.kind, openingMinor = draft.openingMinor, ownerId = draft.ownerId,
            updatedAt = nextVersion(),
        ).also {
            accounts += it
            creators[it.id] = user
        }
    }

    override suspend fun updateAccount(account: Account): Account {
        val stored = requireCurrent(accounts.firstOrNull { it.id == account.id }, account.id, { it.householdId }, { it.updatedAt }, account.updatedAt)
        val mine = mine(stored.householdId)
        if (account.isDefault && !account.isArchived) {
            // Como en la base de datos: sólo una predeterminada por persona. La que deja de serlo cambia de versión.
            accounts.replaceAll {
                if (it.id != account.id && mine(it.id) && it.isDefault) it.copy(isDefault = false, updatedAt = nextVersion()) else it
            }
        }
        // Como en el servidor: aquí no se cambia qué incluye el saldo, y al dejar de ser de inversión se borra.
        val includes = stored.balanceIncludes.takeIf { account.kind == AccountKind.Investment }
        val saved = account.copy(name = account.name.trim(), balanceIncludes = includes, updatedAt = nextVersion())
        accounts[accounts.indexOfFirst { it.id == account.id }] = saved
        return saved
    }

    override suspend fun setBalanceIncludes(account: Account, includes: InvestmentBalance?): Account {
        val stored = requireCurrent(accounts.firstOrNull { it.id == account.id }, account.id, { it.householdId }, { it.updatedAt }, account.updatedAt)
        if (stored.kind != AccountKind.Investment) fail("Solo las cuentas de tipo inversión dicen qué incluye su saldo.")
        val saved = stored.copy(balanceIncludes = includes?.wire, updatedAt = nextVersion())
        accounts[accounts.indexOfFirst { it.id == account.id }] = saved
        return saved
    }

    override suspend fun deleteAccount(accountId: String) {
        accounts.firstOrNull { it.id == accountId }?.let { if (!mine(it.householdId)(accountId)) return }
        accounts.removeAll { it.id == accountId }
        val gone = movements.filter { it.accountId == accountId }.map { it.id }.toSet()
        movements.removeAll { it.accountId == accountId }
        // Sus movimientos caen con ella, y los cargos que pagaban siguen pagados, sin movimiento: si no, volverían como vencidos.
        rejections.removeAll { it.transactionId in gone }
        charges.replaceAll { if (it.transactionId in gone) it.copy(transactionId = null, movementOrigin = null, updatedAt = nextVersion()) else it }
        cards.removeAll { it.accountId == accountId }
        installments.removeAll { it.accountId == accountId }
        // Como `on delete set null` del servidor: lo que la usaba se queda sin cuenta y con versión nueva
        // (el disparador `touch_updated_at` también salta en ese cambio).
        cards.replaceAll { if (it.payFromAccountId == accountId) it.copy(payFromAccountId = null, updatedAt = nextVersion()) else it }
        series.replaceAll { if (it.accountId == accountId) it.copy(accountId = null, updatedAt = nextVersion()) else it }
        goals.replaceAll { if (it.accountId == accountId) it.copy(accountId = null, updatedAt = nextVersion()) else it }
        holdings.replaceAll { if (it.accountId == accountId) it.copy(accountId = null, updatedAt = nextVersion()) else it }
        plans.replaceAll { if (it.accountId == accountId) it.copy(accountId = null, updatedAt = nextVersion()) else it }
    }

    override suspend fun categories(householdId: String): List<BudgetCategory> {
        // Cada miembro recibe sus categorías de partida, como el disparador del servidor.
        if (isMember(householdId) && seeded.add(householdId to me())) {
            val user = me()
            BudgetCategory.defaults(householdId).forEach {
                // Como cualquier fila del servidor, nacen con versión.
                categories += it.copy(updatedAt = nextVersion())
                creators[it.id] = user
            }
        }
        val mine = mine(householdId)
        return categories.filter { it.householdId == householdId && mine(it.id) }.sortedBy { it.name }
    }

    override suspend fun createCategory(category: BudgetCategory): BudgetCategory {
        val user = creator(category.householdId)
        // Como el índice único del servidor: el nombre no se repite entre las categorías propias.
        val mine = mine(category.householdId)
        category.issue(categories.filter { mine(it.id) })?.let(::fail)
        // Repetir el alta solo vale con el mismo hogar, nombre y tipo.
        replayed(categories.firstOrNull { it.id == category.id }, category.id, mine) {
            it.householdId == category.householdId && it.name == category.trimmedName && it.kind == category.kind
        }?.let { return it }
        return category.copy(id = category.id.ifEmpty(::id), name = category.trimmedName, updatedAt = nextVersion()).also {
            categories += it
            creators[it.id] = user
        }
    }

    override suspend fun updateCategory(category: BudgetCategory): BudgetCategory {
        val stored = requireCurrent(categories.firstOrNull { it.id == category.id }, category.id, { it.householdId }, { it.updatedAt }, category.updatedAt)
        val mine = mine(stored.householdId)
        category.issue(categories.filter { mine(it.id) })?.let(::fail)
        val saved = category.copy(name = category.trimmedName, kind = stored.kind, updatedAt = nextVersion())
        categories.replaceAll { if (it.id == saved.id) saved else it }
        return saved
    }

    override suspend fun deleteCategory(categoryId: String) {
        categories.firstOrNull { it.id == categoryId }?.let { if (!mine(it.householdId)(categoryId)) return }
        categories.removeAll { it.id == categoryId }
        // Como `on delete set null` del servidor: sin categoría y con versión nueva.
        movements.replaceAll { if (it.categoryId == categoryId) it.copy(categoryId = null, updatedAt = nextVersion()) else it }
        series.replaceAll { if (it.categoryId == categoryId) it.copy(categoryId = null, updatedAt = nextVersion()) else it }
    }

    override suspend fun movements(householdId: String, accountId: String?, limit: Int): List<Movement> {
        val mine = mine(householdId)
        return movements
            .filter { it.householdId == householdId && (accountId == null || it.accountId == accountId) && mine(it.id) }
            .asReversed()
            .sortedByDescending { it.bookedOn }
            .take(limit)
    }

    override suspend fun movements(householdId: String, accountId: String?, search: MovementSearch?, after: Movement?, limit: Int): List<Movement> {
        val mine = mine(householdId)
        // El mismo orden que el servidor: día y, dentro del día, id (como uuid de Postgres), de mayor a menor.
        val order = compareByDescending<Movement> { it.bookedOn }.thenByDescending { it.id.lowercase() }
        return movements
            .filter { it.householdId == householdId && (accountId == null || it.accountId == accountId) && mine(it.id) }
            .filter { search?.matches(it) ?: true }
            .filter { after == null || order.compare(it, after) > 0 }
            .sortedWith(order)
            .take(limit)
    }

    override suspend fun movements(householdId: String, ids: List<String>): List<Movement> {
        val mine = mine(householdId)
        return movements.filter { it.householdId == householdId && it.id in ids && mine(it.id) }
    }

    override suspend fun movements(householdId: String, accountId: String, since: LocalDate, limit: Int): List<Movement> {
        val mine = mine(householdId)
        return movements
            .filter { it.householdId == householdId && it.accountId == accountId && !it.day.isBefore(since) && mine(it.id) }
            .asReversed()
            .sortedByDescending { it.bookedOn }
            .take(limit)
    }

    override suspend fun addMovement(draft: MovementDraft, householdId: String): Movement {
        val user = creator(householdId)
        val mine = mine(householdId)
        val movement = build(draft, householdId, mine)
        movements.firstOrNull { it.id == draft.id }?.let { stored ->
            // Como el servidor: un id que ya usó otra persona no se ve, así que no vale.
            if (!mine(stored.id)) idUsed()
            // Repetirlo solo vale con la misma cuenta, importe y día.
            val same = stored.householdId == householdId && stored.accountId == movement.accountId &&
                stored.amountMinor == movement.amountMinor && stored.bookedOn == movement.bookedOn
            if (!same) fail(TransferDraft.STORED_WITH_OTHER_DATA)
            return stored
        }
        movements += movement
        creators[movement.id] = user
        return movement
    }

    override suspend fun addTransfer(draft: TransferDraft, householdId: String): List<Movement> {
        val user = creator(householdId)
        val mine = mine(householdId)
        draft.issue?.let(::fail)
        transferLegs[draft.id]?.let { ids ->
            // Como el servidor: si las patas son de otra persona, ese id ya está usado.
            if (!ids.all(mine)) idUsed()
            val stored = movements.filter { it.id in ids }
            // Repetirla solo vale con las mismas cuentas, importe y día.
            val same = stored.map { it.accountId } == listOf(draft.fromAccountId, draft.toAccountId) &&
                stored.map { it.amountMinor } == listOf(-draft.amountMinor, draft.amountMinor) &&
                stored.all { it.bookedOn == draft.bookedOn.toString() }
            if (!same) fail(TransferDraft.STORED_WITH_OTHER_DATA)
            return stored
        }
        // Se validan las dos patas antes de guardar ninguna.
        val legs = draft.legs.map { build(it, householdId, mine).copy(transferId = draft.id) }
        movements += legs
        legs.forEach { creators[it.id] = user }
        transferLegs[draft.id] = legs.map { it.id }
        return legs
    }

    override suspend fun updateMovement(movement: Movement): Movement {
        movement.toDraft().issue?.let(::fail)
        val i = movements.indexOfFirst { it.id == movement.id }
        // Como el servidor: un movimiento borrado, ajeno o en otra versión que la leída no se cambia.
        if (i < 0) throw AppError.MovementChanged
        val mine = mine(movements[i].householdId)
        if (!mine(movement.id) || movements[i].updatedAt != movement.updatedAt) throw AppError.MovementChanged
        if (!mine(movement.accountId) || movement.categoryId?.let(mine) == false) throw AppError.Unknown("cuenta o categoría de otra persona")
        val transferId = movements[i].transferId
        if (transferId != null) keepTransferLegsTogether(movement, movements[i], transferId, mine)
        movements[i] = movement.copy(
            description = movement.description.trim(), payee = Payee.clean(movement.payee), updatedAt = nextVersion(), transferId = transferId,
        )
        // Como el disparador del servidor (ORC-465): el cargo que paga sigue a su importe, también el de la otra pata.
        val legs = if (transferId == null) setOf(movement.id) else movements.filter { it.transferId == transferId }.map { it.id }.toSet()
        charges.replaceAll { charge ->
            val paid = if (charge.transactionId in legs) withMovementAmount(charge) else charge
            if (paid == charge) charge else paid.copy(updatedAt = nextVersion())
        }
        return movements[i]
    }

    /** Como el trigger del servidor: el importe y el día de una pata cambian también en la otra. */
    private fun keepTransferLegsTogether(updated: Movement, before: Movement, transferId: String, mine: (String) -> Boolean) {
        val invalid = "Algún dato no es válido. Revisa el formulario."
        // La salida sigue siendo negativa y la entrada positiva.
        if (updated.isExpense != before.isExpense) fail(invalid)
        // Si la otra pata ya no existe, la que queda es un movimiento normal.
        val pair = movements.indexOfFirst { it.transferId == transferId && it.id != updated.id }
        if (pair < 0) return
        if (movements[pair].accountId == updated.accountId) fail(invalid)
        if (movements[pair].amountMinor == -updated.amountMinor && movements[pair].bookedOn == updated.bookedOn) return
        if (!mine(movements[pair].id)) fail(TransferDraft.OTHER_LEG_LOCKED)
        movements[pair] = movements[pair].copy(amountMinor = -updated.amountMinor, bookedOn = updated.bookedOn, updatedAt = nextVersion())
    }

    override suspend fun deleteMovement(movementId: String) {
        movements.firstOrNull { it.id == movementId }?.let { if (!mine(it.householdId)(movementId)) return }
        movements.removeAll { it.id == movementId }
        installments.removeAll { it.movementId == movementId }
        giveBack(setOf(movementId))
    }

    override suspend fun deleteTransfer(transferId: String) {
        val legs = movements.filter { it.transferId == transferId }
        // Como el servidor: o se borran todas las patas o ninguna.
        if (legs.any { !mine(it.householdId)(it.id) }) fail(TransferDraft.OTHER_LEG_LOCKED)
        val ids = legs.map { it.id }.toSet()
        movements.removeAll { it.id in ids }
        installments.removeAll { it.movementId in ids }
        giveBack(ids)
    }

    /** Como el disparador de `transactions` (ORC-490): los cargos que pagaban los movimientos borrados vuelven a «por pagar». */
    private fun giveBack(ids: Set<String>) {
        rejections.removeAll { it.transactionId in ids }
        charges.filter { it.transactionId in ids }.forEach { giveBack(it) }
    }

    override suspend fun importMovements(drafts: List<MovementDraft>, householdId: String): ImportResult {
        val user = creator(householdId)
        val mine = mine(householdId)
        var inserted = 0
        var duplicates = 0
        for (draft in drafts) {
            val movement = build(draft, householdId, mine)
            if (movement.importHash != null && movements.any { it.accountId == movement.accountId && it.importHash == movement.importHash }) {
                duplicates++
            } else {
                movements += movement
                creators[movement.id] = user
                inserted++
            }
        }
        return ImportResult(inserted, duplicates)
    }

    /** Presupuestos de cada persona, por quien los guardó: uno por persona, hogar y periodo. */
    private val budgets = mutableMapOf<String?, MutableList<Budget>>()

    private suspend fun myBudgets() = budgets.getOrPut(me()) { mutableListOf() }

    override suspend fun budget(householdId: String, startingOn: LocalDate) =
        myBudgets().firstOrNull { it.householdId == householdId && it.period.start == startingOn && isMember(householdId) }

    override suspend fun latestBudget(householdId: String, before: LocalDate) =
        myBudgets().filter { it.householdId == householdId && it.period.start < before && isMember(householdId) }
            .maxByOrNull { it.period.start }

    override suspend fun saveBudget(budget: Budget): Budget {
        creator(budget.householdId)
        budget.issue?.let(::fail)
        if (!budget.limits.keys.all(mine(budget.householdId))) throw AppError.Unknown("categoría de otra persona")
        myBudgets().removeAll { it.householdId == budget.householdId && it.period.start == budget.period.start }
        myBudgets() += budget
        return budget
    }

    /** El calendario de cobros es de cada persona. */
    private val schedules = mutableMapOf<String?, PaySchedule>()
    private val extras = mutableListOf<ExtraBudget>()

    override suspend fun paySchedule() = schedules[me()]

    override suspend fun savePaySchedule(schedule: PaySchedule): PaySchedule {
        schedule.issue?.let(::fail)
        schedules[me()] = schedule
        return schedule
    }

    override suspend fun extraBudgets(householdId: String): List<ExtraBudget> {
        val mine = mine(householdId)
        return extras.filter { it.householdId == householdId && mine(it.id) }
            .sortedWith(compareBy<ExtraBudget> { !it.isFavorite }.thenByDescending { it.startsOn })
    }

    override suspend fun saveExtraBudget(budget: ExtraBudget): ExtraBudget {
        val user = creator(budget.householdId)
        val mine = mine(budget.householdId)
        budget.issue?.let(::fail)
        val stored = extras.firstOrNull { it.id == budget.id }
        if (budget.updatedAt == null) {
            // Alta: repetirla solo vale con el mismo hogar, nombre, límite y primer día.
            replayed(stored, budget.id, mine) {
                it.householdId == budget.householdId && it.name == budget.trimmedName && it.limit == budget.limit && it.startsOn == budget.startsOn
            }?.let { return it }
        } else if (stored == null || !mine(budget.id) || stored.updatedAt != budget.updatedAt) {
            // Cambio: solo de uno propio y sobre la versión leída (el STM05 del servidor).
            throw AppError.MovementChanged
        }
        val saved = budget.copy(name = budget.trimmedName, updatedAt = nextVersion())
        // Un favorito por persona, como el disparador del servidor. El que deja de serlo cambia de versión.
        if (saved.isFavorite) {
            extras.replaceAll { if (it.isFavorite && mine(it.id) && it.id != saved.id) it.copy(isFavorite = false, updatedAt = nextVersion()) else it }
        }
        val index = extras.indexOfFirst { it.id == saved.id }
        if (index >= 0) extras[index] = saved else extras += saved
        creators[saved.id] = user
        return saved
    }

    override suspend fun deleteExtraBudget(id: String) {
        val budget = extras.firstOrNull { it.id == id } ?: return
        if (mine(budget.householdId)(id)) extras.removeAll { it.id == id }
    }

    private val dashboards = mutableListOf<Dashboard>()

    override suspend fun dashboards(householdId: String): List<Dashboard> {
        val mine = mine(householdId)
        return dashboards.filter { it.householdId == householdId && mine(it.id) }.sortedBy { it.position }
    }

    override suspend fun createDashboard(dashboard: Dashboard): Dashboard {
        val user = creator(dashboard.householdId)
        dashboard.issue?.let(::fail)
        replayed(dashboards.firstOrNull { it.id == dashboard.id }, dashboard.id, mine(dashboard.householdId)) {
            it.householdId == dashboard.householdId && it.name == dashboard.trimmedName
        }?.let { return it }
        return dashboard.copy(name = dashboard.trimmedName, updatedAt = nextVersion()).also {
            dashboards += it
            creators[it.id] = user
        }
    }

    override suspend fun createFirstDashboard(dashboard: Dashboard): Dashboard {
        creator(dashboard.householdId)
        dashboard.issue?.let(::fail)
        return dashboards(dashboard.householdId).firstOrNull() ?: createDashboard(dashboard.copy(position = 0))
    }

    private suspend fun changeDashboard(dashboard: Dashboard, change: (Dashboard) -> Dashboard): Dashboard {
        dashboard.issue?.let(::fail)
        val stored = requireCurrent(dashboards.firstOrNull { it.id == dashboard.id }, dashboard.id, { it.householdId }, { it.updatedAt }, dashboard.updatedAt)
        val saved = change(stored).copy(updatedAt = nextVersion())
        dashboards.replaceAll { if (it.id == saved.id) saved else it }
        return saved
    }

    override suspend fun renameDashboard(dashboard: Dashboard) = changeDashboard(dashboard) { it.copy(name = dashboard.trimmedName) }

    override suspend fun saveDashboardWidgets(dashboard: Dashboard): Dashboard {
        val saved = changeDashboard(dashboard) { it.copy(widgets = dashboard.widgets) }
        // «Pasar a otro panel»: la tarjeta sale del que la tenía, que cambia de versión.
        val moved = saved.widgets.map { it.id }.toSet()
        dashboards.replaceAll { d ->
            if (d.id != saved.id && d.widgets.any { it.id in moved }) d.copy(widgets = d.widgets.filter { it.id !in moved }, updatedAt = nextVersion()) else d
        }
        return saved
    }

    override suspend fun deleteDashboard(id: String) {
        val householdId = dashboards.firstOrNull { it.id == id }?.householdId ?: return
        val mine = mine(householdId)
        dashboards.removeAll { it.id == id && mine(it.id) }
    }

    private val loans = mutableListOf<Loan>()

    override suspend fun loans(householdId: String): List<Loan> {
        val mine = mine(householdId)
        return loans.filter { it.householdId == householdId && mine(it.id) }
    }

    override suspend fun createLoan(loan: Loan): Loan {
        val user = creator(loan.householdId)
        loan.issue?.let(::fail)
        // Repetir el alta solo vale con el mismo hogar, tipo, persona, importe y fecha.
        replayed(loans.firstOrNull { it.id == loan.id }, loan.id, mine(loan.householdId)) {
            it.householdId == loan.householdId && it.direction == loan.direction && it.person == loan.trimmedPerson &&
                it.amountMinor == loan.amountMinor && it.lentOn == loan.lentOn
        }?.let { return it }
        // Como `create_loan`: un préstamo nace pendiente.
        return loan.copy(person = loan.trimmedPerson, settledOn = null, updatedAt = nextVersion()).also {
            loans += it
            creators[it.id] = user
        }
    }

    override suspend fun updateLoan(loan: Loan): Loan {
        loan.issue?.let(::fail)
        requireCurrent(loans.firstOrNull { it.id == loan.id }, loan.id, { it.householdId }, { it.updatedAt }, loan.updatedAt)
        val saved = loan.copy(person = loan.trimmedPerson, updatedAt = nextVersion())
        loans.replaceAll { if (it.id == saved.id) saved else it }
        return saved
    }

    override suspend fun deleteLoan(id: String) {
        val householdId = loans.firstOrNull { it.id == id }?.householdId ?: return
        val mine = mine(householdId)
        loans.removeAll { it.id == id && mine(it.id) }
    }

    private val circles = mutableListOf<SavingsCircle>()
    private val circleContributions = mutableListOf<CircleContribution>()

    override suspend fun savingsCircles(householdId: String): List<SavingsCircle> {
        val mine = mine(householdId)
        return circles.filter { it.householdId == householdId && mine(it.id) }
    }

    override suspend fun createSavingsCircle(circle: SavingsCircle): SavingsCircle {
        val user = creator(circle.householdId)
        circle.issue?.let(::fail)
        val clean = circle.clean
        // Repetir el alta solo vale con el mismo hogar, nombre y tipo.
        replayed(circles.firstOrNull { it.id == circle.id }, circle.id, mine(circle.householdId)) {
            it.householdId == clean.householdId && it.name == clean.name && it.kind == clean.kind
        }?.let { return it }
        // Como `create_savings_circle`: nace sin cobrar y sin archivar.
        return clean.copy(payoutReceivedOn = null, archivedAt = null, updatedAt = nextVersion()).also {
            circles += it
            creators[it.id] = user
        }
    }

    override suspend fun updateSavingsCircle(circle: SavingsCircle): SavingsCircle {
        circle.issue?.let(::fail)
        val stored = requireCurrent(circles.firstOrNull { it.id == circle.id }, circle.id, { it.householdId }, { it.updatedAt }, circle.updatedAt)
        val saved = circle.clean.copy(kind = stored.kind, updatedAt = nextVersion())
        circles.replaceAll { if (it.id == saved.id) saved else it }
        return saved
    }

    override suspend fun deleteSavingsCircle(id: String) {
        val householdId = circles.firstOrNull { it.id == id }?.householdId ?: return
        if (!mine(householdId)(id)) return
        circles.removeAll { it.id == id }
        circleContributions.removeAll { it.circleId == id }
    }

    override suspend fun circleContributions(householdId: String): List<CircleContribution> {
        val mine = mine(householdId)
        return circleContributions.filter { it.householdId == householdId && mine(it.id) }
    }

    override suspend fun createCircleContribution(contribution: CircleContribution): CircleContribution {
        val user = creator(contribution.householdId)
        contribution.issue?.let(::fail)
        val mine = mine(contribution.householdId)
        if (circles.none { it.id == contribution.circleId && it.householdId == contribution.householdId && mine(it.id) }) throw AppError.Unknown("junta de otra persona")
        replayed(circleContributions.firstOrNull { it.id == contribution.id }, contribution.id, mine) {
            it.circleId == contribution.circleId && it.amountMinor == contribution.amountMinor && it.madeOn == contribution.madeOn
        }?.let { return it }
        return contribution.also {
            circleContributions += it
            creators[it.id] = user
        }
    }

    override suspend fun deleteCircleContribution(id: String) {
        val householdId = circleContributions.firstOrNull { it.id == id }?.householdId ?: return
        if (mine(householdId)(id)) circleContributions.removeAll { it.id == id }
    }

    override suspend fun movements(householdId: String, from: LocalDate, through: LocalDate): List<Movement> {
        val mine = mine(householdId)
        return movements.filter { it.householdId == householdId && it.day in from..through && mine(it.id) }
    }

    private val series = mutableListOf<RecurringSeries>()
    private val goals = mutableListOf<Goal>()
    private val contributions = mutableListOf<GoalContribution>()

    /** Como el RLS: la cuenta y la categoría que se enlazan tienen que ser propias. */
    private fun checkReferences(mine: (String) -> Boolean, accountId: String?, categoryId: String? = null) {
        if (accountId?.let(mine) == false) throw AppError.Unknown("cuenta de otra persona")
        if (categoryId?.let(mine) == false) throw AppError.Unknown("categoría de otra persona")
    }

    override suspend fun recurringSeries(householdId: String): List<RecurringSeries> {
        val mine = mine(householdId)
        return series.filter { it.householdId == householdId && mine(it.id) }.sortedBy { it.name }
    }

    override suspend fun createRecurring(series: RecurringSeries): RecurringSeries {
        val user = creator(series.householdId)
        series.issue?.let(::fail)
        checkReferences(mine(series.householdId), series.accountId, series.categoryId)
        // Repetir el alta solo vale con el mismo hogar, nombre, tipo, importe y primer día.
        replayed(this.series.firstOrNull { it.id == series.id }, series.id, mine(series.householdId)) {
            it.householdId == series.householdId && it.name == series.trimmedName && it.kind == series.kind &&
                it.amountMinor == series.amountMinor && it.startsOn == series.startsOn
        }?.let { return it }
        return series.copy(id = series.id.ifEmpty(::id), name = series.trimmedName, icon = null, updatedAt = nextVersion()).also {
            this.series += it
            creators[it.id] = user
        }
    }

    override suspend fun updateRecurring(series: RecurringSeries): RecurringSeries {
        series.issue?.let(::fail)
        val stored = requireCurrent(this.series.firstOrNull { it.id == series.id }, series.id, { it.householdId }, { it.updatedAt }, series.updatedAt)
        checkReferences(mine(stored.householdId), series.accountId, series.categoryId)
        val saved = series.copy(name = series.trimmedName, icon = stored.icon, updatedAt = nextVersion())
        this.series.replaceAll { if (it.id == series.id) saved else it }
        changeDay(stored, saved)
        return saved
    }

    /**
     * Como el disparador `recurring_series_change_day` del servidor (ORC-497): al cambiar de día un pago que se repite, en el
     * mismo guardado, [DayChange] pone al día sus cargos.
     */
    private fun changeDay(before: RecurringSeries, after: RecurringSeries) {
        val skips = DayChange.skips(before, after, charges.filter { it.seriesId == after.id }, today())
        if (skips.isEmpty) return
        charges.replaceAll {
            if (it.id in skips.reopen && it.status == ChargeStatus.Skipped) {
                it.copy(status = ChargeStatus.Pending, amountMinor = it.planned, updatedAt = nextVersion())
            } else {
                it
            }
        }
        skips.open.forEach { addCharge(after, it, ChargeStatus.Pending) }
        skips.days.forEach { addCharge(after, it, ChargeStatus.Skipped) }
        charges.replaceAll { if (it.id in skips.charges && it.isPending) it.copy(status = ChargeStatus.Skipped, updatedAt = nextVersion()) else it }
    }

    /** Un cargo de [series] con lo previsto para ese día; nulo si ya lo tiene. */
    private fun addCharge(series: RecurringSeries, due: LocalDate, status: ChargeStatus, version: String = nextVersion()): RecurringCharge? {
        if (charges.any { it.seriesId == series.id && it.due == due }) return null
        val amount = series.amountOn(due).let { if (series.kind == RecurringKind.Income) it else -it }
        return RecurringCharge(id(), series.householdId, series.id, due.toString(), amount, status, updatedAt = version, expectedMinor = amount).also {
            charges += it
            creators[it.id] = creators[series.id]
        }
    }

    override suspend fun setRecurringIcon(series: RecurringSeries, icon: String?): RecurringSeries {
        val stored = requireCurrent(this.series.firstOrNull { it.id == series.id }, series.id, { it.householdId }, { it.updatedAt }, series.updatedAt)
        val saved = stored.copy(icon = icon, updatedAt = nextVersion())
        this.series.replaceAll { if (it.id == series.id) saved else it }
        return saved
    }

    override suspend fun deleteRecurring(seriesId: String) {
        series.firstOrNull { it.id == seriesId }?.let { if (!mine(it.householdId)(seriesId)) return }
        series.removeAll { it.id == seriesId }
        rejections.removeAll { it.seriesId == seriesId }
        charges.removeAll { it.seriesId == seriesId }
    }

    private val charges = mutableListOf<RecurringCharge>()

    private val rejections = mutableListOf<ChargeRejection>()

    /**
     * Como el disparador del servidor (ORC-465): un cargo pagado lleva el importe de su movimiento si tiene el mismo signo que
     * el previsto; si no, el previsto.
     */
    private fun withMovementAmount(charge: RecurringCharge): RecurringCharge {
        if (charge.status != ChargeStatus.Confirmed || charge.transactionId == null) return charge
        val paid = movements.firstOrNull { it.id == charge.transactionId }?.amountMinor ?: return charge
        return charge.copy(amountMinor = if (paid.sign == charge.planned.sign) paid else charge.planned)
    }

    override suspend fun recurringCharges(householdId: String): List<RecurringCharge> {
        val mine = mine(householdId)
        return charges.filter { it.householdId == householdId && mine(it.id) }.sortedByDescending { it.dueOn }
    }

    override suspend fun createCharges(charges: List<RecurringCharge>): List<RecurringCharge> {
        val users = charges.map { it.householdId }.distinct().associateWith { creator(it) }
        // Como el servidor: solo se crean cargos de series propias.
        for ((householdId, items) in charges.groupBy { it.householdId }) {
            val mine = mine(householdId)
            if (items.any { !mine(it.seriesId) }) throw AppError.Unknown("serie de otra persona")
        }
        return charges.distinctBy { it.seriesId to it.dueOn }
            .filter { new -> this.charges.none { it.seriesId == new.seriesId && it.dueOn == new.dueOn } }
            .map { it.copy(id = id(), status = ChargeStatus.Pending, transactionId = null, updatedAt = nextVersion(), expectedMinor = it.amountMinor, movementOrigin = null) }
            .onEach { creators[it.id] = users.getValue(it.householdId) }
            .also { this.charges += it }
    }

    override suspend fun confirmCharge(chargeId: String, draft: MovementDraft): Movement {
        val i = charges.indexOfFirst { it.id == chargeId }
        // Como el servidor: un cargo ajeno no se ve.
        if (i < 0 || !mine(charges[i].householdId)(chargeId)) fail("El cargo no existe.")
        if (!charges[i].isPending) fail("El cargo ya no está pendiente.")
        val householdId = charges[i].householdId
        val user = creator(householdId)
        val movement = build(draft, householdId, mine(householdId)).also {
            movements += it
            creators[it.id] = user
        }
        // Como el servidor: confirmarlo cambia la fila, y con ella su versión.
        charges[i] = withMovementAmount(
            charges[i].copy(
                status = ChargeStatus.Confirmed, transactionId = movement.id, amountMinor = movement.amountMinor, updatedAt = nextVersion(),
                movementOrigin = MovementOrigin.Created,
            ),
        )
        return movement
    }

    override suspend fun updateCharge(charge: RecurringCharge, status: ChargeStatus, transactionId: String?): RecurringCharge {
        val stored = requireCurrent(charges.firstOrNull { it.id == charge.id }, charge.id, { it.householdId }, { it.updatedAt }, charge.updatedAt)
        val movement = transactionId.takeIf { status != ChargeStatus.Pending }
        if (status == ChargeStatus.Confirmed && movement != null && rejections.any { it.transactionId == movement && it.isOf(stored) }) throw AppError.MovementRejected
        // El origen va con el movimiento: si ya pagaba otro cargo de la serie, es el de ese.
        val origin = movement?.let { id ->
            val before = charges.firstOrNull { it.transactionId == id && it.seriesId == stored.seriesId }
            if (before == null) MovementOrigin.Matched else before.movementOrigin
        }
        val changed = stored.copy(status = status, transactionId = movement, movementOrigin = origin, updatedAt = nextVersion())
        // Al volver a «por pagar», el previsto; pagado, el de su movimiento.
        val back = status == ChargeStatus.Pending && !stored.isPending
        val saved = withMovementAmount(if (back) changed.copy(amountMinor = stored.planned) else changed)
        charges.replaceAll { if (it.id == saved.id) saved else it }
        return saved
    }

    // Devolver a «por pagar» (ORC-490), como `20261224130000_orc490_por_pagar.sql`.

    /** Si el rechazo vale para [charge]: es de ese pago, aunque haya cambiado de día. */
    private fun ChargeRejection.isOf(charge: RecurringCharge): Boolean =
        seriesId == charge.seriesId && series.firstOrNull { it.id == seriesId }?.let { DayChange.samePayment(it, LocalDate.parse(dueOn), charge.due) } == true

    private fun put(charge: RecurringCharge, version: String = nextVersion()) = charge.copy(updatedAt = version).also { new -> charges.replaceAll { if (it.id == new.id) new else it } }

    /**
     * Deja [charge] por pagar, sin movimiento y con el previsto: en su día o, si ya no es del pago, en el nuevo. Los que cambian a la
     * vez llevan la misma versión, como en el servidor: así se reconocen al repetirlo.
     */
    private fun giveBack(charge: RecurringCharge): List<RecurringCharge> {
        val open = charge.copy(status = ChargeStatus.Pending, transactionId = null, movementOrigin = null, amountMinor = charge.planned)
        val item = series.firstOrNull { it.id == charge.seriesId } ?: return listOf(put(open))
        val where = DayChange.unpaid(item, charge, charges.filter { it.seriesId == charge.seriesId && it.id != charge.id }, today())
        if (where == DayChange.Unpaid.Stays) return listOf(put(open))
        val version = nextVersion()
        val moved = (where as? DayChange.Unpaid.Moves)?.day?.let { day ->
            val there = charges.firstOrNull { it.seriesId == item.id && it.due == day }
            when {
                there?.status == ChargeStatus.Skipped -> put(there.copy(status = ChargeStatus.Pending, amountMinor = there.planned), version)
                there == null && !day.isAfter(today()) -> addCharge(item, day, ChargeStatus.Pending, version)
                else -> there
            }
        }
        return listOfNotNull(put(open.copy(status = ChargeStatus.Skipped), version), moved).sortedBy { it.due }
    }

    private suspend fun ownCharge(chargeId: String): RecurringCharge {
        val charge = charges.firstOrNull { it.id == chargeId }
        if (charge == null || !mine(charge.householdId)(chargeId)) throw AppError.MovementChanged
        return charge
    }

    override suspend fun unpayCharge(chargeId: String, movementId: String?, seen: String?, origin: MovementOrigin?): List<RecurringCharge> {
        val charge = ownCharge(chargeId)
        val movement = movements.firstOrNull { it.id == movementId }
        if (charge.status != ChargeStatus.Confirmed) {
            // Ya hecho: el movimiento se borró o quedó rechazado para ese mismo día.
            val done = movement == null || rejections.any { it.seriesId == charge.seriesId && it.dueOn == charge.dueOn && it.transactionId == movementId }
            if (!done) throw AppError.MovementChanged
            val item = series.firstOrNull { it.id == charge.seriesId }?.takeIf { charge.status == ChargeStatus.Skipped } ?: return listOf(charge)
            // Lo mismo que la primera vez: también el del día nuevo, que cambió con él.
            val moved = charges.filter { it.seriesId == item.id && it.isPending && it.updatedAt == charge.updatedAt && DayChange.samePayment(item, charge.due, it.due) }
            return (moved + charge).sortedBy { it.due }
        }
        if (charge.transactionId != movementId || movement?.updatedAt != seen || charge.movementOrigin != origin) throw AppError.MovementChanged
        return when {
            movement == null -> giveBack(charge)
            charge.movementOrigin == MovementOrigin.Created -> giveBack(charge).also { deleteMovement(movement.id) }
            else -> giveBack(charge).also { rejections += ChargeRejection(charge.householdId, charge.seriesId, charge.dueOn, movement.id) }
        }
    }

    override suspend fun undoCharge(movementId: String, seen: String?): List<RecurringCharge> {
        val movement = movements.firstOrNull { it.id == movementId } ?: return emptyList()
        if (!mine(movement.householdId)(movementId)) return emptyList()
        val charge = charges.firstOrNull { it.transactionId == movementId } ?: throw AppError.MovementChanged
        return unpayCharge(charge.id, movementId, seen, charge.movementOrigin)
    }

    override suspend fun relinkCharge(chargeId: String, movementId: String?, origin: MovementOrigin?, amount: Long?): List<RecurringCharge> {
        val charge = ownCharge(chargeId)
        val movement = movementId?.let { id -> movements.firstOrNull { it.id == id && mine(it.householdId)(id) } ?: throw AppError.MovementChanged }
        if (origin == MovementOrigin.Created && movement?.importHash != null) fail("Un movimiento importado no lo ha apuntado la app.")
        if (movement == null && amount == null) fail("Falta el importe del cargo.")
        if (charge.status == ChargeStatus.Confirmed) {
            if (charge.transactionId != movementId) throw AppError.MovementChanged
            // Otro dispositivo los ha podido emparejar antes: el origen vuelve a ser el que era.
            val kept = origin.takeIf { movement != null }
            return listOf(if (charge.movementOrigin == kept) charge else put(charge.copy(movementOrigin = kept)))
        }
        // Pagado en un día que el pago ya no tiene, tapa los nuevos de su periodo: se saltan otra vez.
        val item = series.firstOrNull { it.id == charge.seriesId }?.takeIf { !it.isOneOff && it.occurrences(charge.due, charge.due).isEmpty() }
        val days = item?.let { DayChange.covered(it, listOf(charge)) }.orEmpty()
        val there = charges.filter { it.seriesId == charge.seriesId && it.id != chargeId && it.due in days }
        if (there.any { it.status == ChargeStatus.Confirmed }) throw AppError.MovementChanged
        rejections.removeAll { it.transactionId == movementId && it.isOf(charge) }
        val paid = put(
            withMovementAmount(
                charge.copy(
                    status = ChargeStatus.Confirmed, transactionId = movementId, amountMinor = amount?.takeIf { movement == null } ?: charge.amountMinor,
                    movementOrigin = origin.takeIf { movement != null },
                ),
            ),
        )
        return listOf(paid) + there.filter { it.isPending }.map { put(it.copy(status = ChargeStatus.Skipped)) }
    }

    override suspend fun chargeRejections(householdId: String, movementId: String): List<ChargeRejection> {
        val mine = mine(householdId)
        return rejections.filter { it.householdId == householdId && it.transactionId == movementId && mine(it.seriesId) }
    }

    override suspend fun addRejections(rejections: List<ChargeRejection>) {
        for (new in rejections) {
            val mine = mine(new.householdId)
            if (!mine(new.seriesId) || !mine(new.transactionId)) throw AppError.Unknown("serie o movimiento de otra persona")
            if (new !in this.rejections) this.rejections += new
        }
    }

    override suspend fun goals(householdId: String): List<Goal> {
        val mine = mine(householdId)
        return goals.filter { it.householdId == householdId && mine(it.id) }
    }

    override suspend fun createGoal(goal: Goal): Goal {
        val user = creator(goal.householdId)
        goal.issue?.let(::fail)
        checkReferences(mine(goal.householdId), goal.accountId)
        // Repetir el alta solo vale con el mismo hogar, nombre, tipo y objetivo.
        replayed(goals.firstOrNull { it.id == goal.id }, goal.id, mine(goal.householdId)) {
            it.householdId == goal.householdId && it.name == goal.trimmedName && it.kind == goal.kind && it.targetMinor == goal.targetMinor
        }?.let { return it }
        return goal.copy(id = goal.id.ifEmpty(::id), name = goal.trimmedName, updatedAt = nextVersion()).also {
            goals += it
            creators[it.id] = user
        }
    }

    override suspend fun updateGoal(goal: Goal): Goal {
        goal.issue?.let(::fail)
        val stored = requireCurrent(goals.firstOrNull { it.id == goal.id }, goal.id, { it.householdId }, { it.updatedAt }, goal.updatedAt)
        checkReferences(mine(stored.householdId), goal.accountId)
        val saved = goal.copy(name = goal.trimmedName, updatedAt = nextVersion())
        goals.replaceAll { if (it.id == goal.id) saved else it }
        return saved
    }

    override suspend fun deleteGoal(goalId: String) {
        goals.firstOrNull { it.id == goalId }?.let { if (!mine(it.householdId)(goalId)) return }
        goals.removeAll { it.id == goalId }
        contributions.removeAll { it.goalId == goalId }
    }

    override suspend fun contributions(householdId: String): List<GoalContribution> {
        val mine = mine(householdId)
        return contributions.filter { it.householdId == householdId && mine(it.id) }.sortedByDescending { it.madeOn }
    }

    override suspend fun addContribution(contribution: GoalContribution): GoalContribution {
        val user = creator(contribution.householdId)
        contribution.issue?.let(::fail)
        if (!mine(contribution.householdId)(contribution.goalId)) throw AppError.Unknown("meta de otra persona")
        // Repetir la aportación solo vale con la misma meta, importe y día.
        replayed(contributions.firstOrNull { it.id == contribution.id }, contribution.id, mine(contribution.householdId)) {
            it.goalId == contribution.goalId && it.amountMinor == contribution.amountMinor && it.madeOn == contribution.madeOn
        }?.let { return it }
        return contribution.copy(id = contribution.id.ifEmpty(::id)).also {
            contributions += it
            creators[it.id] = user
        }
    }

    override suspend fun deleteContribution(contributionId: String) {
        val item = contributions.firstOrNull { it.id == contributionId } ?: return
        if (mine(item.householdId)(contributionId)) contributions.removeAll { it.id == contributionId }
    }

    /** Las condiciones de una tarjeta son de quien creó su cuenta (solo se guardan sobre una cuenta propia). */
    private val cards = mutableListOf<CreditCardTerms>()
    private val installments = mutableListOf<CardInstallment>()

    override suspend fun creditCards(householdId: String): List<CreditCardTerms> {
        val mine = mine(householdId)
        return cards.filter { it.householdId == householdId && mine(it.accountId) }
    }

    override suspend fun saveCreditCard(terms: CreditCardTerms): CreditCardTerms {
        creator(terms.householdId)
        val mine = mine(terms.householdId)
        terms.issue?.let(::fail)
        val stored = cards.firstOrNull { it.accountId == terms.accountId }
        // Cambio: solo de unas condiciones propias y sobre la versión leída (el STM05 del servidor).
        if (terms.updatedAt != null && (!mine(terms.accountId) || stored?.updatedAt != terms.updatedAt)) throw AppError.MovementChanged
        if (accounts.none { it.id == terms.accountId && it.kind == AccountKind.CreditCard } || !mine(terms.accountId)) {
            fail("Esa cuenta no es una tarjeta de crédito.")
        }
        checkReferences(mine, terms.payFromAccountId)
        if (terms.updatedAt == null) {
            // Alta: repetirla solo vale con el mismo límite, días y forma de pago.
            replayed(stored, terms.accountId, mine) {
                it.householdId == terms.householdId && it.creditLimit == terms.creditLimit && it.statementDay == terms.statementDay &&
                    it.paymentDay == terms.paymentDay && it.paymentMode == terms.paymentMode
            }?.let { return it }
        }
        val saved = terms.copy(updatedAt = nextVersion())
        cards.removeAll { it.accountId == terms.accountId }
        cards += saved
        return saved
    }

    override suspend fun cardInstallments(householdId: String): List<CardInstallment> {
        val mine = mine(householdId)
        return installments.filter { it.householdId == householdId && mine(it.id) }
    }

    override suspend fun saveInstallment(installment: CardInstallment): CardInstallment {
        val user = creator(installment.householdId)
        val mine = mine(installment.householdId)
        installment.issue?.let(::fail)
        if (installment.updatedAt != null) {
            // Cambio: solo plazo e interés, de un aplazado propio y sobre la versión leída (el STM05 del servidor).
            val stored = requireCurrent(installments.firstOrNull { it.id == installment.id }, installment.id, { it.householdId }, { it.updatedAt }, installment.updatedAt)
            val saved = stored.copy(months = installment.months, rate = installment.rate, updatedAt = nextVersion())
            installments.replaceAll { if (it.id == saved.id) saved else it }
            return saved
        }
        if (movements.none { it.id == installment.movementId && it.accountId == installment.accountId } || !mine(installment.accountId)) {
            fail("Solo se aplazan compras de la tarjeta.")
        }
        // Alta: repetirla solo vale con la misma compra, plazo e interés.
        replayed(installments.firstOrNull { it.id == installment.id }, installment.id, mine) {
            it.movementId == installment.movementId && it.months == installment.months && it.rate == installment.rate
        }?.let { return it }
        // Como el índice único del servidor: un aplazado por compra.
        if (installments.any { it.movementId == installment.movementId }) idUsed()
        return installment.copy(id = installment.id.ifEmpty(::id), updatedAt = nextVersion()).also {
            installments += it
            creators[it.id] = user
        }
    }

    override suspend fun deleteInstallment(installmentId: String) {
        val item = installments.firstOrNull { it.id == installmentId } ?: return
        if (mine(item.householdId)(installmentId)) installments.removeAll { it.id == installmentId }
    }

    private val holdings = mutableListOf<Holding>()
    private val prices = mutableListOf<HoldingPrice>()
    private val trades = mutableListOf<InvestmentTrade>()

    /** El movimiento que apuntó cada operación guardada con cuenta, por el id de la operación. */
    private val tradeMovements = mutableMapOf<String, String>()
    private val plans = mutableListOf<InvestmentPlan>()

    override suspend fun holdings(householdId: String): List<Holding> {
        val mine = mine(householdId)
        return holdings.filter { it.householdId == householdId && mine(it.id) }.sortedBy { it.trimmedName }
    }

    override suspend fun createHolding(holding: Holding): Holding {
        val user = creator(holding.householdId)
        holding.issue?.let(::fail)
        checkReferences(mine(holding.householdId), holding.accountId)
        // Repetir el alta solo vale con el mismo hogar, nombre y tipo.
        replayed(holdings.firstOrNull { it.id == holding.id }, holding.id, mine(holding.householdId)) {
            it.householdId == holding.householdId && it.name == holding.trimmedName && it.kind == holding.kind
        }?.let { return it }
        return holding.copy(id = holding.id.ifEmpty(::id), name = holding.trimmedName, symbol = holding.trimmedSymbol, updatedAt = nextVersion()).also {
            holdings += it
            creators[it.id] = user
        }
    }

    override suspend fun updateHolding(holding: Holding): Holding {
        holding.issue?.let(::fail)
        val stored = requireCurrent(holdings.firstOrNull { it.id == holding.id }, holding.id, { it.householdId }, { it.updatedAt }, holding.updatedAt)
        checkReferences(mine(stored.householdId), holding.accountId)
        val saved = holding.copy(name = holding.trimmedName, symbol = holding.trimmedSymbol, updatedAt = nextVersion())
        holdings.replaceAll { if (it.id == saved.id) saved else it }
        return saved
    }

    override suspend fun deleteHolding(holdingId: String) {
        holdings.firstOrNull { it.id == holdingId }?.let { if (!mine(it.householdId)(holdingId)) return }
        holdings.removeAll { it.id == holdingId }
        prices.removeAll { it.holdingId == holdingId }
        trades.removeAll { it.holdingId == holdingId }
        plans.removeAll { it.holdingId == holdingId }
    }

    override suspend fun holdingPrices(householdId: String): List<HoldingPrice> {
        val mine = mine(householdId)
        return prices.filter { it.householdId == householdId && mine(it.id) }.sortedBy { it.pricedOn }
    }

    override suspend fun recordPrice(price: java.math.BigDecimal, day: LocalDate, holdingId: String): Holding {
        if (price.signum() < 0) fail("El precio no puede ser negativo.")
        val index = holdings.indexOfFirst { it.id == holdingId }
        // Como el servidor: un activo ajeno no se ve.
        if (index < 0 || !mine(holdings[index].householdId)(holdingId)) throw AppError.Unknown("no existe")
        val holding = holdings[index]
        prices.removeAll { it.holdingId == holdingId && it.day == day }
        prices += HoldingPrice(id(), holding.householdId, holdingId, day.toString(), price).also { creators[it.id] = me() }
        if (holding.priceDay?.isAfter(day) == true) return holding
        // Como el servidor: cambiar el precio del activo cambia su versión.
        return holding.copy(price = price, priceOn = day.toString(), updatedAt = nextVersion()).also { holdings[index] = it }
    }

    override suspend fun trades(householdId: String): List<InvestmentTrade> {
        val mine = mine(householdId)
        return trades.filter { it.householdId == householdId && mine(it.id) }.sortedBy { it.tradedOn }
    }

    override suspend fun addTrade(trade: InvestmentTrade, cash: TradeCash?): InvestmentTrade {
        val user = creator(trade.householdId)
        val mine = mine(trade.householdId)
        if (!mine(trade.holdingId)) throw AppError.Unknown("activo de otra persona")
        trades.firstOrNull { trade.id.isNotEmpty() && it.id == trade.id }?.let { stored ->
            // Como el servidor: una operación ajena no se ve, así que ese id ya está usado.
            if (!mine(stored.id)) idUsed()
            // Repetirla solo vale con los mismos datos, también los del movimiento.
            val movement = movements.firstOrNull { it.id == tradeMovements[trade.id] }
            val same = stored.holdingId == trade.holdingId && stored.tradedOn == trade.tradedOn && stored.side == trade.side &&
                stored.quantity.compareTo(trade.quantity) == 0 && stored.price.compareTo(trade.price) == 0 &&
                stored.feeMinor == trade.feeMinor && movement?.accountId == cash?.accountId && movement?.amountMinor == cash?.amountMinor
            if (!same) fail(TransferDraft.STORED_WITH_OTHER_DATA)
            return stored
        }
        trade.issue(trades)?.let(::fail)
        val saved = trade.copy(id = trade.id.ifEmpty { id() }, updatedAt = nextVersion())
        // El movimiento se valida antes de guardar nada: o quedan los dos o ninguno.
        cash?.let {
            val movement = build(MovementDraft(it.accountId, it.categoryId, trade.day, it.amountMinor, it.description), trade.householdId, mine).copy(tradeId = saved.id)
            movements += movement
            creators[movement.id] = user
            tradeMovements[saved.id] = movement.id
        }
        trades += saved
        creators[saved.id] = user
        return saved
    }

    override suspend fun deleteTrade(tradeId: String) {
        val trade = trades.firstOrNull { it.id == tradeId }
        if (trade != null && !mine(trade.householdId)(tradeId)) return
        trade?.deletionIssue(trades)?.let(::fail)
        trades.removeAll { it.id == tradeId }
    }

    override suspend fun investmentPlans(householdId: String): List<InvestmentPlan> {
        val mine = mine(householdId)
        return plans.filter { it.householdId == householdId && mine(it.id) }.sortedBy { it.startsOn }
    }

    override suspend fun createPlan(plan: InvestmentPlan): InvestmentPlan {
        val user = creator(plan.householdId)
        val mine = mine(plan.householdId)
        plan.issue?.let(::fail)
        if (!mine(plan.holdingId)) throw AppError.Unknown("activo de otra persona")
        checkReferences(mine, plan.accountId)
        // Repetir el alta solo vale con el mismo activo, importe y primer día.
        replayed(plans.firstOrNull { it.id == plan.id }, plan.id, mine) {
            it.holdingId == plan.holdingId && it.amountMinor == plan.amountMinor && it.startsOn == plan.startsOn
        }?.let { return it }
        return plan.copy(id = plan.id.ifEmpty(::id), updatedAt = nextVersion()).also {
            plans += it
            creators[it.id] = user
        }
    }

    override suspend fun updatePlan(plan: InvestmentPlan): InvestmentPlan {
        plan.issue?.let(::fail)
        val stored = requireCurrent(plans.firstOrNull { it.id == plan.id }, plan.id, { it.householdId }, { it.updatedAt }, plan.updatedAt)
        checkReferences(mine(stored.householdId), plan.accountId)
        val saved = plan.copy(updatedAt = nextVersion())
        plans.replaceAll { if (it.id == saved.id) saved else it }
        return saved
    }

    override suspend fun deletePlan(planId: String) {
        val plan = plans.firstOrNull { it.id == planId } ?: return
        if (mine(plan.householdId)(planId)) plans.removeAll { it.id == planId }
    }

    /** Los scores son de cada persona, como con el RLS del servidor. */
    private val scores = mutableListOf<CreditScore>()

    override suspend fun creditScores(): List<CreditScore> {
        val user = me()
        return scores.filter { creators[it.id] == user }.sortedByDescending { it.recordedOn }
    }

    override suspend fun addCreditScore(score: CreditScore): CreditScore {
        score.issue?.let(::fail)
        return score.copy(id = id()).also {
            scores += it
            creators[it.id] = me()
        }
    }

    override suspend fun deleteCreditScore(scoreId: String) {
        val user = me()
        scores.removeAll { it.id == scoreId && creators[it.id] == user }
    }

    /** Lo que es de la persona y no de un hogar: scores, calendario de cobro y presupuestos. Se va con su cuenta (ORC-74). */
    internal fun purgeUser(user: String) {
        scores.removeAll { creators[it.id] == user }
        schedules.remove(user)
        budgets.remove(user)
    }
}
