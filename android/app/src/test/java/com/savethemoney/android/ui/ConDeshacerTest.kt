package com.savethemoney.android.ui

import com.savethemoney.android.R
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CardInstallment
import com.savethemoney.android.data.CardPurchase
import com.savethemoney.android.data.ChargeStatus
import com.savethemoney.android.data.CircleKind
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Goal
import com.savethemoney.android.data.Holding
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.InvestmentPlan
import com.savethemoney.android.data.InvestmentTrade
import com.savethemoney.android.data.Loan
import com.savethemoney.android.data.LoanDirection
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurringCharge
import com.savethemoney.android.data.RecurringKind
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.SavingsCircle
import com.savethemoney.android.data.TradeCash
import com.savethemoney.android.data.TradeSide
import com.savethemoney.android.data.TransferDraft
import com.savethemoney.android.data.UndoTable
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

/** Cada caso de docs/decisiones/deshacer.md, con el servidor en memoria. Datos inventados. */
class ConDeshacerTest {
    /**
     * [corta]: esa escritura no llega. [pierde]: llega, pero se pierde la respuesta. [aMitad]: justo antes de esa escritura, otro
     * dispositivo cambia algo en el servidor. Una vez cada una.
     */
    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var corta: String? = null
        var pierde: String? = null
        var aMitad: Pair<String, suspend () -> Unit>? = null

        /** Otro dispositivo cambia esa fila justo antes de borrarla. */
        var rechaza: UndoTable? = null

        private suspend fun <T> pasa(que: String, hace: suspend () -> T): T {
            aMitad?.takeIf { it.first == que }?.let {
                aMitad = null
                it.second()
            }
            if (corta == que) {
                corta = null
                throw AppError.Network
            }
            val dado = hace()
            if (pierde == que) {
                pierde = null
                throw AppError.Network
            }
            return dado
        }

        override suspend fun deleteUnchanged(table: UndoTable, id: String, seen: String) =
            if (table == rechaza) throw AppError.MovementChanged else pasa(table.name) { real.deleteUnchanged(table, id, seen) }

