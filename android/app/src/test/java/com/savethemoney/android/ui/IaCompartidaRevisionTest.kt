package com.savethemoney.android.ui

import com.savethemoney.android.R
import com.savethemoney.android.data.AiFailure
import com.savethemoney.android.data.AiRequest
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.CodigoIa
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.EleccionIa
import com.savethemoney.android.data.ErrorIa
import com.savethemoney.android.data.FalloIa
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.RespuestaHttp
import com.savethemoney.android.data.TransporteIa
import com.savethemoney.android.data.TransporteServidor
import com.savethemoney.android.data.Via
import com.savethemoney.android.ui.screens.noPodemosCargar
import com.savethemoney.android.ui.screens.sinReintentar
import com.savethemoney.android.ui.screens.textoPropia
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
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
import javax.crypto.KeyGenerator

/**
 * Lo que pidió la revisión del PR 235 (ORC-550), regla a regla: sin permiso o sin saber el estado no sale nada por el
 * servidor; al cambiar de cuenta se corta lo que va y ninguna tanda sale con la sesión de otra; «Usar mi clave» vale para
 * una importación; la clave propia va con su cuenta; «Reintentar» solo manda lo que quedó sin mirar. Cada prueba cuenta
 * las llamadas: si se quita la regla, falla. Servidor simulado, sin clave real; datos inventados.
 */
class IaCompartidaRevisionTest {
    private val clave = "sk-ant-api03-clave-inventada-de-prueba-k7Qm"
    private val dia = LocalDate.of(2026, 12, 17)
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private val conAcceso = "{\"autorizada\":true,\"activa\":true,\"es_dueno\":false,\"tope_centimos\":2000,\"gastado_centimos\":880,\"queda_centimos\":1120,\"limita\":\"persona\",\"mes\":\"2026-12\",\"renueva\":\"2027-01-01T00:00:00Z\"}"

    /**
     * Dos suscripciones, una en cada tanda de 150 ([AiRequest.chunks] junta las filas de un mismo comercio): Netflix (1 y 2)
     * va con las 148 compras de relleno, y Spotify (151 y 152), en la segunda.
     */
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

    private fun lineas(cuerpo: String) = Json.parseToJsonElement(cuerpo).jsonObject["filas"]!!.jsonArray.map { it.jsonObject["fila"]!!.jsonPrimitive.content.toInt() }

    /** Lo que contesta la función: las de [suscripcion] que vayan en la tanda. */
    private fun propone(cuerpo: String): RespuestaHttp {
        val f = lineas(cuerpo).filter { it in suscripcion }.joinToString(",") { "{\"fila\":$it,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" }
        return RespuestaHttp(200, "{\"entendida\":true,\"filas\":[$f],\"descartadas\":0,\"queda_centimos\":1120}")
    }

    /** El servidor: `ia_estado` dice [estado]; cada llamada a `ia-importar` se apunta con la cuenta cuyo token lleva. */
    private class Servidor(var estado: String, val alImportar: suspend (Int, String) -> RespuestaHttp) : TransporteServidor {
        val cuerpos = mutableListOf<String>()

        /** La cuenta de la sesión que tiene el transporte ahora (la del token). */
        @Volatile var sesion = "cuenta-a"
        val tokens = mutableListOf<String>()
        override suspend fun rpc(nombre: String, argumentos: JsonObject) = RespuestaHttp(200, estado)
        override suspend fun importar(cuerpo: String): RespuestaHttp {
            synchronized(cuerpos) {
                cuerpos += cuerpo
                tokens += sesion
            }
            return alImportar(cuerpos.size, cuerpo)
        }
        override suspend fun renuevaSesion() = true
    }

    private class Propia : TransporteIa {
        var llamadas = 0
        override suspend fun envia(clave: String, cuerpo: String): RespuestaHttp {
            llamadas++
            // Anthropic acepta la clave al comprobarla; lo demás no importa: solo se cuentan las llamadas.
            return RespuestaHttp(200, "{}")
        }
    }

