package com.savethemoney.android.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.time.LocalDate

/**
 * El cliente de la compartida (ORC-550) con un servidor simulado: qué sale, la sesión caducada, esperar, partir, un
 * archivo largo que se corta a mitad y los códigos que no se conocen. Sin clave real; datos inventados.
 */
class ClienteServidorTest {
    private val dia = LocalDate.of(2026, 12, 17)

    private fun fila(linea: Int, concepto: String = "Recibo $linea", importe: Long = -1_000) =
        CsvImportRow(linea, MovementDraft("cuenta", "categoria-de-prueba", dia, importe, concepto, importHash = "huella-$linea"))

    private fun filas(n: Int) = (1..n).map { fila(it) }

    private fun lineas(cuerpo: String) = Json.parseToJsonElement(cuerpo).jsonObject["filas"]!!.jsonArray.map { it.jsonObject["fila"]!!.jsonPrimitive.content.toInt() }

    /** Lo que contesta la función: todas las filas enviadas, como suscripción. */
    private fun todas(cuerpo: String): RespuestaHttp {
        val f = lineas(cuerpo).joinToString(",") { "{\"fila\":$it,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" }
        return RespuestaHttp(200, "{\"entendida\":true,\"filas\":[$f],\"descartadas\":0,\"queda_centimos\":1120}")
    }

    private fun error(http: Int, codigo: String, extra: String = "") = RespuestaHttp(http, "{\"error\":{\"codigo\":\"$codigo\"$extra}}")

    /** Un servidor simulado: [alImportar] contesta cada tanda; [renueva] dice si se puede renovar la sesión. */
    private class Simulado(
        var renueva: Boolean = true,
        val alRpc: (String, JsonObject) -> RespuestaHttp = { _, _ -> RespuestaHttp(200, "{\"autorizada\":false}") },
        val alImportar: suspend (Int, String) -> RespuestaHttp,
    ) : TransporteServidor {
        val cuerpos = mutableListOf<String>()
        var renovaciones = 0
        val llamadasRpc = mutableListOf<String>()
        override suspend fun rpc(nombre: String, argumentos: JsonObject): RespuestaHttp {
            llamadasRpc += nombre
            return alRpc(nombre, argumentos)
        }
        override suspend fun importar(cuerpo: String): RespuestaHttp {
            cuerpos += cuerpo
            return alImportar(cuerpos.size, cuerpo)
        }
        override suspend fun renuevaSesion(): Boolean {
            renovaciones++
            return renueva
        }
    }

    @Test
    fun soloSaleLoDelContratoConLosNumerosTapados() = runBlocking {
        val s = Simulado { _, c -> todas(c) }
        val largo = "TRF ES91 2100 0418 4502 0005 1332 " + "x".repeat(400)
        ClienteServidor(s).pide("  Marca lo de la tarjeta 4111 1111 1111 1111 ", listOf(fila(2, largo, -65_000)), "EUR")

        val o = Json.parseToJsonElement(s.cuerpos.single()).jsonObject
        assertEquals(setOf("peticion", "moneda", "filas"), o.keys)
        assertEquals("EUR", o["moneda"]!!.jsonPrimitive.content)
        assertFalse(o["peticion"]!!.jsonPrimitive.content.contains("4111"))
        val f = o["filas"]!!.jsonArray.single().jsonObject
        assertEquals(setOf("fila", "fecha", "concepto", "importe"), f.keys)
        assertEquals("2026-12-17", f["fecha"]!!.jsonPrimitive.content)
        assertEquals("-65000", f["importe"]!!.jsonPrimitive.content)
        val concepto = f["concepto"]!!.jsonPrimitive.content
        assertFalse(concepto.contains("2100 0418"))
        // Más largo, el servidor rechazaría la tanda entera.
        assertTrue(concepto.codePointCount(0, concepto.length) <= ClienteServidor.MAX_CONCEPTO)
        // Ni la huella ni la categoría salen del móvil.
        assertFalse(s.cuerpos.single().contains("huella"))
        assertFalse(s.cuerpos.single().contains("categoria-de-prueba"))
    }

