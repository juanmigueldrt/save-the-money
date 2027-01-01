package com.savethemoney.android.ui

import com.savethemoney.android.data.AiRequest
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.CsvRowReview
import com.savethemoney.android.data.EleccionIa
import com.savethemoney.android.data.ImportPaymentKind
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurrenceUnit
import com.savethemoney.android.data.RespuestaHttp
import com.savethemoney.android.data.TransporteIa
import com.savethemoney.android.data.TransporteServidor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator

/**
 * Lo que la persona cambia a mano en una propuesta a medias se queda al reintentar, con las dos claves: un pago quitado no
 * vuelve (y sus filas se importan como movimientos normales), uno quitado y recuperado con «Deshacer» sigue, y lo marcado o
 * cambiado sigue como lo dejó. También si se para el reintento o se quita mientras la IA piensa. «Deshacer todo» y otro
 * texto empiezan de cero. En Android no se cambian a mano el nombre ni el importe de un pago: salen de sus filas. Servidor
 * y Anthropic simulados, sin clave real; datos inventados.
 */
class QuitarYReintentarTest {
    private val clave = "sk-ant-api03-clave-inventada-de-prueba-k7Qm"
    private val dia = LocalDate.of(2026, 12, 17)
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val conAcceso = "{\"autorizada\":true,\"activa\":true,\"es_dueno\":false,\"tope_centimos\":2000,\"gastado_centimos\":880,\"queda_centimos\":1120,\"limita\":\"persona\",\"mes\":\"2026-12\",\"renueva\":\"2027-01-01T00:00:00Z\"}"
    private val pedido = "Marca mis suscripciones"
    private val anual = Recurrence(1, RecurrenceUnit.Year)

    /** Netflix (1 y 2) y Disney (3 y 4) van en la primera tanda; Spotify (151 y 152), en la segunda. */
    private val netflix = setOf(1, 2)
    private val disney = setOf(3, 4)
    private val spotify = setOf(151, 152)
    private val suscripcion = netflix + disney + spotify

    private val filas = (1..152).map { l ->
        val (fecha, concepto) = when (l) {
            1 -> dia.minusMonths(1) to "NETFLIX.COM 17/11"
            2 -> dia to "NETFLIX.COM 17/12"
            3 -> dia.minusMonths(1) to "DISNEY PLUS 09/11"
            4 -> dia to "DISNEY PLUS 09/12"
            151 -> dia.minusMonths(1) to "SPOTIFY 05/11"
            152 -> dia to "SPOTIFY 05/12"
            else -> dia.minusDays(l.toLong() % 28) to "Compra $l"
        }
        CsvImportRow(l, MovementDraft("cuenta", null, fecha, if (l in suscripcion) -1_299 else -(1_000L + l), concepto, importHash = "h$l"))
    }

    private enum class Clave { Compartida, Propia }

    /** Las puertas de la prueba en marcha: se sueltan siempre al acabar, también si falla. */
    private val puertas: MutableList<CompletableDeferred<Unit>> = java.util.Collections.synchronizedList(mutableListOf())

    private fun puerta() = CompletableDeferred<Unit>().also { puertas += it }

    private fun conLasDos(prueba: suspend CoroutineScope.(Clave) -> Unit) = runBlocking {
        for (c in Clave.entries) {
            try {
                prueba(c)
            } finally {
                puertas.toList().forEach { it.complete(Unit) }
                puertas.clear()
                coroutineContext.cancelChildren()
            }
        }
    }

