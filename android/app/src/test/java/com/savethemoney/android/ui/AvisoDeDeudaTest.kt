package com.savethemoney.android.ui

import com.savethemoney.android.data.AccountDraft
import com.savethemoney.android.data.AccountKind
import com.savethemoney.android.data.AmountExpression
import com.savethemoney.android.data.DebtWithoutMinus
import com.savethemoney.android.data.Household
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** El aviso de una deuda escrita sin el menos, fila a fila de la tabla de ORC-502. Datos inventados. */
class AvisoDeDeudaTest {
    private fun aviso(campo: CampoDeSaldo, escrito: String, tipo: AccountKind = AccountKind.CreditCard) = avisoDeDeuda(campo, tipo, escrito, DeStringsXml)

    private fun String.normal() = replace('\u00A0', ' ')

    private fun titulo(campo: CampoDeSaldo, escrito: String, tipo: AccountKind = AccountKind.CreditCard) = aviso(campo, escrito, tipo)?.titulo?.normal()

    private val sinAviso = listOf("−300", "-300", "300−", "0", "")

    @Test
    fun laReglaSigueLosCasosCompartidos() {
        val casos = Json.parseToJsonElement(File("../../testdata/vectors/debt_without_minus.json").readText()).jsonObject.getValue("cases").jsonArray
        assertTrue(casos.isNotEmpty())
        casos.map { it.jsonObject }.forEach { caso ->
            fun dato(clave: String) = caso.getValue(clave).jsonPrimitive
            val nombre = dato("name").content
            val tipo = Json.decodeFromString<AccountKind>("\"${dato("kind").content}\"")
            val aFavor = DebtWithoutMinus.inFavor(tipo, dato("text").content)
            assertEquals(nombre, dato("inFavor").longOrNull, aFavor)
            assertEquals(nombre, dato("withMinus").contentOrNull, aFavor?.let(DebtWithoutMinus::withMinus))
            if (aFavor != null) assertEquals("$nombre: se puede guardar", -aFavor, Money.entered(DebtWithoutMinus.withMinus(aFavor)))
        }
    }

    @Test
    fun enUnaTarjetaOUnPrestamoDiceElImporte() {
        for (tipo in listOf(AccountKind.CreditCard, AccountKind.Loan)) {
            assertEquals("Así empiezas con 300,00 € a tu favor", titulo(CampoDeSaldo.Inicial, "300", tipo))
            assertEquals("Así queda con 1.900,00 € a tu favor", titulo(CampoDeSaldo.Real, "1.900", tipo))
        }
        assertEquals("Si es lo que debías, ponle un menos delante.", aviso(CampoDeSaldo.Inicial, "300")?.detalle)
        assertEquals("Si es lo que debes, ponle un menos delante.", aviso(CampoDeSaldo.Real, "300")?.detalle)
        assertEquals("Ponerle el menos", aviso(CampoDeSaldo.Real, "300")?.accion)
    }

    @Test
    fun escritoComoCuentaDiceElResultado() {
        assertEquals("Así empiezas con 300,00 € a tu favor", titulo(CampoDeSaldo.Inicial, "100+200"))
        assertEquals("Así queda con 300,00 € a tu favor", titulo(CampoDeSaldo.Real, "100+200"))
    }

    @Test
    fun conElMenosConCeroOVacioNoAvisa() = CampoDeSaldo.entries.forEach { campo -> sinAviso.forEach { assertNull("$campo «$it»", aviso(campo, it)) } }

    @Test
    fun loQueNoEsUnImporteNoAvisa() = listOf("3,0,0", "100+", "abc").forEach {
        assertNull("no vale, y el error de siempre sale al guardar", Money.entered(it))
        CampoDeSaldo.entries.forEach { campo -> assertNull(aviso(campo, it)) }
    }

    @Test
    fun enLosDemasTiposNuncaAvisa() = AccountKind.entries.filterNot { it == AccountKind.CreditCard || it == AccountKind.Loan }.forEach { tipo ->
        CampoDeSaldo.entries.forEach { assertNull("$tipo", aviso(it, "300", tipo)) }
    }

    @Test
    fun alCambiarElTipoSaleYSeQuita() {
        assertNull(aviso(CampoDeSaldo.Inicial, "300", AccountKind.Checking))
        assertNotNull(aviso(CampoDeSaldo.Inicial, "300", AccountKind.CreditCard))
        assertNull(aviso(CampoDeSaldo.Inicial, "300", AccountKind.Checking))
    }

    @Test
    fun alEditarUnaQueEmpezoAFavorSaleAlAbrirYSalirNoPregunta() {
        // Lo que Pantalla09 pone en el campo al abrir.
        val saldo = Money.input(30_000)
        assertEquals("Así empiezas con 300,00 € a tu favor", titulo(CampoDeSaldo.Inicial, saldo))
        val alAbrir = foto(listOf("Visa", AccountKind.CreditCard, saldo, false, true))
        val cambios = Cambios().apply { mira(alAbrir, alAbrir, null) }
        assertFalse(cambios.hay)
        cambios.mira(alAbrir, foto(listOf("Visa", AccountKind.CreditCard, aviso(CampoDeSaldo.Inicial, saldo)!!.pone, false, true)), null)
        assertTrue("«Ponerle el menos» sí es un cambio", cambios.hay)
    }

