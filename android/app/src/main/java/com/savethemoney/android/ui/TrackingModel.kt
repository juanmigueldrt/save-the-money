package com.savethemoney.android.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.ComparisonFilter
import com.savethemoney.android.data.CreditScore
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.GroupedSpending
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementAmount
import com.savethemoney.android.data.NetWorth
import com.savethemoney.android.data.NetWorthPoint
import com.savethemoney.android.data.ReportPeriod
import com.savethemoney.android.data.reportWindowStart
import java.time.LocalDate
import java.time.YearMonth

/** Patrimonio con su historia, score e informes (TrackingModel de iOS). */
class TrackingModel(private val household: Household, private val service: FinanceService, val today: () -> LocalDate) {
    /** Todos los movimientos, sólo con cuenta, día e importe: rehacen el patrimonio mes a mes. */
    var amounts by mutableStateOf(emptyList<MovementAmount>())
        private set

    /** [amounts] ha llegado alguna vez: sin ellos, la evolución sería otra. */
    var amountsLoaded by mutableStateOf(false)
        private set

    /** [scores] ha llegado alguna vez. */
    var scoresLoaded by mutableStateOf(false)
        private set

    /** Movimientos desde [reportWindowStart]: lo que pintan los informes (ORC-149). */
    var reportMovements by mutableStateOf(emptyList<Movement>())
        private set

    /** [reportMovements] ha llegado alguna vez: sin ellos, un informe a cero sería falso. */
    var reportsLoaded by mutableStateOf(false)
        private set

    /** Lo que necesita Comparar ha llegado alguna vez. */
    var comparisonLoaded by mutableStateOf(false)
        private set

    /** Por qué no llegó lo de Comparar. Aparte de [error], que también cambian Patrimonio, el score y los informes. */
    var comparisonError by mutableStateOf<String?>(null)
        private set
    private var comparisonReads by mutableIntStateOf(0)

    /** Se está leyendo lo de Comparar. */
    val isReadingComparison: Boolean get() = comparisonReads > 0

    /** Hay movimientos anteriores a [reportMovements]: los datos no empiezan en el primero de ellos. */
    var hasOlderMovements by mutableStateOf(false)
        private set

    /** El filtro de la tarjeta Comparar de 2x2; al tocarla se abre la pantalla con él. */
    var compareFilter by mutableStateOf(ComparisonFilter.Expense)
    private var reportsFor: Any? = null
    var scores by mutableStateOf(emptyList<CreditScore>())
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Qué lectura gana cuando dos se cruzan (ORC-144). */
    private val turns = ReadTurns()

    val latestScore: CreditScore? get() = scores.firstOrNull()

    /** Con la cartera de [investments]. */
    fun history(accounts: List<Account>, months: Int, investments: InvestmentModel): List<NetWorthPoint> =
        NetWorth.history(accounts, amounts, months, YearMonth.from(today()), investments.holdings, investments.trades, investments.prices)

    /** Meses desde el primer movimiento hasta hoy, ambos incluidos. */
    val monthsWithData: Int get() {
        val first = firstMonth ?: return 2
        return (java.time.temporal.ChronoUnit.MONTHS.between(first, YearMonth.from(today())).toInt() + 1).coerceAtLeast(2)
    }

    /** Se recalcula sólo cuando cambian los movimientos, no en cada recomposición. */
    private val firstMonth by derivedStateOf { amounts.minOfOrNull { YearMonth.from(it.day) } }

    private suspend fun guarded(block: suspend (turn: Long) -> Unit) {
        val turn = turns.next()
        try {
            block(turn)
            turns.store(::error, null, turn)
        } catch (e: Exception) {
            turns.fallaCarga(::error, turn, e)
        }
    }

    suspend fun loadMovements() = guarded { turn ->
        turns.store(::amounts, service.movementAmounts(household.id), turn)
        amountsLoaded = true
    }

    suspend fun loadReports() = guarded { turn ->
        val from = reportWindowStart(today(), household.monthStartDay)
        turns.store(::reportMovements, service.movements(household.id, from, LocalDate.of(2999, 12, 31)), turn)
        reportsLoaded = true
    }

    /** Los gastos por etiqueta o beneficiario en el mismo tramo que los demás informes: el mes, desde el día en que empieza en el hogar. */
    fun grouped(grouping: GroupedSpending.Grouping, categories: List<BudgetCategory>, period: ReportPeriod): List<GroupedSpending> =
        GroupedSpending.report(grouping, reportMovements, categories, period.range(today(), household.monthStartDay))

    /** [loadReports], y si había algo antes que no sea de [transferCategoryIds]. false si falla: [comparisonError] dice por qué. */
    private suspend fun readComparison(transferCategoryIds: Set<String>): Boolean {
        val turn = turns.next()
        comparisonReads++
        try {
            val from = reportWindowStart(today(), household.monthStartDay)
            val movements = service.movements(household.id, from, LocalDate.of(2999, 12, 31))
            val older = service.hasMovementsBefore(household.id, from, transferCategoryIds)
            turns.store(::reportMovements, movements, turn)
            turns.store(::hasOlderMovements, older, turn)
            comparisonLoaded = true
            turns.store(::comparisonError, null, turn)
            return true
        } catch (e: Exception) {
            turns.fallaCarga(::comparisonError, turn, e)
            return false
        } finally {
            comparisonReads--
        }
    }

    /** Lo que necesita Comparar. Sin [siempre], no se repite si ya se leyó con ese mismo [origen]. */
    suspend fun loadComparison(transferCategoryIds: Set<String>, origen: Any, siempre: Boolean) {
        if (!siempre && origen == reportsFor) return
        if (readComparison(transferCategoryIds)) reportsFor = origen
    }

    suspend fun loadScores() = guarded { turn ->
        turns.store(::scores, service.creditScores(), turn)
        scoresLoaded = true
    }

    // Escrituras: cada una corre como [escritura], así que termina (y recarga) aunque se salga de la pantalla.

    /** Una escritura falló cuando su pantalla ya no estaba: el aviso sale en el error del modelo. */
    private fun sinPantalla(e: Exception) {
        turns.changed(::error, (e as? AppError)?.message ?: AppError.Unknown("app").message)
    }

    suspend fun add(score: CreditScore): Unit = escritura(::sinPantalla) {
        score.issue?.let { throw AppError.InvalidInput(it) }
        val saved = service.addCreditScore(score)
        // Se ve ya, aunque falle la recarga: así no se vuelve a apuntar.
        turns.changed(::scores, (scores + saved).sortedByDescending { it.recordedOn })
        reloadAfterSave { reloadScores() }?.let { turns.changed(::error, it) }
    }

    suspend fun delete(score: CreditScore): Unit = escritura(::sinPantalla) {
        service.deleteCreditScore(score.id)
        turns.changed(::scores, scores.filter { it.id != score.id })
    }

    private suspend fun reloadScores() {
        val turn = turns.next()
        turns.store(::scores, service.creditScores(), turn)
    }
}
