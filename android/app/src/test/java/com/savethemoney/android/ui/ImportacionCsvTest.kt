package com.savethemoney.android.ui

import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.FinanceService
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.ImportMark
import com.savethemoney.android.data.ImportResult
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.RecurringSeries
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Repetir una importación del banco que falló a medias no apunta nada dos veces, ni con otra cuenta ni al girar el móvil. Datos inventados. */
class ImportacionCsvTest {
    private val hoy = LocalDate.of(2026, 12, 21)
    private val memoria = InMemoryFinance()

    private fun modelo(service: FinanceService) = FinanceModel(Household("h", "Casa"), service, { hoy })

    /** Lo que hace la pantalla: las filas salen con la cuenta elegida en ese momento. */
    private fun filas(e: ImportacionCsv) = listOf(2 to "Netflix", 3 to "Zapatos", 4 to "Pan").map { (linea, concepto) ->
        CsvImportRow(linea, MovementDraft(e.cuenta!!, null, hoy, -1_299, concepto, importHash = "huella-$linea"))
    }

    private suspend fun cuenta(nombre: String, tipo: AccountKind = AccountKind.Checking) = memoria.createAccount(AccountDraft(nombre, tipo), "h").id

    private suspend fun apuntados() = memoria.movements("h", null, 100).map { it.accountId to it.description }

    @Test
    fun siFallaUnPagoFijoElReintentoNoVaAOtraCuenta() = runBlocking {
        val (nomina, otra) = cuenta("Nómina") to cuenta("Otra")
        val (visa, viajes) = cuenta("Visa", AccountKind.CreditCard) to cuenta("Viajes", AccountKind.CreditCard)
        var falla = true
        val model = modelo(
            object : FinanceService by memoria {
                override suspend fun createRecurring(series: RecurringSeries) = if (falla) throw AppError.Network else memoria.createRecurring(series)
            },
        )
        model.load()
        val e = ImportacionCsv(nomina, visa).also { model.importacion = it }
        e.marca(2, ImportMark.Subscription)
        e.marca(3, ImportMark.Card)

        e.importar(model, filas(e))
        assertEquals(AppError.Network.message, e.error)
        assertNull(e.hecho)
        assertFalse(e.enCurso)
        assertTrue(e.empezada)

        e.eligeCuenta(otra)
        e.eligeTarjeta(viajes)
        e.marca(3, ImportMark.None)
        e.marca(4, ImportMark.Card)
        falla = false
        e.importar(model, filas(e))

        assertNull(e.error)
        assertEquals(setOf(nomina to "Netflix", visa to "Zapatos", nomina to "Pan"), apuntados().toSet())
        assertEquals("cada fila una vez", 3, apuntados().size)
        assertEquals(ImportResult(3, 0), e.hecho?.filas)
        assertEquals(listOf("Netflix"), memoria.recurringSeries("h").map { it.name })
    }

    /** Las filas entran, pero la respuesta se pierde: no se sabe, así que tampoco se puede cambiar de cuenta. */
    @Test
    fun siSePierdeLaRespuestaTampocoVaAOtraCuenta() = runBlocking {
        val (nomina, otra) = cuenta("Nómina") to cuenta("Otra")
        var pierde = true
        val model = modelo(
            object : FinanceService by memoria {
                override suspend fun importMovements(drafts: List<MovementDraft>, householdId: String): ImportResult {
                    val r = memoria.importMovements(drafts, householdId)
                    if (pierde) throw AppError.Network
                    return r
                }
            },
        )
        model.load()
        val e = ImportacionCsv(nomina, null).also { model.importacion = it }

        e.importar(model, filas(e))
        e.eligeCuenta(otra)
        pierde = false
        e.importar(model, filas(e))

        assertEquals(3, apuntados().size)
        assertTrue(apuntados().all { it.first == nomina })

        // Con el archivo quitado sí se puede elegir otra.
        e.quitar()
        e.eligeCuenta(otra)
        assertEquals(otra, e.cuenta)
    }

    /** El alta del pago fijo llega al servidor, pero no la respuesta, y mientras tanto se ha girado el móvil. */
    @Test
    fun girarAMitadNoRepiteLosPagosFijos() = runBlocking {
        val nomina = cuenta("Nómina")
        val llega = CompletableDeferred<Unit>()
        val sigue = CompletableDeferred<Unit>()
        var pierde = true
        val model = modelo(
            object : FinanceService by memoria {
                override suspend fun createRecurring(series: RecurringSeries): RecurringSeries {
                    val creada = memoria.createRecurring(series)
                    if (!pierde) return creada
                    llega.complete(Unit)
                    sigue.await()
                    throw AppError.Network
                }
            },
        )
        model.load()
        val antes = ImportacionCsv(nomina, null).also { model.importacion = it }
        antes.marca(2, ImportMark.Recurring)

        val pantalla = launch { antes.importar(model, filas(antes)) }
        llega.await()
        pantalla.cancelAndJoin()
        // La pantalla nueva sigue con lo que guarda el modelo.
        val e = model.importacion!!
        assertTrue("sigue en marcha", e.enCurso)
        sigue.complete(Unit)
        escrituras.children.toList().forEach { it.join() }
        assertFalse(e.enCurso)
        assertEquals("el fallo se ve en la pantalla nueva", AppError.Network.message, e.error)

        pierde = false
        e.importar(model, filas(e))

        assertNotNull(e.hecho)
        assertEquals(3, apuntados().size)
        assertEquals("un solo pago fijo", listOf("Netflix"), memoria.recurringSeries("h").map { it.name })
    }

    @Test
    fun siSeHaSalidoDeLaPantallaElFalloSeVeFuera() = runBlocking {
        val nomina = cuenta("Nómina")
        val model = modelo(
            object : FinanceService by memoria {
                override suspend fun importMovements(drafts: List<MovementDraft>, householdId: String): ImportResult = throw AppError.Network
            },
        )
        model.load()
        val e = ImportacionCsv(nomina, null)

        e.importar(model, filas(e))

        assertEquals(AppError.Network.message, model.error)
    }
}
