package com.savethemoney.android.data

import com.savethemoney.android.ui.FinanceModel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/**
 * Vectores de `testdata/vectors/`, compartidos con iOS (SharedVectorsTests.swift).
 * Si uno falla aquí y no allí (o al revés), iOS y Android ya no calculan lo mismo.
 */
class SharedVectorsTest {
    /** Gradle corre las pruebas desde `android/app`. */
    private fun load(name: String, key: String = "vectors"): JsonArray =
        Json.parseToJsonElement(File("../../testdata/vectors/$name").readText()).jsonObject[key]!!.jsonArray
            .also { assertFalse("$name sin vectores", it.isEmpty()) }

    private operator fun JsonElement.get(key: String): JsonElement? = jsonObject[key]?.takeUnless { it is JsonNull }
    private fun JsonElement.str(key: String): String = this[key]!!.jsonPrimitive.content
    private fun JsonElement.int(key: String): Int = this[key]!!.jsonPrimitive.int
    private fun JsonElement.date(key: String): LocalDate = LocalDate.parse(str(key))
    private fun JsonElement.long(key: String): Long = this[key]!!.jsonPrimitive.long
    private fun JsonElement.rango(key: String): String = this[key]!!.jsonArray.joinToString("..") { it.jsonPrimitive.content }

    @Test
    fun monthlyTotalStartsAndEnds() {
        for (v in load("monthly_total.json")) {
            val series = v["series"]!!.jsonArray.map { s ->
                RecurringSeries("s", "h", "Serie", kind = RecurringKind.Subscription, amountMinor = s.long("amount"),
                    startsOn = s.str("startsOn"), endsOn = s["endsOn"]?.jsonPrimitive?.content)
            }
            assertEquals(v.str("name"), v.long("expected"), series.monthlyTotal(RecurringKind.Subscription, v.date("day")))
        }
    }

    @Test
    fun moneyParsing() {
        for (v in load("money_parse.json")) {
            assertEquals("«${v.str("input")}»", v["minor"]?.jsonPrimitive?.long, Money.parse(v.str("input")))
        }
    }

    @Test
    fun decimalParsing() {
        for (v in load("decimal_parse.json")) {
            val expected = v["value"]?.jsonPrimitive?.content?.toBigDecimal()
            val got = parseDecimal(v.str("input"), v.int("maxFractionDigits"))
            // Sin ceros finales: para BigDecimal 1250 y 1250.0 no son iguales.
            assertEquals("«${v.str("input")}» con ${v.str("maxFractionDigits")} decimales", expected?.stripTrailingZeros(), got?.stripTrailingZeros())
        }
    }

    /** Cuentas, saldos, movimientos, activos, operaciones y precios de un caso de `net_worth.json`. */
    private class NetWorthData(v: JsonElement) {
        val accounts = v["accounts"]!!.jsonArray.map {
            Account(
                it.str("key"), "home", it.str("key"),
                kind = it["kind"]?.let { k -> AccountKind.entries.first { e -> e.name.lowercase() == k.jsonPrimitive.content.replace("_", "") } } ?: AccountKind.Checking,
                openingMinor = it["opening"]?.jsonPrimitive?.long ?: 0,
                archivedAt = it["archivedAt"]?.jsonPrimitive?.content ?: if (it["archived"]?.jsonPrimitive?.boolean == true) "1970-01-01T00:00:00+00:00" else null,
                createdAt = it["createdAt"]?.jsonPrimitive?.content,
                includeInNetWorth = it["includeInNetWorth"]?.jsonPrimitive?.content?.toBooleanStrict() ?: true,
                balanceIncludes = it["balanceIncludes"]?.jsonPrimitive?.content,
            )
        }
        val balances = v["accounts"]!!.jsonArray.mapNotNull { a -> a["balance"]?.let { a.str("key") to it.jsonPrimitive.long } }.toMap()
        val movements = v["movements"]?.jsonArray.orEmpty().mapIndexed { i, m ->
            Movement("m$i", "home", m.str("account"), null, m.str("day"), m["amount"]!!.jsonPrimitive.long, "Movimiento")
        }
        val holdings = v["holdings"]?.jsonArray.orEmpty().map {
            Holding(
                it.str("key"), "home", it.str("key"), currency = it["currency"]?.jsonPrimitive?.content ?: Region.CURRENCY,
                accountId = it["account"]?.jsonPrimitive?.content,
                price = BigDecimal(it.str("price")), priceOn = it["priceOn"]?.jsonPrimitive?.content,
                archivedAt = if (it["archived"]?.jsonPrimitive?.boolean == true) "1970-01-01T00:00:00+00:00" else null,
            )
        }
        val trades = v["trades"]?.jsonArray.orEmpty().mapIndexed { i, t ->
            InvestmentTrade(
                "t$i", "home", t.str("holding"), t.str("day"), if (t.str("side") == "sell") TradeSide.Sell else TradeSide.Buy,
                BigDecimal(t.str("quantity")), BigDecimal(t.str("price")),
            )
        }
        val prices = v["prices"]?.jsonArray.orEmpty().mapIndexed { i, p -> HoldingPrice("p$i", "home", p.str("holding"), p.str("day"), BigDecimal(p.str("price"))) }

        private operator fun JsonElement.get(key: String): JsonElement? = jsonObject[key]?.takeUnless { it is JsonNull }
        private fun JsonElement.str(key: String): String = this[key]!!.jsonPrimitive.content
    }

