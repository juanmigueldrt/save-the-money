package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Una llamada a una función `create_…` o `update_…` del servidor (ORC-142): su nombre y sus parámetros. Las claves tienen
 * que ser exactamente los nombres de los parámetros de la función: PostgREST no encuentra la función si sobra o falta
 * alguno sin valor por defecto.
 */
internal class RpcCall(val function: String, val params: JsonObject)

/**
 * Lo que manda la app a cada función de alta y de cambio. Aparte de [SupabaseFinance] para poder probarlo sin red:
 * RpcEscriturasTest compara las claves con `testdata/vectors/rpc_escrituras.json`, el mismo fichero que usa
 * `supabase/tests/api/escrituras_idempotentes.py` contra el PostgREST local.
 *
 * Los parámetros van todos, también los nulos: las funciones de cambio no tienen valores por defecto. Un alta que llega
 * sin id (quien llama no es un formulario que vaya a reintentar) recibe uno nuevo.
 */
internal object RpcEscrituras {
    private fun newId() = java.util.UUID.randomUUID().toString()

    /** Los parámetros comunes más uno: el hogar al dar de alta, la versión leída al cambiar. */
    private fun JsonObject.with(key: String, value: String?) = JsonObject(this + (key to JsonPrimitive(value)))

    fun createAccount(draft: AccountDraft, householdId: String) = RpcCall(
        "create_account",
        buildJsonObject {
            put("account", draft.id)
            put("household", householdId)
            put("label", draft.trimmedName)
            put("account_kind", Json.encodeToJsonElement(draft.kind))
            put("opening", draft.openingMinor)
            put("owner", draft.ownerId)
        },
    )

    fun updateAccount(account: Account) = RpcCall(
        "update_account",
        buildJsonObject {
            put("account", account.id)
            put("seen", account.updatedAt)
            put("label", account.name.trim())
            put("account_kind", Json.encodeToJsonElement(account.kind))
            put("opening", account.openingMinor)
            put("owner", account.ownerId)
            put("archived", account.archivedAt)
            put("make_default", account.isDefault && !account.isArchived)
            put("in_net_worth", account.includeInNetWorth)
        },
    )

    /** Qué incluye el saldo de una cuenta de inversión; nulo vuelve a dejarla sin contestar. */
    fun setBalanceIncludes(account: Account, includes: InvestmentBalance?) = RpcCall(
        "set_account_balance_includes",
        buildJsonObject {
            put("account", account.id)
            put("seen", account.updatedAt)
            put("includes", includes?.wire)
        },
    )

    /** El grupo del 50/30/20 solo va en los gastos. */
    private fun BudgetCategory.group() = if (kind == CategoryKind.Expense) budgetGroup else null

    fun createCategory(category: BudgetCategory) = RpcCall(
        "create_category",
        buildJsonObject {
            put("category", category.id.ifEmpty(::newId))
            put("household", category.householdId)
            put("label", category.trimmedName)
            put("category_kind", Json.encodeToJsonElement(category.kind))
            put("budget", Json.encodeToJsonElement(category.group()))
            put("icon_name", category.icon)
        },
    )

    /** Solo nombre, grupo e icono: el tipo de una categoría no se cambia. */
    fun updateCategory(category: BudgetCategory) = RpcCall(
        "update_category",
        buildJsonObject {
            put("category", category.id)
            put("seen", category.updatedAt)
            put("label", category.trimmedName)
            put("budget", Json.encodeToJsonElement(category.group()))
            put("icon_name", category.icon)
        },
    )

