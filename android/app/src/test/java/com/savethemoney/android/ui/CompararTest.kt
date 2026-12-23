package com.savethemoney.android.ui

import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.BudgetCategory
import com.savethemoney.android.data.CategoryKind
import com.savethemoney.android.data.ComparisonData
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.Movement
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.ReportPeriod
import com.savethemoney.android.data.SpendingReport
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.datosComparar
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Comparar, con el servidor en memoria. El cálculo está en `testdata/vectors/comparison.json`. Datos inventados. */
class CompararTest {
    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var sinRed = false
        var puerta: CompletableDeferred<Unit>? = null
        var lecturas = 0
        override suspend fun movements(householdId: String, from: LocalDate, through: LocalDate): List<Movement> {
            puerta?.await()
            return if (sinRed) throw AppError.Network else real.movements(householdId, from, through).also { lecturas++ }
        }
    }

    private val hoy = LocalDate.of(2026, 12, 21)
    private val servidor = Servidor()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { hoy })

    private suspend fun gasto(cuenta: String, dia: LocalDate, minor: Long) = finance.add(MovementDraft(cuenta, null, dia, -minor, "Compra"))

    @Test
    fun distingueCargarFallarVacioYLista() = runBlocking {
        val cuenta = servidor.real.createAccount(AccountDraft("Cuenta"), "h").id
        finance.load()
        assertEquals("aún no se ha pedido", EstadoTarjeta.Cargando, datosComparar(finance))
        servidor.sinRed = true
        finance.loadComparison()
        assertEquals(EstadoTarjeta.Error, datosComparar(finance))

        servidor.sinRed = false
        gasto(cuenta, hoy, 1000)
        finance.loadComparison()
        assertEquals("no llega a un mes de datos", EstadoTarjeta.Vacia, datosComparar(finance))

        gasto(cuenta, LocalDate.of(2026, 11, 1), 400)
        finance.loadComparison()
        val mes = (datosComparar(finance) as EstadoTarjeta.Lista).datos.expense
        assertEquals(1000L, mes.total)
        assertEquals(400L, mes.previousTotal)

        // Las mismas cifras que Informes.
        val informe = SpendingReport(finance.tracking.reportMovements, finance.categories, ReportPeriod.ThisMonth.range(hoy))
        assertEquals(informe.total, mes.total)
    }

    /** Patrimonio, el score e Informes tienen su propio error: ni tapan el de Comparar ni se lo ponen. */
    @Test
    fun elErrorDeOtraCargaNoEsElSuyo() = runBlocking {
        servidor.real.createAccount(AccountDraft("Cuenta"), "h")
        finance.load()
        servidor.sinRed = true
        finance.loadComparison()
        finance.tracking.loadScores()
        assertNull("la otra carga ha ido bien", finance.tracking.error)
        assertEquals("sigue sin llegar", EstadoTarjeta.Error, datosComparar(finance))

        val puerta = CompletableDeferred<Unit>()
        servidor.puerta = puerta
        servidor.sinRed = false
        val lectura = launch(start = CoroutineStart.UNDISPATCHED) { finance.loadComparison() }
        assertEquals("se está leyendo otra vez", EstadoTarjeta.Cargando, datosComparar(finance))
        puerta.complete(Unit)
        lectura.join()
        assertEquals(EstadoTarjeta.Vacia, datosComparar(finance))

        servidor.puerta = null
        servidor.sinRed = true
        finance.tracking.loadReports()
        assertEquals(AppError.Network.message, finance.tracking.error)
        assertNull("Informes no ha podido leer, Comparar sí", finance.tracking.comparisonError)
    }

    /** Informes lee dos años: si hay algo más antiguo, los datos no empiezan en el primero que llega. */
    @Test
    fun preguntaSiHayAlgoMasAntiguo() = runBlocking {
        val cuenta = servidor.real.createAccount(AccountDraft("Cuenta"), "h").id
        finance.load()
        gasto(cuenta, hoy, 1000)
        gasto(cuenta, LocalDate.of(2015, 3, 1), 400)
        finance.loadComparison()
        assertEquals(1, finance.tracking.reportMovements.size)
        val c = (datosComparar(finance) as EstadoTarjeta.Lista).datos
        assertEquals(ComparisonData.Full, c.data)
        assertEquals(0L, c.expense.previousTotal)
    }

    /** Una transferencia antigua no es un dato: si contara, se compararía con un cero que no es de verdad. */
    @Test
    fun loMasAntiguoNoCuentaSiEsUnaTransferencia() = runBlocking {
        val cuenta = servidor.real.createAccount(AccountDraft("Cuenta"), "h").id
        servidor.real.createCategory(BudgetCategory("traspaso", "h", "Entre cuentas", CategoryKind.Transfer))
        servidor.real.createCategory(BudgetCategory("comida", "h", "Comida de prueba"))
        finance.load()
        gasto(cuenta, hoy, 1000)
        val antiguo = LocalDate.of(2015, 3, 1)
        finance.add(MovementDraft(cuenta, "traspaso", antiguo, -400, "Traspaso"))
        finance.loadComparison()
        assertEquals("solo hay una transferencia", EstadoTarjeta.Vacia, datosComparar(finance))

        finance.add(MovementDraft(cuenta, "comida", antiguo, -400, "Compra"))
        finance.loadComparison()
        assertEquals(ComparisonData.Full, (datosComparar(finance) as EstadoTarjeta.Lista).datos.data)
    }

    /** El panel y «Más» la piden al abrirse: sin cambios no se vuelve a leer. */
    @Test
    fun soloSeVuelveALeerSiAlgoCambia() = runBlocking {
        val cuenta = servidor.real.createAccount(AccountDraft("Cuenta"), "h").id
        finance.load()
        finance.loadComparison()
        val antes = servidor.lecturas
        finance.loadComparison()
        assertEquals(antes, servidor.lecturas)
        gasto(cuenta, hoy, 1000)
        finance.loadComparison()
        assertEquals(1, finance.tracking.reportMovements.size)
    }
}