    @Test
    fun netWorthHistory() {
        for (v in load("net_worth.json", "cases")) {
            val d = NetWorthData(v)
            val through = YearMonth.parse(v.str("through"))
            val history = NetWorth.history(d.accounts, d.movements, v.int("months"), through, d.holdings, d.trades, d.prices)
            val name = v.str("name")
            fun expected(key: String) = v[key]?.jsonArray?.map { it.jsonPrimitive.long }
            assertEquals(name, expected("assets"), history.map { it.assets })
            assertEquals(name, expected("liabilities"), history.map { it.liabilities })
            assertEquals(name, expected("net"), history.map { it.net })
            assertEquals(name, expected("investments") ?: List(v.int("months")) { 0L }, history.map { it.investments })
            // ORC-149: con los movimientos reducidos sale el mismo patrimonio.
            assertEquals(name, history, NetWorth.history(d.accounts, d.movements.map(::MovementAmount), v.int("months"), through, d.holdings, d.trades, d.prices))
        }
    }

    @Test
    fun netWorthToday() {
        for (v in load("net_worth.json", "current")) {
            val d = NetWorthData(v)
            val point = NetWorth.current(d.accounts, d.balances, LocalDate.parse("2026-12-21"), d.holdings, d.trades)
            val name = v.str("name")
            assertEquals(name, v.long("assets"), point.assets)
            assertEquals(name, v.long("liabilities"), point.liabilities)
            assertEquals(name, v.long("investments"), point.investments)
            assertEquals(name, v.long("net"), point.net)
            // «Saldo total»: lo que hay en las cuentas, y la lista que lo explica suma lo mismo.
            v["inAccounts"]?.let { assertEquals(name, it.jsonPrimitive.long, point.inAccounts) }
            assertEquals(name, point.inAccounts, NetWorth.inAccounts(d.accounts, d.balances, d.holdings, d.trades).sumOf { it.second })
            assertEquals(name, v["unanswered"]!!.jsonArray.map { it.jsonPrimitive.content }, NetWorth.unanswered(d.accounts, d.holdings, d.trades).map { it.name })
        }
    }

    @Test
    fun netWorthMonthChange() {
        for (v in load("net_worth.json", "monthChange")) {
            val d = NetWorthData(v)
            val change = MonthSummary.netWorthChange(d.accounts, d.movements, v.date("today"), v.int("monthStartDay"), d.holdings, d.trades, d.prices)
            assertEquals(v.str("name"), v.long("change"), change)
        }
    }

    /** ORC-96: intereses, cuotas, mensualidades y proyecciones con decimales exactos, al céntimo. */
    @Test
    fun interestIsExactToTheCent() {
        for (v in load("interest.json", "installments")) {
            val got = CardInstallment.payment(v.long("principal"), v.int("months"), v["rate"]!!.jsonPrimitive.double)
            assertEquals("${v.str("principal")} en ${v.str("months")} meses al ${v.str("rate")} %", v.long("payment"), got)
        }
        for (v in load("interest.json", "monthlyInterest")) {
            val got = CreditCardCalculator.monthlyInterest(v.long("capital"), v["rate"]!!.jsonPrimitive.double)
            assertEquals("${v.str("capital")} al ${v.str("rate")} %", v.long("interest"), got)
        }
        for (v in load("interest.json", "recurringMonthly")) {
            val unit = RecurrenceUnit.entries.first { it.name.lowercase() == v.str("unit") }
            assertEquals("${v.str("amount")} cada ${v.str("every")} ${v.str("unit")}", v.long("monthly"), Recurrence(v.int("every"), unit).monthly(v.long("amount")))
        }
        for (v in load("interest.json", "projection")) {
            val plan = InvestmentPlan("p", "h", "a", amountMinor = v.long("monthly"), startsOn = "2026-01-01", expectedAnnualReturn = v.str("rate").toBigDecimal())
            assertEquals("${v.str("monthly")} al ${v.str("rate")} % en ${v.str("months")} meses", v.long("value"), plan.projectedValue(v.int("months")))
        }
    }

    @Test
    fun cardInstallmentsAndStatementDates() {
        for (v in load("card_installments.json", "installments")) {
            val got = CardInstallment.payment(v["principal"]!!.jsonPrimitive.long, v.int("months"), v["rate"]!!.jsonPrimitive.double)
            assertEquals("${v.str("principal")} en ${v.str("months")} meses al ${v.str("rate")} %", v["payment"]!!.jsonPrimitive.long, got)
        }
        for (v in load("card_installments.json", "statementDates")) {
            val terms = CreditCardTerms(
                accountId = "card", householdId = "home", creditLimit = 100_000,
                statementDay = v.int("statementDay"), paymentDay = v.int("paymentDay"), paymentDelayMonths = v.int("paymentDelayMonths"),
            )
            val closing = terms.statementClosing(v.date("purchase"))
            val label = "compra ${v.str("purchase")}"
            assertEquals(label, v.date("closing"), closing)
            assertEquals(label, v.date("payment"), terms.paymentDate(closing))
            assertEquals(label, v.date("cycleStart"), terms.cycleStart(closing))
        }
    }

    /** ORC-132: desde qué día hay que cargar los movimientos de la tarjeta. */
    @Test
    fun cardUnpaidStatements() {
        val vectors = load("card_installments.json", "unpaidStatements")
        assertFalse(vectors.isEmpty())
        for (v in vectors) {
            val terms = CreditCardTerms(
                accountId = "card", householdId = "home", creditLimit = 100_000,
                statementDay = v.int("statementDay"), paymentDay = v.int("paymentDay"), paymentDelayMonths = v.int("paymentDelayMonths"),
            )
            val first = CreditCardCalculator.firstUnpaidStatement(terms, v.date("today"))
            val label = "hoy ${v.str("today")}"
            assertEquals(label, v.date("firstUnpaid"), first)
            assertEquals(label, v.date("since"), terms.cycleStart(first))
        }
    }