    /**
     * La IA de mentira: marca las suscripciones de cada tanda. La segunda llamada no responde (a medias); las demás, bien.
     * Con [espera], la tercera (el reintento) no contesta hasta que se abre.
     */
    private inner class Ia(val c: Clave, val espera: CompletableDeferred<Unit>? = null) {
        val llamadas: MutableList<List<Int>> = java.util.Collections.synchronizedList(mutableListOf())
        private val total = AtomicInteger(0)
        val enElReintento = CompletableDeferred<Unit>()

        private suspend fun llama(lineas: List<Int>): RespuestaHttp {
            llamadas += lineas
            val n = total.incrementAndGet()
            if (n == 3) {
                enElReintento.complete(Unit)
                espera?.await()
            }
            val f = lineas.filter { it in suscripcion }.joinToString(",") { "{\"fila\":$it,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" }
            return when {
                n == 2 && c == Clave.Compartida -> RespuestaHttp(503, "")
                n == 2 -> RespuestaHttp(529, "")
                c == Clave.Compartida -> RespuestaHttp(200, "{\"entendida\":true,\"filas\":[$f],\"descartadas\":0,\"queda_centimos\":1120}")
                else -> {
                    val json = "{\"entendida\":true,\"filas\":[$f]}"
                    RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(json)}}]}")
                }
            }
        }

        private val servidor = object : TransporteServidor {
            override suspend fun rpc(nombre: String, argumentos: JsonObject) = RespuestaHttp(200, conAcceso)
            override suspend fun importar(cuerpo: String) =
                llama(Json.parseToJsonElement(cuerpo).jsonObject["filas"]!!.jsonArray.map { it.jsonObject["fila"]!!.jsonPrimitive.content.toInt() })
            override suspend fun renuevaSesion() = true
        }

        private val anthropic = TransporteIa { _, cuerpo ->
            val l = Regex("""\\"fila\\":(\d+)""").findAll(cuerpo).map { it.groupValues[1].toInt() }.toList()
            // Sin filas es la comprobación de la clave: la acepta y no cuenta.
            if (l.isEmpty()) RespuestaHttp(200, "{}") else llama(l)
        }

        suspend fun modelo(): IaModel {
            val ia = IaModel(ClaveIa(AlmacenEnMemoria()) { aes }, anthropic, servidor, AlmacenEnMemoria()) { dia }
            ia.cuenta = "cuenta-a"
            if (c == Clave.Propia) {
                assertEquals(null, ia.comprueba(clave).second)
                ia.cambiaPermiso(true)
            }
            ia.cargaEstado()
            if (c == Clave.Propia) ia.elige(EleccionIa.Propia) else ia.cambiaPermisoServidor(true)
            return ia
        }
    }

    private suspend fun PeticionIa.pideTodo(ia: IaModel, loQueFalta: Boolean = false) =
        pide(ia, filas, "EUR", emptyList(), loQueFalta = loQueFalta) { emptySet() }

    /** A medias: Netflix y Disney propuestos, Spotify sin mirar. */
    private suspend fun aMedias(ia: Ia): Pair<IaModel, PeticionIa> {
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }
        pet.pideTodo(modelo)
        assertTrue("${ia.c}: a medias", pet.estado is EstadoIa.Parcial)
        assertEquals(netflix + disney, pet.propuesta!!.lineas)
        return modelo to pet
    }

    private fun PeticionIa.idDe(lineas: Set<Int>) = propuesta!!.pagos.single { it.lineas.toSet() == lineas }.id

    private fun PeticionIa.pagoDe(lineas: Set<Int>) = propuesta?.pagos?.singleOrNull { it.lineas.toSet() == lineas }

    /** Un pago quitado no crea nada al importar: sus filas van como movimientos normales. */
    private fun PeticionIa.seImportanComoMovimientos(lineas: Set<Int>, caso: String) {
        val alImportar = propuesta!!.pagosAlImportar(filas)
        assertTrue("$caso: sus filas no crean ningún pago", lineas.none { it in alImportar })
        assertTrue("$caso: y no están en ningún pago", lineas.none { it in propuesta!!.lineas })
    }

    /** Reintenta con [espera] cerrada y, con la IA pensando, hace [mientras]. Luego abre y espera a que acabe. */
    private suspend fun CoroutineScope.reintentaY(ia: Ia, espera: CompletableDeferred<Unit>, modelo: IaModel, pet: PeticionIa, mientras: () -> Unit) {
        val reintento = launch(Dispatchers.Default) { pet.pideTodo(modelo, loQueFalta = true) }
        withTimeout(5_000) { ia.enElReintento.await() }
        mientras()
        espera.complete(Unit)
        withTimeout(5_000) {
            reintento.join()
            while (pet.pensando) yield()
        }
    }

    // ---- 1. Quitar y reintentar: el quitado no vuelve ----

    @Test
    fun unPagoQuitadoNoVuelveAlReintentar() = conLasDos { c ->
        val ia = Ia(c)
        val (modelo, pet) = aMedias(ia)
        pet.quita(pet.idDe(netflix), CsvRowReview())

        pet.pideTodo(modelo, loQueFalta = true)

        assertEquals("$c: solo lo que faltaba", spotify.toList(), ia.llamadas[2])
        assertEquals("$c: Netflix no vuelve", disney + spotify, pet.propuesta!!.lineas)
        pet.seImportanComoMovimientos(netflix, "$c")
    }

    // ---- 2. Quitar, «Deshacer» y reintentar: el recuperado sigue ----

    @Test
    fun unPagoRecuperadoConDeshacerSigueAlReintentar() = conLasDos { c ->
        val ia = Ia(c)
        val (modelo, pet) = aMedias(ia)
        val revision = pet.quita(pet.idDe(netflix), CsvRowReview())
        pet.deshazQuitar(revision, emptySet(), filas)

        pet.pideTodo(modelo, loQueFalta = true)

        assertEquals("$c: Netflix sigue", suscripcion, pet.propuesta!!.lineas)
        assertTrue("$c: y crea su pago", netflix.max() in pet.propuesta!!.pagosAlImportar(filas))
    }

    // ---- 3. Lo mismo al parar el reintento y al quitar mientras piensa ----

    @Test
    fun pararElReintentoTrasQuitarNoDevuelveElQuitado() = conLasDos { c ->
        val espera = puerta()
        val ia = Ia(c, espera)
        val (modelo, pet) = aMedias(ia)
        pet.quita(pet.idDe(netflix), CsvRowReview())

        reintentaY(ia, espera, modelo, pet) { pet.cancela() }

        assertEquals("$c: Netflix no vuelve", disney, pet.propuesta!!.lineas)
        pet.seImportanComoMovimientos(netflix, "$c")
    }

    @Test
    fun pararElReintentoTrasDeshacerMantieneElRecuperado() = conLasDos { c ->
        val espera = puerta()
        val ia = Ia(c, espera)
        val (modelo, pet) = aMedias(ia)
        val revision = pet.quita(pet.idDe(netflix), CsvRowReview())
        pet.deshazQuitar(revision, emptySet(), filas)

        reintentaY(ia, espera, modelo, pet) { pet.cancela() }

        assertEquals("$c: Netflix sigue", netflix + disney, pet.propuesta!!.lineas)
    }

    /** Mientras reintenta sigue a la vista la propuesta a medias, con «Quitar» en cada pago. */
    @Test
    fun quitarMientrasPiensaNoDevuelveElQuitado() = conLasDos { c ->
        val espera = puerta()
        val ia = Ia(c, espera)
        val (modelo, pet) = aMedias(ia)

        reintentaY(ia, espera, modelo, pet) { pet.quita(pet.idDe(netflix), CsvRowReview()) }

        assertEquals("$c: Netflix no vuelve", disney + spotify, pet.propuesta!!.lineas)
        pet.seImportanComoMovimientos(netflix, "$c")
    }

    @Test
    fun quitarYDeshacerMientrasPiensaMantieneElRecuperado() = conLasDos { c ->
        val espera = puerta()
        val ia = Ia(c, espera)
        val (modelo, pet) = aMedias(ia)

        reintentaY(ia, espera, modelo, pet) {
            val revision = pet.quita(pet.idDe(netflix), CsvRowReview())
            pet.deshazQuitar(revision, emptySet(), filas)
        }

        assertEquals("$c: Netflix sigue", suscripcion, pet.propuesta!!.lineas)
    }

    // ---- 4. Los demás cambios a mano tampoco se pierden ----

    /** Desmarcar uno, cambiarle el tipo y cada cuánto a otro: al reintentar (y al parar el reintento) siguen así. */
    @Test
    fun loCambiadoAManoSigueAlReintentarYAlParar() = conLasDos { c ->
        for (parar in listOf(false, true)) {
            val espera = puerta()
            val ia = Ia(c, espera)
            val (modelo, pet) = aMedias(ia)
            val caso = "$c, ${if (parar) "parando" else "reintentando"}"
            pet.cambia(pet.idDe(disney)) { it.copy(marcado = false, tuyo = true) }
            pet.cambia(pet.idDe(netflix)) { it.conFrecuencia(anual).conTipo(ImportPaymentKind.Tax) }

            reintentaY(ia, espera, modelo, pet) { if (parar) pet.cancela() }

            val d = pet.pagoDe(disney)!!
            val n = pet.pagoDe(netflix)!!
            assertFalse("$caso: Disney sigue desmarcado", d.marcado)
            assertEquals("$caso: Netflix sigue anual", anual, n.frecuencia)
            assertEquals("$caso: y como impuesto", ImportPaymentKind.Tax, n.tipo)
            assertEquals(caso, if (parar) netflix + disney else suscripcion, pet.propuesta!!.lineas)
        }
    }

    // ---- «Deshacer todo» y otro texto empiezan de cero ----

    @Test
    fun deshacerTodoYOtroTextoEmpiezanDeCero() = conLasDos { c ->
        for (deshaciendo in listOf(true, false)) {
            val ia = Ia(c)
            val (modelo, pet) = aMedias(ia)
            val caso = "$c, ${if (deshaciendo) "«Deshacer todo»" else "otro texto"}"
            pet.quita(pet.idDe(netflix), CsvRowReview())
            if (deshaciendo) pet.deshazTodo(CsvRowReview()) else pet.texto = "Marca mis suscripciones de streaming"

            pet.pideTodo(modelo, loQueFalta = deshaciendo)

            assertTrue("$caso: se manda todo otra vez", ia.llamadas.drop(2).flatten().containsAll(netflix))
            assertEquals("$caso: Netflix vuelve a proponerse", suscripcion, pet.propuesta!!.lineas)
        }
    }
}
