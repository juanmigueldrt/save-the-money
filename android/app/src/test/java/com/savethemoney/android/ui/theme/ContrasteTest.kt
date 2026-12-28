package com.savethemoney.android.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AA en los dos modos del diseño, con más contraste y con las dos parejas de colores: 4,5 en texto y 3 en iconos, bordes y controles. */
class ContrasteTest {
    private val paletas = Pareja.entries.flatMap { pareja ->
        listOf(false, true).flatMap { oscuro -> (0..2).map { "$pareja oscuro=$oscuro contraste=$it" to palette(oscuro, it, pareja) } }
    }

    private fun contraste(a: Color, b: Color): Float {
        val (claro, oscuro) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (claro + 0.05f) / (oscuro + 0.05f)
    }

    private fun comprueba(minimo: Float, pares: (StmTokens) -> Map<String, Pair<Color, Color>>) = paletas.forEach { (modo, t) ->
        pares(t).forEach { (nombre, par) ->
            val c = contraste(par.first, par.second)
            assertTrue("$nombre da $c y pide $minimo ($modo)", c >= minimo)
        }
    }

    @Test
    fun elTextoLlegaA4coma5() = comprueba(4.5f) { t ->
        mapOf(
            "texto/fondo" to (t.texto to t.fondo),
            "texto/superficie" to (t.texto to t.superficie),
            "texto/relleno" to (t.texto to t.relleno),
            "texto/rellenoFuerte" to (t.texto to t.rellenoFuerte),
            "texto/acentoSuave" to (t.texto to t.acentoSuave),
            "texto2/fondo" to (t.texto2 to t.fondo),
            "texto2/superficie" to (t.texto2 to t.superficie),
            "texto2/relleno" to (t.texto2 to t.relleno),
            "sobreContraste/contraste" to (t.sobreContraste to t.contraste),
            "sobreContraste/contrasteRelleno" to (t.sobreContraste to t.contrasteRelleno),
            "sobreContraste2/contraste" to (t.sobreContraste2 to t.contraste),
            "sobreAcento/acento" to (t.sobreAcento to t.acento),
            "sobreAcento/acentoFuerte" to (t.sobreAcento to t.acentoFuerte),
            "sobreLima/lima" to (t.sobreLima to t.lima),
            "sobreLima/limaFuerte" to (t.sobreLima to t.limaFuerte),
            "gasto/fondo" to (t.gasto to t.fondo),
            "gasto/superficie" to (t.gasto to t.superficie),
            "gasto/relleno" to (t.gasto to t.relleno),
            "gastoContraste/contraste" to (t.gastoContraste to t.contraste),
            "ingreso/fondo" to (t.ingreso to t.fondo),
            "ingreso/superficie" to (t.ingreso to t.superficie),
            "ingreso/relleno" to (t.ingreso to t.relleno),
            "ingresoContraste/contraste" to (t.ingresoContraste to t.contraste),
            "error/fondo" to (t.error to t.fondo),
            "error/superficie" to (t.error to t.superficie),
            "error/errorSuave" to (t.error to t.errorSuave),
        )
    }

    @Test
    fun losControlesYGraficosLleganA3() = comprueba(3f) { t ->
        mapOf(
            "bordeControl/superficie" to (t.bordeControl to t.superficie),
            "bordeControl/fondo" to (t.bordeControl to t.fondo),
            "acento/superficie" to (t.acento to t.superficie),
            "acento/contraste" to (t.acento to t.contraste),
            "foco/fondo" to (t.foco to t.fondo),
            "foco/superficie" to (t.foco to t.superficie),
            "moneda/superficie" to (t.moneda to t.superficie),
            "moneda/fondo" to (t.moneda to t.fondo),
        )
    }

    /** Las pantallas sin rehacer pintan con los papeles anteriores: ninguna pareja puede quedar ilegible. */
    @Test
    fun losPapelesAnterioresSonLegibles() = comprueba(4.5f) { t ->
        val c = StmColors(t)
        mapOf(
            "onPrimary/primary" to (c.onPrimary to c.primary),
            "primary/superficie" to (c.primary to t.superficie),
            "primary/fondo" to (c.primary to t.fondo),
            "onPrimaryContainer/primaryContainer" to (c.onPrimaryContainer to c.primaryContainer),
            "onSecondaryContainer/secondaryContainer" to (c.onSecondaryContainer to c.secondaryContainer),
            "onTertiaryContainer/tertiaryContainer" to (c.onTertiaryContainer to c.tertiaryContainer),
            "onErrorContainer/errorContainer" to (c.onErrorContainer to c.errorContainer),
            "onError/error" to (c.onError to c.error),
            "onSuccessContainer/successContainer" to (c.onSuccessContainer to c.successContainer),
            "onSurfaceVariant/surfaceContainerHighest" to (c.onSurfaceVariant to c.surfaceContainerHighest),
            "inverseOnSurface/inverseSurface" to (c.inverseOnSurface to c.inverseSurface),
            "inversePrimary/inverseSurface" to (c.inversePrimary to c.inverseSurface),
        )
    }

    /** El acento nunca es texto, y el texto de color es gasto. */
    @Test
    fun ningunPapelDeTextoLlevaElAcento() = paletas.forEach { (modo, t) ->
        val c = StmColors(t)
        listOf(c.primary, c.secondary, c.tertiary, c.onSurface, c.onSurfaceVariant, c.inversePrimary).forEach {
            assertNotEquals(modo, t.acento, it)
            assertNotEquals(modo, t.gasto, it)
        }
    }