    @Test
    fun cardSummaries() {
        for (v in load("card_installments.json", "summaries")) {
            val name = v.str("name")
            val terms = CreditCardTerms(
                accountId = "card", householdId = "home", creditLimit = 300_000,
                statementDay = v.int("statementDay"), paymentDay = v.int("paymentDay"), paymentDelayMonths = v.int("paymentDelayMonths"),
            )
            val movements = v["movements"]!!.jsonArray.map {
                val category = when {
                    it["payment"]?.jsonPrimitive?.content == "true" -> "transfer"
                    it["refund"]?.jsonPrimitive?.content == "true" -> "shopping"
                    else -> null
                }
                Movement(it.str("key"), "home", "card", category, it.str("day"), it["amount"]!!.jsonPrimitive.long, it.str("key"))
            }
            // Un aplazado cuya compra no está en la lista apunta a un movimiento que no se ha cargado.
            val plans = v["installments"]!!.jsonArray.mapIndexed { i, it ->
                CardInstallment("plan$i", "home", "card", it.str("movement"), it.int("months"), it["rate"]!!.jsonPrimitive.double)
            }
            val s = CreditCardCalculator.summary(terms, v["balance"]!!.jsonPrimitive.long, movements, plans, setOf("transfer"), v.date("today"))
            assertEquals(name, v["used"]!!.jsonPrimitive.long, s.used)
            assertEquals(name, v["revolvingBalance"]!!.jsonPrimitive.long, s.revolvingBalance)
            assertEquals(name, v.int("unresolved"), s.unresolvedInstallments.size)
            assertEquals(name, v.int("uncategorized"), s.uncategorizedCredits.size)
            val got = s.payments.map { "${it.due} ${it.amount} ${it.purchases} ${it.installments} ${it.interest}" }
            val expected = v["payments"]!!.jsonArray.map {
                "${it.str("due")} ${it.str("amount")} ${it.str("purchases")} ${it.str("installments")} ${it.str("interest")}"
            }
            assertEquals(name, expected, got)
        }
    }

    /** ORC-499: un cargo con su pago ya apuntado está pagado. */
    @Test
    fun cardPaidCharges() {
        for (v in load("card_installments.json", "paidCharges")) {
            val name = v.str("name")
            val terms = CreditCardTerms(
                accountId = "card", householdId = "home", creditLimit = 300_000,
                statementDay = v.int("statementDay"), paymentDay = v.int("paymentDay"), paymentDelayMonths = v.int("paymentDelayMonths"),
                paymentMode = CardPaymentMode.entries.first { it.name.equals(v.str("paymentMode"), ignoreCase = true) },
                fixedPayment = v["fixedPayment"]?.jsonPrimitive?.long,
            )
            val movements = v["movements"]!!.jsonArray.mapIndexed { i, it ->
                val category = if (it["payment"] != null) "transfer" else if (it["refund"] != null) "shopping" else null
                Movement("m$i", "home", "card", category, it.str("day"), it.long("amount"), "Movimiento de prueba")
            }
            // `movement` es la posición de la compra en `movements`.
            val plans = v["installments"]?.jsonArray.orEmpty().mapIndexed { i, it ->
                CardInstallment("plan$i", "home", "card", "m${it.int("movement")}", it.int("months"), it["rate"]!!.jsonPrimitive.double)
            }
            val s = CreditCardCalculator.summary(terms, movements.sumOf { it.amountMinor }, movements, plans, setOf("transfer"), v.date("today"))
            assertEquals(name, v["paid"]!!.jsonArray.map { it.jsonPrimitive.content }, s.payments.filter { it.isPaid }.map { it.due.toString() })
            val expected = v["pending"]!!.jsonArray.map { "${it.str("due")} ${it.long("amount")}" }
            assertEquals(name, expected, s.pending.take(expected.size).map { "${it.due} ${it.amount}" })
        }
    }

    @Test
    fun paymentCalendar() {
        for (v in load("payment_calendar.json")) {
            val s = v["series"]!!
            val series = RecurringSeries(
                id = "serie", householdId = "home", name = "Serie",
                kind = RecurringKind.entries.first { it.name.equals(s.str("kind"), ignoreCase = true) },
                amountMinor = s["amount"]!!.jsonPrimitive.long,
                every = s.int("every"),
                unit = RecurrenceUnit.entries.first { it.name.equals(s.str("unit"), ignoreCase = true) },
                startsOn = s.str("startsOn"), endsOn = s["endsOn"]?.jsonPrimitive?.content,
                introMinor = s["introAmount"]?.jsonPrimitive?.longOrNull, introCharges = s["introCharges"]?.jsonPrimitive?.intOrNull,
            )
            val got = PaymentCalendar(listOf(series), emptyList(), emptyList()) { "" }.between(v.date("from"), v.date("through"))
                .map { "${it.day} ${it.amount}" }
            val expected = v["payments"]!!.jsonArray.map { "${it.str("day")} ${it["amount"]!!.jsonPrimitive.long}" }
            assertEquals(v.str("name"), expected, got)
        }
    }

