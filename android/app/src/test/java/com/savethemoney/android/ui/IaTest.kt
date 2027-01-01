package com.savethemoney.android.ui

import com.savethemoney.android.data.AiRequest
import com.savethemoney.android.data.AlmacenEnMemoria
import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.Backend
import com.savethemoney.android.data.ClaveIa
import com.savethemoney.android.data.Comprobacion
import com.savethemoney.android.data.CsvImportRow
import com.savethemoney.android.data.InMemoryBackend
import com.savethemoney.android.data.InMemoryFinance
import com.savethemoney.android.data.MovementDraft
import com.savethemoney.android.data.RespuestaHttp
import com.savethemoney.android.data.TransporteIa
import com.savethemoney.android.data.Username
import com.savethemoney.android.data.Via
import com.savethemoney.android.data.lineaDeError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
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
import java.time.LocalDate
import javax.crypto.KeyGenerator
import kotlin.coroutines.CoroutineContext

/** La clave de Anthropic en el dispositivo y la petición durante la importación. Servidor falso y datos inventados. */
class IaTest {
    private val clave = "sk-ant-api03-clave-inventada-de-prueba-k7Qm"
    private val dia = LocalDate.of(2026, 12, 17)
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun filas() = listOf(
        CsvImportRow(2, MovementDraft("cuenta", null, dia.minusMonths(1), -1_299, "NETFLIX.COM 17/11", importHash = "h2")),
        CsvImportRow(3, MovementDraft("cuenta", null, dia, -1_299, "NETFLIX.COM 17/12", importHash = "h3")),
        CsvImportRow(4, MovementDraft("cuenta", null, dia, -4_210, "Supermercado", importHash = "h4")),
    )