    @Test
    fun laSesionCaducadaSeRenuevaYSeRepiteUnaVez() = runBlocking {
        val s = Simulado { n, c -> if (n == 1) error(401, "sin_sesion") else todas(c) }
        val pedido = ClienteServidor(s).pide("Marca", filas(3), "EUR")

        assertEquals(1, s.renovaciones)
        assertEquals(2, s.cuerpos.size)
        assertNull(pedido.fallo)
        assertEquals(listOf(1, 2, 3), pedido.respuesta!!.picks.map { it.line })
    }

    @Test
    fun laSesionSoloSeRenuevaUnaVezPorTanda() = runBlocking {
        val s = Simulado { _, _ -> error(401, "sin_sesion") }
        val pedido = ClienteServidor(s).pide("Marca", filas(300), "EUR")

        // Una vez y se para: las tandas siguientes no salen.
        assertEquals(1, s.renovaciones)
        assertEquals(2, s.cuerpos.size)
        assertEquals(CodigoIa.SinSesion, (pedido.fallo as FalloIa.DelServidor).error.codigo)
        assertEquals((1..300).toList(), pedido.sinMirar)
    }

    @Test
    fun siNoSePuedeRenovarNoSeRepite() = runBlocking {
        val s = Simulado(renueva = false) { _, _ -> error(401, "sin_sesion") }
        val pedido = ClienteServidor(s).pide("Marca", filas(2), "EUR")

        assertEquals(1, s.cuerpos.size)
        assertEquals(AvisoServidor.SesionCaducada, AvisoServidor.de((pedido.fallo as FalloIa.DelServidor).error))
    }

    /** Sin respuesta no se sabe si Anthropic la ha cobrado: nunca se repite sola, ni se lanzan las siguientes. */
    @Test
    fun loQuePuedeEstarCobradoNoSeRepiteSolo() = runBlocking {
        for (falla in listOf<suspend () -> RespuestaHttp>({ throw IOException("tiempo agotado") }, { error(503, "ia_no_disponible") })) {
            val s = Simulado { _, _ -> falla() }
            val pedido = ClienteServidor(s).pide("Marca", filas(300), "EUR")

            assertEquals(1, s.cuerpos.size)
            assertEquals(0, s.renovaciones)
            assertNull(pedido.respuesta)
            assertEquals((1..300).toList(), pedido.sinMirar)
        }
    }

    @Test
    fun masDeDiezTandasEsperaSolaSinEnsenarError() = runBlocking {
        val esperas = mutableListOf<Long>()
        // La undécima llamada en un minuto: el servidor dice que espere 17 s.
        val s = Simulado { n, c -> if (n == 11) error(429, "demasiadas_seguidas", ",\"reintentar_en\":17") else todas(c) }
        val pedido = ClienteServidor(s) { esperas += it }.pide("Marca", filas(12), "EUR", maxFilas = 1)

        assertEquals(listOf(17_000L), esperas)
        assertEquals(13, s.cuerpos.size)
        assertNull(pedido.fallo)
        assertTrue(pedido.sinMirar.isEmpty())
        assertEquals((1..12).toList(), pedido.respuesta!!.picks.map { it.line }.sorted())
    }

    @Test
    fun laEsperaSeCancela() = runBlocking {
        val esperando = CompletableDeferred<Unit>()
        val s = Simulado { _, _ -> error(429, "demasiadas_seguidas", ",\"reintentar_en\":30") }
        val cliente = ClienteServidor(s) {
            esperando.complete(Unit)
            awaitCancellation()
        }
        val pidiendo = async(start = CoroutineStart.UNDISPATCHED) { cliente.pide("Marca", filas(3), "EUR") }
        withTimeout(5_000) { esperando.await() }
        pidiendo.cancel()

        assertTrue(pidiendo.isCancelled)
        assertEquals("no sale nada más", 1, s.cuerpos.size)
    }

