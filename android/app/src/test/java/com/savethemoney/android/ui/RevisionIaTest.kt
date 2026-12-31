package com.savethemoney.android.ui

import com.savethemoney.android.data.AiRequest
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.ClienteIa
import com.savethemoney.android.data.Comprobacion
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.CsvRowReview
import com.savethemoney.android.data.ImportMark
import com.savethemoney.android.data.ImportMarks
import com.savethemoney.android.data.ImportPaymentKind
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.ProposalDoubt
import com.savethemoney.android.data.ProposalGroup
import com.savethemoney.android.data.ProposalReason
import com.savethemoney.android.data.Recurrence
import com.savethemoney.android.data.RecurringSeries
import com.savethemoney.android.data.RespuestaHttp
import com.savethemoney.android.data.TransporteIa
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator
import kotlin.random.Random

/**
 * La revisión de la propuesta de la IA (revisión del PR 196): lo marcado mientras piensa, la red de seguridad al importar,
 * la categoría al deshacer, «Deshacer» de un pago, quitar la clave con algo en marcha, las filas quitadas, una clave
 * que no vale en una cabecera y el 429. Servidor falso y datos inventados.
 */
class RevisionIaTest {
    private val clave = "sk-ant-api03-clave-inventada-de-prueba-k7Qm"
    private val dia = LocalDate.of(2026, 12, 17)
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun fila(linea: Int, concepto: String, meses: Long, importe: Long = -1_299) =
        CsvImportRow(linea, MovementDraft("cuenta", null, dia.minusMonths(meses), importe, concepto, importHash = "h$linea"))

    /** Dos suscripciones de dos meses cada una y una compra suelta. */
    private fun filas() = listOf(
        fila(2, "NETFLIX.COM 17/11", 1),
        fila(3, "NETFLIX.COM 17/12", 0),
        fila(4, "SPOTIFY", 1, -1_099),
        fila(5, "SPOTIFY", 0, -1_099),
        fila(6, "Supermercado", 0, -4_210),
    )

