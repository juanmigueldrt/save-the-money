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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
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
import kotlin.coroutines.CoroutineContext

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

    /**
     * Lo que contesta una llamada. [Impide]: límite (compartida) o tope de gasto (propia), que no deja seguir. [SinNada]:
     * la entiende y no marca ninguna fila. [Grande]: el servidor pide partir la tanda (413; solo la compartida).
     */
    private enum class Dice { Bien, Ilegible, Cae, Impide, SinNada, Grande, SinSesion }

    private class Llamada(val filas: List<Int>, val cuerpo: String)

    /**
     * La IA de mentira por [clave]: [contesta] dice qué responde la llamada n (desde 1) y puede quedarse esperando. Apunta
     * cada llamada y cuántas ha habido a la vez como mucho.
     */
    private inner class Ia(val clave: Clave, val contesta: suspend (Int) -> Dice) {
        val llamadas: MutableList<Llamada> = java.util.Collections.synchronizedList(mutableListOf())
        private val aLaVez = AtomicInteger(0)

        // Aparte de [llamadas], que las pruebas vacían: la n de [contesta] cuenta todas desde el principio.
        private val total = AtomicInteger(0)
        val maximo = AtomicInteger(0)

        /** Las veces que se ha renovado la sesión. */
        val renovaciones = AtomicInteger(0)

        /** Cuándo entra y sale cada llamada, en orden: «entra 2 (151-152)», «sale 2». Para ver si se solapan. */
        val eventos: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

        private suspend fun llama(cuerpo: String, lineas: List<Int>): RespuestaHttp {
            val n = synchronized(llamadas) {
                llamadas += Llamada(lineas, cuerpo)
                total.incrementAndGet().also { eventos += "entra $it (${lineas.first()}-${lineas.last()})" }
            }
            maximo.accumulateAndGet(aLaVez.incrementAndGet(), ::maxOf)
            try {
                return responde(contesta(n), lineas)
            } finally {
                aLaVez.decrementAndGet()
                eventos += "sale $n"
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
                    Dice.SinNada -> RespuestaHttp(200, "{\"entendida\":true,\"filas\":[],\"descartadas\":0,\"queda_centimos\":1120}")
                    Dice.Grande -> RespuestaHttp(413, "{\"error\":{\"codigo\":\"demasiado_grande\"}}")
                    Dice.SinSesion -> RespuestaHttp(401, "{\"error\":{\"codigo\":\"sin_sesion\"}}")
                }
                Clave.Propia -> when (d) {
                    Dice.Bien -> {
                        val json = "{\"entendida\":true,\"filas\":[$f]}"
                        RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(json)}}]}")
                    }
                    Dice.Ilegible -> RespuestaHttp(200, "{}")
                    Dice.Cae -> RespuestaHttp(529, "")
                    Dice.Impide -> RespuestaHttp(429, "{\"error\":{\"details\":{\"error_code\":\"enforced_spend_limit_reached\"}}}")
                    Dice.SinNada -> RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString("{\"entendida\":true,\"filas\":[]}")}}]}")
                    Dice.Grande, Dice.SinSesion -> error("solo la compartida")
                }
            }
        }

        private val servidor = object : TransporteServidor {
            override suspend fun rpc(nombre: String, argumentos: JsonObject) = RespuestaHttp(200, conAcceso)
            override suspend fun importar(cuerpo: String) =
                llama(cuerpo, Json.parseToJsonElement(cuerpo).jsonObject["filas"]!!.jsonArray.map { it.jsonObject["fila"]!!.jsonPrimitive.content.toInt() })
            override suspend fun renuevaSesion(): Boolean {
                renovaciones.incrementAndGet()
                return true
            }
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

    /** Las puertas de la prueba en marcha: se sueltan siempre al acabar, también si falla, para no colgar la suite. */
    private val puertas: MutableList<CompletableDeferred<Unit>> = java.util.Collections.synchronizedList(mutableListOf())

    private fun puerta() = CompletableDeferred<Unit>().also { puertas += it }

    private fun conLasDos(prueba: suspend CoroutineScope.(Clave) -> Unit) = con(*Clave.entries.toTypedArray(), prueba = prueba)

    private fun con(vararg claves: Clave, prueba: suspend CoroutineScope.(Clave) -> Unit) = runBlocking {
        for (c in claves) {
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
     * Un despachador que guarda lo que le mandan y solo lo corre cuando la prueba [bombea]: así el orden lo pone la
     * prueba, no el reloj. Lo que corre aquí no cambia de hilo (ni la IA de mentira ni [IaModel] cambian de despachador).
     */
    private class Cola : CoroutineDispatcher() {
        private val cola = ArrayDeque<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            synchronized(cola) { cola.addLast(block) }
        }

        /** Corre todo lo pendiente hasta que no queda nada: lo de aquí está hecho o esperando a algo de fuera. */
        fun bombea() {
            while (true) (synchronized(cola) { cola.removeFirstOrNull() } ?: return).run()
        }

        /** Bombea hasta que [trabajo] acaba, mientras lo de fuera (en Dispatchers.Default) sigue a su paso. */
        suspend fun hasta(trabajo: Job) = withTimeout(5_000) {
            while (!trabajo.isCompleted) {
                bombea()
                yield()
            }
        }
    }

    private suspend fun PeticionIa.pideTodo(ia: IaModel, n: Int = 152, loQueFalta: Boolean = false) =
        pide(ia, filas(n), "EUR", emptyList(), loQueFalta = loQueFalta) { emptySet() }

    // ---- 1. «Parar» a mitad corta en el acto y conserva lo mirado ----

    @Test
    fun pararAMitadNoMandaMasTandasYEnsenaLoMiradoConReintentar() = conLasDos { c ->
        val enLaSegunda = CompletableDeferred<Unit>()
        val puerta = puerta()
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
                puerta().await()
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
        val puerta = puerta()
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
        val puerta = puerta()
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
        val cola = Cola()
        val nueva = launch(cola, CoroutineStart.UNDISPATCHED) { pet.pideTodo(modelo) }
        // La nueva corre todo lo que puede: o ya ha salido, o espera a la vieja.
        cola.bombea()
        val mientras = ia.llamadas.size
        puerta.complete(Unit)
        cola.hasta(nueva)
        withTimeout(5_000) { vieja.join() }

        assertEquals("$c: la nueva no sale mientras la vieja sigue (${ia.eventos})", 1, mientras)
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

    // ---- Revisión 3 del PR 235 ----

    /**
     * Con tres tandas, «Parar» durante la segunda, que no se deja cortar: la tercera no sale. Sin mirar antes de cada
     * tanda si la petición sigue viva, saldría al soltarse la segunda.
     */
    @Test
    fun pararAMitadConTresTandasNoMandaLaTercera() = conLasDos { c ->
        val enLaSegunda = CompletableDeferred<Unit>()
        val puerta = puerta()
        val ia = Ia(c) { n ->
            if (n == 2) {
                enLaSegunda.complete(Unit)
                withContext(NonCancellable) { puerta.await() }
            }
            Dice.Bien
        }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }

        val pidiendo = launch(Dispatchers.Default) { pet.pideTodo(modelo, 452) }
        withTimeout(5_000) { enLaSegunda.await() }
        pet.cancela()
        puerta.complete(Unit)
        withTimeout(5_000) { pidiendo.join() }

        assertEquals("$c: ni la tercera ni la cuarta", 2, ia.llamadas.size)
        // Las tandas no van por orden de línea (AiRequest.chunks): falta todo lo que no iba en la primera.
        val primera = ia.llamadas[0].filas.toSet()
        assertEquals("$c: a medias con lo de la primera", EstadoIa.Parcial((1..452).filter { it !in primera }, null), pet.estado)
        assertEquals(setOf(1, 2), pet.propuesta!!.lineas)
    }

    /**
     * I1: «Enviar», «Parar», «Reintentar», «Parar» (o cambiar de archivo, [PeticionIa.otrasFilas]) y «Reintentar»: la tercera espera también a la primera, que no se deja
     * cortar. La segunda se para en los dos momentos posibles: [antesDeEmpezar] (cortada antes de que su corrutina llegue a
     * correr, que es lo que hacía fallar esta prueba 1 de cada 3 veces) o ya esperando a la primera.
     */
    @Test
    fun conTresSeguidasNuncaHayDosALaVez() = conLasDos { c ->
        for (antesDeEmpezar in listOf(true, false)) for (otroArchivo in listOf(false, true)) {
            val caso = "$c, segunda parada ${if (antesDeEmpezar) "antes de empezar" else "esperando"}" +
                if (otroArchivo) " con otrasFilas()" else " con «Parar»"
            val enLaPrimera = CompletableDeferred<Unit>()
            val puerta = puerta()
            val ia = Ia(c) { n ->
                if (n == 1) {
                    enLaPrimera.complete(Unit)
                    withContext(NonCancellable) { puerta.await() }
                }
                Dice.Bien
            }
            val modelo = ia.modelo()
            val pet = PeticionIa().apply { texto = pedido }
            val cola = Cola()

            val a = launch(Dispatchers.Default) { pet.pideTodo(modelo) }
            withTimeout(5_000) { enLaPrimera.await() }
            pet.cancela()
            // La segunda llega hasta lanzar su corrutina, que queda en la cola sin correr.
            val b = launch(cola, CoroutineStart.UNDISPATCHED) { pet.pideTodo(modelo, loQueFalta = true) }
            assertTrue(caso, pet.pensando)
            if (!antesDeEmpezar) cola.bombea()
            if (otroArchivo) pet.otrasFilas() else pet.cancela()
            cola.bombea()
            val tercera = launch(cola, CoroutineStart.UNDISPATCHED) { pet.pideTodo(modelo, loQueFalta = true) }
            // La tercera corre todo lo que puede: o ya ha salido, o espera.
            cola.bombea()
            val mientras = ia.llamadas.size
            puerta.complete(Unit)
            cola.hasta(tercera)
            withTimeout(5_000) {
                a.join()
                b.join()
            }

            assertEquals("$caso: la tercera no sale mientras la primera sigue (${ia.eventos})", 1, mientras)
            assertEquals("$caso: nunca dos a la vez (${ia.eventos})", 1, ia.maximo.get())
            assertEquals("$caso: la primera y las dos tandas de la tercera (${ia.eventos})", 3, ia.llamadas.size)
            assertEquals(caso, suscripcion, pet.propuesta!!.lineas)
        }
    }

    /**
     * M1: un 413 parte la tanda; «Parar» mientras sale la primera mitad, que no se deja cortar: la segunda mitad no sale.
     * Solo la compartida parte tandas.
     */
    @Test
    fun pararMientrasSaleLaPrimeraMitadNoMandaLaSegunda() = con(Clave.Compartida) {
        val enLaMitad = CompletableDeferred<Unit>()
        val puerta = puerta()
        val ia = Ia(Clave.Compartida) { n ->
            when (n) {
                1 -> Dice.Grande
                2 -> {
                    enLaMitad.complete(Unit)
                    withContext(NonCancellable) { puerta.await() }
                    Dice.Bien
                }
                else -> Dice.Bien
            }
        }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }

        val pidiendo = launch(Dispatchers.Default) { pet.pideTodo(modelo, 150) }
        withTimeout(5_000) { enLaMitad.await() }
        pet.cancela()
        puerta.complete(Unit)
        withTimeout(5_000) { pidiendo.join() }

        assertEquals("la primera mitad", 75, ia.llamadas[1].filas.size)
        assertEquals("la segunda mitad no sale", 2, ia.llamadas.size)
        assertEquals(EstadoIa.Nada, pet.estado)
    }

    /** Al partir una tanda, si una mitad viene ilegible y la otra con el límite, manda el límite. */
    @Test
    fun alPartirMandaElFalloQueImpideSeguir() = con(Clave.Compartida) {
        val ia = Ia(Clave.Compartida) { n ->
            when (n) {
                1 -> Dice.Grande
                2 -> Dice.Ilegible
                else -> Dice.Impide
            }
        }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }
        pet.pideTodo(modelo)

        assertEquals("tras el límite no sale la segunda tanda", 3, ia.llamadas.size)
        assertEquals(EstadoIa.Fallo(FalloIa.DelServidor(ErrorIa(CodigoIa.LimitePersona, quedaCentimos = 0))), pet.estado)
    }

    /** [cuarta]: las filas de la tanda cortada, las únicas que no se han mirado. */
    private class Parada(val modelo: IaModel, val pet: PeticionIa, val cuarta: List<Int>)

    /** Tres tandas miradas sin ningún pago y «Parar» durante la cuarta. Devuelve la IA de mentira, ya sin llamadas apuntadas. */
    private suspend fun CoroutineScope.tresSinNadaYParar(c: Clave): Pair<Ia, Parada> {
        val enLaCuarta = CompletableDeferred<Unit>()
        val ia = Ia(c) { n ->
            when {
                n <= 3 -> Dice.SinNada
                n == 4 -> {
                    enLaCuarta.complete(Unit)
                    puerta().await()
                    Dice.Bien
                }
                else -> Dice.Bien
            }
        }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }
        val pidiendo = launch(Dispatchers.Default) { pet.pideTodo(modelo, 452) }
        withTimeout(5_000) { enLaCuarta.await() }
        pet.cancela()
        withTimeout(5_000) { pidiendo.join() }
        assertEquals("$c: vuelve al texto", EstadoIa.Nada, pet.estado)
        assertNull(pet.propuesta)
        assertEquals(4, ia.llamadas.size)
        val cuarta = ia.llamadas[3].filas.sorted()
        ia.llamadas.clear()
        return ia to Parada(modelo, pet, cuarta)
    }

    /** M2: lo mirado sin pagos se guarda: pedir otra vez lo mismo manda solo lo que faltaba. */
    @Test
    fun pararSinPagosGuardaLoMiradoParaElMismoTexto() = conLasDos { c ->
        val (ia, p) = tresSinNadaYParar(c)
        p.pet.pideTodo(p.modelo, 452)

        assertEquals("$c: solo lo que faltaba", p.cuarta, ia.llamadas.flatMap { it.filas }.sorted())
        assertEquals("$c: lo que propone es lo de la tanda que faltaba", p.cuarta.filter { it in suscripcion }.toSet(), p.pet.propuesta?.lineas.orEmpty())
    }

    /** M2: con otro texto u otras filas, lo mirado sin pagos no vale y sale todo. */
    @Test
    fun pararSinPagosNoReutilizaConOtroTextoNiOtrasFilas() = conLasDos { c ->
        val (ia, p) = tresSinNadaYParar(c)
        p.pet.texto = "Busca impuestos"
        p.pet.pideTodo(p.modelo, 452)
        assertEquals("$c: otro texto, todo", (1..452).toList(), ia.llamadas.flatMap { it.filas }.sorted())

        val (ia2, p2) = tresSinNadaYParar(c)
        p2.pet.pideTodo(p2.modelo, 451)
        assertEquals("$c: otras filas, todo", (1..451).toList(), ia2.llamadas.flatMap { it.filas }.sorted())
    }

    /**
     * M5: si se corta desde [IaModel] (quitar la clave propia o entrar otra cuenta), lo mirado no se enseña a medias, no
     * sale nada más y la petición siguiente no lo aprovecha.
     */
    @Test
    fun losCortesDesdeElModeloNoEnsenanNiGuardanLoMirado() = conLasDos { c ->
        val enLaSegunda = CompletableDeferred<Unit>()
        val ia = Ia(c) { n ->
            if (n == 2) {
                enLaSegunda.complete(Unit)
                puerta().await()
            }
            Dice.Bien
        }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }
        val pidiendo = launch(Dispatchers.Default) { pet.pideTodo(modelo) }
        withTimeout(5_000) { enLaSegunda.await() }
        if (c == Clave.Propia) modelo.quitaClave() else modelo.cuenta = "cuenta-b"
        withTimeout(5_000) { pidiendo.join() }

        assertEquals("$c: no sale nada más", 2, ia.llamadas.size)
        assertEquals("$c: nada a medias", EstadoIa.Nada, pet.estado)
        assertNull("$c", pet.propuesta)

        // La misma cuenta, de vuelta y con permiso: lo mirado antes del corte no se aprovecha.
        if (c == Clave.Propia) {
            assertEquals(null, modelo.comprueba(clave).second)
            modelo.cambiaPermiso(true)
            modelo.elige(EleccionIa.Propia)
        } else {
            modelo.cuenta = "cuenta-a"
            modelo.cargaEstado()
        }
        ia.llamadas.clear()
        pet.pideTodo(modelo, loQueFalta = true)
        assertEquals("$c: sale todo", (1..152).toList(), ia.llamadas.flatMap { it.filas }.sorted())
    }

    /**
     * Pedir y no soltar, «Parar» y volver a pedir, y entrar otra cuenta antes de que se suelte la primera: la que esperaba
     * no sale con la otra cuenta (ni con su clave ni con su sesión) y en ella no se ve nada. La otra cuenta tiene acceso y
     * clave, para que pudiera salir si no estuviera atada a la de antes.
     */
    @Test
    fun laQueEsperaNoSaleConOtraCuenta() = conLasDos { c ->
        val enLaPrimera = CompletableDeferred<Unit>()
        val puerta = puerta()
        val ia = Ia(c) { n ->
            if (n == 1) {
                enLaPrimera.complete(Unit)
                withContext(NonCancellable) { puerta.await() }
            }
            Dice.Bien
        }
        val modelo = ia.modelo()
        // La otra cuenta, con lo suyo puesto.
        modelo.cuenta = "cuenta-b"
        if (c == Clave.Propia) {
            assertEquals(null, modelo.comprueba(clave).second)
            modelo.cambiaPermiso(true)
            modelo.elige(EleccionIa.Propia)
        } else {
            modelo.cargaEstado()
            modelo.cambiaPermisoServidor(true)
        }
        modelo.cuenta = "cuenta-a"
        modelo.cargaEstado()
        val pet = PeticionIa().apply { texto = pedido }

        val a = launch(Dispatchers.Default) { pet.pideTodo(modelo) }
        withTimeout(5_000) { enLaPrimera.await() }
        pet.cancela()
        val cola = Cola()
        val b = launch(cola, CoroutineStart.UNDISPATCHED) { pet.pideTodo(modelo) }
        cola.bombea()
        modelo.cuenta = "cuenta-b"
        puerta.complete(Unit)
        cola.hasta(b)
        withTimeout(5_000) { a.join() }

        assertEquals("$c: con la otra cuenta no sale nada", 1, ia.llamadas.size)
        assertEquals("$c: nada a la vista", EstadoIa.Nada, pet.estado)
        assertNull("$c", pet.propuesta)
    }

    /**
     * N2: quitar la clave propia con una petición que espera a otra que no se suelta: la que espera se corta al momento, sin
     * quedarse en «Pensando» hasta que la otra se suelte.
     */
    @Test
    fun quitarLaClaveCortaLaQueEspera() = con(Clave.Propia) { c ->
        val enLaPrimera = CompletableDeferred<Unit>()
        val puerta = puerta()
        val ia = Ia(c) { n ->
            if (n == 1) {
                enLaPrimera.complete(Unit)
                withContext(NonCancellable) { puerta.await() }
            }
            Dice.Bien
        }
        val modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }
        val cola = Cola()

        val a = launch(Dispatchers.Default) { pet.pideTodo(modelo) }
        withTimeout(5_000) { enLaPrimera.await() }
        pet.cancela()
        val b = launch(cola, CoroutineStart.UNDISPATCHED) { pet.pideTodo(modelo) }
        cola.bombea()
        assertTrue("espera a la primera", pet.pensando)
        modelo.quitaClave()
        cola.bombea()
        val cortada = b.isCompleted
        val pensando = pet.pensando
        puerta.complete(Unit)
        cola.hasta(b)
        withTimeout(5_000) { a.join() }

        assertTrue("la que espera se corta sin esperar a la primera", cortada)
        assertFalse("y no se queda pensando", pensando)
        assertEquals(EstadoIa.Nada, pet.estado)
        assertEquals("no sale nada más (${ia.eventos})", 1, ia.llamadas.size)
    }

    /** N4: si entra otra cuenta entre el 401 y la renovación, no se renueva la sesión (que ya sería la de la otra). */
    @Test
    fun noSeRenuevaLaSesionDeOtraCuenta() = con(Clave.Compartida) { c ->
        lateinit var modelo: IaModel
        val ia = Ia(c) { n ->
            if (n == 1) {
                modelo.cuenta = "cuenta-b"
                Dice.SinSesion
            } else {
                Dice.Bien
            }
        }
        modelo = ia.modelo()
        val pet = PeticionIa().apply { texto = pedido }
        pet.pideTodo(modelo)

        assertEquals("ninguna renovación", 0, ia.renovaciones.get())
        assertEquals("nada más sale", 1, ia.llamadas.size)
        assertEquals(EstadoIa.Nada, pet.estado)
    }
}
