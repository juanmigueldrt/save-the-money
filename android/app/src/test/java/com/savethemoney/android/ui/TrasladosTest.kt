package com.savethemoney.android.ui

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Rect
import com.savethemoney.android.data.Account
import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CircleKind
import com.savethemoney.android.data.CircleProgress
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.InvestmentTrade
import com.savethemoney.android.data.Loan
import com.savethemoney.android.data.LoanDirection
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.SavingsCircle
import com.savethemoney.android.data.TradeSide
import com.savethemoney.android.ui.movimiento.Dinero
import com.savethemoney.android.ui.movimiento.LO_ESCRITO
import com.savethemoney.android.ui.movimiento.Sitio
import com.savethemoney.android.ui.movimiento.Traslado
import com.savethemoney.android.ui.movimiento.oLleva
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

/** De dónde a dónde va el dinero en cada caso, y qué espera mientras tanto. Datos inventados. */
class TrasladosTest {
    private val hoy = LocalDate.of(2026, 12, 21)
    private val finance = FinanceModel(Household("h", "Casa"), InMemoryFinance(), today = { hoy })

    private fun Traslado.rutas() = rutas.map { it.de.clave to it.a.clave }

    private suspend fun cuenta(tipo: AccountKind = AccountKind.Checking): Account {
        finance.load()
        return finance.createAccount(AccountDraft("Cuenta", tipo, openingMinor = 100_000))
    }

    private fun apunte(cuenta: Account, importe: Long, dia: LocalDate = hoy, excluido: Boolean = false) =
        finance.traslado(MovementDraft(cuenta.id, null, dia, importe, "Cena", excluded = excluido, id = "m")).rutas()

    @Test
    fun unGastoBajaDelSaldoYUnIngresoSube() = runBlocking {
        val c = cuenta()
        assertEquals(listOf("cuenta:${c.id}" to "movimiento:m", Cifras.PANEL_SALDO to Cifras.PANEL_GASTOS), apunte(c, -3_240))
        assertEquals(listOf("movimiento:m" to "cuenta:${c.id}", Cifras.PANEL_INGRESOS to Cifras.PANEL_SALDO), apunte(c, 12_000))
    }

    @Test
    fun enElPanelSoloViajaLoQueCambiaSusDosCifras() = runBlocking {
        val c = cuenta()
        assertEquals("de otro mes", 1, apunte(c, -3_240, hoy.minusMonths(1)).size)
        assertEquals("excluido", 1, apunte(c, -3_240, excluido = true).size)
        assertEquals("con tarjeta", 1, apunte(cuenta(AccountKind.CreditCard), -3_240).size)
    }

    @Test
    fun deshacerVaAlReves() {
        val ida = trasladoEntreCuentas(10_000, "a", "b")
        assertEquals(listOf("saldo:b" to "saldo:a"), ida.alReves().rutas())
        assertEquals(ida, ida.alReves().alReves())
    }

    @Test
    fun loApuntadoEnUnaMetaNoVuelveANingunaCuenta() {
        val vuelta = trasladoAMeta(10_000, "g").alReves().rutas.first()
        assertEquals("meta:g", vuelta.de.clave)
        assertEquals("se queda debajo de la misma cifra", "meta:g", vuelta.a.clave)
        assertTrue(vuelta.a.debajo)
    }

    private fun junta(empieza: String) =
        CircleProgress(SavingsCircle("j", "h", "Oficina", CircleKind.Rotating, contributionMinor = 5_000, turns = listOf("Iván", "Sara", "Tú"), myTurn = 3, startsOn = empieza), emptyList(), hoy)

    @Test
    fun porTurnosVaAQuienCobraYVuelveATuAporte() {
        val ida = assertNotNullY(trasladoAJunta(5_000, junta("2026-11-01")))
        assertEquals(listOf(LO_ESCRITO to "turno:j:2"), ida.rutas())
        assertEquals(listOf("turno:j:2" to "aporte:j"), ida.alReves().rutas())
        assertNull("aún no ha empezado", trasladoAJunta(5_000, junta("2027-02-01")))
        assertNull("han pasado todos", trasladoAJunta(5_000, junta("2026-01-01")))
    }

    private fun assertNotNullY(t: Traslado?): Traslado {
        assertNotNull(t)
        return t!!
    }

    @Test
    fun unPrestamoLlevaElSignoDeSuLado() {
        val debo = trasladoDePrestamo(Loan("p", "h", LoanDirection.IOwe, "Nora", 6_000, "2026-12-01"))
        assertEquals(-6_000L, debo.importe)
        assertEquals(listOf("prestamo:p" to "prestado:IOwe"), debo.rutas())
    }

    @Test
    fun laCompraSubeYLaVentaBaja() {
        val compra = InvestmentTrade("o", "h", "f", "2026-12-21", TradeSide.Buy, BigDecimal(2), BigDecimal(185))
        assertEquals(listOf("operacion:o" to "valor:f"), trasladoDeOperacion(compra, "EUR")?.rutas())
        assertEquals(listOf("valor:f" to "operacion:o"), trasladoDeOperacion(compra.copy(side = TradeSide.Sell), "EUR")?.rutas())
        assertEquals(37_000L, trasladoDeOperacion(compra, "EUR")?.importe)
        assertNull("la ficha va en euros", trasladoDeOperacion(compra, "USD"))
    }

