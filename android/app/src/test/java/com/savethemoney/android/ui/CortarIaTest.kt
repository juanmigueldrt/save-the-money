package com.savethemoney.android.ui

import com.savethemoney.android.data.AiFailure
import com.savethemoney.android.data.AiRequest
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.CodigoIa
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.CsvRowReview
import com.savethemoney.android.data.EleccionIa
import com.savethemoney.android.data.ErrorIa
import com.savethemoney.android.data.FalloIa
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.RespuestaHttp
import com.savethemoney.android.data.TransporteIa
import com.savethemoney.android.data.TransporteServidor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator

/**
 * Cortar lo que piensa la IA (revisión de iPhone y Mac al PR 235, ORC-550), regla a regla y con las dos claves: «Parar» a
 * mitad corta y conserva lo mirado; «Deshacer todo» corta y lo descarta todo; nunca hay dos peticiones a la vez; manda el
 * fallo que impide seguir; «Reintentar» usa el texto con el que se pidió. Cada prueba cuenta las llamadas. Servidor y
 * Anthropic simulados, sin clave real; datos inventados.
 */
class CortarIaTest {
    private val clave = "sk-ant-api03-clave-inventada-de-prueba-k7Qm"
    private val dia = LocalDate.of(2026, 12, 17)
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val conAcceso = "{\"autorizada\":true,\"activa\":true,\"es_dueno\":false,\"tope_centimos\":2000,\"gastado_centimos\":880,\"queda_centimos\":1120,\"limita\":\"persona\",\"mes\":\"2026-12\",\"renueva\":\"2027-01-01T00:00:00Z\"}"
    private val pedido = "Marca mis suscripciones"

    /** Netflix (1 y 2) va en la primera tanda de 150; Spotify (151 y 152), en la segunda ([AiRequest.chunks]). */
    private val suscripcion = setOf(1, 2, 151, 152)

    private fun filas(n: Int = 152) = (1..n).map { l ->
        val (fecha, concepto) = when (l) {
            1 -> dia.minusMonths(1) to "NETFLIX.COM 17/11"
            2 -> dia to "NETFLIX.COM 17/12"
            151 -> dia.minusMonths(1) to "SPOTIFY 05/11"
            152 -> dia to "SPOTIFY 05/12"
            else -> dia.minusDays(l.toLong() % 28) to "Compra $l"
        }
        CsvImportRow(l, MovementDraft("cuenta", null, fecha, if (l in suscripcion) -1_299 else -(1_000L + l), concepto, importHash = "h$l"))
    }

    private enum class Clave { Compartida, Propia }

    /** Lo que contesta una llamada. [Impide]: límite (compartida) o tope de gasto (propia), que no deja seguir. */
    private enum class Dice { Bien, Ilegible, Cae, Impide }

    private class Llamada(val filas: List<Int>, val cuerpo: String)

