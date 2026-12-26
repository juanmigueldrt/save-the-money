package com.savethemoney.android.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

/** El cliente de la IA con un servidor falso: qué sale, cómo se parte un archivo largo, los fallos y cancelar. Datos inventados. */
class ClienteIaTest {
    private val clave = "sk-ant-api03-clave-inventada-de-prueba-k7Qm"
    private val dia = LocalDate.of(2026, 12, 17)

    private fun fila(linea: Int, concepto: String = "Recibo $linea", importe: Long = -1_000) =
        CsvImportRow(linea, MovementDraft("cuenta", "categoria-de-prueba", dia, importe, concepto, importHash = "huella-$linea"))

    /** Una respuesta 200 que marca como suscripción todas las filas que se le envían. */
    private fun todasSuscripcion(cuerpo: String): RespuestaHttp {
        val texto = Json.parseToJsonElement(cuerpo).jsonObject["messages"]!!.jsonArray.single().jsonObject["content"]!!.jsonPrimitive.content
        val lineas = Regex("\\{\"fila\":(\\d+),").findAll(texto).map { it.groupValues[1] }.toList()
        val filas = lineas.joinToString(",") { "{\"fila\":$it,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" }
        val json = "{\"entendida\":true,\"filas\":[$filas]}"
        return RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(json)}}]}")
    }

    @Test
    fun soloSalenLaPeticionYLaFechaElConceptoTapadoYElImporte() = runBlocking {
        val enviados = mutableListOf<Pair<String, String>>()
        val cliente = ClienteIa { k, cuerpo -> enviados += k to cuerpo; todasSuscripcion(cuerpo) }

        cliente.pide(clave, "Marca lo de la tarjeta 4111 1111 1111 1111", listOf(fila(2, "TRF ES91 2100 0418 4502 0005 1332 ALQUILER", -65_000)), "EUR")

        val (k, cuerpo) = enviados.single()
        assertEquals("la clave va aparte, en su cabecera", clave, k)
        assertFalse("ni en el cuerpo", cuerpo.contains(clave))
        assertFalse("la cuenta sale tapada", cuerpo.contains("2100") || cuerpo.contains("1332"))
        assertFalse("la tarjeta de la petición, también", cuerpo.contains("4111"))
        assertFalse("la categoría no sale", cuerpo.contains("categoria-de-prueba"))
        assertFalse("ni la cuenta de la app", cuerpo.contains("\"cuenta\""))
        assertFalse("ni la huella", cuerpo.contains("huella"))
        val json = Json.parseToJsonElement(cuerpo).jsonObject
        assertEquals(setOf("model", "max_tokens", "system", "messages", "output_config"), json.keys)
        val texto = json["messages"]!!.jsonArray.single().jsonObject["content"]!!.jsonPrimitive.content
        assertTrue(texto.contains("{\"fila\":2,\"fecha\":\"2026-12-17\",\"concepto\":\"TRF [cuenta] ALQUILER\",\"importe\":\"-650.00\"}"))
    }

    @Test
    fun unArchivoLargoSeParteSinPerderNiRepetirFilasYSeDiceQueTandaFalla() = runBlocking {
        val filas = (1..400).map { fila(it) }
        var llamada = 0
        val vistas = mutableListOf<Int>()
        val cliente = ClienteIa { _, cuerpo ->
            llamada++
            vistas += Regex("\\{\"fila\":(\\d+),").findAll(cuerpo.replace("\\\"", "\"")).map { it.groupValues[1].toInt() }
            if (llamada == 2) RespuestaHttp(529, "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\"}}") else todasSuscripcion(cuerpo)
        }
        val avance = mutableListOf<Pair<Int, Int>>()

        val pedido = cliente.pide(clave, "Marca mis suscripciones", filas, "EUR") { i, n -> avance += i to n }

        assertEquals("tres tandas de como mucho 150", 3, llamada)
        assertEquals("cada fila se envía una vez", (1..400).toList(), vistas.sorted())
        assertEquals(listOf(0 to 3, 1 to 3, 2 to 3, 3 to 3), avance)
        assertEquals("se dice qué filas no se han mirado", 150, pedido.sinMirar.size)
        assertEquals(FalloIa.DeLaApi(AiFailure.Busy(null)), pedido.fallo)
        val respuesta = assertNotNullAnd(pedido.respuesta)
        assertEquals("las demás sí", 250, respuesta.picks.size)
        assertTrue(respuesta.picks.none { it.line in pedido.sinMirar })
    }

    @Test
    fun unaClaveQueYaNoValeParaLasDemasTandas() = runBlocking {
        var llamadas = 0
        val cliente = ClienteIa { _, _ -> llamadas++; RespuestaHttp(401, "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\"}}") }

        val pedido = cliente.pide(clave, "Marca mis suscripciones", (1..400).map { fila(it) }, "EUR")

        assertEquals("no se gasta en las demás", 1, llamadas)
        assertNull(pedido.respuesta)
        assertEquals(FalloIa.DeLaApi(AiFailure.InvalidKey), pedido.fallo)
        assertEquals((1..400).toList(), pedido.sinMirar)
    }

    @Test
    fun sinRedNoSeGuardaElMensajeDelError() = runBlocking {
        // El mensaje de una excepción de red puede llevar la URL, la cabecera o el cuerpo: no puede llegar a ningún sitio.
        val cliente = ClienteIa { k, _ -> throw IOException("fallo con $k y el concepto Alquiler piso") }

        val pedido = cliente.pide(clave, "Marca", listOf(fila(2, "Alquiler piso")), "EUR")
        val comprobada = cliente.comprueba(clave)

        assertEquals(FalloIa.SinConexion, pedido.fallo)
        assertEquals(null to FalloIa.SinConexion, comprobada)
        assertFalse(pedido.fallo.toString().contains(clave))
    }

    @Test
    fun comprobarLaClave() = runBlocking {
        fun con(estado: Int, cuerpo: String = "{}") = ClienteIa { _, _ -> RespuestaHttp(estado, cuerpo) }
        assertEquals(Comprobacion.Buena to null, con(200).comprueba(clave))
        assertEquals(Comprobacion.Mala to null, con(401).comprueba(clave))
        assertEquals(Comprobacion.Mala to null, con(403).comprueba(clave))
        assertEquals(Comprobacion.SinSaldo to null, con(402).comprueba(clave))
        val tope = "{\"type\":\"error\",\"error\":{\"type\":\"rate_limit_error\",\"details\":{\"error_code\":\"enforced_spend_limit_reached\"}}}"
        assertEquals(Comprobacion.Tope to null, con(429, tope).comprueba(clave))
        assertEquals("un tope puesto en la consola llega como 400: la clave vale", Comprobacion.Buena to null, con(400).comprueba(clave))
        assertEquals(null to FalloIa.DeLaApi(AiFailure.Busy(null)), con(529).comprueba(clave))
    }

    @Test
    fun cancelarCortaLaLlamadaEnCurso() = runBlocking {
        val enviada = CompletableDeferred<Unit>()
        var cortada = false
        val cliente = ClienteIa { _, _ ->
            enviada.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cortada = true
            }
        }

        val pedido = async(start = CoroutineStart.UNDISPATCHED) { cliente.pide(clave, "Marca", listOf(fila(2)), "EUR") }
        enviada.await()
        pedido.cancel()
        pedido.join()

        assertTrue("la llamada se corta, no se espera a la respuesta", cortada)
        assertTrue(pedido.isCancelled)
    }

    private fun <T> assertNotNullAnd(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