    /** El diseño no trae estos temas: salen de sus colores, un paso más fuertes, y cada paso tiene que notarse. */
    @Test
    fun pedirMasContrasteLoSube() = listOf(false, true).forEach { oscuro ->
        val (normal, medio, alto) = (0..2).map { palette(oscuro, it) }
        assertTrue(contraste(normal.borde, normal.superficie) < 3f)
        assertTrue(contraste(medio.borde, medio.superficie) >= 3f)
        listOf(alto.borde, alto.bordeControl, alto.texto2).forEach { assertTrue(contraste(it, alto.superficie) >= 7f) }
        assertTrue(contraste(alto.sobreContraste2, alto.contraste) >= 7f)
    }

    /** La pareja solo cambia sus seis colores; ingreso, gasto, error y la moneda del logotipo son los de siempre. */
    @Test
    fun laParejaSoloCambiaSusSeisColores() = listOf(false, true).forEach { oscuro ->
        val original = palette(oscuro, 0, Pareja.Original)
        val chicle = palette(oscuro, 0, Pareja.Chicle)
        val p = if (oscuro) Pareja.Chicle.oscuro else Pareja.Chicle.claro
        assertEquals(
            original.copy(
                acento = p.acento, acentoFuerte = p.acentoFuerte, acentoSuave = p.acentoSuave, lima = p.lima, limaFuerte = p.limaFuerte,
                liquidoAcento = Color(0xF0D30186),
            ),
            chicle,
        )
        assertNotEquals(original.acento, chicle.acento)
        assertEquals(if (oscuro) Color(0xFFB4F03C) else Color(0xFF0B60FE), chicle.moneda)
    }

    /** «Original» es la de serie y la que da `palette()` si no se dice otra. */
    @Test
    fun originalEsLaDeSerie() {
        assertEquals(Pareja.Original, Pareja.entries.first())
        listOf(false, true).forEach { assertEquals(palette(it, 0, Pareja.Original), palette(it, 0)) }
        assertEquals(Color(0xFF0B60FE), palette(false, 0).acento)
        assertEquals(Color(0xFFFFFFFF), palette(false, 0).sobreAcento)
    }

    /** Los siete tokens del cristal (CRISTAL.md, ORC-532), con las dos parejas: solo `liquidoAcento` cambia con la pareja. */
    @Test
    fun losTokensDelCristalSonLosDeLaFicha() {
        val ficha = mapOf(
            "Original claro" to listOf(0xA8FFFFFFL, 0xEBFFFFFFL, 0xF0EAEAEAL, 0x12000000L, 0x80FFFFFFL, 0xEBFFFFFFL, 0xF00B60FEL),
            "Original oscuro" to listOf(0xA81E1E1EL, 0xDB1E1E1EL, 0xD6000000L, 0x14FFFFFFL, 0x9C1E1E1EL, 0xDB1E1E1EL, 0xF00B60FEL),
            "Chicle claro" to listOf(0xA8FFFFFFL, 0xEBFFFFFFL, 0xF0EAEAEAL, 0x12000000L, 0x80FFFFFFL, 0xEBFFFFFFL, 0xF0D30186L),
            "Chicle oscuro" to listOf(0xA81E1E1EL, 0xDB1E1E1EL, 0xD6000000L, 0x14FFFFFFL, 0x9C1E1E1EL, 0xDB1E1E1EL, 0xF0D30186L),
        )
        Pareja.entries.forEach { pareja ->
            listOf(false, true).forEach { oscuro ->
                val t = palette(oscuro, 0, pareja)
                val modo = "$pareja ${if (oscuro) "oscuro" else "claro"}"
                val tokens = listOf(t.cristal, t.cristalFuerte, t.cristalFondo, t.cristalBorde, t.liquido, t.liquidoFuerte, t.liquidoAcento)
                assertEquals(modo, ficha.getValue(modo).map { Color(it) }, tokens)
            }
        }
    }

    /**
     * El peor caso de la ficha: una tarjeta entera debajo del cristal, sin contar el desenfoque. Detrás, la superficie, la tarjeta de
     * contraste, el fondo, el acento y la lima, con las dos parejas y con más contraste. Lo de `cristalFuerte` solo sale en hojas,
     * menús y diálogos, así que se mide con el velo debajo.
     */
    @Test
    fun elTextoSobreCristalLlegaA4coma5() = paletas.forEach { (modo, t) ->
        val detras = mapOf("superficie" to t.superficie, "contraste" to t.contraste, "fondo" to t.fondo, "acento" to t.acento, "lima" to t.lima)
        val pares = listOf(
            Triple("texto", t.texto, t.cristal) to false,
            Triple("texto", t.texto, t.liquido) to false,
            Triple("texto2", t.texto2, t.cristalFuerte) to true,
            Triple("error", t.error, t.cristalFuerte) to true,
            Triple("gasto", t.gasto, t.cristalFuerte) to true,
            Triple("ingreso", t.ingreso, t.cristalFuerte) to true,
            Triple("texto2", t.texto2, t.cristalFondo) to false,
            Triple("sobreAcento", t.sobreAcento, t.liquidoAcento) to false,
        )
        pares.forEach { (par, conVelo) ->
            val (nombre, texto, cristal) = par
            detras.forEach { (debajo, color) ->
                val fondo = cristal.compositeOver(if (conVelo) t.velo.compositeOver(color) else color)
                val c = contraste(texto, fondo)
                assertTrue("$nombre sobre cristal y $debajo da $c ($modo)", c >= 4.5f)
            }
        }
    }
}