    /** Marca como suscripción las filas que se le envían, menos el supermercado. */
    private fun propone(cuerpo: String): RespuestaHttp {
        val texto = kotlinx.serialization.json.Json.parseToJsonElement(cuerpo).let { j ->
            (j as kotlinx.serialization.json.JsonObject)["messages"].toString()
        }
        val lineas = Regex("\\\\\"fila\\\\\":(\\d+),").findAll(texto).map { it.groupValues[1].toInt() }.filter { it != 6 }
        val json = "{\"entendida\":true,\"filas\":[${lineas.joinToString(",") { "{\"fila\":$it,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" }}]}"
        return RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(json)}}]}")
    }

    private fun esComprobacion(cuerpo: String) = cuerpo.contains("\"max_tokens\":1,")

    private fun modelo(transporte: TransporteIa = TransporteIa { _, c -> if (esComprobacion(c)) RespuestaHttp(200, "{}") else propone(c) }) =
        IaModel(ClaveIa(AlmacenEnMemoria()) { aes }, transporte) { dia }.apply { cuenta = "cuenta-a" }

    private suspend fun conPropuesta(): PeticionIa {
        val ia = modelo()
        ia.comprueba(clave)
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
        pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() }
        return pet
    }

    // 1. Lo que se marca mientras la IA piensa.

    @Test
    fun loMarcadoOQuitadoMientrasPiensaNoEntraEnLaPropuesta() = runBlocking {
        val suelta = CompletableDeferred<Unit>()
        val enviada = CompletableDeferred<Unit>()
        val ia = modelo { _, c ->
            if (esComprobacion(c)) return@modelo RespuestaHttp(200, "{}")
            enviada.complete(Unit)
            suelta.await()
            propone(c)
        }
        ia.comprueba(clave)
        val e = ImportacionCsv("cuenta", "tarjeta")
        e.ia.texto = "Marca mis suscripciones"

        val pidiendo = launch(Dispatchers.Default) { e.ia.pide(ia, filas(), "EUR", emptyList()) { e.aMano } }
        withTimeout(5_000) { enviada.await() }
        // Mientras piensa: la última fila de Netflix pasa a compra con tarjeta y la última de Spotify se quita.
        e.marca(3, ImportMark.Card)
        e.revision = e.revision.copy(skipped = setOf(5))
        suelta.complete(Unit)
        withTimeout(5_000) { pidiendo.join() }

        val lineas = e.ia.propuesta?.pagos.orEmpty().flatMap { it.lineas }
        assertFalse("la fila con tarjeta no entra en un pago", 3 in lineas)
        assertFalse("la fila quitada tampoco", 5 in lineas)
    }

    @Test
    fun recuperarNoMeteLoMarcadoEntreMedias() = runBlocking {
        val e = ImportacionCsv("cuenta", "tarjeta")
        val ia = modelo()
        ia.comprueba(clave)
        e.ia.texto = "Marca mis suscripciones"
        e.ia.pide(ia, filas(), "EUR", emptyList()) { e.aMano }
        assertEquals(listOf(listOf(2, 3), listOf(4, 5)), e.ia.propuesta!!.pagos.map { it.lineas })

        e.deshazTodo()
        e.marca(3, ImportMark.Card)
        e.revision = e.revision.copy(skipped = setOf(4, 5))
        e.recupera(filas())

        assertEquals(listOf(listOf(2)), e.ia.propuesta!!.pagos.map { it.lineas })
    }

    // 2. Red de seguridad al importar.

    @Test
    fun ningunPagoMarcadoSeQuedaSinCrearNiSinDecirlo() {
        val conceptos = listOf("NETFLIX", "Netflix", "SPOTIFY", "Gimnasio", "***", "Luz 01", "Agua")
        repeat(800) { vuelta ->
            val r = Random(vuelta)
            val n = r.nextInt(1, 14)
            val todas = (2 until 2 + n).map { l ->
                fila(l, conceptos.random(r), r.nextLong(0, 6), if (r.nextInt(8) == 0) 5_000 else -r.nextLong(100, 9_000))
            }
            // Grupos sin filas en común, con tipo, frecuencia y marca al azar.
            val libres = todas.map { it.line }.shuffled(r).toMutableList()
            val pagos = mutableListOf<PagoPropuesto>()
            while (libres.isNotEmpty() && r.nextInt(4) != 0) {
                val lineas = (1..r.nextInt(1, 4)).mapNotNull { libres.removeFirstOrNull() }.sorted()
                val tipo = ImportPaymentKind.entries.random(r)
                val frecuencia = if (tipo == ImportPaymentKind.Tax && r.nextBoolean()) null else Recurrence.Monthly
                val g = ProposalGroup("g$vuelta-${pagos.size}", tipo, lineas, conceptos.random(r), -1_000, frecuencia, false, r.nextInt(6) == 0, null, reason = ProposalReason(true, true, null))
                pagos += PagoPropuesto(g, marcado = r.nextBoolean() || r.nextBoolean())
            }
            val propuesta = Propuesta(pagos)
            val marcas = todas.associate { it.line to if (r.nextInt(4) == 0) ImportMark.Card else ImportMark.None }
            val quitadas = todas.filter { r.nextInt(5) == 0 }.map { it.line }.toSet()
            val entran = CsvRowReview(skipped = quitadas).apply(todas)
            val existentes = listOf(RecurringSeries("s", "h", conceptos.random(r), amountMinor = 100, startsOn = "2026-01-01")).filter { r.nextBoolean() }

            val al = propuesta.alImportar(entran, marcas)
            val plan = ImportMarks.plan(entran, marcas, existentes, "h", al.pagos)
            val sinCrear = propuesta.sinCrear(al, entran, plan)

            val marcados = pagos.count { it.creaPago }
            assertEquals("vuelta $vuelta: marcados = creados + omitidos", marcados, plan.created.size + plan.skipped.size + sinCrear.size)
        }
    }

    @Test
    fun sinSuUltimaFilaElPagoEnsenaYCreaElImporteYLaFrecuenciaDeLasQueQuedan() = runBlocking {
        // Netflix sube de precio el último mes y se paga cada mes: 2 (17/10), 3 (17/11), 4 (17/12).
        val filas = listOf(
            fila(2, "NETFLIX.COM 17/10", 2),
            fila(3, "NETFLIX.COM 17/11", 1),
            fila(4, "NETFLIX.COM 17/12", 0, -1_499),
        )
        val ia = modelo()
        ia.comprueba(clave)
        val e = ImportacionCsv("cuenta", null)
        e.ia.texto = "Marca mis suscripciones"
        e.ia.pide(ia, filas, "EUR", emptyList()) { e.aMano }
        assertEquals(1_499, e.ia.propuesta!!.pagos.single().grupo.amountMinor)

        e.deshazTodo()
        e.revision = e.revision.copy(skipped = setOf(4))
        e.recupera(filas)

        val pago = e.ia.propuesta!!.pagos.single()
        assertEquals(listOf(2, 3), pago.lineas)
        assertEquals("se ve el importe de la fila que queda", 1_299, pago.grupo.amountMinor)
        assertEquals("NETFLIX.COM 17/11", pago.grupo.name)
        assertEquals(Recurrence.Monthly, pago.frecuencia)
        // Lo que se ve es lo que se crea.
        val entran = CsvRowReview(skipped = setOf(4)).apply(filas)
        val plan = ImportMarks.plan(entran, emptyMap(), emptyList(), "h", e.ia.propuesta!!.alImportar(entran, emptyMap()).pagos)
        assertEquals(listOf(pago.grupo.name to pago.grupo.amountMinor), plan.created.map { it.name to it.amountMinor })

        // Con una sola fila, la frecuencia ya no se sostiene: se pregunta.
        e.deshazTodo()
        e.revision = e.revision.copy(skipped = setOf(3, 4))
        e.recupera(filas)
        assertTrue(e.ia.propuesta!!.pagos.single().preguntaFrecuencia)
    }

    @Test
    fun fechasSinRitmoVanSinMarcarConSuMotivoYSinUnaFilaSePregunta() = runBlocking {
        val ia = modelo()
        ia.comprueba(clave)
        fun el(linea: Int, dia: String) = CsvImportRow(linea, MovementDraft("cuenta", null, LocalDate.parse(dia), -1_800, "PELUQUERIA", importHash = "h$linea"))

        // Huecos de 49 y 7 días: no hay ritmo. Va a «No lo tengo claro», sin marcar, y no crea ningún pago.
        val peluqueria = listOf(el(2, "2026-08-03"), el(3, "2026-09-21"), el(4, "2026-09-28"))
        val a = ImportacionCsv("cuenta", null)
        a.ia.texto = "Marca mis recibos"
        a.ia.pide(ia, peluqueria, "EUR", emptyList()) { a.aMano }
        val dudosa = a.ia.propuesta!!.pagos.single()
        assertEquals(ProposalDoubt.Irregular, dudosa.grupo.doubt)
        assertFalse(dudosa.marcado)
        assertFalse(dudosa.creaPago)

        // Cada mes (31, 30 y 61 días). Sin la fila del 17/10 quedan 31 y 92: la frecuencia ya no se sostiene y se pregunta.
        val gimnasio = listOf(el(2, "2026-08-17"), el(3, "2026-09-17"), el(4, "2026-10-17"), el(5, "2026-12-17"))
        val b = ImportacionCsv("cuenta", null)
        b.ia.texto = "Marca mis recibos"
        b.ia.pide(ia, gimnasio, "EUR", emptyList()) { b.aMano }
        assertEquals(Recurrence.Monthly, b.ia.propuesta!!.pagos.single().frecuencia)
        assertFalse(b.ia.propuesta!!.pagos.single().preguntaFrecuencia)
        b.deshazTodo()
        b.revision = b.revision.copy(skipped = setOf(4))
        b.recupera(gimnasio)
        val pago = b.ia.propuesta!!.pagos.single()
        assertEquals(listOf(2, 3, 5), pago.lineas)
        assertTrue(pago.preguntaFrecuencia)
        assertEquals("sigue como estaba hasta que lo diga la persona", Recurrence.Monthly, pago.frecuencia)
        assertTrue(pago.creaPago)
    }

    @Test
    fun elAvisoDePagosSinCrearLlevaUnaLineaPorNombreYCuentaPagos() {
        val hecho = Importado(
            com.savethemoney.android.data.ImportResult(3, 0),
            omitidos = listOf(
                com.savethemoney.android.data.SkippedSeries(3, "Seguro del hogar", com.savethemoney.android.data.SkippedSeries.Reason.RepeatedInFile, "Seguro del hogar"),
                com.savethemoney.android.data.SkippedSeries(4, "Seguro del hogar", com.savethemoney.android.data.SkippedSeries.Reason.RepeatedInFile, "Seguro del hogar"),
                com.savethemoney.android.data.SkippedSeries(5, "Comunidad", com.savethemoney.android.data.SkippedSeries.Reason.AlreadyExists, "Comunidad"),
            ),
            sinCrear = listOf("***"),
        )
        assertEquals("el título cuenta pagos", 4, hecho.cuantosSinCrear)
        assertEquals(3, hecho.lineasSinCrear.size)
    }

    // 3. «Deshacer todo» y «Quitar» devuelven la categoría.

    @Test
    fun deshacerYQuitarDevuelvenLaCategoriaSinPisarLoCambiadoDespues() = runBlocking {
        val pet = conPropuesta()
        val netflix = pet.propuesta!!.pagos.first()
        // Antes de la hoja: la fila 3 tenía «manual» elegida a mano y la 2, ninguna.
        var revision = CsvRowReview(categories = mapOf(3 to "manual"))
        val (pago, conOcio) = netflix.conCategoria("ocio", revision)
        pet.cambia(netflix.id) { pago }
        revision = conOcio
        assertEquals(mapOf(2 to "ocio", 3 to "ocio"), revision.categories)

        revision = pet.quita(netflix.id, revision)
        assertEquals("cada fila vuelve a la suya", mapOf(3 to "manual"), revision.categories)
        revision = pet.deshazQuitar(revision, emptySet(), filas())
        assertEquals(mapOf(2 to "ocio", 3 to "ocio"), revision.categories)

        // Después de la hoja, la fila 2 se cambia a mano: «Deshacer todo» no la pisa.
        revision = revision.copy(categories = revision.categories + (2 to "comida"))
        revision = pet.deshazTodo(revision)
        assertEquals(mapOf(2 to "comida", 3 to "manual"), revision.categories)
        revision = pet.recupera(revision, emptySet(), filas())
        assertEquals("«Recuperar» la vuelve a poner donde no se ha tocado", mapOf(2 to "comida", 3 to "ocio"), revision.categories)
    }

    // 4. «Deshacer» tras quitar un pago.

    @Test
    fun deshacerTrasQuitarReponeSoloEsePagoEnSuSitio() = runBlocking {
        val pet = conPropuesta()
        val (netflix, spotify) = pet.propuesta!!.pagos
        pet.quita(netflix.id, CsvRowReview())
        // Con el aviso a la vista, se desmarca Spotify.
        pet.cambia(spotify.id) { it.copy(marcado = false, tuyo = true) }

        pet.deshazQuitar(CsvRowReview(), emptySet(), filas())

        val pagos = pet.propuesta!!.pagos
        assertEquals(listOf(netflix.id, spotify.id), pagos.map { it.id })
        assertFalse("lo cambiado en otro pago se queda", pagos[1].marcado)
        assertNull(pet.quitado)
    }

    // 5. Quitar la clave o cerrar sesión con algo en marcha.

    @Test
    fun quitarLaClaveCortaLaPeticionYLoQueLlegueDespuesNoCambiaNada() = runBlocking {
        val enviadas = AtomicInteger()
        val enviada = CompletableDeferred<Unit>()
        val suelta = CompletableDeferred<Unit>()
        val ia = modelo { _, c ->
            if (esComprobacion(c)) return@modelo RespuestaHttp(200, "{}")
            enviadas.incrementAndGet()
            enviada.complete(Unit)
            // Una respuesta que llega aunque se haya cortado: Anthropic dice que la clave ya no vale.
            withContext(NonCancellable) { suelta.await() }
            RespuestaHttp(401, "{}")
        }
        ia.comprueba(clave)
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
        val muchas = (2..400).map { fila(it, "Recibo $it", 0) }

        val pidiendo = launch(Dispatchers.Default) { pet.pide(ia, muchas, "EUR", emptyList()) { emptySet() } }
        withTimeout(5_000) { enviada.await() }
        ia.borra()
        suelta.complete(Unit)
        withTimeout(5_000) { pidiendo.join() }

        assertEquals("no sale ninguna tanda más", 1, enviadas.get())
        assertFalse(ia.guardada)
        assertFalse("lo que llega después no cambia el aviso", ia.yaNoVale)
        assertNull(ia.aviso)
        assertNull(pet.propuesta)
        assertEquals(EstadoIa.Nada, pet.estado)
    }

    @Test
    fun quitarLaClaveCortaLaComprobacionYNoSeGuarda() = runBlocking {
        val enviada = CompletableDeferred<Unit>()
        val suelta = CompletableDeferred<Unit>()
        val ia = modelo { _, _ ->
            enviada.complete(Unit)
            withContext(NonCancellable) { suelta.await() }
            RespuestaHttp(200, "{}")
        }
        val comprobando = launch(Dispatchers.Default) { runCatching { ia.comprueba(clave) } }
        withTimeout(5_000) { enviada.await() }
        ia.borra()
        suelta.complete(Unit)
        withTimeout(5_000) { comprobando.join() }

        assertFalse("la comprobación cortada no guarda la clave", ia.guardada)
    }

    // 6. Las filas quitadas no salen.

    @Test
    fun lasFilasQuitadasNoSeEnvianNiSeCuentan() = runBlocking {
        val cuerpos = mutableListOf<String>()
        val ia = modelo { _, c ->
            if (esComprobacion(c)) return@modelo RespuestaHttp(200, "{}")
            cuerpos += c
            propone(c)
        }
        ia.comprueba(clave)
        val e = ImportacionCsv("cuenta", null)
        e.revision = CsvRowReview(skipped = setOf(4, 5))
        e.ia.texto = "Marca mis suscripciones"
        val salen = e.salen(filas())

        e.ia.pide(ia, salen, "EUR", emptyList()) { e.aMano }

        assertEquals(listOf(2, 3, 6), salen.map { it.line })
        assertFalse("ni el concepto de una fila quitada", cuerpos.single().contains("SPOTIFY"))
    }

    // 7. Una clave que no vale en una cabecera.

    @Test
    fun unaClaveQueNoValeEnUnaCabeceraEsNoValidaSinSalirALaRed() = runBlocking {
        var llamadas = 0
        val cliente = ClienteIa { _, _ ->
            llamadas++
            RespuestaHttp(200, "{}")
        }
        for (mala in listOf("sk-ant-api03-“copiada”", "sk-ant-api03-ñandú", "sk-ant-api03-a\nb", "sk-ant api03")) {
            assertEquals(mala, Comprobacion.Mala to null, cliente.comprueba(mala))
            assertNull(cliente.pide(mala, "Marca", filas(), "EUR").respuesta)
        }
        assertEquals("ninguna sale a la red", 0, llamadas)
        // Con espacios alrededor, al pegarla, sí vale: la app la recorta.
        val ia = modelo()
        assertEquals(Comprobacion.Buena, ia.comprueba("  $clave\n").first)
    }

    // Después de un 429, las tandas siguientes no se lanzan.

    @Test
    fun trasUn429NoSeLanzanLasTandasSiguientes() = runBlocking {
        for ((estado, esperadas) in listOf(429 to 1, 529 to 3, 500 to 3)) {
            var llamadas = 0
            val cliente = ClienteIa { _, c ->
                llamadas++
                if (llamadas == 1) RespuestaHttp(estado, "{}") else propone(c)
            }
            val muchas = (2..401).map { fila(it, "Recibo $it", 0) }

            val pedido = cliente.pide(clave, "Marca", muchas, "EUR")

            assertEquals("con $estado", esperadas, llamadas)
            if (estado == 429) {
                assertNull(pedido.respuesta)
                assertEquals("todas sus filas quedan sin mirar", 400, pedido.sinMirar.size)
            }
        }
    }
}