    @Test
    fun paymentStatus() {
        val file = Json.parseToJsonElement(File("../../testdata/vectors/payment_status.json").readText())
        val month = YearMonth.parse(file.str("month"))
        for (v in load("payment_status.json")) {
            val schedule = schedule(v, file.date("today"))
            val got = schedule.month(month)
            val expected = v["payments"]!!.jsonArray.map { p -> p.jsonArray.joinToString(" ") { it.jsonPrimitive.content } }
            assertEquals(v.str("name"), expected, got.all.map { "${it.series.id} ${it.due} ${it.amount} ${it.status.name.lowercase()}" })
            assertEquals(v.str("name"), v.long("openTotal"), got.openTotal)
            assertEquals(v.str("name"), v.long("paidTotal"), got.paidTotal)
            // El próximo, aunque sea de otro mes.
            assertEquals(v.str("name"), v["next"]?.jsonArray?.joinToString(" ") { it.jsonPrimitive.content }, schedule.next?.let { "${it.series.id} ${it.due}" })
            for ((day, mark) in v["marks"]!!.jsonObject) {
                assertEquals("${v.str("name")}: $day", mark.jsonPrimitive.content, got.mark(LocalDate.parse(day)).name.lowercase())
            }
        }
    }

    /** Los pagos fijos y cargos de un caso de `payment_status.json` o de `monthly_bills.json`. */
    private fun schedule(v: JsonElement, today: LocalDate): PaymentSchedule {
        val series = v["series"]!!.jsonArray.map { s ->
            RecurringSeries(
                id = s.str("id"), householdId = "home", name = s.str("id"),
                kind = RecurringKind.entries.first { it.name.equals(s.str("kind"), ignoreCase = true) },
                amountMinor = s.long("amount"), every = s.int("every"),
                unit = RecurrenceUnit.entries.first { it.name.equals(s.str("unit"), ignoreCase = true) },
                startsOn = s.str("startsOn"), endsOn = s["endsOn"]?.jsonPrimitive?.content, pendingFrom = s["pendingFrom"]?.jsonPrimitive?.content,
                createsPending = s["createsPending"]?.jsonPrimitive?.content != "false",
                archivedAt = s["archived"]?.let { "2026-12-16T10:00:00Z" },
            )
        }
        val charges = v["charges"]!!.jsonArray.map { c ->
            RecurringCharge(
                "${c.str("series")}-${c.str("due")}", "home", c.str("series"), c.str("due"), c.long("amount"),
                ChargeStatus.entries.first { it.name.equals(c.str("status"), ignoreCase = true) },
            )
        }
        return PaymentSchedule(series, charges, today)
    }

    /** El PDF de pagos: lo mismo que enseña Pagos (ORC-453). */
    @Test
    fun monthlyBills() {
        val file = Json.parseToJsonElement(File("../../testdata/vectors/monthly_bills.json").readText())
        val schedule = schedule(file, file.date("today"))
        for (v in load("monthly_bills.json")) {
            val bills = MonthlyBills(schedule, YearMonth.parse(v.str("month")))
            val expected = v["lines"]!!.jsonArray.map { l -> l.jsonArray.joinToString(" ") { it.jsonPrimitive.content } }
            assertEquals(v.str("name"), expected, bills.lines.map { "${it.seriesId} ${it.due} ${it.amount} ${it.status.name.lowercase()}" })
            assertEquals(v.str("name"), v.long("total"), bills.total)
            assertEquals(v.str("name"), v.long("open"), bills.open)
            assertEquals(v.str("name"), v.long("subscriptions"), bills.total(RecurringKind.Subscription))
            assertEquals(v.str("name"), v.long("essentials"), bills.total(RecurringKind.Essential))
        }
    }

    @Test
    fun subscriptions() {
        val file = Json.parseToJsonElement(File("../../testdata/vectors/subscriptions.json").readText()).jsonObject
        val series = file.getValue("series").jsonArray.map { it.jsonObject }.map { s ->
            fun text(key: String) = s[key]?.jsonPrimitive?.content
            RecurringSeries(
                s.str("id"), "home", s.str("name"), if (text("kind") == "essential") RecurringKind.Essential else RecurringKind.Subscription, s.long("amount"),
                every = text("every")?.toInt() ?: 1,
                unit = when (text("unit")) {
                    "week" -> RecurrenceUnit.Week
                    "year" -> RecurrenceUnit.Year
                    else -> RecurrenceUnit.Month
                },
                startsOn = s.str("startsOn"), endsOn = text("endsOn"), archivedAt = "2026-06-01T00:00:00Z".takeIf { text("archived") == "true" },
                introMinor = text("introAmount")?.toLong(), introCharges = text("introCharges")?.toInt(),
            )
        }
        val list = SubscriptionList(series, emptyList(), file.date("today"))
        for (v in load("subscriptions.json")) {
            fun ids(key: String) = v[key]!!.jsonArray.map { it.jsonPrimitive.content }
            assertEquals(v["ranking"]!!.jsonArray.map { r -> r.jsonArray.joinToString(" ") { it.jsonPrimitive.content } }, list.ranking.map { "${it.series.id} ${it.monthly}" })
            assertEquals(ids("monthlyOnly"), list.ranking(SubscriptionCycle.Monthly).map { it.series.id })
            assertEquals(ids("yearlyOnly"), list.ranking(SubscriptionCycle.Yearly).map { it.series.id })
            assertEquals(ids("later"), list.later.map { it.series.id })
            assertEquals(v.long("monthly"), list.monthly)
            assertEquals("el mismo total que en Pagos fijos", series.monthlyTotal(RecurringKind.Subscription, file.date("today")), list.monthly)
            assertEquals(v.long("yearly"), list.yearly)
            assertEquals(v.str("next"), list.next?.series?.id)
        }
    }

