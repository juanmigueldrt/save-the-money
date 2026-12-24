package com.savethemoney.android.ui.panel

import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.BudgetGroup
import com.savethemoney.android.data.CreditCardCalculator
import com.savethemoney.android.data.CreditCardTerms
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.GroupProgress
import com.savethemoney.android.data.Holding
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.InvestmentTrade
import com.savethemoney.android.data.Movement
import com.savethemoney.android.ui.FinanceModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

/** Qué enseñan las tarjetas Presupuesto y Tarjetas del panel. Datos inventados. */
class DatosTest {
    private val hoy = LocalDate.of(2026, 12, 21)

    /** Una tarjeta con [gastado] en el extracto abierto; se cobra el día [cobro] de enero, hasta el 20. Sin [limite], sin configurar. */
    private fun tarjeta(id: String, limite: Long? = 100_000, gastado: Long = 0, cobro: Int = 1): DatosUnaTarjeta {
        val cuenta = Account(id = id, householdId = "h", name = id, kind = AccountKind.CreditCard)
        val condiciones = limite?.let { CreditCardTerms(id, "h", it, paymentDay = cobro, paymentDelayMonths = 0) }
        val compras = if (gastado == 0L) emptyList() else listOf(Movement("m$id", "h", id, "compras", "2026-12-10", -gastado, "Compra de prueba"))
        return DatosUnaTarjeta(cuenta, condiciones?.let { CreditCardCalculator.summary(it, -gastado, compras, emptyList(), emptySet(), hoy) })
    }

    @Test
    fun unSoloCargo() {
        val datos = DatosTarjetas(listOf(tarjeta("viajes", limite = null), tarjeta("diario", gastado = 28_000)))
        assertEquals("diario", datos.first?.account?.name)
        assertEquals(28_000L, datos.nextTotal)
        assertEquals(72_000L, datos.available)
        assertFalse(datos.hasSeveralCharges)
        assertFalse(datos.isUnconfigured)
        assertNull(datos.nearLimit)
    }

    @Test
    fun primeroLasQueAvisanYLuegoPorFechaDeCargo() {
        val datos = DatosTarjetas(
            listOf(
                tarjeta("sin configurar", limite = null),
                tarjeta("sin cargos"),
                tarjeta("tarde", gastado = 1_000, cobro = 20),
                tarjeta("pronto", gastado = 2_000, cobro = 3),
                tarjeta("al límite", gastado = 90_000, cobro = 10),
            ),
        )
        assertEquals(listOf("al límite", "pronto", "tarde", "sin cargos", "sin configurar"), datos.cards.map { it.account.name })
        assertEquals("el primer cargo no es el de la que avisa", "pronto", datos.first?.account?.name)
        assertEquals("al límite", datos.nearLimit?.account?.name)
        assertEquals(93_000L, datos.nextTotal)
        assertTrue(datos.hasSeveralCharges)
    }

    @Test
    fun sinCargosNoEsLoMismoQueSinConfigurar() {
        val sinCargos = DatosTarjetas(listOf(tarjeta("diario")))
        assertFalse(sinCargos.isUnconfigured)
        assertEquals("diario", sinCargos.first?.account?.name)
        assertNull(sinCargos.first?.charge)
        assertEquals(0L, sinCargos.nextTotal)
        assertTrue(DatosTarjetas(listOf(tarjeta("diario", limite = null))).isUnconfigured)
    }

    @Test
    fun ahorrarDeMasNoEsPasarse() {
        assertEquals(5_060L, GroupProgress(BudgetGroup.Needs, 107_500, 112_560).over)
        assertEquals(0L, GroupProgress(BudgetGroup.Wants, 64_500, 15_900).over)
        assertEquals(0L, GroupProgress(BudgetGroup.Savings, 43_000, 50_000).over)
        assertEquals(1f, GroupProgress(BudgetGroup.Savings, 43_000, 50_000).fraction)
        assertEquals(0f, GroupProgress(BudgetGroup.Wants, 0, 0).fraction)
        assertEquals(1f, GroupProgress(BudgetGroup.Wants, 0, 100).fraction)
    }

    /** Los activos no llegan hasta que [falla] es falso. */
    private class SinActivos(private val base: InMemoryFinance, var falla: Boolean = true) : FinanceService by base {
        override suspend fun holdings(householdId: String): List<Holding> = if (falla) throw AppError.Network else base.holdings(householdId)
    }

    @Test
    fun elSaldoTotalEsperaALosActivosYSoloCuentaLoQueSuma() = runBlocking {
        val base = InMemoryFinance()
        base.createAccount(AccountDraft("Nómina", AccountKind.Checking, 482_035), "h")
        base.createAccount(AccountDraft("Tarjeta", AccountKind.CreditCard, -241_710), "h")
        val broker = base.createAccount(AccountDraft("Bróker", AccountKind.Investment, 315_000), "h")
        val fondo = base.createHolding(Holding("", "h", "Fondo", accountId = broker.id))
        base.addTrade(InvestmentTrade("", "h", fondo.id, "2026-11-10", quantity = BigDecimal("100"), price = BigDecimal("30")))
        val service = SinActivos(base)
        val finance = FinanceModel(Household("h", "Casa"), service, { hoy })
        assertNull(finance.totalBalance)

        finance.load()
        assertNull("sin los activos no se sabe si el bróker suma", finance.totalBalance)
        assertEquals(EstadoTarjeta.Error, datosSaldo(finance))

        service.falla = false
        finance.load()
        val datos = (datosSaldo(finance) as EstadoTarjeta.Lista).datos
        assertEquals(482_035L, datos.total)
        assertEquals(listOf("Nómina"), datos.accounts.map { it.first.name })
    }

    @Test
    fun comoMuchoDosTarjetasDeContraste() {
        val (n, c) = Tono.Normal to Tono.Contraste
        assertEquals(listOf(n, c, c, n, n), repartoDeTonos(listOf(n, c, c, n, c)))
    }
}
