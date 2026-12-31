package com.savethemoney.android.ui

import com.savethemoney.android.R
import com.savethemoney.android.data.AiRequest
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.CodigoIa
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.EleccionIa
import com.savethemoney.android.data.EstadoServidor
import com.savethemoney.android.data.FalloIa
import com.savethemoney.android.data.InMemoryBackend
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.RespuestaHttp
import com.savethemoney.android.data.TransporteIa
import com.savethemoney.android.data.TransporteServidor
import com.savethemoney.android.data.Username
import com.savethemoney.android.data.Via
import com.savethemoney.android.ui.screens.resumenIa
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import javax.crypto.KeyGenerator

/**
 * La clave compartida en el modelo (ORC-550): qué clave se usa, el permiso del servidor por cuenta, el modo demo y que
 * una respuesta vieja no pise otra más nueva. Servidor simulado, sin clave real; datos inventados.
 */
class IaCompartidaTest {
    private val clave = "sk-ant-api03-clave-inventada-de-prueba-k7Qm"
    private val dia = LocalDate.of(2026, 12, 17)
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private val conAcceso = "{\"autorizada\":true,\"activa\":true,\"es_dueno\":false,\"tope_centimos\":2000,\"gastado_centimos\":880,\"queda_centimos\":1120,\"limita\":\"persona\",\"mes\":\"2026-12\",\"renueva\":\"2027-01-01\"}"
    private val sinAcceso = "{\"autorizada\":false}"

    private fun filas() = listOf(
        CsvImportRow(2, MovementDraft("cuenta", null, dia.minusMonths(1), -1_299, "NETFLIX.COM 17/11", importHash = "h2")),
        CsvImportRow(3, MovementDraft("cuenta", null, dia, -1_299, "NETFLIX.COM 17/12", importHash = "h3")),
    )