    private val hoy = LocalDate.of(2026, 12, 21)
    private val servidor = InMemoryFinance()
    private val finance = FinanceModel(Household("h", "Casa"), servidor, today = { hoy })

    private suspend fun tarjetaCon(saldo: Long) = servidor.createAccount(AccountDraft("Visa", AccountKind.CreditCard, saldo), "h").also { finance.load() }

    /** Guarda [escrito] en «Actualizar saldo» y devuelve el ajuste que se apunta. */
    private suspend fun ajusteCon(saldo: Long, escrito: String): Long {
        finance.adjustBalance(tarjetaCon(saldo), Money.entered(escrito)!!, "ajuste")
        return finance.recent.single().amountMinor
    }

    @Test
    fun laQueYaEstaAFavorTambienAvisa() = runBlocking {
        val visa = tarjetaCon(5_000)
        assertEquals(5_000L, finance.balance(visa))
        assertEquals("Así queda con 50,00 € a tu favor", avisoDeDeuda(CampoDeSaldo.Real, visa.kind, "50", DeStringsXml)?.titulo?.normal())
    }

    @Test
    fun ponerleElMenosRecalculaElAjuste() = runBlocking {
        val conMenos = aviso(CampoDeSaldo.Real, "1.900")!!.pone
        assertEquals("−1.900,00", conMenos)
        assertNull("el aviso se va", aviso(CampoDeSaldo.Real, conMenos))
        assertEquals(10_000L, ajusteCon(-200_000, conMenos))
    }

    @Test
    fun conElAvisoPuestoSeGuardaLoEscrito() = runBlocking {
        assertNotNull(aviso(CampoDeSaldo.Real, "1.900"))
        assertEquals(390_000L, ajusteCon(-200_000, "1.900"))
    }

    @Test
    fun conLosImportesOcultosDiceElQueSeEscribe() {
        val antes = Money.display
        try {
            Money.display = Money.Display(hidesAmounts = true, roundsToUnits = true)
            assertEquals("Así queda con 1.900,50 € a tu favor", titulo(CampoDeSaldo.Real, "1900,50"))
            assertEquals("−1.900,50", aviso(CampoDeSaldo.Real, "1900,50")?.pone)
            assertTrue("«Saldo en la app» y «Ajuste» siguen tapados", Money.HIDDEN in Money.format(-200_000))
        } finally {
            Money.display = antes
        }
    }

    @Test
    fun unImporteConElMenosDetrasNoEsUnaCuentaSinAcabar() {
        listOf("300−", "300-", "(300)", "−1.900,00").forEach { assertFalse(it, AmountExpression.showsResult(it)) }
        listOf("100+200", "100+", "300−50").forEach { assertTrue(it, AmountExpression.showsResult(it)) }
    }

    /** Escribe como la pantalla: cada cambio cancela la lectura anterior y empieza otra. */
    private class Escritor(private val scope: CoroutineScope, alAbrir: String? = null) {
        val leidos = Channel<String>(Channel.UNLIMITED)
        private val lectura = LecturaDelAviso(alAbrir)
        private var espera: Job? = null

        suspend fun escribe(aviso: String?): Job {
            espera?.cancel()
            return scope.launch { lectura.mira(aviso) { leidos.trySend(it) } }.also {
                espera = it
                yield()
            }
        }
    }

    @Test
    fun talkBackLoLeeUnaVezAlDejarDeEscribir() = runBlocking {
        val campo = Escritor(this)
        listOf("3", "30").forEach { campo.escribe(aviso(CampoDeSaldo.Real, it)?.leido) }
        val ultima = System.nanoTime()
        campo.escribe(aviso(CampoDeSaldo.Real, "300")?.leido)
        val leido = withTimeout(10_000) { campo.leidos.receive() }
        assertEquals("Así queda con 300,00 € a tu favor. Si es lo que debes, ponle un menos delante.", leido.normal())
        assertTrue("antes de un segundo", System.nanoTime() - ultima >= 990_000_000)
        // El mismo importe escrito de otra forma: se espera a que acabe de mirarlo, no un rato.
        campo.escribe(aviso(CampoDeSaldo.Real, "300,00")?.leido).join()
        assertTrue("leído otra vez", campo.leidos.tryReceive().isFailure)
    }

    @Test
    fun talkBackNoLoLeeSiSeQuitaAntesYSiVuelveLoLeeOtraVez() = runBlocking {
        val campo = Escritor(this)
        val texto = aviso(CampoDeSaldo.Inicial, "300")!!.leido
        val primera = campo.escribe(texto)
        campo.escribe(null).join()
        primera.join()
        assertTrue(campo.leidos.tryReceive().isFailure)
        campo.escribe(texto).join()
        campo.escribe(null).join()
        campo.escribe(texto).join()
        assertEquals(texto, campo.leidos.tryReceive().getOrNull())
        assertEquals(texto, campo.leidos.tryReceive().getOrNull())
        assertTrue(campo.leidos.tryReceive().isFailure)
    }

    @Test
    fun loQueYaEstabaAlAbrirNoInterrumpe() = runBlocking {
        val texto = aviso(CampoDeSaldo.Inicial, "300,00")!!.leido
        val campo = Escritor(this, alAbrir = texto)
        campo.escribe(texto).join()
        assertTrue(campo.leidos.tryReceive().isFailure)
    }
}
