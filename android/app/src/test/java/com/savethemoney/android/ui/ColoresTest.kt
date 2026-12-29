package com.savethemoney.android.ui

import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ColoresCuenta
import com.savethemoney.android.data.ParejaGuardada
import com.savethemoney.android.ui.theme.Pareja
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La pareja de colores de cada cuenta (ORC-529): los casos de la página «Móvil · Colores» del diseño. */
class ColoresTest {
    /** El servidor de mentira: lo que hay en `profiles.color_pair` de cada cuenta, y cómo falla. */
    private class Cuenta : ColoresCuenta {
        var usuario = "ana"
        val guardadas = mutableMapOf<String, String>()
        var sinRed = false

        /** Lo que lanza al leer o al escribir, si no es nulo. */
        var falloAlLeer: AppError? = null
        var falloAlEscribir: AppError? = null

        /** Con una puerta, la lectura o la escritura no vuelve hasta que se abre. */
        var puertaLectura: CompletableDeferred<Unit>? = null
        var puertaEscritura: CompletableDeferred<Unit>? = null

        /** Si no es nulo, la puerta de escritura solo frena las de esa cuenta. */
        var puertaSoloPara: String? = null

        /** Lo que llega al servidor, en orden, y cuántas escrituras hubo a la vez como mucho. */
        val escritas = mutableListOf<String>()
        private var enCurso = 0
        var aLaVez = 0

        override suspend fun leerPareja(): ParejaGuardada {
            // Lo que contesta el servidor es lo que tenía al preguntar, aunque la respuesta tarde en llegar.
            val tenia = guardadas[usuario]
            puertaLectura?.await()
            if (sinRed) throw AppError.Network
            falloAlLeer?.let { throw it }
            return ParejaGuardada.Valor(tenia ?: "original")
        }

        override suspend fun guardarPareja(clave: String) {
            val quien = usuario
            enCurso++
            aLaVez = maxOf(aLaVez, enCurso)
            try {
                if (puertaSoloPara == null || puertaSoloPara == quien) puertaEscritura?.await()
                if (sinRed) throw AppError.Network
                falloAlEscribir?.let { throw it }
                guardadas[quien] = clave
                escritas += clave
            } finally {
                enCurso--
            }
        }
    }

    private val cuenta = Cuenta()
    private val almacen = AlmacenColoresEnMemoria()

    /** Un modelo que lee y escribe en [scope], aparte de quien lo usa, como en la app. */
    private fun CoroutineScope.modelo() = ColoresModel(cuenta, almacen, this)

    private suspend fun ColoresModel.cargada(usuario: String = "ana") = apply {
        carga(usuario)
        espera()
    }

    private val rechazo = AppError.InvalidInput("Algún dato no es válido. Revisa el formulario.")

    @Test
    fun sinNadaGuardadoEsOriginal() = runBlocking {
        val colores = modelo()
        assertEquals(Pareja.Original, colores.pareja)
        colores.cargada()
        assertEquals(Pareja.Original, colores.pareja)
    }

    @Test
    fun alElegirCambiaYaYSeGuardaEnLaCuenta() = runBlocking {
        val colores = modelo().cargada()
        colores.elige(Pareja.Chicle)
        assertEquals("sin esperar al servidor", Pareja.Chicle, colores.pareja)
        colores.espera()
        assertEquals("chicle", cuenta.guardadas["ana"])
        assertFalse(colores.sinGuardar)
    }

    @Test
    fun sinConexionSeVeYSubeAlVolver() = runBlocking {
        val colores = modelo().cargada()
        cuenta.sinRed = true
        colores.elige(Pareja.Chicle)
        colores.espera()
        assertEquals(Pareja.Chicle, colores.pareja)
        assertTrue(colores.sinGuardar)
        assertNull(cuenta.guardadas["ana"])

        // Volver a la app sin red: sigue la elegida, sin traer la vieja del servidor.
        colores.cargada()
        assertEquals(Pareja.Chicle, colores.pareja)

        cuenta.sinRed = false
        colores.cargada()
        assertEquals("chicle", cuenta.guardadas["ana"])
        assertEquals(Pareja.Chicle, colores.pareja)
        assertFalse(colores.sinGuardar)
    }