    /** Marca como suscripción las filas 2 y 3. */
    private fun propone(): RespuestaHttp {
        val json = "{\"entendida\":true,\"filas\":[{\"fila\":2,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"},{\"fila\":3,\"tipo\":\"suscripcion\",\"seguridad\":\"alta\"}]}"
        return RespuestaHttp(200, "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":${AiRequest.jsonString(json)}}]}")
    }

    private fun modelo(almacen: AlmacenEnMemoria = AlmacenEnMemoria(), transporte: TransporteIa = TransporteIa { _, _ -> propone() }) =
        IaModel(ClaveIa(almacen) { aes }, transporte) { dia }.apply { cuenta = "cuenta-a" }

    @Test
    fun laClaveSeGuardaCifradaYSoloSeEnsenanSusCuatroUltimos() = runBlocking {
        val almacen = AlmacenEnMemoria()
        val ia = modelo(almacen)

        assertEquals(Comprobacion.Buena to null, ia.comprueba("  $clave\n"))

        assertEquals("k7Qm", ia.final)
        assertEquals(dia, ia.comprobada)
        assertTrue(almacen.valores.isNotEmpty())
        assertTrue("nunca en claro", almacen.valores.values.none { it.contains(clave) || it.contains("sk-ant") })
        assertEquals("se lee igual después", clave, ClaveIa(almacen) { aes }.apply { cuenta = "cuenta-a" }.lee())
    }

    @Test
    fun unaClaveQueAnthropicNoAceptaNoSeGuarda() = runBlocking {
        val almacen = AlmacenEnMemoria()
        val ia = modelo(almacen) { _, _ -> RespuestaHttp(401, "{}") }

        assertEquals(Comprobacion.Mala to null, ia.comprueba(clave))

        assertFalse(ia.guardada)
        assertTrue(almacen.valores.isEmpty())
    }

    @Test
    fun conOtraClaveDeCifradoSeOlvidaEnVezDeLeerla() {
        // Una copia de otro móvil, o el Keystore borrado: no se puede descifrar, así que se borra y se vuelve a pedir.
        val almacen = AlmacenEnMemoria()
        assertTrue(ClaveIa(almacen) { aes }.apply { cuenta = "cuenta-a" }.guarda(clave, dia))
        val otra = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

        assertNull(ClaveIa(almacen) { otra }.apply { cuenta = "cuenta-a" }.lee())
        assertTrue(almacen.valores.isEmpty())
    }

    @Test
    fun quitarLaClaveBorraTambienElDiaYElPermiso() = runBlocking {
        val almacen = AlmacenEnMemoria()
        val ia = modelo(almacen)
        ia.comprueba(clave)
        ia.cambiaPermiso(true)

        ia.borra()

        assertTrue(almacen.valores.isEmpty())
        assertFalse(ia.guardada)
        assertFalse(ia.permiso)
        assertNull(ia.comprobada)
    }

    @Test
    fun cerrarSesionYBorrarLaCuentaQuitanLaClave() = runBlocking {
        for (borrarCuenta in listOf(false, true)) {
            val backend = InMemoryBackend()
            backend.signUp(Username.parse("ana").getOrThrow(), "secreto123", null)
            val almacen = AlmacenEnMemoria()
            val ia = modelo(almacen)
            val session = Session(backend, InMemoryFinance(), isDemo = true, ia = ia)
            session.refresh()
            ia.comprueba(clave)
            ia.cambiaPermiso(true)

            if (borrarCuenta) session.deleteAccount("secreto123") else session.signOut()

            assertEquals(Session.State.SignedOut, session.state)
            assertTrue("borrarCuenta=$borrarCuenta", almacen.valores.isEmpty())
            assertFalse(ia.guardada)
        }
    }

    /**
     * Si el servidor rechaza la sesión, con la app abierta ([Session.watchSession]) o al arrancar, la clave se queda atada
     * a su cuenta: la misma persona la tiene al volver a entrar y otra no la ve. Solo se borra al cerrar sesión o borrar la
     * cuenta.
     */
    @Test
    fun unRechazoDeSesionNoBorraLaClaveDeNadie() = runBlocking {
        for (conLaAppAbierta in listOf(true, false)) {
            for (vuelve in listOf("ana", "bea")) {
                val memory = InMemoryBackend()
                memory.signUp(Username.parse("bea").getOrThrow(), "secreto123", null)
                memory.signOut()
                memory.signUp(Username.parse("ana").getOrThrow(), "secreto123", null)
                val perdida = MutableSharedFlow<Unit>()
                var rechaza = false
                val backend = object : Backend by memory {
                    override val sessionEnded = perdida

                    override suspend fun myProfile() = if (rechaza) throw AppError.NotSignedIn else memory.myProfile()
                }
                val almacen = AlmacenEnMemoria()
                val ia = modelo(almacen)
                val session = Session(backend, InMemoryFinance(), isDemo = true, ia = ia)
                session.refresh()
                ia.comprueba(clave)
                ia.cambiaPermiso(true)
                val caso = "abierta=$conLaAppAbierta, vuelve $vuelve"

                if (conLaAppAbierta) {
                    val vigilancia = launch { session.watchSession() }
                    yield()
                    perdida.emit(Unit)
                    yield()
                    vigilancia.cancel()
                } else {
                    rechaza = true
                    session.refresh()
                    rechaza = false
                }
                assertEquals(caso, Session.State.SignedOut, session.state)
                assertFalse("$caso: sin sesión nadie la ve", ia.guardada)

                session.signIn(vuelve, "secreto123")
                assertEquals("$caso: solo la ve su cuenta", vuelve == "ana", ia.guardada)
                assertEquals(caso, vuelve == "ana", ia.permiso)
                assertTrue("$caso: sigue guardada", almacen.valores.isNotEmpty())
            }
        }
    }

    @Test
    fun anthropicDejaDeAceptarLaClave() = runBlocking {
        var estado = 200
        val ia = modelo { _, _ -> if (estado == 200) propone() else RespuestaHttp(estado, "{}") }
        ia.comprueba(clave)
        estado = 401

        ia.pide("Marca mis suscripciones", filas(), "EUR", Via.Propia) { _, _ -> }

        assertTrue(ia.yaNoVale)
        assertTrue("se queda guardada hasta que la persona la cambie o la quite", ia.guardada)
    }

    @Test
    fun girarElMovilNoPierdeLaPeticionNiLaPropuestaNiLosCambios() = runBlocking {
        val responde = CompletableDeferred<Unit>()
        var espera = false
        val ia = modelo { _, _ ->
            if (espera) responde.await()
            propone()
        }
        ia.comprueba(clave)
        espera = true
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }

        // La pantalla de antes del giro pide y desaparece con su scope.
        val pantalla = CoroutineScope(Dispatchers.Default + SupervisorJob())
        pantalla.launch(start = CoroutineStart.UNDISPATCHED) { pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() } }
        assertTrue(pet.pensando)
        pantalla.cancel()
        responde.complete(Unit)
        withTimeout(5_000) { while (pet.pensando) yield() }

        val propuesta = assertNotNullAnd(pet.propuesta)
        assertEquals(listOf(listOf(2, 3)), propuesta.pagos.map { it.lineas })
        assertEquals("Marca mis suscripciones", pet.texto)
        // Lo que cambia la persona vive en el mismo objeto, que la importación conserva al girar.
        pet.cambia(propuesta.pagos.single().id) { it.copy(marcado = false, tuyo = true) }
        assertFalse(assertNotNullAnd(pet.propuesta).pagos.single().marcado)
    }

    @Test
    fun cancelarCortaLaPeticionDeVerdadYDejaLoEscrito() = runBlocking {
        val enviada = CompletableDeferred<Unit>()
        var cortada = false
        var espera = false
        val ia = modelo { _, _ ->
            if (espera) {
                enviada.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    cortada = true
                }
            }
            propone()
        }
        ia.comprueba(clave)
        espera = true
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }

        val pidiendo = launch(Dispatchers.Default) { pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() } }
        withTimeout(5_000) { enviada.await() }
        pet.cancela()
        withTimeout(5_000) { pidiendo.join() }

        assertTrue("la llamada a Anthropic se corta", cortada)
        assertEquals(EstadoIa.Nada, pet.estado)
        assertNull(pet.propuesta)
        assertEquals("Marca mis suscripciones", pet.texto)
    }

    @Test
    fun cancelarEnCuantoSaleLaPeticionTambienLaCorta() = runBlocking {
        // Este despachador corre cada bloque en el acto: la petición sale antes de que `pide` termine de lanzarla. Es el
        // orden que a veces da Dispatchers.Default, y con él «Cancelar» no cortaba nada.
        val enElActo = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
        }
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }
        var cortada = false
        var espera = false
        val ia = modelo { _, _ ->
            if (espera) {
                pet.cancela()
                try {
                    awaitCancellation()
                } finally {
                    cortada = true
                }
            }
            propone()
        }
        ia.comprueba(clave)
        espera = true

        withTimeout(5_000) {
            withContext(enElActo) { pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() } }
        }

        assertTrue("la llamada a Anthropic se corta", cortada)
        assertEquals(EstadoIa.Nada, pet.estado)
        assertNull(pet.propuesta)
        assertEquals("Marca mis suscripciones", pet.texto)
    }

    @Test
    fun cancelarAntesDeQueEmpieceDejaTodoComoEstaba() = runBlocking {
        // Este despachador guarda los bloques y no los corre hasta que la prueba quiere: se cancela antes de que la
        // petición empiece, y su bloque ya no llega a correr.
        val cola = ArrayDeque<Runnable>()
        val enCola = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                synchronized(cola) { cola.addLast(block) }
            }
        }
        var llamada = false
        val ia = modelo { _, _ -> llamada = true; propone() }
        ia.comprueba(clave)
        llamada = false
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }

        val pidiendo = launch(enCola, start = CoroutineStart.UNDISPATCHED) { pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() } }
        assertTrue(pet.pensando)
        pet.cancela()
        withTimeout(5_000) {
            while (!pidiendo.isCompleted) synchronized(cola) { cola.removeFirstOrNull() }?.run() ?: yield()
        }

        assertFalse("no se ha llamado a Anthropic", llamada)
        assertEquals(EstadoIa.Nada, pet.estado)
        assertNull(pet.propuesta)
        assertEquals("Marca mis suscripciones", pet.texto)
    }

    @Test
    fun nadaSeGuardaHastaImportar() = runBlocking {
        val finance = InMemoryFinance()
        val ia = modelo()
        ia.comprueba(clave)
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }

        pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() }

        assertNotNull(pet.propuesta)
        assertTrue(finance.recurringSeries("h").isEmpty())
        assertTrue(finance.movements("h", null, 100).isEmpty())
    }

    @Test
    fun niLaClaveNiLosConceptosLleganAlRegistroDeErrores() {
        val error = IllegalStateException("POST con x-api-key: $clave y el concepto NETFLIX.COM 17/12")
        val linea = lineaDeError("ia", error)
        assertFalse(linea.contains(clave))
        assertFalse(linea.contains("NETFLIX"))
    }

    @Test
    fun laPeticionNoLlevaNadaQueNoSeaDeLasFilas() = runBlocking {
        var cuerpo = ""
        val ia = modelo { _, c -> cuerpo = c; propone() }
        ia.comprueba(clave)
        val pet = PeticionIa().apply { texto = "Marca mis suscripciones" }

        pet.pide(ia, filas(), "EUR", emptyList()) { emptySet() }

        val texto = Json.parseToJsonElement(cuerpo).jsonObject["messages"]!!.jsonArray.single().jsonObject["content"]!!.jsonPrimitive.content
        assertEquals(3, Regex("\\{\"fila\":").findAll(texto).count())
        assertFalse(cuerpo.contains(clave))
        assertFalse(cuerpo.contains("\"h2\""))
    }

    @Test
    fun laClaveNoSaleEnLasCopiasNiAlPasarAOtroMovil() {
        val nuevas = java.io.File("src/main/res/xml/reglas_copia.xml").readText()
        val antiguas = java.io.File("src/main/res/xml/reglas_copia_antiguas.xml").readText()
        val excluida = "<exclude domain=\"sharedpref\" path=\"${ClaveIa.ARCHIVO}.xml\" />"
        for (parte in listOf("cloud-backup", "device-transfer")) {
            val bloque = nuevas.substringAfter("<$parte>").substringBefore("</$parte>")
            assertTrue(parte, bloque.contains(excluida))
        }
        assertTrue(antiguas.contains(excluida))
    }

    @Test
    fun importarConLaPropuestaCreaSusPagosYSinElla() = runBlocking {
        for (conIa in listOf(true, false)) {
            val memoria = InMemoryFinance()
            val cuenta = memoria.createAccount(com.savethemoney.android.data.AccountDraft("Nómina"), "h").id
            val model = FinanceModel(com.savethemoney.android.data.Household("h", "Casa"), memoria, { dia })
            model.load()
            val e = ImportacionCsv(cuenta, null).also { model.importacion = it }
            val filas = filas().map { it.copy(draft = it.draft!!.copy(accountId = cuenta)) }
            if (conIa) {
                val ia = modelo()
                ia.comprueba(clave)
                e.ia.texto = "Marca mis suscripciones"
                e.ia.pide(ia, filas, "EUR", emptyList()) { emptySet() }
                assertTrue("nada antes de importar", memoria.recurringSeries("h").isEmpty())
            } else {
                // Sin IA, como hoy: la marca a mano en la última fila.
                e.marca(3, com.savethemoney.android.data.ImportMark.Subscription)
            }

            e.importar(model, filas)

            val hecho = assertNotNullAnd(e.hecho)
            assertEquals(conIa, hecho.conIa)
            assertEquals(3, hecho.filas.inserted)
            assertEquals(listOf("NETFLIX.COM 17/12"), memoria.recurringSeries("h").map { it.name })
            assertEquals(1, hecho.suscripciones)
        }
    }

    private fun <T> assertNotNullAnd(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