    private fun propone(entendida: Boolean = true): RespuestaHttp {
        val f = if (entendida) "{\"fila\":2,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"},{\"fila\":3,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}" else ""
        val json = "{\"entendida\":$entendida,\"filas\":[$f]}"
        return RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(json)}}]}")
    }

    /** El servidor simulado: [estado] es lo que dice `ia_estado`; [importar], lo que contesta `ia-importar`. */
    private class Servidor(var estado: String, val alImportar: suspend (String) -> RespuestaHttp = { RespuestaHttp(503, "{\"error\":{\"codigo\":\"ia_no_disponible\"}}") }) : TransporteServidor {
        @Volatile var llamadas = 0

        @Volatile var puerta: CompletableDeferred<Unit>? = null
        override suspend fun rpc(nombre: String, argumentos: JsonObject): RespuestaHttp {
            val p = puerta
            val dice = estado
            llamadas++
            p?.await()
            return RespuestaHttp(200, dice)
        }
        override suspend fun importar(cuerpo: String): RespuestaHttp {
            llamadas++
            return alImportar(cuerpo)
        }
        override suspend fun renuevaSesion() = true
    }

    /** Cuenta las llamadas con la clave propia: si la compartida falla, no debe haber ninguna. */
    private class Propia(val responde: suspend () -> RespuestaHttp) : TransporteIa {
        var llamadas = 0
        override suspend fun envia(clave: String, cuerpo: String): RespuestaHttp {
            llamadas++
            return responde()
        }
    }

    /** Guarda [clave] como lo hacía la app antes de ORC-550: sin cuenta. */
    private fun claveDeAntes(almacen: AlmacenEnMemoria) {
        val c = ClaveIa(almacen) { aes }.apply { cuenta = "x" }
        assertTrue(c.guarda(clave, dia))
        c.permiso = true
        for (n in listOf("clave", "comprobada", "permiso")) almacen.valores[n] = almacen.valores.remove("$n.x")!!
    }

    private fun modelo(servidor: TransporteServidor?, propia: TransporteIa = Propia { propone() }, porCuenta: AlmacenEnMemoria = AlmacenEnMemoria(), almacen: AlmacenEnMemoria = AlmacenEnMemoria()) =
        IaModel(ClaveIa(almacen) { aes }, propia, servidor, porCuenta) { dia }

    @Test
    fun quienTeniaSuClaveSigueConEllaHastaQueElija() = runBlocking {
        val almacen = AlmacenEnMemoria()
        // La clave es de antes de la compartida: no había nada elegido.
        claveDeAntes(almacen)
        val ia = modelo(Servidor(conAcceso), almacen = almacen)
        ia.cuenta = "cuenta-a"
        ia.cargaEstado()

        assertEquals(Via.Propia, ia.via)
        ia.elige(EleccionIa.Compartida)
        assertEquals(Via.Compartida, ia.via)
        ia.elige(EleccionIa.Propia)
        assertEquals(Via.Propia, ia.via)
    }

    @Test
    fun alQuitarSuClavePasaALaCompartidaSoloSiTieneAcceso() = runBlocking {
        for ((estado, via) in listOf(conAcceso to Via.Compartida, sinAcceso to Via.PonerClave)) {
            val ia = modelo(Servidor(estado))
            ia.cuenta = "cuenta-a"
            ia.comprueba(clave)
            ia.cargaEstado()
            assertEquals(Via.Propia, ia.via)

            ia.quitaClave()

            assertEquals(estado, via, ia.via)
        }
    }

    @Test
    fun siLaCompartidaFallaNuncaSePasaSolaALaClaveDeLaPersona() = runBlocking {
        for (codigo in listOf("limite_persona", "limite_total", "ia_desactivada", "ia_no_disponible", "sin_autorizar")) {
            val servidor = Servidor(conAcceso) { RespuestaHttp(402, "{\"error\":{\"codigo\":\"$codigo\"}}") }
            val propia = Propia { propone() }
            val ia = modelo(servidor, propia)
            ia.cuenta = "cuenta-a"
            ia.comprueba(clave)
            ia.elige(EleccionIa.Compartida)
            ia.cambiaPermisoServidor(true)
            ia.cargaEstado()
            propia.llamadas = 0
            val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
            if (codigo == "sin_autorizar") servidor.estado = sinAcceso

            pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() }

            assertEquals(codigo, 0, propia.llamadas)
            assertEquals(codigo, codigo, ((pet.estado as EstadoIa.Fallo).fallo as FalloIa.DelServidor).error.codigo.texto)
            // Sin acceso y con su clave: «Ya no tienes acceso», no su clave.
            assertEquals(codigo, if (codigo == "sin_autorizar") Via.Retirada else Via.Compartida, ia.via)
        }
    }

    @Test
    fun elPermisoDelServidorEsOtroYVaConLaCuenta() = runBlocking {
        val porCuenta = AlmacenEnMemoria()
        val ia = modelo(Servidor(conAcceso), porCuenta = porCuenta)
        ia.cuenta = "cuenta-a"
        ia.comprueba(clave)
        ia.cambiaPermiso(true)

        // Dio permiso con su clave: por el servidor se pregunta otra vez.
        assertFalse(ia.permisoServidor)
        ia.cambiaPermisoServidor(true)
        assertTrue(ia.permisoServidor)

        // Otra cuenta en el mismo móvil no lo hereda.
        ia.cuenta = "cuenta-b"
        assertFalse(ia.permisoServidor)
        ia.cuenta = "cuenta-a"
        assertTrue(ia.permisoServidor)
    }

    @Test
    fun alCerrarSesionNoSeHeredaElPermiso() = runBlocking {
        val backend = InMemoryBackend()
        backend.signUp(Username.parse("ana").getOrThrow(), "secreto123", null)
        val porCuenta = AlmacenEnMemoria()
        val ia = modelo(Servidor(conAcceso), porCuenta = porCuenta)
        val session = Session(backend, InMemoryFinance(), isDemo = true, ia = ia)
        session.refresh()
        val cuenta = requireNotNull(ia.cuenta)
        ia.cambiaPermisoServidor(true)
        ia.elige(EleccionIa.Compartida)

        session.signOut()

        assertNull(ia.cuenta)
        assertTrue(porCuenta.valores.isEmpty())
        ia.cuenta = cuenta
        assertFalse(ia.permisoServidor)
        assertNull(ia.eleccion)
    }

    @Test
    fun elModoDemoNoLlamaAlServidor() = runBlocking {
        val propia = Propia { propone() }
        val ia = IaModel.enMemoria(propia)
        ia.cuenta = "cuenta-demo"
        ia.cargaEstado()
        assertEquals(Carga.Lista(EstadoServidor.SinAcceso), ia.estado)
        assertEquals(Via.PonerClave, ia.via)

        val pedido = ia.pide("Marca", filas(), "EUR", Via.Compartida) { _, _ -> }

        assertNull(pedido.respuesta)
        assertEquals(0, propia.llamadas)
        assertEquals(CodigoIa.SinAutorizar, (pedido.fallo as FalloIa.DelServidor).error.codigo)
        // La sesión de demo usa ese mismo modelo, sin servidor.
        assertEquals(Carga.Lista(EstadoServidor.SinAcceso), Session(InMemoryBackend(), InMemoryFinance(), isDemo = true).ia.estado)
    }

    @Test
    fun unEstadoQueLlegaTardeNoPisaOtroMasNuevo() = runBlocking {
        val servidor = Servidor(sinAcceso)
        val ia = modelo(servidor)
        ia.cuenta = "cuenta-a"
        val lenta = CompletableDeferred<Unit>()
        servidor.puerta = lenta
        val primera = launch(Dispatchers.Default) { ia.cargaEstado() }
        withTimeout(5_000) { while (servidor.llamadas == 0) kotlinx.coroutines.yield() }
        servidor.puerta = null
        servidor.estado = conAcceso
        ia.cargaEstado()
        lenta.complete(Unit)
        primera.join()

        assertNotNull(ia.conAcceso)
    }

    @Test
    fun loLeidoDeOtraCuentaNoSeQueda() = runBlocking {
        val servidor = Servidor(conAcceso)
        val ia = modelo(servidor)
        ia.cuenta = "cuenta-a"
        val lenta = CompletableDeferred<Unit>()
        servidor.puerta = lenta
        val leyendo = launch(Dispatchers.Default) { ia.cargaEstado() }
        withTimeout(5_000) { while (servidor.llamadas == 0) kotlinx.coroutines.yield() }
        ia.cuenta = "cuenta-b"
        lenta.complete(Unit)
        leyendo.join()

        assertNull(ia.conAcceso)
        assertEquals(Carga.SinPedir, ia.estado)
    }

    @Test
    fun unaPeticionQueAcabaTardeNoPisaOtraMasNueva() = runBlocking {
        val salida = CompletableDeferred<Unit>()
        val puerta = CompletableDeferred<Unit>()
        var n = 0
        var armada = false
        val propia = Propia {
            if (armada && ++n == 1) {
                salida.complete(Unit)
                // No se deja cortar: acaba cuando quiere, como una red lenta.
                withContext(NonCancellable) { puerta.await() }
                propone(entendida = false)
            } else {
                propone()
            }
        }
        val ia = modelo(null, propia)
        ia.cuenta = "cuenta-a"
        ia.comprueba(clave)
        armada = true
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }

        val antes = propia.llamadas
        val primera = launch(Dispatchers.Default) { pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() } }
        withTimeout(5_000) { salida.await() }
        pet.cancela()
        // «Cancelar» devuelve la caja al momento, pero la nueva no sale hasta que la vieja se suelta: nunca dos a la vez.
        assertFalse(pet.pensando)
        val segunda = launch(Dispatchers.Default) { pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() } }
        kotlinx.coroutines.delay(300)
        assertEquals("la nueva espera", antes + 1, propia.llamadas)
        puerta.complete(Unit)
        withTimeout(5_000) {
            primera.join()
            segunda.join()
        }

        assertEquals(antes + 2, propia.llamadas)
        assertNotNull("la vieja, que acaba tarde y no entiende nada, no pisa la nueva", pet.propuesta)
        assertEquals(EstadoIa.Nada, pet.estado)
    }

    @Test
    fun sinAccesoNoHayPistaYSiNoSeSabeTampocoSeDiceSinAcceso() {
        assertEquals(R.string.ia_para_usarla_pon_tu_clave, resumenIa(Via.PonerClave))
        assertEquals(R.string.ia_para_usar, resumenIa(Via.NoSeSabe))
        assertEquals(R.string.ia_lista_para_usar, resumenIa(Via.Propia))
        assertEquals(R.string.ia_lista_para_usar, resumenIa(Via.Compartida))
    }

    @Test
    fun conElEstadoSinLeerNoSeEnviaNadaPorElServidor() = runBlocking {
        val servidor = Servidor("no es json")
        val ia = modelo(servidor)
        ia.cuenta = "cuenta-a"
        ia.cargaEstado()

        assertEquals(Carga.NoSeSabe, ia.estado)
        assertEquals(Via.NoSeSabe, ia.via)
    }
}