    @Test
    fun loPendienteSobreviveACerrarLaApp() = runBlocking {
        cuenta.sinRed = true
        modelo().cargada().apply { elige(Pareja.Chicle) }.espera()

        cuenta.sinRed = false
        val otraVez = modelo().cargada()
        assertEquals("chicle", cuenta.guardadas["ana"])
        assertEquals(Pareja.Chicle, otraVez.pareja)
    }

    @Test
    fun siElServidorLaRechazaVuelveLaDeAntesYLoDice() = runBlocking {
        cuenta.guardadas["ana"] = "chicle"
        val colores = modelo().cargada()
        cuenta.falloAlEscribir = rechazo
        colores.elige(Pareja.Original)
        colores.espera()
        assertEquals(Pareja.Chicle, colores.pareja)
        assertNotNull(colores.rechazo)
        assertFalse(colores.sinGuardar)
        assertFalse("no se reintenta", almacen.pendiente("ana"))
    }

    /** Lo elegido sin conexión no se pierde porque al volver el servidor falle un momento o la sesión haya caducado. */
    @Test
    fun unFalloPasajeroNoOlvidaLoPendiente() = runBlocking {
        val colores = modelo().cargada()
        cuenta.sinRed = true
        colores.elige(Pareja.Chicle)
        colores.espera()

        cuenta.sinRed = false
        for (fallo in listOf(AppError.Unknown("500"), AppError.NotSignedIn, AppError.Unknown("app"))) {
            cuenta.falloAlEscribir = fallo
            colores.cargada()
            assertEquals(Pareja.Chicle, colores.pareja)
            assertTrue("$fallo", almacen.pendiente("ana"))
            assertTrue(colores.sinGuardar)
            assertNull(colores.rechazo)
        }

        cuenta.falloAlEscribir = null
        colores.cargada()
        assertEquals("chicle", cuenta.guardadas["ana"])
        assertFalse(almacen.pendiente("ana"))
    }

    /** Una base sin la columna, al escribir, da `PGRST204` (PostgREST) o `42703` (Postgres): no se repite y vuelve Original. */
    @Test
    fun sinLaColumnaAlEscribirSeOlvidaYVuelveOriginal() = runBlocking {
        for (codigo in listOf("PGRST204", "42703", "42501")) {
            val colores = modelo().cargada()
            cuenta.falloAlEscribir = AppError.Unknown(codigo)
            colores.elige(Pareja.Chicle)
            colores.espera()
            assertEquals(codigo, Pareja.Original, colores.pareja)
            assertFalse(codigo, almacen.pendiente("ana"))
            cuenta.falloAlEscribir = null
        }
    }

    @Test
    fun sinLaColumnaAlLeerNoFallaYSigueConOriginal() = runBlocking {
        almacen.recuerda("ana", Pareja.Chicle)
        val sinColumna = object : ColoresCuenta by cuenta {
            override suspend fun leerPareja() = ParejaGuardada.SinColumna
        }
        val colores = ColoresModel(sinColumna, almacen, this)
        colores.carga("ana")
        colores.espera()
        assertEquals(Pareja.Original, colores.pareja)
    }

    @Test
    fun unValorDesconocidoEsOriginal() = runBlocking {
        cuenta.guardadas["ana"] = "turquesa"
        val colores = modelo().cargada()
        assertEquals(Pareja.Original, colores.pareja)
        assertEquals(Pareja.Original, parejaDe(null))
        assertEquals(Pareja.Original, parejaDe(""))
        assertEquals(Pareja.Chicle, parejaDe("chicle"))
    }

    @Test
    fun dosCuentasEnElMismoMovilVenCadaUnaLaSuya() = runBlocking {
        val colores = modelo().cargada()
        colores.elige(Pareja.Chicle)
        colores.espera()
        colores.alSalir()
        assertEquals("sin sesión, Original", Pareja.Original, colores.pareja)

        cuenta.usuario = "luis"
        cuenta.sinRed = true
        colores.cargada("luis")
        assertEquals("ni sin red se le ve la de Ana", Pareja.Original, colores.pareja)
        colores.alSalir()

        cuenta.usuario = "ana"
        colores.cargada()
        assertEquals("sin red, la última que se supo de Ana", Pareja.Chicle, colores.pareja)
    }