    /** Sin versión es uno nuevo (create_extra_budget); con versión, un cambio (update_extra_budget). */
    fun saveExtraBudget(budget: ExtraBudget) = RpcCall(
        if (budget.updatedAt == null) "create_extra_budget" else "update_extra_budget",
        buildJsonObject {
            put("budget", budget.id)
            put("label", budget.trimmedName)
            put("cap", budget.limit)
            put("starts", budget.startsOn.toString())
            put("ends", budget.endsOn?.toString())
            putJsonArray("category_list") { budget.categoryIds.forEach { add(JsonPrimitive(it)) } }
            putJsonArray("account_list") { budget.accountIds.forEach { add(JsonPrimitive(it)) } }
            put("favorite", budget.isFavorite)
            if (budget.updatedAt == null) put("household", budget.householdId) else put("seen", budget.updatedAt)
        },
    )

    /**
     * Lo que comparten create_recurring_series y update_recurring_series. Sin `pendingFrom`, el servidor pone hoy al crear y
     * deja el que había al cambiar.
     */
    private fun RecurringSeries.params() = buildJsonObject {
        put("series", id)
        put("label", trimmedName)
        put("series_kind", Json.encodeToJsonElement(kind))
        put("amount", amountMinor)
        put("account", accountId)
        put("category", categoryId)
        put("step", every)
        put("step_unit", Json.encodeToJsonElement(unit))
        put("starts", startsOn)
        put("ends", endsOn)
        put("remind_days", remindDaysBefore)
        put("archived", archivedAt)
        put("intro_amount", introMinor)
        put("intro_count", introCharges)
        put("pending", createsPending)
        put("pending_start", pendingFrom)
    }

    fun createRecurring(series: RecurringSeries) =
        RpcCall("create_recurring_series", series.copy(id = series.id.ifEmpty(::newId)).params().with("household", series.householdId))

    fun updateRecurring(series: RecurringSeries) = RpcCall("update_recurring_series", series.params().with("seen", series.updatedAt))

    /** El icono va aparte de los demás datos del pago fijo (docs/decisiones/suscripciones.md). */
    fun setRecurringIcon(series: RecurringSeries, icon: String?) = RpcCall(
        "set_recurring_series_icon",
        buildJsonObject {
            put("series", series.id)
            put("seen", series.updatedAt)
            put("icon_name", icon)
        },
    )

    fun updateCharge(charge: RecurringCharge, status: ChargeStatus, transactionId: String?) = RpcCall(
        "update_recurring_charge",
        buildJsonObject {
            put("charge", charge.id)
            put("seen", charge.updatedAt)
            put("new_status", Json.encodeToJsonElement(status))
            put("movement", if (status == ChargeStatus.Pending) null else transactionId)
        },
    )

    fun unpayCharge(chargeId: String, movementId: String?, seen: String?, origin: MovementOrigin?) = RpcCall(
        "unpay_recurring_charge",
        buildJsonObject {
            put("charge", chargeId)
            put("movement", movementId)
            put("seen", seen)
            put("origin", Json.encodeToJsonElement(origin))
        },
    )

    fun undoCharge(movementId: String, seen: String?) = RpcCall(
        "undo_recurring_charge",
        buildJsonObject {
            put("movement", movementId)
            put("seen", seen)
        },
    )

    fun relinkCharge(chargeId: String, movementId: String?, origin: MovementOrigin?, amount: Long?) = RpcCall(
        "relink_recurring_charge",
        buildJsonObject {
            put("charge", chargeId)
            put("movement", movementId)
            put("origin", Json.encodeToJsonElement(origin))
            put("amount", amount)
        },
    )

    /** Lo que comparten create_goal y update_goal. */
    private fun Goal.params() = buildJsonObject {
        put("goal", id)
        put("label", trimmedName)
        put("goal_kind", Json.encodeToJsonElement(kind))
        put("target", targetMinor)
        put("starting", startingMinor)
        put("monthly_plan", monthlyPlanMinor)
        put("due", targetOn)
        put("account", accountId)
        put("icon_name", icon)
        put("completed", completedAt)
        put("archived", archivedAt)
    }

    fun createGoal(goal: Goal) = RpcCall("create_goal", goal.copy(id = goal.id.ifEmpty(::newId)).params().with("household", goal.householdId))

    fun updateGoal(goal: Goal) = RpcCall("update_goal", goal.params().with("seen", goal.updatedAt))