    @Test
    fun loans() {
        val file = Json.parseToJsonElement(File("../../testdata/vectors/loans.json").readText())
        val today = file.date("today")
        fun direction(text: String) = if (text == "owed_to_me") LoanDirection.OwedToMe else LoanDirection.IOwe
        val loans = file.jsonObject.getValue("loans").jsonArray.map { l ->
            Loan(
                l.str("id"), "home", direction(l.str("direction")), l.str("person"), l.long("amount"), l.str("lent"),
                dueOn = l.jsonObject["due"]?.jsonPrimitive?.content, settledOn = l.jsonObject["settled"]?.jsonPrimitive?.content,
            )
        }
        for (v in load("loans.json")) {
            val name = v.str("direction")
            val book = LoanBook(loans, direction(name), today)
            assertEquals(name, v["open"]!!.jsonArray.map { o -> o.jsonArray.joinToString(" ") { it.jsonPrimitive.content } }, book.open.map { "${it.id} ${it.status(today).name.lowercase()}" })
            assertEquals(name, v["settled"]!!.jsonArray.map { it.jsonPrimitive.content }, book.settled.map { it.id })
            assertEquals(name, v.long("total"), book.total)
            assertEquals(name, v.int("people"), book.people.size)
            assertEquals(name, v.str("next"), book.next?.id)
            assertEquals(name, v["overdue"]!!.jsonArray.map { it.jsonPrimitive.content }, book.overdue.map { it.id })
        }
    }

    @Test
    fun goalProgress() {
        for (v in load("goal_progress.json")) {
            val name = v.str("name")
            val goal = Goal("m", "home", name, targetMinor = v.long("target"), startingMinor = v.long("starting"))
            val puts = v["contributions"]!!.jsonArray.mapIndexed { i, c -> GoalContribution("$i", "home", "m", c.jsonPrimitive.long, "2026-12-01") }
            val p = GoalProgress(goal, puts, LocalDate.of(2026, 12, 21))
            assertEquals(name, v.long("saved"), p.saved)
            assertEquals(name, v.int("percent"), p.percent)
        }
    }

    @Test
    fun savingsCircles() {
        val today = Json.parseToJsonElement(File("../../testdata/vectors/savings_circles.json").readText()).date("today")
        for (v in load("savings_circles.json")) {
            val name = v.str("name")
            fun text(key: String) = v[key]?.jsonPrimitive?.contentOrNull
            val circle = SavingsCircle(
                name, "home", name, if (v.str("kind") == "pot") CircleKind.Pot else CircleKind.Rotating,
                when (v.str("cadence")) {
                    "week" -> CircleCadence.Week
                    "fortnight" -> CircleCadence.Fortnight
                    else -> CircleCadence.Month
                },
                v.str("starts"), myTargetMinor = text("my_target")?.toLong(), contributionMinor = text("contribution")?.toLong(),
                turns = v["turns"]?.jsonArray?.map { it.jsonPrimitive.content }, myTurn = text("my_turn")?.toInt(), payoutReceivedOn = text("received"),
            )
            val puts = v["contributions"]!!.jsonArray.mapIndexed { i, c -> CircleContribution("$i", "home", name, c.jsonArray[1].jsonPrimitive.content.toLong(), c.jsonArray[0].jsonPrimitive.content) }
            val p = CircleProgress(circle, puts, today)
            assertNull(name, circle.issue)
            assertEquals(name, v.long("put"), p.put)
            assertEquals(name, v.long("remaining"), p.remaining)
            assertEquals(name, v.int("percent"), p.percent)
            assertEquals(name, text("suggested")?.toLong(), p.suggested)
            if (circle.kind == CircleKind.Pot) {
                assertEquals(name, text("next"), p.nextDay?.toString())
                continue
            }
            assertEquals(name, v.long("payout"), p.payout)
            assertEquals(name, v.int("turn"), p.currentTurn)
            assertEquals(name, text("ends"), p.turnEnds?.toString())
            assertEquals(name, text("finished").toBoolean(), p.isFinished)
            assertEquals(name, text("collector"), p.collector)
            assertEquals(name, text("my_day"), p.myDay?.toString())
            assertEquals(name, text("awaits").toBoolean(), p.awaitsPayout)
            assertEquals(name, v.long("due"), p.due)
            assertEquals(name, v.long("late"), p.late)
        }
    }

    @Test
    fun budgetPeriods() {
        for (v in load("budget_periods.json")) {
            val schedule = PaySchedule(
                PayFrequency.of(v.str("frequency"))!!, v.int("day1"), v["day2"]?.jsonPrimitive?.intOrNull,
                v["anchor"]?.let { LocalDate.parse(it.jsonPrimitive.content) },
            )
            val period = schedule.period(v.date("day"))
            assertEquals("${v.str("frequency")} ${v.str("day1")} el ${v.str("day")}",
                "${v.str("start")}..${v.str("end")}", "${period.start}..${period.end}")
        }
    }

