package com.savethemoney.android.data

import com.savethemoney.android.ui.FinanceModel
import com.savethemoney.android.ui.screens.PagoDeTarjeta
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** ORC-499: con el pago apuntado, el cargo de la tarjeta está pagado en todas partes. Los casos sueltos, en `paidCharges`. Datos inventados. */
class CargoPagadoTest {
    private val dias = listOf(1, 5, 10, 15, 20, 28)

    private fun mueve(importe: Long, dia: LocalDate, categoria: String? = null) =
        Movement("$dia/$importe/$categoria", "h", "t", categoria, dia.toString(), importe, "Movimiento de prueba")

    private fun resumen(terms: CreditCardTerms, movimientos: List<Movement>, hoy: LocalDate, plazos: List<CardInstallment> = emptyList(), faltan: Boolean = false) =
        CreditCardCalculator.summary(terms, movimientos.sumOf { it.amountMinor }, movimientos, plazos, setOf("pago"), hoy, truncated = faltan)

    /** Todos los días de cierre y de cobro de [dias], cobrando de 0 a 2 meses después. */
    private fun condiciones(cada: (CreditCardTerms) -> Unit) {
        for (cierre in dias) for (cobro in dias) for (meses in 0..2) {
            cada(CreditCardTerms("t", "h", 300_000, statementDay = cierre, paymentDay = cobro, paymentDelayMonths = meses))
        }
    }

    /**
     * Tres extractos seguidos con importes distintos, iguales o con solo la cuota de un aplazado con interés, cada uno sin pagar, a
     * medias o pagado por adelantado, su día, hasta 5 días tarde (fin de semana y festivos) o apuntado de 6 a 20 días tarde. Nunca
     * sale pagado uno que no lo está. El que se paga pasados los 5 días del cargo anterior siempre sale, salvo que falte el pago de
     * uno anterior o no llegue: entonces, hasta el día 20 el saldo dice que era de ese.
     */
    @Test fun nuncaSalePagadoUnCargoQueNoLoEsta() {
        var pagados = 0
        condiciones { t ->
            val cierres = (0L..2L).map { LocalDate.of(2026, 10, t.statementDay).plusMonths(it) }
            fun dia(cierre: LocalDate, opcion: Int): LocalDate? = when (opcion) {
                0 -> null
                1 -> cierre
                2 -> cierre.plusDays(9)
                3, 6, 9 -> t.paymentDate(cierre)
                4 -> t.paymentDate(cierre).plusDays(2)
                5 -> t.paymentDate(cierre).plusDays(5)
                7 -> t.paymentDate(cierre).plusDays(6)
                8 -> t.paymentDate(cierre).plusDays(20)
                else -> cierre.plusDays(14)
            }?.takeIf { !it.isBefore(cierre) }
            // Cortos: por un céntimo, o solo el 60 %.
            fun pagado(importe: Long, opcion: Int) = when (opcion) {
                6, 11 -> importe - 1
                9, 10 -> importe * 6 / 10
                else -> importe
            }
            val aplazada = mueve(-60_000, cierres[0].minusDays(3))
            val cuota = CardInstallment.payment(60_000, 12, 24.0)
            for (importes in listOf(listOf(9_000L, 5_000L, 2_000L), listOf(2_000L, 5_000L, 9_000L), listOf(5_000L, 5_000L, 5_000L), listOf(cuota, cuota, cuota))) {
                val aPlazos = importes[0] == cuota
                val compras = if (aPlazos) listOf(aplazada) else cierres.zip(importes) { cierre, importe -> mueve(-importe, cierre.minusDays(3)) }
                val plazos = if (aPlazos) listOf(CardInstallment("p", "h", "t", aplazada.id, 12, 24.0)) else emptyList()
                // Calcular las cuotas cuesta más: con el aplazado, solo los días que cambian algo.
                val cuando = if (aPlazos) listOf(0, 3, 5, 7, 8, 9, 10, 11) else (0..11).toList()
                for (a in cuando) for (b in cuando) for (c in cuando) {
                    val opciones = listOf(a, b, c)
                    val pagos = cierres.indices.map { i ->
                        dia(cierres[i], opciones[i])?.let { mueve(pagado(importes[i], opciones[i]), it, "pago") }
                    }
                    // Se paga por orden: lo que se paga antes de acabar con el anterior es del anterior.
                    val enOrden = (1..2).all { i ->
                        val pago = pagos[i]?.day ?: return@all true
                        val previo = pagos[i - 1]
                        val limite = if (previo == null || previo.amountMinor < importes[i - 1]) t.paymentDate(cierres[i - 1]).plusDays(5) else previo.day.minusDays(1)
                        pago.isAfter(limite)
                    }
                    if (!enOrden) continue
                    for (hoy in cierres.flatMap { listOf(it, it.plusDays(10), t.paymentDate(it)) }) {
                        val hechos = pagos.map { p -> p?.takeIf { !it.day.isAfter(hoy) } }
                        for (cargo in resumen(t, compras + hechos.filterNotNull(), hoy, plazos).payments) {
                            val i = cierres.indexOf(cargo.statement)
                            val pago = hechos.getOrNull(i)
                            val entero = pago != null && pago.amountMinor >= importes[i]
                            val bien = if (cargo.isPaid) {
                                pagados++
                                entero && !cargo.statement.isAfter(hoy)
                            } else {
                                val anterior = t.paymentDate(cargo.statement.minusMonths(1))
                                val falta = (0 until i).any { (hechos[it]?.amountMinor ?: 0) < importes[it] }
                                !entero || cargo.isEstimate || !pago!!.day.isAfter(anterior.plusDays(if (falta) 20 else 5))
                            }
                            // El texto solo se escribe si falla: son cientos de miles de casos.
                            if (!bien) fail("$t hoy $hoy pagos $hechos cargo $cargo")
                        }
                    }
                }
            }
        }
        assertTrue(pagados > 0)
    }

