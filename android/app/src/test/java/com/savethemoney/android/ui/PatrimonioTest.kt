package com.savethemoney.android.ui

import androidx.compose.runtime.mutableStateOf
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.GroupedSpending
import com.savethemoney.android.data.Holding
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.InvestmentBalance
import com.savethemoney.android.data.InvestmentTrade
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.ReportPeriod
import com.savethemoney.android.data.RpcEscrituras
import com.savethemoney.android.data.SpendingReport
import com.savethemoney.android.ui.screens.Contestada
import com.savethemoney.android.ui.screens.contesta
import com.savethemoney.android.ui.screens.deshace
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

/** ORC-438: qué incluye el saldo de una cuenta de inversión (docs/decisiones/patrimonio-con-inversiones.md). Datos inventados. */
class PatrimonioTest {
    private val hoy = LocalDate.of(2026, 12, 21)

    /** Un bróker con 3.150,00 € de saldo y un fondo dentro que vale 3.120,00 €. */
    private suspend fun conBroker(servicio: InMemoryFinance, visto: FinanceService = servicio): FinanceModel {
        val broker = servicio.createAccount(AccountDraft("Bróker", AccountKind.Investment, 315_000), "h")
        val fondo = servicio.createHolding(Holding("", "h", "Fondo global", accountId = broker.id, price = BigDecimal("312")))
        servicio.addTrade(InvestmentTrade("", "h", fondo.id, "2026-05-05", quantity = BigDecimal.TEN, price = BigDecimal("280")))
        return FinanceModel(Household("h", "Casa"), visto, { hoy }).also { it.load() }
    }

    @Test
    fun contestarCambiaElPatrimonioYDeshacerLoDejaComoEstaba() = runBlocking {
        val finance = conBroker(InMemoryFinance())
        val broker = finance.accounts.single()
        assertEquals("sin contestar cuenta solo la cartera", 312_000L, finance.netWorth?.net)
        assertEquals(listOf(broker.id), finance.unansweredAccounts.map { it.id })

        val guardada = finance.setBalanceIncludes(broker, InvestmentBalance.Cash)
        assertEquals(627_000L, finance.netWorth?.net)
        assertEquals(emptyList<Account>(), finance.unansweredAccounts)

        finance.setBalanceIncludes(guardada, null)
        assertNull(finance.accounts.single().balanceIncludes)
        assertEquals(312_000L, finance.netWorth?.net)
    }

    /** Se guardó, pero la respuesta no llegó: repetirlo no da un falso «ha cambiado en otro dispositivo». */
    @Test
    fun unaRespuestaPerdidaNoEsUnFallo() = runBlocking {
        val memoria = InMemoryFinance()
        val finance = conBroker(
            memoria,
            object : FinanceService by memoria {
                override suspend fun setBalanceIncludes(account: Account, includes: InvestmentBalance?): Account {
                    memoria.setBalanceIncludes(account, includes)
                    throw AppError.Network
                }
            },
        )
        assertEquals("everything", finance.setBalanceIncludes(finance.accounts.single(), InvestmentBalance.Everything).balanceIncludes)
    }

    /** «Deshacer» sin conexión: se dice, la respuesta no se olvida y al repetirlo vuelve a lo de antes. */
    @Test
    fun siDeshacerFallaSePuedeRepetir() = runBlocking {
        val memoria = InMemoryFinance()
        var sinRed = false
        val finance = conBroker(
            memoria,
            object : FinanceService by memoria {
                override suspend fun setBalanceIncludes(account: Account, includes: InvestmentBalance?): Account =
                    if (sinRed) throw AppError.Network else memoria.setBalanceIncludes(account, includes)
            },
        )
        val estado = mutableStateOf<Contestada?>(null)
        coroutineScope { Action(this).contesta(finance, finance.accounts.single(), InvestmentBalance.Cash, estado) }
        val hecha = estado.value!!

        sinRed = true
        coroutineScope {
            val action = Action(this)
            action.deshace(finance, hecha, estado)
            coroutineContext.job.children.forEach { it.join() }
            assertEquals(AppError.Network.message, action.error)
        }
        assertSame("sigue a mano", hecha, estado.value)
        assertEquals("cash", finance.accounts.single().balanceIncludes)

        sinRed = false
        coroutineScope { Action(this).deshace(finance, hecha, estado) }
        assertNull(estado.value)
        assertNull(finance.accounts.single().balanceIncludes)
    }

    /** El último punto de la evolución es el patrimonio de hoy, también con lo ya apuntado para lo que queda de mes. */
    @Test
    fun laEvolucionAcabaEnElPatrimonioDeHoyConMovimientosFuturosDeEsteMes() = runBlocking {
        val memoria = InMemoryFinance()
        val finance = conBroker(memoria)
        val nomina = memoria.createAccount(AccountDraft("Nómina", openingMinor = 100_000), "h")
        memoria.addMovement(MovementDraft(nomina.id, bookedOn = hoy.minusDays(3), amountMinor = -2_000, description = "Compra"), "h")
        memoria.addMovement(MovementDraft(nomina.id, bookedOn = LocalDate.of(2026, 12, 31), amountMinor = -7_000, description = "Seguro"), "h")
        finance.load()
        finance.tracking.loadMovements()
        assertEquals(312_000L + 91_000L, finance.netWorth?.net)
        assertEquals(finance.netWorth, finance.tracking.history(finance.accounts, 2, finance.investments).last())
    }