    @Test
    fun reportPeriods() {
        val file = Json.parseToJsonElement(File("../../testdata/vectors/report_periods.json").readText())
        val inicio = file.int("monthStartDay")
        val hoy = file.date("today")
        val movimientos = file["movements"]!!.jsonArray.mapIndexed { i, m ->
            Movement("m$i", "hogar", "cuenta", null, m.str("day"), m.long("minor"), "Gasto")
        }
        for (v in file["vectors"]!!.jsonArray) {
            val preset = ReportPeriod.entries.first { it.name.replaceFirstChar { c -> c.lowercase() } == v.str("preset") }
            val range = preset.range(hoy, inicio)
            assertEquals(preset.name, v.rango("range"), "${range.start}..${range.endInclusive}")
            val report = SpendingReport(movimientos, emptyList(), range, monthStartDay = inicio)
            assertEquals(preset.name, v.long("total"), report.total)
            assertEquals(preset.name, v["months"]!!.jsonArray.map { "${it.str("month")}=${it.long("minor")}" },
                report.byMonth.map { "${it.month}=${it.amount}" })
            val previous = preset.previousRange(hoy, inicio)
            assertEquals(preset.name, v.rango("previousRange"), "${previous.start}..${previous.endInclusive}")
            assertEquals(preset.name, v.long("previousTotal"), SpendingReport(movimientos, emptyList(), previous, monthStartDay = inicio).total)
        }
    }

    @Test
    fun comparison() {
        val categorias = load("comparison.json", "categories").map {
            BudgetCategory(it.str("id"), "hogar", it.str("id"), CategoryKind.entries.single { kind -> kind.name.lowercase() == it.str("kind") })
        }
        fun String.capital() = replaceFirstChar { it.uppercase() }
        for (v in load("comparison.json")) {
            val name = v.str("name")
            val movimientos = v["movements"]!!.jsonArray.mapIndexed { i, m ->
                Movement(
                    "m$i", "hogar", m["account"]?.jsonPrimitive?.content ?: "cuenta", m["category"]?.jsonPrimitive?.content, m.str("day"), m.long("minor"), "Movimiento",
                    excluded = m["excluded"] != null, transferId = m["transfer"]?.jsonPrimitive?.content,
                )
            }
            val c = Comparison(
                movimientos, categorias, v.date("today"), ComparisonSpan.valueOf(v.str("span").capital()), v.int("monthStartDay"), olderData = v["olderData"] != null,
            )
            assertEquals(name, v.rango("range"), "${c.range.start}..${c.range.endInclusive}")
            assertEquals(name, v.rango("previousRange"), "${c.previousRange.start}..${c.previousRange.endInclusive}")
            val grupos = v["groups"]!!.jsonArray
            assertEquals(name, grupos.map { it.rango("range") }, c.groups.map { "${it.start}..${it.end}" })
            for ((clave, lado) in listOf("expense" to c.expense, "income" to c.income)) {
                val donde = "$name, $clave"
                val esperado = v[clave]!!
                assertEquals(donde, grupos.map { it[clave]?.jsonPrimitive?.long }, lado.current)
                assertEquals(donde, grupos.map { it.long("previous${clave.capital()}") }, lado.previous)
                assertEquals(donde, esperado.long("total"), lado.total)
                assertEquals(donde, esperado.long("previousTotal"), lado.previousTotal)
                assertEquals(donde, esperado["percent"]?.jsonPrimitive?.long, lado.percent)
                assertEquals(
                    donde, esperado["changes"]!!.jsonArray.map { "${it["category"]?.jsonPrimitive?.content} ${it.long("minor")} ${it.long("difference")}" },
                    lado.changes.map { "${it.category?.id} ${it.amount} ${it.difference}" },
                )
                assertEquals(
                    donde, esperado["others"]?.let { Comparison.Others(it.int("count"), it.long("minor"), it.long("difference")) }, lado.others,
                )
            }
            assertEquals(name, v["firstDay"]?.jsonPrimitive?.content, c.firstDay?.toString())
            assertEquals(name, v.str("data").capital(), c.data.name)
            assertEquals(name, v.str("balance").capital(), c.balance.name)
            assertEquals(name, v["moreOutGroups"]!!.jsonArray.map { it.jsonPrimitive.int }, c.moreOutGroups)
        }
    }

    /** ORC-80: los traspasos sin categoría no cuentan en el presupuesto ni en los informes. */
    @Test
    fun uncategorizedTransfers() {
        val categorias = listOf(
            BudgetCategory("comida", "hogar", "comida", CategoryKind.Expense, BudgetGroup.Needs),
            BudgetCategory("nomina", "hogar", "nomina", CategoryKind.Income),
            BudgetCategory("traspaso", "hogar", "traspaso", CategoryKind.Transfer),
        )
        val range = LocalDate.parse("2026-11-01")..LocalDate.parse("2026-11-30")
        for (v in load("uncategorized_transfers.json")) {
            val name = v.str("name")
            val movimientos = v["movements"]!!.jsonArray.map { m ->
                Movement(
                    m.str("key"), m["household"]?.jsonPrimitive?.content ?: "hogar", m.str("account"),
                    m["category"]?.jsonPrimitive?.content, m.str("day"), m.long("amount"), m.str("key"),
                    excluded = m["excluded"]?.jsonPrimitive?.boolean ?: false, transferId = m["transfer"]?.jsonPrimitive?.content,
                )
            }
            val found = uncategorizedTransferIds(movimientos.filter { !it.excluded }, categorias.map { it.id }.toSet())
            assertEquals(name, v["transfers"]!!.jsonArray.map { it.jsonPrimitive.content }, movimientos.map { it.id }.filter { it in found })
            val budget = BudgetReport(null, range, categorias, movimientos)
            assertEquals(name, v.long("budgetIncome"), budget.income)
            assertEquals(name, v.long("budgetSpent"), budget.totalSpent)
            assertEquals(name, v.long("reportExpense"), SpendingReport(movimientos, categorias, range, ReportKind.Expense).total)
            assertEquals(name, v.long("reportIncome"), SpendingReport(movimientos, categorias, range, ReportKind.Income).total)
        }
    }

