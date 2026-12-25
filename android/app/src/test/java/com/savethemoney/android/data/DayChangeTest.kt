package com.savethemoney.android.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Por fuerza bruta (ORC-491): todos los pares de días de dos meses (o de semanas), dos cambios seguidos, sin pagar, pagado y
 * saltado. Después de cada cambio, en cada periodo: lo que tenía algo por pagar lo sigue enseñando (si tiene día nuevo o se
 * queda el viejo), nunca enseña dos, y si ya está pagado no enseña ninguno. Los casos uno a uno están en `day_change.json`.
 */
class DayChangeTest {
    private fun serie(day: LocalDate, unit: RecurrenceUnit, desde: LocalDate) =
        RecurringSeries("pago", "home", "pago", RecurringKind.Essential, 1000, unit = unit, startsOn = day.toString(), pendingFrom = desde.toString())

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

    /** Lo que sale por pagar entre dos días: cargos pendientes y días sin cargo que no han llegado o piden confirmarse. */
    private fun abiertos(s: RecurringSeries, ch: Map<LocalDate, ChargeStatus>, desde: LocalDate, hasta: LocalDate, hoy: LocalDate): List<LocalDate> {
        val cargos = ch.filter { (d, e) -> e == ChargeStatus.Pending && !d.isBefore(desde) && !d.isAfter(hasta) }.keys
        val sinCargo = s.occurrences(desde, hasta).filter { it !in ch && (!it.isBefore(hoy) || PendingCharges.asks(s, it, hoy)) }
        return (cargos + sinCargo).sorted()
    }

    private fun prueba(unit: RecurrenceUnit, dias: List<LocalDate>, hoyes: List<LocalDate>, desdes: List<LocalDate>): List<String> {
        val malos = mutableListOf<String>()
        for (hoy in hoyes) for (desde in desdes) for (a in dias) for (b in dias) for (c in dias) {
            val cadena = listOf(a, b, c)
            if (a == b || b == c) continue
            for (estado in listOf(ChargeStatus.Pending, ChargeStatus.Confirmed, ChargeStatus.Skipped)) {
                var s = serie(a, unit, desde)
                var ch = sync(s, emptyMap(), hoy)
                if (estado != ChargeStatus.Pending) {
                    val ultimo = ch.filterValues { it == ChargeStatus.Pending }.keys.maxOrNull() ?: continue
                    ch = ch + (ultimo to estado)
                }
                for ((i, sig) in cadena.drop(1).withIndex()) {
                    val nueva = serie(sig, unit, desde)
                    val antes = ch
                    val sAntes = s
                    ch = sync(nueva, cambia(s, nueva, ch, hoy), hoy)
                    s = nueva
                    var p = periodStart(cadena.min(), unit)
                    while (!p.isAfter(hoy.plusDays(62))) {
                        val q = periodEnd(p, unit)
                        val ab = abiertos(sAntes, antes, p, q, hoy)
                        val de = abiertos(s, ch, p, q, hoy)
                        val pagado = ch.any { (d, e) -> e == ChargeStatus.Confirmed && !d.isBefore(p) && !d.isAfter(q) }
                        val habia = ab.filter { it in antes }.ifEmpty { s.occurrences(p, q) }
                        val caso = "$unit hoy $hoy desde $desde ${cadena.take(i + 2).joinToString(" -> ")} $estado periodo $p: antes $ab, después $de"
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
