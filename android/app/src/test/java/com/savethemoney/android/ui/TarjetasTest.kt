package com.savethemoney.android.ui

import androidx.compose.runtime.saveable.SaverScope
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CreditCardTerms
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.TransferDraft
import com.savethemoney.android.ui.screens.CondicionesAbiertas
import com.savethemoney.android.ui.screens.PagoDeTarjeta
import com.savethemoney.android.ui.screens.leerInteres
import com.savethemoney.android.ui.screens.pagoDeTarjeta
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class TarjetasTest {
    private val hoy = LocalDate.of(2026, 12, 21)

    /** El pago sale de la cuenta y entra en la tarjeta, con la categoría de transferencia: así no cuenta como gasto ni como devolución. */
    @Test
    fun elPagoSaleDeLaCuentaYEntraEnLaTarjeta() {
        val dia = LocalDate.of(2026, 12, 21)
        val pago = pagoDeTarjeta("p", "nomina", Account("t", "h", "Tarjeta de diario", AccountKind.CreditCard), "transferencias", dia, 28_016)
        assertNull(pago.issue)
        val (sale, entra) = pago.legs
        assertEquals("nomina" to -28_016L, sale.accountId to sale.amountMinor)
        assertEquals("t" to 28_016L, entra.accountId to entra.amountMinor)
        assertEquals("Pago de Tarjeta de diario" to "Pago de la tarjeta", sale.description to entra.description)
        assertEquals(listOf("transferencias", "transferencias"), pago.legs.map { it.categoryId })
    }

    /** Llega al servidor, pero no la respuesta; se cierra la hoja, se abre otra vez y se repite. */
    @Test
    fun repetirElPagoTrasPerderLaRespuestaNoLoApuntaDosVeces() = runBlocking {
        val memoria = InMemoryFinance()
        var pierde = true
        val service = object : FinanceService by memoria {
            override suspend fun addTransfer(draft: TransferDraft, householdId: String): List<Movement> {
                val patas = memoria.addTransfer(draft, householdId)
                return if (pierde) throw AppError.Network else patas
            }
        }
        val model = FinanceModel(Household("h", "Casa"), service, { hoy })
        val nomina = memoria.createAccount(AccountDraft("Nómina", openingMinor = 100_000), "h")
        val tarjeta = memoria.createAccount(AccountDraft("Tarjeta", AccountKind.CreditCard), "h")
        model.load()
        suspend fun pagos() = memoria.movements("h", tarjeta.id, 100).map { it.amountMinor }

        val pago = PagoDeTarjeta()
        val falla = runCatching { pago.apunta(model, nomina.id, tarjeta, hoy, 28_016, "ya") }.exceptionOrNull()
        assertEquals(AppError.Network, falla)
        pierde = false

        pago.apunta(model, nomina.id, tarjeta, hoy, 28_016, "ya")
        assertEquals(listOf(28_016L), pagos())

        // Guardado, el siguiente es otro pago.
        pago.apunta(model, nomina.id, tarjeta, hoy, 28_016, "ya")
        assertEquals(listOf(28_016L, 28_016L), pagos())
    }

    /** Se guardó sin que llegara la respuesta y se escribe otro importe: se dice que el anterior entró, y el nuevo ya se puede apuntar. */
    @Test
    fun conOtroImporteTrasPerderLaRespuestaSeDiceQueElAnteriorEntro() = runBlocking {
        val memoria = InMemoryFinance()
        var pierde = true
        val service = object : FinanceService by memoria {
            override suspend fun addTransfer(draft: TransferDraft, householdId: String): List<Movement> {
                val patas = memoria.addTransfer(draft, householdId)
                return if (pierde) throw AppError.Network else patas
            }
        }
        val model = FinanceModel(Household("h", "Casa"), service, { hoy })
        val nomina = memoria.createAccount(AccountDraft("Nómina", openingMinor = 100_000), "h")
        val tarjeta = memoria.createAccount(AccountDraft("Tarjeta", AccountKind.CreditCard), "h")
        model.load()
        suspend fun pagos() = memoria.movements("h", tarjeta.id, 100).map { it.amountMinor }.sorted()

        val pago = PagoDeTarjeta()
        runCatching { pago.apunta(model, nomina.id, tarjeta, hoy, 28_016, "ya") }
        pierde = false

        val falla = runCatching { pago.apunta(model, nomina.id, tarjeta, hoy, 5_000, "ya") }.exceptionOrNull()
        assertEquals("ya", falla?.message)
        assertEquals("el segundo no entra sin confirmarlo", listOf(28_016L), pagos())
        assertEquals("el primero ya se ve", 28_016L, model.balance(tarjeta))

        pago.apunta(model, nomina.id, tarjeta, hoy, 5_000, "ya")
        assertEquals(listOf(5_000L, 28_016L), pagos())
    }

    /** Mientras se edita llega lo que se cambió en otro dispositivo: se guarda sobre lo que se abrió y sale el aviso. */
    @Test
    fun lasCondicionesNoPisanLasQueLlegaronMientrasSeEditaban() = runBlocking {
        val cabeTodo = object : SaverScope {
            override fun canBeSaved(value: Any) = true
        }
        val memoria = InMemoryFinance()
        val model = FinanceModel(Household("h", "Casa"), memoria, { hoy })
        val tarjeta = memoria.createAccount(AccountDraft("Tarjeta", AccountKind.CreditCard), "h")
        val primeras = memoria.saveCreditCard(CreditCardTerms(tarjeta.id, "h", creditLimit = 100_000))
        model.load()
        val abiertas = CondicionesAbiertas(model.cards.terms[tarjeta.id])

        memoria.saveCreditCard(primeras.copy(creditLimit = 200_000))
        model.load()
        // También tras girar el móvil.
        val texto = with(CondicionesAbiertas.Saver) { cabeTodo.save(abiertas) }!!
        val base = CondicionesAbiertas.Saver.restore(texto)!!.terms!!
        assertEquals(primeras, base)

        val falla = runCatching { model.cards.save(base.copy(creditLimit = 150_000)) }.exceptionOrNull()
        assertEquals(AppError.MovementChanged, falla)
        assertEquals(200_000L, memoria.creditCards("h").single().creditLimit)
        assertNull("sin condiciones también se recuerda", CondicionesAbiertas.Saver.restore("null")!!.terms)
    }

    @Test
    fun elInteresVaDe0A60() {
        assertEquals(14.5, leerInteres("14,5")!!, 0.0)
        assertEquals(0.0, leerInteres("0")!!, 0.0)
        assertEquals(60.0, leerInteres("60")!!, 0.0)
        assertNull(leerInteres("60,01"))
        assertNull(leerInteres("140"))
        assertNull(leerInteres(""))
    }
}
