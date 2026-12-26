package com.savethemoney.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Vectores de la importación con IA y de las marcas (`testdata/vectors/ai_*.json` e `import_marks.json`), compartidos
 * con iOS (AIImportVectorsTests.swift).
 */
class AiImportVectorsTest {
    private fun file(name: String): JsonObject = Json.parseToJsonElement(File("../../testdata/vectors/$name").readText()).jsonObject
    private operator fun JsonElement.get(key: String): JsonElement? = jsonObject[key]?.takeUnless { it is JsonNull }
    private fun JsonElement.str(key: String): String = this[key]!!.jsonPrimitive.content
    private fun JsonElement.strOrNull(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonElement.arr(key: String): JsonArray = this[key]!!.jsonArray

    private fun rows(list: JsonArray): List<CsvImportRow> = list.map { r ->
        val line = r.jsonObject["line"]!!.jsonPrimitive.int
        if (r["issue"] != null) {
            CsvImportRow(line, issue = "Fecha no reconocida")
        } else {
            CsvImportRow(
                line,
                MovementDraft("banco", r.strOrNull("category") ?: if (r.jsonObject.containsKey("category")) null else "cat",
                    LocalDate.parse(r.str("day")), r["amount"]!!.jsonPrimitive.long, r.str("description")),
            )
        }
    }

    private fun kind(text: String) = when (text) {
        "subscription" -> ImportPaymentKind.Subscription
        "recurring" -> ImportPaymentKind.Recurring
        "tax" -> ImportPaymentKind.Tax
        else -> error(text)
    }

    private fun unit(text: String) = when (text) {
        "week" -> RecurrenceUnit.Week
        "month" -> RecurrenceUnit.Month
        "year" -> RecurrenceUnit.Year
        else -> error(text)
    }

    private fun recurrence(e: JsonElement?): Recurrence? = e?.takeUnless { it is JsonNull }?.let { Recurrence(it["every"]!!.jsonPrimitive.int, unit(it.str("unit"))) }

    @Test
    fun masking() {
        for (v in file("ai_mask.json").arr("vectors")) {
            assertEquals(v.str("name"), v.str("output"), ConceptMask.mask(v.str("input")))
        }
    }

    @Test
    fun maskingNeverLeavesDigitsOfAnAccountOrCard() {
        for (v in file("ai_mask.json").arr("vectors")) {
            val out = ConceptMask.mask(v.str("input"))
            // 13 cifras unidas por separadores: más que una fecha y un importe juntos.
            assertFalse(v.str("name"), Regex("[0-9](?:$SEPARATORS{0,3}[0-9]){12}").containsMatchIn(out))
        }
    }

    /** El texto sin ninguno de los separadores que admite [ConceptMask]: lo que quede pegado son cifras seguidas. */
    private fun withoutSeparators(text: String) = text.replace(Regex(SEPARATORS), "")

    @Test
    fun maskingCoversEverySeparator() {
        val sweep = file("ai_mask.json")["separators"]!!
        for (sep in sweep.arr("separators").map { it.jsonPrimitive.content }) {
            for (n in sweep.arr("numbers")) {
                val input = "PAGO " + n.arr("groups").joinToString(sep) { it.jsonPrimitive.content } + " FIN"
                val out = ConceptMask.mask(input)
                assertEquals(input, "PAGO " + n.str("output") + " FIN", out)
                assertFalse(input, Regex("[0-9]{10,}").containsMatchIn(withoutSeparators(out)))
            }
        }
    }

    @Test
    fun importMarks() {
        for (v in file("import_marks.json").arr("vectors")) {
            val name = v.str("name")
            val rows = rows(v.arr("rows"))
            val marks = v["marks"]!!.jsonObject.mapKeys { it.key.toInt() }.mapValues { (_, m) ->
                when (m.jsonPrimitive.content) {
                    "subscription" -> ImportMark.Subscription
                    "recurring" -> ImportMark.Recurring
                    "card" -> ImportMark.Card
                    else -> error(m.toString())
                }
            }
            val payments = v["payments"]!!.jsonObject.mapKeys { it.key.toInt() }.mapValues { (_, p) ->
                ImportPayment(kind(p.str("kind")), if (p["every"] == null) null else Recurrence(p["every"]!!.jsonPrimitive.int, unit(p.str("unit"))))
            }
            val existing = v.arr("existing").map {
                RecurringSeries("x", "h", it.str("name"), RecurringKind.Essential, 100, startsOn = "2026-01-01",
                    archivedAt = if (it["archived"]!!.jsonPrimitive.boolean) "2026-02-01T00:00:00Z" else null)
            }
            val tax = v.strOrNull("taxCategory")
            val plan = ImportMarks.plan(rows, marks, existing, "h", payments, tax)
            val expected = v["expected"]!!
            assertEquals(
                name,
                expected.arr("series").map {
                    listOf(it.str("name"), it.str("kind"), it.str("amount"), it.str("startsOn"), it.str("every"), it.str("unit"), it.strOrNull("category"))
                },
                plan.created.map {
                    listOf(it.name, if (it.kind == RecurringKind.Subscription) "subscription" else "essential", "${it.amountMinor}", it.startsOn,
                        "${it.every}", it.unit.name.lowercase(), it.categoryId)
                },
            )
            assertTrue(name, plan.created.all { it.accountId == "banco" && it.remindDaysBefore == 1 && it.householdId == "h" })
            assertEquals(
                name,
                expected.arr("skipped").map { listOf(it.str("line"), it.str("name"), it.str("reason"), it.str("takenBy")) },
                plan.skipped.map { listOf("${it.line}", it.name, it.reason.name.replaceFirstChar { c -> c.lowercase() }, it.takenBy) },
            )
            val drafts = ImportMarks.drafts(rows, marks, v.strOrNull("card"), payments, tax)
            assertEquals(
                name,
                expected.arr("drafts").map { listOf(it.str("account"), it.strOrNull("category")) },
                drafts.map { listOf(it.accountId, it.categoryId) },
            )
            // Sin pagos de la IA, `series` es lo de siempre.
            if (payments.isEmpty()) assertEquals(name, plan.created, ImportMarks.series(rows, marks, existing, "h"))
        }
    }

    @Test
    fun requestConstantsMatchTheVector() {
        val f = file("ai_request.json")
        assertEquals(f.str("model"), AiRequest.MODEL)
        assertEquals(f["maxTokens"]!!.jsonPrimitive.int, AiRequest.MAX_TOKENS)
        assertEquals(f.str("effort"), AiRequest.EFFORT)
        assertEquals(f["maxRows"]!!.jsonPrimitive.int, AiRequest.MAX_ROWS)
        assertEquals(f["maxRequest"]!!.jsonPrimitive.int, AiRequest.MAX_REQUEST)
        assertEquals(f.str("url"), AiRequest.URL)
        assertEquals(f.str("version"), AiRequest.VERSION)
        assertEquals(f.str("system"), AiRequest.SYSTEM)
        assertEquals(f["schema"], AiRequest.SCHEMA)
    }

    @Test
    fun requestTextAndChunks() {
        for (v in file("ai_request.json").arr("vectors")) {
            val name = v.str("name")
            val rows = rows(v.arr("rows"))
            assertEquals(name, v.str("userText"), AiRequest.userText(v.str("request"), rows, v.str("currency")))
            for (c in v.arr("chunks")) {
                val chunks = AiRequest.chunks(rows, c["maxRows"]!!.jsonPrimitive.int)
                assertEquals(name, c.arr("lines").map { l -> l.jsonArray.map { it.jsonPrimitive.int } }, chunks.map { ch -> ch.map { it.line } })
            }
            val body = AiRequest.body(v.str("request"), rows, v.str("currency"))
            assertEquals(AiRequest.MODEL, body["model"]!!.jsonPrimitive.content)
            assertEquals(v.str("userText"), body["messages"]!!.jsonArray.single()["content"]!!.jsonPrimitive.content)
            assertEquals(AiRequest.SCHEMA, body["output_config"]!!["format"]!!["schema"])
        }
    }

    @Test
    fun longFilesAreSplitWithoutLosingOrRepeatingRows() {
        val rows = (1..1000).map { i ->
            CsvImportRow(i, MovementDraft("banco", null, LocalDate.of(2026, 1, 1).plusDays((i % 300).toLong()), -100L - i, "Concepto ${i % 37} tienda ${i % 11}"))
        } + CsvImportRow(1001, issue = "x")
        for (max in listOf(1, 7, 150, 2000)) {
            val chunks = AiRequest.chunks(rows, max)
            val lines = chunks.flatten().map { it.line }
            assertEquals((1..1000).toList(), lines.sorted())
            assertTrue(chunks.all { it.size in 1..max })
        }
    }

    private fun failureName(f: AiFailure): Pair<String, Int?> = when (f) {
        AiFailure.InvalidKey -> "invalidKey" to null
        AiFailure.NoCredit -> "noCredit" to null
        AiFailure.SpendCap -> "spendCap" to null
        is AiFailure.Busy -> "busy" to f.retryAfter
        AiFailure.Rejected -> "rejected" to null
        AiFailure.Refused -> "refused" to null
        AiFailure.BadAnswer -> "badAnswer" to null
    }

    private fun <T> Result<T>.failureName(): String = failureName((exceptionOrNull() as AiFailureException).failure).first

    @Test
    fun responses() {
        val f = file("ai_response.json")
        for (v in f.arr("failures")) {
            val e = v["expected"]!!
            val got = failureName(AiResponse.failure(v["status"]!!.jsonPrimitive.int, v.strOrNull("body"), v.strOrNull("retryAfter")))
            assertEquals(v.str("name"), e.str("kind") to e["retryAfter"]?.jsonPrimitive?.int, got)
        }
        for (v in f.arr("messages")) {
            val e = v["expected"]!!
            val got = AiResponse.text(v.str("body"))
            if (e["text"] != null) assertEquals(v.str("name"), e.str("text"), got.getOrThrow()) else assertEquals(v.str("name"), e.str("failure"), got.failureName())
        }
        val sent = f["sent"]!!.jsonObject.mapKeys { it.key.toInt() }.mapValues { it.value.jsonPrimitive.long }
        for (v in f.arr("answers")) {
            val e = v["expected"]!!
            val got = AiResponse.answer(v.str("text"), sent)
            if (e["failure"] != null) {
                assertEquals(v.str("name"), e.str("failure"), got.failureName())
            } else {
                val a = got.getOrThrow()
                assertEquals(v.str("name"), e["understood"]!!.jsonPrimitive.boolean, a.understood)
                assertEquals(v.str("name"), e.arr("picks").map { AiPick(it["line"]!!.jsonPrimitive.int, kind(it.str("kind")), it["sure"]!!.jsonPrimitive.boolean) }, a.picks)
                assertEquals(v.str("name"), e["discarded"]!!.jsonPrimitive.int, a.discarded)
            }
        }
    }

    @Test
    fun proposal() {
        val f = file("ai_proposal.json")
        val rows = rows(f.arr("rows"))
        val picks = f.arr("picks").map { AiPick(it["line"]!!.jsonPrimitive.int, kind(it.str("kind")), it["sure"]!!.jsonPrimitive.boolean) }
        val existing = f.arr("existing").map {
            RecurringSeries("x", "h", it.str("name"), RecurringKind.Essential, 100, startsOn = "2026-01-01",
                archivedAt = if (it["archived"]!!.jsonPrimitive.boolean) "2026-02-01T00:00:00Z" else null)
        }
        val groups = AiProposal.build(rows, picks, existing, f.arr("skipLines").map { it.jsonPrimitive.int }.toSet())
        val expected = f.arr("groups")
        assertEquals(expected.map { it.str("id") }, groups.map { it.id })
        for ((e, g) in expected.zip(groups)) {
            val n = e.str("id")
            assertEquals(n, kind(e.str("kind")), g.kind)
            assertEquals(n, e.arr("lines").map { it.jsonPrimitive.int }, g.lines)
            assertEquals(n, e.str("name"), g.name)
            assertEquals(n, e["amount"]!!.jsonPrimitive.long, g.amountMinor)
            assertEquals(n, recurrence(e["recurrence"]), g.recurrence)
            assertEquals(n, e["guessed"]!!.jsonPrimitive.boolean, g.recurrenceGuessed)
            assertEquals(n, e["existing"]!!.jsonPrimitive.boolean, g.existing)
            assertEquals(n, e.strOrNull("doubt"), g.doubt?.name?.replaceFirstChar { it.lowercase() })
            assertEquals(n, e.strOrNull("existingName"), g.existingName)
            assertEquals(n, ProposalReason(e["sameConcept"]!!.jsonPrimitive.boolean, e["sameAmount"]!!.jsonPrimitive.boolean, e["day"]?.jsonPrimitive?.int), g.reason)
        }
        val payments = f["payments"]!!.jsonObject.mapKeys { it.key.toInt() }.mapValues { (_, p) -> ImportPayment(kind(p.str("kind")), recurrence(p["recurrence"])) }
        assertEquals(payments, AiProposal.payments(groups))
        for (r in f.arr("recurrences")) {
            assertEquals(r.toString(), recurrence(r["expected"]), AiProposal.recurrence(r.arr("days").map { LocalDate.parse(it.jsonPrimitive.content) }))
        }
    }

    /**
     * Propiedad de [AiProposal.build] con recibos, números y fechas al azar (semilla fija): ninguna fila se pierde ni se
     * repite, y dos filas con números distintos solo acaban en el mismo pago sin duda por la regla de la referencia que
     * cambia: tres filas o más, en fechas distintas, cada mes o menos a menudo, y sin ningún número (de los que no llevan
     * todas) que se repita en dos fechas.
     */
    @Test
    fun recibosConNumerosDistintosNuncaSeJuntanEnSilencio() {
        val random = java.util.Random(518)
        val receipts = listOf("SEGURO POLIZA", "LUZ FRA", "CUOTA")
        val pool = listOf("123", "456", "2026", "99", "7001", "45/67")
        val days = listOf("2026-09-01", "2026-10-01", "2026-10-15", "2026-11-01", "2026-12-01", "2027-01-01").map(LocalDate::parse)
        repeat(3_000) { round ->
            val rows = (1..2 + random.nextInt(7)).map { line ->
                val numbers = pool.shuffled(random).take(random.nextInt(3))
                val text = (listOf(receipts[random.nextInt(receipts.size)]) + numbers).joinToString(" ")
                CsvImportRow(line, MovementDraft("c", null, days[random.nextInt(days.size)], -1_000L * (1 + random.nextInt(2)), text))
            }
            val picks = rows.map { AiPick(it.line, ImportPaymentKind.Recurring, true) }
            val groups = AiProposal.build(rows, picks, emptyList())
            assertEquals("ronda $round", rows.map { it.line }, groups.flatMap { it.lines }.sorted())
            for (g in groups.filter { it.doubt == null }) {
                val drafts = g.lines.map { l -> rows.first { it.line == l }.draft!! }
                val sets = drafts.map { AiProposal.numbers(it.description) }
                if (sets.distinct().size <= 1) continue
                val common = sets.reduce { a, b -> a intersect b }
                val dates = drafts.map { it.bookedOn }
                val fixed = (sets.flatten().toSet() - common).filter { n -> drafts.filterIndexed { i, _ -> n in sets[i] }.map { it.bookedOn }.toSet().size >= 2 }
                val rhythm = AiProposal.recurrence(dates)
                val ruleTwo = g.lines.size >= 3 && dates.toSet().size == dates.size && rhythm != null && rhythm.unit != RecurrenceUnit.Week && fixed.isEmpty()
                assertTrue("ronda $round: ${drafts.map { it.bookedOn to it.description }}", ruleTwo)
            }
        }
    }

    private companion object {
        const val SEPARATORS = "[ \\u00A0\\u2007\\u2009\\u202F./_\\-\\u2010-\\u2015\\u2212]"
    }
}