    @Test
    fun householdMonth() = runBlocking {
        val file = Json.parseToJsonElement(File("../../testdata/vectors/household_month.json").readText())
        val hoy = file.date("today")
        val categorias = file["categories"]!!.jsonArray.map { c ->
            BudgetCategory(c.str("id"), "hogar", c.str("name"), CategoryKind.entries.first { it.name.equals(c.str("kind"), ignoreCase = true) })
        }
        val movimientos = file["movements"]!!.jsonArray.map { m ->
            Movement(m.str("id"), "hogar", "cuenta", m.str("category"), m.str("day"), m.long("minor"), m.str("id"))
        }
        // Gasto del mes: lo que pinta el Resumen, a través de FinanceModel con el servicio en memoria.
        for (v in file["spent"]!!.jsonArray) {
            val inicio = v.int("monthStartDay")
            val service = InMemoryFinance()
            val cuenta = service.createAccount(AccountDraft("Corriente", AccountKind.Checking), "hogar")
            val ids = categorias.associate { c -> c.id to service.createCategory(c).id }
            for (m in movimientos) {
                service.addMovement(MovementDraft(cuenta.id, ids[m.categoryId], m.day, m.amountMinor, m.description), "hogar")
            }
            val model = FinanceModel(Household("hogar", "Casa", monthStartDay = inicio), service, { hoy })
            model.load()
            assertEquals("inicio $inicio", v.long("minor"), model.spentThisMonth)
        }
        for (v in file["rise"]!!.jsonArray) {
            val inicio = v.int("monthStartDay")
            val sube = biggestRise(movimientos, categorias, monthContaining(hoy, inicio), inicio)
            assertEquals("inicio $inicio", v["title"]?.jsonPrimitive?.content, sube?.title)
            assertEquals("inicio $inicio", v["percent"]?.jsonPrimitive?.long, sube?.percent)
            assertEquals("inicio $inicio", v["previous"]?.jsonPrimitive?.content, sube?.previous?.let { "%04d-%02d".format(it.year, it.monthValue) })
        }
        for (v in file["filters"]!!.jsonArray) {
            val inicio = v.int("monthStartDay")
            val preset = MovementDateFilter.entries.first { it.name.replaceFirstChar { c -> c.lowercase() } == v.str("dates") }
            val visibles = MovementFilter(dates = preset).apply(movimientos, categorias, hoy, inicio)
            assertEquals("${v.str("dates")} inicio $inicio", v["ids"]!!.jsonArray.map { it.jsonPrimitive.content }, visibles.map { it.id })
        }
    }

    @Test
    fun importFingerprint() {
        for (v in load("import_fingerprint.json")) {
            val table = CsvTable.parse(v.str("csv"))
            val mapping = CsvMapping.detect(table)!!
            val got = CsvImporter.rows(table, mapping, "account").map { it.draft?.importHash }
            assertEquals(v.str("name"), v["rows"]!!.jsonArray.map { it["importHash"]?.jsonPrimitive?.content }, got)
        }
    }

    @Test
    fun tradeTimeline() {
        for (v in load("trade_timeline.json")) {
            val trades = v["trades"]!!.jsonArray.mapIndexed { i, t ->
                val side = if (t.str("side") == "buy") TradeSide.Buy else TradeSide.Sell
                InvestmentTrade("t$i", "home", "h", t.str("day"), side, t.str("quantity").toBigDecimal(), 10.toBigDecimal())
            }
            assertEquals(v.str("name"), v["oversold"]!!.jsonPrimitive.boolean, Position.isOversold("h", trades))
        }
    }

    @Test
    fun sha256() {
        for (v in load("sha256.json")) {
            val input = v.str("text").repeat(v.int("repeat"))
            assertEquals(v.int("utf8Bytes"), input.toByteArray(Charsets.UTF_8).size)
            assertEquals("«${v.str("text")}» × ${v.str("repeat")}", v.str("sha256"), CsvImporter.sha256Hex(input))
        }
    }

    @Test
    fun usernameRules() {
        val issues = mapOf(
            "tooShort" to Username.Issue.TooShort, "tooLong" to Username.Issue.TooLong,
            "invalidCharacters" to Username.Issue.InvalidCharacters, "invalidEdges" to Username.Issue.InvalidEdges,
        )
        for (v in load("username.json")) {
            // "both" aplica a las dos validaciones; "signUp" y "signIn" solo a la suya.
            for (forSignIn in listOf(false, true)) {
                if (v.str("validation") != "both" && v.str("validation") != (if (forSignIn) "signIn" else "signUp")) continue
                val result = Username.parse(v.str("input"), forSignIn)
                val error = v["error"]?.jsonPrimitive?.content
                val caso = "${v.str("validation")} «${v.str("input")}»"
                if (error == null) {
                    assertEquals(caso, v.str("normalized"), result.getOrThrow().value)
                } else {
                    assertEquals(caso, issues[error]!!.message, result.exceptionOrNull()?.message)
                }
            }
        }
    }

    @Test
    fun changePasswordFormRules() {
        for (v in load("change_password_form.json")) {
            val form = ChangePasswordForm(v.str("current"), v.str("new"), v.str("confirmation"))
            val issue = v["issue"]?.jsonPrimitive?.content
            assertEquals("«${v.str("current")}» «${v.str("new")}» «${v.str("confirmation")}»", issue, form.firstIssue)
        }
    }