    @Test
    fun siNoDejaDeDecirQueEspereSePara() = runBlocking {
        val s = Simulado { _, _ -> error(429, "demasiadas_seguidas", ",\"reintentar_en\":5") }
        val pedido = ClienteServidor(s) { }.pide("Marca", filas(2), "EUR")

        assertEquals(1 + ClienteServidor.MAX_ESPERAS, s.cuerpos.size)
        assertEquals(AvisoServidor.NoResponde, AvisoServidor.de((pedido.fallo as FalloIa.DelServidor).error))
    }

    @Test
    fun unaTandaDemasiadoGrandeSeParte() = runBlocking {
        // El servidor no admite más de 2 filas por llamada: la app parte hasta que caben.
        val s = Simulado { _, c -> if (lineas(c).size > 2) error(413, "demasiado_grande") else todas(c) }
        val pedido = ClienteServidor(s).pide("Marca", filas(7), "EUR")

        assertNull(pedido.fallo)
        assertEquals((1..7).toList(), pedido.respuesta!!.picks.map { it.line }.sorted())
        assertTrue(s.cuerpos.filter { lineas(it).size <= 2 }.flatMap { lineas(it) }.sorted() == (1..7).toList())
    }

    /** Pierde el acceso, se apaga o llega al límite a mitad: lo ya mirado se queda y el resto se marca a mano. */
    @Test
    fun aMitadDeUnArchivoLargoSeQuedaLoYaMirado() = runBlocking {
        for (codigo in listOf("sin_autorizar", "ia_desactivada", "limite_persona", "limite_total")) {
            val s = Simulado { n, c -> if (n == 2) error(402, codigo, ",\"queda_centimos\":0") else todas(c) }
            val pedido = ClienteServidor(s).pide("Marca", filas(30), "EUR", maxFilas = 10)

            assertEquals(codigo, 2, s.cuerpos.size)
            assertEquals(codigo, (1..10).toList(), pedido.respuesta!!.picks.map { it.line }.sorted())
            assertEquals(codigo, (11..30).toList(), pedido.sinMirar)
            assertEquals(codigo, codigo, (pedido.fallo as FalloIa.DelServidor).error.codigo.texto)
        }
    }

    @Test
    fun siLaIaNoQuiereSeSigueConLasDemas() = runBlocking {
        val s = Simulado { n, c -> if (n == 1) error(422, "ia_rechaza") else todas(c) }
        val pedido = ClienteServidor(s).pide("Marca", filas(20), "EUR", maxFilas = 10)

        assertEquals(2, s.cuerpos.size)
        assertEquals((1..10).toList(), pedido.sinMirar)
        assertEquals((11..20).toList(), pedido.respuesta!!.picks.map { it.line }.sorted())
    }

    @Test
    fun unCodigoDesconocidoNoCierraLaApp() = runBlocking {
        for (r in listOf(RespuestaHttp(418, "{\"error\":{\"codigo\":\"algo_nuevo\"}}"), RespuestaHttp(502, "<html>"), RespuestaHttp(200, "no es json"))) {
            val pedido = ClienteServidor(Simulado { _, _ -> r }).pide("Marca", filas(2), "EUR")
            assertNull(pedido.respuesta)
            assertNotNull(pedido.fallo)
            assertEquals(listOf(1, 2), pedido.sinMirar)
        }
    }

    @Test
    fun loQueDevuelveSeCompruebaComoConLaClavePropia() = runBlocking {
        // Una fila que no se envió, un ingreso y un tipo raro se tiran.
        val s = Simulado { _, _ ->
            RespuestaHttp(
                200,
                "{\"entendida\":true,\"filas\":[{\"fila\":1,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"},{\"fila\":99,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"},{\"fila\":2,\"tipo\":\"otro\",\"seguridad\":\"alta\"}],\"descartadas\":0,\"queda_centimos\":10}",
            )
        }
        val pedido = ClienteServidor(s).pide("Marca", filas(2), "EUR")

        assertEquals(listOf(1), pedido.respuesta!!.picks.map { it.line })
        assertEquals(2, pedido.respuesta!!.discarded)
    }