    /**
     * La IA de mentira por [clave]: [contesta] dice qué responde la llamada n (desde 1) y puede quedarse esperando. Apunta
     * cada llamada y cuántas ha habido a la vez como mucho.
     */
    private inner class Ia(val clave: Clave, val contesta: suspend (Int) -> Dice) {
        val llamadas: MutableList<Llamada> = java.util.Collections.synchronizedList(mutableListOf())
        private val aLaVez = AtomicInteger(0)
        val maximo = AtomicInteger(0)

        private suspend fun llama(cuerpo: String, lineas: List<Int>): RespuestaHttp {
            val n = synchronized(llamadas) {
                llamadas += Llamada(lineas, cuerpo)
                llamadas.size
            }
            maximo.accumulateAndGet(aLaVez.incrementAndGet(), ::maxOf)
            try {
                return responde(contesta(n), lineas)
            } finally {
                aLaVez.decrementAndGet()
            }
        }

        private fun responde(d: Dice, lineas: List<Int>): RespuestaHttp {
            val f = lineas.filter { it in suscripcion }.joinToString(",") { "{\"fila\":$it,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" }
            return when (clave) {
                Clave.Compartida -> when (d) {
                    Dice.Bien -> RespuestaHttp(200, "{\"entendida\":true,\"filas\":[$f],\"descartadas\":0,\"queda_centimos\":1120}")
                    Dice.Ilegible -> RespuestaHttp(200, "esto no es JSON")
                    Dice.Cae -> RespuestaHttp(503, "")
                    Dice.Impide -> RespuestaHttp(402, "{\"error\":{\"codigo\":\"limite_persona\",\"queda_centimos\":0}}")
                }
                Clave.Propia -> when (d) {
                    Dice.Bien -> {
                        val json = "{\"entendida\":true,\"filas\":[$f]}"
                        RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(json)}}]}")
                    }
                    Dice.Ilegible -> RespuestaHttp(200, "{}")
                    Dice.Cae -> RespuestaHttp(529, "")
                    Dice.Impide -> RespuestaHttp(429, "{\"error\":{\"details\":{\"error_code\":\"enforced_spend_limit_reached\"}}}")
                }
            }
        }

        private val servidor = object : TransporteServidor {
            override suspend fun rpc(nombre: String, argumentos: JsonObject) = RespuestaHttp(200, conAcceso)
            override suspend fun importar(cuerpo: String) =
                llama(cuerpo, Json.parseToJsonElement(cuerpo).jsonObject["filas"]!!.jsonArray.map { it.jsonObject["fila"]!!.jsonPrimitive.content.toInt() })
            override suspend fun renuevaSesion() = true
        }

        private val anthropic = TransporteIa { _, cuerpo ->
            val l = Regex("""\\"fila\\":(\d+)""").findAll(cuerpo).map { it.groupValues[1].toInt() }.toList()
            // Sin filas es la comprobación de la clave: la acepta y no cuenta.
            if (l.isEmpty()) RespuestaHttp(200, "{}") else llama(cuerpo, l)
        }

        suspend fun modelo(): IaModel {
            val ia = IaModel(ClaveIa(AlmacenEnMemoria()) { aes }, anthropic, servidor, AlmacenEnMemoria()) { dia }
            ia.cuenta = "cuenta-a"
            if (clave == Clave.Propia) {
                assertEquals(null, ia.comprueba(this@CortarIaTest.clave).second)
                ia.cambiaPermiso(true)
            }
            ia.cargaEstado()
            if (clave == Clave.Propia) ia.elige(EleccionIa.Propia) else ia.cambiaPermisoServidor(true)
            return ia
        }
    }

    private fun conLasDos(prueba: suspend CoroutineScope.(Clave) -> Unit) = runBlocking {
        for (c in Clave.entries) prueba(c)
    }

    private suspend fun PeticionIa.pideTodo(ia: IaModel, n: Int = 152, loQueFalta: Boolean = false) =
        pide(ia, filas(n), "EUR", emptyList(), loQueFalta = loQueFalta) { emptySet() }

    // ---- 1. «Parar» a mitad corta en el acto y conserva lo mirado ----

    @Test
    fun pararAMitadNoMandaMasTandasYEnsenaLoMiradoConReintentar() = conLasDos { c ->
        val enLaSegunda = CompletableDeferred<Unit>()
        val puerta = CompletableDeferred<Unit>()
        val ia = Ia(c) { n ->
            if (n == 2) {
                enLaSegunda.complete(Unit)
                puerta.await()
            }
            Dice.Bien
        }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }

        val pidiendo = launch(Dispatchers.Default) { pet.pideTodo(modelo) }
        withTimeout(5_000) { enLaSegunda.await() }
        pet.cancela()
        withTimeout(5_000) { pidiendo.join() }
        puerta.complete(Unit)

        assertEquals("$c: ninguna tanda más", 2, ia.llamadas.size)
        assertEquals("$c: a medias, con «Reintentar»", EstadoIa.Parcial(listOf(151, 152), null), pet.estado)
        assertEquals("$c: lo mirado se conserva", setOf(1, 2), pet.propuesta!!.lineas)

        pet.pideTodo(modelo, loQueFalta = true)
        assertEquals("$c: solo lo que faltaba", listOf(151, 152), ia.llamadas[2].filas)
        assertEquals(3, ia.llamadas.size)
        assertEquals(suscripcion, pet.propuesta!!.lineas)
        assertEquals(EstadoIa.Nada, pet.estado)
    }

    @Test
    fun pararSinNadaMiradoVuelveAlTexto() = conLasDos { c ->
        val enLaPrimera = CompletableDeferred<Unit>()
        val ia = Ia(c) { n ->
            if (n == 1) {
                enLaPrimera.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
            Dice.Bien
        }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }

        val pidiendo = launch(Dispatchers.Default) { pet.pideTodo(modelo) }
        withTimeout(5_000) { enLaPrimera.await() }
        pet.cancela()
        withTimeout(5_000) { pidiendo.join() }

        assertEquals("$c", 1, ia.llamadas.size)
        assertEquals(EstadoIa.Nada, pet.estado)
        assertNull(pet.propuesta)
        assertEquals(pedido, pet.texto)
    }

    // ---- 2. «Deshacer todo» mientras piensa corta y lo descarta todo ----

    @Test
    fun deshacerTodoMientrasReintentaCortaYNoSePagaDosVeces() = conLasDos { c ->
        var reintentando = false
        val enElReintento = CompletableDeferred<Unit>()
        val puerta = CompletableDeferred<Unit>()
        val ia = Ia(c) { n ->
            when {
                reintentando -> {
                    enElReintento.complete(Unit)
                    puerta.await()
                    Dice.Bien
                }
                n == 1 -> Dice.Bien
                else -> Dice.Cae
            }
        }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }
        // Más de 150 filas: una tanda va bien y las demás fallan.
        pet.pideTodo(modelo, 452)
        assertTrue("$c: a medias", pet.estado is EstadoIa.Parcial)
        val antes = ia.llamadas.size

        reintentando = true
        val reintento = launch(Dispatchers.Default) { pet.pideTodo(modelo, 452, loQueFalta = true) }
        withTimeout(5_000) { enElReintento.await() }
        pet.deshazTodo(CsvRowReview())
        puerta.complete(Unit)
        withTimeout(5_000) { reintento.join() }

        assertEquals("$c: ninguna tanda más tras «Deshacer todo»", antes + 1, ia.llamadas.size)
        assertEquals(EstadoIa.Nada, pet.estado)
        assertNull("$c: lo que llega tarde no trae nada", pet.propuesta)

        // Lo ya mirado también se ha descartado: volver a pedirlo lo manda todo.
        ia.llamadas.clear()
        pet.pideTodo(modelo, 452, loQueFalta = true)
        assertEquals("$c", (1..452).toList(), ia.llamadas.flatMap { it.filas }.sorted())
    }

    // ---- 3. Nunca hay dos peticiones en marcha para la misma importación ----

    @Test
    fun trasCancelarLaNuevaEsperaAQueSeSuelteLaVieja() = conLasDos { c ->
        val enLaPrimera = CompletableDeferred<Unit>()
        val puerta = CompletableDeferred<Unit>()
        val ia = Ia(c) { n ->
            if (n == 1) {
                enLaPrimera.complete(Unit)
                // No se deja cortar, como una red lenta.
                withContext(NonCancellable) { puerta.await() }
            }
            Dice.Bien
        }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }

        val vieja = launch(Dispatchers.Default) { pet.pideTodo(modelo) }
        withTimeout(5_000) { enLaPrimera.await() }
        pet.cancela()
        val nueva = launch(Dispatchers.Default) { pet.pideTodo(modelo) }
        delay(300)
        assertEquals("$c: la nueva no sale mientras la vieja sigue", 1, ia.llamadas.size)
        puerta.complete(Unit)
        withTimeout(5_000) {
            vieja.join()
            nueva.join()
        }

        assertEquals("$c: nunca dos a la vez", 1, ia.maximo.get())
        assertEquals("$c: la vieja y las dos tandas de la nueva", 3, ia.llamadas.size)
        assertEquals(suscripcion, pet.propuesta!!.lineas)
        assertEquals(EstadoIa.Nada, pet.estado)
    }

    // ---- 4. Manda el fallo que impide seguir ----

    @Test
    fun elFalloQueImpideSeguirMandaSobreUnaTandaIlegible() = conLasDos { c ->
        val ia = Ia(c) { n ->
            when (n) {
                1 -> Dice.Bien
                2 -> Dice.Ilegible
                else -> Dice.Impide
            }
        }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }
        pet.pideTodo(modelo, 452)

        assertEquals("$c: tras el que impide seguir no sale ninguna", 3, ia.llamadas.size)
        val parcial = pet.estado as EstadoIa.Parcial
        val esperado = if (c == Clave.Compartida) FalloIa.DelServidor(ErrorIa(CodigoIa.LimitePersona, quedaCentimos = 0)) else FalloIa.DeLaApi(AiFailure.SpendCap)
        assertEquals("$c", esperado, parcial.fallo)
        if (c == Clave.Compartida) assertTrue("sale «Usar mi clave», no «Reintentar»", com.savethemoney.android.ui.screens.sinReintentar(parcial.fallo) != null)
    }

    // ---- 5. «Reintentar» usa el texto con el que se pidió ----

    @Test
    fun reintentarUsaElTextoPedidoAunqueElCampoEsteVacioOCambiado() = conLasDos { c ->
        val ia = Ia(c) { n -> if (n == 1 || n == 4) Dice.Bien else Dice.Cae }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }
        pet.pideTodo(modelo)
        assertEquals("$c", EstadoIa.Parcial::class, pet.estado::class)

        pet.texto = ""
        pet.pideTodo(modelo, loQueFalta = true)
        assertEquals("$c: con el campo vacío también sale", 3, ia.llamadas.size)

        pet.texto = "Busca impuestos"
        pet.pideTodo(modelo, loQueFalta = true)
        assertEquals(4, ia.llamadas.size)
        for (l in ia.llamadas.drop(2)) {
            assertEquals("$c: solo lo que faltaba", listOf(151, 152), l.filas)
            assertTrue("$c: con el texto pedido", pedido in l.cuerpo)
            assertFalse("$c: no con el del campo", "impuestos" in l.cuerpo)
        }
        assertEquals("lo escrito no se toca", "Busca impuestos", pet.texto)
        assertEquals(suscripcion, pet.propuesta!!.lineas)
    }
}
