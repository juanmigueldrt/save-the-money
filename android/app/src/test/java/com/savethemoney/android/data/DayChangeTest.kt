package com.savethemoney.android.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Por fuerza bruta (ORC-491): todos los pares de días de dos meses (o de semanas), dos cambios seguidos, sin pagar, pagado y
 * saltado, pidiendo confirmar y sin pedirlo. Después de cada cambio, en cada periodo: lo que tenía algo por pagar lo sigue
 * enseñando (si tiene día nuevo o se queda el viejo), nunca enseña dos, y si ya está pagado no enseña ninguno. Sin pedir
 * confirmar, lo ya pasado sin cargo cuenta como enseñado: sale «Sin confirmar». Los casos uno a uno están en `day_change.json`;
 * la misma prueba, contra la base, en `37_orc497_todos_los_pares.test.sql`.
 */
class DayChangeTest {
    private fun serie(day: LocalDate, unit: RecurrenceUnit, desde: LocalDate, pide: Boolean, every: Int = 1, archivado: Boolean = false) = RecurringSeries(
        "pago", "home", "pago", RecurringKind.Essential, 1000, every = every, unit = unit, startsOn = day.toString(),
        archivedAt = if (archivado) "2026-11-30T10:00:00Z" else null, createsPending = pide, pendingFrom = desde.toString(),
    )