    @Test
    fun unCambioDesdeOtroDispositivoLlegaAlVolver() = runBlocking {
        val colores = modelo().cargada()
        cuenta.guardadas["ana"] = "chicle"
        colores.cargada()
        assertEquals(Pareja.Chicle, colores.pareja)
    }

    @Test
    fun alAbrirSeVeLaDeAntesDeCerrarSinPasarPorOtra() = runBlocking {
        cuenta.guardadas["ana"] = "chicle"
        modelo().cargada()

        // Sin red al abrir: la app sale ya con la suya, antes de preguntar a nadie.
        cuenta.sinRed = true
        val alAbrir = modelo()
        assertEquals(Pareja.Chicle, alAbrir.pareja)
        alAbrir.cargada()
        assertEquals(Pareja.Chicle, alAbrir.pareja)
    }

    @Test
    fun alSalirSeOlvidaParaElSiguienteArranque() = runBlocking {
        val colores = modelo().cargada()
        colores.elige(Pareja.Chicle)
        colores.espera()
        colores.alSalir()
        assertEquals(Pareja.Original, modelo().pareja)
    }

    /** «Chicle» y enseguida «Deshacer»: las escrituras van de una en una y la cuenta acaba con la última. */
    @Test
    fun dosCambiosSeguidosNoSeCruzan() = runBlocking {
        val colores = modelo().cargada()
        val puerta = CompletableDeferred<Unit>().also { cuenta.puertaEscritura = it }
        colores.elige(Pareja.Chicle)
        yield()
        colores.elige(Pareja.Original)
        yield()
        puerta.complete(Unit)
        colores.espera()

        assertEquals(1, cuenta.aLaVez)
        assertEquals(listOf("chicle", "original"), cuenta.escritas)
        assertEquals("original", cuenta.guardadas["ana"])
        assertEquals(Pareja.Original, colores.pareja)
        assertFalse(almacen.pendiente("ana"))
        assertFalse(colores.sinGuardar)

        // Al volver a la app no cambia sola.
        colores.cargada()
        assertEquals(Pareja.Original, colores.pareja)
    }

    /** Una lectura que empezó antes de elegir no pinta la de antes al volver, aunque el cambio ya se haya guardado. */
    @Test
    fun unaLecturaViejaNoPisaLoRecienElegido() = runBlocking {
        val colores = modelo().cargada()
        val puerta = CompletableDeferred<Unit>().also { cuenta.puertaLectura = it }
        colores.carga("ana")
        yield()
        // La lectura ya preguntó y contestará «original», pero aún no ha vuelto.
        colores.elige(Pareja.Chicle)
        // La escritura no tiene puerta: acaba, y ya no queda nada pendiente.
        repeat(3) { yield() }
        assertEquals("chicle", cuenta.guardadas["ana"])
        assertFalse(almacen.pendiente("ana"))
        puerta.complete(Unit)
        colores.espera()
        assertEquals(Pareja.Chicle, colores.pareja)
    }

    /** Salir de «Colores» mientras se guarda no corta el guardado: va en el ámbito del modelo, no en el de la pantalla. */
    @Test
    fun elGuardadoTerminaAunqueSeSalgaDeLaPantalla() = runBlocking {
        val colores = modelo().cargada()
        val puerta = CompletableDeferred<Unit>().also { cuenta.puertaEscritura = it }
        val pantalla = launch { colores.elige(Pareja.Chicle) }
        yield()
        pantalla.cancelAndJoin()
        puerta.complete(Unit)
        colores.espera()
        assertEquals("chicle", cuenta.guardadas["ana"])
    }

    /** Y si se rechaza después de salir, vuelve la de antes igual. */
    @Test
    fun unRechazoDespuesDeSalirDeLaPantallaVuelveLaDeAntes() = runBlocking {
        val colores = modelo().cargada()
        val puerta = CompletableDeferred<Unit>().also { cuenta.puertaEscritura = it }
        cuenta.falloAlEscribir = rechazo
        val pantalla = launch { colores.elige(Pareja.Chicle) }
        yield()
        pantalla.cancelAndJoin()
        puerta.complete(Unit)
        colores.espera()
        assertEquals(Pareja.Original, colores.pareja)
    }