    fun addContribution(contribution: GoalContribution) = RpcCall(
        "create_goal_contribution",
        buildJsonObject {
            put("contribution", contribution.id.ifEmpty(::newId))
            put("household", contribution.householdId)
            put("goal", contribution.goalId)
            put("amount", contribution.amountMinor)
            put("made", contribution.madeOn)
            put("remark", contribution.note)
        },
    )

    /** Lo que comparten create_credit_card y update_credit_card. */
    private fun CreditCardTerms.params() = buildJsonObject {
        put("card", accountId)
        put("credit_limit", creditLimit)
        put("statement", statementDay)
        put("payment", paymentDay)
        put("delay_months", paymentDelayMonths)
        put("mode", Json.encodeToJsonElement(paymentMode))
        put("fixed_payment", fixedPayment)
        put("min_percent", minPaymentPercent)
        put("min_payment", minPayment)
        put("revolving", revolvingRate)
        put("installments", installmentRate)
        put("pay_from", payFromAccountId)
        put("remind_days", remindDaysBefore)
        put("alert", alertPercent)
    }

    /** Sin versión son condiciones nuevas (create_credit_card); con versión, un cambio (update_credit_card). */
    fun saveCreditCard(terms: CreditCardTerms) =
        if (terms.updatedAt == null) {
            RpcCall("create_credit_card", terms.params().with("household", terms.householdId))
        } else {
            RpcCall("update_credit_card", terms.params().with("seen", terms.updatedAt))
        }

    /** Sin versión es un aplazado nuevo (create_card_installment); con versión, un cambio (update_card_installment). */
    fun saveInstallment(installment: CardInstallment) = RpcCall(
        if (installment.updatedAt == null) "create_card_installment" else "update_card_installment",
        buildJsonObject {
            put("installment", installment.id.ifEmpty(::newId))
            put("plan_months", installment.months)
            put("plan_rate", installment.rate)
            if (installment.updatedAt == null) {
                put("household", installment.householdId)
                put("card", installment.accountId)
                put("movement", installment.movementId)
            } else {
                put("seen", installment.updatedAt)
            }
        },
    )

    /** Lo que comparten create_holding y update_holding. La moneda no va: la pone el servidor al crear. */
    private fun Holding.params() = buildJsonObject {
        put("holding", id)
        put("label", trimmedName)
        put("ticker", trimmedSymbol)
        put("holding_kind", Json.encodeToJsonElement(kind))
        put("asset", Json.encodeToJsonElement(assetClass))
        put("account", accountId)
        put("owner", ownerId)
        put("unit_price", price.toPlainString())
        put("priced", priceOn)
        put("fee", feeRate.toPlainString())
        put("remark", note)
        put("archived", archivedAt)
    }

    fun createHolding(holding: Holding) =
        RpcCall("create_holding", holding.copy(id = holding.id.ifEmpty(::newId)).params().with("household", holding.householdId))

    fun updateHolding(holding: Holding) = RpcCall("update_holding", holding.params().with("seen", holding.updatedAt))

    /** Lo que comparten create_investment_plan y update_investment_plan. El activo de un plan no se cambia. */
    private fun InvestmentPlan.params() = buildJsonObject {
        put("plan", id)
        put("account", accountId)
        put("amount", amountMinor)
        put("step", every)
        put("step_unit", Json.encodeToJsonElement(unit))
        put("starts", startsOn)
        put("ends", endsOn)
        put("annual_return", expectedAnnualReturn.toPlainString())
        put("remind_days", remindDaysBefore)
        put("paused", pausedAt)
        put("archived", archivedAt)
    }

    fun createPlan(plan: InvestmentPlan) = RpcCall(
        "create_investment_plan",
        plan.copy(id = plan.id.ifEmpty(::newId)).params().with("household", plan.householdId).with("holding", plan.holdingId),
    )

