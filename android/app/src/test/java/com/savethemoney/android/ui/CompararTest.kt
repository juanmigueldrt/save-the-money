package com.savethemoney.android.ui

import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.ReportKind
import com.savethemoney.android.data.ReportPeriod
import com.savethemoney.android.data.SpendingReport
import com.savethemoney.android.ui.panel.EstadoTarjeta
import com.savethemoney.android.ui.panel.datosComparar
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** Comparar, con el servidor en memoria. El cálculo está en `testdata/vectors/month_comparison.json`. Datos inventados. */
class CompararTest {
    private class Servidor(val real: InMemoryFinance = InMemoryFinance()) : FinanceService by real {
        var sinRed = false
        var lecturas = 0
        override suspend fun movements(householdId: String, from: LocalDate, through: LocalDate) =
            if (sinRed) throw AppError.Network else real.movements(householdId, from, through).also { lecturas++ }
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
        assertEquals("solo hay de este mes", EstadoTarjeta.Vacia, datosComparar(finance))

        gasto(cuenta, LocalDate.of(2026, 11, 20), 400)
        finance.loadComparison()
        val mes = (datosComparar(finance) as EstadoTarjeta.Lista).datos.mes(ReportKind.Expense)
        assertEquals(1000L, mes.total)
        assertEquals(400L, mes.previousTotal)

        // Las mismas cifras que Informes.
        val informe = SpendingReport(finance.tracking.reportMovements, finance.categories, ReportPeriod.ThisMonth.range(hoy))
        assertEquals(informe.total, mes.total)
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
