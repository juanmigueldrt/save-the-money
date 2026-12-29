package com.savethemoney.android.ui.components

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.savethemoney.android.ui.theme.dentroDeCristal
import com.savethemoney.android.ui.theme.palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cuándo hay cristal y cómo se pinta cada superficie, con cristal y maciza (CRISTAL.md, ORC-532). */
class CristalTest {
    private val pie = 28 // Android 9
    private val once = 30 // Android 11
    private val doce = 31 // Android 12
    private val dieciseis = 36 // Android 16

    @Test
    fun antesDeAndroid12EsMacizo() {
        assertFalse(hayCristal(pie, ahorro = false, altoContraste = false))
        assertFalse(hayCristal(once, ahorro = false, altoContraste = false))
    }

    @Test
    fun desdeAndroid12HayCristal() {
        assertTrue(hayCristal(doce, ahorro = false, altoContraste = false))
        assertTrue(hayCristal(dieciseis, ahorro = false, altoContraste = false))
    }

    @Test
    fun conElAhorroDeBateriaEsMacizo() = listOf(doce, dieciseis).forEach {
        assertFalse(hayCristal(it, ahorro = true, altoContraste = false))
    }

    @Test
    fun conElTextoDeAltoContrasteEsMacizo() = listOf(doce, dieciseis).forEach {
        assertFalse(hayCristal(it, ahorro = false, altoContraste = true))
    }

    /** El calendario de fecha es otra ventana: si el fabricante apaga el desenfoque entre ventanas, macizo. */
    @Test
    fun enOtraVentanaHaceFaltaElDesenfoqueDelSistema() {
        assertTrue(hayCristalEnOtraVentana(hayCristal = true, entreVentanas = true))
        assertFalse(hayCristalEnOtraVentana(hayCristal = true, entreVentanas = false))
        assertFalse(hayCristalEnOtraVentana(hayCristal = false, entreVentanas = true))
    }

    @Test
    fun conCristalCadaSuperficieLlevaSuTinte() = listOf(false, true).forEach { oscuro ->
        val t = palette(oscuro, 0)
        assertEquals(Aspecto(t.cristal, 24.dp, t.cristalBorde), aspecto(TipoCristal.Barra, true, t))
        assertEquals(Aspecto(t.cristal, 24.dp, null), aspecto(TipoCristal.Cabecera, true, t))
        assertEquals(Aspecto(t.cristalFuerte, 24.dp, t.cristalBorde), aspecto(TipoCristal.Hoja, true, t))
        assertEquals(Aspecto(t.cristalFondo, 24.dp, null), aspecto(TipoCristal.Fondo, true, t))
    }

    /** Macizo: barra, menús, hojas y diálogos en `superficie`; cabecera y zona del botón fijo en `fondo`. Mismo filo. */
    @Test
    fun macizoCadaSuperficieVaEnSuColor() = listOf(false, true).forEach { oscuro ->
        val t = palette(oscuro, 0)
        assertEquals(Aspecto(t.superficie, 0.dp, t.cristalBorde), aspecto(TipoCristal.Barra, false, t))
        assertEquals(Aspecto(t.fondo, 0.dp, null), aspecto(TipoCristal.Cabecera, false, t))
        assertEquals(Aspecto(t.superficie, 0.dp, t.cristalBorde), aspecto(TipoCristal.Hoja, false, t))
        assertEquals(Aspecto(t.fondo, 0.dp, null), aspecto(TipoCristal.Fondo, false, t))
    }

    /** Dentro de menús, hojas y diálogos, `relleno` pasa a `rellenoFuerte`; lo demás no cambia. */
    @Test
    fun dentroDelCristalElRellenoEsElFuerte() = listOf(false, true).forEach { oscuro ->
        val t = palette(oscuro, 0)
        assertEquals(t.copy(relleno = t.rellenoFuerte), t.dentroDeCristal())
    }

    /** Lo que pide verse (el foco, el campo que se escribe) queda entre la cabecera fija y lo fijo de abajo. */
    @Test
    fun loQueSeEnfocaNoQuedaDebajoDeLaCabeceraNiDelPie() {
        // Hueco de 1000, cabecera de 100 y pie de 200: se ve de 100 a 800.
        assertEquals(0f, distanciaParaVer(150f, 50f, 1000f, 100f, 200f))
        // Tapado por la cabecera: baja lo justo para que asome entero.
        assertEquals(-30f, distanciaParaVer(70f, 50f, 1000f, 100f, 200f))
        // Tapado por el pie: sube lo justo.
        assertEquals(30f, distanciaParaVer(780f, 50f, 1000f, 100f, 200f))
        // Más grande que lo que se ve y llenándolo: no se mueve.
        assertEquals(0f, distanciaParaVer(50f, 900f, 1000f, 100f, 200f))
        // Sin nada encima, como Compose.
        assertEquals(0f, distanciaParaVer(0f, 50f, 1000f, 0f, 0f))
        assertEquals(50f, distanciaParaVer(1000f, 50f, 1000f, 0f, 0f))
    }

    @Test
    fun elMenuSaleDebajoDeSuBotonYPegadoASuDerecha() {
        val (sitio, encima) = sitioDelMenu(IntRect(300, 100, 400, 150), IntSize(1000, 2000), IntSize(250, 400), 6)
        assertEquals(IntOffset(150, 156), sitio)
        assertFalse(encima)
    }

    @Test
    fun siNoCabeDebajoElMenuSaleEncima() {
        val (sitio, encima) = sitioDelMenu(IntRect(300, 1800, 400, 1850), IntSize(1000, 2000), IntSize(250, 400), 6)
        assertEquals(IntOffset(150, 1394), sitio)
        assertTrue(encima)
    }

    /** Con la letra al 200 % el menú puede no caber ni encima ni debajo: se queda dentro del hueco, sin salirse por los lados. */
    @Test
    fun elMenuNuncaSeSaleDelHueco() {
        val (sitio, encima) = sitioDelMenu(IntRect(0, 900, 100, 950), IntSize(1000, 2000), IntSize(250, 1500), 6)
        assertEquals(IntOffset(0, 500), sitio)
        assertFalse(encima)
    }
}