    private fun periodStart(day: LocalDate, unit: RecurrenceUnit) =
        if (unit == RecurrenceUnit.Week) day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) else day.withDayOfMonth(1)

    private fun periodEnd(start: LocalDate, unit: RecurrenceUnit) =
        if (unit == RecurrenceUnit.Week) start.plusDays(6) else start.withDayOfMonth(start.lengthOfMonth())

    /** Lo que crea la app al cargar: los cargos que han llegado y piden confirmarse ([PendingCharges.missing]). */
    private fun sync(s: RecurringSeries, ch: Map<LocalDate, ChargeStatus>, hoy: LocalDate): Map<LocalDate, ChargeStatus> {
        val result = ch.toMutableMap()
        for (c in PendingCharges.missing(listOf(s), cargos(ch), hoy)) result.putIfAbsent(c.due, ChargeStatus.Pending)
        return result
    }

    private fun cargos(ch: Map<LocalDate, ChargeStatus>) = ch.map { (d, e) -> RecurringCharge(d.toString(), "home", "pago", d.toString(), -1000, e) }

    /** Lo que guarda la app tras el cambio, con [DayChange.skips]. */
    private fun cambia(antes: RecurringSeries, despues: RecurringSeries, ch: Map<LocalDate, ChargeStatus>, hoy: LocalDate): Map<LocalDate, ChargeStatus> {
        val skips = DayChange.skips(antes, despues, cargos(ch), hoy)
        val result = ch.toMutableMap()
        for (id in skips.reopen) result[LocalDate.parse(id)] = ChargeStatus.Pending
        for (d in skips.open) result[d] = ChargeStatus.Pending
        for (d in skips.days) result[d] = ChargeStatus.Skipped
        for (id in skips.charges) result[LocalDate.parse(id)] = ChargeStatus.Skipped
        return result
    }

    /**
     * Lo que sale por pagar entre dos días: cargos pendientes y días sin cargo que no han llegado o piden confirmarse. Si la serie
     * no pide confirmar, también los ya pasados de los últimos días que se miran, que salen «Sin confirmar».
     */
    private fun abiertos(s: RecurringSeries, ch: Map<LocalDate, ChargeStatus>, desde: LocalDate, hasta: LocalDate, hoy: LocalDate): List<LocalDate> {
        val cargos = ch.filter { (d, e) -> e == ChargeStatus.Pending && !d.isBefore(desde) && !d.isAfter(hasta) }.keys
        val mirados = maxOf(s.startDay, hoy.minusDays(PendingCharges.LOOKBACK_DAYS))
        val sinCargo = s.occurrences(desde, hasta).filter {
            it !in ch && (!it.isBefore(hoy) || PendingCharges.asks(s, it, hoy) || (!s.createsPending && !it.isBefore(mirados)))
        }
        return (cargos + sinCargo).sorted()
    }

    private fun prueba(unit: RecurrenceUnit, dias: List<LocalDate>, hoyes: List<LocalDate>, desdes: List<LocalDate>): List<String> {
        val malos = mutableListOf<String>()
        for (hoy in hoyes) for (desde in desdes) for (a in dias) for (b in dias) for (c in dias) {
            val cadena = listOf(a, b, c)
            if (a == b || b == c) continue
            for (pide in listOf(true, false)) for (estado in listOf(null, ChargeStatus.Pending, ChargeStatus.Confirmed, ChargeStatus.Skipped)) {
                // Pidiendo confirmar, los cargos los apunta la app al cargar: sin ninguno no hay caso.
                if (pide && estado == null) continue
                var s = serie(a, unit, desde, pide)
                var ch = sync(s, emptyMap(), hoy)
                if (pide && estado != ChargeStatus.Pending) {
                    val ultimo = ch.filterValues { it == ChargeStatus.Pending }.keys.maxOrNull() ?: continue
                    ch = ch + (ultimo to estado!!)
                } else if (!pide && estado != null) {
                    // Sin pedir confirmar, el cargo lo apunta quien lo paga, lo salta o lo pedía antes.
                    val ultimo = s.occurrences(a, hoy).maxOrNull() ?: continue
                    ch = ch + (ultimo to estado)
                }
                for ((i, sig) in cadena.drop(1).withIndex()) {
                    val nueva = serie(sig, unit, desde, pide)
                    val antes = ch
                    val sAntes = s
                    ch = sync(nueva, cambia(s, nueva, ch, hoy), hoy)
                    s = nueva
                    // El próximo, el mismo que sale por pagar (ORC-513).
                    val proximo = PaymentSchedule(listOf(s), cargos(ch), hoy).nextDue(s)
                    val porPagar = abiertos(s, ch, hoy, hoy.plusDays(100), hoy).firstOrNull()
                    if (proximo != porPagar) malos += "próximo: $unit hoy $hoy desde $desde ${cadena.take(i + 2)} pide $pide $estado: $proximo, por pagar $porPagar"
                    var p = periodStart(cadena.min(), unit)
                    while (!p.isAfter(hoy.plusDays(62))) {
                        val q = periodEnd(p, unit)
                        val ab = abiertos(sAntes, antes, p, q, hoy)
                        val de = abiertos(s, ch, p, q, hoy)
                        val pagado = ch.any { (d, e) -> e == ChargeStatus.Confirmed && !d.isBefore(p) && !d.isAfter(q) }
                        val habia = ab.filter { it in antes }.ifEmpty { s.occurrences(p, q) }
                        val pasos = cadena.take(i + 2).joinToString(" -> ")
                        val caso = "$unit hoy $hoy desde $desde $pasos pide $pide $estado periodo $p: antes $ab, después $de"
                        if (ab.isNotEmpty() && habia.isNotEmpty() && de.isEmpty() && !pagado) malos += "escondido: $caso"
                        if (de.size > maxOf(1, ab.size)) malos += "doble: $caso"
                        if (pagado && de.isNotEmpty() && ab.isEmpty()) malos += "pagado y sale: $caso"
                        p = q.plusDays(1)
                    }
                }
            }
        }
        return malos
    }

    /**
     * Un pago archivado solo enseña los cargos que ya tiene y nadie le apunta más ([PendingCharges.missing]). Al cambiarlo de día,
     * los cargos por pagar nunca aumentan, y solo bajan si su periodo ya está pagado.
     */
    private fun archivado(unit: RecurrenceUnit, every: Int, dias: List<LocalDate>): List<String> {
        val malos = mutableListOf<String>()
        val hoyes = listOf(1, 11, 21, 31).map { LocalDate.of(2026, 12, it) }
        for (hoy in hoyes) for (a in dias) for (b in dias) {
            if (a == b) continue
            for (pide in listOf(true, false)) for (estado in listOf(null, ChargeStatus.Pending, ChargeStatus.Confirmed, ChargeStatus.Skipped)) {
                // Lo que llegó en los últimos días, pagado, y el último como diga el caso. Se archivó después.
                val llegados = serie(a, unit, a, pide, every).occurrences(hoy.minusDays(PendingCharges.LOOKBACK_DAYS), hoy)
                if (llegados.isEmpty()) continue
                var ch = llegados.dropLast(1).associateWith { ChargeStatus.Confirmed }
                if (estado != null) ch = ch + (llegados.last() to estado)
                val antes = ch.filterValues { it == ChargeStatus.Pending }.keys
                val despues = cambia(serie(a, unit, a, pide, every, archivado = true), serie(b, unit, a, pide, every, archivado = true), ch, hoy)
                    .filterValues { it == ChargeStatus.Pending }.keys
                val pagados = ch.filterValues { it == ChargeStatus.Confirmed }.keys.map { periodStart(it, unit) }.toSet()
                val debia = antes.filter { periodStart(it, unit) !in pagados }
                val caso = "cada $every $unit hoy $hoy $a -> $b pide $pide $estado: antes $antes, después $despues"
                if (despues.size > antes.size) malos += "aparece: $caso"
                if (despues.size < debia.size) malos += "desaparece: $caso"
            }
        }
        return malos
    }

    @Test
    fun archivadoNoGanaNiPierdePagos() {
        val casos = listOf(
            Triple(RecurrenceUnit.Month, 1, listOf(10, 11).flatMap { m -> (1..30 step 3).map { LocalDate.of(2026, m, it) } }),
            Triple(RecurrenceUnit.Week, 1, (0L..6L).map { LocalDate.of(2026, 11, 2).plusDays(it) }),
            Triple(RecurrenceUnit.Week, 2, (0L..13L).map { LocalDate.of(2026, 11, 2).plusDays(it) }),
            Triple(RecurrenceUnit.Month, 3, listOf(3, 4, 5).flatMap { m -> listOf(1, 8, 15, 22, 28).map { LocalDate.of(2026, m, it) } }),
            Triple(RecurrenceUnit.Year, 1, listOf(1, 6, 11, 12).flatMap { m -> listOf(1, 10, 20, 28).map { LocalDate.of(2025, m, it) } }),
        )
        val malos = casos.flatMap { (unit, every, dias) -> archivado(unit, every, dias) }
        assertEquals(malos.take(3).joinToString("\n"), 0, malos.size)
    }

    @Test
    fun mensualNuncaEscondeNiDuplicaUnPago() {
        val dias = listOf(11, 12).flatMap { m -> listOf(2, 5, 13, 20, 28).map { LocalDate.of(2026, m, it) } }
        val malos = prueba(RecurrenceUnit.Month, dias, listOf(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 21)), listOf(1, 15).map { LocalDate.of(2026, 11, it) } + LocalDate.of(2026, 12, 1))
        assertEquals(malos.take(3).joinToString("\n"), 0, malos.size)
    }

    @Test
    fun semanalNuncaEscondeNiDuplicaUnPago() {
        val dias = listOf(0, 1, 3, 6, 7, 10, 13, 14, 16).map { LocalDate.of(2026, 12, 7).plusDays(it.toLong()) }
        val malos = prueba(RecurrenceUnit.Week, dias, listOf(LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 21)), listOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10)))
        assertEquals(malos.take(3).joinToString("\n"), 0, malos.size)
    }
}