    // Lo que espera.

    @Test
    fun sinLosDosSitiosALaVistaSoloSeGuarda() = runBlocking {
        val dinero = Dinero(this)
        dinero.pon("saldo:a", Sitio { Rect(0f, 0f, 10f, 10f) })
        val esperaba = dinero.oLleva(trasladoEntreCuentas(10_000, "a", "b")) { dinero.esperanLasCifras }
        assertFalse(esperaba)
        assertTrue(dinero.fichas.isEmpty())
    }

    /** Un reloj de fotogramas, que en las pruebas no hay pantalla. */
    private object Reloj : MonotonicFrameClock {
        private var ahora = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            delay(1)
            ahora += 16_000_000
            return onFrame(ahora)
        }
    }

    private fun Dinero.conSusDosSitios() = apply {
        pon(Cifras.fila("a"), Sitio { Rect(0f, 0f, 10f, 10f) })
        pon(Cifras.fila("b"), Sitio { Rect(0f, 90f, 10f, 100f) })
    }

    @Test
    fun loGuardadoSeSabeYaYLasCifrasEsperanAlDinero() {
        val dinero = runBlocking(Reloj) {
            val dinero = Dinero(this).conSusDosSitios()
            assertEquals(7, dinero.lleva(trasladoEntreCuentas(10_000, "a", "b")) { 7 })
            assertTrue("la ficha sigue en el aire", dinero.esperanLasCifras && dinero.esperaTodo)
            dinero
        }
        assertFalse(dinero.esperaTodo)
        assertTrue(dinero.fichas.isEmpty())
    }

    @Test
    fun siNoSeGuardaElErrorNoEsperaALaFicha() {
        val dinero = runBlocking(Reloj) {
            val dinero = Dinero(this).conSusDosSitios()
            val fallo = resultado { dinero.lleva<Unit>(trasladoEntreCuentas(10_000, "a", "b")) { throw AppError.Network } }
            assertEquals(AppError.Network, fallo.exceptionOrNull())
            assertTrue("la ficha aún tiene que volver", dinero.fichas.isNotEmpty())
            dinero
        }
        assertFalse(dinero.esperaTodo)
        assertTrue(dinero.fichas.isEmpty())
    }

    /** Tras un formulario, si no hay viaje las cifras cambian poco después de llegar la pantalla. */
    @Test
    fun siNoHayViajeLasCifrasNoEsperanMas() = runBlocking(Reloj) {
        val dinero = Dinero(this)
        dinero.suelta(trasladoEntreCuentas(10_000, "a", "b"))
        assertTrue(dinero.esperanLasCifras)
        withTimeout(1_000) { while (dinero.esperanLasCifras) delay(5) }
        assertTrue(dinero.fichas.isEmpty())
    }

    @Test
    fun unViajeNuevoCortaElAnterior() {
        val dinero = runBlocking(Reloj) {
            val dinero = Dinero(this).conSusDosSitios()
            dinero.suelta(trasladoEntreCuentas(10_000, "a", "b"))
            assertTrue(dinero.esperanLasCifras)
            dinero.lleva(trasladoEntreCuentas(10_000, "b", "a")) { delay(300) }
            assertEquals("solo queda la de vuelta", listOf(Cifras.fila("b")), dinero.fichas.map { it.de.clave })
            dinero
        }
        assertFalse(dinero.esperanLasCifras)
    }

    @Test
    fun unaFilaQueSeCierraNoSeLlevaElSitioDeLaNueva() = runBlocking {
        val dinero = Dinero(this)
        val vieja = Sitio { Rect(0f, 0f, 10f, 10f) }
        val nueva = Sitio { Rect(0f, 90f, 10f, 100f) }
        dinero.pon("fila", vieja)
        dinero.pon("fila", nueva)
        dinero.pon("fila", vieja)
        assertEquals("vale la última en llegar", 90f, dinero.donde("fila")?.top)
        dinero.quita("fila", vieja)
        assertEquals(90f, dinero.donde("fila")?.top)
    }

    @Test
    fun conUnaHojaLoDeDebajoEsperaYSiFallaSigue() {
        runBlocking {
            val dinero = Dinero(this)
            assertTrue(dinero.quieta { dinero.esperanLasCifras && dinero.esperaTodo })
            assertFalse(dinero.esperanLasCifras)
            assertThrows(AppError.Network::class.java) { runBlocking { dinero.quieta { throw AppError.Network } } }
            assertFalse(dinero.esperaTodo)
        }
    }

    @Test
    fun elViajeEsDeLoUltimoGuardado() {
        val deshacer = Deshacer()
        deshacer.traslado = trasladoDeRecibo(-6_420)
        assertNull("sin nada que deshacer no se apunta", deshacer.traslado)
        deshacer.ofrece(1) {}
        deshacer.traslado = trasladoDeRecibo(-6_420)
        assertNotNull(deshacer.traslado)
        deshacer.ofrece(2) {}
        assertNull("el siguiente no lo hereda", deshacer.traslado)
    }
}