    /** Quien carga no espera por los colores: [ColoresModel.carga] vuelve aunque el servidor no conteste. */
    @Test
    fun cargarNoEsperaPorElServidor() = runBlocking {
        // Como el de [Session] en las pruebas: empieza en el hilo que llama y se queda esperando sin bloquearlo.
        val colores = ColoresModel(cuenta, almacen, CoroutineScope(Job() + Dispatchers.Unconfined))
        cuenta.puertaLectura = CompletableDeferred()
        colores.carga("ana")
        assertEquals(Pareja.Original, colores.pareja)
    }

    /**
     * Ana elige y su escritura se queda esperando; sale y entra Luis, que elige la suya. La de Luis no espera a la de Ana, la de
     * Ana no queda pendiente al llegar, y no pisa después lo que Ana cambie en otro dispositivo.
     */
    @Test
    fun laEscrituraDeUnaCuentaNoFrenaALaSiguiente() = runBlocking {
        val colores = modelo().cargada()
        val puerta = CompletableDeferred<Unit>().also {
            cuenta.puertaEscritura = it
            cuenta.puertaSoloPara = "ana"
        }
        colores.elige(Pareja.Chicle)
        yield()
        colores.alSalir()

        cuenta.usuario = "luis"
        colores.carga("luis")
        yield()
        colores.elige(Pareja.Chicle)
        repeat(3) { yield() }
        assertEquals("la de Luis no espera a la de Ana", "chicle", cuenta.guardadas["luis"])
        assertFalse(almacen.pendiente("luis"))
        assertFalse(colores.sinGuardar)

        puerta.complete(Unit)
        colores.espera()
        assertEquals("chicle", cuenta.guardadas["ana"])
        assertFalse("lo de Ana llegó: no queda pendiente", almacen.pendiente("ana"))
        assertEquals("la de Ana no pinta en la sesión de Luis", Pareja.Chicle, colores.pareja)

        // Ana la cambia en otro dispositivo y vuelve a este: lo que ya llegó no se sube otra vez encima.
        cuenta.guardadas["ana"] = "original"
        colores.alSalir()
        cuenta.usuario = "ana"
        colores.cargada()
        assertEquals("original", cuenta.guardadas["ana"])
        assertEquals(Pareja.Original, colores.pareja)
    }

    /** Lo que Ana no pudo subir antes de salir no se escribe con la sesión de Luis: sube cuando ella vuelve. */
    @Test
    fun loPendienteDeUnaCuentaNoSeEscribeEnLaDeOtra() = runBlocking {
        val colores = modelo().cargada()
        cuenta.sinRed = true
        colores.elige(Pareja.Chicle)
        colores.espera()
        colores.alSalir()

        cuenta.sinRed = false
        cuenta.usuario = "luis"
        colores.cargada("luis")
        assertNull(cuenta.guardadas["luis"])
        assertTrue(almacen.pendiente("ana"))
        colores.alSalir()

        cuenta.usuario = "ana"
        colores.cargada()
        assertEquals("chicle", cuenta.guardadas["ana"])
        assertFalse(almacen.pendiente("ana"))
    }

    /** Ana elige dos veces con la primera escritura en vuelo y sale: la segunda no se escribe con la sesión de Luis. */
    @Test
    fun unaEscrituraEnVueloNoSigueConLaSesionDeOtro() = runBlocking {
        val colores = modelo().cargada()
        val puerta = CompletableDeferred<Unit>().also {
            cuenta.puertaEscritura = it
            cuenta.puertaSoloPara = "ana"
        }
        colores.elige(Pareja.Chicle)
        yield()
        colores.elige(Pareja.Original)
        colores.alSalir()
        cuenta.usuario = "luis"
        colores.carga("luis")
        puerta.complete(Unit)
        colores.espera()

        assertNull("lo de Ana, en la fila de Luis", cuenta.guardadas["luis"])
        assertTrue("sube cuando vuelva Ana", almacen.pendiente("ana"))
        colores.alSalir()
        cuenta.usuario = "ana"
        colores.cargada()
        assertEquals("original", cuenta.guardadas["ana"])
    }
}