    private fun modelo(servidor: TransporteServidor?, propia: TransporteIa = Propia(), almacen: AlmacenEnMemoria = AlmacenEnMemoria()) =
        IaModel(ClaveIa(almacen) { aes }, propia, servidor, AlmacenEnMemoria()) { dia }

    /** Guarda [clave] como lo hacía la app antes de ORC-550: sin cuenta, con su permiso. */
    private fun claveDeAntes(almacen: AlmacenEnMemoria) {
        val c = ClaveIa(almacen) { aes }.apply { cuenta = "x" }
        assertTrue(c.guarda(clave, dia))
        c.permiso = true
        for (n in listOf("clave", "comprobada", "permiso")) almacen.valores[n] = almacen.valores.remove("$n.x")!!
    }

    // ---- 1.1 y 1.2: nada sale por el servidor sin permiso ni sin saber el estado ----

    @Test
    fun sinElPermisoDelServidorNoSeLlamaAunqueLaPantallaLoPida() = runBlocking {
        val servidor = Servidor(conAcceso) { _, c -> propone(c) }
        val ia = modelo(servidor)
        ia.cuenta = "cuenta-a"
        ia.cargaEstado()
        assertEquals(Via.Compartida, ia.via)
        assertFalse(ia.permisoServidor)

        val pedido = ia.pide("Marca mis suscripciones", filas(3), "EUR", Via.Compartida) { _, _ -> }
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
        pet.pide(ia, filas(3), "EUR", emptyList(), Via.Compartida) { emptySet() }

        assertEquals("sin permiso no sale nada", 0, servidor.cuerpos.size)
        assertNull(pedido.respuesta)
        assertEquals(listOf(1, 2, 3), pedido.sinMirar)
        // Con el permiso, sí: la prueba no pasa por no llamar nunca.
        ia.cambiaPermisoServidor(true)
        ia.pide("Marca mis suscripciones", filas(3), "EUR", Via.Compartida) { _, _ -> }
        assertEquals(1, servidor.cuerpos.size)
    }

    @Test
    fun conElEstadoSinLeerNoSaleNadaNiPorElServidorNiConSuClave() = runBlocking {
        val servidor = Servidor("no es json") { _, c -> propone(c) }
        val propia = Propia()
        val ia = modelo(servidor, propia)
        ia.cuenta = "cuenta-a"
        ia.comprueba(clave)
        ia.cambiaPermiso(true)
        ia.elige(EleccionIa.Compartida)
        ia.cambiaPermisoServidor(true)
        propia.llamadas = 0
        ia.cargaEstado()
        assertEquals(Via.NoSeSabe, ia.via)

        // Aunque la pantalla pidiera por la compartida, o pasara la vía que tiene.
        ia.pide("Marca", filas(3), "EUR", Via.Compartida) { _, _ -> }
        ia.pide("Marca", filas(3), "EUR", Via.NoSeSabe) { _, _ -> }
        ia.pide("Marca", filas(3), "EUR", Via.Retirada) { _, _ -> }
        PeticionIa().apply { texto = "Marca" }.pide(ia, filas(3), "EUR", emptyList()) { emptySet() }

        assertEquals(0, servidor.cuerpos.size)
        assertEquals("tampoco se pasa a su clave", 0, propia.llamadas)
    }

    // ---- 1.3: al cambiar de cuenta se corta lo que va por la compartida ----

    @Test
    fun alCambiarDeCuentaNingunaTandaSaleConLaSesionDeLaOtra() = runBlocking {
        for (comoSale in listOf("otra cuenta", "cerrar sesión")) {
            val primera = CompletableDeferred<Unit>()
            val suelta = CompletableDeferred<Unit>()
            val servidor = Servidor(conAcceso) { n, c ->
                if (n == 1) {
                    primera.complete(Unit)
                    // La primera tanda ya ha salido y acaba cuando quiere, como una red lenta.
                    withContext(NonCancellable) { suelta.await() }
                }
                propone(c)
            }
            val ia = modelo(servidor)
            ia.cuenta = "cuenta-a"
            ia.cargaEstado()
            ia.cambiaPermisoServidor(true)
            val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }

            val pidiendo = launch(Dispatchers.Default) { pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() } }
            withTimeout(5_000) { primera.await() }
            // Sale la cuenta y, con el token ya de otra, la primera tanda contesta.
            if (comoSale == "otra cuenta") ia.entraOtraVez() else ia.borra()
            servidor.sesion = "cuenta-b"
            ia.cuenta = "cuenta-b"
            suelta.complete(Unit)
            withTimeout(5_000) { pidiendo.join() }