    fun updatePlan(plan: InvestmentPlan) = RpcCall("update_investment_plan", plan.params().with("seen", plan.updatedAt))

    private fun Dashboard.widgetList() = JsonArray(
        widgets.map {
            buildJsonObject {
                put("id", it.id)
                put("kind", it.kind)
                put("size", Json.encodeToJsonElement(it.size))
                put("settings", it.settings)
            }
        },
    )

    fun createDashboard(dashboard: Dashboard) = RpcCall(
        "create_dashboard",
        buildJsonObject {
            put("dashboard", dashboard.id)
            put("household", dashboard.householdId)
            put("label", dashboard.trimmedName)
            put("place", dashboard.position)
            put("widgets", dashboard.widgetList())
        },
    )

    /** Sin `place`: el primero va el primero. */
    fun createFirstDashboard(dashboard: Dashboard) = RpcCall(
        "create_first_dashboard",
        buildJsonObject {
            put("dashboard", dashboard.id)
            put("household", dashboard.householdId)
            put("label", dashboard.trimmedName)
            put("widgets", dashboard.widgetList())
        },
    )

    /** Solo el nombre: con `place` nulo, el servidor deja la posición que había. */
    fun renameDashboard(dashboard: Dashboard) = RpcCall(
        "update_dashboard",
        buildJsonObject {
            put("dashboard", dashboard.id)
            put("seen", dashboard.updatedAt)
            put("label", dashboard.trimmedName)
            put("place", null as String?)
        },
    )

    fun saveDashboardWidgets(dashboard: Dashboard) = RpcCall(
        "save_dashboard_widgets",
        buildJsonObject {
            put("dashboard", dashboard.id)
            put("seen", dashboard.updatedAt)
            put("widgets", dashboard.widgetList())
        },
    )

    /** Lo que comparten create_loan y update_loan. */
    private fun Loan.params() = buildJsonObject {
        put("loan", id)
        put("loan_direction", Json.encodeToJsonElement(direction))
        put("person_name", trimmedPerson)
        put("amount", amountMinor)
        put("lent", lentOn)
        put("due", dueOn)
        put("remind_me", remind)
        put("remark", note)
    }

    fun createLoan(loan: Loan) = RpcCall("create_loan", loan.params().with("household", loan.householdId))

    fun updateLoan(loan: Loan) = RpcCall("update_loan", loan.params().with("seen", loan.updatedAt).with("settled", loan.settledOn))

    fun createSavingsCircle(circle: SavingsCircle) = RpcCall(
        "create_savings_circle",
        buildJsonObject {
            circle.clean.params().forEach { (key, value) -> put(key, value) }
            put("household", circle.householdId)
            put("circle_kind", Json.encodeToJsonElement(circle.kind))
        },
    )

    /** El tipo no va: no cambia después de crearla. */
    fun updateSavingsCircle(circle: SavingsCircle) = RpcCall(
        "update_savings_circle",
        buildJsonObject {
            circle.clean.params().forEach { (key, value) -> put(key, value) }
            put("seen", circle.updatedAt)
            put("received", circle.payoutReceivedOn)
            put("archived", circle.archivedAt)
        },
    )

    /** Lo que comparten create_savings_circle y update_savings_circle. */
    private fun SavingsCircle.params() = buildJsonObject {
        put("circle", id)
        put("label", name)
        put("cadence_kind", Json.encodeToJsonElement(cadence))
        put("starts", startsOn)
        put("my_target", myTargetMinor)
        put("people_count", people)
        put("contribution", contributionMinor)
        put("turn_names", Json.encodeToJsonElement(turns))
        put("mine", myTurn)
        put("remark", note)
    }

    fun createCircleContribution(contribution: CircleContribution) = RpcCall(
        "create_savings_circle_contribution",
        buildJsonObject {
            put("contribution", contribution.id)
            put("household", contribution.householdId)
            put("circle", contribution.circleId)
            put("amount", contribution.amountMinor)
            put("made", contribution.madeOn)
        },
    )
}