    @Test
    fun elEstadoYElPanelRenuevanLaSesionUnaVez() = runBlocking {
        var n = 0
        val s = Simulado(alRpc = { _, _ -> if (n++ == 0) RespuestaHttp(401, "{}") else RespuestaHttp(200, "{\"autorizada\":false}") }) { _, _ -> error(500, "x") }
        assertEquals(EstadoServidor.SinAcceso, ClienteServidor(s).estado())
        assertEquals(1, s.renovaciones)
        assertEquals(2, s.llamadasRpc.size)
    }

    @Test
    fun unEstadoQueNoSeLeeNoEsSinAcceso() = runBlocking {
        for (r in listOf(RespuestaHttp(500, "{\"autorizada\":false}"), RespuestaHttp(200, "{}"), RespuestaHttp(200, "<html>"))) {
            assertNull(ClienteServidor(Simulado(alRpc = { _, _ -> r }) { _, _ -> error(500, "x") }).estado())
        }
        assertNull(ClienteServidor(Simulado(alRpc = { _, _ -> throw IOException("sin red") }) { _, _ -> error(500, "x") }).estado())
    }

    @Test
    fun aQuienNoEsElDuenoNoSeLeDaElPanel() = runBlocking {
        val s = Simulado(alRpc = { _, _ -> RespuestaHttp(403, "{\"code\":\"42501\",\"message\":\"permission denied\"}") }) { _, _ -> error(500, "x") }
        assertNull(ClienteServidor(s).panel())
        assertEquals(RespuestaPanel.NoSeHaPodido, ClienteServidor(s).darAcceso("lucia", 2000))
        assertNull(ClienteServidor(s).interruptor(false))
    }

    @Test
    fun losErroresDelPanelSeDistinguen() = runBlocking {
        for (codigo in listOf("no_existe", "ya_tiene_acceso", "cantidad_no_valida")) {
            val s = Simulado(alRpc = { _, _ -> RespuestaHttp(200, "{\"error\":\"$codigo\"}") }) { _, _ -> error(500, "x") }
            assertEquals(RespuestaPanel.Error(codigo), ClienteServidor(s).darAcceso("lucai", 2000))
        }
        var args: JsonObject? = null
        val s = Simulado(alRpc = { _, a -> args = a; RespuestaHttp(200, "{\"id\":\"00000000-0000-4000-8000-000000000009\",\"nombre\":null}") }) { _, _ -> error(500, "x") }
        assertEquals(RespuestaPanel.Hecho, ClienteServidor(s).darAcceso("  lucia ", 2000))
        assertEquals("lucia", args!!["p_usuario"]!!.jsonPrimitive.content)
        assertEquals("2000", args!!["p_tope_centimos"]!!.jsonPrimitive.content)
    }

    /** Las filas, la petición y las claves no salen en registros ni en informes: los fallos solo llevan el código. */
    @Test
    fun niLasFilasNiLaPeticionLleganAUnFalloNiAUnRegistro() = runBlocking {
        val inventado = "NETFLIX-INVENTADO-17"
        val s = Simulado { _, _ -> RespuestaHttp(503, "{\"error\":{\"codigo\":\"ia_no_disponible\",\"detalle\":\"$inventado\"}}") }
        val pedido = ClienteServidor(s).pide("Marca $inventado", listOf(fila(1, inventado)), "EUR")
        assertFalse(pedido.fallo.toString().contains(inventado))
        assertFalse(lineaDeError("ia", IllegalStateException("concepto $inventado")).contains(inventado))
        // Ni el cliente del servidor ni el modelo escriben en el registro.
        for (ruta in listOf("src/main/java/com/savethemoney/android/data/IaServidor.kt", "src/main/java/com/savethemoney/android/ui/IaModel.kt")) {
            val codigo = File(ruta).readText()
            for (prohibido in listOf("Log.", "println", "registrarError", "printStackTrace")) assertFalse("$ruta: $prohibido", codigo.contains(prohibido))
        }
    }
}