    /** Con cuota fija o pago mínimo, el cargo es el de antes de pagarlo: un pago corto no lo baja hasta darlo por pagado. */
    @Test fun pagarNoBajaLaCuota() = condiciones { base ->
        val cierre = LocalDate.of(2026, 11, base.statementDay)
        val cobro = base.paymentDate(cierre)
        if (cobro.isBefore(cierre)) return@condiciones
        val fija = base.copy(paymentMode = CardPaymentMode.Fixed, fixedPayment = 20_000)
        for (t in listOf(fija, base.copy(paymentMode = CardPaymentMode.Minimum))) for (deuda in listOf(1_000L, 15_000L, 30_000L, 100_000L)) {
            val compra = mueve(-deuda, cierre.minusDays(3))
            fun cargo(movimientos: List<Movement>) = resumen(t, movimientos, cobro).payments.first { it.statement == cierre }
            val antes = cargo(listOf(compra))
            for (pago in listOf(antes.amount / 2, antes.amount - 1, antes.amount, antes.amount + 500)) {
                val despues = cargo(listOf(compra, mueve(pago, cobro, "pago")))
                assertEquals("$t deuda $deuda pago $pago", antes.copy(isPaid = pago >= antes.amount), despues)
            }
        }
    }

    /** Si el cargo puede ser mayor de lo que se ve, no se da por pagado. */
    @Test fun sinSaberElCargoExactoSiguePorPagar() {
        val t = CreditCardTerms("t", "h", 300_000, statementDay = 28, paymentDay = 5)
        val hoy = LocalDate.of(2026, 12, 30)
        val movimientos = listOf(mueve(-24_500, LocalDate.of(2026, 12, 10)), mueve(24_500, hoy, "pago"))
        assertTrue(resumen(t, movimientos, hoy).isUpToDate)
        assertFalse(resumen(t, movimientos, hoy, faltan = true).isUpToDate)
        assertFalse(resumen(t, movimientos, hoy, listOf(CardInstallment("p", "h", "t", "no está", 6))).isUpToDate)
    }

    /** El cargo de una tarjeta con aplazados lleva su cuota: con pagar las compras no basta. Pagado, queda una cuota menos. */
    @Test fun laCuotaDeUnAplazadoEntraEnElCargo() {
        val t = CreditCardTerms("t", "h", 300_000, statementDay = 28, paymentDay = 5)
        val hoy = LocalDate.of(2026, 12, 30)
        val aplazada = mueve(-60_000, LocalDate.of(2026, 12, 12))
        val plan = CardInstallment("p", "h", "t", aplazada.id, 6, 14.0)
        fun con(pago: Long) = resumen(t, listOf(mueve(-24_500, LocalDate.of(2026, 12, 10)), aplazada, mueve(pago, hoy, "pago")), hoy, listOf(plan))
        val corto = con(24_500)
        assertEquals(24_500L + 10_412L, corto.next?.amount)
        assertEquals(6, CreditCardCalculator.remainingInstallments(plan, aplazada, corto))
        val justo = con(34_912)
        assertTrue(justo.isUpToDate)
        assertEquals(10_412L, justo.next?.amount)
        assertEquals(5, CreditCardCalculator.remainingInstallments(plan, aplazada, justo))
        assertEquals(justo.pending.sumOf { it.interest }, justo.interestInPayments)
    }

    /** Apuntarlo desde la tarjeta lo quita de los totales, de los avisos y del calendario; deshacerlo o borrarlo lo devuelve. */
    @Test fun apuntarDeshacerYBorrarElPago() = runBlocking {
        val hoy = LocalDate.of(2026, 12, 30)
        val servidor = InMemoryFinance()
        val nomina = servidor.createAccount(AccountDraft("Nómina", openingMinor = 30_000), "h")
        val tarjeta = servidor.createAccount(AccountDraft("Tarjeta", AccountKind.CreditCard), "h")
        servidor.addMovement(MovementDraft(tarjeta.id, null, LocalDate.of(2026, 12, 10), -24_500, "Compra de prueba"), "h")
        servidor.saveCreditCard(CreditCardTerms(tarjeta.id, "h", 300_000, statementDay = 28, paymentDay = 5, payFromAccountId = nomina.id))
        val finance = FinanceModel(Household("h", "Casa"), servidor, { hoy })
        finance.load()

        fun comprueba(pagado: Boolean) {
            val s = finance.cards.summary(tarjeta)!!
            assertEquals(pagado, s.isUpToDate)
            assertEquals(if (pagado) 0L else 24_500L, finance.cards.nextPaymentsTotal)
            assertEquals(if (pagado) 0 else 1, CardAlerts.plan(listOf(CardReminder(s, tarjeta.name, 5_500)), hoy).size)
            val enero = PaymentCalendar(emptyList(), listOf(tarjeta.name to s), emptyList()) { "" }.month(YearMonth.of(2027, 1))
            assertEquals(if (pagado) emptyList() else listOf(-24_500L), enero.map { it.amount })
        }
        comprueba(pagado = false)
        PagoDeTarjeta().apunta(finance, nomina.id, tarjeta, hoy, 24_500)
        comprueba(pagado = true)
        assertTrue(finance.deshacer.deshace())
        comprueba(pagado = false)

        PagoDeTarjeta().apunta(finance, nomina.id, tarjeta, hoy, 24_500)
        comprueba(pagado = true)
        finance.delete(servidor.movements("h", tarjeta.id, 100).first { it.amountMinor > 0 })
        comprueba(pagado = false)
    }
}