    @Test
    fun moneyOfSeveralCurrencies() {
        fun JsonElement.amount() = Money.Amount(long("minor"), str("currency"))
        for (v in load("money_currencies.json", "totals")) {
            assertEquals(v.str("name"), v["expected"]?.amount(), Money.total(v["amounts"]!!.jsonArray.map { it.amount() }))
        }
        for (v in load("money_currencies.json", "conversions")) {
            assertEquals("${v.str("minor")} × ${v.str("rate")}", v.long("expected"), Money.convert(v.long("minor"), v.str("rate").toBigDecimal()))
        }
    }

    /** Un pago que se repite cambia de día: cada periodo, un solo pago (ORC-491). */
    @Test
    fun dayChange() {
        val file = Json.parseToJsonElement(File("../../testdata/vectors/day_change.json").readText())
        val today = file.date("today")
        for (v in load("day_change.json")) {
            val name = v.str("name")
            val amount = v["amount"]?.jsonPrimitive?.long ?: 1000
            fun series(s: JsonElement) = RecurringSeries(
                "pago", "home", "pago", RecurringKind.Essential, amount, every = s.int("every"),
                unit = RecurrenceUnit.entries.first { it.name.equals(s.str("unit"), ignoreCase = true) },
                startsOn = s.str("startsOn"), endsOn = v["endsOn"]?.jsonPrimitive?.content,
                archivedAt = v["archivedAt"]?.jsonPrimitive?.content, introMinor = v["introAmount"]?.jsonPrimitive?.long,
                introCharges = v["introCharges"]?.jsonPrimitive?.int, pendingFrom = v.str("pendingFrom"),
                createsPending = v["createsPending"]?.jsonPrimitive?.content != "false",
            )
            val before = series(v["before"]!!)
            val after = series(v["after"]!!)
            val charges = v["charges"]!!.jsonArray.map { c ->
                RecurringCharge(
                    c.str("due"), "home", "pago", c.str("due"), c["amount"]?.jsonPrimitive?.long ?: -amount,
                    ChargeStatus.entries.first { it.name.equals(c.str("status"), ignoreCase = true) },
                )
            }
            val skips = DayChange.skips(before, after, charges, today)
            fun days(key: String) = v[key]!!.jsonArray.map { it.jsonPrimitive.content }
            assertEquals("$name: reopenCharges", days("reopenCharges").sorted(), skips.reopen.sorted())
            assertEquals("$name: openDays", days("openDays"), skips.open.map { it.toString() })
            assertEquals("$name: skipDays", days("skipDays"), skips.days.map { it.toString() })
            assertEquals("$name: skipCharges", days("skipCharges").sorted(), skips.charges.sorted())
            // En el orden en que se guardan: primero lo que queda por pagar, después lo que se salta. Lo que vuelve a estar
            // pendiente lleva su importe; lo nuevo, el precio de su día en el calendario nuevo (un gasto).
            val then = charges.map { if (it.id in skips.reopen) it.copy(status = ChargeStatus.Pending) else it }
                .map { if (it.id in skips.charges) it.copy(status = ChargeStatus.Skipped) else it } +
                skips.open.map { RecurringCharge(it.toString(), "home", "pago", it.toString(), -after.amountOn(it)) } +
                skips.days.map { RecurringCharge(it.toString(), "home", "pago", it.toString(), -after.amountOn(it), ChargeStatus.Skipped) }
            for ((day, expected) in v["amounts"]?.jsonObject ?: emptyMap()) {
                assertEquals("$name: importe del $day", expected.jsonPrimitive.long, then.firstOrNull { it.dueOn == day }?.amountMinor)
            }
            val schedule = PaymentSchedule(listOf(after), then, today)
            for ((month, payments) in v["shows"]!!.jsonObject) {
                val expected = payments.jsonArray.map { p -> p.jsonArray.joinToString(" ") { it.jsonPrimitive.content } }
                assertEquals("$name: $month", expected, schedule.month(YearMonth.parse(month)).all.map { "${it.due} ${it.status.name.lowercase()}" })
            }
            // El próximo es el primero de esos que sigue por pagar: ni uno de un periodo pagado, ni escondido (ORC-513).
            val next = schedule.nextDue(after)
            val open = v["shows"]!!.jsonObject.mapValues { (_, payments) ->
                payments.jsonArray.filter { it.jsonArray[1].jsonPrimitive.content in listOf("due", "scheduled") }.map { LocalDate.parse(it.jsonArray[0].jsonPrimitive.content) }
            }
            open.values.flatten().minOrNull()?.let { first -> assertTrue("$name: el próximo es $next y falta el del $first", next != null && !next.isAfter(first)) }
            open[next?.let { YearMonth.from(it).toString() }]?.let { shown -> assertTrue("$name: el próximo, $next, no está por pagar", next in shown) }
            assertEquals("$name: panel", next?.takeIf { !it.isAfter(today.plusYears(1)) }, schedule.next?.due)
            val list = SubscriptionList(listOf(after.copy(kind = RecurringKind.Subscription)), then, today)
            (list.ranking + list.later).forEach { assertEquals("$name: suscripciones", next, it.next) }
            val reminders = ReminderPlanner.plan(listOf(after.copy(remindDaysBefore = 0)), then, today).map { LocalDate.parse(it.fireOn) }
            assertTrue("$name: avisa antes del próximo, $reminders", reminders.all { next != null && !it.isBefore(next) })
        }
    }
}