    /**
     * Lo apuntado para el mes que viene ya está en el saldo de hoy, que suma todos los movimientos, pero la evolución acaba a fin
     * de este mes. Es la regla de `net_worth.json`, la misma en iPhone y Mac: si se cambia, se cambia en las dos.
     */
    @Test
    fun loDelMesQueVieneEstaEnElSaldoDeHoyYNoEnLaEvolucion() = runBlocking {
        val memoria = InMemoryFinance()
        val finance = conBroker(memoria)
        val nomina = memoria.createAccount(AccountDraft("Nómina", openingMinor = 100_000), "h")
        memoria.addMovement(MovementDraft(nomina.id, bookedOn = LocalDate.of(2027, 1, 2), amountMinor = -7_000, description = "Seguro"), "h")
        finance.load()
        finance.tracking.loadMovements()
        assertEquals(312_000L + 93_000L, finance.netWorth?.net)
        assertEquals(312_000L + 100_000L, finance.tracking.history(finance.accounts, 2, finance.investments).last().net)
    }

    /** Por etiqueta y por beneficiario cuentan los mismos días que por categoría cuando el mes del hogar empieza el 25. */
    @Test
    fun losInformesAgrupadosUsanElMesDelHogar() = runBlocking {
        val memoria = InMemoryFinance()
        val finance = FinanceModel(Household("h", "Casa", monthStartDay = 25), memoria, { hoy })
        val nomina = memoria.createAccount(AccountDraft("Nómina", openingMinor = 100_000), "h")
        listOf("2026-11-24" to 1_000L, "2026-11-25" to 2_000L, "2026-12-10" to 4_000L).forEach { (dia, importe) ->
            memoria.addMovement(MovementDraft(nomina.id, bookedOn = LocalDate.parse(dia), amountMinor = -importe, description = "Taller", payee = "Taller", tags = listOf("coche")), "h")
        }
        finance.load()
        finance.tracking.loadReports()
        val porCategoria = SpendingReport(finance.tracking.reportMovements, finance.categories, ReportPeriod.ThisMonth.range(hoy, 25), monthStartDay = 25)
        assertEquals(6_000L, porCategoria.total)
        for (vista in GroupedSpending.Grouping.entries) {
            assertEquals("$vista", listOf(6_000L), finance.tracking.grouped(vista, finance.categories, ReportPeriod.ThisMonth).map { it.spent })
            assertEquals("$vista, el mes pasado", listOf(1_000L), finance.tracking.grouped(vista, finance.categories, ReportPeriod.LastMonth).map { it.spent })
        }
    }

    /** Si otro dispositivo contestó otra cosa, manda lo guardado y se dice. */
    @Test
    fun sobreUnaVersionViejaNoPisaLoGuardado() = runBlocking {
        val memoria = InMemoryFinance()
        val finance = conBroker(memoria)
        val vista = finance.accounts.single()
        memoria.setBalanceIncludes(vista, InvestmentBalance.Cash)
        assertThrows(AppError::class.java) { runBlocking { finance.setBalanceIncludes(vista, InvestmentBalance.Everything) } }
        assertEquals("cash", finance.accounts.single().balanceIncludes)
    }

    @Test
    fun editarLaCuentaNoCambiaLaRespuestaYDejarDeSerDeInversionLaBorra() = runBlocking {
        val memoria = InMemoryFinance()
        val vista = memoria.createAccount(AccountDraft("Bróker", AccountKind.Investment), "h")
        val contestada = memoria.setBalanceIncludes(vista, InvestmentBalance.Cash)
        val editada = memoria.updateAccount(contestada.copy(name = "Otro", balanceIncludes = null))
        assertEquals("cash", editada.balanceIncludes)
        assertNull(memoria.updateAccount(editada.copy(kind = AccountKind.Savings)).balanceIncludes)
    }

    @Test
    fun laLlamadaMandaLosParametrosDeLaFuncion() {
        val funcion = Json.parseToJsonElement(File("../../testdata/vectors/rpc_patrimonio.json").readText()).jsonObject.getValue("functions").jsonArray.single().jsonObject
        val visto = "2026-11-01T10:00:00.123456+00:00"
        val cuenta = Account("a1", "h", "Bróker", AccountKind.Investment, updatedAt = visto)
        val llamada = RpcEscrituras.setBalanceIncludes(cuenta, InvestmentBalance.Everything)
        assertEquals(funcion.getValue("name").jsonPrimitive.content, llamada.function)
        assertEquals(funcion.getValue("keys").jsonArray.map { it.jsonPrimitive.content }.toSet(), llamada.params.keys)
        assertEquals(JsonPrimitive(visto), llamada.params["seen"])
        assertEquals(JsonPrimitive("everything"), llamada.params["includes"])
        assertEquals("«Deshacer» manda nulo", JsonNull, RpcEscrituras.setBalanceIncludes(cuenta, null).params["includes"])
    }
}
