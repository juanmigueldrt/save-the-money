package com.savethemoney.android.ui

import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Holding
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.InvestmentBalance
import com.savethemoney.android.data.InvestmentTrade
import com.savethemoney.android.data.RpcEscrituras
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
