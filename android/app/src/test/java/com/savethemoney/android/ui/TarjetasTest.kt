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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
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

    /** La hoja del pago con el servidor en memoria. [pierde]: el pago llega, pero no la respuesta. */
    private inner class Hoja {
        val memoria = InMemoryFinance()
        var pierde = false
        private val service = object : FinanceService by memoria {
            override suspend fun addTransfer(draft: TransferDraft, householdId: String): List<Movement> {
                val patas = memoria.addTransfer(draft, householdId)
                return if (pierde) throw AppError.Network else patas
            }
        }
        val model = FinanceModel(Household("h", "Casa"), service, { hoy })
        lateinit var nomina: Account
        lateinit var tarjeta: Account
        var pago = PagoDeTarjeta()

        suspend fun abre() = apply {
            nomina = memoria.createAccount(AccountDraft("Nómina", openingMinor = 100_000), "h")
            tarjeta = memoria.createAccount(AccountDraft("Tarjeta", AccountKind.CreditCard), "h")
            model.load()
        }

        suspend fun apunta(importe: Long = 28_016, dia: LocalDate = hoy) = pago.apunta(model, nomina.id, tarjeta, dia, importe)

        suspend fun sinRespuesta() {
            pierde = true
            assertEquals(AppError.Network, runCatching { apunta() }.exceptionOrNull())
            pierde = false
        }

        /** Android rehace la pantalla: solo queda lo que se guardó de ella. */
        fun rehace() {
            pago = PagoDeTarjeta.Saver.restore(with(PagoDeTarjeta.Saver) { cabeTodo.save(pago) }!!)!!
        }

        fun cierra() = pago.siguiente()

        suspend fun pagos() = memoria.movements("h", tarjeta.id, 100).map { it.amountMinor }.sorted()
    }

    private val cabeTodo = object : SaverScope {
        override fun canBeSaved(value: Any) = true
    }

    /** Guardado, la pantalla se rehace antes de cerrarse la hoja, que vuelve rellena. */
    @Test
    fun repetirElPagoConLaPantallaRehechaNoLoApuntaDosVeces() = runBlocking {
        with(Hoja().abre()) {
            assertNull(apunta())
            rehace()
            assertNull(apunta())
            assertEquals(listOf(28_016L), pagos())

            // La marca también ha vuelto: al cerrarla, el siguiente es otro.
            rehace()
            cierra()
            apunta()
            assertEquals(listOf(28_016L, 28_016L), pagos())
        }
    }

    /** Lo mismo, pero cambiando el importe o el día antes de volver a tocar. */
    @Test
    fun cambiarElPagoConLaPantallaRehechaAvisaDelAnterior() = runBlocking {
        for ((importe, dia) in listOf(5_000L to hoy, 28_016L to hoy.minusDays(1))) {
            with(Hoja().abre()) {
                apunta()
                rehace()
                val anterior = apunta(importe, dia)?.movimiento
                assertEquals(28_016L to hoy.toString(), anterior?.amountMinor to anterior?.bookedOn)
                assertEquals(listOf(28_016L), pagos())
            }
        }
    }

    /** Llega al servidor, pero no la respuesta; se cierra la hoja, se abre otra vez y se repite. */
    @Test
    fun repetirElPagoTrasPerderLaRespuestaNoLoApuntaDosVeces() = runBlocking {
        with(Hoja().abre()) {
            val id = pago.id
            sinRespuesta()
            cierra()
            rehace()
            assertEquals("sin guardar, cerrar no lo cambia", id, pago.id)
            apunta()
            assertEquals(listOf(28_016L), pagos())
        }
    }

    @Test
    fun otroPagoIgualElMismoDiaSeApunta() = runBlocking {
        with(Hoja().abre()) {
            apunta()
            cierra()
            apunta()
            assertEquals(listOf(28_016L, 28_016L), pagos())
        }
    }

    @Test
    fun trasDeshacerElPagoSePuedeRepetir() = runBlocking {
        with(Hoja().abre()) {
            apunta()
            cierra()
            assertTrue(model.deshacer.deshace())
            assertEquals(emptyList<Long>(), pagos())
            apunta()
            assertEquals(listOf(28_016L), pagos())
        }
    }

    /** Se guardó sin que llegara la respuesta y se corrige el importe: no se apunta otro, se devuelve el guardado para cambiar ese. */
    @Test
    fun corregirElImporteTrasPerderLaRespuestaAcabaConUnSoloPago() = runBlocking {
        with(Hoja().abre()) {
            sinRespuesta()

            val anterior = apunta(5_000)?.movimiento
            assertEquals("la corrección no apunta un segundo pago", listOf(28_016L), pagos())
            assertEquals(28_016L to tarjeta.id, anterior?.amountMinor to anterior?.accountId)
            assertEquals("el guardado ya cuenta", 28_016L, model.balance(tarjeta))

            // Tampoco si la hoja vuelve antes de cerrarse.
            rehace()
            assertEquals(anterior?.id, apunta(5_000)?.movimiento?.id)
            assertEquals(listOf(28_016L), pagos())

            // «Ver» lleva a ese movimiento: corregirlo ahí cambia las dos patas y sigue habiendo un solo pago.
            model.update(anterior!!.copy(amountMinor = 5_000))
            assertEquals(listOf(5_000L), pagos())
            assertEquals(95_000L, model.balance(nomina))

            // Cuenta como guardado: cerrada la hoja, el siguiente es otro.
            cierra()
            assertNull(apunta(7_000))
            assertEquals(listOf(5_000L, 7_000L), pagos())
        }
    }

    /**
     * Sin animación o de golpe, la hoja deja de estar: ahí se pasa al siguiente, no en el botón que la cierra. Y si el pago acaba de
     * guardarse después, al abrirla otra vez.
     */
    @Test
    fun seCierreComoSeCierreElSiguienteEsOtroPago() {
        val codigo = File("src/main/java/com/savethemoney/android/ui/screens/Pantalla11.kt").readText()
        val hoja = codigo.substringAfter("fun BoxScope.HojaPago(").substringBefore("\n}\n")
        val alIrse = hoja.indexOf("DisposableEffect(pago) { onDispose(pago::siguiente) }")
        assertTrue("al quitarse la hoja", alIrse >= 0)
        assertTrue("también al elegir la cuenta, que es la misma hoja", alIrse < hoja.indexOf("if (eligeCuenta)"))
        assertTrue("al abrirla", Regex("""pago\.siguiente\(\)\s+encima = Encima\.Pago""").containsMatchIn(codigo))
        assertEquals("no se abre en otro sitio", 1, codigo.split("encima = Encima.Pago").size - 1)
    }

    /** Mientras se edita llega lo que se cambió en otro dispositivo: se guarda sobre lo que se abrió y sale el aviso. */
    @Test
    fun lasCondicionesNoPisanLasQueLlegaronMientrasSeEditaban() = runBlocking {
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