            assertEquals(comoSale, 1, servidor.cuerpos.size)
            assertEquals(comoSale, listOf("cuenta-a"), servidor.tokens)
            assertFalse(comoSale, pet.pensando)
            assertNull(comoSale, pet.propuesta)
        }
    }

    // ---- 1.4: «Usar mi clave» vale para esta importación ----

    @Test
    fun usarMiClaveTrasUnLimiteValeSoloParaEstaImportacion() = runBlocking {
        val ia = modelo(Servidor(conAcceso) { _, _ -> RespuestaHttp(402, "{\"error\":{\"codigo\":\"limite_persona\",\"queda_centimos\":0}}") })
        ia.cuenta = "cuenta-a"
        ia.comprueba(clave)
        ia.elige(EleccionIa.Compartida)
        ia.cargaEstado()
        val esta = PeticionIa()
        assertEquals(Via.Compartida, esta.via(ia))

        esta.conMiClave = true

        assertEquals(Via.Propia, esta.via(ia))
        assertEquals("lo elegido en Ajustes no cambia", EleccionIa.Compartida, ia.eleccion)
        assertEquals("la importación siguiente vuelve a la compartida", Via.Compartida, PeticionIa().via(ia))
        esta.otrasFilas()
        assertEquals("otro archivo, también", Via.Compartida, esta.via(ia))
    }

    // ---- 1.5: la clave propia y su permiso van con su cuenta ----

    @Test
    fun siEntraOtraCuentaNoHeredaLaClaveNiSuPermisoYSiVuelveLaMismaLosConserva() = runBlocking {
        val almacen = AlmacenEnMemoria()
        val ia = modelo(null, almacen = almacen)
        ia.cuenta = "cuenta-a"
        ia.comprueba(clave)
        ia.cambiaPermiso(true)

        // El servidor rechaza la sesión (sin borrar nada) y entra otra cuenta.
        ia.cuenta = null
        ia.entraOtraVez()
        ia.cuenta = "cuenta-b"
        assertFalse(ia.guardada)
        assertFalse(ia.permiso)
        assertNull(ia.comprobada)

        // Vuelve la primera: lo suyo sigue ahí.
        ia.entraOtraVez()
        ia.cuenta = "cuenta-a"
        assertTrue(ia.guardada)
        assertEquals("k7Qm", ia.final)
        assertTrue(ia.permiso)
    }

    @Test
    fun unaClaveDeAntesSeQuedaConLaCuentaQueTieneLaSesionAbiertaAlActualizar() = runBlocking {
        val almacen = AlmacenEnMemoria()
        claveDeAntes(almacen)
        // Se abre la app actualizada con la sesión que ya había.
        val ia = modelo(null, almacen = almacen)
        ia.cuenta = "cuenta-a"

        assertTrue(ia.guardada)
        assertTrue(ia.permiso)
        assertNull("ya no queda sin cuenta", almacen.valores["clave"])
        ia.entraOtraVez()
        ia.cuenta = "cuenta-b"
        assertFalse("otra cuenta no la ve", ia.guardada)
    }

    @Test
    fun unaClaveDeAntesDeLaQueNoSeSabeDeQuienEsSeBorra() = runBlocking {
        // Sin sesión al abrir la app actualizada, o entrando con usuario y contraseña: no se sabe de quién era.
        for (alAbrir in listOf("sin sesión", "entra con contraseña")) {
            val almacen = AlmacenEnMemoria()
            claveDeAntes(almacen)
            val ia = modelo(null, almacen = almacen)
            if (alAbrir == "sin sesión") ia.cuenta = null else ia.entraOtraVez()
            ia.cuenta = "cuenta-b"

            assertFalse(alAbrir, ia.guardada)
            assertFalse(alAbrir, ia.permiso)
            assertTrue(alAbrir, almacen.valores.isEmpty())
        }
    }

    // ---- 3.1: «Reintentar» solo manda lo que quedó sin mirar ----

    @Test
    fun reintentarTrasUnaRespuestaAMediasSoloMandaLoQueFaltaYLoJunta() = runBlocking {
        var segundaFalla = true
        val servidor = Servidor(conAcceso) { n, c ->
            if (n == 2 && segundaFalla) RespuestaHttp(503, "{\"error\":{\"codigo\":\"ia_no_disponible\"}}") else propone(c)
        }
        val ia = modelo(servidor)
        ia.cuenta = "cuenta-a"
        ia.cargaEstado()
        ia.cambiaPermisoServidor(true)
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }

        pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() }
        assertEquals(listOf(151, 152), lineas(servidor.cuerpos[1]))
        assertEquals(EstadoIa.Parcial(listOf(151, 152), FalloIa.DelServidor(ErrorIa(CodigoIa.IaNoDisponible))), pet.estado)
        assertEquals(setOf(1, 2), pet.propuesta!!.lineas)

        segundaFalla = false
        pet.pide(ia, filas(), "EUR", emptyList(), loQueFalta = true) { emptySet() }

        assertEquals("una llamada más, no dos", 3, servidor.cuerpos.size)
        assertEquals("solo las que faltaban", listOf(151, 152), lineas(servidor.cuerpos[2]))
        assertEquals(EstadoIa.Nada, pet.estado)
        assertEquals("lo de antes y lo nuevo, juntos", suscripcion, pet.propuesta!!.lineas)
        assertEquals("sin repetir ninguna", 4, pet.propuesta!!.pagos.sumOf { it.lineas.size })

        // «Pedir otra cosa» cambia lo que se pide: sale todo.
        pet.texto = "Marca los recibos"
        pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() }
        assertEquals(5, servidor.cuerpos.size)
        assertEquals((1..152).toList(), servidor.cuerpos.drop(3).flatMap(::lineas).sorted())
    }

    @Test
    fun reintentarSinNadaAMediasLoMandaTodo() = runBlocking {
        var falla = true
        val servidor = Servidor(conAcceso) { _, c -> if (falla) RespuestaHttp(503, "") else propone(c) }
        val ia = modelo(servidor)
        ia.cuenta = "cuenta-a"
        ia.cargaEstado()
        ia.cambiaPermisoServidor(true)
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
        pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() }
        // Un 503 sin JSON: «La IA no responde», que para; no se mira nada.
        assertEquals(CodigoIa.IaNoDisponible, ((pet.estado as EstadoIa.Fallo).fallo as FalloIa.DelServidor).error.codigo)

        falla = false
        pet.pide(ia, filas(), "EUR", emptyList(), loQueFalta = true) { emptySet() }

        assertEquals((1..152).toList(), servidor.cuerpos.drop(1).flatMap(::lineas).sorted())
        assertEquals(suscripcion, pet.propuesta!!.lineas)
    }

    /** Anthropic de mentira para la clave propia: apunta las filas de cada tanda y propone las de [suscripcion]. */
    private inner class Anthropic : TransporteIa {
        val tandas = mutableListOf<List<Int>>()
        override suspend fun envia(clave: String, cuerpo: String): RespuestaHttp {
            val l = Regex("""\\"fila\\":(\d+)""").findAll(cuerpo).map { it.groupValues[1].toInt() }.toList()
            // Sin filas es la comprobación de la clave: Anthropic la acepta.
            if (l.isEmpty()) return RespuestaHttp(200, "{}")
            tandas += l
            val f = l.filter { it in suscripcion }.joinToString(",") { "{\"fila\":$it,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" }
            val json = "{\"entendida\":true,\"filas\":[$f]}"
            return RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(json)}}]}")
        }
    }

    /** La compartida corta en la segunda tanda: queda Netflix mirado y Spotify (151 y 152) sin mirar. */
    private suspend fun aMedias(ia: IaModel, servidor: Servidor, pet: PeticionIa, fallo: FalloIa = FalloIa.DelServidor(ErrorIa(CodigoIa.IaNoDisponible))) {
        ia.cuenta = "cuenta-a"
        ia.cargaEstado()
        ia.cambiaPermisoServidor(true)
        pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() }
        assertEquals(2, servidor.cuerpos.size)
        assertEquals(EstadoIa.Parcial(listOf(151, 152), fallo), pet.estado)
    }

    /** 2.a: «Reintentar» junto a la propuesta a medias, como lo pide la pantalla, manda solo lo que falta. */
    @Test
    fun reintentarJuntoALaPropuestaSoloMandaLoQueFalta() = runBlocking {
        var corta = true
        val servidor = Servidor(conAcceso) { n, c -> if (n == 2 && corta) RespuestaHttp(503, "") else propone(c) }
        val ia = modelo(servidor)
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
        aMedias(ia, servidor, pet)

        corta = false
        pet.pide(ia, filas(), "EUR", emptyList(), loQueFalta = true) { emptySet() }

        assertEquals("una llamada más, con las dos que faltaban", listOf(listOf(151, 152)), servidor.cuerpos.drop(2).map(::lineas))
        assertEquals(EstadoIa.Nada, pet.estado)
        assertEquals(suscripcion, pet.propuesta!!.lineas)
    }

    /** Con otras filas (se ha quitado una), lo mirado ya no vale: aunque sea «Reintentar», sale todo. */
    @Test
    fun reintentarConOtrasFilasLoMandaTodo() = runBlocking {
        var corta = true
        val servidor = Servidor(conAcceso) { n, c -> if (n == 2 && corta) RespuestaHttp(503, "") else propone(c) }
        val ia = modelo(servidor)
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
        aMedias(ia, servidor, pet)

        corta = false
        servidor.cuerpos.clear()
        pet.pide(ia, filas(151), "EUR", emptyList(), loQueFalta = true) { emptySet() }
        assertEquals((1..151).toList(), servidor.cuerpos.flatMap(::lineas).sorted())
    }

    /**
     * «Pedir otra cosa» lo manda todo, también con el mismo texto: es una petición nueva, no un reintento. Lo mismo con
     * «Enviar» tras un corte: solo «Reintentar» y «Usar mi clave» aprovechan lo ya mirado.
     */
    @Test
    fun pedirOtraCosaConElMismoTextoLoMandaTodo() = runBlocking {
        for (otraCosa in listOf(true, false)) {
            var corta = true
            val servidor = Servidor(conAcceso) { n, c -> if (n == 2 && corta) RespuestaHttp(503, "") else propone(c) }
            val ia = modelo(servidor)
            val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
            aMedias(ia, servidor, pet)

            corta = false
            pet.pidiendoOtra = otraCosa
            pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() }

            assertEquals("todas otra vez, en dos tandas", (1..152).toList(), servidor.cuerpos.drop(2).flatMap(::lineas).sorted())
            assertEquals(4, servidor.cuerpos.size)
            assertEquals(EstadoIa.Nada, pet.estado)
            assertEquals(suscripcion, pet.propuesta!!.lineas)
        }
    }

    /** 2.b: «Usar mi clave» tras un corte a mitad paga solo lo que falta, y lo junta con lo de la compartida. */
    @Test
    fun usarMiClaveTrasUnCorteAMitadSoloPagaLoQueFalta() = runBlocking {
        val anthropic = Anthropic()
        val servidor = Servidor(conAcceso) { n, c -> if (n == 2) RespuestaHttp(402, "{\"error\":{\"codigo\":\"limite_persona\",\"queda_centimos\":0}}") else propone(c) }
        val ia = modelo(servidor, anthropic)
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
        ia.cuenta = "cuenta-a"
        ia.comprueba(clave)
        ia.cambiaPermiso(true)
        ia.elige(EleccionIa.Compartida)
        ia.cambiaPermisoServidor(true)
        ia.cargaEstado()
        pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() }
        assertTrue(pet.estado is EstadoIa.Parcial)

        // Como `usarPropia` en Pantalla32.
        pet.conMiClave = true
        pet.pide(ia, filas(), "EUR", emptyList(), loQueFalta = true) { emptySet() }

        assertEquals(listOf(listOf(151, 152)), anthropic.tandas)
        assertEquals(2, servidor.cuerpos.size)
        assertEquals(suscripcion, pet.propuesta!!.lineas)
        assertEquals(EstadoIa.Nada, pet.estado)
    }

    /** 2.c: cancelar el reintento no pierde lo ya mirado: el siguiente sigue mandando solo lo que falta. */
    @Test
    fun cancelarUnReintentoConservaLoYaMirado() = runBlocking {
        val salida = CompletableDeferred<Unit>()
        var corta = true
        val servidor = Servidor(conAcceso) { n, c ->
            when {
                n == 2 && corta -> RespuestaHttp(503, "")
                n == 3 -> {
                    salida.complete(Unit)
                    kotlinx.coroutines.awaitCancellation()
                }
                else -> propone(c)
            }
        }
        val ia = modelo(servidor)
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
        aMedias(ia, servidor, pet)
        val antes = pet.estado
        corta = false

        val reintento = launch(Dispatchers.Default) { pet.pide(ia, filas(), "EUR", emptyList(), loQueFalta = true) { emptySet() } }
        withTimeout(5_000) { salida.await() }
        pet.cancela()
        withTimeout(5_000) { reintento.join() }
        // Lo mirado antes sigue a medias, con «Reintentar»; el corte ya no es el de la tanda que falló.
        assertEquals("sigue a medias", EstadoIa.Parcial((antes as EstadoIa.Parcial).sinMirar, null), pet.estado)
        assertEquals(setOf(1, 2), pet.propuesta!!.lineas)

        pet.pide(ia, filas(), "EUR", emptyList(), loQueFalta = true) { emptySet() }

        assertEquals(listOf(listOf(151, 152), listOf(151, 152)), servidor.cuerpos.drop(2).map(::lineas))
        assertEquals(suscripcion, pet.propuesta!!.lineas)
    }

    // ---- A medias tras un límite, la IA apagada o sin acceso: «Usar mi clave», no «Reintentar» ----

    /** Los tres cortes en los que «Reintentar» no serviría, con lo que contesta el servidor en la segunda tanda. */
    private val cortes = listOf(
        Triple(CodigoIa.LimitePersona, 402, "{\"error\":{\"codigo\":\"limite_persona\",\"queda_centimos\":0}}"),
        Triple(CodigoIa.LimiteTotal, 402, "{\"error\":{\"codigo\":\"limite_total\",\"queda_centimos\":0}}"),
        Triple(CodigoIa.IaDesactivada, 403, "{\"error\":{\"codigo\":\"ia_desactivada\"}}"),
        Triple(CodigoIa.SinAutorizar, 403, "{\"error\":{\"codigo\":\"sin_autorizar\"}}"),
    )

    /**
     * Con su clave guardada, junto a la propuesta a medias sale «Usar mi clave» (no «Reintentar»), y tocarlo paga solo las
     * filas que faltan, con su clave, y lo junta con lo de la compartida.
     */
    @Test
    fun aMediasTrasUnCorteSinReintentarConClaveSaleUsarMiClaveYSoloPagaLoQueFalta() = runBlocking {
        for ((codigo, http, cuerpo) in cortes) {
            val anthropic = Anthropic()
            val servidor = Servidor(conAcceso) { n, c -> if (n == 2) RespuestaHttp(http, cuerpo) else propone(c) }
            val ia = modelo(servidor, anthropic)
            val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
            ia.cuenta = "cuenta-a"
            ia.comprueba(clave)
            ia.cambiaPermiso(true)
            ia.elige(EleccionIa.Compartida)
            ia.cambiaPermisoServidor(true)
            ia.cargaEstado()
            pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() }

            val parcial = pet.estado as EstadoIa.Parcial
            assertEquals(codigo.name, listOf(151, 152), parcial.sinMirar)
            val aviso = sinReintentar(parcial.fallo)
            assertTrue("$codigo: sin «Reintentar»", aviso != null)
            assertEquals(codigo.name, R.string.ia_usar_mi_clave, textoPropia(aviso!!, ia.guardada))

            pet.conMiClave = true
            pet.pide(ia, filas(), "EUR", emptyList(), loQueFalta = true) { emptySet() }

            assertEquals(codigo.name, listOf(listOf(151, 152)), anthropic.tandas)
            assertEquals(codigo.name, 2, servidor.cuerpos.size)
            assertEquals(codigo.name, suscripcion, pet.propuesta!!.lineas)
            assertEquals(codigo.name, EstadoIa.Nada, pet.estado)
        }
    }

    /** Sin clave propia, lo de TEXTOS.md: «Poner mi clave» si ya no tiene acceso; «Usar mi propia clave» en los demás. */
    @Test
    fun aMediasTrasUnCorteSinReintentarSinClaveSaleLoDeTextos() = runBlocking {
        val esperado = mapOf(
            CodigoIa.LimitePersona to R.string.ia_usar_mi_propia_clave,
            CodigoIa.LimiteTotal to R.string.ia_usar_mi_propia_clave,
            CodigoIa.IaDesactivada to R.string.ia_usar_mi_propia_clave,
            CodigoIa.SinAutorizar to R.string.ia_poner_mi_clave,
        )
        for ((codigo, http, cuerpo) in cortes) {
            val propia = Propia()
            val servidor = Servidor(conAcceso) { n, c -> if (n == 2) RespuestaHttp(http, cuerpo) else propone(c) }
            val ia = modelo(servidor, propia)
            val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
            aMedias(ia, servidor, pet, FalloIa.DelServidor(ErrorIa.lee(cuerpo, http = http)))

            assertFalse(ia.guardada)
            val aviso = sinReintentar((pet.estado as EstadoIa.Parcial).fallo)
            assertTrue("$codigo: sin «Reintentar»", aviso != null)
            assertEquals(codigo.name, esperado[codigo], textoPropia(aviso!!, ia.guardada))
            assertEquals("sin clave no se llama a Anthropic", 0, propia.llamadas)
        }
    }

    /** En los demás cortes (la IA no responde, sin conexión, Anthropic ocupada) sí sale «Reintentar». */
    @Test
    fun enLosDemasCortesSaleReintentar() {
        for (fallo in listOf(
            FalloIa.DelServidor(ErrorIa(CodigoIa.IaNoDisponible)),
            FalloIa.DelServidor(ErrorIa(CodigoIa.DemasiadasSeguidas)),
            FalloIa.DelServidor(ErrorIa(CodigoIa.SinSesion)),
            FalloIa.SinConexion,
            FalloIa.DeLaApi(AiFailure.Busy(null)),
            null,
        )) {
            assertNull(fallo.toString(), sinReintentar(fallo))
        }
    }

    // ---- Sin conexión en Ajustes › IA: «tu gasto» solo si la última vez tenía acceso ----

    @Test
    fun sinConexionSoloSeHablaDeTuGastoSiLaUltimaVezTeniaAcceso() = runBlocking {
        val sinAcceso = "{\"autorizada\":false}"
        val servidor = Servidor(sinAcceso) { _, c -> propone(c) }
        val ia = modelo(servidor)
        ia.cuenta = "cuenta-a"

        // Nunca se ha podido leer: nada que dé a entender que hay una clave compartida.
        servidor.estado = "no es json"
        ia.cargaEstado()
        assertEquals(Carga.NoSeSabe, ia.estado)
        assertEquals(R.string.ia_no_podemos_cargar, noPodemosCargar(ia.teniaAcceso))

        // Sin acceso la última vez: tampoco.
        servidor.estado = sinAcceso
        ia.cargaEstado()
        servidor.estado = "no es json"
        ia.cargaEstado()
        assertEquals(R.string.ia_no_podemos_cargar, noPodemosCargar(ia.teniaAcceso))

        // Con acceso la última vez: «No podemos cargar tu gasto.», también al volver a esa cuenta.
        servidor.estado = conAcceso
        ia.cargaEstado()
        servidor.estado = "no es json"
        ia.cargaEstado()
        assertEquals(R.string.ia_no_podemos_cargar_gasto, noPodemosCargar(ia.teniaAcceso))
        ia.entraOtraVez()
        ia.cuenta = "cuenta-b"
        assertEquals("otra cuenta no lo hereda", R.string.ia_no_podemos_cargar, noPodemosCargar(ia.teniaAcceso))
        ia.entraOtraVez()
        ia.cuenta = "cuenta-a"
        assertEquals(R.string.ia_no_podemos_cargar_gasto, noPodemosCargar(ia.teniaAcceso))
    }

    // ---- 4.2: el interruptor no acepta un segundo toque mientras va el primero ----

    @Test
    fun dosToquesSeguidosEnElInterruptorMandanUnaSolaLlamada() = runBlocking {
        val suelta = CompletableDeferred<Unit>()
        var llamadas = 0
        val panel = "{\"activa\":true,\"clave_rechazada\":false,\"tope_total_centimos\":10000,\"gastado_total_centimos\":0,\"queda_total_centimos\":10000,\"mes\":\"2026-12\",\"renueva\":\"2027-01-01T00:00:00Z\",\"personas\":[]}"
        val servidor = object : TransporteServidor {
            override suspend fun rpc(nombre: String, argumentos: JsonObject): RespuestaHttp {
                if (nombre != "ia_interruptor") return RespuestaHttp(200, panel)
                llamadas++
                suelta.await()
                return RespuestaHttp(200, "{\"activa\":false}")
            }
            override suspend fun importar(cuerpo: String) = error("no se importa")
            override suspend fun renuevaSesion() = true
        }
        val ia = modelo(servidor)
        ia.cuenta = "cuenta-a"
        ia.cargaPanel()

        val primero = launch(Dispatchers.Default) { ia.interruptor(false) }
        withTimeout(5_000) { while (llamadas == 0) yield() }
        assertTrue(ia.cambiandoInterruptor)
        ia.interruptor(true)
        suelta.complete(Unit)
        primero.join()

        assertEquals(1, llamadas)
        assertEquals(false, (ia.panel as Carga.Lista).valor.activa)
    }

    /** N5: si se cambia de cuenta con el interruptor en vuelo y falla, no se da la vuelta al panel de la otra cuenta. */
    @Test
    fun elInterruptorNoTocaElPanelDeOtraCuenta() = runBlocking {
        val suelta = CompletableDeferred<Unit>()
        val enVuelo = CompletableDeferred<Unit>()
        var activa = true
        fun panel() = "{\"activa\":$activa,\"clave_rechazada\":false,\"tope_total_centimos\":10000,\"gastado_total_centimos\":0,\"queda_total_centimos\":10000,\"mes\":\"2026-12\",\"renueva\":\"2027-01-01T00:00:00Z\",\"personas\":[]}"
        val servidor = object : TransporteServidor {
            override suspend fun rpc(nombre: String, argumentos: JsonObject): RespuestaHttp {
                if (nombre != "ia_interruptor") return RespuestaHttp(200, panel())
                enVuelo.complete(Unit)
                suelta.await()
                return RespuestaHttp(500, "")
            }
            override suspend fun importar(cuerpo: String) = error("no se importa")
            override suspend fun renuevaSesion() = true
        }
        val ia = modelo(servidor)
        ia.cuenta = "cuenta-a"
        ia.cargaPanel()

        val toque = launch(Dispatchers.Default) { ia.interruptor(false) }
        try {
            withTimeout(5_000) { enVuelo.await() }
            // Entra otra cuenta, que tiene la clave apagada.
            ia.cuenta = "cuenta-b"
            activa = false
            ia.cargaPanel()
        } finally {
            suelta.complete(Unit)
        }
        withTimeout(5_000) { toque.join() }

        assertEquals("el panel de la otra cuenta sigue como lo leyó", false, (ia.panel as Carga.Lista).valor.activa)
    }
}
