package com.savethemoney.android.ui

import com.savethemoney.android.data.AppError
import com.savethemoney.android.data.ColoresCuenta
import com.savethemoney.android.data.ParejaGuardada
import com.savethemoney.android.ui.theme.Pareja
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** La pareja de colores de cada cuenta (ORC-529): los casos de la página «Móvil · Colores» del diseño. */
class ColoresTest {
    /** El servidor de mentira: lo que hay en `profiles.color_pair` de cada cuenta, y cómo falla. */
    private class Cuenta : ColoresCuenta {
        var usuario = "ana"
        val guardadas = mutableMapOf<String, String>()
        var sinRed = false
        var sinColumna = false
        var rechaza = false

        override suspend fun leerPareja(): ParejaGuardada {
            if (sinRed) throw AppError.Network
            if (sinColumna) return ParejaGuardada.SinColumna
            return ParejaGuardada.Valor(guardadas[usuario] ?: "original")
        }

        override suspend fun guardarPareja(clave: String) {
            if (sinRed) throw AppError.Network
            if (rechaza || sinColumna) throw AppError.InvalidInput("Algún dato no es válido. Revisa el formulario.")
            guardadas[usuario] = clave
        }
    }

    private val cuenta = Cuenta()
    private val almacen = AlmacenColoresEnMemoria()

    @Test
    fun sinNadaGuardadoEsOriginal() = runBlocking {
        val colores = ColoresModel(cuenta, almacen)
        assertEquals(Pareja.Original, colores.pareja)
        colores.carga("ana")
        assertEquals(Pareja.Original, colores.pareja)
    }

    @Test
    fun alElegirCambiaYSeGuardaEnLaCuenta() = runBlocking {
        val colores = ColoresModel(cuenta, almacen).apply { carga("ana") }
        colores.elige(Pareja.Chicle)
        assertEquals(Pareja.Chicle, colores.pareja)
        assertEquals("chicle", cuenta.guardadas["ana"])
        assertFalse(colores.sinGuardar)
    }

    @Test
    fun sinConexionSeVeYSubeAlVolver() = runBlocking {
        val colores = ColoresModel(cuenta, almacen).apply { carga("ana") }
        cuenta.sinRed = true
        colores.elige(Pareja.Chicle)
        assertEquals(Pareja.Chicle, colores.pareja)
        assertTrue(colores.sinGuardar)
        assertNull(cuenta.guardadas["ana"])

        // Volver a la app sin red: sigue la elegida, sin traer la vieja del servidor.
        colores.carga("ana")
        assertEquals(Pareja.Chicle, colores.pareja)

        cuenta.sinRed = false
        colores.carga("ana")
        assertEquals("chicle", cuenta.guardadas["ana"])
        assertEquals(Pareja.Chicle, colores.pareja)
        assertFalse(colores.sinGuardar)
    }

    @Test
    fun loPendienteSobreviveACerrarLaApp() = runBlocking {
        cuenta.sinRed = true
        ColoresModel(cuenta, almacen).apply { carga("ana") }.elige(Pareja.Chicle)

        cuenta.sinRed = false
        val otraVez = ColoresModel(cuenta, almacen)
        otraVez.carga("ana")
        assertEquals("chicle", cuenta.guardadas["ana"])
        assertEquals(Pareja.Chicle, otraVez.pareja)
    }

    @Test
    fun siElServidorLaRechazaVuelveLaDeAntesYLoDice() = runBlocking {
        val colores = ColoresModel(cuenta, almacen).apply { carga("ana") }
        cuenta.rechaza = true
        try {
            colores.elige(Pareja.Chicle)
            fail("tenía que avisar")
        } catch (_: AppError.InvalidInput) {
        }
        assertEquals(Pareja.Original, colores.pareja)
        assertFalse(colores.sinGuardar)
        assertFalse("no se reintenta", almacen.pendiente("ana"))
    }

    @Test
    fun sinLaColumnaNoFallaYSigueConOriginal() = runBlocking {
        almacen.recuerda("ana", Pareja.Chicle)
        cuenta.sinColumna = true
        val colores = ColoresModel(cuenta, almacen)
        colores.carga("ana")
        assertEquals(Pareja.Original, colores.pareja)
    }

    @Test
    fun unValorDesconocidoEsOriginal() = runBlocking {
        cuenta.guardadas["ana"] = "turquesa"
        val colores = ColoresModel(cuenta, almacen)
        colores.carga("ana")
        assertEquals(Pareja.Original, colores.pareja)
        assertEquals(Pareja.Original, parejaDe(null))
        assertEquals(Pareja.Original, parejaDe(""))
        assertEquals(Pareja.Chicle, parejaDe("chicle"))
    }

    @Test
    fun dosCuentasEnElMismoMovilVenCadaUnaLaSuya() = runBlocking {
        val colores = ColoresModel(cuenta, almacen).apply { carga("ana") }
        colores.elige(Pareja.Chicle)
        colores.alSalir()
        assertEquals("sin sesión, Original", Pareja.Original, colores.pareja)

        cuenta.usuario = "luis"
        cuenta.sinRed = true
        colores.carga("luis")
        assertEquals("ni sin red se le ve la de Ana", Pareja.Original, colores.pareja)
        colores.alSalir()

        cuenta.usuario = "ana"
        colores.carga("ana")
        assertEquals("sin red, la última que se supo de Ana", Pareja.Chicle, colores.pareja)
    }

    @Test
    fun unCambioDesdeOtroDispositivoLlegaAlVolver() = runBlocking {
        val colores = ColoresModel(cuenta, almacen).apply { carga("ana") }
        cuenta.guardadas["ana"] = "chicle"
        colores.carga("ana")
        assertEquals(Pareja.Chicle, colores.pareja)
    }

    @Test
    fun alAbrirSeVeLaDeAntesDeCerrarSinPasarPorOtra() = runBlocking {
        cuenta.guardadas["ana"] = "chicle"
        ColoresModel(cuenta, almacen).carga("ana")

        // Sin red al abrir: la app sale ya con la suya, antes de preguntar a nadie.
        cuenta.sinRed = true
        val alAbrir = ColoresModel(cuenta, almacen)
        assertEquals(Pareja.Chicle, alAbrir.pareja)
        alAbrir.carga("ana")
        assertEquals(Pareja.Chicle, alAbrir.pareja)
    }

    @Test
    fun alSalirSeOlvidaParaElSiguienteArranque() = runBlocking {
        val colores = ColoresModel(cuenta, almacen).apply { carga("ana") }
        colores.elige(Pareja.Chicle)
        colores.alSalir()
        assertEquals(Pareja.Original, ColoresModel(cuenta, almacen).pareja)
    }
}