        override suspend fun deleteTransfer(transferId: String) = pasa("transferencia") { real.deleteTransfer(transferId) }
        override suspend fun updateCharge(charge: RecurringCharge, status: ChargeStatus, transactionId: String?) = pasa("cargo") { real.updateCharge(charge, status, transactionId) }
        override suspend fun deleteContribution(contributionId: String) = pasa("aportacion") { real.deleteContribution(contributionId) }
        override suspend fun updateGoal(goal: Goal) = pasa("meta") { real.updateGoal(goal) }
        override suspend fun createPlan(plan: InvestmentPlan) = pasa("plan") { real.createPlan(plan) }
        override suspend fun saveInstallment(installment: CardInstallment) = pasa("aplazado") { real.saveInstallment(installment) }
        override suspend fun createRecurring(series: RecurringSeries) = pasa("fijo") { real.createRecurring(series) }
    }

    private val hoy = LocalDate.of(2026, 12, 21)
    private val servidor = Servidor()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { hoy })
    private val deshacer get() = finance.deshacer

    private suspend fun cuenta(nombre: String = "Corriente", tipo: AccountKind = AccountKind.Checking): Account {
        finance.load()
        return finance.createAccount(AccountDraft(nombre, tipo, openingMinor = 100_000))
    }

    private suspend fun movimientos(): List<Movement> = servidor.real.movements("h", null, 100)

    private suspend fun cargos(): List<RecurringCharge> = servidor.real.recurringCharges("h")

    private fun gasto(cuenta: Account, importe: Long = -3_240, texto: String = "Cena", id: String = "m1") = MovementDraft(cuenta.id, null, hoy, importe, texto, id = id)

    private suspend fun pagoFijo(cuenta: Account) =
        finance.planning.save(RecurringSeries("s1", "h", "Luz", RecurringKind.Essential, 6_420, cuenta.id, startsOn = "2026-12-20", pendingFrom = "2026-12-01"))

    @Test
    fun unGastoYUnIngreso() = runBlocking {
        val cuenta = cuenta()
        finance.add(gasto(cuenta))
        assertEquals(R.string.deshacer_gasto_apuntado, deshacer.texto)
        assertTrue(deshacer.deshace())
        assertTrue(movimientos().isEmpty())
        assertTrue(finance.recent.isEmpty())
        assertEquals(100_000L, finance.balance(cuenta))

        finance.add(gasto(cuenta, 12_000, "Venta de la bici", "m2"))
        assertEquals(R.string.deshacer_ingreso_apuntado, deshacer.texto)
    }

    @Test
    fun actualizarElSaldo() = runBlocking {
        val cuenta = cuenta()
        finance.adjustBalance(cuenta, 90_000, "a1")
        assertEquals(R.string.deshacer_saldo_actualizado, deshacer.texto)
        assertTrue(deshacer.deshace())
        assertEquals(100_000L, finance.balance(cuenta))
    }

    @Test
    fun loQueCambioOtroDispositivoNoSeBorra() = runBlocking {
        val cuenta = cuenta()
        finance.add(gasto(cuenta))
        servidor.real.updateMovement(movimientos().single().copy(description = "Cena de equipo"))

        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
        assertEquals("Cena de equipo", finance.recent.single().description)
    }

    @Test
    fun siSePierdeLaRespuestaReintentarNoBorraNadaMas() = runBlocking {
        val cuenta = cuenta()
        finance.add(gasto(cuenta))
        servidor.pierde = UndoTable.Movements.name
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.SinConexion, deshacer.fallo)
        assertTrue(deshacer.deshace())
        assertTrue(movimientos().isEmpty())
        assertFalse(deshacer.hayAviso)
    }

    /** Al borrar un movimiento, el servidor deja su cargo confirmado y sin él: parecería pagado. */
    @Test
    fun elPagoFijoEmparejadoVuelveAEstarPorPagar() = runBlocking {
        val cuenta = cuenta()
        pagoFijo(cuenta)
        finance.add(gasto(cuenta, -6_420, "Luz"))
        assertEquals("m1", cargos().single { it.dueOn == "2026-12-20" }.transactionId)

        assertTrue(deshacer.deshace())
        val cargo = cargos().single { it.dueOn == "2026-12-20" }
        assertTrue(cargo.isPending)
        assertNull(cargo.transactionId)
        assertTrue(movimientos().isEmpty())
    }

    @Test
    fun siNoSePuedeBorrarElPagoFijoSeVuelveAEmparejar() = runBlocking {
        val cuenta = cuenta()
        pagoFijo(cuenta)
        finance.add(gasto(cuenta, -6_420, "Luz"))
        servidor.corta = UndoTable.Movements.name

        assertFalse(deshacer.deshace())
        assertEquals("m1", cargos().single { it.dueOn == "2026-12-20" }.transactionId)
        assertTrue(deshacer.deshace())
        assertTrue(cargos().single { it.dueOn == "2026-12-20" }.isPending)
        assertTrue(movimientos().isEmpty())
    }

    private suspend fun transferencia(): Pair<Account, Account> {
        val de = cuenta()
        val a = finance.createAccount(AccountDraft("Ahorro", openingMinor = 0))
        finance.transfer(TransferDraft("t1", de.id, a.id, null, hoy, 10_000, "Transferencia", "Transferencia"))
        return de to a
    }

    @Test
    fun unaTransferenciaSeVaEntera() = runBlocking {
        val (de, a) = transferencia()
        assertEquals(R.string.deshacer_transferencia_apuntada, deshacer.texto)
        assertEquals(90_000L, finance.balance(de))
        servidor.pierde = "transferencia"
        assertFalse(deshacer.deshace())
        assertTrue(deshacer.deshace())
        assertTrue(movimientos().isEmpty())
        assertEquals(100_000L to 0L, finance.balance(de) to finance.balance(a))
    }

    @Test
    fun siCambiaUnaPataNoSeTocaNinguna() = runBlocking {
        transferencia()
        servidor.real.updateMovement(movimientos().first { !it.isExpense }.copy(description = "Para el viaje"))
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
        assertEquals(2, movimientos().size)
    }

    @Test
    fun elPagoDeUnaTarjetaDiceQueEsUnPago() = runBlocking {
        val de = cuenta()
        val tarjeta = finance.createAccount(AccountDraft("Tarjeta", AccountKind.CreditCard))
        finance.transfer(TransferDraft("t1", de.id, tarjeta.id, null, hoy, 10_000, "Pago", "Pago"))
        assertEquals(R.string.deshacer_pago_apuntado, deshacer.texto)
    }

    @Test
    fun unaCompraAPlazosSeVaConSusPlazos() = runBlocking {
        val tarjeta = cuenta("Tarjeta", AccountKind.CreditCard)
        finance.addCardPurchase(gasto(tarjeta, -60_000, "Lavadora"), CardPurchase.Installments(6))
        assertEquals(1, servidor.real.cardInstallments("h").size)
        assertTrue(deshacer.deshace())
        assertTrue(movimientos().isEmpty())
        assertTrue(servidor.real.cardInstallments("h").isEmpty())
    }

    @Test
    fun siCambianLosPlazosNoSeDeshace() = runBlocking {
        val tarjeta = cuenta("Tarjeta", AccountKind.CreditCard)
        finance.addCardPurchase(gasto(tarjeta, -60_000, "Lavadora"), CardPurchase.Installments(6))
        servidor.real.saveInstallment(servidor.real.cardInstallments("h").single().copy(months = 12))
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
        assertEquals(1, movimientos().size)
    }

    @Test
    fun unaCompraQueSeRepiteSeVaConSuPagoFijo() = runBlocking {
        val tarjeta = cuenta("Tarjeta", AccountKind.CreditCard)
        finance.addCardPurchase(gasto(tarjeta, -999, "Música"), CardPurchase.Recurring(Recurrence.Monthly))
        assertEquals(1, finance.planning.series.size)
        // Se corta entre un borrado y otro: sobra el gasto, a la vista, y al reintentar se va.
        servidor.corta = UndoTable.Movements.name
        assertFalse(deshacer.deshace())
        assertTrue(servidor.real.recurringSeries("h").isEmpty())
        assertEquals(1, movimientos().size)
        assertTrue(deshacer.deshace())
        assertTrue(movimientos().isEmpty())
        assertTrue(finance.planning.series.isEmpty())
    }

    @Test
    fun siCambiaElPagoFijoDeLaCompraNoSeTocaNada() = runBlocking {
        val tarjeta = cuenta("Tarjeta", AccountKind.CreditCard)
        finance.addCardPurchase(gasto(tarjeta, -999, "Música"), CardPurchase.Recurring(Recurrence.Monthly))
        servidor.real.updateRecurring(servidor.real.recurringSeries("h").single().copy(name = "Música en casa"))
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
        assertEquals(1, movimientos().size)
        assertEquals(1, servidor.real.recurringSeries("h").size)
    }

    /** Un cargo que se paga después de guardar es un cambio: no se deshace nada. */
    @Test
    fun siDespuesSePagaUnCargoDeLaCompraNoSeDeshace() = runBlocking {
        val tarjeta = cuenta("Tarjeta", AccountKind.CreditCard)
        finance.addCardPurchase(gasto(tarjeta, -999, "Música"), CardPurchase.Recurring(Recurrence.Monthly))
        val serie = finance.planning.series.single()
        val cargo = servidor.real.createCharges(listOf(RecurringCharge(householdId = "h", seriesId = serie.id, dueOn = "2027-01-21", amountMinor = -999))).single()
        servidor.real.updateCharge(cargo, ChargeStatus.Skipped, null)
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
        assertEquals(1, movimientos().size)
    }

    private suspend fun meta(): Goal {
        finance.load()
        finance.planning.save(Goal("g1", "h", "Viaje", targetMinor = 10_000))
        return finance.planning.goals.single()
    }

    @Test
    fun aportarAUnaMetaQuitaTambienLaMarcaQuePuso() = runBlocking {
        finance.aporta(10_000, meta(), hoy, null, "c1")
        assertNotNull(finance.planning.goals.single().completedAt)
        // Se corta después de quitar la aportación: al reintentar, se quita la marca.
        servidor.corta = "meta"
        assertFalse(deshacer.deshace())
        assertTrue(deshacer.deshace())
        assertNull(servidor.real.goals("h").single().completedAt)
        assertTrue(servidor.real.contributions("h").isEmpty())
        assertTrue(finance.planning.contributions.isEmpty())
    }

    @Test
    fun laMetaSigueConseguidaSiOtraAportacionLaMantiene() = runBlocking {
        val meta = meta()
        finance.aporta(10_000, meta, hoy, null, "c1")
        servidor.real.addContribution(finance.planning.contributions.single().copy(id = "c2"))
        assertTrue(deshacer.deshace())
        assertNotNull(servidor.real.goals("h").single().completedAt)
    }

    @Test
    fun laMarcaQueYaEstabaNoSeQuita() = runBlocking {
        finance.aporta(10_000, meta(), hoy, null, "c1")
        finance.aporta(500, finance.planning.goals.single(), hoy, null, "c2")
        assertTrue(deshacer.deshace())
        assertEquals(listOf("c1"), servidor.real.contributions("h").map { it.id })
        assertNotNull(servidor.real.goals("h").single().completedAt)
    }

    private val turnos = SavingsCircle("j1", "h", "Oficina", CircleKind.Rotating, startsOn = "2026-12-05", contributionMinor = 5_000, turns = listOf("Tú", "Nora"), myTurn = 1)

    @Test
    fun aportarAUnaJuntaYCobrarElTurno() = runBlocking {
        finance.load()
        val junta = finance.circles.save(turnos)
        finance.aporta("a1", junta, 5_000, hoy)
        assertEquals(R.string.deshacer_aporte_apuntado, deshacer.texto)
        assertTrue(deshacer.deshace())
        assertTrue(servidor.real.circleContributions("h").isEmpty())

        finance.cobraTurno(finance.circles.circle("j1")!!)
        assertEquals("2026-12-21", servidor.real.savingsCircles("h").single().payoutReceivedOn)
        assertTrue(deshacer.deshace())
        assertNull(servidor.real.savingsCircles("h").single().payoutReceivedOn)
    }

    @Test
    fun siCambiaLaJuntaElCobroSeQueda() = runBlocking {
        finance.load()
        finance.cobraTurno(finance.circles.save(turnos))
        servidor.real.updateSavingsCircle(servidor.real.savingsCircles("h").single().copy(name = "Oficina nueva"))
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
        assertEquals("2026-12-21", servidor.real.savingsCircles("h").single().payoutReceivedOn)
    }

    private val prestamo = Loan("p1", "h", LoanDirection.OwedToMe, "Nora", 6_000, "2026-12-21")

    @Test
    fun prestarYQueLoDevuelvan() = runBlocking {
        finance.load()
        finance.guarda(prestamo)
        assertEquals(R.string.deshacer_prestamo_apuntado, deshacer.texto)
        assertTrue(deshacer.deshace())
        assertTrue(servidor.real.loans("h").isEmpty())

        finance.guarda(prestamo.copy(id = "p2"))
        finance.devuelve(finance.loans.loans.single())
        assertEquals(R.string.prestado_marcado to "Nora", deshacer.texto to deshacer.dato)
        assertTrue(deshacer.deshace())
        assertNull(servidor.real.loans("h").single().settledOn)
    }

    @Test
    fun unPrestamoYaDevueltoNoSeBorra() = runBlocking {
        finance.load()
        finance.guarda(prestamo)
        servidor.real.updateLoan(servidor.real.loans("h").single().copy(settledOn = "2026-12-21"))
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
        assertNotNull(finance.loans.loans.single().settledOn)
    }

    @Test
    fun editarUnPrestamoNoTieneDeshacer() = runBlocking {
        finance.load()
        finance.guarda(prestamo)
        finance.guarda(finance.loans.loans.single().copy(note = "Cine"))
        assertFalse(deshacer.hayAviso)
    }

    @Test
    fun confirmarUnCargoLoDejaPorPagarAlDeshacer() = runBlocking {
        val cuenta = cuenta()
        pagoFijo(cuenta)
        finance.reloadAll()
        val pendiente = finance.planning.pending.single()
        finance.confirm(pendiente, gasto(cuenta, -6_420, "Luz"))
        assertEquals(R.string.pagos_marcado_como_pagado to "Luz", deshacer.texto to deshacer.dato)
        assertTrue(deshacer.deshace())
        assertTrue(cargos().single { it.id == pendiente.id }.isPending)
        assertTrue(movimientos().isEmpty())
    }

    private suspend fun fondo(): Holding {
        finance.load()
        return finance.investments.save(Holding("f1", "h", "Fondo", price = BigDecimal("10")))
    }

    private fun operacion(id: String, lado: TradeSide = TradeSide.Buy) =
        InvestmentTrade(id, "h", "f1", hoy.toString(), lado, BigDecimal("2"), BigDecimal("10"))

    @Test
    fun unaCompraSeVaConSuPlanYSuMovimiento() = runBlocking {
        val cuenta = cuenta()
        fondo()
        val plan = InvestmentPlan("o1", "h", "f1", cuenta.id, 2_000, startsOn = "2027-01-21")
        assertTrue(finance.addTrade(operacion("o1"), TradeCash(cuenta.id, null, -2_000, "Compra de Fondo"), plan))
        assertEquals(1, movimientos().size)

        // Cortado en cada paso, sigue por donde se quedó.
        for (paso in listOf(UndoTable.Trades, UndoTable.Plans, UndoTable.Movements)) {
            servidor.corta = paso.name
            assertFalse(deshacer.deshace())
            assertEquals(Deshacer.Fallo.SinConexion, deshacer.fallo)
        }
        assertTrue(deshacer.deshace())
        assertTrue(servidor.real.investmentPlans("h").isEmpty())
        assertTrue(servidor.real.trades("h").isEmpty())
        assertTrue(movimientos().isEmpty())
        assertTrue(finance.investments.trades.isEmpty())
        assertEquals(100_000L, finance.balance(cuenta))
    }

    /** La pantalla se rehace antes de cerrarse y se vuelve a tocar «Comprar»: con el mismo id no se apunta nada más. */
    @Test
    fun repetirUnaCompraConSuCargoYSuPlanNoApuntaNadaMas() = runBlocking {
        val cuenta = cuenta()
        fondo()
        val plan = InvestmentPlan("o1", "h", "f1", cuenta.id, 2_000, startsOn = "2027-01-21")
        repeat(2) { assertTrue(finance.addTrade(operacion("o1"), TradeCash(cuenta.id, null, -2_000, "Compra de Fondo"), plan)) }
        assertEquals(1, servidor.real.trades("h").size)
        assertEquals(1, servidor.real.investmentPlans("h").size)
        assertEquals(1, movimientos().size)
        assertEquals(98_000L, finance.balance(cuenta))
        assertEquals(1, finance.investments.trades.size)
        assertEquals(1, finance.investments.plans.size)
    }

    @Test
    fun siCambiaElPlanLaCompraTampocoSeDeshace() = runBlocking {
        fondo()
        finance.addTrade(operacion("o1"), null, InvestmentPlan("o1", "h", "f1", null, 2_000, startsOn = "2027-01-21"))
        servidor.real.updatePlan(servidor.real.investmentPlans("h").single().copy(amountMinor = 3_000))
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
        assertEquals(1, servidor.real.trades("h").size)
    }

    @Test
    fun siLaCompraCambiaAlBorrarlaElPlanSeQueda() = runBlocking {
        fondo()
        finance.addTrade(operacion("o1"), null, InvestmentPlan("o1", "h", "f1", null, 2_000, startsOn = "2027-01-21"))
        servidor.rechaza = UndoTable.Trades
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
        assertEquals(1, servidor.real.trades("h").size)
        assertEquals(1, servidor.real.investmentPlans("h").size)
    }

    /** La operación ya se ha quitado: el plan de otro dispositivo se queda y su movimiento se va, también si hay que reintentar. */
    @Test
    fun siElPlanCambiaAMitadSeQuedaYElMovimientoSeVa() = runBlocking {
        val cuenta = cuenta()
        fondo()
        val plan = InvestmentPlan("o1", "h", "f1", cuenta.id, 2_000, startsOn = "2027-01-21")
        finance.addTrade(operacion("o1"), TradeCash(cuenta.id, null, -2_000, "Compra de Fondo"), plan)
        servidor.rechaza = UndoTable.Plans
        servidor.corta = UndoTable.Movements.name
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.SinConexion, deshacer.fallo)

        servidor.real.updatePlan(servidor.real.investmentPlans("h").single().copy(amountMinor = 3_000))
        assertTrue(deshacer.deshace())
        assertTrue(servidor.real.trades("h").isEmpty())
        assertTrue(movimientos().isEmpty())
        assertEquals(3_000L, servidor.real.investmentPlans("h").single().amountMinor)
        assertEquals(3_000L, finance.investments.plans.single().amountMinor)
        assertFalse(deshacer.hayAviso)
    }

    @Test
    fun siElPlanNoSeGuardaLaCompraSiYSePuedeDeshacer() = runBlocking {
        fondo()
        servidor.corta = "plan"
        assertFalse(finance.addTrade(operacion("o1"), null, InvestmentPlan("o1", "h", "f1", null, 2_000, startsOn = "2027-01-21")))
        assertEquals(1, servidor.real.trades("h").size)
        assertTrue(deshacer.deshace())
        assertTrue(servidor.real.trades("h").isEmpty())
    }

    @Test
    fun unaCompraQueNecesitaUnaVentaPosteriorSeQueda() = runBlocking {
        val cuenta = cuenta()
        fondo()
        finance.addTrade(operacion("o1"), TradeCash(cuenta.id, null, -2_000, "Compra de Fondo"))
        servidor.real.addTrade(operacion("o2", TradeSide.Sell))

        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.NoSePuede, deshacer.fallo)
        assertEquals(InvestmentTrade.NEEDED_BY_LATER_SALE, deshacer.motivo)
        assertEquals(2, servidor.real.trades("h").size)
        assertEquals("su movimiento tampoco se borra", 1, movimientos().size)
    }

    // Deshacer a medias (ORC-534): parte ya se ha quitado y lo demás cambia entre la lectura y el borrado.

    /** Otro dispositivo cambia el gasto justo antes de borrarlo, con el pago fijo ya quitado. */
    @Test
    fun siElGastoCambiaConElPagoFijoYaQuitadoSeHaDeshechoUnaParte() = runBlocking {
        val tarjeta = cuenta("Tarjeta", AccountKind.CreditCard)
        finance.addCardPurchase(gasto(tarjeta, -999, "Música"), CardPurchase.Recurring(Recurrence.Monthly))
        servidor.aMitad = UndoTable.Movements.name to { servidor.real.updateMovement(movimientos().single().copy(description = "Música en familia")) }
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.AMedias, deshacer.fallo)
        // Sin «Reintentar»: no queda nada que repetir.
        assertFalse(deshacer.sePuede)
        assertTrue(servidor.real.recurringSeries("h").isEmpty())
        assertEquals("Música en familia", movimientos().single().description)
    }

    /** Lo mismo con una compra de una inversión y su movimiento en la cuenta: la operación ya se ha quitado. */
    @Test
    fun siElMovimientoCambiaConLaOperacionYaQuitadaSeHaDeshechoUnaParte() = runBlocking {
        val cuenta = cuenta()
        fondo()
        finance.addTrade(operacion("o1"), TradeCash(cuenta.id, null, -2_000, "Compra de Fondo"), null)
        servidor.aMitad = UndoTable.Movements.name to { servidor.real.updateMovement(movimientos().single().copy(description = "Compra del fondo")) }
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.AMedias, deshacer.fallo)
        assertFalse(deshacer.sePuede)
        assertTrue(servidor.real.trades("h").isEmpty())
        assertEquals(1, movimientos().size)
    }

    /** La aportación ya se ha borrado y la meta cambia antes de quitarle la marca de conseguida. */
    @Test
    fun siLaMetaCambiaConLaAportacionYaBorradaSeHaDeshechoUnaParte() = runBlocking {
        finance.aporta(10_000, meta(), hoy, null, "c1")
        servidor.aMitad = "meta" to { servidor.real.updateGoal(servidor.real.goals("h").single().copy(name = "Viaje a Lisboa")) }
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.AMedias, deshacer.fallo)
        assertFalse(deshacer.sePuede)
        assertTrue(servidor.real.contributions("h").isEmpty())
        assertEquals("Viaje a Lisboa", finance.planning.goals.single().name)
    }

    /** Si nada se ha quitado todavía, sigue siendo «ha cambiado», no «a medias». */
    @Test
    fun siCambiaAntesDeQuitarNadaNoEsAMedias() = runBlocking {
        val cuenta = cuenta()
        finance.add(gasto(cuenta))
        servidor.aMitad = UndoTable.Movements.name to { servidor.real.updateMovement(movimientos().single().copy(description = "Cena de equipo")) }
        assertFalse(deshacer.deshace())
        assertEquals(Deshacer.Fallo.HaCambiado, deshacer.fallo)
    }

    // Compra a plazos o que se repite cuyo segundo paso falla (ORC-534).

    @Test
    fun siNoSePuedeAplazarElDeshacerEsDelGasto() = runBlocking {
        val tarjeta = cuenta("Tarjeta", AccountKind.CreditCard)
        finance.add(gasto(tarjeta, -1_250, "Pan", "m0"))
        servidor.corta = "aplazado"
        val fallo = runCatching { finance.addCardPurchase(gasto(tarjeta, -60_000, "Lavadora"), CardPurchase.Installments(6)) }.exceptionOrNull()
        assertTrue(fallo?.message.orEmpty().startsWith("El gasto se ha guardado, pero no se ha podido aplazar"))
        assertEquals(R.string.deshacer_gasto_apuntado, deshacer.texto)
        // Deshace la lavadora, no el pan de antes.
        assertTrue(deshacer.deshace())
        assertEquals(listOf("Pan"), movimientos().map { it.description })
    }

    @Test
    fun siSePierdeLaRespuestaDelAplazadoSeSigueComoSiHubieraSalido() = runBlocking {
        val tarjeta = cuenta("Tarjeta", AccountKind.CreditCard)
        servidor.pierde = "aplazado"
        finance.addCardPurchase(gasto(tarjeta, -60_000, "Lavadora"), CardPurchase.Installments(6))
        assertEquals(1, servidor.real.cardInstallments("h").size)
        assertTrue(deshacer.deshace())
        assertTrue(movimientos().isEmpty())
        assertTrue(servidor.real.cardInstallments("h").isEmpty())
    }

    @Test
    fun siNoSeCreaElPagoFijoElDeshacerEsDelGasto() = runBlocking {
        val tarjeta = cuenta("Tarjeta", AccountKind.CreditCard)
        finance.add(gasto(tarjeta, -1_250, "Pan", "m0"))
        servidor.corta = "fijo"
        val fallo = runCatching { finance.addCardPurchase(gasto(tarjeta, -999, "Música"), CardPurchase.Recurring(Recurrence.Monthly)) }.exceptionOrNull()
        assertTrue(fallo?.message.orEmpty().startsWith("El gasto se ha guardado, pero no se ha podido crear el pago fijo"))
        assertEquals(R.string.deshacer_gasto_apuntado, deshacer.texto)
        assertTrue(deshacer.deshace())
        assertEquals(listOf("Pan"), movimientos().map { it.description })
    }

    @Test
    fun siSePierdeLaRespuestaDelPagoFijoSeSigueComoSiHubieraSalido() = runBlocking {
        val tarjeta = cuenta("Tarjeta", AccountKind.CreditCard)
        servidor.pierde = "fijo"
        finance.addCardPurchase(gasto(tarjeta, -999, "Música"), CardPurchase.Recurring(Recurrence.Monthly))
        assertEquals(1, servidor.real.recurringSeries("h").size)
        assertTrue(deshacer.deshace())
        assertTrue(movimientos().isEmpty())
        assertTrue(servidor.real.recurringSeries("h").isEmpty())
    }

    @Test
    fun unaTarjetaSeArchivaYSeRecuperaComoTarjeta() = runBlocking {
        val tarjeta = cuenta("Tarjeta", AccountKind.CreditCard)
        finance.cambiaArchivado(tarjeta)
        assertEquals(R.string.deshacer_tarjeta_archivada, deshacer.texto)
        finance.cambiaArchivado(finance.accounts.single { it.id == tarjeta.id })
        assertEquals(R.string.deshacer_tarjeta_recuperada, deshacer.texto)

        val corriente = finance.createAccount(AccountDraft("Ahorro", AccountKind.Savings))
        finance.cambiaArchivado(corriente)
        finance.cambiaArchivado(finance.accounts.single { it.id == corriente.id })
        assertEquals(R.string.deshacer_cuenta_recuperada, deshacer.texto)
    }
}
